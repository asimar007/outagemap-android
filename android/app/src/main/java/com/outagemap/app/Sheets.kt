package com.outagemap.app

import android.app.Dialog
import android.graphics.Rect
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import java.text.DateFormat
import java.util.Date

private typealias SC = Tokens.Color

/**
 * A bottom sheet: it slides up over a scrim; a drag on its handle or title, a tap on the scrim,
 * the close button or Back puts it away. Subclasses fill [body] and, optionally, [footer].
 */
abstract class BottomSheet(protected val a: MainActivity, title: String) : Dialog(a, R.style.SheetTheme) {
    private val root = FrameLayout(a)
    private val scrim = View(a)
    private val sheet = a.column()
    private val dragArea = a.column()
    private val titleRow = a.row()
    private val insets = Rect()
    private val scroll = MaxHeightScrollView(a) { maxBodyHeight() }
    protected val titleView: TextView = a.text(title, Tokens.Type.SHEET_TITLE, SC.TEXT).singleLine()
    protected val body: LinearLayout = a.column()
    protected val footer: LinearLayout = a.row()
    private var closing = false

    init {
        scrim.setBackgroundColor(SC.SCRIM)
        scrim.alpha = 0f
        scrim.setOnClickListener { dismiss() }
        scrim.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        root.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))

        val r = a.dpf(Tokens.Radius.LG)
        sheet.background = shape(SC.CARD, floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f), SC.BORDER, a.dp(Tokens.Size.BORDER))
        sheet.isClickable = true // touches on the sheet never reach the scrim
        val width = if (a.resources.configuration.screenWidthDp > 640) a.dp(640) else MATCH
        root.addView(sheet, FrameLayout.LayoutParams(width, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))

        val handleBox = FrameLayout(a)
        handleBox.addView(View(a).apply {
            background = rounded(SC.BORDER, a.dpf(2f))
        }, FrameLayout.LayoutParams(a.dp(36), a.dp(4), Gravity.CENTER))
        handleBox.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        dragArea.addView(handleBox, lp(MATCH, a.dp(20)))
        titleRow.setPadding(a.dp(Tokens.Space.SCREEN), 0, a.dp(4), a.dp(4))
        titleView.heading()
        titleRow.addView(titleView, lp(0, WRAP, 1f))
        titleRow.addView(a.iconButton(R.drawable.lucide_x, SC.TEXT_SECONDARY, "Close").apply { setOnClickListener { dismiss() } })
        dragArea.addView(titleRow, lp())
        dragArea.setOnTouchListener(DragToClose())
        sheet.addView(dragArea, lp())

        body.setPadding(a.dp(Tokens.Space.SCREEN), a.dp(4), a.dp(Tokens.Space.SCREEN), a.dp(Tokens.Space.SCREEN))
        scroll.clipToPadding = false
        scroll.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        scroll.addView(body, ViewGroup.LayoutParams(MATCH, WRAP))
        sheet.addView(scroll, lp())
        footer.setPadding(a.dp(Tokens.Space.SCREEN), a.dp(4), a.dp(Tokens.Space.SCREEN), a.dp(8))
        footer.visibility = View.GONE
        sheet.addView(footer, lp())

        setContentView(root)
        window?.apply {
            setLayout(MATCH, MATCH)
            setWindowAnimations(0)
            edgeToEdge()
        }
        root.setOnApplyWindowInsetsListener { _, wi ->
            insets.set(barInsets(wi))
            sheet.setPadding(insets.left, 0, insets.right, insets.bottom)
            scroll.requestLayout()
            wi
        }
    }

    /** Puts a custom header, built around the title, in place of the plain title (the service sheet's logo and name). */
    protected fun setHeader(make: (TextView) -> View) {
        titleRow.removeView(titleView)
        titleRow.addView(make(titleView), 0, lp(0, WRAP, 1f))
    }

    /** Re-reads what the sheet shows. */
    abstract fun update()

    /** Once a second while open: relative times. */
    open fun tick(now: Long) {}

    private fun maxBodyHeight(): Int {
        val h = if (root.height > 0) root.height else a.resources.displayMetrics.heightPixels
        val header = if (dragArea.height > 0) dragArea.height else a.dp(68)
        val foot = if (footer.visibility == View.VISIBLE) maxOf(footer.height, a.dp(64)) else 0
        return maxOf(a.dp(160), h - insets.top - insets.bottom - header - foot - a.dp(56))
    }

    fun open() {
        update()
        show()
    }

    override fun show() {
        closing = false
        super.show()
        sheet.visibility = View.INVISIBLE
        scrim.alpha = 0f
        sheet.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                sheet.viewTreeObserver.removeOnPreDrawListener(this)
                sheet.translationY = sheet.height.toFloat()
                sheet.visibility = View.VISIBLE
                sheet.animate().translationY(0f).setStartDelay(0).setDuration(Motion.LONG).setInterpolator(Motion.enter).start()
                scrim.animate().alpha(1f).setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.standard).start()
                return true
            }
        })
    }

    /** Slides away, then closes. */
    override fun dismiss() {
        if (!isShowing || closing) return
        closing = true
        sheet.animate().translationY(sheet.height.toFloat()).setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.exit)
                .withEndAction { dismissNow() }.start()
        scrim.animate().alpha(0f).setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.standard).start()
    }

    /** Closes at once (the activity is going away, or another sheet replaces this one). */
    fun dismissNow() {
        sheet.animate().cancel()
        scrim.animate().cancel()
        closing = false
        if (isShowing) {
            try {
                super.dismiss()
            } catch (e: IllegalArgumentException) {
                // The window was already gone.
            }
        }
    }

    /** Drag the handle or title down; let go past a quarter of the sheet, or flick, to close. */
    private inner class DragToClose : View.OnTouchListener {
        private var downY = 0f
        private var tracker: VelocityTracker? = null

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            if (closing) return true
            val raw = MotionEvent.obtain(e).apply { setLocation(e.rawX, e.rawY) }
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = e.rawY
                    tracker?.recycle()
                    tracker = VelocityTracker.obtain().also { it.addMovement(raw) }
                    sheet.animate().cancel()
                }
                MotionEvent.ACTION_MOVE -> {
                    tracker?.addMovement(raw)
                    val dy = maxOf(0f, e.rawY - downY)
                    sheet.translationY = dy
                    scrim.alpha = 1f - (dy / maxOf(1, sheet.height)).coerceIn(0f, 1f)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    tracker?.addMovement(raw)
                    tracker?.computeCurrentVelocity(1000)
                    val velocity = tracker?.yVelocity ?: 0f
                    tracker?.recycle()
                    tracker = null
                    if (sheet.translationY > sheet.height * 0.25f || velocity > a.dpf(1000f)) {
                        dismiss()
                    } else {
                        sheet.animate().translationY(0f).setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.enter).start()
                        scrim.animate().alpha(1f).setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.standard).start()
                    }
                }
            }
            raw.recycle()
            return true
        }
    }
}

