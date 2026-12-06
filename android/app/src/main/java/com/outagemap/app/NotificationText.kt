package com.outagemap.app

import java.util.Locale

/** Notification wording, kept free of Android code so it can be unit tested. */
object NotificationText {
    const val TEST_ID = 1

    /** Stable per service (and the same as the Java version), so a recovery replaces the outage notice it resolves. */
    fun idFor(service: String): Int {
        val id = service.hashCode() and 0x7fffffff
        return if (id <= TEST_ID) id + TEST_ID + 1 else id
    }

    fun title(a: AlertRules.Alert, name: String): String =
        if (a.kind == AlertRules.RECOVERED) "$name is operational again" else name + ": " + Status.longLabel(a.status)

    fun body(a: AlertRules.Alert, host: String, now: Long): String {
        val source = "Reported on $host."
        if (a.kind == AlertRules.PROBLEM) return source
        if (a.kind == AlertRules.RECOVERED && a.downSince > 0 && now >= a.downSince) {
            return "Recovered after about " + duration(now - a.downSince) + ". " + source
        }
        return "Was " + Status.longLabel(a.previous).lowercase(Locale.ROOT) + ". " + source
    }

    fun duration(ms: Long): String {
        val minutes = ms / 60000
        if (minutes < 1) return "a minute"
        if (minutes < 60) return "$minutes min"
        val hours = minutes / 60
        val rest = minutes % 60
        if (hours < 24) return if (rest == 0L) "$hours h" else "$hours h $rest min"
        val days = hours / 24
        val restHours = hours % 24
        return if (restHours == 0L) "$days d" else "$days d $restHours h"
    }
}
