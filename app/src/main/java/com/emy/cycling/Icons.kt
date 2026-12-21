package com.emy.cycling

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable

object Icons {
    private fun make(ctx: Context, wDp: Int, hDp: Int, vw: Int, vh: Int, draw: (Canvas) -> Unit): BitmapDrawable {
        val bw = ctx.dp(wDp)
        val bh = ctx.dp(hDp)
        val b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.scale(bw / vw.toFloat(), bh / vh.toFloat())
        draw(c)
        return BitmapDrawable(ctx.resources, b)
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }

    /** Titik A: lingkaran hijau berisi gambar sepeda. */
    fun bike(ctx: Context, sizeDp: Int = 40): BitmapDrawable = make(ctx, sizeDp, sizeDp, 96, 96) { c ->
        c.drawCircle(48f, 48f, 44f, fill(0xFF0A7A33.toInt()))
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 5f
        }
        c.drawCircle(48f, 48f, 42f, ring)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 4f
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        c.drawCircle(31f, 57f, 12f, p)
        c.drawCircle(65f, 57f, 12f, p)
        val path = Path()
        path.moveTo(31f, 57f); path.lineTo(45f, 57f); path.lineTo(40f, 39f)
        path.lineTo(57f, 39f); path.lineTo(65f, 57f)
        path.moveTo(45f, 57f); path.lineTo(57f, 39f)
        path.moveTo(36f, 34f); path.lineTo(44f, 34f)
        path.moveTo(57f, 39f); path.lineTo(55f, 30f); path.lineTo(62f, 30f)
        c.drawPath(path, p)
    }

    /** Titik T: pin merah ala Google Maps. */
    fun pin(ctx: Context, wDp: Int = 32, hDp: Int = 44): BitmapDrawable = make(ctx, wDp, hDp, 64, 88) { c ->
        val red = fill(0xFFEA4335.toInt())
        c.drawCircle(32f, 30f, 26f, red)
        val tri = Path()
        tri.moveTo(10f, 44f); tri.lineTo(54f, 44f); tri.lineTo(32f, 84f); tri.close()
        c.drawPath(tri, red)
        c.drawCircle(32f, 30f, 10f, fill(0xFFFFFFFF.toInt()))
    }

    /** Posisi saat ini: titik biru bercincin putih. */
    fun dot(ctx: Context, sizeDp: Int = 26): BitmapDrawable = make(ctx, sizeDp, sizeDp, 64, 64) { c ->
        c.drawCircle(32f, 32f, 29f, fill(0x331A73E8))
        c.drawCircle(32f, 32f, 21f, fill(0xFFFFFFFF.toInt()))
        c.drawCircle(32f, 32f, 15f, fill(0xFF1A73E8.toInt()))
    }

    /** Ikon kontrol (viewBox 24): locate, download, play, pause, next, prev. Digambar sendiri, bukan karakter font. */
    fun glyph(ctx: Context, kind: String, sizeDp: Int, color: Int): BitmapDrawable = make(ctx, sizeDp, sizeDp, 24, 24) { c ->
        val st = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.STROKE; strokeWidth = 2.2f
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val fl = fill(color)
        when (kind) {
            "locate" -> {
                c.drawCircle(12f, 12f, 6.5f, st)
                c.drawCircle(12f, 12f, 2.3f, fl)
                c.drawLine(12f, 2f, 12f, 5f, st); c.drawLine(12f, 19f, 12f, 22f, st)
                c.drawLine(2f, 12f, 5f, 12f, st); c.drawLine(19f, 12f, 22f, 12f, st)
            }
            "download" -> {
                c.drawLine(12f, 3.5f, 12f, 15f, st)
                val p = Path(); p.moveTo(7f, 10.5f); p.lineTo(12f, 15.5f); p.lineTo(17f, 10.5f)
                c.drawPath(p, st)
                val t = Path(); t.moveTo(4.5f, 15f); t.lineTo(4.5f, 20f); t.lineTo(19.5f, 20f); t.lineTo(19.5f, 15f)
                c.drawPath(t, st)
            }
            "play" -> {
                val p = Path(); p.moveTo(7f, 4.5f); p.lineTo(20f, 12f); p.lineTo(7f, 19.5f); p.close()
                c.drawPath(p, fl)
            }
            "pause" -> {
                c.drawRoundRect(android.graphics.RectF(6f, 4.5f, 10.5f, 19.5f), 1.2f, 1.2f, fl)
                c.drawRoundRect(android.graphics.RectF(13.5f, 4.5f, 18f, 19.5f), 1.2f, 1.2f, fl)
            }
            "next" -> {
                val p = Path(); p.moveTo(5f, 5f); p.lineTo(16f, 12f); p.lineTo(5f, 19f); p.close()
                c.drawPath(p, fl)
                c.drawRoundRect(android.graphics.RectF(17f, 5f, 19.5f, 19f), 1f, 1f, fl)
            }
            "prev" -> {
                val p = Path(); p.moveTo(19f, 5f); p.lineTo(8f, 12f); p.lineTo(19f, 19f); p.close()
                c.drawPath(p, fl)
                c.drawRoundRect(android.graphics.RectF(4.5f, 5f, 7f, 19f), 1f, 1f, fl)
            }
        }
    }
}
