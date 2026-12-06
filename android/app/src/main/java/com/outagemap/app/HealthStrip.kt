package com.outagemap.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * One bar per service, worst status first: the whole stack at a glance. A service with no data is
 * an outlined bar. It sweeps in from the left when the first statuses arrive, ripples while the
 * first check runs, and changes colour smoothly when a status changes.
 */
class HealthStrip(c: Context, private val p: Palette) : View(c) {
    /** How many bars to show while loading. */
    var count = 0

    private var shown = IntArray(0)
    private var from = IntArray(0)
    private var to = IntArray(0)
    private var hollow = BooleanArray(0)
    private var loading = true
    private var reveal = 1f
    private var phase = 0f
    private var colorAnim: ValueAnimator? = null
    private var sweepAnim: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val shimmer = ValueAnimator.ofFloat(0f, (2 * PI).toFloat()).apply {
        duration = 1600
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    /**
     * @param statuses one per service, in the order to draw; null while the first check runs
     * @param animate blend into the new colours (and sweep in, the first time statuses arrive)
     */
    fun bind(statuses: List<String>?, animate: Boolean) {
        if (statuses == null) {
            loading = true
            if (isAttachedToWindow && !shimmer.isStarted) shimmer.start()
            invalidate()
            return
        }
        val wasLoading = loading
        loading = false
        shimmer.cancel()
        val target = IntArray(statuses.size) { p.fg(statuses[it]) }
        val empty = BooleanArray(statuses.size) { !Status.isKnown(statuses[it]) }
        if (!animate || wasLoading || shown.size != target.size) {
            colorAnim?.cancel()
            shown = target.copyOf()
            from = target
            to = target
            hollow = empty
            if (wasLoading && animate) sweep(0)
            invalidate()
            return
        }
        if (target.contentEquals(to) && empty.contentEquals(hollow)) return
        colorAnim?.cancel()
        from = shown.copyOf()
        to = target
        hollow = empty
        colorAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.LONG
            interpolator = Motion.standard
            addUpdateListener {
                val t = it.animatedValue as Float
                for (i in shown.indices) shown[i] = mix(from[i], to[i], t)
                invalidate()
            }
            start()
        }
    }

    /** The bars grow in from left to right. */
    fun sweep(delay: Long) {
        sweepAnim?.cancel()
        reveal = 0f
        invalidate()
        sweepAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            startDelay = delay
            interpolator = LinearInterpolator()
            addUpdateListener {
                reveal = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
                resolveSize(context.dp(28), heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val n = if (loading) count else shown.size
        if (n == 0 || width == 0) return
        val c = context
        val w = width.toFloat()
        val h = height.toFloat()
        val gap = max(c.dpf(1.5f), min(c.dpf(3f), w * 0.3f / n))
        val bar = max(c.dpf(1f), (w - gap * (n - 1)) / n)
        val radius = min(bar / 2, c.dpf(3f))
        val stroke = c.dpf(1.25f)
        val spread = 10f
        for (i in 0 until n) {
            // Entrance: each bar grows from its centre a little after the one before it.
            val local = ((reveal * (n + spread) - i) / spread).coerceIn(0f, 1f)
            val grow = Motion.enter.getInterpolation(local)
            if (grow <= 0f) continue
            val bh = h * grow
            val x = i * (bar + gap)
            rect.set(x, (h - bh) / 2, x + bar, (h + bh) / 2)
            if (loading) {
                val wave = (sin(phase - i * 0.3f) + 1f) / 2f
                paint.style = Paint.Style.FILL
                paint.color = withAlpha(p.fg(null), 0.18f + 0.42f * wave)
            } else if (hollow.getOrElse(i) { true }) {
                rect.inset(stroke / 2, stroke / 2)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = stroke
                paint.color = p.fg(null)
            } else {
                paint.style = Paint.Style.FILL
                paint.color = shown[i]
            }
            paint.alpha = (paint.alpha * grow).toInt()
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (loading && !shimmer.isStarted) shimmer.start()
    }

    override fun onDetachedFromWindow() {
        shimmer.cancel()
        colorAnim?.end()
        sweepAnim?.end()
        super.onDetachedFromWindow()
    }
}
