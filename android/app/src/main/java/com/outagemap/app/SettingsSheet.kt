package com.outagemap.app

import android.animation.ValueAnimator
import android.app.Dialog
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.CheckBox
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.Switch
import android.widget.TextView

/**
 * Notification settings, as a bottom sheet: it slides up over a scrim, and a drag on its
 * handle (or a tap on the scrim, or Back) puts it away.
 */
class SettingsSheet(private val a: MainActivity) : Dialog(a, R.style.SheetTheme) {
    private val p = a.palette
    private val root = FrameLayout(a)
    private val scrim = View(a)
    private val sheet = a.column()
    private val dragArea = a.column()
    private val insets = Rect()
    private val scroll = MaxHeightScrollView(a) { maxBodyHeight() }
    private var closing = false

    private val permText = a.text("", TypeScale.BODY_MEDIUM, p.onContainer(Status.OUTAGE))
    private val permButton = a.button("", p, ButtonStyle.FILLED)
    private val permCard = a.column()

    private val mainCard = a.row()
    private val mainFill = rounded(p.cardHigh, a.dpf(28f))
    private val mainTitle = a.text("Service alerts", TypeScale.TITLE_MEDIUM, p.onSurface)
    private val mainSub = a.text("", TypeScale.BODY_MEDIUM, p.onSurfaceVariant)
    private val mainSwitch = ToggleSwitch(a, p)
    private var mainOn: Boolean? = null
    private var mainAnim: ValueAnimator? = null

    private val group = a.column()
    private var groupOn: Boolean? = null
    private val radioDegraded = RadioButton(a)
    private val radioOutage = RadioButton(a)
    private val checkMaintenance = CheckBox(a)
    private val checkRecovery = CheckBox(a)
    private val segments = ArrayList<Triple<Int, TextView, GradientDrawable>>()
    private val batteryCard = a.column()
    private val followCount = a.text("", TypeScale.BODY_MEDIUM, p.onSurfaceVariant)
    private val serviceChecks = LinkedHashMap<String, CheckBox>()

