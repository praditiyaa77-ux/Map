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
}
