package com.emy.cycling

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.RippleDrawable
import androidx.core.graphics.ColorUtils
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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import org.osmdroid.views.MapView
import java.util.Locale

const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()
fun Context.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

class Pal(ctx: Context) {
    val dark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val bg = if (dark) 0xFF0B0D10.toInt() else 0xFFF3F4F6.toInt()
    val card = if (dark) 0xFF161A20.toInt() else 0xFFFFFFFF.toInt()
    val card2 = if (dark) 0xFF232832.toInt() else 0xFFE6E9ED.toInt()
    val text = if (dark) 0xFFFFFFFF.toInt() else 0xFF111111.toInt()
    val sub = if (dark) 0xFF8B93A1.toInt() else 0xFF5F6368.toInt()
    val accent = if (dark) 0xFF3DDC84.toInt() else 0xFF0A7A33.toInt()
    val onAccent = if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    val danger = 0xFFE53935.toInt()
}

fun Context.rounded(color: Int, r: Int = 16): GradientDrawable =
    GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat() }

/** Latar tombol: gradasi halus + efek riak saat disentuh. */
fun Context.pill(color: Int, r: Int = 28): RippleDrawable {
    val top = ColorUtils.blendARGB(color, Color.WHITE, 0.14f)
    val shape = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, color)).apply { cornerRadius = dp(r).toFloat() }
    return RippleDrawable(ColorStateList.valueOf(0x40808080), shape, null)
}

fun Context.tv(t: String, size: Float, color: Int, bold: Boolean = false, grav: Int = Gravity.START): TextView =
    TextView(this).apply {
        text = t; textSize = size; setTextColor(color); gravity = grav
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

fun Context.lp(w: Int, h: Int, weight: Float = 0f, m: Int = 0) =
    LinearLayout.LayoutParams(w, h, weight).apply { setMargins(dp(m), dp(m), dp(m), dp(m)) }

fun Context.btn(t: String, bg: Int, fg: Int): Button = Button(this).apply {
    text = t; setTextColor(fg); isAllCaps = false; textSize = 16f
    background = pill(bg)
    stateListAnimator = null
    elevation = dp(3).toFloat()
    setTypeface(typeface, Typeface.BOLD)
    minimumHeight = dp(56)
}

fun Context.chip(t: String, p: Pal): TextView = tv(t, 13f, p.text, true, Gravity.CENTER).apply {
    background = pill(p.card, 20)
    elevation = dp(2).toFloat()
    setPadding(dp(14), dp(8), dp(14), dp(8))
}

fun Context.row(vararg v: View): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    v.forEach { addView(it, lp(0, WRAP, 1f, 4)) }
}

/** Layar penuh (edge-to-edge); inset bawah diberikan ke bottomView jika ada. */
fun Activity.edgeToEdge(root: View, pal: Pal, bottomView: View? = null) {
    WindowCompat.setDecorFitsSystemWindows(window, false)
    window.statusBarColor = Color.TRANSPARENT
    window.navigationBarColor = Color.TRANSPARENT
    val ctl = WindowCompat.getInsetsController(window, root)
    ctl.isAppearanceLightStatusBars = !pal.dark
    ctl.isAppearanceLightNavigationBars = !pal.dark
    ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
        val b = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        // Saat keyboard terbuka (mis. mencari lagu), konten diangkat dan bar bawah disembunyikan.
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
        v.setPadding(b.left, b.top, b.right, if (ime > 0) ime else if (bottomView == null) b.bottom else 0)
        bottomView?.visibility = if (ime > 0) View.GONE else View.VISIBLE
        bottomView?.setPadding(0, 0, 0, b.bottom)
        insets
    }
}

class StatCard(ctx: Context, pal: Pal, label: String, size: Float = 24f) : LinearLayout(ctx) {
    val value = ctx.tv("0", size, pal.text, true)
    init {
        orientation = LinearLayout.VERTICAL
        background = ctx.rounded(pal.card, 20)
        setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(16), ctx.dp(14))
        addView(value)
        addView(ctx.tv(label.uppercase(), 11f, pal.sub))
    }
}

class Mini(ctx: Context, pal: Pal, label: String, size: Float = 22f) : LinearLayout(ctx) {
    val value = ctx.tv("0", size, pal.text, true, Gravity.CENTER)
    init {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        addView(value)
        addView(ctx.tv(label, 11f, pal.sub, false, Gravity.CENTER))
    }
}

/** Banner navigasi (instruksi belokan, sisa jarak). */
class NavBanner(ctx: Context, pal: Pal, onExit: () -> Unit) : LinearLayout(ctx) {
    val l1 = ctx.tv("", 16f, pal.accent, true)
    val l2 = ctx.tv("", 13f, pal.sub)
    init {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = ctx.rounded(pal.card, 18)
        setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(12), ctx.dp(12))
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(l1); addView(l2)
        }
        addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(ctx.chip("Exit", pal).apply {
            background = ctx.rounded(pal.card2, 20)
            setOnClickListener { onExit() }
        })
        visibility = View.GONE
    }
}

