package com.emy.cycling

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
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
import java.util.Locale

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
    private lateinit var navCard: LinearLayout
    private lateinit var navLine1: TextView
    private lateinit var navLine2: TextView
    private lateinit var line: Polyline
    private lateinit var guideLine: Polyline
    private lateinit var marker: Marker
    private lateinit var destMarker: Marker
    private lateinit var aMarker: Marker
    private var dest: GeoPoint? = null
    private var origin: GeoPoint? = null
    private var routing = false
    private var pendingRoute = false
    private var lastReroute = 0L
    private var drawn = 0
    private var guideShown: List<Pt>? = null
    private var wasOff = false
    private var arrivedShown = false

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            if (pendingRoute) { pendingRoute = false; requestRoute() } else startTracking()
        } else {
            pendingRoute = false
            toast("Izin lokasi diperlukan untuk GPS tracking")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pal = Pal(this)
        val prefs = getSharedPreferences("emy", MODE_PRIVATE)
        Tracker.weightKg = prefs.getFloat("weight", 70f)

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

        // Menu atas
        val tools = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        tools.addView(chip("Riwayat", pal).apply {
            setOnClickListener { startActivity(Intent(this@MainActivity, HistoryActivity::class.java)) }
        }, lp(WRAP, WRAP, 0f, 2))
        tools.addView(chip("Tema", pal).apply {
            setOnClickListener {
                val next = (prefs.getInt("theme", 0) + 1) % 3
                prefs.edit().putInt("theme", next).apply()
                toast(arrayOf("Tema: ikuti sistem", "Tema: terang", "Tema: gelap")[next])
                AppCompatDelegate.setDefaultNightMode(themeMode(next))
            }
        }, lp(WRAP, WRAP, 0f, 2))
        tools.addView(chip("Berat", pal).apply { setOnClickListener { askWeight() } }, lp(WRAP, WRAP, 0f, 2))
        tools.addView(chip("Peta offline", pal).apply { setOnClickListener { downloadOffline() } }, lp(WRAP, WRAP, 0f, 2))
        col.addView(tools, lp(MATCH, WRAP, 0f, 2))

        val tools3 = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        tools3.addView(chip("Cari tujuan (T)", pal).apply { setOnClickListener { searchDest() } }, lp(WRAP, WRAP, 0f, 2))
        tools3.addView(tv("atau tekan lama di peta", 12f, pal.sub), lp(WRAP, WRAP, 0f, 6))
        col.addView(tools3, lp(MATCH, WRAP, 0f, 2))

        val tools2 = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        tools2.addView(CheckBox(this).apply {
            text = "Auto pause"; setTextColor(pal.text)
            isChecked = prefs.getBoolean("auto_pause", true)
            setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean("auto_pause", v).apply() }
        }, lp(WRAP, WRAP, 0f, 2))
        col.addView(tools2, lp(MATCH, WRAP, 0f, 2))

        // Kartu navigasi rute
        navCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            visibility = View.GONE
        }
        navLine1 = tv("", 16f, pal.accent, true)
        navLine2 = tv("", 13f, pal.sub)
        val navRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val navTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        navTexts.addView(navLine1); navTexts.addView(navLine2)
        navRow.addView(navTexts, lp(0, WRAP, 1f))
        navRow.addView(chip("Batal rute", pal).apply {
            setOnClickListener {
                clearRoute()
            }
        })
        navCard.addView(navRow)
        col.addView(navCard, lp(MATCH, WRAP, 0f, 4))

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
        guideLine = Polyline(map)
        line = Polyline(map)
        guideLine.outlinePaint.color = 0xFF2979FF.toInt()
        guideLine.outlinePaint.strokeWidth = 10f
        map.overlays.add(MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean = false
            override fun longPressHelper(p: GeoPoint?): Boolean {
                if (p == null) return false
                pickPoint(p)
                return true
            }
        }))
        map.overlays.add(guideLine)
        line.outlinePaint.color = pal.accent
        line.outlinePaint.strokeWidth = 12f
        map.overlays.add(line)
        marker = Marker(map).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            isEnabled = false
        }
        aMarker = Marker(map).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            title = "A · Titik awal"
            isEnabled = false
        }
        destMarker = Marker(map).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            title = "T · Tujuan"
            isEnabled = false
        }
        map.overlays.add(aMarker)
        map.overlays.add(destMarker)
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

        handleIntent(intent)
    }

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
        dest = null; origin = null
        destMarker.isEnabled = false; aMarker.isEnabled = false
        Guide.set(list)
        wasOff = false; arrivedShown = false
        val geo = list.map { GeoPoint(it.lat, it.lon) }
        map.post { map.zoomToBoundingBox(BoundingBox.fromGeoPoints(geo), false, 80) }
        refresh()
    }

    private fun hasLocPerm() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun clearRoute() {
        Guide.clear(); dest = null; origin = null
        destMarker.isEnabled = false; aMarker.isEnabled = false
        wasOff = false; arrivedShown = false
        refresh()
    }

    private fun pickPoint(p: GeoPoint) {
        AlertDialog.Builder(this)
            .setTitle("Pilih titik di peta")
            .setItems(arrayOf("Jadikan tujuan (T)", "Jadikan titik awal (A)")) { _, w ->
                if (w == 0) setDestination(p) else setOrigin(p)
            }
            .show()
    }

    private fun setOrigin(p: GeoPoint) {
        if (Tracker.running) { toast("Titik awal tidak bisa diubah saat bersepeda"); return }
        origin = p
        aMarker.position = p
        aMarker.isEnabled = true
        map.invalidate()
        if (dest != null) requestRoute() else toast("Titik awal (A) dipilih. Sekarang pilih tujuan (T).")
    }

    private fun setDestination(p: GeoPoint) {
        dest = p
        destMarker.position = p
        destMarker.isEnabled = true
        map.invalidate()
        requestRoute()
    }

    private fun searchDest() {
        val et = EditText(this).apply {
            hint = "Nama tempat atau alamat"
            setSingleLine()
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }
        AlertDialog.Builder(this)
            .setTitle("Cari tujuan")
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
                                .setTitle("Pilih tujuan")
                                .setItems(list.map { it.name.take(90) }.toTypedArray()) { _, i ->
                                    val g = GeoPoint(list[i].lat, list[i].lon)
                                    map.controller.animateTo(g)
                                    setDestination(g)
                                }
                                .show()
                        }
                    }
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Hitung rute dari titik awal (A manual atau lokasi saat ini) ke tujuan (T). */
    private fun requestRoute() {
        if (dest == null || routing) return
        val o = if (Tracker.running) null else origin
        if (o != null) { routeFrom(o.latitude, o.longitude, true); return }
        if (Tracker.hasFix) { routeFrom(Tracker.lat, Tracker.lon, !Tracker.running); return }
        if (!hasLocPerm()) {
            pendingRoute = true
            permLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        currentLocation { lat, lon -> routeFrom(lat, lon, true) }
    }

    @SuppressLint("MissingPermission")
    private fun currentLocation(cb: (Double, Double) -> Unit) {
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
            if (last != null) cb(last.latitude, last.longitude) else toast("Aktifkan GPS/Lokasi dulu")
            return
        }
        toast("Mencari lokasi awal…")
        val cancel: android.os.CancellationSignal? = null
        LocationManagerCompat.getCurrentLocation(lm, prov, cancel, ContextCompat.getMainExecutor(this)) { loc: Location? ->
            if (loc != null) cb(loc.latitude, loc.longitude)
            else if (last != null) cb(last.latitude, last.longitude)
            else toast("Lokasi tidak ditemukan")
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
                wasOff = false; arrivedShown = false
                if (zoom) {
                    val geo = res.pts.map { GeoPoint(it.lat, it.lon) }
                    map.post { map.zoomToBoundingBox(BoundingBox.fromGeoPoints(geo), false, 80) }
                }
                refresh()
            }
        }
    }

    private fun askWeight() {
        val prefs = getSharedPreferences("emy", MODE_PRIVATE)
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
                    toast("Tersimpan")
                } else toast("Masukkan 30–200 kg")
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun downloadOffline() {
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
        wasOff = false; arrivedShown = false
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
        cHead.value.text = if (t.hasFix) cardinal(t.bearing) else "-"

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
            else -> "GPS tracking aktif · akurasi ±%d m".format(Locale.US, t.accuracy.toInt())
        }

        btnStart.visibility = if (t.running) View.GONE else View.VISIBLE
        runRow.visibility = if (t.running) View.VISIBLE else View.GONE
        btnPause.text = if (t.paused) "LANJUT" else "PAUSE"

        // Rute panduan
        if (Guide.pts !== guideShown) {
            guideLine.setPoints(Guide.pts.map { GeoPoint(it.lat, it.lon) })
            guideShown = Guide.pts
        }
        if (Guide.active) {
            navCard.visibility = View.VISIBLE
            val etaTxt = if (Guide.etaSec() > 0) " · ±" + fmtEta(Guide.etaSec()) else ""
            if (!t.running) {
                navLine1.setTextColor(pal.accent)
                navLine1.text = (if (dest != null) "Rute ke tujuan · " else "Rute dipilih · ") + fmtDist(Guide.totalM) + etaTxt
                navLine2.text = "Tekan MULAI untuk mulai navigasi (garis biru)"
            } else if (Guide.arrived) {
                navLine1.setTextColor(pal.accent)
                navLine1.text = "Tiba di tujuan"
                navLine2.text = "Tekan FINISH untuk menyimpan perjalanan"
                if (!arrivedShown) { arrivedShown = true; toast("Tiba di tujuan") }
            } else {
                val off = Guide.offM > 50
                val nm = Guide.nextMan()
                navLine1.setTextColor(if (off) pal.danger else pal.accent)
                navLine1.text = when {
                    off && dest != null -> "Keluar jalur %d m — menghitung ulang…".format(Locale.US, Guide.offM.toInt())
                    off -> "Keluar jalur %d m — menuju arah %s".format(Locale.US, Guide.offM.toInt(), cardinal(Guide.aheadBearing))
                    nm != null -> nm.text + " · " + fmtDist(Guide.distTo(nm))
                    else -> "Di jalur — lanjut arah " + cardinal(Guide.aheadBearing)
                }
                navLine2.text = "Sisa " + fmtDist(Guide.remainM) + etaTxt
                if (off && !wasOff) toast("Keluar jalur")
                wasOff = off
                // Hitung ulang otomatis jika menyimpang jauh (maks. sekali per 30 detik)
                val now = System.currentTimeMillis()
                if (dest != null && Guide.offM > 100 && !routing && now - lastReroute > 30000 && t.hasFix) {
                    lastReroute = now
                    routeFrom(t.lat, t.lon, false)
                }
            }
        } else {
            navCard.visibility = View.GONE
        }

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
