package com.outagemap.app

import android.graphics.Color
import android.graphics.drawable.InsetDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.View
import java.text.DateFormat
import java.util.Date

private typealias OC = Tokens.Color

/**
 * The overview: four counts, search and category filters, the active incidents (worst first),
 * then every other service as a grid or a list.
 */
class OverviewPage(private val a: MainActivity) : Page {
    companion object {
        /** Incidents shown here before "View all" takes over. */
        const val INCIDENT_PREVIEW = 5
    }

    override val frame = PageFrame(a, pullable = true)
    private val services = a.services
    val state = ServiceFilter.State()

    /* Metrics */
    private val metrics = FlowGrid(a, a.dp(Tokens.Space.GAP))
    private val cards = listOf(
        MetricCard(a, Status.OPERATIONAL, "Operational", R.drawable.lucide_circle_check),
        MetricCard(a, Status.DEGRADED, "Degraded", R.drawable.lucide_triangle_alert),
        MetricCard(a, Status.OUTAGE, "Outages", R.drawable.lucide_circle_x),
        MetricCard(a, Status.MAINTENANCE, "Maintenance", R.drawable.lucide_wrench),
    )
    private val callout = Callout(a)

    /* Search and filters */
    val search = SearchField(a, "Search services...")
    private val chips = ChipRow(a, listOf<Pair<String?, String>>(null to "All") +
            ServiceFilter.chipCategories(services).map { it to ServiceFilter.chipLabel(it) }) { key ->
        state.category = key
        renderLists()
    }
    private val filterLine = a.row()
    private val filterText = a.text("", Tokens.Type.CAPTION, OC.TEXT_SECONDARY).singleLine()

    /* Active incidents */
    private val incidentsSection = a.column()
    private val incidentsHeader = SectionHeader(a, "Active incidents")
    private val viewAll = a.textAction("View all") { a.showAllIssues() }
    private val incidentsList = a.column()
    private val incidentRows = HashMap<String, ServiceRow>()
    private val incidentsSkeleton = a.column()
    private val incidentsClear = Callout(a)
    private val incidentsError = EmptyState(a)
    private var incidentsKey = ""

    /* Other services */
    private val othersSection = a.column()
    private val othersHeader = SectionHeader(a, "Other services")
    private val gridToggle = a.iconButton(R.drawable.lucide_layout_grid, OC.TEXT_MUTED, "Grid view", 16, 40)
    private val listToggle = a.iconButton(R.drawable.lucide_list, OC.TEXT_MUTED, "List view", 16, 40)
    private val grid = FlowGrid(a, a.dp(Tokens.Space.SM))
    private val tiles = LinkedHashMap<String, ServiceTile>()
    private val list = a.column()
    private val listRows = LinkedHashMap<String, ServiceRow>()
    private val othersEmpty = EmptyState(a)
    private var gridKey = ""
    private var listKey = ""
    private var gridMode = Store.viewMode(a) == Store.VIEW_GRID

    private val footer = a.text("", Tokens.Type.CAPTION, OC.TEXT_MUTED)
    private val time: DateFormat = DateFormat.getTimeInstance(DateFormat.SHORT)

