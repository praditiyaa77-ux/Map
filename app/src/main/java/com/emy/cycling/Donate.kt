package com.emy.cycling

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.os.CountDownTimer
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

/** QRIS statis milik pengembang diubah menjadi dinamis (bernominal) untuk donasi. */
object Donate {
    private const val STATIC = "00020101021126610014COM.GO-JEK.WWW01189360091432125475050210G2125475050303UMI" +
        "51440014ID.CO.QRIS.WWW0215ID10254116349550303UMI5204481453033605802ID5925ALFAN PRADITIYA AGUSTIANT" +
        "6008KUNINGAN61054555762070703A016304B2D3"

    private fun tlv(tag: String, v: String) = tag + "%02d".format(v.length) + v

    fun dynamicQris(amount: Long): String {
        val out = StringBuilder()
        var i = 0
        while (i + 4 <= STATIC.length) {
            val tag = STATIC.substring(i, i + 2)
            val len = STATIC.substring(i + 2, i + 4).toInt()
            val v = STATIC.substring(i + 4, i + 4 + len)
            i += 4 + len
            if (tag == "63" || tag == "54") continue
            if (tag == "58") out.append(tlv("54", amount.toString()))
            out.append(tlv(tag, if (tag == "01") "12" else v)) // 12 = QR dinamis
        }
        out.append("6304")
        var crc = 0xFFFF
        for (b in out.toString().toByteArray()) {
            crc = crc xor ((b.toInt() and 255) shl 8)
            repeat(8) { crc = (if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1) and 0xFFFF }
        }
        return out.append("%04X".format(crc)).toString()
    }

    private fun rupiah(v: Long) = "Rp" + "%,d".format(v).replace(',', '.')

    fun open(act: Activity) {
        val presets = longArrayOf(5000, 10000, 25000, 50000)
        val names = presets.map { rupiah(it) } + "Nominal lain"
        AlertDialog.Builder(act).setTitle("Dukung Emy Cycling ☕").setItems(names.toTypedArray()) { _, i ->
            if (i < presets.size) showQr(act, presets[i]) else custom(act)
        }.show()
    }

    private fun custom(act: Activity) {
        val et = EditText(act).apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = "Minimal 1000" }
        AlertDialog.Builder(act).setTitle("Nominal donasi (Rp)").setView(et)
            .setPositiveButton("Buat QR") { _, _ ->
                val v = et.text.toString().toLongOrNull()
                if (v != null && v in 1000L..10_000_000L) showQr(act, v)
                else Toast.makeText(act, "Isi antara Rp1.000 dan Rp10.000.000", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null).show()
    }

    private fun showQr(act: Activity, amount: Long) {
        val size = 720
        val bits = QRCodeWriter().encode(dynamicQris(amount), BarcodeFormat.QR_CODE, size, size)
        val px = IntArray(size * size) { if (bits.get(it % size, it / size)) Color.BLACK else Color.WHITE }
        val qr = ImageView(act).apply {
            setImageBitmap(Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888))
            adjustViewBounds = true
        }
        val info = act.tv("", 14f, Color.BLACK, true, Gravity.CENTER)
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(act.dp(16), act.dp(12), act.dp(16), act.dp(8))
            addView(act.tv("ALFAN PRADITIYA AGUSTIANT\n${rupiah(amount)}", 16f, Color.BLACK, true, Gravity.CENTER))
            addView(qr)
            addView(info)
        }
        var timer: CountDownTimer? = null
        val dialog = AlertDialog.Builder(act).setView(box)
            .setPositiveButton("Sudah bayar") { _, _ -> thanks(act, "Terima kasih banyak atas dukungannya! 🙏🚴\nSemoga gowesnya selalu lancar dan selamat.") }
            .setNegativeButton("Tutup", null)
            .create()
        dialog.setOnDismissListener { timer?.cancel(); qr.setImageDrawable(null) }
        dialog.show()
        timer = object : CountDownTimer(5 * 60 * 1000L, 1000) {
            override fun onTick(ms: Long) { info.text = "Berlaku di layar %d:%02d".format(ms / 60000, ms / 1000 % 60) }
            override fun onFinish() {
                if (act.isFinishing || act.isDestroyed) return
                dialog.dismiss()
                thanks(act, "Waktu 5 menit habis, QR sudah dihapus.\nTerima kasih sudah berniat mendukung! 🙏")
            }
        }.start()
    }

    private fun thanks(act: Activity, msg: String) {
        AlertDialog.Builder(act).setTitle("Terima kasih ❤️").setMessage(msg).setPositiveButton("Tutup", null).show()
    }
}
