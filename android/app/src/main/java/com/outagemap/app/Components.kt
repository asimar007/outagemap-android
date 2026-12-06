package com.outagemap.app

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Checkable
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/*
 * The component library. Each screen is assembled from these, and each of these takes its
 * colours, sizes and type from Tokens, so a change there reaches every screen.
 */

private typealias C = Tokens.Color

/* ---------- Status ---------- */

/** A small filled circle in a status colour. */
class StatusDot(c: Context, sizeDp: Int = Tokens.Size.DOT) : View(c) {
    private val fill = GradientDrawable().apply { shape = GradientDrawable.OVAL }

    init {
        background = fill
        layoutParams = LinearLayout.LayoutParams(c.dp(sizeDp), c.dp(sizeDp))
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setColor(C.UNKNOWN)
    }

    fun setColor(color: Int) = fill.setColor(color)

    fun setStatus(status: String?) = setColor(C.status(status))
}

/** A rounded block that pulses gently while there is nothing to show yet. */
class Skeleton(c: Context, widthDp: Int, heightDp: Int, radius: Float = Tokens.Radius.SM / 2) {
    val view: View = View(c).apply {
        background = rounded(C.BORDER, c.dpf(radius))
        layoutParams = LinearLayout.LayoutParams(if (widthDp == MATCH) MATCH else c.dp(widthDp), c.dp(heightDp))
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

/**
 * A status as a dot and a short coloured word ("Degraded"). While the first check runs it is a
 * pulsing placeholder; after a failed first check it reads "No data".
 */
class StatusBadge(c: Context, private val type: Tokens.Type = Tokens.Type.MICRO) {
    val view: LinearLayout = c.row()
    private val dot = StatusDot(c)
    private val label = c.text("", type, C.UNKNOWN).singleLine()
    private val skeleton = Skeleton(c, 52, 8)
    var spoken = ""
        private set

    init {
        view.addView(dot)
        view.addView(label, lp(WRAP, WRAP).margins(start = c.dp(6)))
        view.addView(skeleton.view)
    }

    fun bind(status: String?, failed: Boolean) {
        if (status == null && !failed) {
            dot.visibility = View.GONE
            label.visibility = View.GONE
            skeleton.show()
            spoken = "Checking"
            return
        }
        skeleton.hide()
        dot.visibility = View.VISIBLE
        label.visibility = View.VISIBLE
        val s = status ?: Status.FETCH_FAILED
        dot.setStatus(s)
        label.setTextColor(C.status(s))
        label.setTextIfChanged(StatusMeta.compactLabel(s))
        spoken = Status.longLabel(s)
    }
}

/* ---------- Text actions and buttons ---------- */

enum class ButtonStyle { PRIMARY, SECONDARY, GHOST }

/**
 * A button: a 36dp body inside a 48dp touch target. PRIMARY is white on black, the only filled
 * button; SECONDARY sits on a card with a border; GHOST is text alone.
 */
fun Context.button(label: String, style: ButtonStyle, iconRes: Int = 0, trailingIcon: Boolean = false): TextView {
    val (fill, fg, border) = when (style) {
        ButtonStyle.PRIMARY -> Triple(C.TEXT, C.BG, 0)
        ButtonStyle.SECONDARY -> Triple(C.CARD, C.TEXT, C.BORDER)
        ButtonStyle.GHOST -> Triple(Color.TRANSPARENT, C.TEXT_SECONDARY, 0)
    }
    return text(label, Tokens.Type.LABEL, fg).apply {
        gravity = Gravity.CENTER
        minHeight = dp(Tokens.Size.TOUCH)
        minWidth = dp(Tokens.Size.TOUCH)
        val side = dp(if (style == ButtonStyle.GHOST) 8 else 14)
        setPadding(side, 0, side, 0)
        if (iconRes != 0) {
            getDrawable(iconRes)?.mutate()?.let { d ->
                d.setTint(fg)
                d.setBounds(0, 0, dp(Tokens.Size.ICON_SM), dp(Tokens.Size.ICON_SM))
                if (trailingIcon) setCompoundDrawablesRelative(null, null, d, null)
                else setCompoundDrawablesRelative(d, null, null, null)
                compoundDrawablePadding = dp(6)
            }
        }
        val v = dp(6)
        val r = dpf(Tokens.Radius.SM)
        val body = rounded(fill, r, border, if (border != 0) dp(Tokens.Size.BORDER) else 0)
        val press = if (style == ButtonStyle.PRIMARY) withAlpha(C.BG, 0.12f) else C.PRESSED
        ripple(this, press, InsetDrawable(body, 0, v, 0, v), InsetDrawable(rounded(Color.WHITE, r), 0, v, 0, v))
        isClickable = true
        isFocusable = true
        accessibleAsButton(this)
    }
}

/** A quiet text action next to a section title: "View all". */
fun Context.textAction(label: String, onClick: () -> Unit): TextView =
    button(label, ButtonStyle.GHOST).apply {
        setOnClickListener {
            Haptics.tick(it)
            onClick()
        }
    }

/* ---------- Section header ---------- */

/** A section title with an optional count in mono, and room for actions on the right. */
class SectionHeader(c: Context, title: String) {
    val view: LinearLayout = c.row()
    val title: TextView = c.text(title, Tokens.Type.SECTION, C.TEXT).apply { heading() }
    val count: TextView = c.text("", Tokens.Type.MONO_SM, C.TEXT_MUTED)
    private val actions = c.row()

    init {
        view.minimumHeight = c.dp(Tokens.Size.TOUCH)
        view.addView(this.title, lp(WRAP, WRAP))
        view.addView(count, lp(WRAP, WRAP).margins(start = c.dp(8)))
        view.addView(c.spacer(), lp(0, 1, 1f))
        view.addView(actions, lp(WRAP, WRAP))
    }

    fun addAction(v: View) {
        actions.addView(v)
    }

    fun setCount(n: Int?) {
        count.visibility = if (n == null) View.GONE else View.VISIBLE
        if (n != null) count.setTextIfChanged(n.toString())
    }
}

/* ---------- Metric card ---------- */

/** One of the four overview counts: an icon, a muted label, and a large number in the status colour. */
class MetricCard(private val c: Context, val status: String, label: String, iconRes: Int) {
    val view: LinearLayout = c.column()
    private val body: GradientDrawable = c.pressableCard(view, Tokens.Radius.LG)
    private val value = c.text("0", Tokens.Type.METRIC, C.status(status))
    private val skeleton = Skeleton(c, 40, 20)
    private val label = label
    private var selected = false

    init {
        view.setPadding(c.dp(12), c.dp(12), c.dp(12), c.dp(12))
        val top = c.row()
        top.addView(c.icon(iconRes, Tokens.Size.ICON_SM, C.status(status)))
        top.addView(c.text(label, Tokens.Type.LABEL, C.TEXT_SECONDARY).singleLine(), lp(0, WRAP, 1f).margins(start = c.dp(8)))
        view.addView(top, lp())
        val bottom = FrameLayout(c)
        bottom.addView(value, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.START or Gravity.CENTER_VERTICAL))
        bottom.addView(skeleton.view, FrameLayout.LayoutParams(c.dp(40), c.dp(20), Gravity.START or Gravity.CENTER_VERTICAL))
        view.addView(bottom, lp(MATCH, c.dp(28)).margins(top = c.dp(10)))
        value.fontFeatureSettings = "tnum"
    }

    /** [count] null while the first check runs. A zero is muted so it never reads as an alarm. */
    fun bind(count: Int?, failed: Boolean, selected: Boolean) {
        if (count == null) {
            value.visibility = if (failed) View.VISIBLE else View.GONE
            if (failed) {
                skeleton.hide()
                value.setTextIfChanged("—")
                value.setTextColor(C.TEXT_MUTED)
            } else {
                skeleton.show()
            }
        } else {
            skeleton.hide()
            value.visibility = View.VISIBLE
            value.setTextIfChanged(count.toString())
            value.setTextColor(if (count == 0) C.TEXT_MUTED else C.status(status))
        }
        if (selected != this.selected) {
            this.selected = selected
            body.setStroke(c.dp(Tokens.Size.BORDER), if (selected) C.status(status) else C.BORDER)
        }
        view.contentDescription = "$label: ${count ?: "unknown"}" + if (selected) ", filter on" else ""
        if (Build.VERSION.SDK_INT >= 30) view.stateDescription = if (selected) "Filtering" else null
    }
}

/* ---------- Search ---------- */

/** A full-width search input: icon, field, clear, and a filter button that shows a dot when filters apply. */
class SearchField(private val c: Context, hint: String) {
    val view: LinearLayout = c.row()
    val input = EditText(c)
    private val body = c.surface(Tokens.Radius.SM)
    private val clear = c.iconButton(R.drawable.lucide_x, C.TEXT_SECONDARY, "Clear search", 16, 40)
    val filter: FrameLayout = FrameLayout(c)
    private val filterDot = StatusDot(c, 6)
    var onQuery: ((String) -> Unit)? = null
    var onFilter: (() -> Unit)? = null

