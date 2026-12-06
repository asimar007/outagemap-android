package com.outagemap.app

import android.app.job.JobParameters
import android.app.job.JobService

/** The background check. Android runs it on the schedule set by Scheduler, with the app closed. */
class CheckJobService : JobService() {
    @Volatile
    private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        CrashReport.install(this)
        val catchUp = params.jobId == Scheduler.CATCH_UP_JOB_ID
        val t = Thread({
            var retry = false
            try {
                // The catch-up job retries itself (below) rather than arming another catch-up.
                Monitor.check(applicationContext, Monitor.JOB_MAX_AGE_MS, armCatchUp = !catchUp)
            } catch (e: Monitor.OfflineException) {
                retry = catchUp // online by Android's account, but nothing answered yet: try again shortly
            } catch (e: Throwable) {
                // Interrupted or failed: the next period tries again.
            } finally {
                jobFinished(params, retry)
            }
        }, "outagemap-background-check")
        worker = t
        t.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        worker?.interrupt()
        // The catch-up check runs again when Android allows; the periodic one has its next period.
        return params.jobId == Scheduler.CATCH_UP_JOB_ID
    }
}
