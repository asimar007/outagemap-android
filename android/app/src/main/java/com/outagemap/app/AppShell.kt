package com.outagemap.app

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import java.text.DateFormat
import java.util.Date

private typealias AC = Tokens.Color

/** One tab's content. */
interface Page {
    val frame: PageFrame
    fun render()
    fun tick(now: Long) {}
    /** Called when the content width changes. */
    fun layout(contentWidthPx: Int) {}
    /** The service views keyboard focus moves through (j and k). */
    fun focusables(): List<View> = emptyList()
}

/**
 * A page's scaffold: a scrolling column, centred and at most 840dp wide, with the screen's side
 * padding, inside pull-to-refresh when the page shows statuses.
 */
class PageFrame(a: MainActivity, pullable: Boolean) {
    val scroll = ScrollView(a)
    private val frame = FrameLayout(a)
    val column: LinearLayout = a.column()
    val pull: PullRefresh? = if (pullable) PullRefresh(a, scroll) else null
    val view: View = pull ?: scroll

    init {
        scroll.isFillViewport = true
        scroll.clipToPadding = false
        scroll.isVerticalScrollBarEnabled = false
        frame.addView(column, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_HORIZONTAL))
        scroll.addView(frame, ViewGroup.LayoutParams(MATCH, WRAP))
        pull?.onRefresh = { a.refreshFromPull() }
    }

    fun applyLayout(side: Int, maxWidth: Int, left: Int, right: Int, bottom: Int) {
        (column.layoutParams as FrameLayout.LayoutParams).width = maxWidth
        column.setPadding(side, 0, side, 0)
        frame.setPadding(left, 0, right, 0)
        scroll.setPadding(0, 0, 0, bottom)
        column.requestLayout()
    }
}

/**
 * The main screen: the app bar and monitoring line at the top, four pages, and the bottom
 * navigation. State lives in MainActivity; render() redraws it.
 */
class AppShell(private val a: MainActivity) {
    companion object {
        const val TAB_OVERVIEW = 0
        const val TAB_SERVICES = 1
        const val TAB_WATCHLIST = 2
        const val TAB_SETTINGS = 3
    }

    val root = FrameLayout(a)
    private val column = a.column()
    private val header = AppHeader(a)
    private val pagesBox = FrameLayout(a)
    val overview = OverviewPage(a)
    val servicesPage = ServicesPage(a)
    val watchlist = WatchlistPage(a)
    val settingsPage = SettingsPage(a)
    private val pages: List<Page> = listOf(overview, servicesPage, watchlist, settingsPage)
    private val nav = BottomNav(a, listOf(
        "Overview" to R.drawable.lucide_layout_dashboard,
        "Services" to R.drawable.lucide_layers,
        "Watchlist" to R.drawable.lucide_bookmark,
        "Settings" to R.drawable.lucide_settings,
    )) { selectTab(it, animate = true) }
    private val snackbar = Snackbar(a)
    private val insets = Rect()
    private var ime = 0
    private var widthDp = 0
    private var rendered = false
    var tab = TAB_OVERVIEW
        private set

