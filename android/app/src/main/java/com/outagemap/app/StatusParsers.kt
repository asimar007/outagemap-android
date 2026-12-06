package com.outagemap.app

import java.util.Locale
import java.util.regex.Pattern
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Line-for-line port of the parsers in web/lib/status-fetcher.ts.
 *
 * Each parser returns a status string or null when the body is not in the
 * expected shape. Where the TypeScript relies on JavaScript semantics
 * (truthiness, "key in object", typeof checks, String() coercion) the helpers
 * at the bottom reproduce them, so both apps reach the same verdict for the
 * same response. A parser throws where the TypeScript would throw a TypeError;
 * the caller treats that like a failed request, exactly as fetchServiceStatus does.
 */
object StatusParsers {
    /** Bodies of these types are passed to the parser as text, the rest as parsed JSON. */
    fun isTextType(type: String?): Boolean = type == "rss" || type == "railway_html" || type == "flashduty_html"

    fun acceptHeader(type: String?): String = when (type) {
        "rss" -> "application/xml, text/xml, */*"
        "railway_html", "flashduty_html" -> "text/html, */*"
        else -> "application/json"
    }

    /** Strict enough to match Response.json(): rejects HTML pages, bare words and trailing data. */
    fun parseJson(text: String): Any? {
        val t = if (text.startsWith("\uFEFF")) text.substring(1) else text
        var start = 0
        while (start < t.length && isJsonSpace(t[start])) start++
        if (start == t.length) throw JSONException("Empty body")
        val first = t[start]
        val literal = t.startsWith("true", start) || t.startsWith("false", start) || t.startsWith("null", start)
        if ("{[\"-0123456789".indexOf(first) < 0 && !literal) throw JSONException("Not JSON")
        val tokener = JSONTokener(t)
        val value = tokener.nextValue()
        if (tokener.nextClean() != '\u0000') throw JSONException("Trailing data after JSON")
        return value
    }

    private fun isJsonSpace(c: Char) = c == ' ' || c == '\t' || c == '\n' || c == '\r'

    fun parse(body: Any?, apiType: String?): String? = when (apiType) {
        // summary.json carries the same status.indicator as status.json
        null, "statuspage", "atlassian_summary" -> statuspage(body)
        "instatus" -> instatus(body)
        "railway_html" -> railwayHtml(body)
        "flashduty_html" -> flashdutyHtml(body)
        "google" -> googleIncidents(body)
        "rss" -> rss(body)
        "heroku" -> heroku(body)
        "statusio" -> statusIo(body)
        "slack" -> slack(body)
        "incidentio" -> incidentIo(body)
        "betterstack" -> betterStack(body)
        else -> statuspage(body)
    }

    /** Atlassian Statuspage: { status: { indicator: "none"|"minor"|"major"|"critical"|"maintenance" } } */
    fun statuspage(body: Any?): String? {
        if (body !is JSONObject || !body.has("status")) return null
        val s = body.opt("status") as? JSONObject ?: return null
        val indicator = s.opt("indicator") as? String ?: return null
        return when (lower(indicator)) {
            "none" -> Status.OPERATIONAL
            "minor" -> Status.DEGRADED
            "major", "critical" -> Status.OUTAGE
            "maintenance" -> Status.MAINTENANCE
            else -> Status.OPERATIONAL
        }
    }

    /** Instatus summary.json: { page: { status: "UP"|"HASISSUES"|"UNDERMAINTENANCE" } } */
    fun instatus(body: Any?): String? {
        if (body !is JSONObject || !body.has("page")) return null
        val page = body.opt("page") as? JSONObject ?: return null
        val status = page.opt("status") as? String ?: return null
        return when (status.uppercase(Locale.ROOT)) {
            "UP" -> Status.OPERATIONAL
            "HASISSUES" -> Status.DEGRADED
            "UNDERMAINTENANCE" -> Status.MAINTENANCE
            else -> Status.OPERATIONAL
        }
    }

    private val SEVERITY: Pattern = Pattern.compile("data-severity=\"([^\"]+)\"")

