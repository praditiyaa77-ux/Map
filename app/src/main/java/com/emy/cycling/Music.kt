package com.emy.cycling

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.core.app.NotificationCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

data class Track(val id: String, val title: String, val artist: String, val dur: String)

/**
 * Jembatan ke YouTube.js (https://ytjs.dev). Library JavaScript dijalankan di WebView tersembunyi;
 * seluruh request HTTP-nya dikerjakan native (HttpURLConnection) lewat Android.fetch, jadi tanpa proxy/server.
 */
object Yt {
    /** Versi paket npm youtubei.js yang dimuat dari jsDelivr. Ganti ke versi tertentu (mis. "x.y.z") untuk mengunci. */
    const val VERSION = "latest"

    private const val TAG = "YtJs"
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private val pool = Executors.newCachedThreadPool()
    private val bodies = ConcurrentHashMap<Int, ByteArray>()
    private val calls = ConcurrentHashMap<Int, (String?, String?) -> Unit>()
    private class Req(val fn: String, val arg: String, val cb: (String?, String?) -> Unit)
    private val queued = ArrayList<Req>()
    private val seq = AtomicInteger()

    /** 0 = belum mulai, 1 = memuat, 2 = siap, 3 = gagal. */
    @Volatile var state = 0
    @Volatile var stateMsg = ""
    var onState: (() -> Unit)? = null

    private const val UA_DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    private const val UA_ANDROID = "com.google.android.youtube/19.09.37 (Linux; U; Android 11) gzip"
    private const val UA_VR =
        "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
    private const val UA_YTM = "com.google.android.apps.youtube.music/6.48.52 (Linux; U; Android 14) gzip"
    private const val UA_IOS = "com.google.ios.youtube/19.09.3 (iPhone16,2; U; CPU iOS 17_4 like Mac OS X)"

    /** Harus dipanggil dari main thread. */
    @SuppressLint("SetJavaScriptEnabled")
    fun init(ctx: Context) {
        if (web != null) return
        state = 1
        try {
            val w = WebView(ctx.applicationContext)
            w.settings.javaScriptEnabled = true
            w.settings.domStorageEnabled = true
            w.settings.allowFileAccess = false
            w.addJavascriptInterface(Bridge(), "Android")
            w.webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                    Log.d(TAG, m.message()); return true
                }
            }
            val html = ctx.assets.open("yt.html").bufferedReader().use { it.readText() }.replace("__VER__", VERSION)
            w.loadDataWithBaseURL("https://www.youtube.com/", html, "text/html", "utf-8", null)
            web = w
        } catch (e: Throwable) {
            state = 3
            stateMsg = "WebView tidak tersedia: ${e.message}"
            onState?.invoke()
        }
    }

    fun search(q: String, cb: (String?, String?) -> Unit) = call("ytSearch", q, cb)
    fun resolve(videoId: String, startClient: Int, cb: (String?, String?) -> Unit) = call("ytResolve", "$videoId|$startClient", cb)

    private fun call(fn: String, arg: String, cb: (String?, String?) -> Unit) {
        main.post {
            when (state) {
                3 -> cb(null, stateMsg)
                2 -> invoke(fn, arg, cb)
                else -> queued.add(Req(fn, arg, cb))
            }
        }
    }

    private fun invoke(fn: String, arg: String, cb: (String?, String?) -> Unit) {
        val id = seq.incrementAndGet()
        calls[id] = cb
        web?.evaluateJavascript("window.$fn($id, ${JSONObject.quote(arg)})", null)
    }

    private fun setState(s: Int, msg: String) {
        main.post {
            state = s
            stateMsg = msg
            val q = ArrayList(queued)
            queued.clear()
            if (s == 2) q.forEach { invoke(it.fn, it.arg, it.cb) }
            else if (s == 3) { calls.clear(); q.forEach { it.cb(null, msg) } }
            onState?.invoke()
        }
    }

    private fun uaFor(clientId: String?, body: String): String {
        val c = clientId ?: Regex("\"clientName\"\\s*:\\s*\"(\\w+)\"").find(body)?.groupValues?.get(1)
        return when (c) {
            "5", "IOS" -> UA_IOS
            "3", "ANDROID" -> UA_ANDROID
            "28", "ANDROID_VR" -> UA_VR
            "21", "YTMUSIC_ANDROID" -> UA_YTM
            else -> UA_DESKTOP
        }
    }

    private fun doFetch(id: Int, url: String, method: String, headersJson: String, bodyB64: String) {
        val meta = JSONObject()
        try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = 15000
            conn.readTimeout = 30000
            conn.instanceFollowRedirects = true
            val hs = JSONObject(headersJson)
            val bodyBytes = if (bodyB64.isEmpty()) null else Base64.decode(bodyB64, Base64.DEFAULT)
            var hasUa = false
            for (k in hs.keys()) {
                val lk = k.lowercase()
                if (lk == "accept-encoding" || lk == "content-length" || lk == "host") continue
                if (lk == "user-agent") hasUa = true
                conn.setRequestProperty(k, hs.getString(k))
            }
            // WebView membuang header terlarang (User-Agent, Origin, Referer); dilengkapi di sisi native.
            if (!hasUa) {
                val cid = if (hs.has("x-youtube-client-name")) hs.getString("x-youtube-client-name") else null
                conn.setRequestProperty("User-Agent", uaFor(cid, bodyBytes?.toString(Charsets.UTF_8) ?: ""))
            }
            if (url.contains("youtube.com")) {
                if (!hs.has("origin")) conn.setRequestProperty("Origin", "https://www.youtube.com")
                if (!hs.has("referer")) conn.setRequestProperty("Referer", "https://www.youtube.com/")
            }
            if (bodyBytes != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(bodyBytes) }
            }
            val status = conn.responseCode
            val stream = if (status >= 400) conn.errorStream else conn.inputStream
            val data = stream?.use { it.readBytes() } ?: ByteArray(0)
            bodies[id] = data
            val hdr = JSONObject()
            for ((k, v) in conn.headerFields) if (k != null) hdr.put(k.lowercase(), v.joinToString(", "))
            meta.put("status", status).put("headers", hdr)
        } catch (e: Exception) {
            meta.put("error", e.message ?: e.javaClass.simpleName)
        }
        main.post { web?.evaluateJavascript("window.__res($id, ${JSONObject.quote(meta.toString())})", null) }
    }

    class Bridge {
        @JavascriptInterface fun ready() = setState(2, "")
        @JavascriptInterface fun initError(msg: String) = setState(3, "Gagal memuat YouTube.js: $msg")
        @JavascriptInterface fun fetch(id: Int, url: String, method: String, headers: String, body: String) {
            pool.execute { doFetch(id, url, method, headers, body) }
        }
        @JavascriptInterface fun body(id: Int): String {
            val b = bodies.remove(id) ?: return ""
            return Base64.encodeToString(b, Base64.NO_WRAP)
        }
        @JavascriptInterface fun result(id: Int, json: String, err: String) {
            val cb = calls.remove(id) ?: return
            main.post { if (err.isEmpty()) cb(json, null) else cb(null, err) }
        }
    }

    fun parseTracks(json: String): List<Track> {
        val arr: JSONArray = JSONObject(json).getJSONArray("items")
        return List(arr.length()) {
            val o = arr.getJSONObject(it)
            Track(o.getString("id"), o.optString("title"), o.optString("artist"), o.optString("dur"))
        }
    }

    fun userAgentFor(client: String): String = when (client) {
        "IOS" -> UA_IOS
        "ANDROID" -> UA_ANDROID
        "ANDROID_VR" -> UA_VR
        "YTMUSIC_ANDROID" -> UA_YTM
        else -> UA_DESKTOP
    }
}

