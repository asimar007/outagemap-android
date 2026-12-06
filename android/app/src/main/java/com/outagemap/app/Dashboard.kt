package com.outagemap.app

import android.animation.LayoutTransition
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The main screen. A top bar (title, search, theme, notifications) that tints when the page
 * scrolls under it, then the page: the hero with the verdict and one bar per service, a note
 * when a check failed or pages went silent, active issues as cards, and every service in
 * segmented groups that the chips filter by category. Pull down to refresh.
 * State lives in MainActivity; render() redraws it.
 */
class Dashboard(private val a: MainActivity) {
    private val p = a.palette
    private val services = a.services
    /** Categories in first-appearance order, like GROUPS in dashboard.tsx. */
    private val groups = services.groupBy { it.category }

    val root = FrameLayout(a)
    val scroll = ScrollView(a)
    val pull = PullRefresh(a, p, scroll)
    private val page = a.column()
    private val frame = FrameLayout(a)
    private val column = a.column()
    private val insets = Rect()
    private var widthDp = 0
    private var rendered = false

    /* ---------- Top bar ---------- */
    private val bar = a.row()
    private val barFill = ColorDrawable(p.page)
    private var barRaised = false
    private var barAnim: ValueAnimator? = null
    private val bell = FrameLayout(a)
    private val bellIcon = a.icon(R.drawable.lucide_bell, 24, p.onSurfaceVariant)
    private val bellDot = View(a)

    /* ---------- Hero ---------- */
    private val hero = a.column()
    private var heroTone: String? = null
    private var heroFillColor = p.container(Status.FETCH_FAILED)
    private var heroOn = p.onContainer(Status.FETCH_FAILED)
    private val heroFill = rounded(heroFillColor, a.dpf(28f))
    private var heroAnim: ValueAnimator? = null
    private val heroMeta = a.text("", TypeScale.BODY_MEDIUM, heroOn)
    private val heroTitle = a.text("", TypeScale.HEADLINE, heroOn)
    private val refreshButton = a.iconButton(R.drawable.lucide_rotate_cw, p, heroOn, "Refresh now", withAlpha(heroOn, 0.16f))
    private val spinner = ObjectAnimator.ofFloat(refreshButton, View.ROTATION, 0f, 360f).apply {
        duration = 1000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
    }
    private val strip = HealthStrip(a, p)
    private val legend = a.text("", TypeScale.BODY_MEDIUM, heroOn)

    /* ---------- Note and active issues ---------- */
    private val note = a.text("", TypeScale.BODY_MEDIUM, p.onSurfaceVariant)
    private val issuesSection = a.column()
    private val issuesList = a.column()
    private val issueTexts = ArrayList<Pair<TextView, (Long) -> CharSequence>>()
    private var issuesKey = ""

    /* ---------- All services ---------- */
    private val servicesSection = a.column()
    private val chipScroller = HorizontalScrollView(a)
    private val chips = LinkedHashMap<String?, Chip>()
    private var filter: String? = null
    private val groupsBox = a.column()
    private val groupViews = LinkedHashMap<String, View>()
    private val rows = LinkedHashMap<String, ServiceRow>()
    private val summaries = HashMap<String, TextView>()
    private val footer = a.column()
    private val footerNote = a.text("", TypeScale.BODY_SMALL, p.onSurfaceVariant)

    /* ---------- Snackbar ---------- */
    private val snackbar = a.text("", TypeScale.BODY_MEDIUM, p.inverseOnSurface)
    private val hideSnackbar = Runnable {
        snackbar.animate().alpha(0f).translationY(a.dpf(16f))
                .setStartDelay(0).setDuration(Motion.SHORT).setInterpolator(Motion.exit)
                .withEndAction { snackbar.visibility = View.INVISIBLE }.start()
    }

