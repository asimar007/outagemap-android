package com.outagemap.app

import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.json.JSONException
import org.json.JSONObject

/** One completed check as shown on screen: the JSON Monitor stores, parsed. */
class Snapshot(
    /** Status per service name, including fetch_failed. */
    val services: Map<String, String>,
    /** When the check ran, or null if unknown. */
    val checkedAt: Long?,
    /** Most recent change per service, for "Was operational 2h ago". */
    val changes: Map<String, AlertRules.Change>,
) {
    companion object {
        fun parse(json: String?): Snapshot? {
            if (json.isNullOrEmpty()) return null
            return try {
                val o = JSONObject(json)
                val services = LinkedHashMap<String, String>()
                o.optJSONObject("services")?.let { s ->
                    for (k in s.keys()) (s.opt(k) as? String)?.let { services[k] = it }
                }
                val changes = LinkedHashMap<String, AlertRules.Change>()
                o.optJSONObject("changes")?.let { c ->
                    for (k in c.keys()) {
                        val e = c.optJSONObject(k) ?: continue
                        val from = e.opt("from")
                        val at = e.opt("at")
                        if (from is String && at is Number) changes[k] = AlertRules.Change(from, at.toLong())
                    }
                }
                Snapshot(services, parseIso(o.optString("lastUpdated", "")), changes)
            } catch (e: JSONException) {
                null
            }
        }

        /** Date.parse() for toISOString() output. An epoch of 0 means "never checked", as in the web app. */
        fun parseIso(s: String): Long? {
            if (s.isEmpty()) return null
            val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            f.timeZone = TimeZone.getTimeZone("UTC")
            return try {
                f.parse(s)?.time?.takeIf { it > 0 }
            } catch (e: ParseException) {
                null
            }
        }
    }
}
