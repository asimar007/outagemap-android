package com.outagemap.app

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle

/**
 * Keeps the background checks in line with the user's settings.
 *
 * Two jobs share CheckJobService:
 *  - the periodic check, every 15, 30 or 60 minutes. It has no network requirement,
 *    so it also runs while the phone is offline, and then arms the catch-up check;
 *  - the catch-up check, a one-off job that Android starts as soon as the phone is
 *    online again, so an outage that began while data was off is reported right away.
 */
object Scheduler {
    /** Unchanged from the Java version, so an update replaces the job that is already scheduled. */
    const val JOB_ID = 4201
    const val CATCH_UP_JOB_ID = 4202

    private const val EXTRA_VERSION = "version"
    /** Bump when the periodic job's setup changes, so an update reschedules it. 2: no network requirement. */
    private const val JOB_VERSION = 2

    fun sync(context: Context) {
        val app = context.applicationContext
        val js = app.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        val s = Store.settings(app)
        if (!s.enabled) {
            js.cancel(JOB_ID)
            js.cancel(CATCH_UP_JOB_ID)
            return
        }
        val interval = s.intervalMinutes * 60L * 1000L
        val pending = js.getPendingJob(JOB_ID)
        // Rescheduling restarts the period, so leave a matching job alone.
        if (pending != null && pending.isPeriodic && pending.intervalMillis == interval &&
                pending.extras.getInt(EXTRA_VERSION) == JOB_VERSION) {
            return
        }

        val job = JobInfo.Builder(JOB_ID, ComponentName(app, CheckJobService::class.java))
                .setPeriodic(interval, maxOf(5L * 60 * 1000, interval / 3))
                .setPersisted(true) // survives reboots (RECEIVE_BOOT_COMPLETED)
                .setExtras(PersistableBundle().apply { putInt(EXTRA_VERSION, JOB_VERSION) })
                .build()
        schedule(js, job)
    }

    /** Asks Android to run a check as soon as the phone has internet again. */
    fun checkWhenOnline(context: Context) {
        val app = context.applicationContext
        if (!Store.settings(app).enabled) return
        val js = app.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        if (js.getPendingJob(CATCH_UP_JOB_ID) != null) return
        val job = JobInfo.Builder(CATCH_UP_JOB_ID, ComponentName(app, CheckJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(60_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setPersisted(true)
                .build()
        schedule(js, job)
    }

    private fun schedule(js: JobScheduler, job: JobInfo) {
        try {
            js.schedule(job)
        } catch (e: RuntimeException) {
            // Rejected by the system; the next app launch tries again.
        }
    }
}