    init {
        view.background = body
        view.minimumHeight = c.dp(Tokens.Size.SEARCH)
        view.setPadding(c.dp(12), 0, c.dp(2), 0)
        view.addView(c.icon(R.drawable.lucide_search, Tokens.Size.ICON_SM, C.TEXT_MUTED))
        input.apply {
            this.hint = hint
            setHintTextColor(C.TEXT_MUTED)
            setTextColor(C.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, Tokens.Type.BODY.sp)
            typeface = Tokens.Type.BODY.font
            background = null
            setPadding(c.dp(8), 0, c.dp(4), 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            if (Build.VERSION.SDK_INT >= 29) textCursorDrawable = rounded(C.TEXT, 0f).apply { setSize(c.dp(1), 0) }
            highlightColor = withAlpha(C.TEXT, 0.25f)
            setOnEditorActionListener { _, actionId, event ->
                val done = actionId == EditorInfo.IME_ACTION_SEARCH ||
                        (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                if (done) hideKeyboard()
                done
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString() ?: ""
                    clear.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE
                    onQuery?.invoke(q)
                }
            })
            setOnFocusChangeListener { _, focused ->
                body.setStroke(c.dp(Tokens.Size.BORDER), if (focused) C.TEXT_MUTED else C.BORDER)
            }
        }
        view.addView(input, lp(0, c.dp(Tokens.Size.SEARCH), 1f))
        clear.visibility = View.GONE
        clear.setOnClickListener { input.setText("") }
        view.addView(clear, LinearLayout.LayoutParams(c.dp(40), c.dp(40)))

        val filterIcon = c.icon(R.drawable.lucide_sliders_horizontal, Tokens.Size.ICON_SM, C.TEXT_SECONDARY)
        filter.addView(filterIcon, FrameLayout.LayoutParams(c.dp(16), c.dp(16), Gravity.CENTER))
        filter.addView(filterDot, FrameLayout.LayoutParams(c.dp(6), c.dp(6), Gravity.TOP or Gravity.END).apply {
            topMargin = c.dp(12)
            marginEnd = c.dp(11)
        })
        filterDot.setColor(C.TEXT)
        filterDot.visibility = View.GONE
        c.pressable(filter, Tokens.Radius.SM)
        filter.contentDescription = "Filters"
        filter.tooltipText = "Filters"
        accessibleAsButton(filter)
        filter.setOnClickListener {
            Haptics.tick(it)
            hideKeyboard()
            onFilter?.invoke()
        }
        // A hairline between the field and the filter button.
        view.addView(View(c).apply { setBackgroundColor(C.BORDER) }, LinearLayout.LayoutParams(c.dp(1), c.dp(20)))
        view.addView(filter, LinearLayout.LayoutParams(c.dp(Tokens.Size.SEARCH), c.dp(Tokens.Size.SEARCH)))
    }

