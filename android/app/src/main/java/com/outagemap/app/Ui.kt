package com.outagemap.app

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Checkable
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/* The app's design system, on the Android framework alone: no AndroidX, no Compose. */

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/**
 * Colour roles. The accent and surface roles follow the wallpaper on Android 12 and newer
 * (dynamic colour); older phones use the set in res/values. Status colours are the same on
 * every phone, because colour means status.
 */
class Palette(c: Context) {
    val dark = (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    val primary: Int
    val onPrimary: Int
    val primaryContainer: Int
    val onPrimaryContainer: Int
    val secondaryContainer: Int
    val onSecondaryContainer: Int
    /** The page behind everything. */
    val page: Int
    /** Lists, rows and sheets on the page. */
    val card: Int
    /** Fills that sit on cards: the off switch track, logo tiles, skeletons. */
    val cardHigh: Int
    /** The top bar once content scrolls under it. */
    val barScrolled: Int
    val onSurface: Int
    val onSurfaceVariant: Int
    val outline: Int
    val outlineVariant: Int
    val inverseSurface: Int
    val inverseOnSurface: Int

    init {
        if (Build.VERSION.SDK_INT >= 31) {
            val s = { id: Int -> c.getColor(id) }
            if (dark) {
                primary = s(android.R.color.system_accent1_200)
                onPrimary = s(android.R.color.system_accent1_800)
                primaryContainer = s(android.R.color.system_accent1_700)
                onPrimaryContainer = s(android.R.color.system_accent1_100)
                secondaryContainer = s(android.R.color.system_accent2_700)
                onSecondaryContainer = s(android.R.color.system_accent2_100)
                page = mix(s(android.R.color.system_neutral1_900), s(android.R.color.system_neutral1_1000), 0.45f)
                card = mix(s(android.R.color.system_neutral1_900), s(android.R.color.system_neutral1_800), 0.25f)
                cardHigh = mix(s(android.R.color.system_neutral1_900), s(android.R.color.system_neutral1_800), 0.75f)
                barScrolled = mix(s(android.R.color.system_neutral1_900), s(android.R.color.system_neutral1_800), 0.1f)
                onSurface = s(android.R.color.system_neutral1_100)
                onSurfaceVariant = s(android.R.color.system_neutral2_200)
                outline = s(android.R.color.system_neutral2_400)
                outlineVariant = s(android.R.color.system_neutral2_700)
                inverseSurface = s(android.R.color.system_neutral1_100)
                inverseOnSurface = s(android.R.color.system_neutral1_800)
            } else {
                primary = s(android.R.color.system_accent1_600)
                onPrimary = s(android.R.color.system_accent1_0)
                primaryContainer = s(android.R.color.system_accent1_100)
                onPrimaryContainer = s(android.R.color.system_accent1_900)
                secondaryContainer = s(android.R.color.system_accent2_100)
                onSecondaryContainer = s(android.R.color.system_accent2_900)
                page = s(android.R.color.system_neutral1_50)
                card = s(android.R.color.system_neutral1_10)
                cardHigh = mix(s(android.R.color.system_neutral1_50), s(android.R.color.system_neutral1_100), 0.6f)
                barScrolled = mix(s(android.R.color.system_neutral1_50), s(android.R.color.system_neutral1_100), 0.5f)
                onSurface = s(android.R.color.system_neutral1_900)
                onSurfaceVariant = s(android.R.color.system_neutral2_700)
                outline = s(android.R.color.system_neutral2_500)
                outlineVariant = s(android.R.color.system_neutral2_200)
                inverseSurface = s(android.R.color.system_neutral1_800)
                inverseOnSurface = s(android.R.color.system_neutral1_50)
            }
        } else {
            primary = c.getColor(R.color.primary)
            onPrimary = c.getColor(R.color.on_primary)
            primaryContainer = c.getColor(R.color.primary_container)
            onPrimaryContainer = c.getColor(R.color.on_primary_container)
            secondaryContainer = c.getColor(R.color.secondary_container)
            onSecondaryContainer = c.getColor(R.color.on_secondary_container)
            page = c.getColor(R.color.page)
            card = c.getColor(R.color.card)
            cardHigh = c.getColor(R.color.card_high)
            barScrolled = c.getColor(R.color.bar_scrolled)
            onSurface = c.getColor(R.color.on_surface)
            onSurfaceVariant = c.getColor(R.color.on_surface_variant)
            outline = c.getColor(R.color.outline)
            outlineVariant = c.getColor(R.color.outline_variant)
            inverseSurface = c.getColor(R.color.inverse_surface)
            inverseOnSurface = c.getColor(R.color.inverse_on_surface)
        }
    }

    private val okFg = c.getColor(R.color.ok_fg)
    private val okContainer = c.getColor(R.color.ok_container)
    private val okOn = c.getColor(R.color.ok_on)
    private val warnFg = c.getColor(R.color.warn_fg)
    private val warnContainer = c.getColor(R.color.warn_container)
    private val warnOn = c.getColor(R.color.warn_on)
    private val downFg = c.getColor(R.color.down_fg)
    private val downContainer = c.getColor(R.color.down_container)
    private val downOn = c.getColor(R.color.down_on)
    private val maintFg = c.getColor(R.color.maint_fg)
    private val maintContainer = c.getColor(R.color.maint_container)
    private val maintOn = c.getColor(R.color.maint_on)
    private val unknownFg = c.getColor(R.color.unknown_fg)
    private val unknownContainer = c.getColor(R.color.unknown_container)
    private val unknownOn = c.getColor(R.color.unknown_on)

    /** Touch feedback: the text colour at 12%. */
    val press = withAlpha(onSurface, 0.12f)
    /** Behind sheets. */
    val scrim = 0x66000000
    /** The square behind each logo. */
    val tile = if (dark) cardHigh else page

    /** Status colour for text and glyphs on the page or a card. */
    fun fg(status: String?): Int = when (status) {
        Status.OPERATIONAL -> okFg
        Status.DEGRADED -> warnFg
        Status.OUTAGE -> downFg
        Status.MAINTENANCE -> maintFg
        else -> unknownFg
    }

    /** A soft fill tinted by status (the hero, issue cards). */
    fun container(status: String?): Int = when (status) {
        Status.OPERATIONAL -> okContainer
        Status.DEGRADED -> warnContainer
        Status.OUTAGE -> downContainer
        Status.MAINTENANCE -> maintContainer
        else -> unknownContainer
    }

    /** Text and icons on [container]. */
    fun onContainer(status: String?): Int = when (status) {
        Status.OPERATIONAL -> okOn
        Status.DEGRADED -> warnOn
        Status.OUTAGE -> downOn
        Status.MAINTENANCE -> maintOn
        else -> unknownOn
    }
}

/** Figtree, a variable font (assets/fonts, SIL Open Font License), at the weights the type scale uses. */
object Fonts {
    var regular: Typeface = Typeface.DEFAULT
        private set
    var medium: Typeface = Typeface.DEFAULT
        private set
    var semibold: Typeface = Typeface.DEFAULT_BOLD
        private set
    val mono: Typeface = Typeface.MONOSPACE
    private var loaded = false