/** Pemutar audio (Media3 ExoPlayer) dengan antrean dari hasil pencarian. Semua pemanggilan dari main thread. */
object MusicPlayer {
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val clients = listOf("ANDROID_VR", "TV_EMBEDDED", "YTMUSIC_ANDROID", "IOS", "ANDROID", "TV", "MWEB", "WEB")

    var queue: List<Track> = emptyList()
    var index = -1
    var loading = false
    var playing = false
    var error: String? = null
    var listener: (() -> Unit)? = null

    private var player: ExoPlayer? = null
    private var token = 0
    /** Riwayat kegagalan per client untuk satu lagu, ditampilkan utuh saat semua gagal. */
    private val trail = ArrayList<String>()

    val current: Track? get() = queue.getOrNull(index)
    val active: Boolean get() = current != null

    fun init(ctx: Context) { app = ctx.applicationContext }

    val position: Int get() = try { player?.currentPosition?.toInt() ?: 0 } catch (_: Exception) { 0 }
    val duration: Int get() {
        val d = try { player?.duration ?: C.TIME_UNSET } catch (_: Exception) { C.TIME_UNSET }
        return if (d == C.TIME_UNSET || d < 0) 0 else d.toInt()
    }

    fun playQueue(list: List<Track>, i: Int) { queue = list; play(i) }

    fun play(i: Int) {
        val t = queue.getOrNull(i) ?: return
        index = i
        error = null
        loading = true
        playing = false
        releasePlayer()
        trail.clear()
        val my = ++token
        MusicService.start(app)
        changed()
        fetch(t, 0, my)
    }

    private fun fail(my: Int, msg: String) {
        if (my != token) return
        loading = false; playing = false
        error = if (trail.isEmpty()) msg else trail.joinToString(" | ") + " | " + msg
        releasePlayer()
        changed()
    }

