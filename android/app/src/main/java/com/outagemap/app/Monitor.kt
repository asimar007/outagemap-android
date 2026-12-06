package com.outagemap.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.http.HttpResponseCache
import java.io.File
import java.io.IOException
import org.json.JSONException

/**
 * Runs one check of every status page and acts on it. The app (pull) and the
 * background job (push) both come through here, one at a time, so they share
 * the same memory of what was last seen and never alert twice.
 */
object Monitor {
    /** A check this recent is reused when the app opens or refreshes. */
    const val APP_MAX_AGE_MS = 15 * 1000L
    /** The background job skips the network if the app checked within the last minute. */
    const val JOB_MAX_AGE_MS = 60 * 1000L
    private const val CHECK_DEADLINE_MS = 60 * 1000L
    private const val THREADS = 8

    private val LOCK = Any()
    private var catalog: List<ServiceInfo>? = null

    /** The phone couldn't reach the internet. The last check stays on screen and in memory. */
    class OfflineException(message: String) : IOException(message)

    /**
     * Returns the snapshot JSON: { services, lastUpdated, changes }.
     * @param armCatchUp when offline, ask Android to check again as soon as the phone is back online
     */
    @Throws(IOException::class)
    fun check(context: Context, maxAgeMs: Long, armCatchUp: Boolean = true): String {
        val app = context.applicationContext
        synchronized(LOCK) {
            var now = System.currentTimeMillis()
            val cached = Store.snapshot(app)
            val age = now - Store.snapshotAt(app)
            if (maxAgeMs > 0 && cached.isNotEmpty() && age >= 0 && age < maxAgeMs) return cached

            if (!isOnline(app)) offline(app, armCatchUp, "no internet connection")
            installHttpCache(app)

            val services = catalog(app)
            val fresh = StatusChecker.checkAll(services, StatusChecker.HttpFetcher(), THREADS, CHECK_DEADLINE_MS)
            if (Thread.currentThread().isInterrupted) throw IOException("check cancelled")
            // 53 providers don't go silent together: the connection isn't working yet.
            // Keep the last good check instead of replacing it with "No data" everywhere.
            if (fresh.values.all { it == Status.FETCH_FAILED }) offline(app, armCatchUp, "no status page could be reached")

            now = System.currentTimeMillis()
            val order = services.map { it.name }

            val state = Store.state(app)
            val alerts = AlertRules.apply(state, order, fresh, Store.settings(app), now, Notifier.canPost(app))
            val snapshot = AlertRules.snapshotJson(fresh, now, state)
            Store.saveCheck(app, state, snapshot, now)

            Notifier.deliver(app, alerts, services, now)
            return snapshot
        }
    }

    @Synchronized
    @Throws(IOException::class)
    fun catalog(context: Context): List<ServiceInfo> {
        catalog?.let { return it }
        val text = context.applicationContext.assets.open("services.json").use { String(it.readBytes(), Charsets.UTF_8) }
        val list = try {
            ServiceInfo.parseList(text)
        } catch (e: JSONException) {
            throw IOException("services.json is invalid", e)
        }
        catalog = list
        return list
    }

    fun find(services: List<ServiceInfo>, name: String): ServiceInfo? = services.firstOrNull { it.name == name }

    private fun offline(app: Context, armCatchUp: Boolean, message: String): Nothing {
        if (armCatchUp) Scheduler.checkWhenOnline(app)
        throw OfflineException(message)
    }

    private fun isOnline(app: Context): Boolean {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network)
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Lets unchanged status pages answer 304 Not Modified, which keeps background checks light on data. */
    private fun installHttpCache(app: Context) {
        if (HttpResponseCache.getInstalled() != null) return
        try {
            HttpResponseCache.install(File(app.cacheDir, "status-pages"), 32L * 1024 * 1024)
        } catch (e: IOException) {
            // Without a cache every check downloads in full; still correct.
        }
    }
}