/** Tombol MULAI / PAUSE / FINISH. */
class Controls(private val ctx: Context, private val pal: Pal, onStart: () -> Unit, onPause: () -> Unit, onFinish: () -> Unit) : LinearLayout(ctx) {
    private val start = ctx.btn("MULAI", pal.accent, pal.onAccent)
    private val pause = ctx.btn("PAUSE", pal.card2, pal.text)
    private val fin = ctx.btn("FINISH", pal.danger, 0xFFFFFFFF.toInt())
    init {
        orientation = LinearLayout.HORIZONTAL
        start.setOnClickListener { onStart() }
        pause.setOnClickListener { onPause() }
        fin.setOnClickListener { onFinish() }
        addView(start, ctx.lp(0, WRAP, 1f, 4))
        addView(pause, ctx.lp(0, WRAP, 1f, 4))
        addView(fin, ctx.lp(0, WRAP, 1f, 4))
        update(false, false)
    }
    fun update(running: Boolean, paused: Boolean) {
        start.visibility = if (running) View.GONE else View.VISIBLE
        pause.visibility = if (running) View.VISIBLE else View.GONE
        fin.visibility = if (running) View.VISIBLE else View.GONE
        pause.text = if (paused) "LANJUT" else "PAUSE"
        // Saat dijeda tombol berwarna aksen agar jelas bahwa menekannya melanjutkan perjalanan.
        pause.background = ctx.pill(if (paused) pal.accent else pal.card2)
        pause.setTextColor(if (paused) pal.onAccent else pal.text)
    }
}

/** Speedometer busur 270 derajat. */
class SpeedGauge(ctx: Context, private val pal: Pal) : View(ctx) {
    private var speed = 0f
    private var maxV = 60f
    private var status = "km/h"
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        strokeWidth = ctx.dp(18).toFloat(); color = pal.card2
    }
    private val prog = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND
        strokeWidth = ctx.dp(18).toFloat(); color = pal.accent
    }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pal.text; textSize = ctx.dp(76).toFloat(); typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pal.sub; textSize = ctx.dp(15).toFloat(); textAlign = Paint.Align.CENTER
    }

    fun set(s: Float, st: String) {
        speed = s
        status = st
        maxV = if (s > 80f) 120f else if (s > 60f) 80f else 60f
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val sw = track.strokeWidth
        val size = minOf(w, h) - sw * 2
        val cx = w / 2
        val cy = h / 2
        val rad = size / 2
        val r = RectF(cx - rad, cy - rad, cx + rad, cy + rad)
        c.drawArc(r, 135f, 270f, false, track)
        val sweep = 270f * (speed / maxV).coerceIn(0f, 1f)
        if (sweep > 0.5f) c.drawArc(r, 135f, sweep, false, prog)
        c.drawText(fmt1(speed), cx, cy + big.textSize * 0.3f, big)
        c.drawText(status, cx, cy + big.textSize * 0.3f + small.textSize * 2f, small)
        val ly = cy + rad * 0.7071f + sw + small.textSize
        c.drawText("0", cx - rad * 0.7071f, ly, small)
        c.drawText(maxV.toInt().toString(), cx + rad * 0.7071f, ly, small)
    }
}

/** Cincin progres kecil (ringkasan bulanan). */
class RingView(ctx: Context, private val pal: Pal, private val label: String) : View(ctx) {
    var progress = 0f
    var center = "0"
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = ctx.dp(9).toFloat(); color = pal.card2
    }
    private val prog = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = ctx.dp(9).toFloat(); color = pal.accent
    }
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pal.text; textSize = ctx.dp(24).toFloat(); typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pal.sub; textSize = ctx.dp(11).toFloat(); textAlign = Paint.Align.CENTER
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val lab = labelPaint.textSize + 14f
        val sw = track.strokeWidth
        val size = minOf(w, h - lab) - sw
        val cx = w / 2
        val cy = (h - lab) / 2
        val r = RectF(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2)
        c.drawArc(r, 0f, 360f, false, track)
        if (progress > 0.001f) c.drawArc(r, -90f, 360f * progress, false, prog)
        c.drawText(center, cx, cy + centerPaint.textSize * 0.35f, centerPaint)
        c.drawText(label, cx, h - 6f, labelPaint)
    }
}

