package com.emy.cycling

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

/** Analisis performa: ringkasan lokal (offline) dan saran AI (model open-weight gpt-oss lewat Groq). */
object Coach {
    private const val DAY = 86400000L
    private fun f(v: Double) = "%.1f".format(Locale.US, v)

    private fun stats(label: String, t: List<Trip>): String {
        if (t.isEmpty()) return "$label: tidak ada aktivitas"
        val km = t.sumOf { it.distanceM } / 1000
        val hours = t.sumOf { it.durationSec } / 3600.0
        return "$label: ${t.size} perjalanan, ${f(km)} km, ${f(hours)} jam, rata-rata ${f(if (hours > 0) km / hours else 0.0)} km/j, " +
            "terjauh ${f(t.maxOf { it.distanceM } / 1000)} km, maks ${f(t.maxOf { it.maxKmh }.toDouble())} km/j, " +
            "${t.sumOf { it.kcal }} kkal, tanjakan ${t.sumOf { it.ascent }.toInt()} m"
    }

    private fun summary(trips: List<Trip>): String {
        val now = System.currentTimeMillis()
        val week = trips.filter { it.start >= now - 7 * DAY }
        val prev = trips.filter { it.start >= now - 14 * DAY && it.start < now - 7 * DAY }
        return stats("7 hari terakhir", week) + "\n\n" + stats("7 hari sebelumnya", prev) + "\n\n" +
            stats("30 hari", trips.filter { it.start >= now - 30 * DAY })
    }

    private fun tips(trips: List<Trip>): String {
        val now = System.currentTimeMillis()
        val week = trips.filter { it.start >= now - 7 * DAY }
        val prev = trips.filter { it.start >= now - 14 * DAY && it.start < now - 7 * DAY }
        val a = week.sumOf { it.distanceM }
        val b = prev.sumOf { it.distanceM }
        val out = ArrayList<String>()
        if (week.isEmpty()) out.add("Belum gowes minggu ini. Mulai lagi dengan rute santai 20–30 menit.")
        else if (week.size < 3) out.add("Coba rutin 3 kali seminggu agar kebugaran naik stabil.")
        else out.add("Konsistensi bagus, sisakan minimal 1 hari istirahat.")
        if (b > 0 && a > b * 1.3) out.add("Jarak naik lebih dari 30%. Tambah bertahap agar tidak cedera.")
        else if (b > 0 && a < b * 0.7) out.add("Jarak turun dibanding minggu lalu. Tidak apa-apa jika sedang pemulihan.")
        return out.joinToString("\n") { "• $it" }
    }

    fun open(act: Activity) {
        val trips = Db(act).trips()
        if (trips.isEmpty()) { show(act, "Belum ada aktivitas untuk dianalisis."); return }
        val text = summary(trips)
        AlertDialog.Builder(act).setTitle("Analisis performa")
            .setMessage(text + "\n\nSaran:\n" + tips(trips) + "\n\n\"Tanya AI\" mengirim angka ringkasan ini (tanpa lokasi/GPS) ke Groq.")
            .setPositiveButton("Tanya AI") { _, _ -> withKey(act) { key -> ask(act, key, text) } }
            .setNeutralButton("API key") { _, _ -> editKey(act) {} }
            .setNegativeButton("Tutup", null).show()
    }

    private fun show(act: Activity, msg: String) =
        AlertDialog.Builder(act).setTitle("Pelatih AI").setMessage(msg).setPositiveButton("Tutup", null).show()

    private fun prefs(c: Context) = c.getSharedPreferences("ai", Context.MODE_PRIVATE)

    private fun withKey(act: Activity, go: (String) -> Unit) {
        val k = prefs(act).getString("key", "") ?: ""
        if (k.isNotEmpty()) go(k) else editKey(act, go)
    }

    private fun editKey(act: Activity, go: (String) -> Unit) {
        val et = EditText(act).apply { hint = "gsk_…"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        AlertDialog.Builder(act).setTitle("API key Groq (gratis)")
            .setMessage("Buat di console.groq.com → API Keys, lalu tempel di sini.").setView(et)
            .setPositiveButton("Simpan") { _, _ ->
                val k = et.text.toString().trim()
                prefs(act).edit().putString("key", k).apply()
                if (k.isNotEmpty()) go(k)
            }
            .setNegativeButton("Batal", null).show()
    }

    private fun ask(act: Activity, key: String, data: String) {
        val wait = show(act, "AI sedang menganalisis…")
        thread {
            val result = try { request(key, data) } catch (e: Exception) { "Gagal menghubungi AI: ${e.message}" }
            Handler(Looper.getMainLooper()).post {
                if (act.isFinishing || act.isDestroyed || !wait.isShowing) return@post
                wait.dismiss()
                show(act, result)
            }
        }
    }

    private fun request(key: String, data: String): String {
        fun msg(role: String, content: String) = JSONObject().put("role", role).put("content", content)
        val body = JSONObject().put("model", "openai/gpt-oss-120b").put("messages", JSONArray()
            .put(msg("system", "Kamu pelatih sepeda. Jawab dalam bahasa Indonesia, teks polos tanpa markdown, maksimal 200 kata: " +
                "ringkasan performa, kelebihan, hal yang perlu diperbaiki, dan rencana latihan minggu depan. Jangan mengarang data."))
            .put(msg("user", data)))
        val c = URL("https://api.groq.com/openai/v1/chat/completions").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 15000
            c.readTimeout = 60000
            c.doOutput = true
            c.setRequestProperty("Authorization", "Bearer $key")
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            if (code == 401) return "API key ditolak. Periksa lewat tombol \"API key\"."
            if (code == 429) return "Kuota gratis sedang habis. Coba lagi nanti."
            if (code !in 200..299) return "Layanan AI error (HTTP $code)."
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                .getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content").trim()
        } finally {
            c.disconnect()
        }
    }
}
