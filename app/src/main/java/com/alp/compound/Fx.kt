package com.alp.compound

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

// 0.6 "make it attractive": small custom views. Everything is drawn here; no images, no libraries.

private fun Context.sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

/** Mixes two colours: t = 0 gives a, t = 1 gives b. */
fun mixColor(a: Int, b: Int, t: Float): Int {
    val f = t.coerceIn(0f, 1f)
    fun ch(s: Int) = (((a shr s) and 0xFF) * (1 - f) + ((b shr s) and 0xFF) * f).toInt() shl s
    return ch(24) or ch(16) or ch(8) or ch(0)
}

/** A short burst of confetti over the app, centred on (x, y) in the window's content frame. */
class ConfettiView(context: Context, private val cx: Float, private val cy: Float, count: Int = 26, private val spread: Float = 1f) : View(context) {
    private class Bit(val angle: Double, val speed: Float, val color: Int, val size: Float, val spin: Float)

    private val colors = listOf(0xFF2E7D5B, 0xFFF2B33D, 0xFFE5533D, 0xFF4C7BD9, 0xFF8A63D2, 0xFF3AA6A6).map { it.toInt() }
    private val bits = List(count) {
        Bit(Math.random() * Math.PI * 2, (0.5f + Math.random().toFloat()) * spread, colors[it % colors.size],
            (4 + Math.random() * 4).toFloat(), (Math.random() * 720 - 360).toFloat())
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private val d = resources.displayMetrics.density

    override fun onDraw(c: Canvas) {
        for (b in bits) {
            val dist = b.speed * 130 * d * t
            val x = cx + (cos(b.angle) * dist).toFloat()
            val y = cy + (sin(b.angle) * dist).toFloat() + 160 * d * t * t
            paint.color = b.color
            paint.alpha = (255 * (1 - t)).toInt().coerceIn(0, 255)
            c.save()
            c.rotate(b.spin * t, x, y)
            c.drawRect(x - b.size * d / 2, y - b.size * d / 4, x + b.size * d / 2, y + b.size * d / 4, paint)
            c.restore()
        }
    }

    companion object {
        /** Bursts from the middle of `anchor` (or the top of the screen if null). */
        fun burst(anchor: View?, root: ViewGroup, count: Int = 26, spread: Float = 1f) {
            val frame = root.rootView.findViewById<FrameLayout>(android.R.id.content) ?: return
            val loc = IntArray(2)
            val fl = IntArray(2)
            frame.getLocationOnScreen(fl)
            val x: Float
            val y: Float
            if (anchor != null) {
                anchor.getLocationOnScreen(loc)
                x = (loc[0] - fl[0] + anchor.width / 2).toFloat()
                y = (loc[1] - fl[1] + anchor.height / 2).toFloat()
            } else {
                x = frame.width / 2f
                y = frame.height / 4f
            }
            val v = ConfettiView(frame.context, x, y, count, spread)
            frame.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1100
                addUpdateListener { v.t = it.animatedValue as Float; v.invalidate() }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) { frame.removeView(v) }
                })
                start()
            }
        }
    }
}

/**
 * Body journey: a track from the starting weight (left) to the target (right), a dot at every whole
 * kg in between, and the 7-day average sliding along it.
 */
class JourneyBar(context: Context) : View(context) {
    var start = 0.0
    var target = 0.0
    var current = 0.0
    var compact = false
    private var shown = -1f
    private val d = resources.displayMetrics.density
    private val brand = context.getColor(R.color.brand)
    private val track = context.getColor(R.color.field)
    private val textC = context.getColor(R.color.text_secondary)
    private val surface = context.getColor(R.color.surface)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = context.sp(11f); color = textC }

    fun fraction(): Float = if (start == target) 0f else ((start - current) / (start - target)).toFloat().coerceIn(0f, 1f)

    /** Slides the marker from where it was (or from the start) to the current position. */
    fun animateIn(animate: Boolean) {
        val to = fraction()
        if (!animate) { shown = to; invalidate(); return }
        ValueAnimator.ofFloat(0f, to).apply {
            duration = 900
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val f = if (shown < 0) fraction() else shown
        val left = 10 * d
        val right = width - 10 * d
        val h = if (compact) 10 * d else 14 * d
        val cy = if (compact) height / 2f else 18 * d
        p.color = track
        c.drawRoundRect(RectF(left, cy - h / 2, right, cy + h / 2), h / 2, h / 2, p)
        val x = left + (right - left) * f
        p.color = mixColor(brand, 0xFFF2B33D.toInt(), f * 0.6f)
        c.drawRoundRect(RectF(left, cy - h / 2, maxOf(x, left + h), cy + h / 2), h / 2, h / 2, p)
        // A dot at every whole kg between start and target.
        val hi = Math.floor(start).toInt()
        val lo = Math.ceil(target).toInt()
        if (start > target && hi - lo <= 60) for (kg in hi downTo lo) {
            if (kg >= start || kg <= target) continue
            val fx = left + (right - left) * ((start - kg) / (start - target)).toFloat()
            p.color = if (fx <= x) surface else textC
            p.alpha = if (fx <= x) 230 else 110
            c.drawCircle(fx, cy, 2.2f * d, p)
            p.alpha = 255
        }
        p.color = surface
        c.drawCircle(x, cy, h * 0.95f, p)
        p.color = brand
        c.drawCircle(x, cy, h * 0.7f, p)
        if (!compact) {
            tp.textAlign = Paint.Align.LEFT
            c.drawText(fmtKg(start) + " kg", left, cy + h + 16 * d, tp)
            tp.textAlign = Paint.Align.RIGHT
            c.drawText(fmtKg(target) + " kg", right, cy + h + 16 * d, tp)
        }
    }

    override fun onMeasure(w: Int, h: Int) =
        setMeasuredDimension(MeasureSpec.getSize(w), ((if (compact) 22 else 52) * d).toInt())
}

