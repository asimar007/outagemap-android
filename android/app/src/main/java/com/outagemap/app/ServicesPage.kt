package com.outagemap.app

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

private typealias SvC = Tokens.Color

/**
 * Every service, grouped by category, each group with its own summary ("2 of 9 affected").
 * Search, a status filter and the filter sheet narrow it; each row opens the service's details.
 */
class ServicesPage(private val a: MainActivity) : Page {
    override val frame = PageFrame(a, pullable = true)
    private val services = a.services
    val state = ServiceFilter.State()
    private val count = a.text("", Tokens.Type.MONO_SM, SvC.TEXT_MUTED)
    val search = SearchField(a, "Search services...")
    /** The segments, and the scope each stands for. */
    private val scopes = listOf(ServiceFilter.Scope.ALL, ServiceFilter.Scope.ISSUES, ServiceFilter.Scope.OPERATIONAL, ServiceFilter.Scope.NO_DATA)
    private val segmented = Segmented(a, listOf("All", "Issues", "Operational", "No data")) { i ->
        state.scope = scopes[i]
        renderGroups()
    }
    private val groupsBox = a.column()
    private val groups = LinkedHashMap<String, Section>()
    private val rows = LinkedHashMap<String, ServiceRow>()
    private val empty = EmptyState(a)

    private inner class Section(val category: String) {
        val view: LinearLayout = a.column()
        val summary: TextView = a.text("", Tokens.Type.MONO_SM, SvC.TEXT_MUTED)
        val group = Group(a)
        var key = ""

        init {
            val head = a.row()
            head.minimumHeight = a.dp(36)
            head.setPadding(a.dp(4), 0, a.dp(4), 0)
            head.addView(a.text(category.uppercase(), Tokens.Type.MICRO, SvC.TEXT_SECONDARY).apply {
                letterSpacing = 0.06f
                heading()
            }, lp(0, WRAP, 1f))
            head.addView(summary)
            view.addView(head, lp())
            view.addView(group.view, lp())
        }
    }

    init {
        val col = frame.column
        val title = a.row()
        title.minimumHeight = a.dp(Tokens.Size.TOUCH)
        title.addView(a.text("Services", Tokens.Type.SHEET_TITLE, SvC.TEXT).heading())
        title.addView(count, lp(WRAP, WRAP).margins(start = a.dp(8)))
        col.addView(title, lp().margins(top = a.dp(Tokens.Space.SM)))

        search.onQuery = { q ->
            state.query = q
            renderGroups()
        }
        search.onFilter = { a.openFilters(state) { render() } }
        col.addView(search.view, lp().margins(top = a.dp(Tokens.Space.XS)))
        col.addView(segmented.view, lp().margins(top = a.dp(Tokens.Space.GAP)))

        for (s in services) {
            rows[s.name] = ServiceRow(a, s, card = false).apply {
                showCategory = false // the group already says it
                detail = s.host()
            }
        }
        for (category in ServiceFilter.chipCategories(services)) {
            val section = Section(category)
            groups[category] = section
            groupsBox.addView(section.view, lp().margins(top = a.dp(Tokens.Space.GAP)))
        }
        col.addView(groupsBox, lp().margins(top = a.dp(Tokens.Space.XS)))
        col.addView(empty.view, lp().margins(top = a.dp(Tokens.Space.GAP)))
        empty.hide()
        segmented.select(0)
    }

    /** "View all" on the overview: every service with a problem. */
    fun showIssues() {
        state.reset()
        state.scope = ServiceFilter.Scope.ISSUES
        search.setQuery("")
        render()
        frame.scroll.scrollTo(0, 0)
    }

    override fun render() {
        count.text = services.size.toString()
        search.setQuery(state.query)
        search.setFilterActive(state.category != null || state.sort != ServiceFilter.Sort.SEVERITY ||
                state.scope !in scopes)
        segmented.select(scopes.indexOf(state.scope))
        renderGroups()
    }

    private fun renderGroups() {
        val snap = a.snapshot
        val statuses = snap?.services
        val changes = snap?.changes ?: emptyMap()
        val failed = a.error != null && statuses == null
        val now = System.currentTimeMillis()
        val filtered = ServiceFilter.apply(services, statuses, state)
        val byCategory = filtered.groupBy { it.category }
        var any = false
        for ((category, section) in groups) {
            val members = byCategory[category].orEmpty()
            section.view.visibility = if (members.isEmpty()) View.GONE else View.VISIBLE
            if (members.isEmpty()) continue
            any = true
            val key = members.joinToString("|") { it.name }
            if (key != section.key) {
                section.key = key
                section.group.setRows(members.map { rows.getValue(it.name).view })
            }
            for (s in members) rows.getValue(s.name).bind(statuses?.get(s.name), changes[s.name], failed, now)
            val all = services.filter { it.category == category }
            val (label, status) = StatusMeta.groupSummary(all, statuses)
            section.summary.text = label
            section.summary.setTextColor(if (status != null) Tokens.Color.status(status) else SvC.TEXT_MUTED)
        }
        if (!any) {
            val q = state.query.trim()
            empty.show(R.drawable.lucide_search_x, SvC.TEXT_SECONDARY,
                    if (q.isNotEmpty()) "No services match “$q”" else "Nothing in this view",
                    if (state.scope == ServiceFilter.Scope.ISSUES && statuses != null) "No service is reporting a problem right now."
                    else "Try another name, or clear the filters.", "Clear filters") {
                state.reset()
                search.setQuery("")
                render()
            }
        } else {
            empty.hide()
        }
    }

    override fun tick(now: Long) {
        for (row in rows.values) if (row.view.isShown) row.tick(now)
    }

    override fun focusables(): List<View> = rows.values.map { it.view }.filter { it.isShown }
}
