package com.emy.cycling

import android.Manifest
import android.annotation.SuppressLint
import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.gestures.RotationGestureOverlay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var pal: Pal
    private lateinit var prefs: SharedPreferences
    private lateinit var bottomBar: BottomBar
    private val pages = ArrayList<View>()

    // Dashboard
    private lateinit var gauge: SpeedGauge
    private lateinit var badge: TextView
    private lateinit var cDist: StatCard
    private lateinit var cDur: StatCard
    private lateinit var cAvg: StatCard
    private lateinit var cMax: StatCard
    private lateinit var cKcal: StatCard
    private lateinit var cAsc: StatCard
    private lateinit var gpsLevel: TextView
    private lateinit var gpsInfo: TextView
    private lateinit var navDash: NavBanner
    private lateinit var dashCtl: Controls

    // Peta
    private lateinit var map: MapView
    private lateinit var navMap: NavBanner
    private lateinit var mapCtl: Controls
    private lateinit var mSpeed: Mini
    private lateinit var mDist: Mini
    private lateinit var mDur: Mini
    private lateinit var aText: TextView
    private lateinit var dText: TextView
    private lateinit var line: Polyline
    private lateinit var guideLine: Polyline
    private lateinit var marker: MeMarker
    private lateinit var northBtn: NorthButton
    private lateinit var aSub: TextView
    private lateinit var dSub: TextView
    private lateinit var destMarker: Marker
    private lateinit var aMarker: Marker

    // Aktivitas & Pengaturan
    private lateinit var actCol: LinearLayout
    private lateinit var setCol: LinearLayout

    // State rute
    private var dest: GeoPoint? = null
    private var origin: GeoPoint? = null
    private var destLabel: String? = null
    private var originLabel: String? = null
    private var pickMode = 0
    private var routing = false
    private var lastReroute = 0L
    private var drawn = 0
    private var guideShown: List<Pt>? = null
    private var wasOff = false
    private var arrivedShown = false
    private var lastVoiceKey = -1
    private var follow = true
    // Peta berputar mengikuti arah gerak
    private var headingMode = true
    private var smoothBearing = 0f
    private var bearingInit = false
    private var manualRotUntil = 0L
    private var rotAnim: ValueAnimator? = null
    // Nama jalan/kota (reverse geocoding)
    private var meAddr: String? = null
    private var originAddr: String? = null
    private var destAddr: String? = null
    private var meGeoAt = 0L
    private var meGeoLat = 0.0
    private var meGeoLon = 0.0
    private var meGeoBusy = false
    private var centeredOnce = false
    private var pendingAfterPerm: (() -> Unit)? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    // Monitor GPS saat aplikasi terbuka (agar status GPS & lokasi langsung terbaca tanpa menekan MULAI)
    private var started = false
    private var monitoring = false
    private var locateRequested = false
    private var pendingPlay: (() -> Unit)? = null
    private val ticker = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            updateGpsUi()
            if (bottomBar.selected == 2) updateMusicUi(false)
            ticker.postDelayed(this, 1000)
        }
    }
    private val provReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { restartGpsMonitor(); updateGpsUi() }
    }
    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(loc: Location) {
            if (loc.provider == LocationManager.GPS_PROVIDER) {
                if (!Tracker.running) Tracker.onLocation(loc, false)
            } else if (!Tracker.hasFix) {
                showMe(loc.latitude, loc.longitude)
                if (!centeredOnce) { map.controller.setCenter(GeoPoint(loc.latitude, loc.longitude)); centeredOnce = true }
            }
            if (locateRequested && (loc.provider == LocationManager.GPS_PROVIDER || !Tracker.hasFix)) {
                locateRequested = false
                showMe(loc.latitude, loc.longitude)
                centerOn(loc.latitude, loc.longitude, true)
            }
        }
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {}
    }

    // Musik
    private lateinit var musicSearch: EditText
    private lateinit var musicStatus: TextView
    private lateinit var musicList: LinearLayout
    private lateinit var musicTitle: TextView
    private lateinit var musicSub: TextView
    private lateinit var musicSeek: SeekBar
    private lateinit var musicPlay: ImageView
    private var results: List<Track> = emptyList()
    private var seeking = false
    private var shownTrackId: String? = null
    private var shownPlaying: Boolean? = null

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val a = pendingAfterPerm
        pendingAfterPerm = null
        if (hasLocPerm()) {
            startGpsMonitor()
            a?.invoke()
        } else if (a != null) {
            toast("Izin lokasi diperlukan. Pilih \"Lokasi tepat\" saat diminta.")
        }
        updateGpsUi()
    }

    private val notifLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        val a = pendingPlay
        pendingPlay = null
        a?.invoke()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pal = Pal(this)
        prefs = getSharedPreferences("emy", MODE_PRIVATE)
        Tracker.weightKg = prefs.getFloat("weight", 70f)

        tts = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) {
                val r = tts?.setLanguage(Locale("id", "ID"))
                ttsReady = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }

        val content = FrameLayout(this)
        pages.add(buildDashboard())
        pages.add(buildMapPage())
        pages.add(buildMusicPage())
        pages.add(buildActivityPage())
        pages.add(buildSettingsPage())
        pages.forEach { content.addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }

        bottomBar = BottomBar(this, pal, listOf("Dashboard", "Peta", "Musik", "Aktivitas", "Pengaturan")) { showTab(it) }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        root.addView(content, lp(MATCH, 0, 1f))
        root.addView(bottomBar, lp(MATCH, WRAP))
        setContentView(root)
        edgeToEdge(root, pal, bottomBar)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (bottomBar.selected != 0) showTab(0)
                else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        showTab(prefs.getInt("tab", 0).coerceIn(0, 4))
        updatePlanner()
        handleIntent(intent)
    }

    // ------------------------------------------------------------------ halaman

    private fun showTab(i: Int) {
        pages.forEachIndexed { k, v -> v.visibility = if (k == i) View.VISIBLE else View.GONE }
        bottomBar.selected = i
        prefs.edit().putInt("tab", i).apply()
        if (i == 1 && !centeredOnce) autoLocate(false)
        if (i == 2) updateMusicUi(true)
        if (i == 3) fillActivity()
        if (i == 4) fillSettings()
    }

    private fun card(vararg v: View): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card, 20)
            setPadding(dp(16), dp(4), dp(16), dp(4))
        }
        v.forEachIndexed { i, view ->
            if (i > 0) c.addView(View(this).apply { setBackgroundColor(pal.card2) }, lp(MATCH, dp(1)))
            c.addView(view)
        }
        return c
    }

    private fun buildDashboard(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(tv("Emy Cycling", 24f, pal.text, true), lp(0, WRAP, 1f))
        badge = tv("GPS IDLE", 12f, pal.sub, true, Gravity.CENTER).apply {
            background = rounded(pal.card, 20)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        badge.setOnClickListener { onGpsBadge() }
        head.addView(badge)
        col.addView(head, lp(MATCH, WRAP, 0f, 4))

        navDash = NavBanner(this, pal) { clearRoute() }
        col.addView(navDash, lp(MATCH, WRAP, 0f, 4))

        gauge = SpeedGauge(this, pal)
        col.addView(gauge, lp(MATCH, dp(280), 0f, 0))

        cDist = StatCard(this, pal, "Jarak (km)")
        cDur = StatCard(this, pal, "Durasi")
        cAvg = StatCard(this, pal, "Avg speed")
        cMax = StatCard(this, pal, "Max speed")
        cKcal = StatCard(this, pal, "Kalori")
        cAsc = StatCard(this, pal, "Naik (m)")
        col.addView(row(cDist, cDur))
        col.addView(row(cAvg, cMax))
        col.addView(row(cKcal, cAsc))

        val gps = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card, 20)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val gr = LinearLayout(this)
        gr.addView(tv("GPS Signal", 16f, pal.text, true), lp(0, WRAP, 1f))
        gpsLevel = tv("-", 14f, pal.accent, true)
        gr.addView(gpsLevel)
        gpsInfo = tv("GPS belum aktif", 13f, pal.sub)
        gps.addView(gr)
        gps.addView(gpsInfo)
        gps.setOnClickListener { onGpsBadge() }
        col.addView(gps, lp(MATCH, WRAP, 0f, 4))

        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(ScrollView(this).apply { addView(col) }, lp(MATCH, 0, 1f))
        dashCtl = Controls(this, pal, { requestStart() }, { Tracker.togglePause() }, { confirmFinish() })
        page.addView(dashCtl, lp(MATCH, WRAP, 0f, 8))
        return page
    }

    private fun iconFab(kind: String, desc: String, onClick: () -> Unit): ImageView =
        ImageView(this).apply {
            setImageDrawable(Icons.glyph(this@MainActivity, kind, 26, pal.text))
            scaleType = ImageView.ScaleType.CENTER
            background = rounded(pal.card, 26)
            contentDescription = desc
            elevation = dp(4).toFloat()
            setOnClickListener { onClick() }
        }

    private fun buildMapPage(): View {
        val f = FrameLayout(this)
        map = MapView(this).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(17.0)
            controller.setCenter(GeoPoint(-6.2, 106.8))
            setOnTouchListener { _, e ->
                if (e.action == MotionEvent.ACTION_MOVE) {
                    follow = false
                    // Dua jari = pengguna memutar/zoom manual: jangan langsung ditimpa rotasi otomatis.
                    if (e.pointerCount >= 2) manualRotUntil = System.currentTimeMillis() + 10000
                }
                if (e.action == MotionEvent.ACTION_MOVE || e.action == MotionEvent.ACTION_UP) {
                    northBtn.post { northBtn.rotation = map.mapOrientation }
                }
                false
            }
        }
        map.overlays.add(RotationGestureOverlay(map).apply { isEnabled = true })
        map.overlays.add(MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                if (pickMode == 0 || p == null) return false
                val which = pickMode
                pickMode = 0
                if (which == 1) setOrigin(p, "Titik di peta") else setDestination(p, "Titik di peta")
                return true
            }
            override fun longPressHelper(p: GeoPoint?): Boolean {
                if (p == null) return false
                pickPoint(p)
                return true
            }
        }))
        guideLine = Polyline(map)
        line = Polyline(map)
        guideLine.outlinePaint.color = 0xFF2979FF.toInt()
        guideLine.outlinePaint.strokeWidth = 12f
        line.outlinePaint.color = pal.accent
        line.outlinePaint.strokeWidth = 12f
        map.overlays.add(guideLine)
        map.overlays.add(line)

        aMarker = Marker(map).apply {
            icon = Icons.bike(this@MainActivity, 40)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            title = "A · Titik awal"
            isEnabled = false
        }
        destMarker = Marker(map).apply {
            icon = Icons.pin(this@MainActivity)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            title = "T · Tujuan"
            isEnabled = false
        }
        marker = MeMarker(this@MainActivity).apply { isEnabled = false }
        map.overlays.add(aMarker)
        map.overlays.add(destMarker)
        map.overlays.add(marker)
        f.addView(map, FrameLayout.LayoutParams(MATCH, MATCH))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), 0)
        }
        top.addView(buildPlanner(), lp(MATCH, WRAP, 0f, 0))
        navMap = NavBanner(this, pal) { clearRoute() }
        top.addView(navMap, lp(MATCH, WRAP, 0f, 0).apply { topMargin = dp(8) })
        f.addView(top, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))

        val fabs = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headingMode = prefs.getBoolean("heading_mode", true)
        northBtn = NorthButton(this, pal).apply {
            active = headingMode
            setOnClickListener { toggleHeadingMode() }
        }
        fabs.addView(northBtn, lp(dp(52), dp(52), 0f, 4))
        fabs.addView(iconFab("locate", "Cari lokasi saya") { autoLocate(true) }, lp(dp(52), dp(52), 0f, 4))
        fabs.addView(iconFab("download", "Unduh peta offline") { downloadOffline() }, lp(dp(52), dp(52), 0f, 4))
        f.addView(fabs, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.END or Gravity.CENTER_VERTICAL).apply {
            setMargins(0, 0, dp(8), 0)
        })

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card, 24)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val stats = LinearLayout(this)
        mSpeed = Mini(this, pal, "KM/H", 30f)
        mDist = Mini(this, pal, "KM")
        mDur = Mini(this, pal, "DURASI")
        stats.addView(mSpeed, lp(0, WRAP, 1f))
        stats.addView(mDist, lp(0, WRAP, 1f))
        stats.addView(mDur, lp(0, WRAP, 1f))
        bottom.addView(stats, lp(MATCH, WRAP, 0f, 0))
        mapCtl = Controls(this, pal, { requestStart() }, { Tracker.togglePause() }, { confirmFinish() })
        bottom.addView(mapCtl, lp(MATCH, WRAP, 0f, 0).apply { topMargin = dp(8) })
        f.addView(bottom, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply {
            setMargins(dp(12), 0, dp(12), dp(12))
        })
        return f
    }

    /** Kotak rute ala Google Maps: A (sepeda) dan T (pin merah), tombol tukar. */
    private fun buildPlanner(): View {
        val box = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(pal.card, 20)
            setPadding(dp(14), dp(4), dp(6), dp(4))
        }
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val aRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            setOnClickListener { chooseA() }
        }
        aRow.addView(ImageView(this).apply { setImageDrawable(Icons.bike(this@MainActivity, 28)) }, lp(dp(28), dp(28), 0f, 0))
        aText = tv("Lokasi Anda", 15f, pal.text, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        aSub = tv("", 12f, pal.sub).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        val aCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(aText, lp(MATCH, WRAP))
            addView(aSub, lp(MATCH, WRAP))
        }
        aRow.addView(aCol, lp(0, WRAP, 1f, 10))

        val dRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            setOnClickListener { chooseT() }
        }
        dRow.addView(ImageView(this).apply { setImageDrawable(Icons.pin(this@MainActivity, 22, 30)) }, lp(dp(28), dp(30), 0f, 0))
        dText = tv("Pilih tujuan", 15f, pal.sub, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        dSub = tv("", 12f, pal.sub).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; visibility = View.GONE }
        val dCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(dText, lp(MATCH, WRAP))
            addView(dSub, lp(MATCH, WRAP))
        }
        dRow.addView(dCol, lp(0, WRAP, 1f, 10))

        rows.addView(aRow, lp(MATCH, WRAP))
        rows.addView(View(this).apply { setBackgroundColor(pal.card2) }, lp(MATCH, dp(1)))
        rows.addView(dRow, lp(MATCH, WRAP))
        box.addView(rows, lp(0, WRAP, 1f))
        box.addView(tv("⇅", 22f, pal.text, true, Gravity.CENTER).apply {
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { swapAT() }
        })
        return box
    }

    private fun buildActivityPage(): View {
        actCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        return ScrollView(this).apply { addView(actCol) }
    }

    private fun buildSettingsPage(): View {
        setCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        return ScrollView(this).apply { addView(setCol) }
    }

    // ------------------------------------------------------------------ tab Musik (SoundCloud, Audius, Deezer)

    private fun buildMusicPage(): View {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
        }
        page.addView(tv("Musik", 24f, pal.text, true), lp(MATCH, WRAP, 0f, 4))

        val sr = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        musicSearch = EditText(this).apply {
            hint = "Cari lagu atau artis"
            setSingleLine()
            setTextColor(pal.text)
            setHintTextColor(pal.sub)
            background = rounded(pal.card, 20)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, a, _ ->
                if (a == EditorInfo.IME_ACTION_SEARCH) { doMusicSearch(); true } else false
            }
        }
        sr.addView(musicSearch, lp(0, WRAP, 1f, 4))
        sr.addView(chip("Cari", pal).apply { setOnClickListener { doMusicSearch() } }, lp(WRAP, WRAP, 0f, 4))
        page.addView(sr, lp(MATCH, WRAP, 0f, 0))

        musicStatus = tv("", 13f, pal.sub)
        page.addView(musicStatus, lp(MATCH, WRAP, 0f, 4))

        musicList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(ScrollView(this).apply { addView(musicList) }, lp(MATCH, 0, 1f))

        val pc = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card, 24)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        musicTitle = tv("Belum ada lagu", 16f, pal.text, true).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        musicSub = tv("Pilih lagu dari hasil pencarian", 12f, pal.sub).apply {
            maxLines = 4
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        musicSeek = SeekBar(this).apply {
            max = 1000
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(sb: SeekBar?) { seeking = true }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    val d = MusicPlayer.duration
                    if (d > 0 && sb != null) MusicPlayer.seekTo((sb.progress / 1000.0 * d).toInt())
                    seeking = false
                }
            })
        }
        pc.addView(musicTitle)
        pc.addView(musicSub)
        pc.addView(musicSeek, lp(MATCH, WRAP, 0f, 0))

        val ctl = LinearLayout(this).apply { gravity = Gravity.CENTER }
        fun cbtn(kind: String, desc: String, size: Int, bg: Int, fg: Int, onClick: () -> Unit) = ImageView(this).apply {
            setImageDrawable(Icons.glyph(this@MainActivity, kind, size, fg))
            scaleType = ImageView.ScaleType.CENTER
            background = rounded(bg, 28)
            contentDescription = desc
            setOnClickListener { onClick() }
        }
        ctl.addView(cbtn("prev", "Sebelumnya", 24, pal.card2, pal.text) { MusicPlayer.prev() }, lp(dp(56), dp(56), 0f, 6))
        musicPlay = cbtn("play", "Putar atau jeda", 28, pal.accent, pal.onAccent) { MusicPlayer.toggle() }
        ctl.addView(musicPlay, lp(dp(64), dp(64), 0f, 6))
        ctl.addView(cbtn("next", "Berikutnya", 24, pal.card2, pal.text) { MusicPlayer.next() }, lp(dp(56), dp(56), 0f, 6))
        pc.addView(ctl, lp(MATCH, WRAP, 0f, 0))
        page.addView(pc, lp(MATCH, WRAP, 0f, 4))
        return page
    }

    private fun updateMusicStatus() {
        if (!::musicStatus.isInitialized) return
        if (results.isNotEmpty()) return
        musicStatus.text = "Siap. Ketik judul lagu atau nama artis."
    }

    private fun doMusicSearch() {
        val q = musicSearch.text.toString().trim()
        if (q.isEmpty()) return
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(musicSearch.windowToken, 0)
        musicStatus.text = "Mencari…"
        Catalog.search(q) { list, err ->
            if (isFinishing || isDestroyed) return@search
            if (list == null) {
                musicStatus.text = "Gagal mencari: " + (err ?: "tidak diketahui")
            } else {
                try {
                    results = list
                    musicStatus.text = if (results.isEmpty()) "Tidak ada hasil untuk \"$q\"" else "${results.size} hasil · ketuk untuk memutar"
                    renderResults()
                } catch (e: Exception) {
                    musicStatus.text = "Respons pencarian tidak valid"
                }
            }
        }
    }

    private fun renderResults() {
        musicList.removeAllViews()
        shownTrackId = MusicPlayer.current?.id
        results.forEachIndexed { i, t ->
            val playingNow = t.id == shownTrackId
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(if (playingNow) pal.card2 else pal.card, 18)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                setOnClickListener { playResult(i) }
            }
            item.addView(tv(t.title, 15f, if (playingNow) pal.accent else pal.text, true).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            val sub = listOf(t.artist, t.dur, t.tag).filter { it.isNotEmpty() }.joinToString(" · ")
            if (sub.isNotEmpty()) item.addView(tv(sub, 12f, pal.sub))
            musicList.addView(item, lp(MATCH, WRAP, 0f, 3))
        }
    }

    private fun playResult(i: Int) {
        val go = { MusicPlayer.playQueue(results, i) }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !prefs.getBoolean("asked_notif", false)
        ) {
            prefs.edit().putBoolean("asked_notif", true).apply()
            pendingPlay = go
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else go()
    }

    private fun fmtMs(ms: Int): String = fmtDur((ms / 1000).toLong())

    private fun updateMusicUi(full: Boolean) {
        if (!::musicPlay.isInitialized) return
        val t = MusicPlayer.current
        musicTitle.text = t?.title ?: "Belum ada lagu"
        musicSub.text = when {
            t == null -> "Pilih lagu dari hasil pencarian"
            MusicPlayer.error != null -> MusicPlayer.error!!
            MusicPlayer.loading -> "Memuat audio…"
            else -> "%s · %s / %s".format(t.artist, fmtMs(MusicPlayer.position), fmtMs(MusicPlayer.duration))
        }
        val d = MusicPlayer.duration
        if (!seeking) musicSeek.progress = if (d > 0) (MusicPlayer.position * 1000L / d).toInt() else 0
        musicSeek.isEnabled = d > 0
        if (shownPlaying != MusicPlayer.playing) {
            shownPlaying = MusicPlayer.playing
            musicPlay.setImageDrawable(Icons.glyph(this, if (MusicPlayer.playing) "pause" else "play", 28, pal.onAccent))
        }
        if (full && shownTrackId != t?.id) renderResults()
    }

    // ------------------------------------------------------------------ tab Aktivitas

    private fun fillActivity() {
        actCol.removeAllViews()
        val trips = Db(this).trips()
        actCol.addView(tv("Aktivitas", 24f, pal.text, true), lp(MATCH, WRAP, 0f, 4))

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val today = cal.timeInMillis
        val dayMs = 86400000L
        val weekStart = today - 6 * dayMs
        cal.set(Calendar.DAY_OF_MONTH, 1)
        val monthStart = cal.timeInMillis

        val month = trips.filter { it.start >= monthStart }
        val km = month.sumOf { it.distanceM } / 1000.0
        val sec = month.sumOf { it.durationSec }
        val goal = prefs.getFloat("goal_km", 100f).toDouble()

        val mCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card, 20)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        mCard.addView(tv("RINGKASAN BULAN INI", 12f, pal.sub, true, Gravity.CENTER))
        val rings = LinearLayout(this)
        val r1 = RingView(this, pal, "JARAK (KM)")
        r1.progress = (km / goal).toFloat().coerceIn(0f, 1f)
        r1.center = "%.0f".format(Locale.US, km)
        val r2 = RingView(this, pal, "WAKTU (JAM)")
        r2.progress = ((sec / 3600.0) / (goal / 15.0)).toFloat().coerceIn(0f, 1f)
        r2.center = fmtHM(sec)
        rings.addView(r1, lp(0, dp(150), 1f, 4))
        rings.addView(r2, lp(0, dp(150), 1f, 4))
        mCard.addView(rings)
        mCard.addView(tv("%d perjalanan · target %.0f km".format(Locale.US, month.size, goal), 12f, pal.sub, false, Gravity.CENTER))
        actCol.addView(mCard, lp(MATCH, WRAP, 0f, 4))

        val perDay = FloatArray(7)
        val labels = ArrayList<String>()
        val dayFmt = SimpleDateFormat("EEE", Locale("id", "ID"))
        for (i in 0..6) labels.add(dayFmt.format(Date(weekStart + i * dayMs)))
        trips.forEach {
            val idx = ((it.start - weekStart) / dayMs).toInt()
            if (idx in 0..6) perDay[idx] += (it.distanceM / 1000.0).toFloat()
        }
        val wCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card, 20)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        wCard.addView(tv("7 HARI TERAKHIR (KM)", 12f, pal.sub, true))
        wCard.addView(BarChart(this, perDay, labels, pal.accent, pal.sub), lp(MATCH, dp(150), 0f, 0))
        actCol.addView(wCard, lp(MATCH, WRAP, 0f, 4))

        actCol.addView(tv("Aktivitas terbaru", 16f, pal.text, true), lp(MATCH, WRAP, 0f, 4))
        if (trips.isEmpty()) {
            actCol.addView(tv("Belum ada perjalanan. Mulai bersepeda dulu!", 14f, pal.sub), lp(MATCH, WRAP, 0f, 4))
        }
        val dateFmt = SimpleDateFormat("d MMM yyyy", Locale("id", "ID"))
        for (t in trips.take(30)) {
            val hr = Calendar.getInstance().apply { timeInMillis = t.start }.get(Calendar.HOUR_OF_DAY)
            val part = if (hr < 11) "Pagi" else if (hr < 15) "Siang" else if (hr < 18) "Sore" else "Malam"
            val tid = t.id
            val item = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(pal.card, 20)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                setOnClickListener {
                    startActivity(Intent(this@MainActivity, DetailActivity::class.java).putExtra("id", tid))
                }
            }
            val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            left.addView(tv(dateFmt.format(Date(t.start)), 12f, pal.sub))
            left.addView(tv("$part Ride", 18f, pal.text, true))
            left.addView(tv("LIHAT DETAIL", 11f, pal.accent, true))
            val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            right.addView(tv(fmtDur(t.durationSec), 16f, pal.text, true, Gravity.END))
            right.addView(tv(fmtKm(t.distanceM) + " km", 14f, pal.sub, false, Gravity.END))
            item.addView(left, lp(0, WRAP, 1f))
            item.addView(right)
            actCol.addView(item, lp(MATCH, WRAP, 0f, 4))
        }
    }

    // ------------------------------------------------------------------ tab Pengaturan

    private fun section(title: String): TextView =
        tv(title, 12f, pal.sub, true).apply { setPadding(dp(4), dp(14), 0, dp(4)) }

    private fun valueText(s: String): TextView = tv(s, 15f, pal.accent, true)

    private fun settingRow(title: String, sub: String, right: View?, onClick: (() -> Unit)? = null): LinearLayout {
        val r = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(12))
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(tv(title, 16f, pal.text, true))
        left.addView(tv(sub, 12f, pal.sub))
        r.addView(left, lp(0, WRAP, 1f))
        if (right != null) r.addView(right)
        if (onClick != null) r.setOnClickListener { onClick() }
        return r
    }

    private fun switchRow(title: String, sub: String, key: String, def: Boolean): LinearLayout {
        val sw = SwitchCompat(this).apply {
            isChecked = prefs.getBoolean(key, def)
            setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(key, v).apply() }
        }
        return settingRow(title, sub, sw)
    }

    private fun fillSettings() {
        setCol.removeAllViews()
        setCol.addView(tv("Pengaturan", 24f, pal.text, true), lp(MATCH, WRAP, 0f, 4))

        setCol.addView(section("PROFIL & TARGET"))
        setCol.addView(card(
            settingRow("Berat badan", "Dipakai untuk estimasi kalori", valueText("%.0f kg".format(Locale.US, Tracker.weightKg))) { askWeight() },
            settingRow("Target bulanan", "Untuk ring di tab Aktivitas", valueText("%.0f km".format(Locale.US, prefs.getFloat("goal_km", 100f)))) { askGoal() }
        ), lp(MATCH, WRAP, 0f, 4))

        setCol.addView(section("PEREKAMAN"))
        setCol.addView(card(
            switchRow("Auto pause", "Jeda otomatis saat berhenti, lanjut saat bergerak", "auto_pause", true),
            switchRow("Layar tetap menyala", "Saat merekam perjalanan", "keep_on", true),
            switchRow("Suara petunjuk arah", "Pengumuman belokan saat navigasi", "voice", true)
        ), lp(MATCH, WRAP, 0f, 4))

        setCol.addView(section("TAMPILAN"))
        val names = arrayOf("Ikuti sistem", "Terang", "Gelap")
        setCol.addView(card(
            settingRow("Tema", "Ketuk untuk mengganti", valueText(names[prefs.getInt("theme", 0)])) {
                val next = (prefs.getInt("theme", 0) + 1) % 3
                prefs.edit().putInt("theme", next).apply()
                AppCompatDelegate.setDefaultNightMode(themeMode(next))
            }
        ), lp(MATCH, WRAP, 0f, 4))

        setCol.addView(section("PETA"))
        setCol.addView(card(
            settingRow("Unduh peta offline", "Buka tab Peta, atur area, lalu tekan ikon unduh di sisi kanan peta", valueText("Buka")) {
                showTab(1)
                toast("Geser/zoom peta ke area yang diinginkan, lalu tekan ikon unduh")
            }
        ), lp(MATCH, WRAP, 0f, 4))

        setCol.addView(section("TENTANG"))
        setCol.addView(card(
            settingRow("Emy Cycling", "GPS tracking · rute · riwayat · musik (SoundCloud, Audius, Deezer)", valueText("v1.5.2"))
        ), lp(MATCH, WRAP, 0f, 4))
    }

    private fun askWeight() {
        val et = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(Tracker.weightKg.toInt().toString())
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }
        AlertDialog.Builder(this)
            .setTitle("Berat badan (kg)")
            .setMessage("Dipakai untuk estimasi kalori.")
            .setView(et)
            .setPositiveButton("Simpan") { _, _ ->
                val w = et.text.toString().toFloatOrNull()
                if (w != null && w >= 30f && w <= 200f) {
                    Tracker.weightKg = w
                    prefs.edit().putFloat("weight", w).apply()
                    fillSettings()
                } else toast("Masukkan 30–200 kg")
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun askGoal() {
        val et = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(prefs.getFloat("goal_km", 100f).toInt().toString())
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }
        AlertDialog.Builder(this)
            .setTitle("Target jarak bulanan (km)")
            .setView(et)
            .setPositiveButton("Simpan") { _, _ ->
                val g = et.text.toString().toFloatOrNull()
                if (g != null && g >= 5f && g <= 5000f) {
                    prefs.edit().putFloat("goal_km", g).apply()
                    fillSettings()
                } else toast("Masukkan 5–5000 km")
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // ------------------------------------------------------------------ rute A -> T

    private fun hasLocPerm() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun withLocPerm(action: () -> Unit) {
        if (hasLocPerm()) action()
        else {
            pendingAfterPerm = action
            permLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    private fun updatePlanner() {
        if (!::aSub.isInitialized) return
        aText.text = originLabel ?: "Lokasi Anda"
        dText.text = destLabel ?: "Pilih tujuan"
        dText.setTextColor(if (destLabel == null) pal.sub else pal.text)
        aSub.text = when {
            origin != null -> originAddr ?: "Mencari nama jalan…"
            meAddr != null -> meAddr
            Tracker.hasFix -> "Mencari nama jalan…"
            else -> "Menunggu sinyal GPS…"
        }
        dSub.visibility = if (dest == null) View.GONE else View.VISIBLE
        dSub.text = destAddr ?: "Mencari nama jalan…"
    }

    /** Nama jalan/kota untuk posisi sendiri; diperbarui bila pindah >= 120 m dan sudah >= 15 detik sejak permintaan terakhir. */
    private fun updateMeAddress(lat: Double, lon: Double) {
        if (meGeoBusy) return
        val now = System.currentTimeMillis()
        if (meAddr != null) {
            val r = FloatArray(1)
            Location.distanceBetween(meGeoLat, meGeoLon, lat, lon, r)
            if (r[0] < 120f || now - meGeoAt < 15000) return
        } else if (now - meGeoAt < 8000) return
        meGeoBusy = true
        meGeoAt = now
        updatePlanner()
        Router.reverse(lat, lon) { a ->
            meGeoBusy = false
            if (a != null) { meAddr = a.full; meGeoLat = lat; meGeoLon = lon }
            if (!isFinishing && !isDestroyed) updatePlanner()
        }
    }

    private fun loadOriginAddr(p: GeoPoint) {
        originAddr = null
        Router.reverse(p.latitude, p.longitude) { a ->
            if (origin != p) return@reverse
            originAddr = a?.full ?: "%.5f, %.5f".format(Locale.US, p.latitude, p.longitude)
            if (a != null && originLabel == "Titik di peta") originLabel = a.title
            if (!isFinishing && !isDestroyed) updatePlanner()
        }
    }

    private fun loadDestAddr(p: GeoPoint) {
        destAddr = null
        Router.reverse(p.latitude, p.longitude) { a ->
            if (dest != p) return@reverse
            destAddr = a?.full ?: "%.5f, %.5f".format(Locale.US, p.latitude, p.longitude)
            if (a != null && destLabel == "Titik di peta") destLabel = a.title
            if (!isFinishing && !isDestroyed) updatePlanner()
        }
    }

    // ------------------------------------------------------------------ peta berputar 360°

    private fun angleDelta(from: Float, to: Float): Float {
        var d = (to - from) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }

    private fun rotateMapTo(target: Float) {
        rotAnim?.cancel()
        val from = map.mapOrientation
        val d = angleDelta(from, target)
        if (Math.abs(d) < 0.5f) return
        rotAnim = ValueAnimator.ofFloat(0f, d).apply {
            duration = 700
            interpolator = LinearInterpolator()
            addUpdateListener {
                map.setMapOrientation(from + (it.animatedValue as Float))
                northBtn.rotation = map.mapOrientation
            }
            start()
        }
    }

    private fun toggleHeadingMode() {
        // Mode ikut-arah mati dan peta sedang miring (diputar manual): ketukan pertama meluruskan ke utara.
        if (!headingMode && Math.abs(angleDelta(map.mapOrientation, 0f)) > 1f) { rotateMapTo(0f); return }
        headingMode = !headingMode
        prefs.edit().putBoolean("heading_mode", headingMode).apply()
        northBtn.active = headingMode
        if (headingMode) {
            follow = true
            manualRotUntil = 0L
            if (Tracker.hasBearing) { smoothBearing = Tracker.bearing; bearingInit = true; rotateMapTo(-smoothBearing) }
            toast("Peta mengikuti arah gerak")
        } else {
            rotateMapTo(0f)
            toast("Utara di atas")
        }
    }

    private fun clearRoute() {
        Guide.clear()
        dest = null; origin = null; destLabel = null; originLabel = null; pickMode = 0
        destMarker.isEnabled = false
        aMarker.isEnabled = false
        originAddr = null; destAddr = null
        wasOff = false; arrivedShown = false; lastVoiceKey = -1
        updatePlanner()
        refresh()
    }

    private fun chooseA() {
        AlertDialog.Builder(this)
            .setTitle("Titik awal (A)")
            .setItems(arrayOf("Lokasi saya", "Cari tempat", "Pilih di peta")) { _, w ->
                if (w == 0) {
                    origin = null; originLabel = null; originAddr = null
                    aMarker.isEnabled = false
                    updatePlanner()
                    map.invalidate()
                    if (dest != null) requestRoute()
                } else if (w == 1) {
                    searchPlace("Cari titik awal") { g, n -> setOrigin(g, n) }
                } else {
                    pickMode = 1
                    toast("Ketuk peta untuk memilih titik awal (A)")
                }
            }
            .show()
    }

    private fun chooseT() {
        AlertDialog.Builder(this)
            .setTitle("Tujuan (T)")
            .setItems(arrayOf("Cari tempat", "Pilih di peta")) { _, w ->
                if (w == 0) {
                    searchPlace("Cari tujuan") { g, n -> setDestination(g, n) }
                } else {
                    pickMode = 2
                    toast("Ketuk peta untuk memilih tujuan (T)")
                }
            }
            .show()
    }

    private fun pickPoint(p: GeoPoint) {
        AlertDialog.Builder(this)
            .setTitle("Pilih titik di peta")
            .setItems(arrayOf("Jadikan tujuan (T)", "Jadikan titik awal (A)")) { _, w ->
                if (w == 0) setDestination(p, "Titik di peta") else setOrigin(p, "Titik di peta")
            }
            .show()
    }

    private fun setOrigin(p: GeoPoint, label: String) {
        if (Tracker.running) { toast("Titik awal tidak bisa diubah saat bersepeda"); return }
        origin = p
        originLabel = label
        aMarker.position = p
        aMarker.isEnabled = true
        loadOriginAddr(p)
        updatePlanner()
        map.invalidate()
        if (dest != null) requestRoute() else toast("Titik awal (A) dipilih. Sekarang pilih tujuan (T).")
    }

    private fun setDestination(p: GeoPoint, label: String) {
        dest = p
        destLabel = label
        destMarker.position = p
        destMarker.isEnabled = true
        loadDestAddr(p)
        updatePlanner()
        map.invalidate()
        requestRoute()
    }

    private fun swapAT() {
        val d = dest
        if (d == null) { toast("Pilih tujuan (T) dulu"); return }
        if (Tracker.running) { toast("Tidak bisa menukar saat bersepeda"); return }
        val o = origin
        if (o != null) {
            val ol = originLabel
            val oa = originAddr
            origin = d; originLabel = destLabel; originAddr = destAddr
            dest = o; destLabel = ol; destAddr = oa
            aMarker.position = d
            destMarker.position = o
            aMarker.isEnabled = true
            destMarker.isEnabled = true
            updatePlanner()
            requestRoute()
        } else {
            withLocPerm {
                currentLocation(false) { lat, lon ->
                    val me = GeoPoint(lat, lon)
                    origin = d; originLabel = destLabel; originAddr = destAddr
                    dest = me; destLabel = "Lokasi Anda"; destAddr = meAddr
                    aMarker.position = d
                    destMarker.position = me
                    aMarker.isEnabled = true
                    destMarker.isEnabled = true
                    updatePlanner()
                    requestRoute()
                }
            }
        }
    }

    private fun searchPlace(title: String, onPick: (GeoPoint, String) -> Unit) {
        val et = EditText(this).apply {
            hint = "Nama tempat atau alamat"
            setSingleLine()
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(et)
            .setPositiveButton("Cari") { _, _ ->
                val q = et.text.toString().trim()
                if (q.isNotEmpty()) {
                    toast("Mencari…")
                    Router.search(q) { list, err ->
                        if (list == null || list.isEmpty()) {
                            toast(err ?: "Tempat tidak ditemukan")
                        } else {
                            AlertDialog.Builder(this)
                                .setTitle("Pilih lokasi")
                                .setItems(list.map { it.name.take(90) }.toTypedArray()) { _, i ->
                                    val g = GeoPoint(list[i].lat, list[i].lon)
                                    map.controller.animateTo(g)
                                    onPick(g, list[i].name.substringBefore(",").trim())
                                }
                                .show()
                        }
                    }
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun requestRoute() {
        if (dest == null || routing) return
        val o = if (Tracker.running) null else origin
        if (o != null) { routeFrom(o.latitude, o.longitude, true); return }
        if (Tracker.hasFix) { routeFrom(Tracker.lat, Tracker.lon, !Tracker.running); return }
        withLocPerm { currentLocation(false) { lat, lon -> routeFrom(lat, lon, true) } }
    }

    @SuppressLint("MissingPermission")
    private fun currentLocation(quiet: Boolean = false, cb: (Double, Double) -> Unit) {
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        val last = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .mapNotNull { try { lm.getLastKnownLocation(it) } catch (e: Exception) { null } }
            .maxByOrNull { it.time }
        val prov = when {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> null
        }
        if (prov == null) {
            if (last != null) cb(last.latitude, last.longitude)
            else if (!quiet) toast("Aktifkan GPS/Lokasi dulu")
            return
        }
        if (!quiet) toast("Mencari lokasi…")
        val cancel: android.os.CancellationSignal? = null
        LocationManagerCompat.getCurrentLocation(lm, prov, cancel, ContextCompat.getMainExecutor(this)) { loc: Location? ->
            if (loc != null) cb(loc.latitude, loc.longitude)
            else if (last != null) cb(last.latitude, last.longitude)
            else if (!quiet) toast("Lokasi tidak ditemukan")
        }
    }

    private fun showMe(lat: Double, lon: Double) {
        marker.position = GeoPoint(lat, lon)
        marker.isEnabled = true
        map.invalidate()
        updateMeAddress(lat, lon)
    }

    private fun centerOn(lat: Double, lon: Double, forceZoom: Boolean) {
        if (forceZoom || map.zoomLevelDouble < 15.0) map.controller.setZoom(17.0)
        map.controller.animateTo(GeoPoint(lat, lon))
    }

    /** Cari lokasi saat ini secara otomatis: pakai fix terbaru, lokasi terakhir, lalu fix live pertama. */
    private fun autoLocate(manual: Boolean) {
        if (manual) follow = true
        if (!hasLocPerm()) {
            if (manual || !prefs.getBoolean("asked_loc", false)) {
                prefs.edit().putBoolean("asked_loc", true).apply()
                withLocPerm { autoLocate(manual) }
            }
            return
        }
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        if (!LocationManagerCompat.isLocationEnabled(lm)) {
            if (manual) promptEnableLocation()
            return
        }
        startGpsMonitor()
        if (Tracker.hasFix && System.currentTimeMillis() - Tracker.lastFixAt < 30000) {
            showMe(Tracker.lat, Tracker.lon)
            centerOn(Tracker.lat, Tracker.lon, manual)
            centeredOnce = true
            return
        }
        locateRequested = true
        currentLocation(!manual) { lat, lon ->
            showMe(lat, lon)
            if (!centeredOnce || manual) { centerOn(lat, lon, manual); centeredOnce = true }
        }
    }

    private fun promptEnableLocation() {
        AlertDialog.Builder(this)
            .setTitle("Lokasi belum aktif")
            .setMessage("Aktifkan Lokasi (GPS) di pengaturan HP agar posisi Anda bisa ditemukan.")
            .setPositiveButton("Buka pengaturan") { _, _ ->
                try { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                catch (e: Exception) { toast("Buka pengaturan Lokasi di HP secara manual") }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun routeFrom(aLat: Double, aLon: Double, zoom: Boolean) {
        val d = dest ?: return
        routing = true
        toast("Mencari rute…")
        Router.fetch(aLat, aLon, d.latitude, d.longitude) { res, err ->
            routing = false
            if (res == null) {
                toast(err ?: "Gagal membuat rute")
            } else {
                Guide.setRoute(res.pts, res.mans, res.durSec)
                wasOff = false; arrivedShown = false; lastVoiceKey = -1
                if (zoom) {
                    val geo = res.pts.map { GeoPoint(it.lat, it.lon) }
                    map.post { map.zoomToBoundingBox(BoundingBox.fromGeoPoints(geo), false, 120) }
                }
                refresh()
            }
        }
    }

    /** Rentang tile (xMin, xMax, yMin, yMax) untuk bounding box pada zoom z. */
    private fun tileRange(box: BoundingBox, z: Int): IntArray {
        val n = 1 shl z
        fun tx(lon: Double) = Math.floor((lon + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
        fun ty(lat: Double): Int {
            val l = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
            return Math.floor((1.0 - Math.log(Math.tan(l) + 1.0 / Math.cos(l)) / Math.PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
        }
        return intArrayOf(tx(box.lonWest), tx(box.lonEast), ty(box.latNorth), ty(box.latSouth))
    }

    private fun countTiles(box: BoundingBox, zMax: Int): Int {
        var total = 0L
        for (z in 13..zMax) {
            val r = tileRange(box, z)
            total += (r[1] - r[0] + 1).toLong() * (r[3] - r[2] + 1).toLong()
        }
        return if (total > Int.MAX_VALUE) Int.MAX_VALUE else total.toInt()
    }

    private fun downloadOffline() {
        try {
            if (map.width == 0 || map.height == 0) { toast("Buka tab Peta dulu"); return }
            val vb = map.boundingBox
            val padLat = (vb.latNorth - vb.latSouth) * 1.5
            val padLon = (vb.lonEast - vb.lonWest) * 1.5
            val box = BoundingBox(
                (vb.latNorth + padLat).coerceAtMost(85.0),
                (vb.lonEast + padLon).coerceAtMost(180.0),
                (vb.latSouth - padLat).coerceAtLeast(-85.0),
                (vb.lonWest - padLon).coerceAtLeast(-180.0)
            )
            var zMax = 17
            while (zMax > 13 && countTiles(box, zMax) > 1500) zMax--
            val total = countTiles(box, zMax)
            if (total > 1500) { toast("Area terlalu luas, zoom in dulu"); return }
            AlertDialog.Builder(this)
                .setTitle("Unduh peta offline?")
                .setMessage("Sekitar $total tile (zoom 13–$zMax) untuk area di sekitar peta yang terlihat. Butuh internet.")
                .setPositiveButton("Unduh") { _, _ -> runOfflineDownload(box, zMax, total) }
                .setNegativeButton("Batal", null)
                .show()
        } catch (e: Throwable) {
            toast("Tidak bisa menyiapkan unduhan: " + (e.message ?: e.javaClass.simpleName))
        }
    }

    /**
     * Pengunduh tile sendiri (menggantikan CacheManager osmdroid yang membuat aplikasi force close).
     * Seluruh pekerjaan jaringan/penyimpanan ada di thread latar dan dibungkus try/catch,
     * UI hanya disentuh lewat runOnUiThread.
     */
    private fun runOfflineDownload(box: BoundingBox, zMax: Int, total: Int) {
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = total.coerceAtLeast(1)
        }
        val label = TextView(this).apply { text = "Menyiapkan…"; setPadding(0, 0, 0, dp(8)) }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(8))
            addView(label)
            addView(bar)
        }
        val cancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        val dlg = AlertDialog.Builder(this)
            .setTitle("Mengunduh peta offline")
            .setView(body)
            .setCancelable(false)
            .setNegativeButton("Batalkan") { _, _ -> cancelled.set(true) }
            .create()
        dlg.show()

        val ok = java.util.concurrent.atomic.AtomicInteger()
        val fail = java.util.concurrent.atomic.AtomicInteger()
        val firstErr = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val ua = org.osmdroid.config.Configuration.getInstance().userAgentValue
        val expiry = System.currentTimeMillis() + 30L * 24 * 3600 * 1000

        Thread {
            var writer: org.osmdroid.tileprovider.modules.SqlTileWriter? = null
            try {
                val w = org.osmdroid.tileprovider.modules.SqlTileWriter()
                writer = w
                val tiles = ArrayList<IntArray>()
                for (z in 13..zMax) {
                    val r = tileRange(box, z)
                    for (x in r[0]..r[1]) for (y in r[2]..r[3]) tiles.add(intArrayOf(z, x, y))
                }
                val pool = java.util.concurrent.Executors.newFixedThreadPool(3)
                for (t in tiles) {
                    pool.execute {
                        if (cancelled.get()) return@execute
                        try {
                            val conn = java.net.URL("https://tile.openstreetmap.org/${t[0]}/${t[1]}/${t[2]}.png")
                                .openConnection() as java.net.HttpURLConnection
                            conn.connectTimeout = 15000
                            conn.readTimeout = 20000
                            conn.setRequestProperty("User-Agent", ua)
                            val code = conn.responseCode
                            if (code != 200) throw java.io.IOException("HTTP $code")
                            val bytes = conn.inputStream.use { it.readBytes() }
                            conn.disconnect()
                            synchronized(w) {
                                w.saveFile(
                                    TileSourceFactory.MAPNIK,
                                    org.osmdroid.util.MapTileIndex.getTileIndex(t[0], t[1], t[2]),
                                    java.io.ByteArrayInputStream(bytes),
                                    expiry
                                )
                            }
                            ok.incrementAndGet()
                        } catch (e: Throwable) {
                            fail.incrementAndGet()
                            firstErr.compareAndSet(null, e.message ?: e.javaClass.simpleName)
                        }
                        val done = ok.get() + fail.get()
                        if (done % 5 == 0 || done == total) {
                            runOnUiThread {
                                bar.progress = done
                                label.text = "$done / $total tile"
                            }
                        }
                    }
                }
                pool.shutdown()
                pool.awaitTermination(30, java.util.concurrent.TimeUnit.MINUTES)
            } catch (e: Throwable) {
                firstErr.compareAndSet(null, e.message ?: e.javaClass.simpleName)
                fail.set(total)
            } finally {
                try { writer?.onDetach() } catch (_: Throwable) {}
            }
            val msg = when {
                cancelled.get() -> "Unduhan dibatalkan (${ok.get()} tile tersimpan)"
                fail.get() == 0 -> "Peta offline selesai diunduh (${ok.get()} tile)"
                ok.get() == 0 -> "Unduhan gagal: ${firstErr.get()}"
                else -> "Selesai: ${ok.get()} tile tersimpan, ${fail.get()} gagal (${firstErr.get()})"
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    try { dlg.dismiss() } catch (_: Exception) {}
                    toast(msg)
                    map.invalidate()
                }
            }
        }.start()
    }

    // ------------------------------------------------------------------ monitor GPS (aktif saat aplikasi terbuka)

    private fun gpsState(): Int {
        if (!hasLocPerm()) return 0
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        if (!LocationManagerCompat.isLocationEnabled(lm)) return 1
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) return 4
        val fresh = Tracker.accuracy >= 0 && System.currentTimeMillis() - Tracker.lastFixAt < 15000
        return if (fresh) 3 else 2
    }

    @SuppressLint("MissingPermission")
    private fun startGpsMonitor() {
        if (monitoring || !started || Tracker.running || !hasLocPerm()) return
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        var ok = false
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1500L, 0f, gpsListener, Looper.getMainLooper())
                ok = true
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 4000L, 0f, gpsListener, Looper.getMainLooper())
                ok = true
            }
        } catch (_: Exception) {}
        monitoring = ok
    }

    private fun stopGpsMonitor() {
        try { (getSystemService(LOCATION_SERVICE) as LocationManager).removeUpdates(gpsListener) } catch (_: Exception) {}
        monitoring = false
    }

    private fun restartGpsMonitor() { stopGpsMonitor(); startGpsMonitor() }

    private fun onGpsBadge() {
        when (gpsState()) {
            0 -> withLocPerm { autoLocate(false) }
            1, 4 -> promptEnableLocation()
            else -> toast("GPS sudah aktif")
        }
    }

    private fun updateGpsUi() {
        val t = Tracker
        val st = gpsState()
        badge.text = when (st) {
            0 -> "IZIN LOKASI"
            1 -> "GPS MATI"
            4 -> "MODE HEMAT"
            2 -> "MENCARI GPS…"
            else -> "GPS ACTIVE"
        }
        badge.setTextColor(when (st) { 3 -> pal.accent; 0, 1, 4 -> pal.danger; else -> pal.sub })
        gpsLevel.text = when {
            st != 3 -> "-"
            t.accuracy <= 10 -> "Strong"
            t.accuracy <= 20 -> "Medium"
            else -> "Weak"
        }
        gpsInfo.text = when (st) {
            0 -> "Izin lokasi belum diberikan · ketuk untuk mengizinkan"
            1 -> "Lokasi di HP nonaktif · ketuk untuk membuka pengaturan"
            4 -> "Lokasi aktif tapi GPS dimatikan (mode hemat baterai). Pilih mode akurasi tinggi · ketuk untuk membuka pengaturan"
            2 -> "Menunggu sinyal GPS… (coba di tempat terbuka)"
            else ->
                if (t.running) "GPS tracking aktif · akurasi ±%d m · arah %s".format(Locale.US, t.accuracy.toInt(), cardinal(t.bearing))
                else "GPS siap · akurasi ±%d m · tekan MULAI untuk merekam".format(Locale.US, t.accuracy.toInt())
        }
    }

    // ------------------------------------------------------------------ perekaman

    private fun requestStart() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !prefs.getBoolean("asked_notif", false)
        ) {
            prefs.edit().putBoolean("asked_notif", true).apply()
            pendingPlay = { requestStart() }
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        withLocPerm { startTracking() }
    }

    private fun startTracking() {
        if (Tracker.running) return
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            promptEnableLocation(); return
        }
        stopGpsMonitor()
        Tracker.reset()
        Guide.restart()
        wasOff = false; arrivedShown = false; lastVoiceKey = -1
        Tracker.running = true
        Tracker.startTime = System.currentTimeMillis()
        ContextCompat.startForegroundService(this, Intent(this, TrackingService::class.java))
        refresh()
    }

    private fun confirmFinish() {
        AlertDialog.Builder(this)
            .setTitle("Selesaikan perjalanan?")
            .setPositiveButton("Selesai") { _, _ -> finishTrip() }
            .setNegativeButton("Lanjut", null)
            .show()
    }

    private fun finishTrip() {
        stopService(Intent(this, TrackingService::class.java))
        val t = Tracker
        if (t.distanceM < 50 || t.points.size < 2) {
            toast("Perjalanan terlalu pendek, tidak disimpan")
            t.reset(); refresh(); startGpsMonitor(); return
        }
        val trip = Trip(0, t.startTime, t.movingSec.toLong(), t.distanceM, t.maxKmh, t.avgKmh, t.kcal, t.ascent, t.descent)
        val id = Db(this).saveTrip(trip, ArrayList(t.points))
        t.reset(); Guide.restart(); refresh(); startGpsMonitor()
        startActivity(Intent(this, DetailActivity::class.java).putExtra("id", id))
    }

    private fun speak(s: String) {
        if (ttsReady && prefs.getBoolean("voice", true)) tts?.speak(s, TextToSpeech.QUEUE_FLUSH, null, "nav")
    }

    // ------------------------------------------------------------------ intent rute dari riwayat

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i == null) return
        val rid = i.getLongExtra("route_id", -1L)
        if (rid < 0) return
        i.removeExtra("route_id")
        if (Tracker.running) { toast("Selesaikan perjalanan dulu sebelum memilih rute"); return }
        val list = Db(this).points(rid)
        if (list.size < 2) { toast("Rute kosong"); return }
        dest = null; origin = null; destLabel = null; originLabel = null
        destMarker.isEnabled = false; aMarker.isEnabled = false
        updatePlanner()
        Guide.set(list)
        wasOff = false; arrivedShown = false; lastVoiceKey = -1
        showTab(1)
        val geo = list.map { GeoPoint(it.lat, it.lon) }
        map.post { map.zoomToBoundingBox(BoundingBox.fromGeoPoints(geo), false, 120) }
        refresh()
    }

    // ------------------------------------------------------------------ refresh UI

    private fun refresh() {
        val t = Tracker
        val st = when {
            t.running && t.paused -> "DIJEDA"
            t.running && t.autoPaused -> "AUTO PAUSE"
            else -> "km/h"
        }
        val spd = if (t.running) t.curKmh else 0f
        gauge.set(spd, st)
        cDist.value.text = fmtKm(t.distanceM)
        cDur.value.text = fmtDur(t.movingSec.toLong())
        cAvg.value.text = fmt1(t.avgKmh)
        cMax.value.text = fmt1(t.maxKmh)
        cKcal.value.text = t.kcal.toString()
        cAsc.value.text = t.ascent.toInt().toString()
        mSpeed.value.text = fmt1(spd)
        mDist.value.text = fmtKm(t.distanceM)
        mDur.value.text = fmtDur(t.movingSec.toLong())

        updateGpsUi()

        // Saat dijeda (manual maupun auto pause) tombol berubah menjadi LANJUT; kembali PAUSE saat berjalan lagi.
        dashCtl.update(t.running, t.paused || t.autoPaused)
        mapCtl.update(t.running, t.paused || t.autoPaused)

        if (t.running && prefs.getBoolean("keep_on", true)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        // Rute panduan
        if (Guide.pts !== guideShown) {
            guideLine.setPoints(Guide.pts.map { GeoPoint(it.lat, it.lon) })
            guideShown = Guide.pts
        }
        var navVisible = false
        var n1 = ""
        var n2 = ""
        var n1c = pal.accent
        if (Guide.active) {
            navVisible = true
            val etaTxt = if (Guide.etaSec() > 0) " · ±" + fmtEta(Guide.etaSec()) else ""
            if (!t.running) {
                n1 = (if (dest != null) "Rute ke tujuan · " else "Rute dipilih · ") + fmtDist(Guide.totalM) + etaTxt
                n2 = "Tekan MULAI untuk mulai navigasi (garis biru)"
            } else if (Guide.arrived) {
                n1 = "Tiba di tujuan"
                n2 = "Tekan FINISH untuk menyimpan perjalanan"
                if (!arrivedShown) {
                    arrivedShown = true
                    toast("Tiba di tujuan")
                    speak("Anda telah tiba di tujuan")
                }
            } else {
                val off = Guide.offM > 50
                val nm = Guide.nextMan()
                n1c = if (off) pal.danger else pal.accent
                n1 = when {
                    off && dest != null -> "Keluar jalur %d m — menghitung ulang…".format(Locale.US, Guide.offM.toInt())
                    off -> "Keluar jalur %d m — menuju arah %s".format(Locale.US, Guide.offM.toInt(), cardinal(Guide.aheadBearing))
                    nm != null -> nm.text + " · " + fmtDist(Guide.distTo(nm))
                    else -> "Di jalur — lanjut arah " + cardinal(Guide.aheadBearing)
                }
                n2 = "Sisa " + fmtDist(Guide.remainM) + etaTxt
                if (off && !wasOff) {
                    toast("Keluar jalur")
                    speak("Anda keluar jalur")
                }
                wasOff = off
                if (!off && nm != null) {
                    val dist = Guide.distTo(nm)
                    val stage = if (dist <= 60) 2 else if (dist <= 250) 1 else 0
                    val key = nm.idx * 10 + stage
                    if (stage > 0 && key != lastVoiceKey) {
                        lastVoiceKey = key
                        val meters = (Math.round(dist / 50.0) * 50).toInt()
                        speak(if (stage == 2) nm.text else "Dalam $meters meter, ${nm.text}")
                    }
                }
                val now = System.currentTimeMillis()
                if (dest != null && Guide.offM > 100 && !routing && now - lastReroute > 30000 && t.hasFix) {
                    lastReroute = now
                    routeFrom(t.lat, t.lon, false)
                }
            }
        }
        for (nb in listOf(navDash, navMap)) {
            nb.visibility = if (navVisible) View.VISIBLE else View.GONE
            nb.l1.text = n1
            nb.l1.setTextColor(n1c)
            nb.l2.text = n2
        }

        // Jejak & posisi di peta
        if (t.points.size < drawn) { line.setPoints(ArrayList<GeoPoint>()); drawn = 0 }
        var changed = false
        while (drawn < t.points.size) {
            val p = t.points[drawn]
            line.addPoint(GeoPoint(p.lat, p.lon))
            drawn++
            changed = true
        }
        if (t.hasFix) {
            val g = GeoPoint(t.lat, t.lon)
            marker.position = g
            marker.heading = if (t.hasBearing) t.bearing else Float.NaN
            marker.isEnabled = true
            updateMeAddress(t.lat, t.lon)
            // Peta ikut berputar agar arah gerak selalu menghadap ke atas (seperti Google Maps).
            if (headingMode && follow && t.hasBearing && System.currentTimeMillis() >= manualRotUntil) {
                if (!bearingInit) { smoothBearing = t.bearing; bearingInit = true; rotateMapTo(-smoothBearing) }
                else if (Math.abs(angleDelta(smoothBearing, t.bearing)) >= 2f) {
                    smoothBearing = (smoothBearing + angleDelta(smoothBearing, t.bearing) * 0.5f + 360f) % 360f
                    rotateMapTo(-smoothBearing)
                }
            }
            if (!centeredOnce) {
                map.controller.setCenter(g)
                centeredOnce = true
            } else if (follow && changed) {
                map.controller.animateTo(g)
            }
        }
        map.invalidate()
    }

    override fun onStart() {
        super.onStart()
        started = true
        Tracker.listener = { refresh() }
        MusicPlayer.listener = { updateMusicUi(true) }
        ContextCompat.registerReceiver(this, provReceiver, IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        startGpsMonitor()
        // Pertama kali dibuka: minta izin lokasi lalu cari posisi otomatis
        if (!hasLocPerm() && !prefs.getBoolean("asked_loc", false)) autoLocate(false)
        else if (!centeredOnce) autoLocate(false)
        ticker.removeCallbacks(tick)
        ticker.post(tick)
        refresh()
        updateMusicUi(true)
        updateMusicStatus()
    }

    override fun onStop() {
        started = false
        ticker.removeCallbacks(tick)
        stopGpsMonitor()
        try { unregisterReceiver(provReceiver) } catch (_: Exception) {}
        Tracker.listener = null
        MusicPlayer.listener = null
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        map.onResume()
        if (bottomBar.selected == 3) fillActivity()
    }

    override fun onPause() {
        map.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