    fun init(c: Context) {
        if (loaded) return
        loaded = true
        regular = load(c, 400) ?: Typeface.DEFAULT
        medium = load(c, 500) ?: system(500)
        semibold = load(c, 600) ?: system(600)
    }

    private fun load(c: Context, weight: Int): Typeface? = try {
        Typeface.Builder(c.applicationContext.assets, "fonts/Figtree.ttf")
                .setFontVariationSettings("'wght' $weight")
                .build()
    } catch (e: RuntimeException) {
        null // the platform font still reads well
    }

    private fun system(weight: Int): Typeface =
        if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, weight, false)
        else Typeface.create("sans-serif-medium", Typeface.NORMAL)
}

/** The type scale (sp size, sp line height, weight). */
enum class TypeScale(val sp: Float, val line: Float, val weight: Int) {
    HEADLINE(26f, 32f, 600),
    TITLE_LARGE(22f, 28f, 600),
    SECTION(18f, 24f, 600),
    TITLE_MEDIUM(16f, 22f, 600),
    TITLE_SMALL(14f, 20f, 600),
    BODY_LARGE(16f, 22f, 400),
    BODY_MEDIUM(14f, 20f, 400),
    BODY_SMALL(12f, 16f, 400),
    LABEL_LARGE(14f, 20f, 500),
    LABEL_MEDIUM(12f, 16f, 500);