    init {
        root.setBackgroundColor(AC.BG)
        column.addView(header.view, lp())
        for (p in pages) {
            p.frame.view.visibility = View.GONE
            pagesBox.addView(p.frame.view, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        column.addView(pagesBox, lp(MATCH, 0, 1f))
        column.addView(nav.view, lp())
        root.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(snackbar.view, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        selectTab(TAB_OVERVIEW, animate = false)
        applyWidth()
    }

    /* ---------- Tabs ---------- */

    fun selectTab(i: Int, animate: Boolean) {
        val next = i.coerceIn(0, pages.size - 1)
        val from = pages[tab].frame.view
        val to = pages[next].frame.view
        if (next == tab && to.visibility == View.VISIBLE) {
            // A second tap on the current tab scrolls it back to the top.
            if (animate) pages[next].frame.scroll.smoothScrollTo(0, 0)
            return
        }
        overview.search.hideKeyboard()
        servicesPage.search.hideKeyboard()
        tab = next
        nav.select(next)
        if (animate && from !== to) {
            Motion.crossfade(from, to, a.dpf(6f))
        } else {
            for (p in pages) p.frame.view.visibility = if (p.frame.view === to) View.VISIBLE else View.GONE
            to.alpha = 1f
            to.translationY = 0f
        }
        pages[next].render()
    }

    fun currentScroll(): ScrollView = pages[tab].frame.scroll

    /* ---------- Layout ---------- */

    fun applyWidth() {
        widthDp = a.resources.configuration.screenWidthDp
        layoutAll()
    }

    /** System bars and the keyboard: the header grows under the status bar, the nav sits above the navigation bar. */
    fun applyInsets(i: BarInsets) {
        insets.set(i.bars)
        ime = i.ime
        layoutAll()
    }

    private fun layoutAll() {
        val side = a.dp(if (widthDp >= 600) 24 else Tokens.Space.SCREEN)
        val keyboard = ime > insets.bottom
        nav.view.visibility = if (keyboard) View.GONE else View.VISIBLE
        nav.setInsets(insets.left, insets.bottom, insets.right)
        header.setInsets(insets.left, insets.top, insets.right, side)
        val maxWidth = if (widthDp > Tokens.Size.MAX_CONTENT) a.dp(Tokens.Size.MAX_CONTENT) else MATCH
        val bottom = (if (keyboard) ime else 0) + a.dp(Tokens.Space.SECTION)
        val contentPx = a.dp(minOf(widthDp, Tokens.Size.MAX_CONTENT)) - insets.left - insets.right - 2 * side
        for (p in pages) {
            p.frame.applyLayout(side, maxWidth, insets.left, insets.right, bottom)
            p.layout(contentPx)
        }
        overview.setSide(side)
        (snackbar.view.layoutParams as FrameLayout.LayoutParams).apply {
            val navH = if (keyboard) ime else insets.bottom + a.dp(Tokens.Size.BOTTOM_NAV + Tokens.Size.BORDER)
            bottomMargin = navH + a.dp(Tokens.Space.GAP)
            leftMargin = insets.left + side
            rightMargin = insets.right + side
        }
        root.requestLayout()
    }

    /* ---------- Rendering ---------- */

    fun render() {
        header.render()
        // Every page stays current, so switching tabs never shows stale statuses.
        for (p in pages) p.render()
        rendered = true
    }

    /** Every second: relative times on the visible page. */
    fun tick(now: Long) {
        header.tick(now)
        pages[tab].tick(now)
    }

    fun stopPulls() {
        for (p in pages) p.frame.pull?.setRefreshing(false)
    }

    /** The launch: the page fades in under the header. */
    fun enter() {
        Motion.rise(pagesBox, 60, a.dpf(8f))
    }

    fun flash(message: String, actionLabel: String? = null, action: (() -> Unit)? = null) =
        snackbar.show(message, actionLabel, action)

    /* ---------- Keyboard ---------- */

    fun focusSearch() {
        if (tab != TAB_OVERVIEW && tab != TAB_SERVICES) selectTab(TAB_OVERVIEW, animate = true)
        val field = if (tab == TAB_SERVICES) servicesPage.search else overview.search
        afterLayout {
            pages[tab].frame.scroll.smoothScrollTo(0, 0)
            field.focus()
        }
    }

    fun moveFocus(delta: Int) {
        val list = pages[tab].focusables().filter { it.isShown }
        if (list.isEmpty()) return
        val current = list.indexOfFirst { it.isFocused }
        val next = if (current == -1) (if (delta > 0) 0 else list.size - 1) else (current + delta).coerceIn(0, list.size - 1)
        list[next].requestFocus()
    }

    /** The service whose view has keyboard focus, for o (open its status page). */
    fun focusedService(): String? {
        val focused = root.findFocus() ?: return null
        return (focused.tag as? ServiceInfo)?.name
    }

    private fun afterLayout(block: () -> Unit) {
        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                block()
                return true
            }
        })
        root.requestLayout()
    }
}

/**
 * The compact app bar (activity mark, OutageMap, subtitle, bell) and the monitoring line under it
 * (status dot and words on the left, the last update and a refresh button on the right).
 */
class AppHeader(private val a: MainActivity) {
    val view: LinearLayout = a.column()
    private val bar = a.row()
    private val bell = FrameLayout(a)
    private val bellIcon = a.icon(R.drawable.lucide_bell, Tokens.Size.ICON, AC.TEXT_SECONDARY)
    private val bellDot = StatusDot(a, 8)
    private val line = a.row()
    private val dot = StatusDot(a)
    private val state = a.text("", Tokens.Type.LABEL, AC.TEXT_SECONDARY).singleLine()
    private val refresh = a.row()
    private val updatedLabel = a.text("Updated", Tokens.Type.CAPTION, AC.TEXT_MUTED)
    private val updatedTime = a.text("", Tokens.Type.MONO, AC.TEXT_SECONDARY).singleLine()
    private val refreshIcon = a.icon(R.drawable.lucide_refresh_cw, 14, AC.TEXT_SECONDARY)
    private val spin = ObjectAnimator.ofFloat(refreshIcon, View.ROTATION, 0f, 360f).apply {
        duration = 900
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
    }
    private val time: DateFormat = DateFormat.getTimeInstance(DateFormat.MEDIUM)
    private var checkedAt: Long? = null