    /** Railway's custom HTML status page. */
    fun railwayHtml(body: Any?): String? {
        if (body !is String) return null
        val html = lower(body)
        val m = SEVERITY.matcher(html)
        while (m.find()) {
            val severity = m.group(1) ?: continue
            if (severity == "default") continue
            if (severity.contains("operational")) return Status.OPERATIONAL
            if (severity.contains("major") || severity.contains("critical") || severity.contains("outage")) return Status.OUTAGE
            if (severity.contains("degraded") || severity.contains("partial")) return Status.DEGRADED
            if (severity.contains("maintenance")) return Status.MAINTENANCE
        }

        val current = html.substring(0, minOf(12000, html.length))
        if (current.contains("fully operational") || current.contains(">operational<")) return Status.OPERATIONAL
        if (current.contains("major outage") || current.contains("critical outage") || current.contains("service disruption")) {
            return Status.OUTAGE
        }
        if (current.contains("partial outage") || current.contains("degraded performance") || current.contains("service degradation")) {
            return Status.DEGRADED
        }
        if (current.contains("maintenance")) return Status.MAINTENANCE
        return null
    }

    /** Flashduty pages (DeepSeek) render component and incident data into the HTML. */
    fun flashdutyHtml(body: Any?): String? {
        if (body !is String) return null
        val html = lower(body)
        if (html.contains("everything is running smoothly") || html.contains("all systems are operating as expected")) {
            return Status.OPERATIONAL
        }
        if (html.contains("\"status\":\"full_outage\"") || html.contains("\"status\":\"major_outage\"")) return Status.OUTAGE
        if (html.contains("\"status\":\"partial_outage\"") || html.contains("\"status\":\"degraded\"")) return Status.DEGRADED
        if (html.contains("\"status\":\"under_maintenance\"")) return Status.MAINTENANCE
        if (html.contains("\"status\":\"operational\"")) return Status.OPERATIONAL
        return null
    }

    /** Google Cloud / Firebase incidents.json: an array of incidents. */
    fun googleIncidents(body: Any?): String? {
        if (body !is JSONArray) return null
        for (i in 0 until body.length()) {
            val inc = body.opt(i) as? JSONObject ?: continue
            val update = inc.opt("most_recent_update")
            val impact = inc.opt("status_impact")
            val status = (update as? JSONObject)?.opt("status")
            if (truthy(status) && status != "AVAILABLE") {
                return if (impact == "SERVICE_OUTAGE" || impact == "OUTAGE") Status.OUTAGE else Status.DEGRADED
            }
        }
        return Status.OPERATIONAL
    }

    private val RSS_ITEM: Pattern = Pattern.compile("<item>[\\s\\S]*?</item>")
    private val RSS_TITLE: Pattern = Pattern.compile("<title>(.*?)</title>")
    private val RSS_DESC: Pattern = Pattern.compile("<description>(.*?)</description>")

    /** RSS feeds (AWS, Azure), matched with the same naive regexes as the web app. */
    fun rss(body: Any?): String? {
        if (body !is String) return null
        val items = RSS_ITEM.matcher(body)
        while (items.find()) {
            val item = items.group()
            val title = RSS_TITLE.matcher(item)
            val desc = RSS_DESC.matcher(item)
            val content = lower((if (title.find()) title.group(1) else "") + (if (desc.find()) desc.group(1) else ""))

            if (content.contains("resolved") || content.contains("operating normally") ||
                    content.contains("informational") || content.contains("completed")) {
                continue
            }
            if (content.contains("outage") || content.contains("error") || content.contains("failure")) return Status.OUTAGE
            if (content.contains("degraded") || content.contains("issue") || content.contains("warning") ||
                    content.contains("latency") || content.contains("slow")) {
                return Status.DEGRADED
            }
            if (content.contains("maintenance")) return Status.MAINTENANCE
        }
        return Status.OPERATIONAL // also when there are no items
    }

    /** Heroku API: { status: [{ system, status: "green"|"yellow"|"red"|"blue" }], incidents: [] } */
    fun heroku(body: Any?): String? {
        if (body is JSONArray) return Status.OPERATIONAL // an array has neither field
        if (body !is JSONObject) return null
        val incidents = body.opt("incidents")
        if (incidents is JSONArray && incidents.length() > 0) return Status.OUTAGE

        val status = body.opt("status")
        if (status is JSONArray) {
            for (i in 0 until status.length()) {
                val s = status.opt(i)
                if (s == null || s === JSONObject.NULL) {
                    throw IllegalStateException("Cannot read 'status' of null") // TypeError in the web app
                }
                val value = (s as? JSONObject)?.opt("status")
                if (value == "red") return Status.OUTAGE
                if (value == "yellow" || value == "blue") return Status.DEGRADED
            }
        }
        return Status.OPERATIONAL
    }