    val font: Typeface
        get() = when (weight) {
            600 -> Fonts.semibold
            500 -> Fonts.medium
            else -> Fonts.regular
        }
}

fun Context.dp(v: Int): Int = Math.round(v * resources.displayMetrics.density)
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density

fun csl(color: Int): ColorStateList = ColorStateList.valueOf(color)

fun Context.text(value: CharSequence, sp: Float, color: Int, font: Typeface = Fonts.regular): TextView =
    TextView(this).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        typeface = font
    }

fun Context.text(value: CharSequence, type: TypeScale, color: Int): TextView =
    text(value, type.sp, color, type.font).apply {
        if (Build.VERSION.SDK_INT >= 28) {
            lineHeight = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, type.line, resources.displayMetrics))
        }
    }

/** Sets the text only when it differs, so the once-a-second refresh doesn't relayout unchanged rows. */
fun TextView.setTextIfChanged(value: CharSequence) {
    if (!TextUtils.equals(text, value)) text = value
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

fun rounded(fill: Int, radius: Float, stroke: Int = 0, strokeWidth: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radius
        if (strokeWidth > 0) setStroke(strokeWidth, stroke)
    }

/** A fill with its own radius per corner: [top] for both top corners, [bottom] for both bottom ones. */
fun shape(fill: Int, radii: FloatArray, stroke: Int = 0, strokeWidth: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(fill)
        cornerRadii = radii
        if (strokeWidth > 0) setStroke(strokeWidth, stroke)
    }

fun corners(top: Float, bottom: Float) = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)

/**
 * The corners of item [index] of [count] in a segmented list: the group's outer corners are
 * round (20dp), the corners between items small (4dp), and items sit 2dp apart.
 */
fun Context.segment(index: Int, count: Int): FloatArray {
    val outer = dpf(20f)
    val inner = dpf(4f)
    return corners(if (index == 0) outer else inner, if (index == count - 1) outer else inner)
}

/** Ripple feedback over [content], clipped to [mask]. */
fun ripple(view: View, color: Int, content: Drawable?, mask: Drawable) {
    view.background = RippleDrawable(csl(color), content, mask)
}

/** Makes a view a button: ripple feedback over an optional background, focusable for keyboards. */
fun Context.pressable(view: View, p: Palette, radiusDp: Int = 0, content: Drawable? = null, rippleColor: Int = p.press) {
    ripple(view, rippleColor, content, rounded(Color.WHITE, dpf(radiusDp.toFloat())))
    view.isClickable = true
    view.isFocusable = true
}

/** Makes a view a button with a per-corner shape; returns the fill so its colour can be animated. */
fun pressableShape(view: View, fill: Int, radii: FloatArray, rippleColor: Int): GradientDrawable {
    val content = shape(fill, radii)
    ripple(view, rippleColor, content, shape(Color.WHITE, radii))
    view.isClickable = true
    view.isFocusable = true
    return content
}

/** A Lucide icon (res/drawable/lucide_*), tinted. */
fun Context.icon(res: Int, sizeDp: Int, tint: Int): ImageView =
    ImageView(this).apply {
        setImageSafely(res)
        imageTintList = csl(tint)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

/** A 48dp icon button (the touch target) with a 24dp glyph and a 40dp round ripple. */
fun Context.iconButton(res: Int, p: Palette, tint: Int, label: String, rippleColor: Int = p.press): ImageView =
    ImageView(this).apply {
        setImageSafely(res)
        imageTintList = csl(tint)
        val pad = dp(12)
        setPadding(pad, pad, pad, pad)
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        contentDescription = label
        tooltipText = label
        val circle = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
        }
        ripple(this, rippleColor, null, InsetDrawable(circle, dp(4)))
        isClickable = true
        isFocusable = true
    }

enum class ButtonStyle { FILLED, TONAL, TEXT }

/**
 * A Material 3 button: a 40dp pill inside a 48dp touch target, with an optional leading icon.
 */