/** A label on the left, a value on the right (mono when it is a number, time or host). */
private class KeyValue(a: MainActivity, key: String, mono: Boolean) {
    val view: LinearLayout = a.row()
    val value: TextView = a.text("", if (mono) Tokens.Type.MONO else Tokens.Type.BODY_SM, SC.TEXT).apply {
        gravity = Gravity.END
        maxLines = 2
    }

    init {
        view.minimumHeight = a.dp(44)
        view.setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10))
        view.addView(a.text(key, Tokens.Type.BODY_SM, SC.TEXT_SECONDARY), lp(WRAP, WRAP))
        view.addView(value, lp(0, WRAP, 1f).margins(start = a.dp(16)))
    }
}

/* ---------- Service detail ---------- */

/**
 * One service in full: its status and what it means, when it was checked and from where, its
 * alerts, and the provider's status page. Opened from any card, search, or a notification.
 */
class ServiceSheet(a: MainActivity, val service: ServiceInfo) : BottomSheet(a, service.name) {
    private val statusGlyph = a.icon(R.drawable.lucide_circle_dashed, Tokens.Size.ICON_SM, SC.UNKNOWN)
    private val statusLabel = a.text("", Tokens.Type.TITLE, SC.UNKNOWN)
    private val hint = a.text("", Tokens.Type.BODY_SM, SC.TEXT_SECONDARY)
    private val checked = KeyValue(a, "Last checked", mono = true)
    /** "Operational → Degraded · 12m ago", under the hint, when the status changed in the last day. */
    private val changeLine = a.text("", Tokens.Type.CAPTION, SC.TEXT_SECONDARY)
    private val details = Group(a)
    private val alertRow = SettingRow(a, "Alerts", null)
    private val alertSwitch = ToggleSwitch(a)
    private val alertAction = a.button("Turn on", ButtonStyle.SECONDARY)
    private val time: DateFormat = DateFormat.getTimeInstance(DateFormat.MEDIUM)