    /** Status.io (GitLab): { result: { status_overall: { status: "Operational"|... } } } */
    fun statusIo(body: Any?): String? {
        if (body !is JSONObject || !body.has("result")) return null
        val result = body.opt("result")
        val overall = (result as? JSONObject)?.opt("status_overall")
        val status = (overall as? JSONObject)?.opt("status")
        if (!truthy(status)) return null
        if (status !is String) return Status.OPERATIONAL
        return when (status) {
            "Operational" -> Status.OPERATIONAL
            "Degraded Performance", "Partial Service Disruption" -> Status.DEGRADED
            "Service Disruption", "Security Event" -> Status.OUTAGE
            "Maintenance" -> Status.MAINTENANCE
            else -> Status.OPERATIONAL
        }
    }

    /** Slack API: { status: "ok", active_incidents: [] } */
    fun slack(body: Any?): String? {
        if (body is JSONArray) return Status.DEGRADED // no status, no incidents
        if (body !is JSONObject) return null
        val status = body.opt("status")
        val incidents = body.opt("active_incidents")
        val length = jsLength(incidents)

        if (status == "ok" && (!truthy(incidents) || strictlyZero(length))) return Status.OPERATIONAL
        if (truthy(incidents) && jsToNumber(length) > 0) return Status.OUTAGE
        return Status.DEGRADED
    }

    /** incident.io: { summary: { ongoing_incidents, affected_components, scheduled_maintenances, ... } } */
    fun incidentIo(body: Any?): String? {
        if (body !is JSONObject) return null // arrays have none of the keys below
        val summary = body.opt("summary")
        val data = (if (summary == null || summary === JSONObject.NULL) body else summary) as? JSONObject ?: return null

        if (!data.has("ongoing_incidents") && !data.has("affected_components") && !data.has("components") &&
                !data.has("scheduled_maintenances")) {
            return null
        }

        val ongoing = arrayOrEmpty(data.opt("ongoing_incidents"))
        val affected = arrayOrEmpty(data.opt("affected_components"))
        val inProgress = arrayOrEmpty(data.opt("in_progress_maintenances"))
        val scheduled = arrayOrEmpty(data.opt("scheduled_maintenances"))

        var hasOutage = false
        var hasDegraded = false
        var hasMaintenance = inProgress.length() > 0

        for (i in 0 until scheduled.length()) {
            val m = scheduled.opt(i)
            if (isJsObject(m)) {
                val status = lower(jsString(orEmpty(field(m, "status"))))
                if (status.contains("in_progress") || status.contains("under_maintenance")) hasMaintenance = true
            }
        }

        for (i in 0 until affected.length()) {
            val comp = affected.opt(i)
            if (isJsObject(comp)) {
                val status = lower(jsString(orEmpty(field(comp, "status"))))
                if (status.contains("outage") || status.contains("critical") || status.contains("major")) {
                    hasOutage = true
                } else if (status.contains("degraded") || status.contains("partial") || status.contains("minor")) {
                    hasDegraded = true
                } else if (status.contains("maintenance")) {
                    hasMaintenance = true
                } else {
                    hasDegraded = true
                }
            }
        }

        for (i in 0 until ongoing.length()) {
            val inc = ongoing.opt(i)
            if (!isJsObject(inc)) continue
            val incStatus = lower(jsString(orEmpty(field(inc, "status"))))
            if (incStatus == "resolved" || incStatus == "completed") continue

            val severity = field(inc, "severity")
            val severityStr = when {
                severity is String -> lower(severity)
                severity is JSONObject && severity.has("name") -> lower(jsString(severity.opt("name")))
                else -> ""
            }
            val impactStr = lower(jsString(orEmpty(field(inc, "impact"))))
            val nameStr = lower(jsString(orEmpty(field(inc, "name"))))

            if (severityStr.contains("critical") || severityStr.contains("major") || severityStr.contains("outage") ||
                    impactStr.contains("outage") || impactStr.contains("critical") || impactStr.contains("major") ||
                    nameStr.contains("major outage") || nameStr.contains("critical outage")) {
                hasOutage = true
            } else {
                hasDegraded = true
            }

            val comps = field(inc, "affected_components")
            if (comps is JSONArray) {
                for (j in 0 until comps.length()) {
                    val comp = comps.opt(j)
                    if (isJsObject(comp)) {
                        val compStatus = lower(jsString(orEmpty(field(comp, "status"))))
                        if (compStatus.contains("outage") || compStatus.contains("critical") || compStatus.contains("major")) {
                            hasOutage = true
                        } else if (compStatus.contains("degraded") || compStatus.contains("partial") || compStatus.contains("minor")) {
                            hasDegraded = true
                        }
                    }
                }
            }
        }

        if (hasOutage) return Status.OUTAGE
        if (hasDegraded) return Status.DEGRADED
        if (hasMaintenance) return Status.MAINTENANCE
        return Status.OPERATIONAL
    }

