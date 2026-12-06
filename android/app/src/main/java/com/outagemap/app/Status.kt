package com.outagemap.app

/** Mirrors ServiceStatus and the labels in web/lib/status-meta.ts. */
object Status {
    const val OPERATIONAL = "operational"
    const val DEGRADED = "degraded"
    const val OUTAGE = "outage"
    const val MAINTENANCE = "maintenance"
    const val FETCH_FAILED = "fetch_failed"

    fun isKnown(s: String?): Boolean = s == OPERATIONAL || s == DEGRADED || s == OUTAGE || s == MAINTENANCE

    /** A problem is anything that breaks users: outages and degradations. */
    fun isProblem(s: String?): Boolean = s == OUTAGE || s == DEGRADED

    /** Severity used to decide whether a change got worse. */
    fun level(s: String?): Int = when (s) {
        OUTAGE -> 3
        DEGRADED -> 2
        MAINTENANCE -> 1
        else -> 0
    }

    /** Statuspage-style phrasing (STATUS_LONG). */
    fun longLabel(s: String?): String = when (s) {
        OPERATIONAL -> "Operational"
        DEGRADED -> "Degraded performance"
        OUTAGE -> "Major outage"
        MAINTENANCE -> "Under maintenance"
        else -> "No data"
    }
}
