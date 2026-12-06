package com.outagemap.app

import android.animation.ValueAnimator
import android.view.View
import android.view.animation.PathInterpolator
import kotlin.math.roundToInt

/**
 * The motion tokens, used everywhere so the whole app moves one way: short, and only to show
 * that something changed. Animators follow the phone's animation scale, so "Remove animations"
 * turns all of this off.
 */
object Motion {
    /** Things arriving: fast start, gentle settle. */
    val enter = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
    /** Things leaving: gentle start, fast finish. */
    val exit = PathInterpolator(0.3f, 0f, 0.8f, 0.15f)
    /** Things changing in place. */
    val standard = PathInterpolator(0.2f, 0f, 0f, 1f)

    const val SHORT = 120L
    const val MEDIUM = 200L
    const val LONG = 280L

    /** Fades a view in with a small lift. Every property of the view's animator is set, because they persist. */
    fun rise(view: View, delay: Long, distance: Float) {
        view.alpha = 0f
        view.translationY = distance
        view.animate().alpha(1f).translationY(0f)
                .setStartDelay(delay).setDuration(LONG).setInterpolator(enter).start()
    }

    /** Swaps one view for another with a short crossfade (grid to list, tab to tab). */
    fun crossfade(out: View, into: View, lift: Float) {
        out.animate().cancel()
        into.animate().cancel()
        if (out.visibility == View.VISIBLE && out !== into) {
            out.animate().alpha(0f).setStartDelay(0).setDuration(SHORT).setInterpolator(exit)
                    .withEndAction {
                        out.visibility = View.GONE
                        out.alpha = 1f
                    }.start()
        }
        into.alpha = 0f
        into.translationY = lift
        into.visibility = View.VISIBLE
        into.animate().alpha(1f).translationY(0f).setStartDelay(SHORT / 2).setDuration(MEDIUM).setInterpolator(enter).start()
    }

    /** Animates from one colour to another, reporting each step. */
    fun color(from: Int, to: Int, duration: Long = MEDIUM, update: (Int) -> Unit): ValueAnimator =
        ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = standard
            addUpdateListener { update(mix(from, to, it.animatedValue as Float)) }
            start()
        }
}

/** Blends two ARGB colours; t = 0 gives [a], t = 1 gives [b]. */
fun mix(a: Int, b: Int, t: Float): Int {
    fun ch(shift: Int): Int {
        val x = (a ushr shift) and 0xFF
        val y = (b ushr shift) and 0xFF
        return (x + (y - x) * t).roundToInt().coerceIn(0, 255)
    }
    return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}

/** The same colour at a given opacity (0 to 1). */
fun withAlpha(color: Int, alpha: Float): Int = (color and 0x00FFFFFF) or ((alpha * 255).roundToInt().coerceIn(0, 255) shl 24)