    init {
        root.setBackgroundColor(p.page)
        buildBar()
        page.addView(bar, lp(MATCH, a.dp(64)))

        scroll.isFillViewport = true
        scroll.clipToPadding = false
        frame.addView(column, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER_HORIZONTAL))
        scroll.addView(frame, ViewGroup.LayoutParams(MATCH, WRAP))
        scroll.setOnScrollChangeListener { _, _, y, _, _ -> raiseBar(y > 0) }
        pull.onRefresh = { a.refreshFromPull() }
        page.addView(pull, lp(MATCH, 0, 1f))
        root.addView(page, FrameLayout.LayoutParams(MATCH, MATCH))

        column.addView(buildHero(), lp().margins(top = a.dp(8)))
        note.movementMethod = LinkMovementMethod.getInstance()
        note.highlightColor = Color.TRANSPARENT
        note.setPadding(a.dp(4), 0, a.dp(4), 0)
        column.addView(note, lp().margins(top = a.dp(16)))
        buildIssues()
        column.addView(issuesSection, lp().margins(top = a.dp(28)))
        buildServices()
        column.addView(servicesSection, lp().margins(top = a.dp(28)))
        buildFooter()
        column.addView(footer, lp().margins(top = a.dp(32)))

        snackbar.apply {
            background = rounded(p.inverseSurface, a.dpf(12f))
            setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(14))
            maxWidth = a.dp(560)
            elevation = a.dpf(6f)
            alpha = 0f
            visibility = View.INVISIBLE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        root.addView(snackbar, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        setFilter(null, animate = false)
        applyWidth()
    }

    /* ---------- Building ---------- */

