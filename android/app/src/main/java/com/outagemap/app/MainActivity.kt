package com.outagemap.app

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.widget.ScrollView
import android.widget.Toast
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The Outage Map screen, built with Android's own views (no WebView), plus the notification
 * permission and battery prompts. The checks and alerts live in Monitor, AlertRules and Notifier,
 * which the background job shares. The screen itself is AppShell and its pages.
 */
class MainActivity : Activity() {
    companion object {
        const val PERMISSION_GRANTED = "granted"
        /** Android may still show its permission prompt. */
        const val PERMISSION_PROMPT = "prompt"
        /** Only Android's settings screen can turn notifications on. */
        const val PERMISSION_BLOCKED = "blocked"

        /** While open, the app checks every minute, like the web app's polling. */
        private const val POLL_MS = 60_000L
        private const val DEDUPE_MS = 5_000L
        private const val REQUEST_NOTIFICATIONS = 1
        private const val KEY_TAB = "tab"
        private const val KEY_SCROLL = "scrollY"
        private const val KEY_QUERY = "query"
        private const val KEY_CATEGORY = "category"
        private const val KEY_SCOPE = "scope"
        private const val KEY_SORT = "sort"
        private const val KEY_SERVICES_QUERY = "servicesQuery"
        private const val KEY_SERVICES_CATEGORY = "servicesCategory"
        private const val KEY_SERVICES_SCOPE = "servicesScope"
        private const val KEY_SERVICES_SORT = "servicesSort"
    }

    class DeviceState(val permission: String, val backgroundRestricted: Boolean)

    lateinit var services: List<ServiceInfo>
        private set
    lateinit var shell: AppShell
        private set
    var settings = NotifySettings()
        private set
    /** The last completed check, often a background one, shown until a fresh one lands. */
    var snapshot: Snapshot? = null
        private set
    var error: String? = null
        private set
    /** The last check failed because the phone had no connection (not because a page misbehaved). */
    var offline = false
        private set
    var validating = false
        private set
    var device = DeviceState(PERMISSION_GRANTED, false)
        private set

    /** False while the crash report screen is shown instead of the app. */
    private val ready: Boolean
        get() = ::shell.isInitialized

    private var sheet: BottomSheet? = null
    private val handler = Handler(Looper.getMainLooper())
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private var refreshing = false
    private var lastRefreshAt = 0L
    private var watchingNetwork = false

