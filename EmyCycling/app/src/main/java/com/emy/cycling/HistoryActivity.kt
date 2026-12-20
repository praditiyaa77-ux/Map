package com.emy.cycling

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class HistoryActivity : AppCompatActivity() {
    private lateinit var pal: Pal
    private lateinit var col: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        pal = Pal(this)
        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }
        val root = ScrollView(this).apply { setBackgroundColor(pal.bg); addView(col) }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        col.removeAllViews()
        build()
    }

    private fun summary(title: String, list: List<Trip>): LinearLayout {
        val km = list.sumOf { it.distanceM }
        val sec = list.sumOf { it.durationSec }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(pal.card)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        box.addView(tv(title, 11f, pal.sub))
        box.addView(tv("%.1f km".format(Locale.US, km / 1000.0), 22f, pal.text, true))
        box.addView(tv("${fmtDur(sec)} · ${list.size} perjalanan", 12f, pal.sub))
        return box
    }

    private fun build() {
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(chip("←", pal).apply { setOnClickListener { finish() } })
        head.addView(tv("Riwayat & Statistik", 20f, pal.text, true), lp(0, WRAP, 1f, 8))
        col.addView(head, lp(MATCH, WRAP, 0f, 4))

        val trips = Db(this).trips()
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val today = cal.timeInMillis
        val dayMs = 86400000L
        val weekStart = today - 6 * dayMs
        cal.set(Calendar.DAY_OF_MONTH, 1)
        val monthStart = cal.timeInMillis

        col.addView(row(
            summary("7 HARI TERAKHIR", trips.filter { it.start >= weekStart }),
            summary("BULAN INI", trips.filter { it.start >= monthStart })
        ))

        val perDay = FloatArray(7)
        val labels = ArrayList<String>()
        val dayFmt = SimpleDateFormat("EEE", Locale("id", "ID"))
        for (i in 0..6) labels.add(dayFmt.format(Date(weekStart + i * dayMs)))
        trips.forEach {
            val idx = ((it.start - weekStart) / dayMs).toInt()
            if (idx in 0..6) perDay[idx] += (it.distanceM / 1000.0).toFloat()
        }
        col.addView(tv("Jarak per hari (km)", 13f, pal.sub), lp(MATCH, WRAP, 0f, 4))
        col.addView(BarChart(this, perDay, labels, pal.accent, pal.sub), lp(MATCH, dp(150), 0f, 4))

        col.addView(tv("Semua perjalanan", 15f, pal.text, true), lp(MATCH, WRAP, 0f, 4))
        if (trips.isEmpty()) {
            col.addView(tv("Belum ada perjalanan. Mulai bersepeda dulu!", 14f, pal.sub), lp(MATCH, WRAP, 0f, 4))
        }
        val df = SimpleDateFormat("EEE, d MMM yyyy · HH:mm", Locale("id", "ID"))
        for (t in trips) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(pal.card)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                setOnClickListener { startActivity(Intent(this@HistoryActivity, DetailActivity::class.java).putExtra("id", t.id)) }
            }
            item.addView(tv(df.format(Date(t.start)), 14f, pal.text, true))
            item.addView(tv("${fmtKm(t.distanceM)} km · ${fmtDur(t.durationSec)} · avg ${fmt1(t.avgKmh)} km/h", 13f, pal.sub))
            col.addView(item, lp(MATCH, WRAP, 0f, 4))
        }
    }
}
