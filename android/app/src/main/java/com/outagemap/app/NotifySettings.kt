package com.outagemap.app

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** What the user wants to hear about. Stored as the same JSON the previous (WebView) version wrote. */
class NotifySettings {
    var enabled = true
    /** Lowest status that alerts: "outage" (major outages only) or "degraded" (outages and degraded performance). */
    var minSeverity = SEVERITY_DEGRADED
    var maintenance = false
    var recovery = true
    var intervalMinutes = 15
    /** Unfollowed services. An exclusion list, so services added in an update are followed by default. */
    val muted: MutableSet<String> = LinkedHashSet()

    fun isMuted(service: String): Boolean = service in muted

    /** Whether a service in this status should alert. */
    fun alertsFor(status: String?): Boolean = when (status) {
        Status.OUTAGE -> true
        Status.DEGRADED -> minSeverity == SEVERITY_DEGRADED
        Status.MAINTENANCE -> maintenance
        else -> false
    }

    fun copy(): NotifySettings = fromJson(toJson())

    fun toJson(): String {
        val muted = JSONArray()
        for (name in this.muted) muted.put(name)
        return JSONObject()
                .put("enabled", enabled)
                .put("minSeverity", minSeverity)
                .put("maintenance", maintenance)
                .put("recovery", recovery)
                .put("intervalMinutes", intervalMinutes)
                .put("muted", muted)
                .toString()
    }

    companion object {
        const val SEVERITY_OUTAGE = "outage"
        const val SEVERITY_DEGRADED = "degraded"

        /** Lenient: anything missing or invalid falls back to the default. */
        fun fromJson(json: String?): NotifySettings {
            val s = NotifySettings()
            if (json.isNullOrEmpty()) return s
            try {
                val o = JSONObject(json)
                (o.opt("enabled") as? Boolean)?.let { s.enabled = it }
                (o.opt("maintenance") as? Boolean)?.let { s.maintenance = it }
                (o.opt("recovery") as? Boolean)?.let { s.recovery = it }
                val sev = o.opt("minSeverity")
                if (sev == SEVERITY_OUTAGE || sev == SEVERITY_DEGRADED) s.minSeverity = sev as String
                (o.opt("intervalMinutes") as? Number)?.toInt()?.let { if (it == 15 || it == 30 || it == 60) s.intervalMinutes = it }
                val muted = o.opt("muted")
                if (muted is JSONArray) {
                    for (i in 0 until muted.length()) (muted.opt(i) as? String)?.let { s.muted.add(it) }
                }
            } catch (e: JSONException) {
                return NotifySettings()
            }
            return s
        }
    }
}