    /** While the app is open, a failed check is retried the moment the phone is online again. */
    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: Network, caps: NetworkCapabilities) {
            if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                handler.post { if (error != null && !isFinishing) refresh(force = true) }
            }
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            refresh(force = true)
            handler.postDelayed(this, POLL_MS)
        }
    }
    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            shell.tick(now)
            sheet?.takeIf { it.isShowing }?.tick(now)
            handler.postDelayed(this, 1000)
        }
    }

    /**
     * The design is dark-only: the resources are always read in night mode, so the logos pick
     * their light-on-dark colours (values-night) whatever the phone's setting.
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        val config = Configuration()
        config.uiMode = Configuration.UI_MODE_NIGHT_YES or (newBase.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv())
        applyOverrideConfiguration(config)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashReport.install(this)
        Fonts.init(this)
        CrashReport.take(this)?.let { report ->
            showCrash(report)
            return
        }
        Notifier.ensureChannels(this)
        Scheduler.sync(this)
        settings = Store.settings(this)
        snapshot = Snapshot.parse(Store.snapshot(this))
        services = try {
            Monitor.catalog(applicationContext)
        } catch (e: IOException) {
            error = e.message ?: "services.json could not be read"
            emptyList()
        }
        readDevice()
        shell = AppShell(this)
        setContentView(shell.root)
        // Only now: the window's decor exists once there is content (see Window.edgeToEdge).
        window.edgeToEdge()
        shell.root.setOnApplyWindowInsetsListener { _, insets ->
            shell.applyInsets(windowInsets(insets))
            insets
        }
        if (savedInstanceState != null) restore(savedInstanceState)
        shell.render()
        if (savedInstanceState == null) shell.enter()
        handleIntent(intent)
        if (savedInstanceState == null) maybeAskForNotifications()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** A notification tap carries the service to show. */
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val service = intent.getStringExtra(Notifier.EXTRA_SERVICE)
        if (service.isNullOrEmpty()) return
        intent.removeExtra(Notifier.EXTRA_SERVICE)
        handler.post { jumpTo(service) }
    }

    override fun onResume() {
        super.onResume()
        if (!ready) return
        Scheduler.sync(this)
        // Permission or battery settings may have changed while we were away.
        readDevice()
        shell.render()
        sheet?.update()
        refresh(force = false)
        handler.removeCallbacks(poll)
        handler.postDelayed(poll, POLL_MS)
        handler.removeCallbacks(tick)
        handler.post(tick)
        watchNetwork(true)
    }

    override fun onPause() {
        // No polling while hidden; the background job takes over.
        handler.removeCallbacks(poll)
        handler.removeCallbacks(tick)
        watchNetwork(false)
        super.onPause()
    }

    private fun watchNetwork(on: Boolean) {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        try {
            if (on && !watchingNetwork) cm.registerDefaultNetworkCallback(network)
            if (!on && watchingNetwork) cm.unregisterNetworkCallback(network)
            watchingNetwork = on
        } catch (e: RuntimeException) {
            // Without it the minute-by-minute refresh still catches up.
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        worker.shutdown() // a check already running finishes (and can still notify)
        sheet?.dismissNow()
        super.onDestroy()
    }

    /* ---------- Saved state: the tab, its scroll, and both lists' filters ---------- */

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!ready) return
        outState.putInt(KEY_TAB, shell.tab)
        outState.putInt(KEY_SCROLL, shell.currentScroll().scrollY)
        save(outState, shell.overview.state, KEY_QUERY, KEY_CATEGORY, KEY_SCOPE, KEY_SORT)
        save(outState, shell.servicesPage.state, KEY_SERVICES_QUERY, KEY_SERVICES_CATEGORY, KEY_SERVICES_SCOPE, KEY_SERVICES_SORT)
    }

    private fun save(b: Bundle, s: ServiceFilter.State, q: String, c: String, sc: String, so: String) {
        b.putString(q, s.query)
        b.putString(c, s.category)
        b.putString(sc, s.scope.name)
        b.putString(so, s.sort.name)
    }

    private fun load(b: Bundle, s: ServiceFilter.State, q: String, c: String, sc: String, so: String) {
        s.query = b.getString(q) ?: ""
        s.category = b.getString(c)?.takeIf { cat -> services.any { it.category == cat } }
        s.scope = ServiceFilter.Scope.values().firstOrNull { it.name == b.getString(sc) } ?: ServiceFilter.Scope.ALL
        s.sort = ServiceFilter.Sort.values().firstOrNull { it.name == b.getString(so) } ?: ServiceFilter.Sort.SEVERITY
    }

    private fun restore(b: Bundle) {
        load(b, shell.overview.state, KEY_QUERY, KEY_CATEGORY, KEY_SCOPE, KEY_SORT)
        load(b, shell.servicesPage.state, KEY_SERVICES_QUERY, KEY_SERVICES_CATEGORY, KEY_SERVICES_SCOPE, KEY_SERVICES_SORT)
        shell.selectTab(b.getInt(KEY_TAB, AppShell.TAB_OVERVIEW), animate = false)
        val y = b.getInt(KEY_SCROLL)
        val scroll: ScrollView = shell.currentScroll()
        scroll.post { scroll.scrollTo(0, y) }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!ready) return
        shell.applyWidth()
        shell.render()
    }

    /* ---------- Checks ---------- */

    /**
     * Checks every status page on a worker thread. An automatic check reuses one under 15 seconds
     * old (Monitor); one the user asked for (refresh button, pull, r) always goes to the network.
     * Returns whether a check is running afterwards.
     */
    fun refresh(force: Boolean, userAsked: Boolean = false): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (!ready || worker.isShutdown) return false
        if (refreshing) return true
        if (!force && now - lastRefreshAt < DEDUPE_MS) return false
        refreshing = true
        lastRefreshAt = now
        validating = true
        shell.render()
        val app = applicationContext
        worker.execute {
            val result = try {
                Result.success(Monitor.check(app, if (userAsked) 0L else Monitor.APP_MAX_AGE_MS))
            } catch (t: Throwable) {
                Result.failure<String>(t)
            }
            handler.post { onChecked(result) }
        }
        return true
    }

    /** Pull to refresh: the indicator stays until the check lands. */
    fun refreshFromPull() {
        if (!refresh(force = true, userAsked = true)) shell.stopPulls()
    }

    private fun onChecked(result: Result<String>) {
        if (isDestroyed || !ready) return
        refreshing = false
        validating = false
        result.onSuccess {
            snapshot = Snapshot.parse(it) ?: snapshot
            error = null
            offline = false
        }.onFailure {
            error = it.message ?: "the check failed"
            offline = it is Monitor.OfflineException
        }
        shell.stopPulls()
        shell.render()
        sheet?.update()
    }

    /* ---------- Navigation ---------- */

    fun selectTab(tab: Int) {
        if (ready) shell.selectTab(tab, animate = true)
    }

    /** "View all" on the overview's incidents: the services page, showing every problem. */
    fun showAllIssues() {
        if (!ready) return
        shell.servicesPage.showIssues()
        shell.selectTab(AppShell.TAB_SERVICES, animate = true)
    }

    fun openSearch() {
        if (ready) shell.focusSearch()
    }

    fun openSettings() = selectTab(AppShell.TAB_SETTINGS)

    private fun present(next: BottomSheet) {
        sheet?.dismissNow()
        sheet = next
        next.setOnDismissListener { if (sheet === next) sheet = null }
        next.open()
    }

    /** A service's details, from any card, the activity sheet or a notification. */
    fun openService(name: String) {
        if (!ready) return
        val service = services.firstOrNull { it.name == name } ?: return
        shell.overview.search.hideKeyboard()
        shell.servicesPage.search.hideKeyboard()
        present(ServiceSheet(this, service))
    }

    /** The bell: recent changes and whether alerts can reach this phone. */
    fun openActivity() {
        if (ready) present(ActivitySheet(this))
    }

    fun openFilters(state: ServiceFilter.State, onChange: () -> Unit) {
        if (ready) present(FilterSheet(this, state, onChange))
    }

    /** A notification tap: the overview, with the service's details open on top. */
    fun jumpTo(name: String) {
        if (!ready || services.none { it.name == name }) return
        shell.selectTab(AppShell.TAB_OVERVIEW, animate = false)
        openService(name)
    }

    fun updateSettings(change: (NotifySettings) -> Unit) {
        val next = settings.copy()
        change(next)
        Store.saveSettings(this, next)
        settings = Store.settings(this)
        Scheduler.sync(this)
        // Unfollowing a service, or turning alerts off, takes its alert off the screen right away.
        Notifier.clearUnfollowed(this, settings, services)
        if (!ready) return
        shell.render()
        sheet?.update()
    }

    fun toggleMuted(name: String) = updateSettings { if (!it.muted.remove(name)) it.muted.add(name) }

    fun flash(message: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        if (!ready || sheet?.isShowing == true) {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        } else {
            shell.flash(message, actionLabel, action)
        }
    }

    /** Status pages open in the phone's browser. */
    fun openExternal(url: String) {
        val uri = Uri.parse(url)
        val scheme = uri.scheme
        if (scheme != "https" && scheme != "http" && scheme != "mailto") return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No app can open " + uri.host, Toast.LENGTH_SHORT).show()
        }
    }

    /** Back from another tab returns to the overview before it leaves the app. */
    @Deprecated("Still the way to intercept Back without AndroidX on every supported version")
    override fun onBackPressed() {
        if (ready && shell.tab != AppShell.TAB_OVERVIEW) {
            shell.selectTab(AppShell.TAB_OVERVIEW, animate = true)
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    /* ---------- Keyboard shortcuts, for phones and tablets with a keyboard attached ---------- */

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!ready) return super.onKeyDown(keyCode, event)
        if ((event.isCtrlPressed || event.isMetaPressed) && keyCode == KeyEvent.KEYCODE_K) {
            openSearch()
            return true
        }
        if (event.isCtrlPressed || event.isMetaPressed || event.isAltPressed) return super.onKeyDown(keyCode, event)
        // Letters typed into a search field are text, not shortcuts.
        if (currentFocus is android.widget.EditText) return super.onKeyDown(keyCode, event)
        when (keyCode) {
            KeyEvent.KEYCODE_SLASH -> openSearch()
            KeyEvent.KEYCODE_J -> shell.moveFocus(1)
            KeyEvent.KEYCODE_K -> shell.moveFocus(-1)
            KeyEvent.KEYCODE_R -> {
                refresh(force = true, userAsked = true)
                flash("Refreshing statuses")
            }
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4 ->
                shell.selectTab(keyCode - KeyEvent.KEYCODE_1, animate = true)
            KeyEvent.KEYCODE_O -> {
                val name = shell.focusedService() ?: return super.onKeyDown(keyCode, event)
                services.firstOrNull { it.name == name }?.let { openExternal(it.url) }
            }
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    /* ---------- Crash report ---------- */

    /** Shown instead of the app after a crash, so the report can be copied and sent. Plain views only. */
    private fun showCrash(report: String) {
        val pad = dp(Tokens.Space.SCREEN)
        val page = column().apply {
            setBackgroundColor(Tokens.Color.BG)
            setPadding(pad, pad + dp(24), pad, pad)
        }
        page.addView(text("Outage Map closed unexpectedly last time", Tokens.Type.SHEET_TITLE, Tokens.Color.TEXT))
        page.addView(text("Copy this report and send it to the developer, then tap Continue to open the app.",
                Tokens.Type.BODY_SM, Tokens.Color.TEXT_SECONDARY), lp().margins(top = dp(8)))
        val buttons = row()
        buttons.addView(button("Copy report", ButtonStyle.PRIMARY).apply {
            setOnClickListener {
                try {
                    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                            .setPrimaryClip(ClipData.newPlainText("Outage Map crash report", report))
                    Toast.makeText(this@MainActivity, "Report copied", Toast.LENGTH_SHORT).show()
                } catch (e: RuntimeException) {
                    Toast.makeText(this@MainActivity, "Clipboard unavailable", Toast.LENGTH_SHORT).show()
                }
            }
        })
        buttons.addView(button("Continue", ButtonStyle.SECONDARY).apply {
            setOnClickListener { recreate() }
        }, lp(WRAP, WRAP).margins(start = dp(8)))
        page.addView(buttons, lp().margins(top = dp(12)))
        val scroll = ScrollView(this)
        scroll.background = surface(Tokens.Radius.LG)
        scroll.setPadding(dp(12), dp(12), dp(12), dp(12))
        scroll.addView(text(report, Tokens.Type.MONO, Tokens.Color.TEXT_SECONDARY).apply { setTextIsSelectable(true) })
        page.addView(scroll, lp(MATCH, 0, 1f).margins(top = dp(12)))
        setContentView(page)
        window.edgeToEdge()
    }

    /* ---------- Notification permission ---------- */

    private fun readDevice() {
        device = DeviceState(permissionState(), isBackgroundRestricted())
    }

    private fun hasPostPermission(): Boolean =
        Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun permissionState(): String {
        if (!hasPostPermission()) {
            val canAsk = !Store.permissionAsked(this) || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            return if (canAsk) PERMISSION_PROMPT else PERMISSION_BLOCKED
        }
        return if (Notifier.canPost(this)) PERMISSION_GRANTED else PERMISSION_BLOCKED
    }

    /** Alerts are the point of the app, so Android 13+ asks once on first launch. */
    private fun maybeAskForNotifications() {
        if (hasPostPermission() || Store.permissionAsked(this) || !Store.settings(this).enabled) return
        Store.markPermissionAsked(this)
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
    }

    fun requestNotificationPermission() {
        if (permissionState() == PERMISSION_PROMPT) {
            Store.markPermissionAsked(this)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        } else {
            openNotificationSettings()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_NOTIFICATIONS || !ready) return
        readDevice()
        shell.render()
        sheet?.update()
    }

    private fun openNotificationSettings() {
        val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        try {
            startActivity(i)
        } catch (e: ActivityNotFoundException) {
            openAppDetails()
        }
    }

    private fun openAppDetails() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        } catch (ignored: ActivityNotFoundException) {
            // Nothing else to offer.
        }
    }

    /* ---------- Battery ---------- */

    /** True when battery management can hold background checks back. */
    private fun isBackgroundRestricted(): Boolean {
        if (Build.VERSION.SDK_INT >= 28) {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null && am.isBackgroundRestricted) return true
        }
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        return pm != null && !pm.isIgnoringBatteryOptimizations(packageName)
    }

    @Suppress("BatteryLife")
    fun requestBackgroundAccess() {
        if (Build.VERSION.SDK_INT >= 28) {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null && am.isBackgroundRestricted) {
                openAppDetails() // "Restricted" battery use can only be lifted there
                return
            }
        }
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", packageName, null)))
        } catch (e: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (ignored: ActivityNotFoundException) {
                openAppDetails()
            }
        }
    }
}