    fun setFilterActive(on: Boolean) {
        filterDot.visibility = if (on) View.VISIBLE else View.GONE
        filter.contentDescription = if (on) "Filters, some applied" else "Filters"
    }

    fun setQuery(q: String) {
        if (input.text?.toString() != q) input.setText(q)
    }

    fun focus() {
        input.requestFocus()
        val imm = c.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        input.post { imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT) }
    }

    fun hideKeyboard() {
        val imm = c.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(input.windowToken, 0)
        input.clearFocus()
    }
}

/* ---------- Chips ---------- */

/** A filter chip: white when selected, a bordered dark pill when not. 32dp to see, 48dp to touch. */
class Chip(private val c: Context, label: String) {
    val view: TextView = c.text(label, Tokens.Type.LABEL, C.TEXT_SECONDARY)
    private val fill = rounded(C.CARD, c.dpf(Tokens.Radius.SM), C.BORDER, c.dp(Tokens.Size.BORDER))
    private var on = false

    init {
        view.gravity = Gravity.CENTER
        view.minHeight = c.dp(Tokens.Size.TOUCH)
        view.setPadding(c.dp(12), 0, c.dp(12), 0)
        val v = c.dp((Tokens.Size.TOUCH - Tokens.Size.CHIP) / 2)
        ripple(view, C.PRESSED, InsetDrawable(fill, 0, v, 0, v),
                InsetDrawable(rounded(Color.WHITE, c.dpf(Tokens.Radius.SM)), 0, v, 0, v))
        view.isClickable = true
        view.isFocusable = true
        view.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = android.widget.RadioButton::class.java.name
                info.isCheckable = true
                info.isChecked = on
            }
        }
    }

    fun setSelected(selected: Boolean) {
        if (selected == on && view.isSelected == selected) return
        on = selected
        view.isSelected = selected
        fill.setColor(if (selected) C.TEXT else C.CARD)
        fill.setStroke(c.dp(Tokens.Size.BORDER), if (selected) C.TEXT else C.BORDER)
        view.setTextColor(if (selected) C.BG else C.TEXT_SECONDARY)
    }
}

/** A horizontally scrolling row of single-choice chips, running out to the screen edges. */
class ChipRow(private val c: Context, items: List<Pair<String?, String>>, private val onSelect: (String?) -> Unit) {
    val view = HorizontalScrollView(c)
    private val chips = LinkedHashMap<String?, Chip>()
    private val strip = c.row()
    var selected: String? = null
        private set