    init {
        // Scrim: tap to close.
        scrim.setBackgroundColor(p.scrim)
        scrim.alpha = 0f
        scrim.setOnClickListener { dismiss() }
        scrim.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        root.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))

        // The sheet: page-coloured, 28dp top corners, at most 640dp wide.
        sheet.background = shape(p.page, corners(a.dpf(28f), 0f))
        sheet.isClickable = true // touches on the sheet never reach the scrim
        val width = if (a.resources.configuration.screenWidthDp > 640) a.dp(640) else MATCH
        root.addView(sheet, FrameLayout.LayoutParams(width, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))

        // Drag handle and title: drag down to close.
        val handleBox = FrameLayout(a)
        handleBox.addView(View(a).apply {
            background = rounded(withAlpha(p.onSurfaceVariant, 0.4f), a.dpf(2f))
        }, FrameLayout.LayoutParams(a.dp(32), a.dp(4), Gravity.CENTER))
        handleBox.contentDescription = "Close notification settings"
        handleBox.setOnClickListener { dismiss() } // for screen readers; a touch drags instead
        dragArea.addView(handleBox, lp(MATCH, a.dp(36)))
        val title = a.text("Notifications", TypeScale.TITLE_LARGE, p.onSurface).apply {
            setPadding(a.dp(24), 0, a.dp(24), a.dp(12))
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        }
        dragArea.addView(title, lp())
        dragArea.setOnTouchListener(DragToClose())
        sheet.addView(dragArea, lp())

        val body = a.column().apply { setPadding(a.dp(16), a.dp(4), a.dp(16), a.dp(24)) }
        scroll.clipToPadding = false
        scroll.addView(body, ViewGroup.LayoutParams(MATCH, WRAP))
        sheet.addView(scroll, lp())
        build(body)

        setContentView(root)
        window?.apply {
            setLayout(MATCH, MATCH)
            setWindowAnimations(0)
            edgeToEdge(p.dark)
        }
        root.setOnApplyWindowInsetsListener { _, wi ->
            insets.set(barInsets(wi))
            sheet.setPadding(insets.left, 0, insets.right, insets.bottom)
            scroll.requestLayout()
            wi
        }
    }

    private fun build(body: LinearLayout) {
        body.addView(a.text("Get an alert on this phone when a service you follow goes down, even while the app is closed.",
                TypeScale.BODY_MEDIUM, p.onSurfaceVariant).apply { setPadding(a.dp(8), 0, a.dp(8), 0) })

        // Permission: shown only when Android won't let alerts through.
        permCard.background = rounded(p.container(Status.OUTAGE), a.dpf(20f))
        permCard.setPadding(a.dp(16), a.dp(16), a.dp(16), a.dp(8))
        val permTop = a.row(Gravity.TOP)
        permTop.addView(a.icon(R.drawable.lucide_bell_off, 20, p.onContainer(Status.OUTAGE)))
        permTop.addView(permText, lp(0, WRAP, 1f).margins(start = a.dp(12)))
        permCard.addView(permTop, lp())
        permButton.setOnClickListener { a.requestNotificationPermission() }
        permCard.addView(permButton, lp(WRAP, WRAP).margins(start = a.dp(20), top = a.dp(4)))
        body.addView(permCard, lp().margins(top = a.dp(16)))

        // The main switch: one big card that turns every alert on or off.
        mainCard.minimumHeight = a.dp(80)
        mainCard.setPadding(a.dp(24), a.dp(12), a.dp(20), a.dp(12))
        ripple(mainCard, p.press, mainFill, rounded(Color.WHITE, a.dpf(28f)))
        mainCard.isClickable = true
        mainCard.isFocusable = true
        val mainTexts = a.column()
        mainTexts.addView(mainTitle)
        mainTexts.addView(mainSub)
        mainCard.addView(mainTexts, lp(0, WRAP, 1f))
        mainSwitch.isClickable = false
        mainSwitch.isFocusable = false
        mainSwitch.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        mainCard.addView(mainSwitch, lp(WRAP, WRAP).margins(start = a.dp(16)))
        mainCard.setOnClickListener { a.updateSettings { it.enabled = !it.enabled } }
        accessibleAs(mainCard, Switch::class.java.name) { a.settings.enabled }
        body.addView(mainCard, lp().margins(top = a.dp(16)))

        // Everything below is disabled while alerts are off.
        group.addView(label("Alert me about"))
        val options = a.column()
        options.addView(choice(radioDegraded, "Outages and degraded performance", "Any problem a status page reports.", 0, 4) {
            a.updateSettings { it.minSeverity = NotifySettings.SEVERITY_DEGRADED }
        }, lp())
        options.addView(choice(radioOutage, "Major outages only", "Skip slowdowns and partial failures.", 1, 4) {
            a.updateSettings { it.minSeverity = NotifySettings.SEVERITY_OUTAGE }
        }, lp().margins(top = a.dp(2)))
        options.addView(choice(checkMaintenance, "Scheduled maintenance", "When a provider starts planned work.", 2, 4) {
            a.updateSettings { it.maintenance = !it.maintenance }
        }, lp().margins(top = a.dp(2)))
        options.addView(choice(checkRecovery, "Recoveries", "When a service is operational again.", 3, 4) {
            a.updateSettings { it.recovery = !it.recovery }
        }, lp().margins(top = a.dp(2)))
        group.addView(options, lp())

        group.addView(label("Check in the background every"))
        val segmented = a.row()
        val choices = listOf(15 to "15 min", 30 to "30 min", 60 to "1 hour")
        choices.forEachIndexed { i, (minutes, text) ->
            val r = a.dpf(20f)
            val radii = when (i) {
                0 -> floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
                choices.size - 1 -> floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
                else -> FloatArray(8)
            }
            val fill = shape(withAlpha(p.secondaryContainer, 0f), radii, p.outline, a.dp(1))
            val t = a.text(text, TypeScale.LABEL_LARGE, p.onSurface).apply {
                gravity = Gravity.CENTER
                compoundDrawablePadding = a.dp(6)
                setPadding(a.dp(8), 0, a.dp(8), 0)
                setOnClickListener { a.updateSettings { it.intervalMinutes = minutes } }
            }
            ripple(t, p.press, fill, shape(Color.WHITE, radii))
            accessibleAs(t, android.widget.RadioButton::class.java.name) { a.settings.intervalMinutes == minutes }
            segments.add(Triple(minutes, t, fill))
            segmented.addView(t, lp(0, a.dp(40), 1f).margins(start = if (i > 0) -a.dp(1) else 0))
        }
        group.addView(segmented, lp().margins(start = a.dp(4), end = a.dp(4)))
        group.addView(a.text("While the app is open it checks every minute.", TypeScale.BODY_SMALL, p.onSurfaceVariant).apply {
            setPadding(a.dp(8), 0, a.dp(8), 0)
        }, lp().margins(top = a.dp(8)))

        // Battery: only when Android may hold background checks back.
        batteryCard.background = rounded(p.container(Status.DEGRADED), a.dpf(20f))
        batteryCard.setPadding(a.dp(16), a.dp(16), a.dp(16), a.dp(8))
        val batteryTop = a.row(Gravity.TOP)
        batteryTop.addView(a.icon(R.drawable.lucide_battery_warning, 20, p.onContainer(Status.DEGRADED)))
        batteryTop.addView(a.text("Battery optimization can hold background checks back for hours, so alerts may arrive late.",
                TypeScale.BODY_MEDIUM, p.onContainer(Status.DEGRADED)), lp(0, WRAP, 1f).margins(start = a.dp(12)))
        batteryCard.addView(batteryTop, lp())
        batteryCard.addView(a.button("Allow background checks", p, ButtonStyle.FILLED).apply {
            setOnClickListener { a.requestBackgroundAccess() }
        }, lp(WRAP, WRAP).margins(start = a.dp(20), top = a.dp(4)))
        group.addView(batteryCard, lp().margins(top = a.dp(16)))

        // Services to follow, by category.
        val servicesHead = a.row()
        servicesHead.setPadding(a.dp(8), a.dp(24), 0, a.dp(4))
        val headTexts = a.column()
        headTexts.addView(a.text("Services", TypeScale.TITLE_SMALL, p.primary))
        headTexts.addView(followCount)
        servicesHead.addView(headTexts, lp(0, WRAP, 1f))
        servicesHead.addView(a.link("Follow all", p) { a.updateSettings { it.muted.clear() } })
        servicesHead.addView(a.link("Unfollow all", p) {
            a.updateSettings { s ->
                s.muted.clear()
                s.muted.addAll(a.services.map { it.name })
            }
        })
        group.addView(servicesHead, lp())
        for ((category, items) in a.services.groupBy { it.category }) {
            group.addView(a.text(category, TypeScale.BODY_SMALL, p.onSurfaceVariant).apply {
                setPadding(a.dp(8), a.dp(12), a.dp(8), a.dp(6))
            }, lp())
            items.forEachIndexed { i, s ->
                val row = a.row()
                row.minimumHeight = a.dp(56)
                row.setPadding(a.dp(16), a.dp(8), a.dp(8), a.dp(8))
                pressableShape(row, p.card, a.segment(i, items.size), p.press)
                row.addView(a.logoTile(s.name, p, 32, 18))
                row.addView(a.text(s.name, TypeScale.BODY_LARGE, p.onSurface).apply {
                    setSingleLine()
                    ellipsize = TextUtils.TruncateAt.END
                }, lp(0, WRAP, 1f).margins(start = a.dp(16)))
                val check = CheckBox(a)
                styleControl(check)
                row.addView(check)
                row.setOnClickListener { a.toggleMuted(s.name) }
                accessibleAs(row, CheckBox::class.java.name) { check.isChecked }
                row.contentDescription = "Follow ${s.name}"
                serviceChecks[s.name] = check
                group.addView(row, lp().margins(top = if (i > 0) a.dp(2) else 0))
            }
        }
        body.addView(group, lp())

        body.addView(a.button("Send test notification", p, ButtonStyle.TONAL, R.drawable.lucide_send).apply {
            setOnClickListener { test() }
        }, lp(WRAP, WRAP).margins(top = a.dp(24)))
        body.addView(a.text("The checks run on this phone and read each provider's official status page directly. " +
                "Nothing about you is sent anywhere, and there is no account. " +
                "A status page that doesn't answer never triggers an alert.", TypeScale.BODY_SMALL, p.onSurfaceVariant).apply {
            setPadding(a.dp(8), 0, a.dp(8), 0)
        }, lp().margins(top = a.dp(16)))
    }

    private fun label(text: String): TextView =
        a.text(text, TypeScale.TITLE_SMALL, p.primary).apply {
            setPadding(a.dp(8), a.dp(24), a.dp(8), a.dp(8))
            if (android.os.Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        }

    /** The tallest the body may be: the sheet stops a little below the status bar. */
    private fun maxBodyHeight(): Int {
        val h = if (root.height > 0) root.height else a.resources.displayMetrics.heightPixels
        val header = if (dragArea.height > 0) dragArea.height else a.dp(84)
        return maxOf(a.dp(160), h - insets.top - insets.bottom - header - a.dp(48))
    }

    fun open() {
        update()
        show()
    }

    override fun show() {
        closing = false
        super.show()
        sheet.visibility = View.INVISIBLE
        scrim.alpha = 0f
        sheet.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                sheet.viewTreeObserver.removeOnPreDrawListener(this)
                sheet.translationY = sheet.height.toFloat()
                sheet.visibility = View.VISIBLE
                sheet.animate().translationY(0f).setStartDelay(0).setDuration(Motion.LONG).setInterpolator(Motion.enter).start()
                scrim.animate().alpha(1f).setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.standard).start()
                return true
            }
        })
    }

    /** Slides away, then closes. */
    override fun dismiss() {
        if (!isShowing) return
        if (closing) return
        closing = true
        sheet.animate().translationY(sheet.height.toFloat()).setStartDelay(0).setDuration(250).setInterpolator(Motion.exit)
                .withEndAction { dismissNow() }.start()
        scrim.animate().alpha(0f).setStartDelay(0).setDuration(250).setInterpolator(Motion.standard).start()
    }

    /** Closes at once (the activity is going away). */
    fun dismissNow() {
        sheet.animate().cancel()
        scrim.animate().cancel()
        closing = false
        if (isShowing) {
            try {
                super.dismiss()
            } catch (e: IllegalArgumentException) {
                // The window was already gone.
            }
        }
    }

    /** Drag the handle or title down; let go past a quarter of the sheet, or flick, to close. */
    private inner class DragToClose : View.OnTouchListener {
        private var downY = 0f
        private var tracker: VelocityTracker? = null

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            if (closing) return true
            val raw = MotionEvent.obtain(e).apply { setLocation(e.rawX, e.rawY) }
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = e.rawY
                    tracker?.recycle()
                    tracker = VelocityTracker.obtain().also { it.addMovement(raw) }
                    sheet.animate().cancel()
                }
                MotionEvent.ACTION_MOVE -> {
                    tracker?.addMovement(raw)
                    val dy = maxOf(0f, e.rawY - downY)
                    sheet.translationY = dy
                    scrim.alpha = 1f - (dy / maxOf(1, sheet.height)).coerceIn(0f, 1f)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    tracker?.addMovement(raw)
                    tracker?.computeCurrentVelocity(1000)
                    val velocity = tracker?.yVelocity ?: 0f
                    tracker?.recycle()
                    tracker = null
                    if (sheet.translationY > sheet.height * 0.25f || velocity > a.dpf(1000f)) {
                        dismiss()
                    } else {
                        sheet.animate().translationY(0f).setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.enter).start()
                        scrim.animate().alpha(1f).setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.standard).start()
                    }
                }
            }
            raw.recycle()
            return true
        }
    }

    /** Re-reads the settings and the phone's permission and battery state. */
    fun update() {
        val s = a.settings
        val d = a.device
        val blocked = d.permission != MainActivity.PERMISSION_GRANTED
        val denied = d.permission == MainActivity.PERMISSION_BLOCKED
        permCard.visibility = if (blocked) View.VISIBLE else View.GONE
        permText.text = if (denied) "Notifications are turned off for Outage Map in Android settings."
                else "Outage Map needs permission to show notifications."
        permButton.text = if (denied) "Open settings" else "Allow notifications"

        setMain(s.enabled)
        if (groupOn != s.enabled) {
            val first = groupOn == null
            groupOn = s.enabled
            group.setEnabledDeep(s.enabled)
            val alpha = if (s.enabled) 1f else 0.38f
            if (first || !isShowing) group.alpha = alpha
            else group.animate().alpha(alpha).setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.standard).start()
        }

        radioDegraded.isChecked = s.minSeverity == NotifySettings.SEVERITY_DEGRADED
        radioOutage.isChecked = s.minSeverity == NotifySettings.SEVERITY_OUTAGE
        checkMaintenance.isChecked = s.maintenance
        checkRecovery.isChecked = s.recovery
        for ((minutes, t, fill) in segments) {
            val active = s.intervalMinutes == minutes
            fill.setColor(if (active) p.secondaryContainer else withAlpha(p.secondaryContainer, 0f))
            t.setTextColor(if (active) p.onSecondaryContainer else p.onSurface)
            t.setCompoundDrawablesRelative(if (active) check(p.onSecondaryContainer) else null, null, null, null)
        }
        batteryCard.visibility = if (d.backgroundRestricted) View.VISIBLE else View.GONE

        val followed = a.services.count { !s.isMuted(it.name) }
        followCount.text = "$followed of ${a.services.size} followed"
        for ((name, box) in serviceChecks) box.isChecked = !s.isMuted(name)
    }

    /** The main switch card fills with the accent colour when alerts are on. */
    private fun setMain(on: Boolean) {
        if (mainOn == on) return
        val first = mainOn == null
        mainOn = on
        mainSub.text = if (on) "On for the services you follow." else "Off. No background checks run."
        mainSwitch.setChecked(on, !first && isShowing)
        val toFill = if (on) p.primaryContainer else p.cardHigh
        val toTitle = if (on) p.onPrimaryContainer else p.onSurface
        val toSub = if (on) p.onPrimaryContainer else p.onSurfaceVariant
        mainAnim?.cancel()
        if (first || !isShowing) {
            mainFill.setColor(toFill)
            mainTitle.setTextColor(toTitle)
            mainSub.setTextColor(toSub)
            return
        }
        val fromFill = if (on) p.cardHigh else p.primaryContainer
        val fromTitle = mainTitle.currentTextColor
        val fromSub = mainSub.currentTextColor
        mainAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.MEDIUM
            interpolator = Motion.standard
            addUpdateListener {
                val t = it.animatedValue as Float
                mainFill.setColor(mix(fromFill, toFill, t))
                mainTitle.setTextColor(mix(fromTitle, toTitle, t))
                mainSub.setTextColor(mix(fromSub, toSub, t))
            }
            start()
        }
    }

    private fun check(tint: Int) = a.getDrawable(R.drawable.lucide_check)?.mutate()?.apply {
        setTint(tint)
        setBounds(0, 0, a.dp(18), a.dp(18))
    }

    private fun test() {
        if (a.device.permission != MainActivity.PERMISSION_GRANTED) {
            a.requestNotificationPermission()
            return
        }
        a.flash(if (Notifier.postTest(a)) "Test notification sent" else "Android blocked the test notification")
    }

    /** A radio or checkbox list item in a segmented group; the whole row is the touch target. */
    private fun choice(control: CompoundButton, title: String, hint: String?, index: Int, count: Int, onTap: () -> Unit): LinearLayout {
        styleControl(control)
        val row = a.row()
        row.minimumHeight = a.dp(64)
        row.setPadding(a.dp(8), a.dp(8), a.dp(16), a.dp(8))
        pressableShape(row, p.card, a.segment(index, count), p.press)
        row.addView(control, lp(WRAP, WRAP))
        val texts = a.column()
        texts.addView(a.text(title, TypeScale.BODY_LARGE, p.onSurface))
        if (hint != null) texts.addView(a.text(hint, TypeScale.BODY_MEDIUM, p.onSurfaceVariant))
        row.addView(texts, lp(0, WRAP, 1f).margins(start = a.dp(4)))
        row.setOnClickListener { onTap() }
        accessibleAs(row, control.javaClass.name) { control.isChecked }
        return row
    }

    private fun styleControl(control: CompoundButton) {
        control.isClickable = false
        control.isFocusable = false
        control.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        control.buttonTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(p.primary, p.onSurfaceVariant))
    }
}
