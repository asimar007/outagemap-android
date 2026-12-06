package com.outagemap.app

import android.content.Context
import android.os.Build
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Keeps the last crash on the phone so the next launch can show it (MainActivity)
 * instead of closing again with no clue. Nothing leaves the phone unless the user copies it.
 */
object CrashReport {
    private const val PREFS = "outagemap-crash"
    private const val KEY = "report"

    fun install(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is Recorder) return
        Thread.setDefaultUncaughtExceptionHandler(Recorder(context.applicationContext ?: context, previous))
    }

    /** The saved report, removed so it is shown only once. */
    fun take(context: Context): String? {
        val prefs = (context.applicationContext ?: context).getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val report = prefs.getString(KEY, null) ?: return null
        prefs.edit().remove(KEY).commit()
        return report
    }

    private class Recorder(
        private val app: Context,
        private val previous: Thread.UncaughtExceptionHandler?,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            try {
                val trace = StringWriter()
                e.printStackTrace(PrintWriter(trace))
                val report = "Outage Map " + BuildInfo.VERSION_NAME + " (" + BuildInfo.VERSION_CODE + ")\n" +
                        "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + "), " +
                        Build.MANUFACTURER + " " + Build.MODEL + "\nThread: " + t.name + "\n\n" + trace
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .putString(KEY, if (report.length > 30000) report.substring(0, 30000) else report)
                        .commit()
            } catch (ignored: Throwable) {
                // Never let the recorder itself get in the way of the crash.
            }
            previous?.uncaughtException(t, e)
        }
    }
}
