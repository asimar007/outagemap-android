package com.outagemap.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/* View helpers on the Android framework alone: no AndroidX, no Compose. Values come from Tokens. */

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Int): Int = Math.round(v * resources.displayMetrics.density)
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density

fun csl(color: Int): ColorStateList = ColorStateList.valueOf(color)

fun Context.text(value: CharSequence, sp: Float, color: Int, font: android.graphics.Typeface = Fonts.regular): TextView =
    TextView(this).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        typeface = font
        includeFontPadding = false
    }

/** A TextView in one of the design system's type styles. */
fun Context.text(value: CharSequence, type: Tokens.Type, color: Int = Tokens.Color.TEXT): TextView =
    text(value, type.sp, color, type.font).apply {
        letterSpacing = type.tracking
        if (Build.VERSION.SDK_INT >= 28) {
            lineHeight = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, type.line, resources.displayMetrics))
        } else {
            setLineSpacing(0f, type.line / type.sp)
        }
    }

/** Sets the text only when it differs, so the once-a-second refresh doesn't relayout unchanged views. */
fun TextView.setTextIfChanged(value: CharSequence) {
    if (!TextUtils.equals(text, value)) text = value
}

fun TextView.singleLine(): TextView {
    setSingleLine()
    ellipsize = TextUtils.TruncateAt.END
    return this
}

fun Context.row(gravity: Int = Gravity.CENTER_VERTICAL): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        this.gravity = gravity
    }

fun Context.column(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun lp(width: Int = MATCH, height: Int = WRAP, weight: Float = 0f) = LinearLayout.LayoutParams(width, height, weight)

fun LinearLayout.LayoutParams.margins(start: Int = 0, top: Int = 0, end: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams {
    marginStart = start
    topMargin = top
    marginEnd = end
    bottomMargin = bottom
    return this
}

fun Context.spacer(widthDp: Int = 0, heightDp: Int = 0): View = View(this).apply {
    layoutParams = LinearLayout.LayoutParams(if (widthDp == 0) 0 else dp(widthDp), if (heightDp == 0) 0 else dp(heightDp))
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

/** A flat fill with an optional 1dp border: the only surface style the app uses. */
fun rounded(fill: Int, radius: Float, stroke: Int = 0, strokeWidth: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius
        if (strokeWidth > 0) setStroke(strokeWidth, stroke)
    }

/** A fill with its own radius per corner. */
fun shape(fill: Int, radii: FloatArray, stroke: Int = 0, strokeWidth: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(fill)
        cornerRadii = radii
        if (strokeWidth > 0) setStroke(strokeWidth, stroke)
    }

fun corners(top: Float, bottom: Float) = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)

/** A card surface: the card colour, a 1dp border, a token radius. */
fun Context.surface(radius: Float = Tokens.Radius.LG, fill: Int = Tokens.Color.CARD, border: Int = Tokens.Color.BORDER): GradientDrawable =
    rounded(fill, dpf(radius), border, dp(Tokens.Size.BORDER))

/**
 * Sets a background without letting it change the view's padding. Android replaces a view's
 * padding with its background's, and an InsetDrawable reports its insets as padding, so a ripple
 * built from inset layers would otherwise wipe out a button's side padding.
 */
fun View.setBackgroundKeepingPadding(d: Drawable?) {
    val l = paddingLeft
    val t = paddingTop
    val r = paddingRight
    val b = paddingBottom
    background = d
    setPadding(l, t, r, b)
}

/** Ripple feedback over [content], clipped to [mask]. The view keeps its own padding. */
fun ripple(view: View, color: Int, content: Drawable?, mask: Drawable) {
    view.setBackgroundKeepingPadding(RippleDrawable(csl(color), content, mask))
}

/** Makes a view a button: ripple feedback over an optional background, focusable for keyboards. */
fun Context.pressable(view: View, radiusDp: Float = 0f, content: Drawable? = null, rippleColor: Int = Tokens.Color.PRESSED) {
    ripple(view, rippleColor, content, rounded(Color.WHITE, dpf(radiusDp)))
    view.isClickable = true
    view.isFocusable = true
}

/** A card that is also a button: surface, border and ripple in one. Returns the surface so its border can change. */
fun Context.pressableCard(view: View, radius: Float = Tokens.Radius.MD): GradientDrawable {
    val body = surface(radius)
    pressable(view, radius, body)
    return body
}

fun Context.divider(color: Int = Tokens.Color.BORDER): View =
    View(this).apply {
        setBackgroundColor(color)
        layoutParams = LinearLayout.LayoutParams(MATCH, maxOf(1, dp(Tokens.Size.BORDER)))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

/** A Lucide icon (res/drawable/lucide_*), tinted. */
fun Context.icon(res: Int, sizeDp: Int, tint: Int): ImageView =
    ImageView(this).apply {
        setImageSafely(res)
        imageTintList = csl(tint)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

/** A 48dp icon button (the touch target) with a [glyphDp] glyph and a square ripple. */
fun Context.iconButton(res: Int, tint: Int, label: String, glyphDp: Int = Tokens.Size.ICON, sizeDp: Int = Tokens.Size.TOUCH): ImageView =
    ImageView(this).apply {
        setImageSafely(res)
        imageTintList = csl(tint)
        val pad = dp((sizeDp - glyphDp) / 2)
        setPadding(pad, pad, pad, pad)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        contentDescription = label
        tooltipText = label
        val inset = dp(maxOf(0, (sizeDp - 36) / 2))
        ripple(this, Tokens.Color.PRESSED, null, InsetDrawable(rounded(Color.WHITE, dpf(Tokens.Radius.SM)), inset))
        isClickable = true
        isFocusable = true
    }

fun View.setEnabledDeep(enabled: Boolean) {
    isEnabled = enabled
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).setEnabledDeep(enabled)
}

fun View.heading(): View {
    if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
    return this
}

/** A row that screen readers announce as the switch, checkbox or radio button it controls. */
fun accessibleAs(row: View, className: String, checked: () -> Boolean) {
    row.accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = className
            info.isCheckable = true
            info.isChecked = checked()
        }
    }
}

/** A view that screen readers announce as a button, whatever it is drawn with. */
fun accessibleAsButton(view: View) {
    view.accessibilityDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.className = android.widget.Button::class.java.name
        }
    }
}