    init {
        setHeader { title ->
            val head = a.row()
            head.addView(a.logoTile(service.name, 40, 22))
            val names = a.column()
            names.addView(title)
            names.addView(a.text(service.category, Tokens.Type.CAPTION, SC.TEXT_SECONDARY), lp().margins(top = a.dp(2)))
            head.addView(names, lp(0, WRAP, 1f).margins(start = a.dp(12)))
            head
        }

        // Status
        val statusCard = a.column()
        statusCard.background = a.surface(Tokens.Radius.LG, SC.BG)
        statusCard.setPadding(a.dp(12), a.dp(12), a.dp(12), a.dp(12))
        statusCard.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        val top = a.row()
        top.addView(statusGlyph)
        top.addView(statusLabel, lp(0, WRAP, 1f).margins(start = a.dp(8)))
        statusCard.addView(top, lp())
        statusCard.addView(hint, lp().margins(top = a.dp(6)))
        statusCard.addView(changeLine, lp().margins(top = a.dp(8)))
        body.addView(statusCard, lp().margins(top = a.dp(8)))

        // Details
        body.addView(a.groupLabel("Details"))
        details.add(checked.view)
        details.add(KeyValue(a, "Status page", mono = true).apply { value.text = service.host() }.view)
        details.add(KeyValue(a, "Source", mono = true).apply { value.text = service.apiType }.view)
        body.addView(details.view, lp())

        // Alerts
        body.addView(a.groupLabel("Alerts"))
        val alerts = Group(a)
        alertRow.setEnd(a.row().apply {
            addView(alertSwitch)
            addView(alertAction)
        })
        alertRow.view.setOnClickListener {
            val s = a.settings
            when {
                !s.enabled -> a.selectTab(AppShell.TAB_SETTINGS).also { dismiss() }
                else -> {
                    Haptics.toggle(it, s.isMuted(service.name))
                    a.toggleMuted(service.name)
                }
            }
        }
        accessibleAs(alertRow.view, Switch::class.java.name) { a.settings.enabled && !a.settings.isMuted(service.name) }
        alerts.add(alertRow.view)
        body.addView(alerts.view, lp())

        // Footer: the provider's own page.
        footer.visibility = View.VISIBLE
        footer.addView(a.button("Open status page", ButtonStyle.PRIMARY, R.drawable.lucide_arrow_up_right, trailingIcon = true).apply {
            contentDescription = "Open status page for ${service.name}, ${service.host()}"
            setOnClickListener { a.openExternal(service.url) }
        }, lp(0, WRAP, 1f))
    }