    init {
        view.isHorizontalScrollBarEnabled = false
        view.clipToPadding = false
        view.overScrollMode = View.OVER_SCROLL_NEVER
        for ((key, label) in items) {
            val chip = Chip(c, label)
            chip.view.setOnClickListener {
                if (selected != key) Haptics.tick(it)
                select(key, scroll = true)
                onSelect(key)
            }
            chips[key] = chip
            strip.addView(chip.view, lp(WRAP, WRAP).margins(end = c.dp(Tokens.Space.SM)))
        }
        view.addView(strip, FrameLayout.LayoutParams(WRAP, WRAP))
        select(null, scroll = false)
    }

    fun has(key: String?) = chips.containsKey(key)

    fun select(key: String?, scroll: Boolean) {
        selected = if (chips.containsKey(key)) key else null
        for ((k, chip) in chips) chip.setSelected(k == selected)
        if (scroll) chips[selected]?.view?.let { v ->
            view.post { view.smoothScrollTo(maxOf(0, v.left - (view.width - v.width) / 2), 0) }
        }
    }

    /** Lines the first chip up with the column while the row still scrolls to the screen edge. */
    fun setSidePadding(side: Int) {
        (view.layoutParams as? LinearLayout.LayoutParams)?.apply {
            marginStart = -side
            marginEnd = -side
        }
        view.setPadding(side, 0, side - c.dp(Tokens.Space.SM), 0)
    }
}

/* ---------- Segmented control ---------- */

/** Two to four options in one bordered strip; the selected one is lifted onto the border colour. */
class Segmented(private val c: Context, options: List<String>, private val onSelect: (Int) -> Unit) {
    val view: LinearLayout = c.row()
    private val segments = ArrayList<TextView>()
    private val fills = ArrayList<GradientDrawable>()
    var selected = -1
        private set

    init {
        view.background = c.surface(Tokens.Radius.SM)
        val pad = c.dp(3)
        view.setPadding(pad, pad, pad, pad)
        options.forEachIndexed { i, label ->
            val fill = rounded(Color.TRANSPARENT, c.dpf(Tokens.Radius.SM - 2))
            val t = c.text(label, Tokens.Type.LABEL, C.TEXT_SECONDARY).apply {
                gravity = Gravity.CENTER
                setPadding(c.dp(8), 0, c.dp(8), 0)
                singleLine()
                setOnClickListener {
                    if (selected != i) Haptics.tick(it)
                    select(i)
                    onSelect(i)
                }
            }
            ripple(t, C.PRESSED, fill, rounded(Color.WHITE, c.dpf(Tokens.Radius.SM - 2)))
            t.isClickable = true
            t.isFocusable = true
            accessibleAs(t, android.widget.RadioButton::class.java.name) { selected == i }
            segments.add(t)
            fills.add(fill)
            view.addView(t, lp(0, c.dp(36), 1f))
        }
    }

    fun select(i: Int) {
        selected = i
        segments.forEachIndexed { j, t ->
            fills[j].setColor(if (j == i) C.BORDER else Color.TRANSPARENT)
            t.setTextColor(if (j == i) C.TEXT else C.TEXT_SECONDARY)
        }
    }

    fun setLabel(i: Int, label: CharSequence) = segments[i].setTextIfChanged(label)
}

/* ---------- Switch and radio ---------- */

/** An on/off switch, monochrome: colour stays reserved for status. */
class ToggleSwitch(c: Context) : View(c), Checkable {
    private var on = false
    private var position = 0f
    private var anim: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(context.dp(36), context.dp(20))
    }

    override fun isChecked(): Boolean = on

    override fun setChecked(checked: Boolean) = setChecked(checked, isAttachedToWindow)

    fun setChecked(checked: Boolean, animate: Boolean) {
        if (checked == on && anim?.isRunning != true) {
            position = if (on) 1f else 0f
            invalidate()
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
            duration = Motion.SHORT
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
        rect.set(0f, 0f, w, h)
        paint.style = Paint.Style.FILL
        paint.color = mix(C.BORDER, C.TEXT, t)
        canvas.drawRoundRect(rect, h / 2, h / 2, paint)
        val r = c.dpf(7f)
        val inset = c.dpf(3f) + r
        val cx = inset + (w - 2 * inset) * t
        paint.color = mix(C.TEXT_MUTED, C.BG, t)
        canvas.drawCircle(cx, h / 2, r, paint)
    }

    override fun onDetachedFromWindow() {
        anim?.end()
        super.onDetachedFromWindow()
    }
}

/** A radio indicator: an outlined ring, filled with a dot when selected. */
class RadioDot(c: Context) : View(c) {
    var checked = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(context.dp(18), context.dp(18))
    }

    override fun onDraw(canvas: Canvas) {
        val stroke = context.dpf(1.5f)
        val cx = width / 2f
        val cy = height / 2f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.color = if (checked) C.TEXT else C.TEXT_MUTED
        canvas.drawCircle(cx, cy, cx - stroke, paint)
        if (checked) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(cx, cy, context.dpf(4.5f), paint)
        }
    }
}

