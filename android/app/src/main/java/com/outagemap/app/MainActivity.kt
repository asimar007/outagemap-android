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
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
import android.view.View
import android.view.ViewAnimationUtils
import android.view.ViewTreeObserver
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.Toast
import java.io.IOException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The Outage Map screen, built with Android's own views (no WebView), plus the
 * notification permission and battery prompts. The checks and alerts live in
 * Monitor, AlertRules and Notifier, which the background job shares.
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
        private const val KEY_EXPANDED = "expanded"
        private const val KEY_SCROLL = "scrollY"
        private const val KEY_FILTER = "filter"

        /** The screen as it looked just before a theme switch, revealed away by the new theme. */
        private var themeShot: Bitmap? = null
        private var revealX = 0
        private var revealY = 0
    }

    class DeviceState(val permission: String, val backgroundRestricted: Boolean)

    lateinit var palette: Palette
        private set
    lateinit var services: List<ServiceInfo>
        private set
    lateinit var dashboard: Dashboard
        private set
    var settings = NotifySettings()
        private set
    /** The last completed check, often a background one, shown until a fresh one lands. */
    var snapshot: Snapshot? = null
        private set
    var error: String? = null
        private set
    var validating = false
        private set
    var device = DeviceState(PERMISSION_GRANTED, false)
        private set

    /** False while the crash report screen is shown instead of the dashboard. */
    private val ready: Boolean
        get() = ::dashboard.isInitialized

    private var search: SearchDialog? = null
    private var sheet: SettingsSheet? = null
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
            dashboard.tick(System.currentTimeMillis())
            handler.postDelayed(this, 1000)
        }
    }

    /** The in-app theme switch overrides the phone's light or dark setting. */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        val theme = Store.theme(newBase)
        if (theme != Store.THEME_SYSTEM) {
            val config = Configuration()
            config.uiMode = if (theme == Store.THEME_DARK) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            applyOverrideConfiguration(config)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashReport.install(this)
        Fonts.init(this)
        palette = Palette(this)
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
        dashboard = Dashboard(this)
        // A theme switch leaves a picture of the old screen underneath, for the reveal.
        val shell = FrameLayout(this)
        val shot = themeShot
        themeShot = null
        val cover = shot?.let { bitmap ->
            ImageView(this).apply {
                setImageBitmap(bitmap)
                scaleType = ImageView.ScaleType.MATRIX
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        }
        if (cover != null) shell.addView(cover, FrameLayout.LayoutParams(MATCH, MATCH))
        shell.addView(dashboard.root, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(shell)
        // Only now: the window's decor exists once there is content (see Window.edgeToEdge).
        window.edgeToEdge(palette.dark)
        dashboard.root.setOnApplyWindowInsetsListener { _, insets ->
            dashboard.applyInsets(barInsets(insets))
            insets
        }
        dashboard.render()
        if (savedInstanceState != null) {
            dashboard.restore(savedInstanceState.getStringArrayList(KEY_EXPANDED) ?: emptyList(),
                    savedInstanceState.getInt(KEY_SCROLL), savedInstanceState.getString(KEY_FILTER))
        }
        when {
            cover != null -> reveal(dashboard.root, cover)
            savedInstanceState == null -> dashboard.enter()
        }
        handleIntent(intent)
        if (savedInstanceState == null) maybeAskForNotifications()
    }

    /** The new theme spreads out in a circle from the button that was tapped, over the old one. */
    private fun reveal(content: View, cover: View) {
        content.visibility = View.INVISIBLE
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                content.viewTreeObserver.removeOnPreDrawListener(this)
                val removeCover = { (cover.parent as? android.view.ViewGroup)?.removeView(cover) }
                try {
                    val x = revealX.coerceIn(0, content.width)
                    val y = revealY.coerceIn(0, content.height)
                    val radius = Math.hypot(maxOf(x, content.width - x).toDouble(), maxOf(y, content.height - y).toDouble()).toFloat()
                    val anim = ViewAnimationUtils.createCircularReveal(content, x, y, 0f, radius)
                    anim.duration = 550
                    anim.interpolator = Motion.standard
                    anim.addListener(object : android.animation.AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: android.animation.Animator) {
                            removeCover()
                        }
                    })
                    content.visibility = View.VISIBLE
                    anim.start()
                } catch (e: RuntimeException) {
                    content.visibility = View.VISIBLE
                    removeCover()
                }
                return true
            }
        })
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
        dashboard.render()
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
        search?.dismissNow()
        sheet?.dismissNow()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!ready) return
        outState.putStringArrayList(KEY_EXPANDED, ArrayList(dashboard.expandedNames()))
        outState.putInt(KEY_SCROLL, dashboard.scroll.scrollY)
        outState.putString(KEY_FILTER, dashboard.currentFilter())
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!ready) return
        dashboard.applyWidth()
        dashboard.render()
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
        dashboard.render()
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

    /** Pull to refresh: the spinner stays until the check lands. */
    fun refreshFromPull() {
        if (!refresh(force = true, userAsked = true)) dashboard.pull.setRefreshing(false)
    }

    private fun onChecked(result: Result<String>) {
        if (isDestroyed || !ready) return
        refreshing = false
        validating = false
        result.onSuccess {
            snapshot = Snapshot.parse(it) ?: snapshot
            error = null
        }.onFailure {
            error = it.message ?: "the check failed"
        }
        dashboard.pull.setRefreshing(false)
        dashboard.render()
        search?.refreshStatuses()
    }

    /* ---------- Navigation ---------- */

    fun openSearch() {
        (search ?: SearchDialog(this).also { search = it }).open()
    }

    fun openSettings() {
        (sheet ?: SettingsSheet(this).also { sheet = it }).open()
    }

    /** Expands a service's row and scrolls to it, closing anything on top. */
    fun jumpTo(name: String) {
        if (!ready || services.none { it.name == name }) return
        search?.takeIf { it.isShowing }?.dismiss()
        sheet?.takeIf { it.isShowing }?.dismiss()
        dashboard.jumpTo(name)
    }

    /** Switches light and dark. A picture of the current screen is kept for the reveal after the restart. */
    fun toggleTheme(origin: View?) {
        if (!ready) return
        val decor = window.decorView
        try {
            if (decor.width > 0 && decor.height > 0) {
                val shot = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
                decor.draw(Canvas(shot))
                themeShot = shot
                if (origin != null) {
                    val at = IntArray(2)
                    origin.getLocationInWindow(at)
                    revealX = at[0] + origin.width / 2
                    revealY = at[1] + origin.height / 2
                } else {
                    revealX = decor.width - dp(48)
                    revealY = dp(48)
                }
            }
        } catch (t: Throwable) {
            themeShot = null // out of memory or a view that can't draw: switch without the reveal
        }
        Store.saveTheme(this, if (palette.dark) Store.THEME_LIGHT else Store.THEME_DARK)
        recreate()
    }

    fun updateSettings(change: (NotifySettings) -> Unit) {
        val next = settings.copy()
        change(next)
        Store.saveSettings(this, next)
        settings = Store.settings(this)
        Scheduler.sync(this)
        // Unfollowing a service, or turning alerts off, takes its alert off the screen right away.
        Notifier.clearUnfollowed(this, settings, services)
        dashboard.render()
        sheet?.update()
    }

    fun toggleMuted(name: String) = updateSettings { if (!it.muted.remove(name)) it.muted.add(name) }

    fun flash(message: String) {
        if (!ready || search?.isShowing == true || sheet?.isShowing == true) {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        } else {
            dashboard.flash(message)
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

    /* ---------- Keyboard shortcuts, for phones and tablets with a keyboard attached ---------- */

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!ready) return super.onKeyDown(keyCode, event)
        if ((event.isCtrlPressed || event.isMetaPressed) && keyCode == KeyEvent.KEYCODE_K) {
            openSearch()
            return true
        }
        if (event.isCtrlPressed || event.isMetaPressed || event.isAltPressed) return super.onKeyDown(keyCode, event)
        val row = dashboard.focusedRow()
        when (keyCode) {
            KeyEvent.KEYCODE_SLASH -> openSearch()
            KeyEvent.KEYCODE_J -> dashboard.moveFocus(1)
            KeyEvent.KEYCODE_K -> dashboard.moveFocus(-1)
            KeyEvent.KEYCODE_R -> {
                refresh(force = true, userAsked = true)
                flash("Refreshing statuses")
            }
            KeyEvent.KEYCODE_T -> toggleTheme(null)
            KeyEvent.KEYCODE_O -> if (row != null) openExternal(row.service.url) else return super.onKeyDown(keyCode, event)
            KeyEvent.KEYCODE_ESCAPE -> if (row != null && row.expanded) row.setExpanded(false, animate = true) else return super.onKeyDown(keyCode, event)
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    /* ---------- Crash report ---------- */

    /** Shown instead of the dashboard after a crash, so the report can be copied and sent. Plain views only. */
    private fun showCrash(report: String) {
        val pad = dp(16)
        val page = column().apply {
            setBackgroundColor(Color.WHITE)
            setPadding(pad, pad, pad, pad)
        }
        page.addView(text("Outage Map closed unexpectedly last time", 18f, Color.BLACK, Fonts.semibold))
        page.addView(text("Copy this report and send it to the developer, then tap Continue to open the app.",
                14f, 0xFF59636E.toInt()), lp().margins(top = dp(8)))
        val buttons = row()
        buttons.addView(Button(this).apply {
            text = "Copy report"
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
        buttons.addView(Button(this).apply {
            text = "Continue"
            setOnClickListener { recreate() }
        }, lp(WRAP, WRAP).margins(start = dp(8)))
        page.addView(buttons, lp().margins(top = dp(12)))
        val scroll = ScrollView(this)
        scroll.addView(text(report, 12f, Color.BLACK, Fonts.mono).apply { setTextIsSelectable(true) })
        page.addView(scroll, lp(MATCH, 0, 1f).margins(top = dp(12)))
        setContentView(page)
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
        dashboard.render()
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
