package com.outagemap.app

import android.app.Dialog
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * Full-screen search over service names and categories. Tap a result to jump to its row;
 * long-press to open its status page.
 */
class SearchDialog(private val a: MainActivity) : Dialog(a, R.style.AppTheme) {
    private val p = a.palette
    private val root = a.column()
    private val input = EditText(a)
    private val clear = a.iconButton(R.drawable.lucide_x, p, p.onSurfaceVariant, "Clear search")
    private val results = a.column()
    private val list = a.column()
    private val items = LinkedHashMap<ServiceInfo, Item>()
    private val empty = a.column()
    private val emptyTitle = a.text("", TypeScale.TITLE_MEDIUM, p.onSurface)
    private var firstAction: (() -> Unit)? = null
    private var closing = false

    private inner class Item(val service: ServiceInfo) {
        val view: LinearLayout = a.row()
        val tag = StatusTag()

        init {
            view.minimumHeight = a.dp(64)
            view.setPadding(a.dp(16), a.dp(8), a.dp(12), a.dp(8))
            view.addView(a.logoTile(service.name, p))
            val texts = a.column()
            texts.addView(a.text(service.name, TypeScale.BODY_LARGE, p.onSurface).apply {
                setSingleLine()
                ellipsize = TextUtils.TruncateAt.END
            })
            texts.addView(a.text(service.category, TypeScale.BODY_MEDIUM, p.onSurfaceVariant).apply { setSingleLine() })
            view.addView(texts, lp(0, WRAP, 1f).margins(start = a.dp(16)))
            view.addView(tag.view, lp(WRAP, WRAP).margins(start = a.dp(12)))
            view.setOnClickListener { close { a.jumpTo(service.name) } }
            view.setOnLongClickListener {
                close { a.openExternal(service.url) }
                true
            }
        }

        fun place(index: Int, count: Int) {
            pressableShape(view, p.card, a.segment(index, count), p.press)
        }
    }

    /** What sits at the end of a result: a check when all is well, a tinted pill when not. */
    private inner class StatusTag {
        val view = FrameLayout(a)
        private val glyph = a.icon(R.drawable.lucide_circle_check, 20, p.fg(Status.OPERATIONAL))
        private val pill = a.text("", TypeScale.LABEL_MEDIUM, p.onSurface)
        private val skeleton = Skeleton(a, p, 64, 12)

        init {
            view.addView(glyph, FrameLayout.LayoutParams(a.dp(20), a.dp(20), Gravity.CENTER_VERTICAL or Gravity.END))
            pill.setPadding(a.dp(10), a.dp(4), a.dp(10), a.dp(4))
            view.addView(pill, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_VERTICAL or Gravity.END))
            view.addView(skeleton.view, FrameLayout.LayoutParams(a.dp(64), a.dp(12), Gravity.CENTER_VERTICAL or Gravity.END))
        }

        fun bind(status: String?, failed: Boolean) {
            if (status == null) {
                glyph.visibility = View.GONE
                if (failed) {
                    skeleton.hide()
                    showPill("Unknown", p.cardHigh, p.onSurfaceVariant)
                } else {
                    pill.visibility = View.GONE
                    skeleton.show()
                }
                return
            }
            skeleton.hide()
            if (status == Status.OPERATIONAL) {
                pill.visibility = View.GONE
                glyph.visibility = View.VISIBLE
                glyph.contentDescription = "Operational"
                glyph.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            } else {
                glyph.visibility = View.GONE
                showPill(Status.longLabel(status), p.container(status), p.onContainer(status))
            }
        }