    /** Title on the left; search, theme and notifications on the right. */
    private fun buildBar() {
        bar.background = barFill
        val title = a.text("Outage Map", TypeScale.TITLE_LARGE, p.onSurface).apply {
            setPadding(a.dp(8), a.dp(8), a.dp(8), a.dp(8))
            a.pressable(this, p, 12)
            contentDescription = "Outage Map. Scroll to top"
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            setOnClickListener { scroll.smoothScrollTo(0, 0) }
        }
        bar.addView(title, lp(WRAP, WRAP).margins(start = -a.dp(8)))
        bar.addView(View(a), lp(0, 1, 1f))

        bar.addView(a.iconButton(R.drawable.lucide_search, p, p.onSurfaceVariant, "Search services").apply {
            setOnClickListener { a.openSearch() }
        })
        val toDark = !p.dark
        bar.addView(a.iconButton(if (toDark) R.drawable.lucide_moon else R.drawable.lucide_sun, p, p.onSurfaceVariant,
                if (toDark) "Switch to dark theme" else "Switch to light theme").apply {
            setOnClickListener { a.toggleTheme(it) }
        })

        // The bell shows whether alerts can actually reach this phone; a red dot means they can't yet.
        val circle = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
        }
        ripple(bell, p.press, null, android.graphics.drawable.InsetDrawable(circle, a.dp(4)))
        bell.isClickable = true
        bell.isFocusable = true
        bell.tooltipText = "Notifications"
        bell.setOnClickListener { a.openSettings() }
        bell.addView(bellIcon, FrameLayout.LayoutParams(a.dp(24), a.dp(24), Gravity.CENTER))
        bellDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(p.fg(Status.OUTAGE))
            setStroke(a.dp(2), p.page)
        }
        bell.addView(bellDot, FrameLayout.LayoutParams(a.dp(10), a.dp(10), Gravity.TOP or Gravity.END).apply {
            topMargin = a.dp(10)
            marginEnd = a.dp(10)
        })
        bar.addView(bell, lp(a.dp(48), a.dp(48)))
    }

    /** The verdict on a card tinted by the worst status, with one bar per service and a legend. */
    private fun buildHero(): View {
        hero.background = heroFill
        hero.setPadding(a.dp(20), a.dp(8), a.dp(8), a.dp(20))
        val top = a.row()
        heroMeta.fontFeatureSettings = "tnum"
        top.addView(heroMeta, lp(0, WRAP, 1f))
        refreshButton.setOnClickListener { a.refresh(force = true, userAsked = true) }
        top.addView(refreshButton)
        hero.addView(top, lp())

        val body = a.column()
        body.setPadding(0, 0, a.dp(12), 0)
        heroTitle.letterSpacing = -0.01f
        heroTitle.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        if (Build.VERSION.SDK_INT >= 28) heroTitle.isAccessibilityHeading = true
        body.addView(heroTitle, lp())
        strip.count = services.size
        strip.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        body.addView(strip, lp(MATCH, a.dp(28)).margins(top = a.dp(20)))
        legend.fontFeatureSettings = "tnum"
        body.addView(legend, lp().margins(top = a.dp(14)))
        hero.addView(body, lp().margins(top = a.dp(2)))
        return hero
    }

    private fun buildIssues() {
        issuesSection.addView(a.heading("Active issues", p.onSurface).apply { setPadding(a.dp(4), 0, a.dp(4), 0) })
        issuesList.layoutTransition = LayoutTransition().apply { setDuration(Motion.MEDIUM) }
        issuesSection.addView(issuesList, lp().margins(top = a.dp(12)))
    }

    private fun buildServices() {
        val head = a.row()
        head.setPadding(a.dp(4), 0, a.dp(4), 0)
        head.addView(a.heading("All services", p.onSurface), lp(0, WRAP, 1f))
        head.addView(a.text("${services.size}", TypeScale.BODY_MEDIUM, p.onSurfaceVariant).apply {
            fontFeatureSettings = "tnum"
            contentDescription = "${services.size} services"
        })
        servicesSection.addView(head, lp())

        // Filter chips scroll sideways, out to the screen edges.
        val chipRow = a.row()
        addChip(chipRow, null, "All")
        for (category in groups.keys) addChip(chipRow, category, category)
        chipScroller.isHorizontalScrollBarEnabled = false
        chipScroller.clipToPadding = false
        chipScroller.addView(chipRow, FrameLayout.LayoutParams(WRAP, WRAP))
        servicesSection.addView(chipScroller, lp().margins(top = a.dp(4)))

        groupsBox.layoutTransition = LayoutTransition().apply { setDuration(Motion.MEDIUM) }
        for ((category, items) in groups) {
            val g = a.column()
            val gh = a.row()
            gh.setPadding(a.dp(4), a.dp(16), a.dp(4), a.dp(8))
            gh.addView(a.text(category, TypeScale.TITLE_SMALL, p.onSurfaceVariant).apply {
                if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            }, lp(0, WRAP, 1f))
            val summary = a.text("", TypeScale.BODY_MEDIUM, p.onSurfaceVariant)
            summary.fontFeatureSettings = "tnum"
            summaries[category] = summary
            gh.addView(summary)
            g.addView(gh, lp())
            items.forEachIndexed { j, s ->
                val row = ServiceRow(a, s)
                row.setCorners(a.segment(j, items.size))
                rows[s.name] = row
                g.addView(row.view, lp().margins(top = if (j > 0) a.dp(2) else 0))
            }
            groupViews[category] = g
            groupsBox.addView(g, lp())
        }
        servicesSection.addView(groupsBox, lp())
    }

    private fun addChip(chipRow: LinearLayout, key: String?, label: String) {
        val chip = Chip(a, p, label)
        chip.view.setOnClickListener { setFilter(key, animate = true) }
        chips[key] = chip
        chipRow.addView(chip.view, lp(WRAP, WRAP).margins(end = a.dp(8)))
    }

    private fun buildFooter() {
        footer.setPadding(a.dp(4), 0, a.dp(4), a.dp(8))
        footer.addView(footerNote, lp())
        footer.addView(a.text("Free and open source, no signup. Built by Asim. Version ${BuildInfo.VERSION_NAME}.",
                TypeScale.BODY_SMALL, p.onSurfaceVariant), lp().margins(top = a.dp(8)))
    }

    /* ---------- Layout ---------- */

    /** One centred column, max 840dp, with 16dp sides (24dp from 600dp). The bar lines up with it. */
    fun applyWidth() {
        widthDp = a.resources.configuration.screenWidthDp
        layoutPaddings()
    }

    /** The system bars' space: the bar grows under the status bar, the page scrolls under the navigation bar. */
    fun applyInsets(r: Rect) {
        insets.set(r)
        layoutPaddings()
    }

    private fun layoutPaddings() {
        val side = a.dp(if (widthDp >= 600) 24 else 16)
        (column.layoutParams as FrameLayout.LayoutParams).width = if (widthDp > 840) a.dp(840) else MATCH
        column.setPadding(side, 0, side, 0)
        frame.setPadding(insets.left, 0, insets.right, 0)
        scroll.setPadding(0, 0, 0, insets.bottom + a.dp(24))
        // Icon buttons keep their glyph 12dp inside the 48dp target: line the glyph up with the column.
        bar.setPadding(insets.left + side, insets.top, insets.right + maxOf(0, side - a.dp(12)), 0)
        (bar.layoutParams as LinearLayout.LayoutParams).height = insets.top + a.dp(64)
        (chipScroller.layoutParams as LinearLayout.LayoutParams).apply {
            marginStart = -side
            marginEnd = -side
        }
        chipScroller.setPadding(side, 0, side - a.dp(8), 0)
        (snackbar.layoutParams as FrameLayout.LayoutParams).apply {
            bottomMargin = insets.bottom + a.dp(16)
            leftMargin = insets.left + a.dp(16)
            rightMargin = insets.right + a.dp(16)
        }
        bar.requestLayout()
        column.requestLayout()
    }

    /** The bar takes a tint once content scrolls under it. */
    private fun raiseBar(up: Boolean) {
        if (up == barRaised) return
        barRaised = up
        barAnim?.cancel()
        barAnim = Motion.color(barFill.color, if (up) p.barScrolled else p.page) { barFill.color = it }
    }

    /* ---------- Rendering ---------- */

    fun render() {
        val snap = a.snapshot
        val statuses = snap?.services
        val changes = snap?.changes ?: emptyMap()
        val now = System.currentTimeMillis()
        val failed = a.error != null
        val s = a.settings

        val live = s.enabled && a.device.permission == MainActivity.PERMISSION_GRANTED
        bellIcon.setImageResource(if (live) R.drawable.lucide_bell else R.drawable.lucide_bell_off)
        bell.contentDescription = if (live) "Notifications on" else "Notifications off"
        bellDot.visibility = if (s.enabled && a.device.permission != MainActivity.PERMISSION_GRANTED) View.VISIBLE else View.GONE

        renderHero(statuses, failed, now)
        renderNote(statuses)
        renderIssues(statuses, changes, now)

        for ((category, items) in groups) {
            val (label, status) = StatusMeta.groupSummary(items, statuses)
            summaries[category]?.let {
                it.text = label
                it.setTextColor(if (status != null) p.fg(status) else p.onSurfaceVariant)
            }
        }
        val loadFailed = failed && snap == null
        for (row in rows.values) {
            val name = row.service.name
            row.bind(statuses?.get(name), changes[name], snap?.checkedAt, loadFailed, !s.isMuted(name), s.enabled, now)
        }
        footerNote.text = StatusMeta.footerNote(if (s.enabled) s.intervalMinutes else 0)
        rendered = true
    }

    private fun renderHero(statuses: Map<String, String>?, failed: Boolean, now: Long) {
        val verdict = StatusMeta.banner(statuses, services, failed)
        setTone(verdict.tone)
        if (heroTitle.text.toString() != verdict.title) {
            heroTitle.text = verdict.title
            if (rendered && heroTitle.isAttachedToWindow) {
                heroTitle.alpha = 0f
                heroTitle.translationY = a.dpf(8f)
                heroTitle.animate().alpha(1f).translationY(0f)
                        .setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.enter).start()
            }
        }
        renderFreshness(now)
        strip.bind(statuses?.let { StatusMeta.stripOrder(it, services) }, animate = rendered)
        if (statuses == null) {
            legend.visibility = View.GONE
        } else {
            legend.text = legendText(statuses)
            legend.visibility = View.VISIBLE
        }
        if (a.validating) {
            if (!spinner.isStarted) spinner.start()
        } else if (spinner.isStarted) {
            spinner.cancel()
            refreshButton.animate().rotation(0f)
                    .setStartDelay(0).setDuration(Motion.SHORT).setInterpolator(Motion.standard).start()
        }
    }

    /** "● 50 operational  ● 2 degraded  ○ 1 no data", each dot in its status colour. */
    private fun legendText(statuses: Map<String, String>): CharSequence {
        val sb = SpannableStringBuilder()
        for ((status, n) in StatusMeta.counts(statuses, services)) {
            if (sb.isNotEmpty()) sb.append("\u2003")
            val dot = if (status == Status.FETCH_FAILED) "\u25CB" else "\u25CF"
            sb.append(dot, ForegroundColorSpan(p.fg(status)), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.append("\u00A0$n\u00A0${StatusMeta.shortLabel(status)}")
        }
        return sb
    }

    /** The hero's tint follows the worst status, blending from one to the next. */
    private fun setTone(tone: String) {
        if (tone == heroTone) return
        val first = heroTone == null
        heroTone = tone
        val toFill = p.container(tone)
        val toOn = p.onContainer(tone)
        heroAnim?.cancel()
        if (first || !hero.isAttachedToWindow) {
            applyHero(toFill, toOn)
            return
        }
        val fromFill = heroFillColor
        val fromOn = heroOn
        heroAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.LONG
            interpolator = Motion.standard
            addUpdateListener {
                val t = it.animatedValue as Float
                applyHero(mix(fromFill, toFill, t), mix(fromOn, toOn, t))
            }
            start()
        }
    }

    private fun applyHero(fill: Int, on: Int) {
        heroFillColor = fill
        heroOn = on
        heroFill.setColor(fill)
        heroTitle.setTextColor(on)
        heroMeta.setTextColor(on)
        legend.setTextColor(on)
        refreshButton.imageTintList = csl(on)
        (refreshButton.background as? RippleDrawable)?.setColor(csl(withAlpha(on, 0.16f)))
    }

    /** Every second: the check's age and the "started 12m ago" notes. */
    fun tick(now: Long) {
        renderFreshness(now)
        for ((view, build) in issueTexts) view.setTextIfChanged(build(now))
        for (row in rows.values) row.tick(now)
    }

    private fun renderFreshness(now: Long) {
        val snap = a.snapshot
        val f = StatusMeta.freshness(snap != null, a.error != null, snap?.checkedAt, now)
        heroMeta.setTextIfChanged(if (f.isNotEmpty()) f else "This takes a few seconds")
    }

    /** Explains the hero when it can't: a failed check, or status pages that didn't answer. */
    private fun renderNote(statuses: Map<String, String>?) {
        val error = a.error
        if (statuses == null) {
            note.visibility = if (error != null) View.VISIBLE else View.GONE
            note.text = "Couldn't check the status pages: $error. Each provider's status page is still linked below."
            return
        }
        if (error != null) {
            note.text = "Couldn't refresh: $error. Showing the last check. It refreshes on its own once you're back online."
            note.visibility = View.VISIBLE
            return
        }
        val silent = StatusMeta.byStatus(statuses, services).getValue(Status.FETCH_FAILED)
        if (silent.isEmpty() || silent.size == services.size) {
            note.visibility = View.GONE
            return
        }
        val sb = SpannableStringBuilder("No data from ")
        silent.forEachIndexed { i, s ->
            if (i > 0) sb.append(if (i == silent.size - 1) " and " else ", ")
            val start = sb.length
            sb.append(s.name)
            sb.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) = a.jumpTo(s.name)
                override fun updateDrawState(ds: TextPaint) {
                    ds.color = p.onSurface
                    ds.isUnderlineText = true
                }
            }, start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        sb.append(". ").append(if (silent.size == 1) "Its status page" else "Their status pages")
        sb.append(" didn't answer the last check, which isn't evidence of an outage.")
        note.text = sb
        note.visibility = View.VISIBLE
    }

    /** One card per affected service, worst first, tinted by its status. */
    private fun renderIssues(statuses: Map<String, String>?, changes: Map<String, AlertRules.Change>, now: Long) {
        val entries = if (statuses == null) emptyList() else StatusMeta.activeIssues(statuses, services)
        issuesSection.visibility = if (entries.isEmpty()) View.GONE else View.VISIBLE
        val key = entries.joinToString("|") { "${it.first.name}:${it.second}:${changes[it.first.name]?.at}" }
        if (key != issuesKey) {
            issuesKey = key
            issuesList.removeAllViews()
            issueTexts.clear()
            entries.forEachIndexed { i, (service, status) ->
                issuesList.addView(issueCard(service, status, changes[service.name]), lp().margins(top = if (i > 0) a.dp(8) else 0))
            }
        }
        for ((view, build) in issueTexts) view.text = build(now)
    }

    private fun issueCard(service: ServiceInfo, status: String, change: AlertRules.Change?): View {
        val on = p.onContainer(status)
        val card = a.column()
        val r = a.dpf(24f)
        ripple(card, withAlpha(on, 0.12f), rounded(p.container(status), r), rounded(Color.WHITE, r))
        card.isClickable = true
        card.isFocusable = true
        card.setOnClickListener { a.jumpTo(service.name) }
        card.setPadding(a.dp(16), a.dp(16), a.dp(16), a.dp(12))

        val top = a.row(Gravity.TOP)
        top.addView(a.logoTile(service.name, p, fill = p.card))
        val texts = a.column()
        texts.addView(a.text(service.name, TypeScale.TITLE_MEDIUM, on))
        val label = a.text(Status.longLabel(status), TypeScale.LABEL_LARGE, on)
        label.setCompoundDrawablesRelative(a.getDrawable(glyphRes(status))?.mutate()?.apply {
            setTint(p.fg(status))
            setBounds(0, 0, a.dp(16), a.dp(16))
        }, null, null, null)
        label.compoundDrawablePadding = a.dp(6)
        texts.addView(label, lp().margins(top = a.dp(2)))
        val detail = a.text("", TypeScale.BODY_MEDIUM, on)
        texts.addView(detail, lp().margins(top = a.dp(2)))
        top.addView(texts, lp(0, WRAP, 1f).margins(start = a.dp(16)))
        card.addView(top, lp())
        issueTexts.add(detail to { t: Long -> "Reported on ${service.host()}.${StatusMeta.wasNote(change, t)}" })

        val open = a.text("Open status page", TypeScale.LABEL_LARGE, on).apply {
            gravity = Gravity.CENTER
            minHeight = a.dp(48)
            setPadding(a.dp(16), 0, a.dp(16), 0)
            compoundDrawablePadding = a.dp(8)
            setCompoundDrawablesRelative(null, null, a.getDrawable(R.drawable.lucide_arrow_up_right)?.mutate()?.apply {
                setTint(on)
                setBounds(0, 0, a.dp(18), a.dp(18))
            }, null)
            val v = a.dp(4)
            ripple(this, withAlpha(on, 0.16f),
                    android.graphics.drawable.InsetDrawable(rounded(withAlpha(on, 0.08f), a.dpf(20f)), 0, v, 0, v),
                    android.graphics.drawable.InsetDrawable(rounded(Color.WHITE, a.dpf(20f)), 0, v, 0, v))
            isClickable = true
            isFocusable = true
            contentDescription = "Open status page for ${service.name}"
            setOnClickListener { a.openExternal(service.url) }
        }
        card.addView(open, lp(WRAP, WRAP).margins(start = a.dp(56), top = a.dp(8)))
        return card
    }

    /* ---------- Filtering ---------- */

    private fun setFilter(key: String?, animate: Boolean) {
        filter = key
        for ((k, chip) in chips) chip.setSelected(k == key, animate)
        val transition = groupsBox.layoutTransition
        if (!animate) groupsBox.layoutTransition = null
        for ((category, g) in groupViews) g.visibility = if (key == null || key == category) View.VISIBLE else View.GONE
        if (!animate) groupsBox.layoutTransition = transition
        if (animate) {
            chips[key]?.view?.let { v ->
                chipScroller.post { chipScroller.smoothScrollTo(maxOf(0, v.left - (chipScroller.width - v.width) / 2), 0) }
            }
        }
    }

    /* ---------- Navigation ---------- */

    /** Expands a service's row and brings it to the middle of the screen, instantly, then marks it briefly. */
    fun jumpTo(name: String) {
        val row = rows[name] ?: return
        if (filter != null && filter != row.service.category) setFilter(null, animate = false)
        row.setExpanded(true, animate = false)
        afterLayout {
            scroll.scrollTo(0, maxOf(0, topWithin(row.view) - (scroll.height - row.trigger.height) / 2))
            row.trigger.requestFocus()
            row.trigger.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
            row.flashHighlight()
        }
    }

    /** j / k: moves keyboard focus between visible service rows. */
    fun moveFocus(delta: Int) {
        val list = rows.values.filter { it.view.isShown }
        if (list.isEmpty()) return
        val current = list.indexOfFirst { it.view.hasFocus() }
        val next = if (current == -1) (if (delta > 0) 0 else list.size - 1) else (current + delta).coerceIn(0, list.size - 1)
        list[next].trigger.requestFocus()
    }

    fun focusedRow(): ServiceRow? = rows.values.firstOrNull { it.view.hasFocus() }

    fun expandedNames(): List<String> = rows.values.filter { it.expanded }.map { it.service.name }

    fun currentFilter(): String? = filter

    fun restore(expanded: List<String>, scrollY: Int, filterKey: String?) {
        if (filterKey != null && chips.containsKey(filterKey)) setFilter(filterKey, animate = false)
        for (name in expanded) rows[name]?.setExpanded(true, animate = false)
        afterLayout { scroll.scrollTo(0, scrollY) }
    }

    /** The launch sequence: the hero rises, the bars sweep in, then the sections follow. */
    fun enter() {
        val d = a.dpf(24f)
        Motion.rise(hero, 0, d)
        if (a.snapshot != null) strip.sweep(160)
        var delay = 90L
        for (v in listOf(note, issuesSection, servicesSection, footer)) {
            if (v.visibility != View.VISIBLE) continue
            Motion.rise(v, delay, d)
            delay += 70
        }
    }

    fun flash(message: String) {
        snackbar.text = message
        snackbar.removeCallbacks(hideSnackbar)
        snackbar.animate().cancel()
        if (snackbar.visibility != View.VISIBLE) {
            snackbar.alpha = 0f
            snackbar.translationY = a.dpf(16f)
        }
        snackbar.visibility = View.VISIBLE
        snackbar.animate().alpha(1f).translationY(0f)
                .setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.enter).start()
        snackbar.postDelayed(hideSnackbar, 2600)
    }

    private fun topWithin(v: View): Int {
        var y = 0
        var cur: View? = v
        while (cur != null && cur !== scroll) {
            y += cur.top
            cur = cur.parent as? View
        }
        return y
    }

    /** Runs once the next layout pass has placed everything. */
    private fun afterLayout(block: () -> Unit) {
        scroll.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                scroll.viewTreeObserver.removeOnPreDrawListener(this)
                block()
                return true
            }
        })
        scroll.requestLayout()
    }
}