    init {
        val col = frame.column
        // Metrics, 2 x 2 on phones.
        metrics.columns = 2
        for (card in cards) {
            metrics.addView(card.view)
            card.view.setOnClickListener {
                Haptics.tick(it)
                val scope = ServiceFilter.scopeFor(card.status)
                state.scope = if (state.scope == scope) ServiceFilter.Scope.ALL else (scope ?: ServiceFilter.Scope.ALL)
                render()
            }
        }
        col.addView(metrics, lp().margins(top = a.dp(Tokens.Space.SCREEN)))
        callout.message.movementMethod = LinkMovementMethod.getInstance()
        callout.message.highlightColor = Color.TRANSPARENT
        callout.hide()
        col.addView(callout.view, lp().margins(top = a.dp(Tokens.Space.GAP)))

        // Search, chips and the active-filter line.
        search.onQuery = { q ->
            state.query = q
            renderLists()
        }
        search.onFilter = { a.openFilters(state) { render() } }
        col.addView(search.view, lp().margins(top = a.dp(Tokens.Space.SECTION - 4)))
        col.addView(chips.view, lp().margins(top = a.dp(Tokens.Space.XS)))
        filterLine.addView(a.icon(R.drawable.lucide_sliders_horizontal, 14, OC.TEXT_MUTED))
        filterLine.addView(filterText, lp(0, WRAP, 1f).margins(start = a.dp(8)))
        filterLine.addView(a.textAction("Clear") {
            state.scope = ServiceFilter.Scope.ALL
            state.sort = ServiceFilter.Sort.SEVERITY
            render()
        })
        col.addView(filterLine, lp())

        // Active incidents.
        incidentsHeader.addAction(viewAll)
        incidentsSection.addView(incidentsHeader.view, lp())
        incidentsSection.addView(incidentsList, lp())
        repeat(3) { i -> incidentsSkeleton.addView(a.skeletonRow(), lp().margins(top = if (i > 0) a.dp(Tokens.Space.SM) else 0)) }
        incidentsSection.addView(incidentsSkeleton, lp())
        incidentsSection.addView(incidentsClear.view, lp())
        incidentsSection.addView(incidentsError.view, lp())
        col.addView(incidentsSection, lp().margins(top = a.dp(Tokens.Space.GAP)))

        // Other services: a grid or a list, with a toggle.
        gridToggle.setOnClickListener { setGridMode(true, animate = true) }
        listToggle.setOnClickListener { setGridMode(false, animate = true) }
        othersHeader.addAction(gridToggle)
        othersHeader.addAction(listToggle)
        othersSection.addView(othersHeader.view, lp())
        for (s in services) {
            tiles[s.name] = ServiceTile(a, s)
            listRows[s.name] = ServiceRow(a, s)
        }
        othersSection.addView(grid, lp())
        othersSection.addView(list, lp())
        othersSection.addView(othersEmpty.view, lp())
        col.addView(othersSection, lp().margins(top = a.dp(Tokens.Space.SECTION - 8)))

        footer.setPadding(a.dp(2), 0, a.dp(2), 0)
        col.addView(footer, lp().margins(top = a.dp(Tokens.Space.SECTION)))
        setGridMode(gridMode, animate = false)
    }

    /** Lines the chip row up with the column. */
    fun setSide(side: Int) = chips.setSidePadding(side)

    override fun layout(contentWidthPx: Int) {
        val gap = a.dp(Tokens.Space.SM)
        val cols = ((contentWidthPx + gap) / (a.dp(Tokens.Size.MIN_TILE) + gap)).coerceIn(3, 6)
        grid.columns = cols
        metrics.columns = if (contentWidthPx >= a.dp(560)) 4 else 2
    }

    private fun setGridMode(on: Boolean, animate: Boolean) {
        val changed = on != gridMode
        gridMode = on
        if (changed) Store.saveViewMode(a, if (on) Store.VIEW_GRID else Store.VIEW_LIST)
        for ((button, active) in listOf(gridToggle to on, listToggle to !on)) {
            button.imageTintList = csl(if (active) OC.TEXT else OC.TEXT_MUTED)
            val inset = a.dp(4)
            button.background = android.graphics.drawable.RippleDrawable(csl(OC.PRESSED),
                    if (active) InsetDrawable(rounded(OC.BORDER, a.dpf(Tokens.Radius.SM - 2)), inset) else null,
                    InsetDrawable(rounded(Color.WHITE, a.dpf(Tokens.Radius.SM - 2)), inset))
            button.isSelected = active
            accessibleAs(button, android.widget.RadioButton::class.java.name) { button.isSelected }
        }
        if (changed && animate) Haptics.tick(gridToggle)
        renderLists(animateMode = animate && changed)
    }

    /* ---------- Rendering ---------- */

    override fun render() {
        val snap = a.snapshot
        val statuses = snap?.services
        val failed = a.error != null
        val by = statuses?.let { StatusMeta.byStatus(it, services) }
        for (card in cards) {
            card.bind(by?.getValue(card.status)?.size, failed && statuses == null,
                    state.scope != ServiceFilter.Scope.ALL && state.scope == ServiceFilter.scopeFor(card.status))
        }
        renderCallout(statuses)
        search.setQuery(state.query)
        search.setFilterActive(state.scope != ServiceFilter.Scope.ALL || state.sort != ServiceFilter.Sort.SEVERITY)
        chips.select(state.category, scroll = false)
        renderLists()
        footer.text = StatusMeta.footerNote(if (a.settings.enabled) a.settings.intervalMinutes else 0)
    }