    /** Better Stack: { data: { attributes: { aggregate_state: "operational"|"degraded"|"downtime"|"maintenance" } } } */
    fun betterStack(body: Any?): String? {
        if (!isJsObject(body)) return null
        val data = field(body, "data")
        val attributes = (data as? JSONObject)?.opt("attributes")
        val state = (attributes as? JSONObject)?.opt("aggregate_state")
        if (state == null || state === JSONObject.NULL) return null
        if (state !is String) {
            throw IllegalStateException("aggregate_state.toLowerCase is not a function") // TypeError in the web app
        }
        val s = lower(state)
        if (s.isEmpty()) return null
        return when (s) {
            "operational" -> Status.OPERATIONAL
            "degraded" -> Status.DEGRADED
            "downtime" -> Status.OUTAGE
            "maintenance" -> Status.MAINTENANCE
            else -> Status.OPERATIONAL
        }
    }

    /* ---------- JavaScript semantics ---------- */

    /** JS toLowerCase is locale independent; Locale.ROOT keeps a Turkish phone from breaking "indicator". */
    private fun lower(s: String): String = s.lowercase(Locale.ROOT)

    /** typeof v === "object" && v !== null. Arrays count, as in JS. */
    fun isJsObject(v: Any?): Boolean = v is JSONObject || v is JSONArray

    /** obj.key for a JS object; arrays have no named fields. Missing and null both come back as null/NULL. */
    private fun field(obj: Any?, key: String): Any? = (obj as? JSONObject)?.opt(key)

    fun truthy(v: Any?): Boolean {
        if (v == null || v === JSONObject.NULL) return false
        if (v is Boolean) return v
        if (v is String) return v.isNotEmpty()
        if (v is Number) {
            val d = v.toDouble()
            return d != 0.0 && !d.isNaN()
        }
        return true
    }

    /** v || "" */
    private fun orEmpty(v: Any?): Any = if (truthy(v)) v!! else ""

    /** String(v) */
    fun jsString(v: Any?): String {
        if (v == null) return "undefined"
        if (v === JSONObject.NULL) return "null"
        if (v is String) return v
        if (v is Boolean) return v.toString()
        if (v is Number) {
            val d = v.toDouble()
            return if (d == Math.rint(d) && !d.isInfinite() && Math.abs(d) < 1e21) d.toLong().toString() else d.toString()
        }
        if (v is JSONArray) {
            val sb = StringBuilder()
            for (i in 0 until v.length()) {
                if (i > 0) sb.append(',')
                val e = v.opt(i)
                if (e != null && e !== JSONObject.NULL) sb.append(jsString(e))
            }
            return sb.toString()
        }
        return "[object Object]"
    }

    /** v.length: a number for strings and arrays, an object's own "length" field, else undefined (null). */
    private fun jsLength(v: Any?): Any? = when (v) {
        is JSONArray -> v.length()
        is String -> v.length
        is JSONObject -> v.opt("length")
        else -> null
    }

    /** v === 0 */
    private fun strictlyZero(v: Any?): Boolean = v is Number && v.toDouble() == 0.0

    private val JS_DECIMAL: Pattern = Pattern.compile("[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?")
    private val JS_HEX: Pattern = Pattern.compile("0[xX][0-9a-fA-F]+")

    /** Number(v), as used by a relational comparison like v > 0. undefined is NaN. */
    fun jsToNumber(v: Any?): Double {
        if (v == null) return Double.NaN
        if (v === JSONObject.NULL) return 0.0
        if (v is Number) return v.toDouble()
        if (v is Boolean) return if (v) 1.0 else 0.0
        if (v is JSONObject) return Double.NaN // "[object Object]"
        // Java's String.trim(): drops every char <= ' ', which Kotlin's trim() does not.
        val s = (if (v is JSONArray) jsString(v) else v.toString()).trim { it <= ' ' }
        if (s.isEmpty()) return 0.0
        if (JS_DECIMAL.matcher(s).matches()) return s.toDouble()
        if (JS_HEX.matcher(s).matches()) return s.substring(2).toLong(16).toDouble()
        if (s == "Infinity" || s == "+Infinity") return Double.POSITIVE_INFINITY
        if (s == "-Infinity") return Double.NEGATIVE_INFINITY
        return Double.NaN
    }

    /** Array.isArray(v) ? v : [] */
    private fun arrayOrEmpty(v: Any?): JSONArray = v as? JSONArray ?: JSONArray()
}