        private fun showPill(label: String, fill: Int, fg: Int) {
            pill.text = label
            pill.setTextColor(fg)
            pill.background = rounded(fill, a.dpf(12f))
            pill.visibility = View.VISIBLE
        }
    }

    init {
        root.setBackgroundColor(p.page)

        // The search bar: a pill with back, the field, and clear.
        val bar = a.row()
        bar.background = rounded(p.cardHigh, a.dpf(28f))
        bar.minimumHeight = a.dp(56)
        bar.setPadding(a.dp(4), 0, a.dp(4), 0)
        bar.addView(a.iconButton(R.drawable.lucide_arrow_left, p, p.onSurface, "Close search").apply {
            setOnClickListener { dismiss() }
        })
        input.apply {
            hint = "Search services"
            setHintTextColor(p.onSurfaceVariant)
            setTextColor(p.onSurface)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Fonts.regular
            background = null
            setPadding(a.dp(4), 0, a.dp(4), 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setOnEditorActionListener { _, actionId, event ->
                val enter = actionId == EditorInfo.IME_ACTION_GO ||
                        (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                if (enter) firstAction?.invoke()
                enter
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = filter()
            })
        }
        bar.addView(input, lp(0, WRAP, 1f))
        clear.setOnClickListener { input.setText("") }
        bar.addView(clear)
        root.addView(bar, lp().margins(start = a.dp(16), top = a.dp(8), end = a.dp(16), bottom = a.dp(8)))

        // Results, in the same segmented style as the main list.
        val scroll = ScrollView(a)
        scroll.clipToPadding = false
        results.setPadding(a.dp(16), a.dp(8), a.dp(16), a.dp(24))
        results.addView(list, lp())
        empty.gravity = Gravity.CENTER_HORIZONTAL
        empty.setPadding(a.dp(24), a.dp(48), a.dp(24), a.dp(24))
        empty.addView(a.icon(R.drawable.lucide_search, 40, p.onSurfaceVariant))
        emptyTitle.gravity = Gravity.CENTER
        empty.addView(emptyTitle, lp().margins(top = a.dp(16)))
        empty.addView(a.text("Try a service name like Stripe, or a category like Cloud.",
                TypeScale.BODY_MEDIUM, p.onSurfaceVariant).apply { gravity = Gravity.CENTER }, lp().margins(top = a.dp(4)))
        results.addView(empty, lp())
        scroll.addView(results, ViewGroup.LayoutParams(MATCH, WRAP))
        root.addView(scroll, lp(MATCH, 0, 1f))
        setContentView(root)

        window?.apply {
            setBackgroundDrawable(ColorDrawable(p.page))
            setWindowAnimations(0)
            @Suppress("DEPRECATION")
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            solidBars(p.page, p.dark)
        }

        for (s in a.services) items[s] = Item(s)
    }

    fun open() {
        closing = false
        input.setText("")
        refreshStatuses()
        filter()
        show()
        input.requestFocus()
        // Fade in, with the results rising into place.
        root.alpha = 0f
        results.translationY = a.dpf(24f)
        root.animate().alpha(1f).setStartDelay(0).setDuration(Motion.SHORT).setInterpolator(Motion.standard).start()
        results.animate().translationY(0f).setStartDelay(0).setDuration(Motion.LONG).setInterpolator(Motion.enter).start()
    }

    fun refreshStatuses() {
        val snap = a.snapshot
        val failed = a.error != null && snap == null
        for ((s, item) in items) item.tag.bind(snap?.services?.get(s.name), failed)
    }

    /** Services ranked by StatusMeta.searchScore; ties keep list order. */
    private fun filter() {
        val q = input.text?.toString() ?: ""
        clear.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE
        list.removeAllViews()
        firstAction = null
        val ranked = items.entries
                .map { it to StatusMeta.searchScore(q, listOf(it.key.name, it.key.category)) }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
        if (ranked.isEmpty()) {
            emptyTitle.text = "No matches for \u201c${q.trim()}\u201d"
            empty.visibility = View.VISIBLE
            return
        }
        empty.visibility = View.GONE
        ranked.forEachIndexed { i, (entry, _) ->
            val item = entry.value
            item.place(i, ranked.size)
            list.addView(item.view, lp().margins(top = if (i > 0) a.dp(2) else 0))
        }
        val first = ranked[0].first.value.view
        firstAction = { first.performClick() }
    }

    /** Close first, then act, so a jump scrolls the screen behind rather than this dialog. */
    private fun close(action: () -> Unit) {
        dismiss()
        a.window.decorView.postDelayed(action, Motion.SHORT)
    }

    /** Fades out, then closes. */
    override fun dismiss() {
        if (!isShowing) return
        if (closing) return
        closing = true
        root.animate().alpha(0f).setStartDelay(0).setDuration(Motion.SHORT).setInterpolator(Motion.exit)
                .withEndAction { dismissNow() }.start()
    }

    /** Closes at once (the activity is going away). */
    fun dismissNow() {
        root.animate().cancel()
        closing = false
        if (isShowing) {
            try {
                super.dismiss()
            } catch (e: IllegalArgumentException) {
                // The window was already gone.
            }
        }
    }
}
