package com.outagemap.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import java.text.DateFormat
import java.util.Date

/**
 * One service in the "All services" list: a two-line item (logo, name, status) in a segmented
 * group. Tapping it opens the details in place: what the status means, when it was checked,
 * its alerts, and the provider's status page.
 */
class ServiceRow(private val a: MainActivity, val service: ServiceInfo) {
    private val p = a.palette
    val view: LinearLayout = a.column()
    val trigger: LinearLayout = a.row()
    private var radii = a.segment(0, 1)
    private val fill: GradientDrawable = shape(p.card, radii)
    private val name = a.text(service.name, TypeScale.BODY_LARGE, p.onSurface)
    private val bellOff = a.getDrawable(R.drawable.lucide_bell_off)?.mutate()?.apply {
        setTint(p.onSurfaceVariant)
        setBounds(0, 0, a.dp(14), a.dp(14))
    }
    private val line = StatusLine(a, p)
    private val chevron = a.icon(R.drawable.lucide_chevron_down, 20, p.onSurfaceVariant)
    private var detail: Detail? = null
    private var animator: ValueAnimator? = null
    private var highlight: ValueAnimator? = null

    var expanded = false
        private set

    private var status: String? = null
    private var change: AlertRules.Change? = null
    private var checkedAt: Long? = null
    private var loadFailed = false
    private var following = true
    private var alertsOn = true

