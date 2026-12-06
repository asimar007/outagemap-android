package com.outagemap.app

import java.util.Locale

/**
 * The screen's wording and verdicts: web/lib/status-meta.ts plus the logic in
 * banner.tsx, dashboard.tsx and command-palette.tsx. No Android code, so it is unit tested.
 */
object StatusMeta {
    fun hint(status: String): String = when (status) {
        Status.OPERATIONAL -> "No active incidents reported."
        Status.DEGRADED -> "Some features are slow or partially failing."
        Status.OUTAGE -> "A major or critical incident is ongoing."
        Status.MAINTENANCE -> "Scheduled maintenance is in progress."
        else -> "The status page didn't respond to our last check. Open it to see the provider's own report."
    }

    /** relativeTime() in hooks/use-now.ts. */
    fun relativeTime(then: Long, now: Long): String {
        val s = maxOf(0L, Math.round((now - then) / 1000.0))
        if (s < 5) return "just now"
        if (s < 60) return "${s}s ago"
        val m = Math.round(s / 60.0)
        if (m < 60) return "${m}m ago"
        val h = Math.round(m / 60.0)
        if (h < 24) return "${h}h ago"
        return "${Math.round(h / 24.0)}d ago"
    }

    /** groupByStatus() in banner.tsx: services in display order, bucketed by status. */
    fun byStatus(statuses: Map<String, String>, services: List<ServiceInfo>): Map<String, List<ServiceInfo>> {
        val by = linkedMapOf<String, MutableList<ServiceInfo>>(
            Status.OPERATIONAL to ArrayList(), Status.DEGRADED to ArrayList(), Status.OUTAGE to ArrayList(),
            Status.MAINTENANCE to ArrayList(), Status.FETCH_FAILED to ArrayList(),
        )
        for (s in services) (by[statuses[s.name]] ?: by.getValue(Status.FETCH_FAILED)).add(s)
        return by
    }

    /** The banner: [tone] is the status whose colour fills it (fetch_failed is the neutral fill). */
    class Banner(val tone: String, val title: String)

    fun banner(statuses: Map<String, String>?, services: List<ServiceInfo>, failed: Boolean): Banner {
        if (statuses == null) {
            return Banner(Status.FETCH_FAILED, if (failed) "Couldn't load statuses" else "Checking ${services.size} status pages")
        }
        val by = byStatus(statuses, services)
        val outage = by.getValue(Status.OUTAGE)
        val problems = outage + by.getValue(Status.DEGRADED)
        val maintenance = by.getValue(Status.MAINTENANCE)
        return when {
            problems.size == 1 -> if (outage.isNotEmpty()) {
                Banner(Status.OUTAGE, "Major outage at ${problems[0].name}")
            } else {
                Banner(Status.DEGRADED, "Degraded performance at ${problems[0].name}")
            }
            problems.size > 1 ->
                Banner(if (outage.isNotEmpty()) Status.OUTAGE else Status.DEGRADED, "${problems.size} services are reporting problems")
            maintenance.isNotEmpty() -> Banner(Status.MAINTENANCE,
                if (maintenance.size == 1) "${maintenance[0].name} is under maintenance" else "${maintenance.size} services are under maintenance")
            by.getValue(Status.OPERATIONAL).isEmpty() -> Banner(Status.FETCH_FAILED, "No status pages answered")
            by.getValue(Status.FETCH_FAILED).isNotEmpty() -> Banner(Status.OPERATIONAL, "All reporting services operational")
            else -> Banner(Status.OPERATIONAL, "All systems operational")
        }
    }

    /** The banner's "Checked 2m ago" line. */
    fun freshness(hasData: Boolean, failed: Boolean, checkedAt: Long?, now: Long): String = when {
        failed && !hasData -> "Retrying every minute"
        checkedAt != null -> "Checked ${relativeTime(checkedAt, now)}"
        failed -> "Last update failed"
        else -> ""
    }

    /** Worst first; "no data" last. The hero's bars and legend use this order. */
    private val SEVERITY = listOf(Status.OUTAGE, Status.DEGRADED, Status.MAINTENANCE, Status.OPERATIONAL, Status.FETCH_FAILED)

    /** How many services are in each status, worst first, leaving out statuses nobody is in. */
    fun counts(statuses: Map<String, String>, services: List<ServiceInfo>): List<Pair<String, Int>> {
        val by = byStatus(statuses, services)
        return SEVERITY.map { it to by.getValue(it).size }.filter { it.second > 0 }
    }

    /** One status per service, worst first: the hero's bars. A missing status counts as no data. */
    fun stripOrder(statuses: Map<String, String>, services: List<ServiceInfo>): List<String> {
        val by = byStatus(statuses, services)
        return SEVERITY.flatMap { st -> List(by.getValue(st).size) { st } }
    }

