package com.outagemap.app

import java.util.Locale

/**
 * What the screens show: filtering by search, category and status, and the order services
 * appear in. No Android code, so it is unit tested (android/test/kotlin/.../AppTests.kt).
 */
object ServiceFilter {
    /** Which statuses a list shows. ISSUES is everything that isn't fine: outages, degradations and maintenance. */
    enum class Scope(val label: String) {
        ALL("All statuses"),
        ISSUES("Issues"),
        OUTAGE("Major outage"),
        DEGRADED("Degraded"),
        MAINTENANCE("Maintenance"),
        OPERATIONAL("Operational"),
        NO_DATA("No data"),
    }

    enum class Sort(val label: String) { SEVERITY("Severity"), NAME("Name") }

    /** One list's filters. Mutable on purpose: the screens edit it in place and re-render. */
    class State(
        var query: String = "",
        var category: String? = null,
        var scope: Scope = Scope.ALL,
        var sort: Sort = Sort.SEVERITY,
    ) {
        /** True when nothing narrows the list. */
        val isDefault: Boolean
            get() = query.isBlank() && category == null && scope == Scope.ALL && sort == Sort.SEVERITY

        /** Filters other than search, for the dot on the filter button. */
        val hasSheetFilters: Boolean
            get() = category != null || scope != Scope.ALL || sort != Sort.SEVERITY

        fun reset() {
            query = ""
            category = null
            scope = Scope.ALL
            sort = Sort.SEVERITY
        }
    }

    /** The categories the chips offer first, in this order, under these short names. */
    private val PREFERRED = listOf(
        "Cloud" to "Cloud",
        "AI" to "AI",
        "Developer Tools" to "Dev Tools",
        "Databases" to "Database",
        "Communication" to "Communication",
        "CDN & DNS" to "CDN",
    )

    /** The chip's name for a category: "Developer Tools" reads "Dev Tools". */
    fun chipLabel(category: String): String = PREFERRED.firstOrNull { it.first == category }?.second ?: category

    /**
     * Categories for the chip row: the preferred ones that exist, then every other category in
     * first-appearance order, so no service is ever out of reach.
     */
    fun chipCategories(services: List<ServiceInfo>): List<String> {
        val present = LinkedHashSet<String>()
        for (s in services) present.add(s.category)
        val first = PREFERRED.map { it.first }.filter { it in present }
        return first + present.filter { it !in first }
    }

    /** Whether a service in [status] (null while loading) belongs in [scope]. */
    fun inScope(scope: Scope, status: String?): Boolean = when (scope) {
        Scope.ALL -> true
        Scope.ISSUES -> status == Status.OUTAGE || status == Status.DEGRADED || status == Status.MAINTENANCE
        Scope.OUTAGE -> status == Status.OUTAGE
        Scope.DEGRADED -> status == Status.DEGRADED
        Scope.MAINTENANCE -> status == Status.MAINTENANCE
        Scope.OPERATIONAL -> status == Status.OPERATIONAL
        Scope.NO_DATA -> status != null && !Status.isKnown(status)
    }

    /** The scope a metric card stands for, or null. */
    fun scopeFor(status: String): Scope? = when (status) {
        Status.OUTAGE -> Scope.OUTAGE
        Status.DEGRADED -> Scope.DEGRADED
        Status.MAINTENANCE -> Scope.MAINTENANCE
        Status.OPERATIONAL -> Scope.OPERATIONAL
        else -> null
    }

    /** How many services fall in [scope]; 0 while loading except for ALL. */
    fun count(scope: Scope, services: List<ServiceInfo>, statuses: Map<String, String>?): Int =
        if (statuses == null) (if (scope == Scope.ALL) services.size else 0)
        else services.count { inScope(scope, statuses[it.name] ?: Status.FETCH_FAILED) }

    /** Worst first; services with no data go last, after operational ones. */
    fun severityRank(status: String?): Int = when (status) {
        Status.OUTAGE -> 0
        Status.DEGRADED -> 1
        Status.MAINTENANCE -> 2
        Status.OPERATIONAL -> 3
        else -> 4
    }

    /**
     * The services [state] lets through, in display order. Search ranks first (StatusMeta.searchScore),
     * then the chosen sort; ties keep the catalog's order, so positions stay stable between checks.
     * While the first check runs ([statuses] null) only search and category apply.
     */
    fun apply(services: List<ServiceInfo>, statuses: Map<String, String>?, state: State): List<ServiceInfo> {
        val q = state.query.trim()
        val scored = ArrayList<Triple<ServiceInfo, Double, Int>>()
        services.forEachIndexed { i, s ->
            if (state.category != null && s.category != state.category) return@forEachIndexed
            val status = statuses?.let { it[s.name] ?: Status.FETCH_FAILED }
            if (statuses != null && !inScope(state.scope, status)) return@forEachIndexed
            if (statuses == null && state.scope != Scope.ALL) return@forEachIndexed
            val score = if (q.isEmpty()) 1.0 else StatusMeta.searchScore(q, listOf(s.name, s.category))
            if (score <= 0.0) return@forEachIndexed
            scored.add(Triple(s, score, i))
        }
        // One explicit comparator: relevance, then the chosen sort, then catalog order.
        val order = Comparator<Triple<ServiceInfo, Double, Int>> { x, y ->
            val byScore = y.second.compareTo(x.second)
            if (byScore != 0) return@Comparator byScore
            val bySort = when (state.sort) {
                Sort.SEVERITY -> severityRank(statuses?.get(x.first.name)).compareTo(severityRank(statuses?.get(y.first.name)))
                Sort.NAME -> x.first.name.lowercase(Locale.ROOT).compareTo(y.first.name.lowercase(Locale.ROOT))
            }
            if (bySort != 0) bySort else x.third.compareTo(y.third)
        }
        return scored.sortedWith(order).map { it.first }
    }

    /**
     * The services that changed status in the last day, most recent first, for the activity sheet.
     * Only services still in the catalog.
     */
    fun recentChanges(services: List<ServiceInfo>, changes: Map<String, AlertRules.Change>): List<Pair<ServiceInfo, AlertRules.Change>> =
        services.mapNotNull { s -> changes[s.name]?.let { s to it } }.sortedByDescending { it.second.at }
}