    init {
        view.background = fill
        trigger.minimumHeight = a.dp(72)
        trigger.setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
        trigger.isClickable = true
        trigger.isFocusable = true
        trigger.setOnClickListener { setExpanded(!expanded, animate = true) }
        trigger.addView(a.logoTile(service.name, p))

        val texts = a.column()
        // The name truncates; the bell-off mark stays right after it.
        name.setSingleLine()
        name.ellipsize = TextUtils.TruncateAt.END
        name.compoundDrawablePadding = a.dp(6)
        val nameBox = FrameLayout(a)
        nameBox.addView(name, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.START or Gravity.CENTER_VERTICAL))
        texts.addView(nameBox, lp())
        texts.addView(line.view, lp().margins(top = a.dp(2)))
        trigger.addView(texts, lp(0, WRAP, 1f).margins(start = a.dp(16)))
        trigger.addView(chevron, LinearLayout.LayoutParams(a.dp(20), a.dp(20)).margins(start = a.dp(12)))
        view.addView(trigger, lp())
        setCorners(radii)
    }

    /** Its place in the group decides its corners: round on the outside, small between items. */
    fun setCorners(r: FloatArray) {
        radii = r
        fill.cornerRadii = r
        trigger.background = RippleDrawable(csl(p.press), null, shape(Color.WHITE, r))
    }

    fun bind(status: String?, change: AlertRules.Change?, checkedAt: Long?, loadFailed: Boolean,
             following: Boolean, alertsOn: Boolean, now: Long) {
        this.status = status
        this.change = change
        this.checkedAt = checkedAt
        this.loadFailed = loadFailed
        this.following = following
        this.alertsOn = alertsOn
        name.setCompoundDrawablesRelative(null, null, if (following) null else bellOff, null)
        tick(now)
    }

    /** Time-dependent text, refreshed every second. */
    fun tick(now: Long) {
        line.bind(status, loadFailed, StatusMeta.rowNote(status, change, now))
        trigger.contentDescription = service.name + ", " + line.spoken + if (following) "" else ", alerts off"
        if (expanded) detail?.update(now)
    }

    /** A brief tint that shows where a jump from search or a notification landed. */
    fun flashHighlight() {
        highlight?.cancel()
        highlight = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1400
            interpolator = Motion.standard
            addUpdateListener {
                val t = it.animatedValue as Float
                // Up quickly, then back down slowly.
                val k = if (t < 0.2f) t / 0.2f else 1f - (t - 0.2f) / 0.8f
                fill.setColor(mix(p.card, p.secondaryContainer, k))
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = fill.setColor(p.card)
            })
            start()
        }
    }

    /**
     * Opens or closes the details. A tap animates; a jump from search or a notification is
     * instant, because mid-incident nobody wants to watch a glide.
     */
    fun setExpanded(value: Boolean, animate: Boolean) {
        if (value == expanded) return
        expanded = value
        val d = detail ?: Detail().also {
            detail = it
            it.root.visibility = View.GONE
            view.addView(it.root, lp())
        }
        if (value) d.update(System.currentTimeMillis())
        if (Build.VERSION.SDK_INT >= 30) trigger.stateDescription = if (value) "Expanded" else "Collapsed"
        animator?.cancel()
        val dv = d.root
        if (!animate || view.width == 0) {
            chevron.rotation = if (value) 180f else 0f
            dv.layoutParams.height = WRAP
            dv.alpha = 1f
            dv.visibility = if (value) View.VISIBLE else View.GONE
            dv.requestLayout()
            return
        }
        chevron.animate().rotation(if (value) 180f else 0f)
                .setStartDelay(0).setDuration(Motion.MEDIUM).setInterpolator(Motion.standard).start()
        val from: Int
        val to: Int
        if (value) {
            dv.visibility = View.VISIBLE
            dv.measure(View.MeasureSpec.makeMeasureSpec(view.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            from = 0
            to = dv.measuredHeight
        } else {
            from = dv.height
            to = 0
        }
        dv.layoutParams.height = from
        dv.requestLayout()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = Motion.MEDIUM
            interpolator = Motion.standard
            addUpdateListener {
                val t = it.animatedValue as Float
                dv.layoutParams.height = Math.round(from + (to - from) * t)
                dv.alpha = if (value) t else 1 - t
                dv.translationY = a.dpf(-8f) * (if (value) 1 - t else t)
                dv.requestLayout()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    dv.layoutParams.height = WRAP
                    dv.alpha = 1f
                    dv.translationY = 0f
                    if (!value) dv.visibility = View.GONE
                    dv.requestLayout()
                }
            })
            start()
        }
    }

    /** The details: what the status means, when it was checked, its alerts, and the provider's page. */
    private inner class Detail {
        val root: LinearLayout = a.column()
        private val hint = a.text("", TypeScale.BODY_MEDIUM, p.onSurfaceVariant)
        private val checked = a.text("", TypeScale.BODY_MEDIUM, p.onSurfaceVariant)
        private val alertRow = a.row()
        private val alertSub = a.text("", TypeScale.BODY_MEDIUM, p.onSurfaceVariant)
        private val alertSwitch = ToggleSwitch(a, p)
        private val time: DateFormat = DateFormat.getTimeInstance(DateFormat.SHORT)

        init {
            // Lined up with the name: 16dp padding, 40dp logo, 16dp gap.
            root.setPadding(a.dp(72), 0, a.dp(16), a.dp(16))
            root.addView(hint, lp())
            root.addView(checked, lp().margins(top = a.dp(4)))

            // The whole row flips the switch (or opens the settings when alerts are off).
            alertRow.minimumHeight = a.dp(56)
            alertRow.setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8))
            a.pressable(alertRow, p, 16, rounded(p.page, a.dpf(16f)))
            val texts = a.column()
            texts.addView(a.text("Alerts", TypeScale.TITLE_SMALL, p.onSurface))
            texts.addView(alertSub)
            alertRow.addView(texts, lp(0, WRAP, 1f))
            alertSwitch.isClickable = false
            alertSwitch.isFocusable = false
            alertSwitch.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            alertRow.addView(alertSwitch, lp(WRAP, WRAP).margins(start = a.dp(16)))
            alertRow.setOnClickListener { if (alertsOn) a.toggleMuted(service.name) else a.openSettings() }
            accessibleAs(alertRow, Switch::class.java.name) { alertsOn && following }
            root.addView(alertRow, lp().margins(top = a.dp(12)))

            val open = a.button("Open status page", p, ButtonStyle.TONAL, R.drawable.lucide_arrow_up_right).apply {
                contentDescription = "Open status page for ${service.name}, ${service.host()}"
                setOnClickListener { a.openExternal(service.url) }
            }
            root.addView(open, lp(WRAP, WRAP).margins(top = a.dp(8)))
        }

        fun update(now: Long) {
            val s = status
            hint.text = when {
                s != null -> StatusMeta.hint(s)
                loadFailed -> "Statuses couldn't be loaded. Open the status page to check it directly."
                else -> "Waiting for the first check."
            }
            checked.setTextIfChanged(checkedAt?.let { "Checked ${StatusMeta.relativeTime(it, now)}, at ${time.format(Date(it))}, from ${service.host()}" }
                    ?: "Not checked yet. Source: ${service.host()}")
            if (alertsOn) {
                alertSub.text = if (following) "On. You'll get an alert if ${service.name} has a problem." else "Off for ${service.name}."
                alertSwitch.visibility = View.VISIBLE
                alertSwitch.setChecked(following, alertSwitch.isAttachedToWindow && root.visibility == View.VISIBLE)
            } else {
                alertSub.text = "Notifications are off. Tap to turn them on."
                alertSwitch.visibility = View.GONE
            }
        }
    }
}