    /** The legend's word for a status: "operational", "degraded", "outage", "maintenance", "no data". */
    fun shortLabel(status: String?): String = when (status) {
        Status.OPERATIONAL -> "operational"
        Status.DEGRADED -> "degraded"
        Status.OUTAGE -> "outage"
        Status.MAINTENANCE -> "maintenance"
        else -> "no data"
    }

    /** The word under a grid card or in a badge: "Operational", "Degraded", "Outage", "Maintenance", "No data". */
    fun compactLabel(status: String?): String = when (status) {
        Status.OPERATIONAL -> "Operational"
        Status.DEGRADED -> "Degraded"
        Status.OUTAGE -> "Outage"
        Status.MAINTENANCE -> "Maintenance"
        else -> "No data"
    }

    /** The monitoring line under the app bar: its words, and the status whose colour its dot takes. */
    class Monitoring(val label: String, val tone: String)

    fun monitoring(hasData: Boolean, failed: Boolean, offline: Boolean): Monitoring = when {
        failed && offline -> Monitoring("Offline", Status.DEGRADED)
        failed -> Monitoring(if (hasData) "Refresh failed" else "Can't reach status pages", Status.DEGRADED)
        !hasData -> Monitoring("Connecting", Status.FETCH_FAILED)
        else -> Monitoring("Monitoring active", Status.OPERATIONAL)
    }

    /**
     * What a row adds after its status when it changed in the last day:
     * "started 12m ago", "recovered 5m ago", or "was degraded performance 3h ago". Null otherwise.
     */
    fun rowNote(status: String?, change: AlertRules.Change?, now: Long): String? {
        if (change == null || !Status.isKnown(status)) return null
        val ago = relativeTime(change.at, now)
        return when {
            status == Status.OPERATIONAL -> "recovered $ago"
            change.from == Status.OPERATIONAL -> "started $ago"
            else -> "was ${Status.longLabel(change.from).lowercase(Locale.ROOT)} $ago"
        }
    }

    /** Active issues, worst first: outages, then degraded, then maintenance. */
    fun activeIssues(statuses: Map<String, String>, services: List<ServiceInfo>): List<Pair<ServiceInfo, String>> {
        val by = byStatus(statuses, services)
        return listOf(Status.OUTAGE, Status.DEGRADED, Status.MAINTENANCE).flatMap { st -> by.getValue(st).map { it to st } }
    }

    /** " Was degraded performance 5m ago." after an active issue, or "". */
    fun wasNote(change: AlertRules.Change?, now: Long): String =
        if (change == null) "" else " Was ${Status.longLabel(change.from).lowercase(Locale.ROOT)} ${relativeTime(change.at, now)}."

    /** A category's summary: its worst status ("2 of 9 affected") or, when everything is fine, its size. */
    fun groupSummary(items: List<ServiceInfo>, statuses: Map<String, String>?): Pair<String, String?> {
        if (statuses != null) {
            for (status in listOf(Status.OUTAGE, Status.DEGRADED, Status.MAINTENANCE)) {
                val n = items.count { statuses[it.name] == status }
                if (n > 0) return "$n of ${items.size} affected" to status
            }
        }
        return items.size.toString() to null
    }

    /** The footer's refresh sentence. [background]: minutes between background checks, 0 when alerts are off. */
    fun footerNote(background: Int): String {
        val refresh = if (background == 0) {
            "and refresh every minute while the app is open."
        } else {
            val every = if (background == 60) "every hour" else "every $background minutes"
            "and refresh every minute while the app is open, and $every in the background for alerts."
        }
        return "Statuses are read from each provider's official status page $refresh " +
                "\u201cNo data\u201d means a status page didn't answer, not that the service is down."
    }

    /**
     * Search ranking, from command-palette.tsx: the first keyword is the visible
     * name; it outranks the rest, and prefixes outrank word-starts, which outrank
     * substrings. 0 means no match.
     */
    fun searchScore(search: String, keywords: List<String>): Double {
        val q = search.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return 1.0
        val lower = keywords.map { it.lowercase(Locale.ROOT) }
        val name = lower.firstOrNull() ?: ""
        val rest = lower.drop(1)
        val startsWord = { f: String -> f.split(WORD_BREAK).any { it.startsWith(q) } }

        if (name.startsWith(q)) return 1.0
        if (startsWord(name)) return 0.8
        if (rest.any { it.startsWith(q) || startsWord(it) }) return 0.5
        if (name.contains(q)) return 0.3
        return 0.0
    }

    private val WORD_BREAK = Regex("[\\s/&.-]+")
}