/* ---------- Grouped lists (settings, sheets, service groups) ---------- */

/** A bordered card that stacks rows with hairline dividers between them. */
class Group(private val c: Context) {
    val view: LinearLayout = c.column()
    private val rows = ArrayList<View>()

    init {
        view.background = c.surface(Tokens.Radius.LG)
        val b = c.dp(Tokens.Size.BORDER)
        view.setPadding(b, b, b, b)
        view.clipToOutline = true
    }

    fun add(row: View): View {
        if (rows.isNotEmpty()) view.addView(c.divider(), LinearLayout.LayoutParams(MATCH, maxOf(1, c.dp(Tokens.Size.BORDER))))
        rows.add(row)
        view.addView(row, lp())
        return row
    }

    /** Replaces the rows, keeping row views that are passed again (so their state survives). */
    fun setRows(next: List<View>) {
        view.removeAllViews()
        rows.clear()
        for (r in next) {
            (r.parent as? ViewGroup)?.removeView(r)
            add(r)
        }
    }

    val size: Int get() = rows.size
}

/** A settings row: title, optional subtitle, and a control at the end. The whole row is the touch target. */
class SettingRow(private val c: Context, title: String, subtitle: String? = null, private val leading: View? = null) {
    val view: LinearLayout = c.row()
    val title: TextView = c.text(title, Tokens.Type.TITLE, C.TEXT)
    val subtitle: TextView = c.text(subtitle ?: "", Tokens.Type.CAPTION, C.TEXT_SECONDARY)
    private val end = FrameLayout(c)

    init {
        view.minimumHeight = c.dp(56)
        view.setPadding(c.dp(14), c.dp(10), c.dp(14), c.dp(10))
        c.pressable(view, 0f)
        if (leading != null) view.addView(leading, ownSize(leading).margins(end = c.dp(12)))
        val texts = c.column()
        texts.addView(this.title)
        texts.addView(this.subtitle, lp().margins(top = c.dp(2)))
        this.subtitle.visibility = if (subtitle == null) View.GONE else View.VISIBLE
        view.addView(texts, lp(0, WRAP, 1f))
        view.addView(end, lp(WRAP, WRAP).margins(start = c.dp(12)))
    }

    fun setEnd(v: View) {
        end.removeAllViews()
        end.addView(v, FrameLayout.LayoutParams(v.layoutParams?.width ?: WRAP, v.layoutParams?.height ?: WRAP, Gravity.CENTER))
    }

    fun setSubtitle(s: CharSequence?) {
        subtitle.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
        if (s != null) subtitle.setTextIfChanged(s)
    }
}

/** A small uppercase label above a group: "ALERT ME ABOUT". */
fun Context.groupLabel(label: String): TextView =
    text(label.uppercase(), Tokens.Type.MICRO, C.TEXT_MUTED).apply {
        letterSpacing = 0.06f
        setPadding(dp(4), dp(Tokens.Space.SECTION), dp(4), dp(8))
        heading()
    }

/* ---------- Callout and empty state ---------- */

/** A one-line-or-two note in a bordered card, led by a status-coloured glyph, with an optional action. */
class Callout(private val c: Context) {
    val view: LinearLayout = c.column()
    private val glyph = c.icon(R.drawable.lucide_info, Tokens.Size.ICON_SM, C.TEXT_SECONDARY)
    private val title = c.text("", Tokens.Type.TITLE, C.TEXT)
    val message: TextView = c.text("", Tokens.Type.BODY_SM, C.TEXT_SECONDARY)
    private val action = c.button("", ButtonStyle.SECONDARY)

    init {
        view.background = c.surface(Tokens.Radius.LG)
        view.setPadding(c.dp(12), c.dp(12), c.dp(12), c.dp(6))
        view.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        val top = c.row(Gravity.TOP)
        top.addView(glyph, LinearLayout.LayoutParams(c.dp(16), c.dp(16)).margins(top = c.dp(2)))
        val texts = c.column()
        texts.addView(title)
        texts.addView(message, lp().margins(top = c.dp(2)))
        top.addView(texts, lp(0, WRAP, 1f).margins(start = c.dp(10)))
        view.addView(top, lp().margins(bottom = c.dp(6)))
        view.addView(action, lp(WRAP, WRAP).margins(start = c.dp(22), top = -c.dp(4)))
    }