fun Context.button(label: String, p: Palette, style: ButtonStyle, iconRes: Int = 0): TextView {
    val (fill, fg) = when (style) {
        ButtonStyle.FILLED -> p.primary to p.onPrimary
        ButtonStyle.TONAL -> p.secondaryContainer to p.onSecondaryContainer
        ButtonStyle.TEXT -> Color.TRANSPARENT to p.primary
    }
    return text(label, TypeScale.LABEL_LARGE, fg).apply {
        gravity = Gravity.CENTER
        minHeight = dp(48)
        val side = if (style == ButtonStyle.TEXT) dp(12) else dp(24)
        setPadding(if (iconRes != 0 && style != ButtonStyle.TEXT) dp(16) else side, 0, side, 0)
        if (iconRes != 0) {
            getDrawable(iconRes)?.mutate()?.let { d ->
                d.setTint(fg)
                d.setBounds(0, 0, dp(18), dp(18))
                setCompoundDrawablesRelative(d, null, null, null)
                compoundDrawablePadding = dp(8)
            }
        }
        val v = dp(4)
        val r = dpf(20f)
        val body = rounded(fill, r)
        ripple(this, withAlpha(fg, 0.12f), InsetDrawable(body, 0, v, 0, v), InsetDrawable(rounded(Color.WHITE, r), 0, v, 0, v))
        isClickable = true
        isFocusable = true
    }
}

/** A text button in the primary colour. */
fun Context.link(label: CharSequence, p: Palette, onClick: () -> Unit): TextView =
    button(label.toString(), p, ButtonStyle.TEXT).apply { setOnClickListener { onClick() } }

fun Context.heading(label: String, color: Int): TextView =
    text(label, TypeScale.SECTION, color).apply {
        if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
    }

fun View.setEnabledDeep(enabled: Boolean) {
    isEnabled = enabled
    if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).setEnabledDeep(enabled)
}