    private fun fetch(t: Track, startClient: Int, my: Int) {
        Yt.resolve(t.id, startClient) { json, err ->
            if (my != token) return@resolve
            if (json == null) { fail(my, err ?: "Gagal mengambil audio"); return@resolve }
            try {
                val o = JSONObject(json)
                val client = o.optString("client")
                startPlayer(o.getString("url"), Yt.userAgentFor(client), my, t, clients.indexOf(client))
            } catch (e: Exception) {
                fail(my, "Data audio tidak valid")
            }
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun startPlayer(url: String, ua: String, my: Int, t: Track, ci: Int) {
        try {
            val ds = DefaultHttpDataSource.Factory()
                .setUserAgent(ua)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(20000)
            val p = ExoPlayer.Builder(app)
                .setMediaSourceFactory(DefaultMediaSourceFactory(ds))
                .build()
            p.setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true
            )
            p.setHandleAudioBecomingNoisy(true)
            p.setWakeMode(C.WAKE_MODE_NETWORK)
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (my != token) return
                    when (state) {
                        Player.STATE_READY -> { loading = false; changed() }
                        Player.STATE_ENDED -> { playing = false; next() }
                    }
                }
                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    if (my != token) return
                    playing = playWhenReady
                    changed()
                }
                override fun onPlayerError(e: PlaybackException) {
                    if (my != token) return
                    val code = (e.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                    val cause = e.cause?.message?.take(80)
                    val detail = e.errorCodeName + (if (code != null) " HTTP $code" else "") + (if (cause != null && code == null) " ($cause)" else "")
                    trail.add((clients.getOrNull(ci) ?: "?") + " [putar]: " + detail)
                    if (ci in 0 until clients.size - 1) {
                        // Stream client ini ditolak: coba client InnerTube berikutnya.
                        Log.w("MusicPlayer", "client ${clients[ci]} gagal ($detail), coba berikutnya")
                        main.post { if (my == token) { releasePlayer(); loading = true; changed(); fetch(t, ci + 1, my) } }
                    } else {
                        main.post { fail(my, "Gagal memutar: $detail") }
                    }
                }
            })
            p.setMediaItem(MediaItem.fromUri(url))
            p.playWhenReady = true
            p.prepare()
            player = p
        } catch (e: Throwable) {
            fail(my, "Gagal memutar: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun toggle() {
        val p = player ?: return
        p.playWhenReady = !p.playWhenReady
        playing = p.playWhenReady
        changed()
    }

    fun next() { if (index + 1 < queue.size) play(index + 1) else { playing = false; changed() } }
    fun prev() {
        if (position > 4000) seekTo(0) else if (index > 0) play(index - 1)
    }

    fun seekTo(ms: Int) { try { player?.seekTo(ms.toLong()) } catch (_: Exception) {} }

    fun stop() {
        token++
        releasePlayer()
        queue = emptyList(); index = -1; loading = false; playing = false; error = null
        MusicService.stop(app)
        changed()
    }

    private fun releasePlayer() {
        try { player?.release() } catch (_: Exception) {}
        player = null
    }

    private fun changed() {
        listener?.invoke()
        MusicService.refresh()
    }
}

/** Foreground service agar musik tetap berjalan saat layar mati / aplikasi di latar belakang. */
class MusicService : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "toggle" -> MusicPlayer.toggle()
            "next" -> MusicPlayer.next()
            "prev" -> MusicPlayer.prev()
            "stop" -> { MusicPlayer.stop(); return START_NOT_STICKY }
        }
        val n = buildNotif()
        if (Build.VERSION.SDK_INT >= 29) startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(2, n)
        return START_NOT_STICKY
    }

    private fun act(name: String, code: Int): PendingIntent = PendingIntent.getService(
        this, code, Intent(this, MusicService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE
    )

    private fun buildNotif(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("music", "Pemutar musik", NotificationManager.IMPORTANCE_LOW))
        }
        val t = MusicPlayer.current
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val status = when {
            MusicPlayer.error != null -> MusicPlayer.error!!
            MusicPlayer.loading -> "Memuat…"
            MusicPlayer.playing -> t?.artist ?: ""
            else -> "Dijeda"
        }
        return NotificationCompat.Builder(this, "music")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(t?.title ?: "Musik")
            .setContentText(status)
            .setOngoing(MusicPlayer.playing || MusicPlayer.loading)
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_media_previous, "Sebelumnya", act("prev", 1))
            .addAction(
                if (MusicPlayer.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (MusicPlayer.playing) "Jeda" else "Putar", act("toggle", 2)
            )
            .addAction(android.R.drawable.ic_media_next, "Berikutnya", act("next", 3))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", act("stop", 4))
            .build()
    }

    private fun update() {
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(2, buildNotif())
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    companion object {
        private var instance: MusicService? = null
        fun start(ctx: Context) {
            if (instance != null) { refresh(); return }
            try { androidx.core.content.ContextCompat.startForegroundService(ctx, Intent(ctx, MusicService::class.java)) }
            catch (_: Exception) {}
        }
        fun stop(ctx: Context) {
            instance?.stopForeground(true)
            ctx.stopService(Intent(ctx, MusicService::class.java))
        }
        fun refresh() { instance?.update() }
    }
}
