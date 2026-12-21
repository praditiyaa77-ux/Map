package com.emy.cycling

import android.location.Location
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/** Routing (OSRM profil sepeda, FOSSGIS) dan pencarian tempat (Nominatim). Butuh internet. */
object Router {
    class Result(val pts: List<Pt>, val mans: List<Guide.RawMan>, val distM: Double, val durSec: Double)
    class Place(val name: String, val lat: Double, val lon: Double)
    /** Alamat ringkas ala Google Maps: title = nama jalan, full = "Jalan, Kelurahan, Kota". */
    class Addr(val title: String, val full: String)

    private val main = Handler(Looper.getMainLooper())

    private fun http(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 20000
        c.setRequestProperty("User-Agent", "EmyCycling/1.2 (Android)")
        try {
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    fun fetch(aLat: Double, aLon: Double, bLat: Double, bLon: Double, done: (Result?, String?) -> Unit) {
        Thread {
            var res: Result? = null
            var err: String? = null
            try {
                val url = String.format(
                    Locale.US,
                    "https://routing.openstreetmap.de/routed-bike/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson&steps=true",
                    aLon, aLat, bLon, bLat
                )
                val js = JSONObject(http(url))
                if (js.optString("code") != "Ok") {
                    err = "Rute tidak ditemukan"
                } else {
                    val route = js.getJSONArray("routes").getJSONObject(0)
                    val coords = route.getJSONObject("geometry").getJSONArray("coordinates")
                    val raw = ArrayList<DoubleArray>()
                    for (i in 0 until coords.length()) {
                        val c = coords.getJSONArray(i)
                        raw.add(doubleArrayOf(c.getDouble(1), c.getDouble(0)))
                    }
                    val mans = ArrayList<Guide.RawMan>()
                    val steps = route.getJSONArray("legs").getJSONObject(0).getJSONArray("steps")
                    for (i in 0 until steps.length()) {
                        val s = steps.getJSONObject(i)
                        val m = s.getJSONObject("maneuver")
                        val loc = m.getJSONArray("location")
                        mans.add(
                            Guide.RawMan(
                                loc.getDouble(1), loc.getDouble(0),
                                maneuverText(m.optString("type"), m.optString("modifier", ""), s.optString("name", ""))
                            )
                        )
                    }
                    res = Result(densify(raw), mans, route.getDouble("distance"), route.getDouble("duration"))
                }
            } catch (e: Exception) {
                err = "Gagal menghubungi server rute (cek internet)"
            }
            main.post { done(res, err) }
        }.start()
    }

    fun search(q: String, done: (List<Place>?, String?) -> Unit) {
        Thread {
            var res: List<Place>? = null
            var err: String? = null
            try {
                val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=6&accept-language=id&q=" +
                    URLEncoder.encode(q, "UTF-8")
                val arr = JSONArray(http(url))
                val out = ArrayList<Place>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    out.add(Place(o.getString("display_name"), o.getString("lat").toDouble(), o.getString("lon").toDouble()))
                }
                res = out
            } catch (e: Exception) {
                err = "Gagal mencari tempat (cek internet)"
            }
            main.post { done(res, err) }
        }.start()
    }

    /** Nama jalan/kota dari koordinat (Nominatim reverse). done dipanggil di main thread; null bila gagal. */
    fun reverse(lat: Double, lon: Double, done: (Addr?) -> Unit) {
        Thread {
            var res: Addr? = null
            try {
                val url = String.format(
                    Locale.US,
                    "https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=18&addressdetails=1&accept-language=id&lat=%.6f&lon=%.6f",
                    lat, lon
                )
                val js = JSONObject(http(url))
                val a = js.optJSONObject("address")
                fun g(vararg keys: String): String? {
                    if (a == null) return null
                    for (k in keys) { val v = a.optString(k, ""); if (v.isNotEmpty()) return v }
                    return null
                }
                val road = g("road", "pedestrian", "footway", "cycleway", "path", "residential")
                val area = g("suburb", "neighbourhood", "quarter", "village", "hamlet", "city_district")
                val city = g("city", "town", "municipality", "county", "regency")
                val state = g("state")
                val base = listOfNotNull(road, area, city).distinct()
                var full = (if (base.size >= 2) base else (base + listOfNotNull(state)).distinct()).joinToString(", ")
                if (full.isEmpty()) full = js.optString("display_name").split(",").take(3).joinToString(",").trim()
                if (full.isNotEmpty()) {
                    val name = js.optString("name", "")
                    val title = road ?: (if (name.isNotEmpty()) name else null) ?: area ?: city ?: full
                    res = Addr(title, full)
                }
            } catch (e: Exception) {
                res = null
            }
            main.post { done(res) }
        }.start()
    }

    /** Rapatkan titik rute (maks ~20 m) agar deteksi keluar jalur akurat. */
    private fun densify(raw: List<DoubleArray>): List<Pt> {
        val out = ArrayList<Pt>()
        val r = FloatArray(1)
        for (i in raw.indices) {
            val cur = raw[i]
            if (i > 0) {
                val p = raw[i - 1]
                Location.distanceBetween(p[0], p[1], cur[0], cur[1], r)
                val n = Math.ceil(r[0] / 20.0).toInt()
                for (k in 1 until n) {
                    val f = k.toDouble() / n
                    out.add(Pt(p[0] + (cur[0] - p[0]) * f, p[1] + (cur[1] - p[1]) * f, 0.0, 0f, 0L))
                }
            }
            out.add(Pt(cur[0], cur[1], 0.0, 0f, 0L))
        }
        return out
    }

    private fun maneuverText(type: String, mod: String, name: String): String {
        val onto = if (name.isNotEmpty()) " ke $name" else ""
        val dir = when (mod) {
            "left" -> "kiri"
            "right" -> "kanan"
            "slight left" -> "serong kiri"
            "slight right" -> "serong kanan"
            "sharp left" -> "tajam kiri"
            "sharp right" -> "tajam kanan"
            else -> ""
        }
        return when (type) {
            "depart" -> if (name.isNotEmpty()) "Mulai di $name" else "Mulai"
            "arrive" -> "Tiba di tujuan"
            "roundabout", "rotary", "roundabout turn" -> "Masuk bundaran$onto"
            "exit roundabout", "exit rotary" -> "Keluar bundaran$onto"
            "fork" -> "Ambil jalur " + (if (dir.isEmpty()) "lurus" else dir) + onto
            "merge" -> "Gabung$onto"
            else -> when {
                mod == "uturn" -> "Putar balik"
                dir.isEmpty() || mod == "straight" -> "Lurus$onto"
                else -> "Belok $dir$onto"
            }
        }
    }
}