    override fun update() {
        val snap = a.snapshot
        val status = snap?.services?.get(service.name)
        val failed = a.error != null && snap == null
        val known = status ?: if (failed) Status.FETCH_FAILED else null
        statusGlyph.setImageSafely(glyphRes(known))
        val tone = SC.status(known)
        statusGlyph.imageTintList = csl(tone)
        statusLabel.setTextColor(if (known == null) SC.TEXT_SECONDARY else tone)
        statusLabel.text = if (known == null) "Checking…" else Status.longLabel(known)
        hint.text = when {
            status != null -> StatusMeta.hint(status)
            failed -> "Statuses couldn't be loaded. Open the status page to check it directly."
            else -> "Waiting for the first check."
        }

        val s = a.settings
        val blocked = a.device.permission != MainActivity.PERMISSION_GRANTED
        when {
            !s.enabled -> {
                alertRow.setSubtitle("Notifications are off for the app.")
                alertSwitch.visibility = View.GONE
                alertAction.visibility = View.VISIBLE
                alertAction.text = "Settings"
                alertAction.setOnClickListener {
                    dismiss()
                    a.selectTab(AppShell.TAB_SETTINGS)
                }
            }
            else -> {
                val following = !s.isMuted(service.name)
                alertRow.setSubtitle(when {
                    !following -> "Off for ${service.name}."
                    blocked -> "On, but Android is blocking notifications."
                    else -> "You'll get an alert if ${service.name} has a problem."
                })
                alertSwitch.visibility = View.VISIBLE
                alertAction.visibility = View.GONE
                alertSwitch.setChecked(following, isShowing)
            }
        }
        tick(System.currentTimeMillis())
    }

    override fun tick(now: Long) {
        val snap = a.snapshot
        val status = snap?.services?.get(service.name)
        val c = snap?.changes?.get(service.name)
        checked.value.setTextIfChanged(snap?.checkedAt?.let { "${time.format(Date(it))} · ${StatusMeta.relativeTime(it, now)}" } ?: "Not yet")
        if (c != null && status != null) {
            changeLine.visibility = View.VISIBLE
            changeLine.setTextIfChanged(transition(c.from, status, StatusMeta.relativeTime(c.at, now)))
        } else {
            changeLine.visibility = View.GONE
        }
    }