/** The compound curve: total weekly volume as a smooth filled area. */
class CurveView(context: Context) : View(context) {
    var values: List<Double> = emptyList()
    var mini = false
    private var grow = 1f
    private val d = resources.displayMetrics.density
    private val brand = context.getColor(R.color.brand)
    private val textC = context.getColor(R.color.text_secondary)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = brand }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = brand }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = context.sp(10f); color = textC }

    fun animateIn(animate: Boolean) {
        if (!animate) return
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { grow = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        if (values.size < 2) return
        val left = if (mini) 2 * d else 6 * d
        val right = width - (if (mini) 2 * d else 6 * d)
        val top = 6 * d
        val bottom = height - (if (mini) 2 * d else 16 * d)
        val max = maxOf(values.max(), 1.0)
        val pts = values.mapIndexed { i, v ->
            Pair(left + (right - left) * i / (values.size - 1), bottom - (bottom - top) * (v / max).toFloat() * grow)
        }
        val path = Path()
        path.moveTo(pts[0].first, pts[0].second)
        for (i in 1 until pts.size) {
            val (x0, y0) = pts[i - 1]
            val (x1, y1) = pts[i]
            val mx = (x0 + x1) / 2
            path.cubicTo(mx, y0, mx, y1, x1, y1)
        }
        val area = Path(path)
        area.lineTo(pts.last().first, bottom)
        area.lineTo(pts[0].first, bottom)
        area.close()
        fill.shader = android.graphics.LinearGradient(0f, top, 0f, bottom,
            (brand and 0x00FFFFFF) or 0x66000000, (brand and 0x00FFFFFF) or 0x08000000, android.graphics.Shader.TileMode.CLAMP)
        c.drawPath(area, fill)
        line.strokeWidth = (if (mini) 2f else 3f) * d
        c.drawPath(path, line)
        if (!mini) {
            tp.textAlign = Paint.Align.LEFT
            c.drawText("first week", left, height - 3 * d, tp)
            tp.textAlign = Paint.Align.RIGHT
            c.drawText("last full week", right, height - 3 * d, tp)
        }
    }
}

/** Draws the protein ring: a track and an arc for `frac` (0..1, can go past 1), with text in the middle. */
fun drawRing(c: Canvas, cx: Float, cy: Float, r: Float, stroke: Float, frac: Float, track: Int, color: Int, text: String?, textColor: Int, textSize: Float, sub: String?, subColor: Int) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.style = Paint.Style.STROKE
    p.strokeWidth = stroke
    p.strokeCap = Paint.Cap.ROUND
    p.color = track
    val box = RectF(cx - r, cy - r, cx + r, cy + r)
    c.drawArc(box, 0f, 360f, false, p)
    p.color = color
    val sweep = 360f * frac.coerceIn(0f, 1f)
    if (sweep > 0.5f) c.drawArc(box, -90f, sweep, false, p)
    if (text != null) {
        val tp = Paint(Paint.ANTI_ALIAS_FLAG)
        tp.textAlign = Paint.Align.CENTER
        tp.textSize = textSize
        tp.color = textColor
        tp.isFakeBoldText = true
        val ty = if (sub == null) cy + textSize / 3 else cy + textSize / 6
        c.drawText(text, cx, ty, tp)
        if (sub != null) {
            tp.isFakeBoldText = false
            tp.textSize = textSize * 0.5f
            tp.color = subColor
            c.drawText(sub, cx, ty + textSize * 0.75f, tp)
        }
    }
}

/** The protein ring on Today. */
class ProteinRing(context: Context) : View(context) {
    var grams = 0
    var target = DEFAULT_PROTEIN
    private var shown = -1f
    private val d = resources.displayMetrics.density
    var typeface: android.graphics.Typeface? = null

    fun animateTo(from: Int, animate: Boolean) {
        if (!animate || from == grams) { shown = -1f; invalidate(); return }
        ValueAnimator.ofFloat(from.toFloat(), grams.toFloat()).apply {
            duration = 600
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val g = if (shown < 0) grams.toFloat() else shown
        val frac = if (target <= 0) 0f else g / target
        val brand = context.getColor(R.color.brand)
        val col = if (frac >= 1f) mixColor(brand, 0xFFF2B33D.toInt(), 0.5f) else brand
        val size = minOf(width, height).toFloat()
        drawRing(c, width / 2f, height / 2f, size / 2 - 8 * d, 9 * d, frac, context.getColor(R.color.field), col,
            String.format(Locale.US, "%d", g.toInt()), context.getColor(R.color.text_primary), size * 0.24f,
            "of $target g", context.getColor(R.color.text_secondary))
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((112 * d).toInt(), (112 * d).toInt())
}