/* ---------- Haptics: subtle, and only where something changed ---------- */

object Haptics {
    /** A selection changed: a tab, a segment, a filter. */
    fun tick(v: View) {
        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    /** Something was confirmed: a pull past the threshold, a refresh asked for. */
    fun confirm(v: View) {
        v.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
    }

    /** A switch flipped. */
    fun toggle(v: View, on: Boolean) {
        val c = when {
            Build.VERSION.SDK_INT >= 34 -> if (on) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
            else -> HapticFeedbackConstants.CLOCK_TICK
        }
        v.performHapticFeedback(c)
    }
}

/* ---------- Window and insets ---------- */

/** The space the system takes: bars and cutouts, and the keyboard separately. */
class BarInsets(val bars: Rect, val ime: Int)

@Suppress("DEPRECATION")
fun barInsets(insets: WindowInsets): Rect = windowInsets(insets).bars

@Suppress("DEPRECATION")
fun windowInsets(insets: WindowInsets): BarInsets =
    if (Build.VERSION.SDK_INT >= 30) {
        val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val ime = insets.getInsets(WindowInsets.Type.ime()).bottom
        BarInsets(Rect(i.left, i.top, i.right, i.bottom), ime)
    } else {
        // Before Android 11 the keyboard is folded into the bottom inset; the stable inset is the bar alone.
        val stableBottom = insets.stableInsetBottom
        val bottom = insets.systemWindowInsetBottom
        BarInsets(Rect(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, minOf(bottom, stableBottom)),
                if (bottom > stableBottom) bottom else 0)
    }

/**
 * Draws the window behind the status and navigation bars, with light bar icons on the dark theme.
 * Call after setContentView: on Android 11 to 14, getInsetsController() reads the window's decor without a null check.
 */
@Suppress("DEPRECATION")
fun Window.edgeToEdge() {
    statusBarColor = Color.TRANSPARENT
    navigationBarColor = Color.TRANSPARENT
    if (Build.VERSION.SDK_INT >= 29) {
        isNavigationBarContrastEnforced = false
        isStatusBarContrastEnforced = false
    }
    val decor = decorView
    if (Build.VERSION.SDK_INT >= 30) {
        setDecorFitsSystemWindows(false)
        val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        insetsController?.setSystemBarsAppearance(0, mask)
    } else {
        decor.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }
}

/* ---------- Logos and status glyphs ---------- */

/** dark:invert dark:hue-rotate-180 from primitives.tsx, as one colour matrix. */
private val INVERT_HUE: ColorMatrixColorFilter = run {
    val invert = ColorMatrix(floatArrayOf(
        -1f, 0f, 0f, 0f, 255f,
        0f, -1f, 0f, 0f, 255f,
        0f, 0f, -1f, 0f, 255f,
        0f, 0f, 0f, 1f, 0f))
    val hue = ColorMatrix(floatArrayOf( // hue-rotate(180deg), Filter Effects spec
        -0.574f, 1.43f, 0.144f, 0f, 0f,
        0.426f, 0.43f, 0.144f, 0f, 0f,
        0.426f, 1.43f, -0.856f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f))
    ColorMatrixColorFilter(ColorMatrix().apply { setConcat(hue, invert) })
}

/** A service's official logo. The app is always dark, so logos with dark fills are inverted as on the web app. */
fun Context.logo(name: String, sizeDp: Int = 20): ImageView =
    ImageView(this).apply {
        val res = Logos.of(name)
        if (res != 0) setImageSafely(res)
        if (name in Logos.INVERT_IN_DARK) colorFilter = INVERT_HUE
        scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

/** A logo in a small bordered well: the incident rows, lists and sheets. */
fun Context.logoTile(name: String, tileDp: Int = 36, logoDp: Int = 20): FrameLayout =
    FrameLayout(this).apply {
        background = rounded(Tokens.Color.BG, dpf(Tokens.Radius.SM), Tokens.Color.BORDER, dp(Tokens.Size.BORDER))
        addView(logo(name, logoDp), FrameLayout.LayoutParams(dp(logoDp), dp(logoDp), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(tileDp), dp(tileDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

/** setImageResource, but a drawable that fails to load leaves the image empty rather than crashing. */
fun ImageView.setImageSafely(res: Int) {
    try {
        setImageResource(res)
    } catch (e: RuntimeException) {
        setImageDrawable(null)
    }
}

/** The glyph for a status: check, triangle, cross, wrench, dashed circle. */
fun glyphRes(status: String?): Int = when (status) {
    Status.OPERATIONAL -> R.drawable.lucide_circle_check
    Status.DEGRADED -> R.drawable.lucide_triangle_alert
    Status.OUTAGE -> R.drawable.lucide_circle_x
    Status.MAINTENANCE -> R.drawable.lucide_wrench
    else -> R.drawable.lucide_circle_dashed
}

/** A ScrollView that wraps its content up to a height worked out at measure time (bottom sheets). */
class MaxHeightScrollView(c: Context, private val cap: () -> Int) : ScrollView(c) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val limit = cap()
        val spec = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) limit
                else minOf(limit, MeasureSpec.getSize(heightMeasureSpec))
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(spec, MeasureSpec.AT_MOST))
    }
}
