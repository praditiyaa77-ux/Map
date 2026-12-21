package com.emy.cycling

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polyline
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DetailActivity : AppCompatActivity() {
    private var map: MapView? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val pal = Pal(this)
        val id = intent.getLongExtra("id", -1L)
        val tripId = id
        val db = Db(this)
        val trip = db.trip(id)
        if (trip == null) { finish(); return }
        val pts = db.points(id)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(chip("←", pal).apply {
            background = rounded(pal.card, 20)
            setOnClickListener { finish() }
        })
        val df = SimpleDateFormat("EEE, d MMM yyyy · HH:mm", Locale("id", "ID"))
        head.addView(tv(df.format(Date(trip.start)), 17f, pal.text, true), lp(0, WRAP, 1f, 8))
        col.addView(head, lp(MATCH, WRAP, 0f, 4))

        // Kartu utama
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card, 24)
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        hero.addView(tv("JARAK", 12f, pal.sub, true))
        hero.addView(tv(fmtKm(trip.distanceM) + " km", 44f, pal.text, true))
        hero.addView(tv(fmtDur(trip.durationSec) + " · rata-rata " + fmt1(trip.avgKmh) + " km/h", 14f, pal.sub))
        col.addView(hero, lp(MATCH, WRAP, 0f, 4))

        fun sc(label: String, v: String) = StatCard(this, pal, label).apply { value.text = v }
        col.addView(row(sc("Max speed", fmt1(trip.maxKmh)), sc("Kalori (kcal)", trip.kcal.toString())))
        col.addView(row(sc("Naik (m)", trip.ascent.toInt().toString()), sc("Turun (m)", trip.descent.toInt().toString())))

        // Grafik kecepatan
        val chartCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card, 20)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        chartCard.addView(tv("GRAFIK KECEPATAN", 11f, pal.sub, true))
        chartCard.addView(LineChart(this, pts.map { it.speedKmh }, pal.accent, pal.sub), lp(MATCH, dp(140), 0f, 0))
        col.addView(chartCard, lp(MATCH, WRAP, 0f, 4))

        // Peta rute
        val geo = pts.map { GeoPoint(it.lat, it.lon) }
        val m = MapView(this).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(15.0)
            if (geo.isNotEmpty()) controller.setCenter(geo[0])
            background = rounded(pal.card, 20)
            clipToOutline = true
            lockParentScroll()
        }
        val pl = Polyline(m).apply {
            setPoints(geo)
            outlinePaint.color = pal.accent
            outlinePaint.strokeWidth = 12f
        }
        m.overlays.add(pl)
        if (geo.size > 1) m.post { m.zoomToBoundingBox(BoundingBox.fromGeoPoints(geo), false, 80) }
        map = m
        col.addView(m, lp(MATCH, dp(280), 0f, 4))

        val bFollow = btn("Ikuti rute ini", pal.card, pal.text).apply {
            setOnClickListener {
                startActivity(
                    Intent(this@DetailActivity, MainActivity::class.java)
                        .putExtra("route_id", tripId)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
                finish()
            }
        }
        col.addView(bFollow, lp(MATCH, WRAP, 0f, 4))

        val bExport = btn("Export GPX", pal.accent, pal.onAccent).apply {
            setOnClickListener { exportGpx(trip, pts) }
        }
        val bDel = btn("Hapus", pal.card2, pal.danger).apply {
            setOnClickListener {
                AlertDialog.Builder(this@DetailActivity)
                    .setTitle("Hapus perjalanan ini?")
                    .setPositiveButton("Hapus") { _, _ -> db.delete(tripId); finish() }
                    .setNegativeButton("Batal", null)
                    .show()
            }
        }
        col.addView(row(bExport, bDel))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        root.addView(ScrollView(this).apply { addView(col) }, lp(MATCH, 0, 1f))
        setContentView(root)
        edgeToEdge(root, pal)
    }

    private fun exportGpx(trip: Trip, pts: List<Pt>) {
        val dir = File(cacheDir, "gpx").apply { mkdirs() }
        val name = "emy_cycling_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date(trip.start)) + ".gpx"
        val f = File(dir, name)
        f.writeText(Gpx.build(trip, pts))
        val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/gpx+xml"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "Export GPX"))
    }

    override fun onResume() { super.onResume(); map?.onResume() }
    override fun onPause() { map?.onPause(); super.onPause() }
}
