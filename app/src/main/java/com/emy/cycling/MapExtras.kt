package com.emy.cycling

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.view.View
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

/**
 * Penanda posisi sendiri. Berupa titik biru; bila arah gerak diketahui berubah menjadi panah yang menghadap arah gerak.
 * Digambar di sistem koordinat peta (utara = atas), jadi ikut berputar bersama peta dan tetap benar saat peta diputar 360°.
 */
class MeMarker(ctx: Context) : Overlay() {
    var position: GeoPoint = GeoPoint(0.0, 0.0)
    /** Derajat dari utara searah jarum jam; NaN = belum diketahui. */
    var heading = Float.NaN

    private val d = ctx.resources.displayMetrics.density
    private val pt = Point()
    private val path = Path()
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x331A73E8 }
    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); style = Paint.Style.FILL_AND_STROKE; strokeJoin = Paint.Join.ROUND; strokeWidth = 3f * d }
    private val blue = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1A73E8.toInt() }

    override fun draw(c: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow || !isEnabled) return
        mapView.projection.toPixels(position, pt)
        val x = pt.x.toFloat()
        val y = pt.y.toFloat()
        c.drawCircle(x, y, 22f * d, halo)
        if (heading.isNaN()) {
            c.drawCircle(x, y, 10f * d, white)
            c.drawCircle(x, y, 7.5f * d, blue)
            return
        }
        c.save()
        c.rotate(heading, x, y)
        path.reset()
        path.moveTo(x, y - 15f * d)
        path.lineTo(x + 10f * d, y + 11f * d)
        path.lineTo(x, y + 5f * d)
        path.lineTo(x - 10f * d, y + 11f * d)
        path.close()
        c.drawPath(path, white)
        c.drawPath(path, blue)
        c.restore()
    }
}

/**
 * Tombol kompas: jarum merah selalu menunjuk utara (ikut berputar saat peta diputar).
 * Cincin hijau menandakan mode "peta mengikuti arah gerak" aktif. Ketuk untuk mengganti mode.
 */
class NorthButton(ctx: Context, private val pal: Pal) : View(ctx) {
    var active = true
        set(v) { field = v; invalidate() }

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = ctx.dp(3).toFloat(); color = pal.accent
    }
    private val north = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE53935.toInt() }
    private val south = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.sub }
    private val path = Path()

    init {
        background = ctx.rounded(pal.card, 26)
        elevation = ctx.dp(4).toFloat()
        contentDescription = "Kompas: ketuk untuk mengganti mode peta ikut arah atau utara di atas"
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2
        val cy = h / 2
        if (active) c.drawCircle(cx, cy, w / 2 - ring.strokeWidth / 2, ring)
        val len = w * 0.30f
        val half = w * 0.10f
        path.reset()
        path.moveTo(cx, cy - len); path.lineTo(cx - half, cy); path.lineTo(cx + half, cy); path.close()
        c.drawPath(path, north)
        path.reset()
        path.moveTo(cx, cy + len); path.lineTo(cx - half, cy); path.lineTo(cx + half, cy); path.close()
        c.drawPath(path, south)
    }
}