    fun show(iconRes: Int, tone: Int, title: CharSequence, message: CharSequence, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        glyph.setImageSafely(iconRes)
        glyph.imageTintList = csl(tone)
        this.title.setTextIfChanged(title)
        this.title.visibility = if (title.isEmpty()) View.GONE else View.VISIBLE
        this.message.text = message
        if (actionLabel != null && onAction != null) {
            action.text = actionLabel
            action.setOnClickListener { onAction() }
            action.visibility = View.VISIBLE
        } else {
            action.visibility = View.GONE
        }
        view.setPadding(c.dp(12), c.dp(12), c.dp(12), if (action.visibility == View.VISIBLE) c.dp(4) else c.dp(6))
        view.visibility = View.VISIBLE
    }

    fun hide() {
        view.visibility = View.GONE
    }
}

/** A centred empty or error state: an icon in a bordered well, a title, a line, an optional button. */
class EmptyState(private val c: Context) {
    val view: LinearLayout = c.column()
    private val well = FrameLayout(c)
    private val glyph = c.icon(R.drawable.lucide_inbox, Tokens.Size.ICON, C.TEXT_SECONDARY)
    private val title = c.text("", Tokens.Type.TITLE, C.TEXT)
    private val message = c.text("", Tokens.Type.BODY_SM, C.TEXT_SECONDARY)
    private val action = c.button("", ButtonStyle.SECONDARY)

    init {
        view.gravity = Gravity.CENTER_HORIZONTAL
        view.background = c.surface(Tokens.Radius.LG)
        view.setPadding(c.dp(20), c.dp(24), c.dp(20), c.dp(16))
        well.background = rounded(C.BG, c.dpf(Tokens.Radius.SM), C.BORDER, c.dp(Tokens.Size.BORDER))
        well.addView(glyph, FrameLayout.LayoutParams(c.dp(20), c.dp(20), Gravity.CENTER))
        view.addView(well, LinearLayout.LayoutParams(c.dp(40), c.dp(40)))
        title.gravity = Gravity.CENTER
        message.gravity = Gravity.CENTER
        view.addView(title, lp().margins(top = c.dp(12)))
        view.addView(message, lp().margins(top = c.dp(4)))
        view.addView(action, lp(WRAP, WRAP).margins(top = c.dp(8)))
    }

    fun show(iconRes: Int, tone: Int, title: String, message: CharSequence, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        glyph.setImageSafely(iconRes)
        glyph.imageTintList = csl(tone)
        this.title.setTextIfChanged(title)
        this.message.text = message
        this.message.visibility = if (message.isEmpty()) View.GONE else View.VISIBLE
        if (actionLabel != null && onAction != null) {
            action.text = actionLabel
            action.setOnClickListener { onAction() }
            action.visibility = View.VISIBLE
            view.setPadding(c.dp(20), c.dp(24), c.dp(20), c.dp(16))
        } else {
            action.visibility = View.GONE
            view.setPadding(c.dp(20), c.dp(24), c.dp(20), c.dp(24))
        }
        view.visibility = View.VISIBLE
    }

    fun hide() {
        view.visibility = View.GONE
    }
}

/* ---------- Service views ---------- */

/**
 * A service as a compact horizontal card: logo, name, a muted second line, the status, a chevron.
 * The active incidents and the list views use it. With [card] false it is a plain row for grouped lists.
 */
class ServiceRow(private val a: MainActivity, val service: ServiceInfo, card: Boolean = true, trailing: View? = null) {
    val view: LinearLayout = a.row()
    private val name = a.text(service.name, Tokens.Type.TITLE, C.TEXT).singleLine()
    private val second = a.text(service.category, Tokens.Type.CAPTION, C.TEXT_SECONDARY).singleLine()
    val badge = StatusBadge(a, Tokens.Type.LABEL)
    private val chevron = a.icon(R.drawable.lucide_chevron_right, Tokens.Size.ICON_SM, C.TEXT_MUTED)
    private var status: String? = null
    private var change: AlertRules.Change? = null
    private var failed = false
    /** What the second line says besides the category: a host, or nothing. */
    var detail: String? = null
    /** Whether the second line starts with the category (not inside a category group). */
    var showCategory = true

    init {
        view.minimumHeight = a.dp(60)
        view.setPadding(a.dp(12), a.dp(10), a.dp(if (trailing != null) 4 else 12), a.dp(10))
        if (card) a.pressableCard(view, Tokens.Radius.MD) else a.pressable(view, 0f)
        view.addView(a.logoTile(service.name))
        val texts = a.column()
        texts.addView(name)
        texts.addView(second, lp().margins(top = a.dp(2)))
        view.addView(texts, lp(0, WRAP, 1f).margins(start = a.dp(12)))
        view.addView(badge.view, lp(WRAP, WRAP).margins(start = a.dp(8)))
        if (trailing != null) {
            view.addView(trailing, ownSize(trailing).margins(start = a.dp(4)))
        } else {
            view.addView(chevron, LinearLayout.LayoutParams(a.dp(16), a.dp(16)).margins(start = a.dp(8)))
        }
        view.setOnClickListener { a.openService(service.name) }
        view.tag = service
        accessibleAsButton(view)
    }

