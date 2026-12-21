package com.emy.cycling

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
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
        val w = try { WebView(act) } catch (_: Exception) { errorBox.visibility = View.VISIBLE; return }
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
        NowPlaying.command = ::control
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
        view.addView(w, 0, FrameLayout.LayoutParams(MATCH, MATCH))
        errorBox.visibility = View.GONE
        w.loadUrl(HOME)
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
    }

    private class Bridge(private val ctx: Context) {
        @JavascriptInterface
        fun state(id: String, title: String, artist: String, playing: Boolean, pos: Double, dur: Double) {
            Handler(Looper.getMainLooper()).post {
                NowPlaying.update(ctx, id, title, artist, playing, pos.toLong(), dur.toLong())
            }
        }
    }

    private fun control(cmd: String, arg: Long) {
        web?.evaluateJavascript("window.emyCmd && window.emyCmd('$cmd', $arg)", null)
    }

    private companion object {
        const val HOME = "https://music.youtube.com/"

        /** Membaca status pemutar halaman dan menerima perintah dari notifikasi. */
        const val SCRIPT = """
(function(){
  if (window.emyCmd || location.hostname !== 'music.youtube.com') return;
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
