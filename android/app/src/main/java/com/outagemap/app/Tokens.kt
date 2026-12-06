package com.outagemap.app

import android.content.Context
import android.graphics.Typeface

/**
 * The design system's tokens, in one place. Every colour, size, radius and type style on the
 * screen comes from here, so the whole app changes together.
 *
 * The look: a dark infrastructure dashboard. Flat surfaces with 1dp borders, no gradients,
 * no shadows, small radii, dense type. Colour is reserved for status, so it always means status.
 */
object Tokens {

    /* ---------- Colour ---------- */

    object Color {
        /** The app background, behind everything. */
        const val BG = 0xFF09090B.toInt()
        /** Cards, inputs, sheets and rows. */
        const val CARD = 0xFF18181B.toInt()
        /** 1dp borders and dividers. */
        const val BORDER = 0xFF27272A.toInt()
        const val TEXT = 0xFFFAFAFA.toInt()
        const val TEXT_SECONDARY = 0xFFA1A1AA.toInt()
        /** Placeholders, inactive tabs, disabled text. The palette's neutral grey. */
        const val TEXT_MUTED = 0xFF71717A.toInt()

        const val OPERATIONAL = 0xFF22C55E.toInt()
        const val DEGRADED = 0xFFF59E0B.toInt()
        const val OUTAGE = 0xFFEF4444.toInt()
        const val MAINTENANCE = 0xFF3B82F6.toInt()
        const val UNKNOWN = 0xFF71717A.toInt()

        /** Touch feedback: the text colour at a low opacity, never a new hue. */
        val PRESSED = withAlpha(TEXT, 0.08f)
        /** Behind bottom sheets. */
        const val SCRIM = 0x99000000.toInt()

        /** The colour that means [status]: dots, glyphs, counts, labels. */
        fun status(status: String?): Int = when (status) {
            Status.OPERATIONAL -> OPERATIONAL
            Status.DEGRADED -> DEGRADED
            Status.OUTAGE -> OUTAGE
            Status.MAINTENANCE -> MAINTENANCE
            else -> UNKNOWN
        }

        /** A flat tint of a status colour, for small wells and pills. Never a gradient. */
        fun statusTint(status: String?): Int = withAlpha(status(status), 0.12f)
    }

    /* ---------- Space, shape, size (dp) ---------- */

    object Space {
        /** Left and right padding of every screen. */
        const val SCREEN = 16
        /** Between components. */
        const val GAP = 12
        const val SM = 8
        const val XS = 4
        /** Between sections. */
        const val SECTION = 24
    }

    object Radius {
        /** Chips, inputs, buttons, logo tiles. */
        const val SM = 8f
        /** Service cards and rows. */
        const val MD = 10f
        /** Metric cards, grouped lists, sheets. */
        const val LG = 12f
    }

    object Size {
        const val BORDER = 1
        /** The smallest touch target. */
        const val TOUCH = 48
        const val ICON = 20
        const val ICON_SM = 16
        const val APP_BAR = 56
        const val STATUS_BAR = 36
        const val BOTTOM_NAV = 64
        const val SEARCH = 44
        const val CHIP = 32
        /** The column is never wider than this; it centres on tablets. */
        const val MAX_CONTENT = 840
        /** A grid card is never narrower than this; wider screens get more columns. */
        const val MIN_TILE = 100
        const val DOT = 6
    }

    /* ---------- Type ---------- */

    /** Inter for words, JetBrains Mono for numbers and timestamps. */
    enum class Family { INTER, MONO }

    /** Type styles: sp size, sp line height, weight, family, tracking. */
    enum class Type(val sp: Float, val line: Float, val weight: Int, val family: Family = Family.INTER, val tracking: Float = 0f) {
        APP_TITLE(16f, 20f, 700, tracking = -0.01f),
        SHEET_TITLE(16f, 22f, 600, tracking = -0.01f),
        SECTION(14f, 20f, 600),
        TITLE(14f, 20f, 500),
        BODY(14f, 20f, 400),
        BODY_SM(13f, 18f, 400),
        LABEL(12f, 16f, 500),
        CAPTION(12f, 16f, 400),
        MICRO(11f, 14f, 500),
        METRIC(24f, 28f, 600, Family.MONO, -0.02f),
        MONO(12f, 16f, 400, Family.MONO),
        MONO_SM(11f, 14f, 500, Family.MONO);

        val font: Typeface
            get() = Fonts.of(family, weight)
    }
}

/** Inter and JetBrains Mono (assets/fonts, SIL Open Font License), loaded once. */
object Fonts {
    private val cache = HashMap<String, Typeface>()
    private var loaded = false

    fun init(c: Context) {
        if (loaded) return
        loaded = true
        val assets = c.applicationContext.assets
        fun load(key: String, file: String, fallback: Typeface) {
            cache[key] = try {
                Typeface.createFromAsset(assets, "fonts/$file")
            } catch (e: RuntimeException) {
                fallback // the platform font still reads well
            }
        }
        load("inter400", "Inter-Regular.otf", Typeface.DEFAULT)
        load("inter500", "Inter-Medium.otf", Typeface.DEFAULT)
        load("inter600", "Inter-SemiBold.otf", Typeface.DEFAULT_BOLD)
        load("inter700", "Inter-Bold.otf", Typeface.DEFAULT_BOLD)
        load("mono400", "JetBrainsMono-Regular.ttf", Typeface.MONOSPACE)
        load("mono500", "JetBrainsMono-Medium.ttf", Typeface.MONOSPACE)
        load("mono600", "JetBrainsMono-SemiBold.ttf", Typeface.MONOSPACE)
    }

    fun of(family: Tokens.Family, weight: Int): Typeface {
        val prefix = if (family == Tokens.Family.MONO) "mono" else "inter"
        val w = when {
            family == Tokens.Family.MONO && weight >= 600 -> 600
            family == Tokens.Family.MONO && weight >= 500 -> 500
            family == Tokens.Family.MONO -> 400
            weight >= 700 -> 700
            weight >= 600 -> 600
            weight >= 500 -> 500
            else -> 400
        }
        return cache["$prefix$w"] ?: if (family == Tokens.Family.MONO) Typeface.MONOSPACE else Typeface.DEFAULT
    }

    val regular: Typeface get() = of(Tokens.Family.INTER, 400)
    val semibold: Typeface get() = of(Tokens.Family.INTER, 600)
    val mono: Typeface get() = of(Tokens.Family.MONO, 400)
}