    fun bind(status: String?, change: AlertRules.Change?, failed: Boolean, now: Long) {
        this.status = status
        this.change = change
        this.failed = failed
        badge.bind(status, failed)
        tick(now)
    }

    /** The "started 12m ago" note moves every second. */
    fun tick(now: Long) {
        val note = StatusMeta.rowNote(status, change, now)
        val parts = listOfNotNull(if (showCategory) service.category else null, detail, note)
        second.setTextIfChanged(parts.joinToString(" · "))
        view.contentDescription = "${service.name}, ${badge.spoken}" + (note?.let { ", $it" } ?: "") + ", ${service.category}"
    }
}

/** A service as a square-ish grid card: the logo centred, the name, and a dot with the status word. */
class ServiceTile(private val a: MainActivity, val service: ServiceInfo) {
    val view: LinearLayout = a.column()
    private val badge = StatusBadge(a, Tokens.Type.MICRO)

    init {
        view.gravity = Gravity.CENTER_HORIZONTAL
        view.setPadding(a.dp(8), a.dp(14), a.dp(8), a.dp(12))
        a.pressableCard(view, Tokens.Radius.MD)
        view.addView(a.logo(service.name, 28), LinearLayout.LayoutParams(a.dp(28), a.dp(28)))
        view.addView(a.text(service.name, Tokens.Type.LABEL, C.TEXT).singleLine().apply { gravity = Gravity.CENTER },
                lp().margins(top = a.dp(10)))
        badge.view.gravity = Gravity.CENTER
        view.addView(badge.view, lp(WRAP, a.dp(16)).margins(top = a.dp(6)))
        view.setOnClickListener { a.openService(service.name) }
        view.tag = service
        accessibleAsButton(view)
    }

    fun bind(status: String?, failed: Boolean) {
        badge.bind(status, failed)
        view.contentDescription = "${service.name}, ${badge.spoken}"
    }
}

/** A placeholder in the shape of a service row, for the first load. */
fun Context.skeletonRow(): View {
    val v = row()
    v.background = surface(Tokens.Radius.MD)
    v.minimumHeight = dp(60)
    v.setPadding(dp(12), dp(10), dp(12), dp(10))
    v.addView(Skeleton(this, 36, 36, Tokens.Radius.SM).view)
    val texts = column()
    texts.addView(Skeleton(this, 96, 10).view)
    texts.addView(Skeleton(this, 64, 8).view, lp(dp(64), dp(8)).margins(top = dp(8)))
    v.addView(texts, lp(0, WRAP, 1f).margins(start = dp(12)))
    v.addView(Skeleton(this, 56, 10).view)
    v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    return v
}

/* ---------- Grid ---------- */

/**
 * Lays children out in equal columns with a gap. With [uniform] every cell takes the tallest
 * child's height, so cards line up in a tidy grid.
 */
class FlowGrid(c: Context, private val gapPx: Int, private val uniform: Boolean = true) : ViewGroup(c) {
    var columns = 3
        set(value) {
            val v = maxOf(1, value)
            if (field != v) {
                field = v
                requestLayout()
            }
        }
    private var cellW = 0
    private var rowH = IntArray(0)

