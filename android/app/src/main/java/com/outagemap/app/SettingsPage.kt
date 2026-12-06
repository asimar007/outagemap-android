package com.outagemap.app

import android.view.View
import android.widget.Switch
import android.widget.TextView

private typealias StC = Tokens.Color

/**
 * Notification settings and what the app is: the main alerts switch, what to alert about, how
 * often to check in the background, a test notification, and the about section. Everything
 * under the main switch is dimmed and disabled while alerts are off.
 */
class SettingsPage(private val a: MainActivity) : Page {
    override val frame = PageFrame(a, pullable = false)
    private val permission = Callout(a)
    private val battery = Callout(a)

    private val mainRow = SettingRow(a, "Service alerts", "")
    private val mainSwitch = ToggleSwitch(a)
    private val dependent = a.column()
    private var dependentOn: Boolean? = null

    private val degradedDot = RadioDot(a)
    private val outageDot = RadioDot(a)
    private val maintenanceSwitch = ToggleSwitch(a)
    private val recoverySwitch = ToggleSwitch(a)
    private val intervals = listOf(15, 30, 60)
    private val interval = Segmented(a, listOf("15 min", "30 min", "1 hour")) { i ->
        a.updateSettings { it.intervalMinutes = intervals[i] }
    }
    private val followRow = SettingRow(a, "Followed services", "")
    private val about: TextView = a.text("", Tokens.Type.CAPTION, StC.TEXT_MUTED)

    init {
        val col = frame.column
        val title = a.row()
        title.minimumHeight = a.dp(Tokens.Size.TOUCH)
        title.addView(a.text("Settings", Tokens.Type.SHEET_TITLE, StC.TEXT).heading())
        col.addView(title, lp().margins(top = a.dp(Tokens.Space.SM)))

        // Shown only when Android won't let alerts through.
        permission.hide()
        col.addView(permission.view, lp().margins(top = a.dp(Tokens.Space.XS)))

        col.addView(a.groupLabel("Notifications").apply { setPadding(paddingLeft, a.dp(Tokens.Space.GAP), paddingRight, paddingBottom) })
        val main = Group(a)
        mainRow.setEnd(mainSwitch)
        mainRow.view.setOnClickListener {
            val next = !a.settings.enabled
            Haptics.toggle(it, next)
            a.updateSettings { s -> s.enabled = next }
            if (next && a.device.permission == MainActivity.PERMISSION_PROMPT) a.requestNotificationPermission()
        }
        accessibleAs(mainRow.view, Switch::class.java.name) { a.settings.enabled }
        main.add(mainRow.view)
        col.addView(main.view, lp())

        // Everything below depends on the main switch.
        dependent.addView(a.groupLabel("Alert me about"))
        val severity = Group(a)
        severity.add(radio(degradedDot, "Outages and degraded performance", "Any problem a status page reports.") {
            a.updateSettings { it.minSeverity = NotifySettings.SEVERITY_DEGRADED }
        })
        severity.add(radio(outageDot, "Major outages only", "Skip slowdowns and partial failures.") {
            a.updateSettings { it.minSeverity = NotifySettings.SEVERITY_OUTAGE }
        })
        dependent.addView(severity.view, lp())
        val extras = Group(a)
        extras.add(toggle(maintenanceSwitch, "Scheduled maintenance", "When a provider starts planned work.") {
            a.updateSettings { it.maintenance = !it.maintenance }
        })
        extras.add(toggle(recoverySwitch, "Recoveries", "When a service is operational again.") {
            a.updateSettings { it.recovery = !it.recovery }
        })
        dependent.addView(extras.view, lp().margins(top = a.dp(Tokens.Space.SM)))

        dependent.addView(a.groupLabel("Background checks"))
        dependent.addView(interval.view, lp())
        dependent.addView(a.text("How often Android checks for you while the app is closed. While it's open, it checks every minute.",
                Tokens.Type.CAPTION, StC.TEXT_MUTED).apply { setPadding(a.dp(4), 0, a.dp(4), 0) }, lp().margins(top = a.dp(8)))

        // Battery: only when Android may hold background checks back.
        battery.hide()
        dependent.addView(battery.view, lp().margins(top = a.dp(Tokens.Space.GAP)))

        val tools = Group(a)
        val test = SettingRow(a, "Send test notification", "Check that alerts reach this phone.",
                a.icon(R.drawable.lucide_send, Tokens.Size.ICON_SM, StC.TEXT_SECONDARY))
        test.view.setOnClickListener { test() }
        accessibleAsButton(test.view)
        tools.add(test.view)
        followRow.setEnd(a.icon(R.drawable.lucide_chevron_right, Tokens.Size.ICON_SM, StC.TEXT_MUTED))
        followRow.view.setOnClickListener { a.selectTab(AppShell.TAB_WATCHLIST) }
        accessibleAsButton(followRow.view)
        tools.add(followRow.view)
        dependent.addView(tools.view, lp().margins(top = a.dp(Tokens.Space.SECTION)))
        col.addView(dependent, lp())

        // About.
        col.addView(a.groupLabel("About"))
        val info = Group(a)
        info.add(infoRow("Version", "${BuildInfo.VERSION_NAME} (${BuildInfo.VERSION_CODE})"))
        info.add(infoRow("Services", a.services.size.toString()))
        info.add(infoRow("Account", "None needed"))
        col.addView(info.view, lp())
        about.setPadding(a.dp(4), 0, a.dp(4), 0)
        col.addView(about, lp().margins(top = a.dp(Tokens.Space.GAP)))
        col.addView(a.text("The checks run on this phone and read each provider's official status page directly. " +
                "Nothing about you is sent anywhere, and there is no account. " +
                "A status page that doesn't answer never triggers an alert.", Tokens.Type.CAPTION, StC.TEXT_MUTED).apply {
            setPadding(a.dp(4), 0, a.dp(4), 0)
        }, lp().margins(top = a.dp(8)))
        col.addView(a.text("Free and open source, no signup. Built by Asim.", Tokens.Type.CAPTION, StC.TEXT_MUTED).apply {
            setPadding(a.dp(4), 0, a.dp(4), 0)
        }, lp().margins(top = a.dp(8)))
    }

