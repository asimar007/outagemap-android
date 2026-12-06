package com.outagemap.app

import java.net.URI
import java.util.Collections
import java.util.Locale
import org.json.JSONArray

/** One monitored service, as exported from web/lib/services.ts into assets/services.json. */
class ServiceInfo(
    val name: String,
    val category: String,
    /** The provider's human status page. */
    val url: String,
    /** The endpoint that is polled, and how its body is parsed. */
    val apiUrl: String,
    val apiType: String,
) {
    /** hostOf() in status-meta.ts: "status.stripe.com", without a leading www. */
    fun host(): String {
        return try {
            val h = URI(url).host ?: return url
            val lower = h.lowercase(Locale.ROOT)
            if (lower.startsWith("www.")) lower.substring(4) else lower
        } catch (e: Exception) {
            url
        }
    }

    companion object {
        fun parseList(json: String): List<ServiceInfo> {
            val array = JSONArray(json)
            val out = ArrayList<ServiceInfo>(array.length())
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                out.add(ServiceInfo(o.getString("name"), o.getString("category"), o.getString("url"),
                        o.getString("apiUrl"), o.getString("apiType")))
            }
            return Collections.unmodifiableList(out)
        }
    }
}
