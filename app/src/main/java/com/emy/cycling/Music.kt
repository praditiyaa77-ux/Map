package com.emy.cycling

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * @param src  sumber: "sc" (SoundCloud), "audius", atau "dz" (katalog Deezer: cuplikan 30 dtk, dicarikan versi penuh bila ada)
 * @param ref  sc: URL transcoding; dz: URL cuplikan; audius: tidak dipakai
 */
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val dur: String,
    val src: String = "",
    val ref: String = "",
    val auth: String = "",
    val hls: Boolean = false,
    val sec: Int = 0,
    val tag: String = ""
)

/** Hasil resolusi: URL audio siap putar. */
class Resolved(val url: String, val hls: Boolean, val ua: String)

/**
 * Katalog musik gabungan. Semua lewat HTTPS biasa tanpa login:
 *  1. SoundCloud (lagu penuh, katalog luas termasuk remix/cover/artis lokal). client_id diambil dari web player dan di-cache.
 *  2. Audius (lagu penuh, musik independen, API publik resmi).
 *  3. Deezer (katalog arus utama; API publik hanya memberi cuplikan 30 dtk). Saat diputar, aplikasi lebih dulu
 *     mencari versi penuhnya di SoundCloud; jika tidak ada, cuplikan 30 dtk yang diputar.
 * Pencarian dijalankan paralel; satu sumber gagal tidak menggagalkan yang lain.
 */
object Catalog {
    private const val TAG = "Catalog"
    private const val AUDIUS = "https://api.audius.co"
    private const val APP_NAME = "EmyCycling"
    const val USER_AGENT = "EmyCycling/1.5.0 (Android)"
    private const val UA_WEB =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newCachedThreadPool()
    private var prefs: SharedPreferences? = null
    @Volatile private var scId: String? = null

    private class HttpErr(val code: Int) : IOException("HTTP $code")

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("music", Context.MODE_PRIVATE)
        scId = prefs?.getString("sc_client_id", null)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun httpGet(url: String, ua: String = USER_AGENT, soundcloud: Boolean = false): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", ua)
            conn.setRequestProperty("Accept", if (soundcloud) "application/json, text/javascript, */*; q=0.01" else "application/json")
            if (soundcloud) {
                conn.setRequestProperty("Origin", "https://soundcloud.com")
                conn.setRequestProperty("Referer", "https://soundcloud.com/")
            }
            val status = conn.responseCode
            if (status !in 200..299) throw HttpErr(status)
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    // ------------------------------------------------------------------ pencarian gabungan

    /** cb dipanggil di main thread: (daftar lagu, null) atau (null, pesan error). */
    fun search(q: String, cb: (List<Track>?, String?) -> Unit) {
        val sources: List<Pair<String, () -> List<Track>>> = listOf(
            "SoundCloud" to { scSearch(q) },
            "Audius" to { audiusSearch(q) },
            "Deezer" to { deezerSearch(q) }
        )
        val results = arrayOfNulls<List<Track>>(sources.size)
        val errors = ArrayList<String>()
        val left = AtomicInteger(sources.size)
        sources.forEachIndexed { i, (name, fn) ->
            pool.execute {
                try {
                    results[i] = fn()
                } catch (e: Exception) {
                    Log.w(TAG, "$name gagal", e)
                    synchronized(errors) { errors.add("$name: ${e.message ?: e.javaClass.simpleName}") }
                }
                if (left.decrementAndGet() == 0) {
                    val merged = ArrayList<Track>()
                    merged.addAll((results[0] ?: emptyList()).take(15))
                    merged.addAll((results[1] ?: emptyList()).take(8))
                    merged.addAll((results[2] ?: emptyList()).take(15))
                    val err = synchronized(errors) { errors.joinToString(" | ") }
                    main.post { if (merged.isEmpty() && err.isNotEmpty()) cb(null, err) else cb(merged, null) }
                }
            }
        }
    }

    private fun fmtDur(sec: Int) = if (sec > 0) "%d:%02d".format(sec / 60, sec % 60) else ""

    // ------------------------------------------------------------------ SoundCloud

    @Synchronized
    private fun scClientId(force: Boolean): String {
        if (!force) scId?.let { return it }
        val html = httpGet("https://soundcloud.com/", UA_WEB)
        val scripts = Regex("""<script[^>]+src=\x22(https://[^\x22]+\.js)\x22""")
            .findAll(html).map { it.groupValues[1] }.toList().reversed()
        val idRe = Regex("""client_id\s*[:=]\s*\x22([A-Za-z0-9]{32})\x22""")
        for (u in scripts.take(15)) {
            try {
                val m = idRe.find(httpGet(u, UA_WEB))
                if (m != null) {
                    val id = m.groupValues[1]
                    scId = id
                    prefs?.edit()?.putString("sc_client_id", id)?.apply()
                    return id
                }
            } catch (_: Exception) {}
        }
        throw IOException("client_id SoundCloud tidak ditemukan")
    }

