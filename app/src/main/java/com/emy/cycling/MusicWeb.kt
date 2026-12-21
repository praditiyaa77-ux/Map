package com.emy.cycling

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar

/** Halaman tab Musik: YouTube Music di dalam WebView. Dimuat saat tab pertama kali dibuka. */
class MusicWeb(private val act: Activity, private val pal: Pal) {
    val view = FrameLayout(act).apply { setBackgroundColor(pal.bg) }
    private var web: WebView? = null
    private val progress = ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal)
    private val errorBox = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(pal.bg)
        visibility = View.GONE
        isClickable = true
    }

    init {
        errorBox.addView(act.tv("Gagal memuat YouTube Music.\nPeriksa koneksi internet.", 15f, pal.text, false, Gravity.CENTER))
        errorBox.addView(act.chip("Coba lagi", pal).apply {
            setOnClickListener {
                errorBox.visibility = View.GONE
                val w = web
                if (w == null) open() else w.loadUrl(w.url ?: HOME)
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = act.dp(12) })
        view.addView(errorBox, FrameLayout.LayoutParams(MATCH, MATCH))
        view.addView(progress, FrameLayout.LayoutParams(MATCH, act.dp(3), Gravity.TOP))
        progress.visibility = View.GONE
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun open() {
        if (web != null) return
        askBattery()
        // WebView yang masih memutar lagu dari sebelum aplikasi ditutup dipakai lagi.
        val w = held ?: try { BackgroundWebView(MutableContextWrapper(act)) }
            catch (_: Exception) { errorBox.visibility = View.VISIBLE; return }
        (w.context as MutableContextWrapper).baseContext = act
        val fresh = held == null
        held = w
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.addJavascriptInterface(Bridge(act.applicationContext), "EmyMusic")
        NowPlaying.command = { c, a -> w.evaluateJavascript("window.emyCmd && window.emyCmd('$c', $a)", null) }
        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v: WebView?, p: Int) {
                progress.progress = p
                progress.visibility = if (p < 100) View.VISIBLE else View.GONE
            }
        }
        w.webViewClient = object : WebViewClient() {
            // Halaman YouTube/Google tetap di dalam aplikasi; tautan lain dibuka di browser.
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                if (!r.isForMainFrame) return false
                val u: Uri = r.url
                if (u.scheme != "https") return true // blokir intent://, market://, dll.
                val h = u.host ?: return true
                if (listOf("youtube.com", "google.com", "google.co.id").any { h == it || h.endsWith(".$it") }) return false
                try { act.startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (_: Exception) {}
                return true
            }
            override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) { errorBox.visibility = View.GONE }
            override fun onPageFinished(v: WebView, url: String?) { v.evaluateJavascript(SCRIPT, null) }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (r.isForMainFrame) { errorBox.visibility = View.VISIBLE; errorBox.bringToFront() }
            }
            // Tanpa ini, proses WebView yang dimatikan sistem ikut menutup aplikasi (dan tracking).
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
                destroy()
                errorBox.visibility = View.VISIBLE
                return true
            }
        }
        web = w
        (w.parent as? ViewGroup)?.removeView(w)
        view.addView(w, 0, FrameLayout.LayoutParams(MATCH, MATCH))
        errorBox.visibility = View.GONE
        if (fresh) w.loadUrl(HOME)
    }

    fun goBack(): Boolean {
        val w = web ?: return false
        if (!w.canGoBack()) return false
        w.goBack()
        return true
    }

    fun hideKeyboard() {
        val w = web ?: return
        w.clearFocus()
        (act.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(w.windowToken, 0)
    }

    fun destroy() {
        NowPlaying.stop(act.applicationContext)
        NowPlaying.command = null
        web?.let { view.removeView(it); it.destroy() }
        web = null
        held = null
    }

    private class Bridge(private val ctx: Context) {
        @JavascriptInterface
        fun state(id: String, title: String, artist: String, playing: Boolean, pos: Double, dur: Double) {
            Handler(Looper.getMainLooper()).post {
                NowPlaying.update(ctx, id, title, artist, playing, pos.toLong(), dur.toLong())
            }
        }
    }

    /** Activity ditutup: kalau lagu sedang jalan, WebView dilepas dari layar tetapi tetap hidup. */
    fun release() {
        val w = web ?: return
        if (!NowPlaying.playing) { destroy(); return }
        view.removeView(w)
        w.webChromeClient = null
        w.webViewClient = detachedClient(act.applicationContext)
        (w.context as MutableContextWrapper).baseContext = act.applicationContext
        web = null
    }

    @SuppressLint("BatteryLife")
    private fun askBattery() {
        val prefs = act.getSharedPreferences("music", Context.MODE_PRIVATE)
        val power = act.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (prefs.getBoolean("asked_battery", false) || power.isIgnoringBatteryOptimizations(act.packageName)) return
        prefs.edit().putBoolean("asked_battery", true).apply()
        AlertDialog.Builder(act)
            .setTitle("Musik di latar belakang")
            .setMessage("Izinkan aplikasi berjalan tanpa batasan baterai agar musik tidak dimatikan sistem.")
            .setPositiveButton("Izinkan") { _, _ ->
                try { act.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + act.packageName))) }
                catch (_: Exception) {}
            }
            .setNegativeButton("Nanti", null)
            .show()
    }

    private companion object {
        const val HOME = "https://music.youtube.com/"

        @SuppressLint("StaticFieldLeak") // memakai MutableContextWrapper, dilepas ke application context
        var held: WebView? = null

        fun detachedClient(app: Context) = object : WebViewClient() {
            override fun onPageFinished(v: WebView, url: String?) { v.evaluateJavascript(SCRIPT, null) }
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
                held = null
                NowPlaying.command = null
                NowPlaying.stop(app)
                v.destroy()
                return true
            }
        }

        /** Membaca status pemutar halaman dan menerima perintah dari notifikasi. */
        const val SCRIPT = """
(function(){
  if (window.emyCmd || location.hostname !== 'music.youtube.com') return;
  // Untuk akun Premium: halaman tidak diberi tahu bahwa aplikasi di latar belakang.
  Object.defineProperty(document, 'hidden', { get: function(){ return false; } });
  Object.defineProperty(document, 'visibilityState', { get: function(){ return 'visible'; } });
  window.addEventListener('visibilitychange', function(e){ e.stopImmediatePropagation(); }, true);
  var media = function(){ return document.querySelector('video'); };
  var player = function(){ return document.getElementById('movie_player'); };
  var send = function(){
    var v = media(), p = player();
    var d = p && p.getVideoData ? p.getVideoData() : null;
    if (!v || !d || !d.video_id) return;
    EmyMusic.state(d.video_id, d.title || '', d.author || '', !v.paused && !v.ended,
      (v.currentTime || 0) * 1000, (isFinite(v.duration) ? v.duration : 0) * 1000);
  };
  var click = function(sel, fallback){
    var b = document.querySelector(sel);
    if (b) b.click(); else if (player() && player()[fallback]) player()[fallback]();
  };
  window.emyCmd = function(c, a){
    var v = media(); if (!v) return;
    if (c === 'play') v.play();
    else if (c === 'pause') v.pause();
    else if (c === 'seek') v.currentTime = a / 1000;
    else if (c === 'next') click('ytmusic-player-bar .next-button', 'nextVideo');
    else if (c === 'prev') click('ytmusic-player-bar .previous-button', 'previousVideo');
    setTimeout(send, 300);
  };
  ['play','pause','seeked','loadedmetadata','ended'].forEach(function(e){ document.addEventListener(e, send, true); });
  setInterval(send, 1000);
})();
"""
    }
}

/** WebView yang tetap dianggap terlihat saat aplikasi di latar belakang. */
private class BackgroundWebView(ctx: Context) : WebView(ctx) {
    override fun onWindowVisibilityChanged(visibility: Int) = super.onWindowVisibilityChanged(View.VISIBLE)
}