    private fun visibleChildren(): List<View> = (0 until childCount).map { getChildAt(it) }.filter { it.visibility != GONE }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val inner = maxOf(0, width - paddingLeft - paddingRight)
        cellW = maxOf(0, (inner - gapPx * (columns - 1)) / columns)
        val kids = visibleChildren()
        val exactW = MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY)
        for (k in kids) k.measure(exactW, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val rows = (kids.size + columns - 1) / columns
        rowH = IntArray(rows)
        val tallest = kids.maxOfOrNull { it.measuredHeight } ?: 0
        for (r in 0 until rows) {
            rowH[r] = if (uniform) tallest else kids.subList(r * columns, minOf(kids.size, (r + 1) * columns)).maxOf { it.measuredHeight }
        }
        kids.forEachIndexed { i, k ->
            val h = rowH[i / columns]
            if (k.measuredHeight != h) k.measure(exactW, MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        }
        val total = rowH.sum() + gapPx * maxOf(0, rows - 1) + paddingTop + paddingBottom
        setMeasuredDimension(width, resolveSize(total, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        var y = paddingTop
        val kids = visibleChildren()
        kids.forEachIndexed { i, k ->
            val col = i % columns
            val row = i / columns
            if (col == 0 && row > 0) y += rowH[row - 1] + gapPx
            val x = if (rtl) width - paddingRight - (col + 1) * cellW - col * gapPx else paddingLeft + col * (cellW + gapPx)
            k.layout(x, y, x + cellW, y + rowH[row])
        }
    }
}

/* ---------- Bottom navigation ---------- */

/** Four tabs on a bar with a hairline above it. Active: white icon and label; inactive: muted. */
class BottomNav(private val c: Context, tabs: List<Pair<String, Int>>, private val onSelect: (Int) -> Unit) {
    val view: LinearLayout = c.column()
    private val bar = c.row()
    private val items = ArrayList<Triple<LinearLayout, ImageView, TextView>>()
    var selected = -1
        private set

    init {
        view.setBackgroundColor(C.BG)
        view.addView(c.divider(), LinearLayout.LayoutParams(MATCH, maxOf(1, c.dp(Tokens.Size.BORDER))))
        view.addView(bar, lp(MATCH, c.dp(Tokens.Size.BOTTOM_NAV)))
        tabs.forEachIndexed { i, (label, iconRes) ->
            val item = c.column()
            item.gravity = Gravity.CENTER
            val icon = c.icon(iconRes, 22, C.TEXT_MUTED)
            val text = c.text(label, Tokens.Type.MICRO, C.TEXT_MUTED)
            item.addView(icon, LinearLayout.LayoutParams(c.dp(22), c.dp(22)))
            item.addView(text, lp(WRAP, WRAP).margins(top = c.dp(4)))
            ripple(item, C.PRESSED, null, InsetDrawable(rounded(Color.WHITE, c.dpf(Tokens.Radius.LG)), c.dp(6), c.dp(6), c.dp(6), c.dp(6)))
            item.isClickable = true
            item.isFocusable = true
            item.contentDescription = label
            item.accessibilityDelegate = object : View.AccessibilityDelegate() {
                @Suppress("DEPRECATION") // the constructor that replaces obtain() needs Android 13
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = "android.widget.TabWidget"
                    info.isSelected = selected == i
                    info.collectionItemInfo = AccessibilityNodeInfo.CollectionItemInfo.obtain(0, 1, i, 1, false, selected == i)
                }
            }
            item.setOnClickListener {
                if (selected != i) Haptics.tick(it)
                onSelect(i)
            }
            items.add(Triple(item, icon, text))
            bar.addView(item, lp(0, MATCH, 1f))
        }
    }

    fun select(i: Int) {
        selected = i
        items.forEachIndexed { j, (item, icon, text) ->
            val color = if (j == i) C.TEXT else C.TEXT_MUTED
            icon.imageTintList = csl(color)
            text.setTextColor(color)
            item.isSelected = j == i
            if (Build.VERSION.SDK_INT >= 30) item.stateDescription = if (j == i) "Selected" else null
        }
    }

    fun setInsets(left: Int, bottom: Int, right: Int) {
        view.setPadding(left, 0, right, bottom)
    }
}

/* ---------- Snackbar ---------- */

/** A short message above the bottom bar, with an optional action such as Undo. */
class Snackbar(private val c: Context) {
    val view: LinearLayout = c.row()
    private val message = c.text("", Tokens.Type.BODY_SM, C.TEXT)
    private val action = c.text("", Tokens.Type.LABEL, C.TEXT)
    private val hide = Runnable { dismiss() }

    init {
        view.background = c.surface(Tokens.Radius.SM)
        view.setPadding(c.dp(14), 0, c.dp(4), 0)
        view.minimumHeight = c.dp(48)
        view.alpha = 0f
        view.visibility = View.INVISIBLE
        view.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        view.addView(message, lp(0, WRAP, 1f).margins(top = c.dp(12), bottom = c.dp(12)))
        action.gravity = Gravity.CENTER
        action.minHeight = c.dp(48)
        action.setPadding(c.dp(12), 0, c.dp(12), 0)
        c.pressable(action, Tokens.Radius.SM)
        view.addView(action, lp(WRAP, WRAP))
    }

    fun show(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        message.text = text
        if (actionLabel != null && onAction != null) {
            action.text = actionLabel
            action.visibility = View.VISIBLE
            action.setOnClickListener {
                onAction()
                dismiss()
            }
        } else {
            action.visibility = View.GONE
        }
        view.removeCallbacks(hide)
        view.animate().cancel()
        if (view.visibility != View.VISIBLE) {
            view.alpha = 0f
            view.translationY = c.dpf(8f)
        }
        view.visibility = View.VISIBLE
        view.animate().alpha(1f).translationY(0f).setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.enter).start()
        view.postDelayed(hide, if (onAction != null) 4000L else 2600L)
    }

    fun dismiss() {
        view.removeCallbacks(hide)
        view.animate().alpha(0f).translationY(c.dpf(8f)).setStartDelay(0).setDuration(Motion.SHORT)
                .setInterpolator(Motion.exit).withEndAction { view.visibility = View.INVISIBLE }.start()
    }
}

/** Layout params that keep a view's own size (icons and icon buttons set theirs), for adding it to a row. */
fun ownSize(v: View): LinearLayout.LayoutParams = lp(v.layoutParams?.width ?: WRAP, v.layoutParams?.height ?: WRAP)
