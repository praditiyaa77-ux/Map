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
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Base64
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.core.app.NotificationCompat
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
    fun resolve(videoId: String, cb: (String?, String?) -> Unit) = call("ytResolve", videoId, cb)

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
        else -> UA_DESKTOP
    }
}

/** Pemutar audio (MediaPlayer) dengan antrean dari hasil pencarian. Semua pemanggilan dari main thread. */
object MusicPlayer {
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())

    var queue: List<Track> = emptyList()
    var index = -1
    var loading = false
    var playing = false
    var error: String? = null
    var listener: (() -> Unit)? = null

    private var mp: MediaPlayer? = null
    private var token = 0
    private var focusReq: AudioFocusRequest? = null
    private var resumeOnFocus = false

    val current: Track? get() = queue.getOrNull(index)
    val active: Boolean get() = current != null

    fun init(ctx: Context) { app = ctx.applicationContext }

    val position: Int get() = try { if (mp != null && !loading) mp!!.currentPosition else 0 } catch (_: Exception) { 0 }
    val duration: Int get() = try { if (mp != null && !loading) mp!!.duration else 0 } catch (_: Exception) { 0 }

    fun playQueue(list: List<Track>, i: Int) { queue = list; play(i) }

    fun play(i: Int) {
        val t = queue.getOrNull(i) ?: return
        index = i
        error = null
        loading = true
        playing = false
        release()
        val my = ++token
        MusicService.start(app)
        changed()
        Yt.resolve(t.id) { json, err ->
            if (my != token) return@resolve
            if (json == null) {
                loading = false; error = err ?: "Gagal mengambil audio"; changed(); return@resolve
            }
            try {
                val o = JSONObject(json)
                startPlayer(o.getString("url"), Yt.userAgentFor(o.optString("client")), my)
            } catch (e: Exception) {
                loading = false; error = "Data audio tidak valid"; changed()
            }
        }
    }

    private fun startPlayer(url: String, ua: String, my: Int) {
        val m = MediaPlayer()
        mp = m
        try {
            m.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            )
            m.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK)
            m.setDataSource(app, Uri.parse(url), hashMapOf("User-Agent" to ua))
            m.setOnPreparedListener {
                if (my != token) { it.release(); return@setOnPreparedListener }
                requestFocus()
                it.start()
                loading = false; playing = true; changed()
            }
            m.setOnCompletionListener { if (my == token) next() }
            m.setOnErrorListener { _, w, e ->
                if (my == token) { loading = false; playing = false; error = "Pemutaran gagal ($w/$e)"; changed() }
                true
            }
            m.prepareAsync()
        } catch (e: Exception) {
            loading = false; playing = false; error = "Gagal memutar: ${e.message}"; changed()
        }
    }

    fun toggle() {
        val m = mp ?: return
        if (loading) return
        try {
            if (m.isPlaying) { m.pause(); playing = false }
            else { requestFocus(); m.start(); playing = true }
        } catch (_: Exception) {}
        changed()
    }

    fun next() { if (index + 1 < queue.size) play(index + 1) else { playing = false; changed() } }
    fun prev() {
        if (position > 4000) seekTo(0) else if (index > 0) play(index - 1)
    }

    fun seekTo(ms: Int) { try { mp?.seekTo(ms) } catch (_: Exception) {} }

    fun stop() {
        token++
        release()
        abandonFocus()
        queue = emptyList(); index = -1; loading = false; playing = false; error = null
        MusicService.stop(app)
        changed()
    }

    private fun release() {
        try { mp?.release() } catch (_: Exception) {}
        mp = null
    }

    private fun changed() {
        listener?.invoke()
        MusicService.refresh()
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { f ->
        when (f) {
            AudioManager.AUDIOFOCUS_LOSS -> { resumeOnFocus = false; pauseQuiet() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { resumeOnFocus = playing; pauseQuiet() }
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocus) { resumeOnFocus = false; toggle() }
        }
    }

    private fun pauseQuiet() {
        try { if (mp?.isPlaying == true) { mp?.pause(); playing = false; changed() } } catch (_: Exception) {}
    }

    private fun requestFocus() {
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= 26) {
            val r = focusReq ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                )
                .setOnAudioFocusChangeListener(focusListener, main).build()
            focusReq = r
            am.requestAudioFocus(r)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun abandonFocus() {
        val am = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= 26) focusReq?.let { am.abandonAudioFocusRequest(it) }
        else {
            @Suppress("DEPRECATION")
            am.abandonAudioFocus(focusListener)
        }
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