/** System bar and display cutout insets, on every Android version the app supports. */
@Suppress("DEPRECATION")
fun barInsets(insets: WindowInsets): Rect =
    if (Build.VERSION.SDK_INT >= 30) {
        val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        Rect(i.left, i.top, i.right, i.bottom)
    } else {
        Rect(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
    }

/**
 * Draws the window behind the status and navigation bars, with bar icons that suit the theme.
 * Call after setContentView: on Android 11 to 14, getInsetsController() reads the window's decor without a null check.
 */
@Suppress("DEPRECATION")
fun Window.edgeToEdge(dark: Boolean) {
    statusBarColor = Color.TRANSPARENT
    navigationBarColor = Color.TRANSPARENT
    val decor = decorView
    if (Build.VERSION.SDK_INT >= 30) {
        setDecorFitsSystemWindows(false)
        val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        insetsController?.setSystemBarsAppearance(if (dark) 0 else mask, mask)
    } else {
        var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        if (!dark) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        decor.systemUiVisibility = flags
    }
}

/** Bars painted in [color] with icons that suit the theme, for windows that don't go edge to edge. */
@Suppress("DEPRECATION")
fun Window.solidBars(color: Int, dark: Boolean) {
    statusBarColor = color
    navigationBarColor = color
    if (Build.VERSION.SDK_INT >= 30) {
        val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        insetsController?.setSystemBarsAppearance(if (dark) 0 else mask, mask)
    } else {
        val light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        decorView.systemUiVisibility = if (dark) decorView.systemUiVisibility and light.inv() else decorView.systemUiVisibility or light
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

fun Context.logo(name: String, p: Palette, sizeDp: Int = 16): ImageView =
    ImageView(this).apply {
        val res = Logos.of(name)
        if (res != 0) setImageSafely(res)
        if (p.dark && name in Logos.INVERT_IN_DARK) colorFilter = INVERT_HUE
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

/** A service's logo on a rounded square, the way app lists show icons. */
fun Context.logoTile(name: String, p: Palette, tileDp: Int = 40, logoDp: Int = 22, fill: Int = p.tile): FrameLayout =
    FrameLayout(this).apply {
        background = rounded(fill, dpf(tileDp * 0.3f))
        addView(logo(name, p, logoDp), FrameLayout.LayoutParams(dp(logoDp), dp(logoDp), Gravity.CENTER))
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

fun glyphRes(status: String?): Int = when (status) {
    Status.OPERATIONAL -> R.drawable.lucide_circle_check
    Status.DEGRADED -> R.drawable.lucide_circle_alert
    Status.OUTAGE -> R.drawable.lucide_circle_x
    Status.MAINTENANCE -> R.drawable.lucide_wrench
    else -> R.drawable.lucide_circle_dashed
}

/** A rounded placeholder that pulses while there is nothing to show yet. */
class Skeleton(c: Context, p: Palette, widthDp: Int, heightDp: Int) {
    val view: View = View(c).apply {
        background = rounded(p.cardHigh, c.dpf(heightDp / 2f))
        layoutParams = LinearLayout.LayoutParams(c.dp(widthDp), c.dp(heightDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val pulse = ObjectAnimator.ofFloat(view, View.ALPHA, 1f, 0.45f).apply {
        duration = 900
        repeatCount = ValueAnimator.INFINITE
        repeatMode = ValueAnimator.REVERSE
    }

    init {
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                if (v.visibility == View.VISIBLE && !pulse.isStarted) pulse.start()
            }

            override fun onViewDetachedFromWindow(v: View) {
                pulse.cancel()
            }
        })
    }

    fun show() {
        view.visibility = View.VISIBLE
        if (view.isAttachedToWindow && !pulse.isStarted) pulse.start()
    }

    fun hide() {
        pulse.cancel()
        view.alpha = 1f
        view.visibility = View.GONE
    }
}

/** A service's status as a line: glyph, words in the status colour, and an optional note ("started 12m ago"). */
class StatusLine(private val c: Context, private val p: Palette) {
    val view: LinearLayout = c.row()
    private val glyph = c.icon(R.drawable.lucide_circle_dashed, 16, p.onSurfaceVariant)
    private val label = c.text("", TypeScale.BODY_MEDIUM, p.onSurfaceVariant).apply {
        setSingleLine()
        ellipsize = TextUtils.TruncateAt.END
    }
    private val skeleton = Skeleton(c, p, 112, 12)

    init {
        view.addView(glyph)
        view.addView(label, lp(0, WRAP, 1f).margins(start = c.dp(6)))
        view.addView(skeleton.view)
    }

    /** The words read out for this line. */
    var spoken: String = ""
        private set
    private var shownStatus: String? = null

    fun bind(status: String?, failed: Boolean, note: String?) {
        if (status == null) {
            glyph.visibility = View.GONE
            shownStatus = null
            if (failed) {
                skeleton.hide()
                label.visibility = View.VISIBLE
                label.text = "Unknown"
                label.setTextColor(p.onSurfaceVariant)
                spoken = "Unknown"
            } else {
                label.visibility = View.GONE
                skeleton.show()
                spoken = "Checking"
            }
            return
        }
        if (skeleton.view.visibility != View.GONE) skeleton.hide()
        glyph.visibility = View.VISIBLE
        label.visibility = View.VISIBLE
        if (status != shownStatus) {
            shownStatus = status
            glyph.setImageResource(glyphRes(status))
            glyph.imageTintList = csl(p.fg(status))
            label.setTextColor(if (status == Status.OPERATIONAL) p.onSurfaceVariant else p.fg(status))
        }
        val words = Status.longLabel(status) + if (note != null) ", $note" else ""
        label.setTextIfChanged(words)
        spoken = words
    }
}

/** A Material 3 filter chip: outlined when off, filled with a check when on. */
class Chip(private val c: Context, private val p: Palette, label: String) {
    val view: TextView = c.text(label, TypeScale.LABEL_LARGE, p.onSurfaceVariant)
    private val fill = rounded(withAlpha(p.secondaryContainer, 0f), c.dpf(8f), p.outline, c.dp(1))
    private val check: Drawable? = c.getDrawable(R.drawable.lucide_check)?.mutate()?.apply {
        setBounds(0, 0, c.dp(18), c.dp(18))
        setTint(p.onSecondaryContainer)
    }
    private var on = false
    private var anim: ValueAnimator? = null

    init {
        view.gravity = Gravity.CENTER
        view.minHeight = c.dp(48)
        view.setPadding(c.dp(16), 0, c.dp(16), 0)
        view.compoundDrawablePadding = c.dp(8)
        val v = c.dp(8)
        ripple(view, p.press, InsetDrawable(fill, 0, v, 0, v), InsetDrawable(rounded(Color.WHITE, c.dpf(8f)), 0, v, 0, v))
        view.isClickable = true
        view.isFocusable = true
        view.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.CheckBox::class.java.name
                info.isCheckable = true
                info.isChecked = on
            }
        }
    }

    fun setSelected(selected: Boolean, animate: Boolean) {
        on = selected
        view.isSelected = selected
        view.setCompoundDrawablesRelative(if (selected) check else null, null, null, null)
        view.setPadding(c.dp(if (selected) 8 else 16), 0, c.dp(16), 0)
        anim?.cancel()
        val apply = { t: Float ->
            fill.setColor(withAlpha(p.secondaryContainer, t))
            fill.setStroke(c.dp(1), withAlpha(p.outline, 1f - t))
            view.setTextColor(mix(p.onSurfaceVariant, p.onSecondaryContainer, t))
        }
        val target = if (selected) 1f else 0f
        if (!animate) {
            apply(target)
            return
        }
        anim = ValueAnimator.ofFloat(1f - target, target).apply {
            duration = Motion.SHORT
            interpolator = Motion.standard
            addUpdateListener { apply(it.animatedValue as Float) }
            start()
        }
    }
}

/**
 * An on/off control drawn like the Android 12+ switch: an outlined track with a small thumb when off,
 * a filled track with a large thumb carrying a check when on.
 */
class ToggleSwitch(c: Context, private val p: Palette) : View(c), Checkable {
    private var on = false
    private var position = 0f
    private var anim: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val tick = Path()
    var onChange: ((Boolean) -> Unit)? = null

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener {
            toggle()
            onChange?.invoke(on)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(context.dp(52), context.dp(32))
    }

    override fun isChecked(): Boolean = on

    override fun setChecked(checked: Boolean) = setChecked(checked, isAttachedToWindow)

    fun setChecked(checked: Boolean, animate: Boolean) {
        if (checked == on && anim?.isRunning != true) {
            position = if (on) 1f else 0f
            return
        }
        on = checked
        anim?.cancel()
        val target = if (checked) 1f else 0f
        if (!animate) {
            position = target
            invalidate()
            return
        }
        anim = ValueAnimator.ofFloat(position, target).apply {
            duration = Motion.MEDIUM
            interpolator = Motion.standard
            addUpdateListener {
                position = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun toggle() = setChecked(!on)

    override fun onDraw(canvas: Canvas) {
        val c = context
        val w = width.toFloat()
        val h = height.toFloat()
        val t = position
        val stroke = c.dpf(2f)
        // Track
        rect.set(0f, 0f, w, h)
        paint.style = Paint.Style.FILL
        paint.color = mix(p.cardHigh, p.primary, t)
        canvas.drawRoundRect(rect, h / 2, h / 2, paint)
        if (t < 1f) {
            rect.set(stroke / 2, stroke / 2, w - stroke / 2, h - stroke / 2)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.color = withAlpha(p.outline, 1f - t)
            canvas.drawRoundRect(rect, h / 2, h / 2, paint)
        }
        // Thumb: 16dp off, 24dp on
        val r = c.dpf(8f) + c.dpf(4f) * t
        val cx = c.dpf(16f) + c.dpf(20f) * t
        val cy = h / 2
        paint.style = Paint.Style.FILL
        paint.color = mix(p.outline, p.onPrimary, t)
        canvas.drawCircle(cx, cy, r, paint)
        // Check on the thumb
        if (t > 0.5f) {
            val k = (t - 0.5f) * 2
            val u = c.dpf(1f)
            tick.reset()
            tick.moveTo(cx - 4.5f * u * k, cy)
            tick.lineTo(cx - 1.5f * u * k, cy + 3f * u * k)
            tick.lineTo(cx + 4.5f * u * k, cy - 3f * u * k)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = withAlpha(p.primary, k)
            canvas.drawPath(tick, paint)
        }
        if (isFocused) {
            rect.set(stroke / 2, stroke / 2, w - stroke / 2, h - stroke / 2)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.color = p.primary
            canvas.drawRoundRect(rect, h / 2, h / 2, paint)
        }
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        anim?.end()
        super.onDetachedFromWindow()
    }

    override fun getAccessibilityClassName(): CharSequence = Switch::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isCheckable = true
        info.isChecked = on
    }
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

/** A ScrollView that wraps its content up to a height worked out at measure time (the settings sheet). */
class MaxHeightScrollView(c: Context, private val cap: () -> Int) : ScrollView(c) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val limit = cap()
        val spec = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) limit
                else minOf(limit, MeasureSpec.getSize(heightMeasureSpec))
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(spec, MeasureSpec.AT_MOST))
    }
}