    /** "Operational → Degraded · 12m ago", each status in its colour. */
    private fun transition(from: String, to: String, ago: String): CharSequence {
        val sb = SpannableStringBuilder()
        sb.append(StatusMeta.compactLabel(from), ForegroundColorSpan(SC.status(from)), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.append(" → ")
        sb.append(StatusMeta.compactLabel(to), ForegroundColorSpan(SC.status(to)), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.append(" · $ago")
        return sb
    }
}

/* ---------- Filters ---------- */

/**
 * Status, category and sort for one list. Changes apply at once, so the list behind updates
 * while the sheet is open; "Show N services" closes it.
 */
class FilterSheet(
    a: MainActivity,
    private val state: ServiceFilter.State,
    private val onChange: () -> Unit,
) : BottomSheet(a, "Filters") {
    private val scopeRows = LinkedHashMap<ServiceFilter.Scope, Triple<SettingRow, RadioDot, TextView>>()
    private val categoryRows = LinkedHashMap<String?, Triple<SettingRow, RadioDot, TextView>>()
    private val sort = Segmented(a, ServiceFilter.Sort.values().map { it.label }) { i ->
        state.sort = ServiceFilter.Sort.values()[i]
        changed()
    }
    private val show = a.button("", ButtonStyle.PRIMARY)

    init {
        body.addView(a.groupLabel("Status").apply { setPadding(paddingLeft, a.dp(8), paddingRight, paddingBottom) })
        val scopes = Group(a)
        for (scope in ServiceFilter.Scope.values()) {
            val row = radioRow(scope.label, if (scope == ServiceFilter.Scope.ALL) null else statusFor(scope)) {
                state.scope = scope
                changed()
            }
            scopeRows[scope] = row
            scopes.add(row.first.view)
        }
        body.addView(scopes.view, lp())

        body.addView(a.groupLabel("Category"))
        val categories = Group(a)
        val all = listOf<String?>(null) + ServiceFilter.chipCategories(a.services)
        for (cat in all) {
            val row = radioRow(cat ?: "All categories", null) {
                state.category = cat
                changed()
            }
            row.third.text = (if (cat == null) a.services.size else a.services.count { it.category == cat }).toString()
            categoryRows[cat] = row
            categories.add(row.first.view)
        }
        body.addView(categories.view, lp())

        body.addView(a.groupLabel("Sort by"))
        body.addView(sort.view, lp())

        footer.visibility = View.VISIBLE
        footer.addView(a.button("Reset", ButtonStyle.SECONDARY).apply {
            setOnClickListener {
                val query = state.query
                state.reset()
                state.query = query // search belongs to the field, not the sheet
                Haptics.tick(it)
                changed()
            }
        }, lp(WRAP, WRAP))
        show.setOnClickListener { dismiss() }
        footer.addView(show, lp(0, WRAP, 1f).margins(start = a.dp(8)))
    }

    private fun statusFor(scope: ServiceFilter.Scope): String? = when (scope) {
        ServiceFilter.Scope.ISSUES -> null
        ServiceFilter.Scope.OUTAGE -> Status.OUTAGE
        ServiceFilter.Scope.DEGRADED -> Status.DEGRADED
        ServiceFilter.Scope.MAINTENANCE -> Status.MAINTENANCE
        ServiceFilter.Scope.OPERATIONAL -> Status.OPERATIONAL
        ServiceFilter.Scope.NO_DATA -> Status.FETCH_FAILED
        ServiceFilter.Scope.ALL -> null
    }

    private fun radioRow(label: String, status: String?, onTap: () -> Unit): Triple<SettingRow, RadioDot, TextView> {
        val dot = RadioDot(a)
        val row = SettingRow(a, label, null, dot)
        row.view.minimumHeight = a.dp(48)
        row.view.setPadding(a.dp(14), a.dp(8), a.dp(14), a.dp(8))
        if (status != null) {
            val pip = StatusDot(a)
            pip.setStatus(status)
            (row.title.parent as? LinearLayout)?.let { texts ->
                val line = a.row()
                texts.removeView(row.title)
                line.addView(row.title, lp(WRAP, WRAP))
                line.addView(pip, LinearLayout.LayoutParams(a.dp(6), a.dp(6)).margins(start = a.dp(8)))
                texts.addView(line, 0)
            }
        }
        val count = a.text("", Tokens.Type.MONO_SM, SC.TEXT_MUTED)
        row.setEnd(count)
        row.view.setOnClickListener {
            Haptics.tick(it)
            onTap()
        }
        accessibleAs(row.view, android.widget.RadioButton::class.java.name) { dot.checked }
        return Triple(row, dot, count)
    }

    private fun changed() {
        onChange()
        update()
    }

    override fun update() {
        val statuses = a.snapshot?.services
        for ((scope, row) in scopeRows) {
            row.second.checked = state.scope == scope
            row.third.setTextIfChanged(if (statuses == null && scope != ServiceFilter.Scope.ALL) "–"
                    else ServiceFilter.count(scope, a.services, statuses).toString())
        }
        for ((cat, row) in categoryRows) row.second.checked = state.category == cat
        sort.select(state.sort.ordinal)
        val n = ServiceFilter.apply(a.services, statuses, state).size
        show.text = if (n == 1) "Show 1 service" else "Show $n services"
    }
}

/* ---------- Activity (the bell) ---------- */

/** What changed in the last day, most recent first, and whether alerts can reach this phone. */
class ActivitySheet(a: MainActivity) : BottomSheet(a, "Activity") {
    private val alertsRow = SettingRow(a, "", null, a.icon(R.drawable.lucide_bell, Tokens.Size.ICON, SC.TEXT_SECONDARY))
    private val list = Group(a)
    private val empty = EmptyState(a)
    private val rows = LinkedHashMap<String, Pair<View, TextView>>()
    private var key = ""

    init {
        val alerts = Group(a)
        alertsRow.setEnd(a.icon(R.drawable.lucide_chevron_right, Tokens.Size.ICON_SM, SC.TEXT_MUTED))
        alertsRow.view.setOnClickListener {
            dismiss()
            a.selectTab(AppShell.TAB_SETTINGS)
        }
        accessibleAsButton(alertsRow.view)
        alerts.add(alertsRow.view)
        body.addView(alerts.view, lp().margins(top = a.dp(4)))
        body.addView(a.groupLabel("Status changes · last 24 hours"))
        body.addView(list.view, lp())
        body.addView(empty.view, lp())
    }

    override fun update() {
        val s = a.settings
        val granted = a.device.permission == MainActivity.PERMISSION_GRANTED
        val followed = a.services.count { !s.isMuted(it.name) }
        val (title, sub) = when {
            !s.enabled -> "Alerts are off" to "No background checks run. Turn alerts on in Settings."
            !granted -> "Notifications are blocked" to "Android won't show alerts until you allow them."
            else -> "Alerts on" to "$followed of ${a.services.size} services followed, checked every ${
                if (s.intervalMinutes == 60) "hour" else "${s.intervalMinutes} minutes"} in the background."
        }
        alertsRow.title.text = title
        alertsRow.setSubtitle(sub)

        val snap = a.snapshot
        val changes = ServiceFilter.recentChanges(a.services, snap?.changes ?: emptyMap())
        val nextKey = changes.joinToString("|") { "${it.first.name}:${it.second.at}:${snap?.services?.get(it.first.name)}" }
        if (nextKey != key) {
            key = nextKey
            rows.clear()
            list.setRows(changes.map { (service, change) -> changeRow(service, change, snap?.services?.get(service.name)) })
        }
        if (changes.isEmpty()) {
            list.view.visibility = View.GONE
            empty.show(R.drawable.lucide_clock, SC.TEXT_SECONDARY, "No changes",
                    if (snap == null) "Waiting for the first check." else "Every service has kept its status for the last 24 hours.")
        } else {
            list.view.visibility = View.VISIBLE
            empty.hide()
        }
        tick(System.currentTimeMillis())
    }

    private fun changeRow(service: ServiceInfo, change: AlertRules.Change, now: String?): View {
        val row = a.row()
        row.minimumHeight = a.dp(56)
        row.setPadding(a.dp(12), a.dp(8), a.dp(14), a.dp(8))
        a.pressable(row, 0f)
        row.addView(a.logoTile(service.name, 32, 18))
        val texts = a.column()
        texts.addView(a.text(service.name, Tokens.Type.TITLE, SC.TEXT).singleLine())
        val sb = SpannableStringBuilder()
        sb.append(StatusMeta.compactLabel(change.from), ForegroundColorSpan(SC.status(change.from)), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.append(" → ")
        sb.append(StatusMeta.compactLabel(now), ForegroundColorSpan(SC.status(now)), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        texts.addView(a.text(sb, Tokens.Type.CAPTION, SC.TEXT_SECONDARY).singleLine(), lp().margins(top = a.dp(2)))
        row.addView(texts, lp(0, WRAP, 1f).margins(start = a.dp(12)))
        val ago = a.text("", Tokens.Type.MONO_SM, SC.TEXT_MUTED)
        row.addView(ago, lp(WRAP, WRAP).margins(start = a.dp(8)))
        row.setOnClickListener { a.openService(service.name) }
        accessibleAsButton(row)
        rows[service.name] = row to ago
        ago.tag = change.at
        row.contentDescription = "${service.name}, was ${Status.longLabel(change.from)}, now ${Status.longLabel(now)}"
        return row
    }

    override fun tick(now: Long) {
        for ((_, pair) in rows) {
            val at = pair.second.tag as? Long ?: continue
            pair.second.setTextIfChanged(StatusMeta.relativeTime(at, now))
        }
    }
}
