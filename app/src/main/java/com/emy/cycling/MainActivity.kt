package com.emy.cycling

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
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
import org.osmdroid.tileprovider.cachemanager.CacheManager
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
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
    private lateinit var marker: Marker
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
    private var centeredOnce = false
    private var pendingAfterPerm: (() -> Unit)? = null

    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            val a = pendingAfterPerm
            pendingAfterPerm = null
            if (a != null) a() else startTracking()
        } else {
            pendingAfterPerm = null
            toast("Izin lokasi diperlukan untuk GPS tracking")
        }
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
        pages.add(buildActivityPage())
        pages.add(buildSettingsPage())
        pages.forEach { content.addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }

        bottomBar = BottomBar(this, pal, listOf("Dashboard", "Peta", "Aktivitas", "Pengaturan")) { showTab(it) }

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

        showTab(prefs.getInt("tab", 0))
        updatePlanner()
        handleIntent(intent)
    }

    // ------------------------------------------------------------------ halaman

    private fun showTab(i: Int) {
        pages.forEachIndexed { k, v -> v.visibility = if (k == i) View.VISIBLE else View.GONE }
        bottomBar.selected = i
        prefs.edit().putInt("tab", i).apply()
        if (i == 1 && !centeredOnce && !Tracker.hasFix && hasLocPerm()) {
            currentLocation(true) { lat, lon ->
                map.controller.setCenter(GeoPoint(lat, lon))
                showMe(lat, lon)
                centeredOnce = true
            }
        }
        if (i == 2) fillActivity()
        if (i == 3) fillSettings()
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
        col.addView(gps, lp(MATCH, WRAP, 0f, 4))

        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(ScrollView(this).apply { addView(col) }, lp(MATCH, 0, 1f))
        dashCtl = Controls(this, pal, { requestStart() }, { Tracker.togglePause() }, { confirmFinish() })
        page.addView(dashCtl, lp(MATCH, WRAP, 0f, 8))
        return page
    }

    private fun fab(label: String, onClick: () -> Unit): TextView =
        tv(label, 20f, pal.text, true, Gravity.CENTER).apply {
            background = rounded(pal.card, 24)
            setOnClickListener { onClick() }
        }

    private fun buildMapPage(): View {
        val f = FrameLayout(this)
        map = MapView(this).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(17.0)
            controller.setCenter(GeoPoint(-6.2, 106.8))
            setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_MOVE) follow = false; false }
        }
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
        marker = Marker(map).apply {
            icon = Icons.dot(this@MainActivity)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            title = "Posisi Anda"
            isEnabled = false
        }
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
        fabs.addView(fab("◎") { follow = true; recenter() }, lp(dp(48), dp(48), 0f, 4))
        fabs.addView(fab("↓") { downloadOffline() }, lp(dp(48), dp(48), 0f, 4))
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
        aText = tv("Lokasi Anda", 15f, pal.text, true)
        aRow.addView(aText, lp(0, WRAP, 1f, 10))

        val dRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            setOnClickListener { chooseT() }
        }
        dRow.addView(ImageView(this).apply { setImageDrawable(Icons.pin(this@MainActivity, 22, 30)) }, lp(dp(28), dp(30), 0f, 0))
        dText = tv("Pilih tujuan", 15f, pal.sub, true)
        dRow.addView(dText, lp(0, WRAP, 1f, 10))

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
            settingRow("Unduh peta offline", "Buka tab Peta, atur area, lalu tekan tombol ↓", valueText("›")) {
                showTab(1)
                toast("Geser/zoom peta ke area yang diinginkan, lalu tekan tombol ↓")
            }
        ), lp(MATCH, WRAP, 0f, 4))

        setCol.addView(section("TENTANG"))
        setCol.addView(card(
            settingRow("Emy Cycling", "GPS tracking · rute · riwayat · export GPX", valueText("v1.3.0"))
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
        aText.text = originLabel ?: "Lokasi Anda"
        dText.text = destLabel ?: "Pilih tujuan"
        dText.setTextColor(if (destLabel == null) pal.sub else pal.text)
    }

    private fun clearRoute() {
        Guide.clear()
        dest = null; origin = null; destLabel = null; originLabel = null; pickMode = 0
        destMarker.isEnabled = false
        aMarker.isEnabled = false
        wasOff = false; arrivedShown = false; lastVoiceKey = -1
        updatePlanner()
        refresh()
    }

    private fun chooseA() {
        AlertDialog.Builder(this)
            .setTitle("Titik awal (A)")
            .setItems(arrayOf("Lokasi saya", "Cari tempat", "Pilih di peta")) { _, w ->
                if (w == 0) {
                    origin = null; originLabel = null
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
        updatePlanner()
        map.invalidate()
        if (dest != null) requestRoute() else toast("Titik awal (A) dipilih. Sekarang pilih tujuan (T).")
    }

    private fun setDestination(p: GeoPoint, label: String) {
        dest = p
        destLabel = label
        destMarker.position = p
        destMarker.isEnabled = true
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
            origin = d; originLabel = destLabel
            dest = o; destLabel = ol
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
                    origin = d; originLabel = destLabel
                    dest = me; destLabel = "Lokasi Anda"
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
    }

    private fun recenter() {
        map.controller.setZoom(17.0)
        if (Tracker.hasFix) {
            map.controller.animateTo(GeoPoint(Tracker.lat, Tracker.lon))
        } else {
            withLocPerm {
                currentLocation(false) { lat, lon ->
                    showMe(lat, lon)
                    map.controller.animateTo(GeoPoint(lat, lon))
                }
            }
        }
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

    private fun downloadOffline() {
        if (map.width == 0) { toast("Buka tab Peta dulu"); return }
        val vb = map.boundingBox
        val padLat = (vb.latNorth - vb.latSouth) * 1.5
        val padLon = (vb.lonEast - vb.lonWest) * 1.5
        val box = BoundingBox(
            (vb.latNorth + padLat).coerceAtMost(85.0),
            (vb.lonEast + padLon).coerceAtMost(180.0),
            (vb.latSouth - padLat).coerceAtLeast(-85.0),
            (vb.lonWest - padLon).coerceAtLeast(-180.0)
        )
        val cm = CacheManager(map)
        var zMax = 17
        while (zMax > 13 && cm.possibleTilesInArea(box, 13, zMax) > 1500) zMax--
        val total = cm.possibleTilesInArea(box, 13, zMax)
        if (total > 1500) { toast("Area terlalu luas, zoom in dulu"); return }
        AlertDialog.Builder(this)
            .setTitle("Unduh peta offline?")
            .setMessage("Sekitar $total tile (zoom 13–$zMax) untuk area di sekitar peta yang terlihat. Butuh internet.")
            .setPositiveButton("Unduh") { _, _ ->
                cm.downloadAreaAsync(this, box, 13, zMax, object : CacheManager.CacheManagerCallback {
                    override fun onTaskComplete() { toast("Peta offline selesai diunduh") }
                    override fun onTaskFailed(errors: Int) { toast("Selesai dengan $errors tile gagal") }
                    override fun updateProgress(progress: Int, currentZoomLevel: Int, zoomMin: Int, zoomMax: Int) {}
                    override fun downloadStarted() { toast("Mengunduh peta…") }
                    override fun setPossibleTilesInArea(total: Int) {}
                })
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // ------------------------------------------------------------------ perekaman

    private fun requestStart() {
        val perms = ArrayList<String>()
        perms.add(Manifest.permission.ACCESS_FINE_LOCATION)
        perms.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        val need = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (need.isEmpty()) startTracking() else permLauncher.launch(need.toTypedArray())
    }

    private fun startTracking() {
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            toast("Aktifkan GPS/Lokasi dulu"); return
        }
        if (Tracker.running) return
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
            t.reset(); refresh(); return
        }
        val trip = Trip(0, t.startTime, t.movingSec.toLong(), t.distanceM, t.maxKmh, t.avgKmh, t.kcal, t.ascent, t.descent)
        val id = Db(this).saveTrip(trip, ArrayList(t.points))
        t.reset(); Guide.restart(); refresh()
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

        badge.text = when {
            !t.running -> "GPS IDLE"
            t.accuracy < 0 -> "MENCARI GPS…"
            else -> "GPS ACTIVE"
        }
        badge.setTextColor(if (t.running) pal.accent else pal.sub)
        gpsLevel.text = when {
            !t.running || t.accuracy < 0 -> "-"
            t.accuracy <= 10 -> "Strong"
            t.accuracy <= 20 -> "Medium"
            else -> "Weak"
        }
        gpsInfo.text = when {
            !t.running -> "GPS belum aktif"
            t.accuracy < 0 -> "Menunggu sinyal GPS…"
            else -> "GPS tracking aktif · akurasi ±%d m · arah %s".format(Locale.US, t.accuracy.toInt(), cardinal(t.bearing))
        }

        dashCtl.update(t.running, t.paused)
        mapCtl.update(t.running, t.paused)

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
            marker.isEnabled = true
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
        Tracker.listener = { refresh() }
        refresh()
    }

    override fun onStop() {
        Tracker.listener = null
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        map.onResume()
        if (bottomBar.selected == 2) fillActivity()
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
