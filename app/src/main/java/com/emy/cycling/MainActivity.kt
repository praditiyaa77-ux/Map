package com.emy.cycling

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

class MainActivity : AppCompatActivity() {
    private lateinit var pal: Pal
    private lateinit var speed: TextView
    private lateinit var status: TextView
    private lateinit var badge: TextView
    private lateinit var cDist: StatCard
    private lateinit var cDur: StatCard
    private lateinit var cMax: StatCard
    private lateinit var cAvg: StatCard
    private lateinit var cKcal: StatCard
    private lateinit var cAsc: StatCard
    private lateinit var cHead: StatCard
    private lateinit var gpsLevel: TextView
    private lateinit var gpsInfo: TextView
    private lateinit var map: MapView
    private lateinit var btnStart: Button
    private lateinit var btnPause: Button
    private lateinit var runRow: LinearLayout
    private val line = Polyline()
    private lateinit var marker: Marker
    private var drawn = 0

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.ACCESS_FINE_LOCATION] == true) startTracking()
        else toast("Izin lokasi diperlukan untuk GPS tracking")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pal = Pal(this)
        val prefs = getSharedPreferences("emy", MODE_PRIVATE)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        // Header
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(tv("EMY CYCLING", 20f, pal.text, true), lp(0, WRAP, 1f))
        badge = tv("GPS IDLE", 12f, pal.accent, true, Gravity.CENTER).apply {
            background = rounded(0x2200AA44, 20)
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        head.addView(badge)
        col.addView(head, lp(MATCH, WRAP, 0f, 4))

        val tools = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val bHist = chip("Riwayat", pal).apply { setOnClickListener { startActivity(Intent(this@MainActivity, HistoryActivity::class.java)) } }
        val bTheme = chip("Tema", pal).apply {
            setOnClickListener {
                val next = (prefs.getInt("theme", 0) + 1) % 3
                prefs.edit().putInt("theme", next).apply()
                toast(arrayOf("Tema: ikuti sistem", "Tema: terang", "Tema: gelap")[next])
                AppCompatDelegate.setDefaultNightMode(themeMode(next))
            }
        }
        val cbAuto = CheckBox(this).apply {
            text = "Auto pause"; setTextColor(pal.text)
            isChecked = prefs.getBoolean("auto_pause", true)
            setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean("auto_pause", v).apply() }
        }
        tools.addView(bHist, lp(WRAP, WRAP, 0f, 2))
        tools.addView(bTheme, lp(WRAP, WRAP, 0f, 2))
        tools.addView(cbAuto, lp(WRAP, WRAP, 0f, 2))
        col.addView(tools, lp(MATCH, WRAP, 0f, 4))

        // Kecepatan
        speed = tv("0.0", 72f, pal.accent, true, Gravity.CENTER)
        status = tv("KM/H — KECEPATAN SAAT INI", 14f, pal.sub, true, Gravity.CENTER)
        col.addView(speed, lp(MATCH, WRAP, 0f, 0))
        col.addView(status, lp(MATCH, WRAP, 0f, 4))

        cDist = StatCard(this, pal, "Jarak (km)")
        cDur = StatCard(this, pal, "Durasi")
        cMax = StatCard(this, pal, "Max speed")
        cAvg = StatCard(this, pal, "Avg speed")
        cKcal = StatCard(this, pal, "Kalori", 20f)
        cAsc = StatCard(this, pal, "Naik (m)", 20f)
        cHead = StatCard(this, pal, "Arah", 20f)
        col.addView(row(cDist, cDur))
        col.addView(row(cMax, cAvg))
        col.addView(row(cKcal, cAsc, cHead))

        // GPS card
        val gps = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val gr = LinearLayout(this)
        gr.addView(tv("GPS Signal", 16f, pal.text, true), lp(0, WRAP, 1f))
        gpsLevel = tv("-", 14f, pal.accent)
        gr.addView(gpsLevel)
        gpsInfo = tv("GPS belum aktif", 13f, pal.sub)
        gps.addView(gr); gps.addView(gpsInfo)
        col.addView(gps, lp(MATCH, WRAP, 0f, 4))

        // Peta
        map = MapView(this).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(17.0)
            controller.setCenter(GeoPoint(-6.2, 106.8))
            lockParentScroll()
        }
        line.outlinePaint.color = pal.accent
        line.outlinePaint.strokeWidth = 12f
        map.overlays.add(line)
        marker = Marker(map).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            isEnabled = false
        }
        map.overlays.add(marker)
        col.addView(map, lp(MATCH, dp(260), 0f, 4))

        val scroll = ScrollView(this).apply { addView(col) }

        // Tombol bawah
        btnStart = btn("MULAI", pal.accent, pal.onAccent).apply { setOnClickListener { requestStart() } }
        btnPause = btn("PAUSE", pal.card, pal.text).apply { setOnClickListener { Tracker.togglePause() } }
        val btnFinish = btn("FINISH", pal.danger, 0xFFFFFFFF.toInt()).apply { setOnClickListener { confirmFinish() } }
        runRow = LinearLayout(this)
        runRow.addView(btnPause, lp(0, WRAP, 1f, 4))
        runRow.addView(btnFinish, lp(0, WRAP, 1f, 4))
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(12))
        }
        bottom.addView(btnStart, lp(MATCH, WRAP, 0f, 4))
        bottom.addView(runRow)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        root.addView(scroll, lp(MATCH, 0, 1f))
        root.addView(bottom, lp(MATCH, WRAP))
        setContentView(root)
    }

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
        t.reset(); refresh()
        startActivity(Intent(this, DetailActivity::class.java).putExtra("id", id))
    }

    private fun refresh() {
        val t = Tracker
        speed.text = fmt1(if (t.running) t.curKmh else 0f)
        status.text = when {
            !t.running -> "KM/H — KECEPATAN SAAT INI"
            t.paused -> "DIJEDA"
            t.autoPaused -> "AUTO PAUSE — BERHENTI"
            else -> "KM/H — KECEPATAN SAAT INI"
        }
        cDist.value.text = fmtKm(t.distanceM)
        cDur.value.text = fmtDur(t.movingSec.toLong())
        cMax.value.text = fmt1(t.maxKmh)
        cAvg.value.text = fmt1(t.avgKmh)
        cKcal.value.text = t.kcal.toString()
        cAsc.value.text = t.ascent.toInt().toString()
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        cHead.value.text = if (t.hasFix) dirs[(((t.bearing + 22.5f) / 45f).toInt()) % 8] else "-"

        badge.text = when {
            !t.running -> "GPS IDLE"
            t.accuracy < 0 -> "MENCARI GPS…"
            else -> "GPS ACTIVE"
        }
        gpsLevel.text = when {
            !t.running || t.accuracy < 0 -> "-"
            t.accuracy <= 10 -> "Strong"
            t.accuracy <= 20 -> "Medium"
            else -> "Weak"
        }
        gpsInfo.text = when {
            !t.running -> "GPS belum aktif"
            t.accuracy < 0 -> "Menunggu sinyal GPS…"
            else -> "GPS tracking aktif · akurasi ±%d m".format(t.accuracy.toInt())
        }

        btnStart.visibility = if (t.running) android.view.View.GONE else android.view.View.VISIBLE
        runRow.visibility = if (t.running) android.view.View.VISIBLE else android.view.View.GONE
        btnPause.text = if (t.paused) "LANJUT" else "PAUSE"

        if (t.points.size < drawn) { line.setPoints(ArrayList<GeoPoint>()); drawn = 0 }
        var changed = false
        while (drawn < t.points.size) {
            val p = t.points[drawn]
            line.addPoint(GeoPoint(p.lat, p.lon)); drawn++; changed = true
        }
        if (t.hasFix) {
            val g = GeoPoint(t.lat, t.lon)
            marker.position = g
            marker.isEnabled = true
            if (changed || drawn == 0) map.controller.animateTo(g)
        } else marker.isEnabled = false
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

    override fun onResume() { super.onResume(); map.onResume() }
    override fun onPause() { map.onPause(); super.onPause() }
}
