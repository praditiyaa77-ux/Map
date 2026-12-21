package com.emy.cycling

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.ContextCompat
import java.net.URL
import kotlin.concurrent.thread

/** Keadaan pemutar di halaman YouTube Music. Hanya diakses dari main thread. */
object NowPlaying {
    var id = ""
    var title = ""
    var artist = ""
    var playing = false
    var position = 0L
    var duration = 0L
    var art: Bitmap? = null
    /** Dipasang oleh MusicWeb untuk meneruskan perintah ke halaman. */
    var command: ((String, Long) -> Unit)? = null
    private var service: MusicService? = null

    fun update(ctx: Context, newId: String, t: String, a: String, play: Boolean, pos: Long, dur: Long) {
        if (newId != id) { art = null; loadArt(newId) }
        id = newId; title = t; artist = a; playing = play; position = pos; duration = dur
        val s = service
        if (s != null) s.render()
        else if (play) {
            try { ContextCompat.startForegroundService(ctx, Intent(ctx, MusicService::class.java)) }
            catch (_: Exception) {}
        }
    }

    private fun loadArt(videoId: String) {
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) return
        thread {
            val b = try {
                URL("https://i.ytimg.com/vi/$videoId/hqdefault.jpg").openStream().use { BitmapFactory.decodeStream(it) }
            } catch (_: Exception) { null }
            Handler(Looper.getMainLooper()).post { if (id == videoId) { art = b; service?.render() } }
        }
    }

    fun attach(s: MusicService?) { service = s }

    fun stop(ctx: Context) {
        command?.invoke("pause", 0)
        playing = false
        ctx.stopService(Intent(ctx, MusicService::class.java))
    }
}

/** Foreground service + MediaSession: notifikasi, lock screen, tombol headset. */
class MusicService : Service() {
    private lateinit var session: MediaSession
    private lateinit var wake: PowerManager.WakeLock
    private lateinit var wifi: WifiManager.WifiLock
    private val main = Handler(Looper.getMainLooper())
    private val releaseWake = Runnable { if (wake.isHeld) wake.release(); if (wifi.isHeld) wifi.release() }

    // Headset dicabut / bluetooth putus
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { send("pause") }
    }

    override fun onBind(i: Intent?): IBinder? = null

    private fun send(cmd: String, arg: Long = 0) { NowPlaying.command?.invoke(cmd, arg) }

    override fun onCreate() {
        super.onCreate()
        wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "emy:music")
        wake.setReferenceCounted(false)
        @Suppress("DEPRECATION")
        wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "emy:music")
        wifi.setReferenceCounted(false)
        session = MediaSession(this, "EmyMusic")
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = send("play")
            override fun onPause() = send("pause")
            override fun onSkipToNext() = send("next")
            override fun onSkipToPrevious() = send("prev")
            override fun onSeekTo(pos: Long) = send("seek", pos)
            override fun onStop() = NowPlaying.stop(this@MusicService)
        })
        session.isActive = true
        ContextCompat.registerReceiver(this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel("music", "Pemutar musik", NotificationManager.IMPORTANCE_LOW))
        }
        NowPlaying.attach(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = render(false)
        if (Build.VERSION.SDK_INT >= 29) startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(2, n)
        when (intent?.action) {
            "play" -> send("play")
            "pause" -> send("pause")
            "next" -> send("next")
            "prev" -> send("prev")
            "stop" -> NowPlaying.stop(this)
        }
        return START_NOT_STICKY
    }

    fun render(post: Boolean = true): Notification {
        val np = NowPlaying
        main.removeCallbacks(releaseWake)
        if (np.playing) { wake.acquire(60 * 60 * 1000L); wifi.acquire() }
        else main.postDelayed(releaseWake, 30000) // jeda singkat antar lagu

        val meta = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, np.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, np.artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, np.duration)
        np.art?.let { meta.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
        session.setMetadata(meta.build())
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP)
            .setState(if (np.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                np.position, if (np.playing) 1f else 0f)
            .build())

        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "music") else Notification.Builder(this)
        fun action(icon: Int, label: String, name: String, code: Int) = Notification.Action.Builder(
            Icon.createWithResource(this, icon), label,
            PendingIntent.getService(this, code, Intent(this, MusicService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE)
        ).build()
        b.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(np.title)
            .setContentText(np.artist)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .addAction(action(android.R.drawable.ic_media_previous, "Sebelumnya", "prev", 1))
            .addAction(if (np.playing) action(android.R.drawable.ic_media_pause, "Jeda", "pause", 2)
                else action(android.R.drawable.ic_media_play, "Putar", "play", 3))
            .addAction(action(android.R.drawable.ic_media_next, "Berikutnya", "next", 4))
            .addAction(action(android.R.drawable.ic_menu_close_clear_cancel, "Stop", "stop", 5))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
        np.art?.let { b.setLargeIcon(it) }
        val n = b.build()
        if (post) (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(2, n)
        return n
    }

    override fun onDestroy() {
        NowPlaying.attach(null)
        main.removeCallbacks(releaseWake)
        releaseWake.run()
        unregisterReceiver(noisy)
        session.release()
        super.onDestroy()
    }
}