    init {
        view.setBackgroundColor(AC.BG)

        // App bar
        val mark = FrameLayout(a)
        mark.background = a.surface(Tokens.Radius.SM)
        mark.addView(a.icon(R.drawable.lucide_activity, 18, AC.OPERATIONAL), FrameLayout.LayoutParams(a.dp(18), a.dp(18), Gravity.CENTER))
        mark.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        bar.addView(mark, LinearLayout.LayoutParams(a.dp(32), a.dp(32)))
        val titles = a.column()
        titles.addView(a.text("OutageMap", Tokens.Type.APP_TITLE, AC.TEXT).heading())
        titles.addView(a.text("Internet infrastructure status", Tokens.Type.CAPTION, AC.TEXT_SECONDARY).singleLine(),
                lp().margins(top = a.dp(2)))
        titles.contentDescription = "OutageMap, internet infrastructure status"
        bar.addView(titles, lp(0, WRAP, 1f).margins(start = a.dp(12)))
        ripple(bell, AC.PRESSED, null,
                android.graphics.drawable.InsetDrawable(rounded(android.graphics.Color.WHITE, a.dpf(Tokens.Radius.SM)), a.dp(6)))
        bell.isClickable = true
        bell.isFocusable = true
        bell.tooltipText = "Activity and alerts"
        bell.setOnClickListener {
            Haptics.tick(it)
            a.openActivity()
        }
        accessibleAsButton(bell)
        bell.addView(bellIcon, FrameLayout.LayoutParams(a.dp(20), a.dp(20), Gravity.CENTER))
        bell.addView(bellDot, FrameLayout.LayoutParams(a.dp(8), a.dp(8), Gravity.TOP or Gravity.END).apply {
            topMargin = a.dp(13)
            marginEnd = a.dp(13)
        })
        bar.addView(bell, LinearLayout.LayoutParams(a.dp(Tokens.Size.TOUCH), a.dp(Tokens.Size.TOUCH)))
        view.addView(bar, lp(MATCH, a.dp(Tokens.Size.APP_BAR)))

        // Monitoring line
        line.addView(dot)
        line.addView(state, lp(0, WRAP, 1f).margins(start = a.dp(8)))
        state.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        refresh.addView(updatedLabel)
        refresh.addView(updatedTime, lp(WRAP, WRAP).margins(start = a.dp(6)))
        refresh.addView(refreshIcon, LinearLayout.LayoutParams(a.dp(14), a.dp(14)).margins(start = a.dp(8)))
        refresh.setPadding(a.dp(8), 0, a.dp(8), 0)
        refresh.minimumWidth = a.dp(Tokens.Size.TOUCH)
        a.pressable(refresh, Tokens.Radius.SM)
        refresh.setOnClickListener {
            Haptics.confirm(it)
            a.refresh(force = true, userAsked = true)
        }
        accessibleAsButton(refresh)
        line.addView(refresh, lp(WRAP, MATCH))
        view.addView(line, lp(MATCH, a.dp(Tokens.Size.STATUS_BAR + 8)))
        view.addView(a.divider(), LinearLayout.LayoutParams(MATCH, maxOf(1, a.dp(Tokens.Size.BORDER))))
    }

    fun setInsets(left: Int, top: Int, right: Int, side: Int) {
        view.setPadding(left, top, right, 0)
        bar.setPadding(side, 0, side - a.dp(12), 0)
        line.setPadding(side, 0, side - a.dp(8), 0)
        (bar.layoutParams as LinearLayout.LayoutParams).height = a.dp(Tokens.Size.APP_BAR)
    }

    fun render() {
        val snap = a.snapshot
        val failed = a.error != null
        val m = StatusMeta.monitoring(snap != null, failed, a.offline)
        dot.setStatus(m.tone)
        state.setTextIfChanged(m.label)
        checkedAt = snap?.checkedAt
        updatedTime.setTextIfChanged(when {
            checkedAt != null -> time.format(Date(checkedAt!!))
            a.validating -> "Checking…"
            else -> "—"
        })
        updatedLabel.visibility = if (checkedAt != null) View.VISIBLE else View.GONE
        if (a.validating) {
            if (!spin.isStarted) spin.start()
        } else if (spin.isStarted) {
            spin.cancel()
            refreshIcon.animate().rotation(0f).setStartDelay(0).setDuration(Motion.SHORT).setInterpolator(Motion.standard).start()
        }

        val s = a.settings
        bellIcon.setImageSafely(if (s.enabled) R.drawable.lucide_bell else R.drawable.lucide_bell_off)
        // A red dot: alerts are on but Android won't show them yet.
        val blocked = s.enabled && a.device.permission != MainActivity.PERMISSION_GRANTED
        bellDot.setColor(AC.OUTAGE)
        bellDot.visibility = if (blocked) View.VISIBLE else View.GONE
        bell.contentDescription = "Activity. " + when {
            !s.enabled -> "Alerts off"
            blocked -> "Notifications blocked"
            else -> "Alerts on"
        }
        tick(System.currentTimeMillis())
    }

    fun tick(now: Long) {
        val at = checkedAt
        refresh.contentDescription = "Refresh now. " + if (at != null) "Updated ${StatusMeta.relativeTime(at, now)}" else "Not checked yet"
        refresh.tooltipText = if (at != null) "Updated ${StatusMeta.relativeTime(at, now)}" else null
    }
}