    /** Explains what the counts can't: a failed refresh, or status pages that didn't answer. */
    private fun renderCallout(statuses: Map<String, String>?) {
        val error = a.error
        if (statuses == null) {
            callout.hide() // the incidents section carries the error state
            return
        }
        if (error != null) {
            val at = a.snapshot?.checkedAt?.let { time.format(Date(it)) }
            val last = if (at != null) "Showing the last check, from $at." else "Showing the last check."
            if (a.offline) {
                callout.show(R.drawable.lucide_wifi_off, OC.DEGRADED, "You're offline",
                        "$last It refreshes on its own once you're back online.", "Retry") { a.refresh(force = true, userAsked = true) }
            } else {
                callout.show(R.drawable.lucide_triangle_alert, OC.DEGRADED, "Couldn't refresh",
                        "$last The check failed: $error.", "Retry") { a.refresh(force = true, userAsked = true) }
            }
            return
        }
        val silent = StatusMeta.byStatus(statuses, services).getValue(Status.FETCH_FAILED)
        if (silent.isEmpty() || silent.size == services.size) {
            callout.hide()
            return
        }
        val sb = SpannableStringBuilder()
        silent.forEachIndexed { i, s ->
            if (i > 0) sb.append(if (i == silent.size - 1) " and " else ", ")
            val start = sb.length
            sb.append(s.name)
            sb.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) = a.openService(s.name)
                override fun updateDrawState(ds: TextPaint) {
                    ds.color = OC.TEXT
                    ds.isUnderlineText = true
                }
            }, start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        sb.append(" didn't answer the last check, which isn't evidence of an outage.")
        val title = if (silent.size == 1) "No data from 1 status page" else "No data from ${silent.size} status pages"
        callout.show(R.drawable.lucide_circle_dashed, OC.UNKNOWN, title, sb)
    }

    private fun renderLists(animateMode: Boolean = false) {
        val snap = a.snapshot
        val statuses = snap?.services
        val changes = snap?.changes ?: emptyMap()
        val failed = a.error != null && statuses == null
        val loading = statuses == null && !failed
        val now = System.currentTimeMillis()

        val sheetFilters = state.scope != ServiceFilter.Scope.ALL || state.sort != ServiceFilter.Sort.SEVERITY
        filterLine.visibility = if (sheetFilters) View.VISIBLE else View.GONE
        if (sheetFilters) {
            val parts = ArrayList<String>()
            if (state.scope != ServiceFilter.Scope.ALL) parts.add("Status: ${state.scope.label}")
            if (state.sort != ServiceFilter.Sort.SEVERITY) parts.add("Sorted by ${state.sort.label.lowercase()}")
            filterText.text = parts.joinToString(" · ")
        }

        val showIssues = state.scope !in setOf(ServiceFilter.Scope.OPERATIONAL, ServiceFilter.Scope.NO_DATA)
        val showOthers = state.scope in setOf(ServiceFilter.Scope.ALL, ServiceFilter.Scope.OPERATIONAL, ServiceFilter.Scope.NO_DATA)
        incidentsSection.visibility = if (showIssues) View.VISIBLE else View.GONE
        othersSection.visibility = if (showOthers) View.VISIBLE else View.GONE

        val filtered = ServiceFilter.apply(services, statuses, state)
        val isIssue = { s: ServiceInfo -> ServiceFilter.inScope(ServiceFilter.Scope.ISSUES, statuses?.get(s.name)) }
        // Incidents always read worst first, whatever the sort: outages before degradations.
        val incidents = if (statuses == null) emptyList()
                else filtered.filter(isIssue).sortedBy { ServiceFilter.severityRank(statuses[it.name]) }
        val others = if (statuses == null) filtered else filtered.filterNot(isIssue)

        /* Active incidents */
        incidentsSkeleton.visibility = if (loading) View.VISIBLE else View.GONE
        incidentsHeader.setCount(if (statuses == null) null else incidents.size)
        viewAll.visibility = if (incidents.isNotEmpty()) View.VISIBLE else View.GONE
        viewAll.text = if (incidents.size > INCIDENT_PREVIEW) "View all ${incidents.size}" else "View all"
        if (failed) {
            incidentsError.show(if (a.offline) R.drawable.lucide_wifi_off else R.drawable.lucide_server_crash, OC.DEGRADED,
                    if (a.offline) "You're offline" else "Couldn't reach status pages",
                    "${a.error?.replaceFirstChar { it.uppercase() }}. Statuses appear as soon as a check gets through; every status page is still linked below.",
                    "Retry") { a.refresh(force = true, userAsked = true) }
        } else {
            incidentsError.hide()
        }
        val shown = incidents.take(INCIDENT_PREVIEW)
        val key = shown.joinToString("|") { it.name }
        if (key != incidentsKey) {
            incidentsKey = key
            incidentsList.removeAllViews()
            shown.forEachIndexed { i, s ->
                val row = incidentRows.getOrPut(s.name) { ServiceRow(a, s) }
                (row.view.parent as? android.view.ViewGroup)?.removeView(row.view)
                incidentsList.addView(row.view, lp().margins(top = if (i > 0) a.dp(Tokens.Space.SM) else 0))
            }
        }
        for (s in shown) incidentRows[s.name]?.bind(statuses?.get(s.name), changes[s.name], false, now)
        if (statuses != null && incidents.isEmpty()) {
            val anyIssue = services.any { isIssue(it) }
            if (!anyIssue) {
                incidentsClear.show(R.drawable.lucide_circle_check, OC.OPERATIONAL, "All systems operational",
                        "No active incidents across ${services.size} services.")
            } else {
                incidentsClear.show(R.drawable.lucide_circle_check, OC.TEXT_SECONDARY, "No incidents in this view",
                        "Other services are reporting problems. Clear the filters to see them.")
            }
        } else {
            incidentsClear.hide()
        }

        /* Other services */
        othersHeader.setCount(if (loading) null else others.size)
        val nothing = !loading && others.isEmpty()
        if (nothing) {
            val q = state.query.trim()
            othersEmpty.show(R.drawable.lucide_search_x, OC.TEXT_SECONDARY,
                    if (q.isNotEmpty()) "No services match “$q”" else "No services in this view",
                    "Try another name, or a category like Cloud.", "Clear filters") {
                state.reset()
                search.setQuery("")
                render()
            }
        } else {
            othersEmpty.hide()
        }
        // While the first check runs the cards are already there, with their status pulsing.
        val showGrid = gridMode && !nothing
        val showList = !gridMode && !nothing
        if (showGrid) {
            val k = others.joinToString("|") { it.name }
            if (k != gridKey) {
                gridKey = k
                grid.removeAllViews()
                for (s in others) grid.addView(tiles.getValue(s.name).view)
            }
            for (s in others) tiles.getValue(s.name).bind(statuses?.get(s.name), failed)
        }
        if (showList) {
            val k = others.joinToString("|") { it.name }
            if (k != listKey) {
                listKey = k
                list.removeAllViews()
                others.forEachIndexed { i, s ->
                    list.addView(listRows.getValue(s.name).view, lp().margins(top = if (i > 0) a.dp(Tokens.Space.SM) else 0))
                }
            }
            for (s in others) listRows.getValue(s.name).bind(statuses?.get(s.name), changes[s.name], failed, now)
        }
        if (animateMode && (showGrid || showList)) {
            if (showGrid) Motion.crossfade(list, grid, a.dpf(6f)) else Motion.crossfade(grid, list, a.dpf(6f))
        } else {
            for (v in listOf(grid, list)) {
                v.animate().cancel()
                v.alpha = 1f
                v.translationY = 0f
            }
            grid.visibility = if (showGrid) View.VISIBLE else View.GONE
            list.visibility = if (showList) View.VISIBLE else View.GONE
        }
    }

    override fun tick(now: Long) {
        for (row in incidentRows.values) if (row.view.isAttachedToWindow) row.tick(now)
        if (!gridMode) for (row in listRows.values) if (row.view.isAttachedToWindow) row.tick(now)
    }

    override fun focusables(): List<View> {
        val out = ArrayList<View>()
        for (i in 0 until incidentsList.childCount) out.add(incidentsList.getChildAt(i))
        val box = if (gridMode) grid else list
        for (i in 0 until box.childCount) out.add(box.getChildAt(i))
        return out
    }

}
