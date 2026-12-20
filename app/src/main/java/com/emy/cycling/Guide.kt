package com.emy.cycling

import android.location.Location

fun cardinal(b: Float): String {
    val n = ((b % 360f) + 360f) % 360f
    return arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[((n + 22.5f) / 45f).toInt() % 8]
}

/** Rute panduan: dari riwayat atau hasil pencarian rute A -> T. */
object Guide {
    class RawMan(val lat: Double, val lon: Double, val text: String)
    class Man(val idx: Int, val text: String)

    var pts: List<Pt> = emptyList()
    var mans: List<Man> = emptyList()
    var durSec = 0.0
    var idx = 0
    var offM = 0.0
    var remainM = 0.0
    var totalM = 0.0
    var aheadBearing = 0f
    var arrived = false
    private var cum = DoubleArray(0)

    val active: Boolean get() = pts.size > 1

    private fun d(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val r = FloatArray(1)
        Location.distanceBetween(aLat, aLon, bLat, bLon, r)
        return r[0].toDouble()
    }

    fun set(list: List<Pt>) {
        pts = list
        mans = emptyList()
        durSec = 0.0
        cum = DoubleArray(list.size)
        for (i in 1 until list.size) cum[i] = cum[i - 1] + d(list[i - 1].lat, list[i - 1].lon, list[i].lat, list[i].lon)
        totalM = if (list.isEmpty()) 0.0 else cum[list.size - 1]
        restart()
    }

    /** Rute hasil routing: ada instruksi belokan dan estimasi waktu. */
    fun setRoute(list: List<Pt>, raws: List<RawMan>, dur: Double) {
        set(list)
        durSec = dur
        var from = 0
        val out = ArrayList<Man>()
        for (r in raws) {
            var best = from
            var bd = Double.MAX_VALUE
            val end = minOf(list.size - 1, from + 600)
            for (i in from..end) {
                val x = d(r.lat, r.lon, list[i].lat, list[i].lon)
                if (x < bd) { bd = x; best = i }
            }
            out.add(Man(best, r.text))
            from = best
        }
        mans = out
    }

    fun restart() {
        idx = 0; arrived = false; offM = 0.0; remainM = totalM
    }

    fun clear() {
        pts = emptyList(); mans = emptyList(); durSec = 0.0
        cum = DoubleArray(0); totalM = 0.0
        restart()
    }

    fun nextMan(): Man? = mans.firstOrNull { it.idx > idx }
    fun distTo(m: Man): Double = cum[m.idx] - cum[idx]
    fun etaSec(): Double = if (durSec > 0 && totalM > 0) durSec * remainM / totalM else 0.0

    fun update(lat: Double, lon: Double) {
        if (!active) return
        var best = idx
        var bd = Double.MAX_VALUE
        val end = minOf(pts.size - 1, idx + 300)
        for (i in idx..end) {
            val x = d(lat, lon, pts[i].lat, pts[i].lon)
            if (x < bd) { bd = x; best = i }
        }
        if (bd > 150) {
            for (i in pts.indices) {
                val x = d(lat, lon, pts[i].lat, pts[i].lon)
                if (x < bd) { bd = x; best = i }
            }
        }
        idx = best
        offM = bd
        remainM = totalM - cum[idx]
        var j = idx
        while (j < pts.size - 1 && cum[j] - cum[idx] < 100) j++
        val r = FloatArray(2)
        Location.distanceBetween(lat, lon, pts[j].lat, pts[j].lon, r)
        aheadBearing = (r[1] + 360f) % 360f
        if (remainM < 30) arrived = true
    }
}
