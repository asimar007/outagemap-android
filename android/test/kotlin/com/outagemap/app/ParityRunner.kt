package com.outagemap.app

import java.io.File
import org.json.JSONArray

/** The Kotlin half of the parity test: same fixtures, same rules as oracle.ts. */
object ParityRunner {
    @JvmStatic
    fun main(args: Array<String>) {
        val cases = JSONArray(File(args[0]).readText(Charsets.UTF_8))
        val out = JSONArray()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val type = c.getString("type")
            val body = c.getString("body")
            val result = try {
                val parsed: Any? = if (StatusParsers.isTextType(type)) body else StatusParsers.parseJson(body)
                StatusParsers.parse(parsed, type).toString()
            } catch (e: Exception) {
                "THROW"
            }
            out.put(result)
        }
        File(args[1]).writeText(out.toString(), Charsets.UTF_8)
    }
}
