package com.emy.cycling

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.osmdroid.views.MapView
import java.util.Locale

const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()
fun Context.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

class Pal(ctx: Context) {
    val dark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val bg = if (dark) 0xFF0F1115.toInt() else 0xFFFAFAFA.toInt()
    val card = if (dark) 0xFF1C1F26.toInt() else 0xFFF1F3F4.toInt()
    val text = if (dark) 0xFFFFFFFF.toInt() else 0xFF111111.toInt()
    val sub = if (dark) 0xFF9AA0A6.toInt() else 0xFF5F6368.toInt()
    val accent = if (dark) 0xFF4ADE80.toInt() else 0xFF0A7A33.toInt()
    val onAccent = if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    val danger = 0xFFE53935.toInt()
}

fun Context.rounded(color: Int, r: Int = 16): GradientDrawable =
    GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat() }

fun Context.tv(t: String, size: Float, color: Int, bold: Boolean = false, grav: Int = Gravity.START): TextView =
    TextView(this).apply {
        text = t; textSize = size; setTextColor(color); gravity = grav
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

fun Context.lp(w: Int, h: Int, weight: Float = 0f, m: Int = 0) =
    LinearLayout.LayoutParams(w, h, weight).apply { setMargins(dp(m), dp(m), dp(m), dp(m)) }

fun Context.btn(t: String, bg: Int, fg: Int): Button = Button(this).apply {
    text = t; setTextColor(fg); isAllCaps = false; textSize = 16f
    background = rounded(bg, 24)
    setTypeface(typeface, Typeface.BOLD)
    minimumHeight = dp(56)
}

fun Context.chip(t: String, p: Pal): TextView = tv(t, 13f, p.text, true, Gravity.CENTER).apply {
    background = rounded(p.card, 20)
    setPadding(dp(14), dp(8), dp(14), dp(8))
}

fun Context.row(vararg v: View): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    v.forEach { addView(it, lp(0, WRAP, 1f, 4)) }
}

class StatCard(ctx: Context, pal: Pal, label: String, size: Float = 24f) : LinearLayout(ctx) {
    val value = ctx.tv("0", size, pal.text, true)
    init {
        orientation = VERTICAL
        background = ctx.rounded(pal.card)
        setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(16), ctx.dp(14))
        addView(value)
        addView(ctx.tv(label.uppercase(), 11f, pal.sub))
    }
}

fun MapView.lockParentScroll() {
    setOnTouchListener { v, e ->
        v.parent.requestDisallowInterceptTouchEvent(e.action != MotionEvent.ACTION_UP && e.action != MotionEvent.ACTION_CANCEL)
        false
    }
}

fun fmtDur(sec: Long): String {
    val h = sec / 3600; val m = (sec % 3600) / 60; val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(Locale.US, h, m, s) else "%02d:%02d".format(Locale.US, m, s)
}
fun fmtKm(m: Double) = "%.2f".format(Locale.US, m / 1000.0)
fun fmt1(v: Float) = "%.1f".format(Locale.US, v)

/** Grafik garis sederhana (kecepatan vs waktu). */
class LineChart(ctx: Context, vals: List<Float>, private val lineColor: Int, private val textColor: Int) : View(ctx) {
    private val data: List<Float> = if (vals.size > 200) {
        val step = vals.size / 200f
        List(200) { vals[(it * step).toInt()] }
    } else vals
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = ctx.dp(2).toFloat(); color = lineColor }
    private val f = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = lineColor; alpha = 40 }
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor; textSize = ctx.dp(11).toFloat() }

    override fun onDraw(c: Canvas) {
        if (data.size < 2) return
        val mx = (data.maxOrNull() ?: 1f).coerceAtLeast(1f)
        val pad = t.textSize + 6f
        val w = width.toFloat(); val h = height.toFloat() - pad
        val path = Path(); val fill = Path()
        data.forEachIndexed { i, v ->
            val x = i * w / (data.size - 1)
            val y = pad + h - (v / mx) * h
            if (i == 0) { path.moveTo(x, y); fill.moveTo(x, pad + h); fill.lineTo(x, y) } else { path.lineTo(x, y); fill.lineTo(x, y) }
        }
        fill.lineTo(w, pad + h); fill.close()
        c.drawPath(fill, f); c.drawPath(path, p)
        c.drawText("maks %.1f km/h".format(Locale.US, mx), 0f, t.textSize, t)
    }
}

/** Grafik batang 7 hari. */
class BarChart(ctx: Context, private val vals: FloatArray, private val labels: List<String>, private val barColor: Int, private val textColor: Int) : View(ctx) {
    private val b = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = barColor }
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = textColor; textSize = ctx.dp(11).toFloat(); textAlign = Paint.Align.CENTER }

    override fun onDraw(c: Canvas) {
        val n = vals.size
        val mx = (vals.maxOrNull() ?: 1f).coerceAtLeast(1f)
        val top = t.textSize + 8f; val bottom = t.textSize + 10f
        val h = height - top - bottom
        val slot = width / n.toFloat()
        val bw = slot * 0.5f
        for (i in 0 until n) {
            val cx = slot * i + slot / 2
            val bh = (vals[i] / mx) * h
            val r = RectF(cx - bw / 2, top + h - bh.coerceAtLeast(3f), cx + bw / 2, top + h)
            c.drawRoundRect(r, 8f, 8f, b)
            if (vals[i] > 0) c.drawText("%.0f".format(Locale.US, vals[i]), cx, r.top - 6f, t)
            c.drawText(labels[i], cx, height - 6f, t)
        }
    }
}

fun fmtDist(m: Double): String =
    if (m < 1000) "%d m".format(Locale.US, (Math.round(m / 10.0) * 10).toInt()) else "%.1f km".format(Locale.US, m / 1000.0)

fun fmtEta(sec: Double): String {
    val m = Math.round(sec / 60.0).toInt()
    return if (m >= 60) "%d j %d mnt".format(Locale.US, m / 60, m % 60) else "$m mnt"
}
