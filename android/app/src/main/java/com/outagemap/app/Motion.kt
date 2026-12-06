package com.outagemap.app

import android.animation.ValueAnimator
import android.view.View
import android.view.animation.PathInterpolator
import kotlin.math.roundToInt

/**
 * Material 3 motion, used everywhere so the whole app moves one way.
 * Animators follow the phone's animation scale, so "Remove animations" turns all of this off.
 */
object Motion {
    /** Things arriving: fast start, long gentle settle. */
    val enter = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
    /** Things leaving: gentle start, fast finish. */
    val exit = PathInterpolator(0.3f, 0f, 0.8f, 0.15f)
    /** Things changing in place. */
    val standard = PathInterpolator(0.2f, 0f, 0f, 1f)

    const val SHORT = 150L
    const val MEDIUM = 300L
    const val LONG = 450L

    /** Fades and lifts a view into place. Every property of the view's animator is set, because they persist. */
    fun rise(view: View, delay: Long, distance: Float) {
        view.alpha = 0f
        view.translationY = distance
        view.animate().alpha(1f).translationY(0f)
                .setStartDelay(delay).setDuration(LONG).setInterpolator(enter).start()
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