    /** Menjalankan request SoundCloud; bila client_id kedaluwarsa (401/403) diambil ulang sekali. */
    private fun <T> scCall(block: (String) -> T): T {
        return try {
            block(scClientId(false))
        } catch (e: HttpErr) {
            if (e.code == 401 || e.code == 403) block(scClientId(true)) else throw e
        }
    }

    private fun scSearch(q: String): List<Track> {
        val body = scCall { id ->
            httpGet("https://api-v2.soundcloud.com/search/tracks?q=${enc(q)}&client_id=$id&limit=30&offset=0", UA_WEB, true)
        }
        val arr = JSONObject(body).optJSONArray("collection") ?: return emptyList()
        val out = ArrayList<Track>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("policy", "ALLOW") != "ALLOW") continue // SNIP/BLOCK/MONETIZE = tidak bisa penuh
            if (o.has("streamable") && !o.optBoolean("streamable", true)) continue
            val tcs = o.optJSONObject("media")?.optJSONArray("transcodings") ?: continue
            var prog: JSONObject? = null
            var hls: JSONObject? = null
            for (k in 0 until tcs.length()) {
                val tc = tcs.optJSONObject(k) ?: continue
                if (tc.optBoolean("snipped", false)) continue
                if (tc.optString("url").contains("/preview")) continue
                val f = tc.optJSONObject("format") ?: continue
                val proto = f.optString("protocol")
                val mime = f.optString("mime_type")
                if (proto == "progressive" && prog == null && mime.contains("mpeg")) prog = tc
                if (proto == "hls" && hls == null && (mime.contains("mpeg") || mime.contains("mp4"))) hls = tc
            }
            val pick = prog ?: hls ?: continue
            val sec = (o.optLong("duration", 0) / 1000).toInt()
            if (sec in 1..39) continue // buang potongan sangat pendek
            out.add(
                Track(
                    id = "sc:" + o.optString("id"),
                    title = o.optString("title"),
                    artist = o.optJSONObject("user")?.optString("username") ?: "",
                    dur = fmtDur(sec),
                    src = "sc",
                    ref = pick.getString("url"),
                    auth = o.optString("track_authorization"),
                    hls = prog == null,
                    sec = sec,
                    tag = "SoundCloud"
                )
            )
        }
        return out
    }

    private fun scStream(t: Track): String = scCall { id ->
        var u = t.ref + (if (t.ref.contains('?')) "&" else "?") + "client_id=$id"
        if (t.auth.isNotEmpty()) u += "&track_authorization=${enc(t.auth)}"
        JSONObject(httpGet(u, UA_WEB, true)).getString("url")
    }

    // ------------------------------------------------------------------ Audius

    private fun audiusSearch(q: String): List<Track> {
        val json = httpGet("$AUDIUS/v1/tracks/search?query=${enc(q)}&limit=30&app_name=$APP_NAME")
        val arr: JSONArray = JSONObject(json).optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Track>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isEmpty()) continue
            if (o.has("is_streamable") && !o.optBoolean("is_streamable", true)) continue
            if (o.optBoolean("is_delete", false) || o.optBoolean("is_stream_gated", false)) continue
            val sec = o.optInt("duration", 0)
            out.add(
                Track(
                    id = "au:$id", title = o.optString("title"),
                    artist = o.optJSONObject("user")?.optString("name") ?: "",
                    dur = fmtDur(sec), src = "audius", ref = id, sec = sec, tag = "Audius"
                )
            )
        }
        return out
    }

    private fun audiusStream(t: Track) = "$AUDIUS/v1/tracks/${enc(t.ref)}/stream?app_name=$APP_NAME"

    // ------------------------------------------------------------------ Deezer (cuplikan) + upgrade ke penuh

    private fun deezerSearch(q: String): List<Track> {
        val json = httpGet("https://api.deezer.com/search?q=${enc(q)}&limit=30")
        val arr = JSONObject(json).optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Track>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val preview = o.optString("preview")
            if (preview.isEmpty()) continue
            val sec = o.optInt("duration", 0)
            out.add(
                Track(
                    id = "dz:" + o.optString("id"), title = o.optString("title"),
                    artist = o.optJSONObject("artist")?.optString("name") ?: "",
                    dur = fmtDur(sec), src = "dz", ref = preview.replaceFirst("http://", "https://"),
                    sec = sec, tag = "Deezer · penuh bila ditemukan, selain itu 30 dtk"
                )
            )
        }
        return out
    }

    private fun norm(s: String): String =
        s.lowercase().replace(Regex("""\(.*?\)|\[.*?\]"""), " ").replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()

    /** Cari versi penuh sebuah lagu Deezer di SoundCloud: durasi mirip (±6 dtk) dan judul memuat judul aslinya. */
    private fun findFullOnSoundCloud(t: Track): Track? {
        val title = norm(t.title)
        if (title.isEmpty()) return null
        val artist = norm(t.artist)
        val cands = scSearch("${t.artist} ${t.title.replace(Regex("""\(.*?\)|\[.*?\]"""), " ")}")
        return cands.firstOrNull { c ->
            val ct = norm(c.title)
            Math.abs(c.sec - t.sec) <= 6 && ct.contains(title) &&
                (artist.isEmpty() || ct.contains(artist) || norm(c.artist).contains(artist) || artist.contains(norm(c.artist)))
        }
    }

    // ------------------------------------------------------------------ resolusi untuk diputar

    /** cb di main thread. */
    fun resolve(t: Track, cb: (Resolved?, String?) -> Unit) {
        pool.execute {
            var r: Resolved? = null
            var err: String? = null
            try {
                r = when (t.src) {
                    "sc" -> Resolved(scStream(t), t.hls, UA_WEB)
                    "audius" -> Resolved(audiusStream(t), false, USER_AGENT)
                    else -> {
                        val full = try { findFullOnSoundCloud(t) } catch (e: Exception) { Log.w(TAG, "cari versi penuh gagal", e); null }
                        if (full != null) {
                            try { Resolved(scStream(full), full.hls, UA_WEB) }
                            catch (e: Exception) { Resolved(t.ref, false, USER_AGENT) }
                        } else Resolved(t.ref, false, USER_AGENT)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "resolve gagal", e)
                err = "Gagal mengambil audio (${t.tag.substringBefore(' ')}): ${e.message ?: e.javaClass.simpleName}"
            }
            main.post { cb(r, err) }
        }
    }
}

/** Pemutar audio (Media3 ExoPlayer) dengan antrean dari hasil pencarian. Semua pemanggilan dari main thread. */
object MusicPlayer {
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())

    var queue: List<Track> = emptyList()
    var index = -1
    var loading = false
    var playing = false
    var error: String? = null
    var listener: (() -> Unit)? = null

    private var player: ExoPlayer? = null
    private var token = 0

    val current: Track? get() = queue.getOrNull(index)
    val active: Boolean get() = current != null

    fun init(ctx: Context) {
        app = ctx.applicationContext
        Catalog.init(app)
    }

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
        val my = ++token
        MusicService.start(app)
        changed()
        begin(t, my, 0)
    }

    private fun begin(t: Track, my: Int, attempt: Int) {
        Catalog.resolve(t) { r, err ->
            if (my != token) return@resolve
            if (r == null) { fail(my, err ?: "Gagal mengambil audio"); return@resolve }
            startPlayer(t, r, my, attempt)
        }
    }

    private fun fail(my: Int, msg: String) {
        if (my != token) return
        loading = false; playing = false
        error = msg
        releasePlayer()
        changed()
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun startPlayer(t: Track, r: Resolved, my: Int, attempt: Int) {
        try {
            val ds = DefaultHttpDataSource.Factory()
                .setUserAgent(r.ua)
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
                    Log.w("MusicPlayer", "gagal memutar ${t.src} (percobaan ${attempt + 1}): $detail")
                    // Jaringan/server 5xx dicoba ulang; untuk SoundCloud 401-403 berarti URL bertanda tangan kedaluwarsa,
                    // sehingga dicoba ulang dengan resolusi baru.
                    val retryable = attempt < 2 && (code == null || code >= 500 || (code in 401..403 && t.src == "sc"))
                    main.post {
                        if (my != token) return@post
                        if (retryable) {
                            releasePlayer(); loading = true; changed()
                            main.postDelayed({ if (my == token) begin(t, my, attempt + 1) }, 800)
                        } else {
                            fail(my, "Gagal memutar: $detail")
                        }
                    }
                }
            })
            val item = MediaItem.Builder().setUri(r.url).apply { if (r.hls) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()
            p.setMediaItem(item)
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
