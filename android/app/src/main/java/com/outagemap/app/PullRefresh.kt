package com.outagemap.app

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ScrollView
import kotlin.math.abs
import kotlin.math.exp

/**
 * Pull down at the top of the page to refresh. The spinner follows the finger with growing
 * resistance; past the threshold it stays and spins until [setRefreshing] (false) is called.
 */
class PullRefresh(c: Context, p: Palette, private val scroll: ScrollView) : FrameLayout(c) {
    var onRefresh: (() -> Unit)? = null

    private val spinner = Spinner(c, p)
    private val size = c.dp(40)
    private val trigger = c.dpf(80f)
    private val maxPull = c.dpf(140f)
    private val rest = c.dpf(16f)
    private val slop = ViewConfiguration.get(c).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var dragging = false
    private var pull = 0f
    var refreshing = false
        private set

    init {
        addView(scroll, LayoutParams(MATCH, MATCH))
        addView(spinner, LayoutParams(size, size, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        spinner.translationY = -size.toFloat()
        spinner.alpha = 0f
        spinner.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!isEnabled || refreshing) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = ev.x
                startY = ev.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.y - startY
                val dx = abs(ev.x - startX)
                if (!dragging && dy > slop && dy > dx * 1.5f && !scroll.canScrollVertically(-1)) {
                    dragging = true
                    startY = ev.y // start from here, so the spinner doesn't jump
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return dragging
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.y - startY
                pull = if (dy <= 0f) 0f else maxPull * (1f - exp(-dy / maxPull))
                spinner.animate().cancel()
                val f = (pull / trigger).coerceIn(0f, 1f)
                spinner.translationY = pull - size
                spinner.alpha = f
                spinner.scaleX = 0.6f + 0.4f * f
                spinner.scaleY = spinner.scaleX
                spinner.progress(f)
                spinner.rotation = pull * 1.5f
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                if (pull >= trigger && ev.actionMasked == MotionEvent.ACTION_UP) {
                    setRefreshing(true)
                    onRefresh?.invoke()
                } else {
                    hide()
                }
                pull = 0f
            }
        }
        return true
    }

    fun setRefreshing(on: Boolean) {
        if (on == refreshing) return
        refreshing = on
        spinner.animate().cancel()
        if (on) {
            spinner.progress(1f)
            spinner.animate().translationY(rest).alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.standard).start()
            spinner.spin(true)
        } else {
            hide()
        }
    }

    private fun hide() {
        spinner.animate().alpha(0f).scaleX(0.4f).scaleY(0.4f)
                .setStartDelay(0).setDuration(Motion.SHORT).setInterpolator(Motion.exit)
                .withEndAction {
                    spinner.spin(false)
                    spinner.translationY = -size.toFloat()
                }
                .start()
    }

    /** A round surface with a primary-coloured arc, as Material's pull-to-refresh draws it. */
    private class Spinner(c: Context, p: Palette) : View(c) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = c.dpf(3f)
            strokeCap = Paint.Cap.ROUND
            color = p.primary
        }
        private val rect = RectF()
        private var sweep = 30f
        private val turn = ObjectAnimator.ofFloat(this, View.ROTATION, 0f, 360f).apply {
            duration = 900
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
        }

        init {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(p.card)
            }
            elevation = c.dpf(3f)
        }

        fun progress(f: Float) {
            sweep = 30f + 240f * f
            invalidate()
        }

        fun spin(on: Boolean) {
            if (on) {
                if (!turn.isStarted) turn.start()
            } else {
                turn.cancel()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val inset = context.dpf(11f)
            rect.set(inset, inset, width - inset, height - inset)
            canvas.drawArc(rect, -90f, sweep, false, paint)
        }

        override fun onDetachedFromWindow() {
            turn.cancel()
            super.onDetachedFromWindow()
        }
    }
}
