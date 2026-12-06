package com.outagemap.app

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.json.JSONException
import org.json.JSONObject

/**
 * Decides which statuses deserve a notification. No Android code, so
 * it is unit tested on the JVM (android/test/kotlin/.../AppTests.kt).
 *
 * The rules follow what the user has actually been told (State.notified),
 * not just what changed between two checks:
 *  - A followed service in an alerting status that the user hasn't been told
 *    about gets an alert. That covers a problem that started while the phone was
 *    offline, one that was already ongoing at the first check, and one first seen
 *    while notifications were blocked or the service was unfollowed.
 *  - One alert per incident: after that, only getting worse alerts again.
 *    Easing off quietly updates the existing notification.
 *  - Leaving an alerting status posts a recovery (if wanted) or clears the alert.
 *    So does unfollowing the service or switching alerts off.
 *  - A status page that didn't answer leaves the last known status in place,
 *    so a flaky page can never raise an alert or re-raise one when it comes back.
 *  - When Android won't show notifications, nothing counts as told, so the
 *    alert goes out on the first check after notifications are allowed.
 */
object AlertRules {
    const val PROBLEM = "problem"
    const val ESCALATED = "escalated"
    const val EASED = "eased"
    const val RECOVERED = "recovered"
    const val CLEARED = "cleared"

    /** Changes stay visible in the app ("Was operational 2h ago") for a day. */
    const val CHANGE_RETENTION_MS = 24L * 60 * 60 * 1000

    class Alert(
        val service: String,
        val kind: String,
        val status: String,
        val previous: String,
        /** When the service started having problems, or 0 if unknown. */
        val downSince: Long,
    ) {
        override fun toString() = "$service:$kind:$previous->$status"
    }

    class Change(val from: String, val at: Long)

    /** Everything the phone remembers between checks. */
    class State {
        /** Last known status per service; never fetch_failed. */
        val baseline = LinkedHashMap<String, String>()
        /** Most recent change per service, for the "Was ... ago" notes in the app. */
        val changes = LinkedHashMap<String, Change>()
        /** When each currently troubled service started having problems, if a check saw it start. */
        val downSince = LinkedHashMap<String, Long>()
        /** The status each service's alert last told the user about; absent when there is nothing to report. */
        val notified = LinkedHashMap<String, String>()

        fun toJson(): String {
            val baseline = JSONObject()
            for ((k, v) in this.baseline) baseline.put(k, v)
            val down = JSONObject()
            for ((k, v) in this.downSince) down.put(k, v)
            val notified = JSONObject()
            for ((k, v) in this.notified) notified.put(k, v)
            return JSONObject().put("baseline", baseline).put("changes", changesJson()).put("downSince", down)
                    .put("notified", notified).toString()
        }

        /** { name: { from, at } }, the shape of StatusPayload.changes in the web app. */
        fun changesJson(): JSONObject {
            val changes = JSONObject()
            for ((k, c) in this.changes) changes.put(k, JSONObject().put("from", c.from).put("at", c.at))
            return changes
        }

        companion object {
            fun fromJson(json: String?): State {
                val s = State()
                if (json.isNullOrEmpty()) return s
                try {
                    val o = JSONObject(json)
                    o.optJSONObject("baseline")?.let { baseline ->
                        for (k in baseline.keys()) {
                            val v = baseline.opt(k)
                            if (v is String && Status.isKnown(v)) s.baseline[k] = v
                        }
                    }
                    o.optJSONObject("changes")?.let { changes ->
                        for (k in changes.keys()) {
                            val c = changes.optJSONObject(k) ?: continue
                            val from = c.opt("from")
                            val at = c.opt("at")
                            if (from is String && at is Number) s.changes[k] = Change(from, at.toLong())
                        }
                    }
                    o.optJSONObject("downSince")?.let { down ->
                        for (k in down.keys()) {
                            val v = down.opt(k)
                            if (v is Number) s.downSince[k] = v.toLong()
                        }
                    }
                    // Missing in state saved by 2.0.x: services that are down then alert once after the update.
                    o.optJSONObject("notified")?.let { notified ->
                        for (k in notified.keys()) {
                            val v = notified.opt(k)
                            if (v is String && Status.isKnown(v)) s.notified[k] = v
                        }
                    }
                } catch (e: JSONException) {
                    return State()
                }
                return s
            }
        }
    }

    /**
     * Folds one round of fresh statuses into the state and returns the alerts to deliver.
     * @param order service names in display order, which is also the order of the alerts
     * @param canNotify whether Android will show notifications right now (permission and app setting)
     */
    fun apply(state: State, order: List<String>, fresh: Map<String, String>, settings: NotifySettings, now: Long,
              canNotify: Boolean = true): List<Alert> {
        val alerts = ArrayList<Alert>()

        for (name in order) {
            val next = fresh[name]?.takeIf { Status.isKnown(it) } ?: continue // no data: keep the last known status

            val prev = state.baseline[name]
            state.baseline[name] = next
            if (prev != null && prev != next) {
                state.changes[name] = Change(prev, now)
                if (Status.isProblem(next) && !Status.isProblem(prev)) state.downSince[name] = now
            }
            val downSince = state.downSince[name] ?: 0L
            if (!Status.isProblem(next)) state.downSince.remove(name)

            val told = state.notified[name]
            val following = settings.enabled && !settings.isMuted(name)

            if (following && settings.alertsFor(next)) {
                if (!canNotify) continue // not told yet: the first check that can notify will
                val kind = when {
                    told == null -> PROBLEM
                    Status.level(next) > Status.level(told) -> ESCALATED
                    next != told -> EASED
                    else -> continue // already told
                }
                alerts.add(Alert(name, kind, next, told ?: prev ?: next, downSince))
                state.notified[name] = next
            } else if (told != null) {
                state.notified.remove(name)
                val recovered = following && canNotify && next == Status.OPERATIONAL && settings.recovery
                alerts.add(Alert(name, if (recovered) RECOVERED else CLEARED, next, told, downSince))
            }
        }

        // Forget services that left the catalog and changes older than a day.
        val keep = order.toHashSet()
        state.baseline.keys.retainAll(keep)
        state.downSince.keys.retainAll(keep)
        state.notified.keys.retainAll(keep)
        val it = state.changes.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.key !in keep || now - e.value.at > CHANGE_RETENTION_MS) it.remove()
        }
        return alerts
    }

    /** The stored snapshot of the last check: { services, lastUpdated, changes } (see Snapshot). */
    fun snapshotJson(fresh: Map<String, String>, now: Long, state: State): String {
        val services = JSONObject()
        for ((k, v) in fresh) services.put(k, v)
        return JSONObject()
                .put("services", services)
                .put("lastUpdated", isoTime(now))
                .put("changes", state.changesJson())
                .toString()
    }

    /** Date.prototype.toISOString(): 2026-10-04T12:00:00.000Z */
    fun isoTime(ms: Long): String {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f.format(Date(ms))
    }
}