    private fun infoRow(key: String, value: String): View {
        val row = a.row()
        row.minimumHeight = a.dp(44)
        row.setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10))
        row.addView(a.text(key, Tokens.Type.BODY_SM, StC.TEXT_SECONDARY), lp(0, WRAP, 1f))
        row.addView(a.text(value, Tokens.Type.MONO, StC.TEXT))
        return row
    }

    private fun radio(dot: RadioDot, title: String, subtitle: String, onTap: () -> Unit): View {
        val row = SettingRow(a, title, subtitle, dot)
        row.view.setOnClickListener {
            if (!dot.checked) Haptics.tick(it)
            onTap()
        }
        accessibleAs(row.view, android.widget.RadioButton::class.java.name) { dot.checked }
        return row.view
    }

    private fun toggle(switch: ToggleSwitch, title: String, subtitle: String, onTap: () -> Unit): View {
        val row = SettingRow(a, title, subtitle)
        row.setEnd(switch)
        row.view.setOnClickListener {
            Haptics.toggle(it, !switch.isChecked)
            onTap()
        }
        accessibleAs(row.view, Switch::class.java.name) { switch.isChecked }
        return row.view
    }

    override fun render() {
        val s = a.settings
        val d = a.device
        val blocked = d.permission != MainActivity.PERMISSION_GRANTED
        val denied = d.permission == MainActivity.PERMISSION_BLOCKED
        if (blocked && s.enabled) {
            permission.show(R.drawable.lucide_bell_off, StC.OUTAGE,
                    if (denied) "Notifications are turned off" else "Allow notifications",
                    if (denied) "Notifications are off for Outage Map in Android settings, so alerts can't reach this phone."
                    else "Outage Map needs permission to show notifications.",
                    if (denied) "Open settings" else "Allow") { a.requestNotificationPermission() }
        } else {
            permission.hide()
        }

        val shown = frame.view.isShown
        mainSwitch.setChecked(s.enabled, shown)
        mainRow.setSubtitle(if (s.enabled) "On for the services you follow." else "Off. No background checks run.")
        if (dependentOn != s.enabled) {
            val first = dependentOn == null
            dependentOn = s.enabled
            dependent.setEnabledDeep(s.enabled)
            val alpha = if (s.enabled) 1f else 0.4f
            if (first || !shown) dependent.alpha = alpha
            else dependent.animate().alpha(alpha).setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.standard).start()
        }
        degradedDot.checked = s.minSeverity == NotifySettings.SEVERITY_DEGRADED
        outageDot.checked = s.minSeverity == NotifySettings.SEVERITY_OUTAGE
        maintenanceSwitch.setChecked(s.maintenance, shown)
        recoverySwitch.setChecked(s.recovery, shown)
        interval.select(intervals.indexOf(s.intervalMinutes))

        if (d.backgroundRestricted) {
            battery.show(R.drawable.lucide_battery_warning, StC.DEGRADED, "Alerts may arrive late",
                    "Battery optimization can hold background checks back for hours.", "Allow background checks") { a.requestBackgroundAccess() }
        } else {
            battery.hide()
        }
        val followed = a.services.count { !s.isMuted(it.name) }
        followRow.setSubtitle("$followed of ${a.services.size} followed")
        about.text = StatusMeta.footerNote(if (s.enabled) s.intervalMinutes else 0)
    }

    private fun test() {
        if (a.device.permission != MainActivity.PERMISSION_GRANTED) {
            a.requestNotificationPermission()
            return
        }
        a.flash(if (Notifier.postTest(a)) "Test notification sent" else "Android blocked the test notification")
    }
}