/** Bottom navigation bar (home bar) dengan ikon yang digambar sendiri. */
class BottomBar(ctx: Context, private val pal: Pal, private val labels: List<String>, private val onSelect: (Int) -> Unit) : View(ctx) {
    var selected = 0
        set(v) { field = v; invalidate() }
    private val bgPaint = Paint().apply { color = pal.card }
    private val line = Paint().apply { color = pal.card2 }
    private val pill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ip = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = ctx.dp(2).toFloat()
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = ctx.dp(11).toFloat(); textAlign = Paint.Align.CENTER
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), context.dp(64) + paddingBottom)
    }

    override fun onDraw(c: Canvas) {
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        c.drawRect(0f, 0f, width.toFloat(), 2f, line)
        val bh = (height - paddingBottom).toFloat()
        val n = labels.size
        val slot = width / n.toFloat()
        val s = context.dp(10).toFloat()
        for (i in 0 until n) {
            val cx = slot * i + slot / 2
            val cy = bh * 0.40f
            val col = if (i == selected) pal.accent else pal.sub
            ip.color = col
            tp.color = col
            if (i == selected) {
                pill.color = (pal.accent and 0x00FFFFFF) or 0x33000000
                val pw = context.dp(28).toFloat()
                val ph = context.dp(16).toFloat()
                c.drawRoundRect(RectF(cx - pw, cy - ph, cx + pw, cy + ph), ph, ph, pill)
            }
            drawIcon(c, i, cx, cy, s)
            c.drawText(labels[i], cx, bh - context.dp(10).toFloat(), tp)
        }
    }

    private fun drawIcon(c: Canvas, idx: Int, cx: Float, cy: Float, s: Float) {
        when (idx) {
            0 -> {
                val g = s * 0.42f
                for (dx in intArrayOf(-1, 1)) for (dy in intArrayOf(-1, 1)) {
                    val px = cx + dx * s * 0.55f
                    val py = cy + dy * s * 0.55f
                    c.drawRoundRect(RectF(px - g, py - g, px + g, py + g), 4f, 4f, ip)
                }
            }
            1 -> {
                c.drawCircle(cx, cy, s, ip)
                val p = Path()
                p.moveTo(cx + s * 0.4f, cy - s * 0.4f)
                p.lineTo(cx + s * 0.1f, cy + s * 0.1f)
                p.lineTo(cx - s * 0.4f, cy + s * 0.4f)
                p.lineTo(cx - s * 0.1f, cy - s * 0.1f)
                p.close()
                c.drawPath(p, ip)
            }
            2 -> {
                // Musik (not)
                val hr = s * 0.42f
                val hx = cx - s * 0.35f
                val hy = cy + s * 0.55f
                c.drawOval(RectF(hx - hr * 1.2f, hy - hr, hx + hr * 1.2f, hy + hr), ip)
                val sx = hx + hr * 1.2f
                c.drawLine(sx, hy, sx, cy - s * 0.85f, ip)
                val flag = Path()
                flag.moveTo(sx, cy - s * 0.85f)
                flag.quadTo(sx + s * 0.9f, cy - s * 0.6f, sx + s * 0.6f, cy - s * 0.05f)
                c.drawPath(flag, ip)
            }
            3 -> {
                val bottom = cy + s * 0.85f
                c.drawLine(cx - s * 0.65f, bottom, cx - s * 0.65f, cy - s * 0.1f, ip)
                c.drawLine(cx, bottom, cx, cy - s * 0.9f, ip)
                c.drawLine(cx + s * 0.65f, bottom, cx + s * 0.65f, cy - s * 0.5f, ip)
            }
            else -> {
                c.drawCircle(cx, cy, s * 0.8f, ip)
                c.drawCircle(cx, cy, s * 0.3f, ip)
                for (k in 0 until 8) {
                    val a = k * Math.PI / 4
                    val ca = Math.cos(a).toFloat()
                    val sa = Math.sin(a).toFloat()
                    c.drawLine(cx + ca * s * 0.8f, cy + sa * s * 0.8f, cx + ca * s * 1.15f, cy + sa * s * 1.15f, ip)
                }
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) {
            val i = (e.x / (width / labels.size.toFloat())).toInt().coerceIn(0, labels.size - 1)
            selected = i
            onSelect(i)
        }
        return true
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
fun fmtHM(sec: Long): String = "%d:%02d".format(Locale.US, sec / 3600, (sec % 3600) / 60)
fun fmtKm(m: Double) = "%.2f".format(Locale.US, m / 1000.0)
fun fmt1(v: Float) = "%.1f".format(Locale.US, v)
fun fmtDist(m: Double): String =
    if (m < 1000) "%d m".format(Locale.US, (Math.round(m / 10.0) * 10).toInt()) else "%.1f km".format(Locale.US, m / 1000.0)
fun fmtEta(sec: Double): String {
    val m = Math.round(sec / 60.0).toInt()
    return if (m >= 60) "%d j %d mnt".format(Locale.US, m / 60, m % 60) else "$m mnt"
}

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
