package com.outagemap.app

import android.view.View
import android.widget.ImageView

private typealias WC = Tokens.Color

/**
 * The services you follow: the ones that alert. Following is the notification settings' follow
 * list (NotifySettings.muted holds the unfollowed ones), so this page and the alerts always agree.
 */
class WatchlistPage(private val a: MainActivity) : Page {
    override val frame = PageFrame(a, pullable = true)
    private val services = a.services
    private val count = a.text("", Tokens.Type.MONO_SM, WC.TEXT_MUTED)
    private val callout = Callout(a)
    private val followingHeader = SectionHeader(a, "Following")
    private val following = Group(a)
    private val followingEmpty = EmptyState(a)
    private val othersSection = a.column()
    private val othersHeader = SectionHeader(a, "Not following")
    private val others = Group(a)
    private val rows = LinkedHashMap<String, Pair<ServiceRow, ImageView>>()
    private var followingKey = ""
    private var othersKey = ""

    init {
        val col = frame.column
        val title = a.row()
        title.minimumHeight = a.dp(Tokens.Size.TOUCH)
        title.addView(a.text("Watchlist", Tokens.Type.SHEET_TITLE, WC.TEXT).heading())
        title.addView(count, lp(WRAP, WRAP).margins(start = a.dp(8)))
        col.addView(title, lp().margins(top = a.dp(Tokens.Space.SM)))
        col.addView(a.text("You get an alert when a service you follow has a problem. Services added in updates are followed automatically.",
                Tokens.Type.BODY_SM, WC.TEXT_SECONDARY), lp().margins(top = a.dp(2)))
        callout.hide()
        col.addView(callout.view, lp().margins(top = a.dp(Tokens.Space.GAP)))

        followingHeader.addAction(a.textAction("Unfollow all") {
            val before = a.settings.muted.toSet()
            a.updateSettings { s ->
                s.muted.clear()
                s.muted.addAll(services.map { it.name })
            }
            a.flash("Unfollowed every service", "Undo") { a.updateSettings { s -> s.muted.clear(); s.muted.addAll(before) } }
        })
        col.addView(followingHeader.view, lp().margins(top = a.dp(Tokens.Space.SM)))
        col.addView(following.view, lp())
        col.addView(followingEmpty.view, lp())

        othersHeader.addAction(a.textAction("Follow all") {
            val before = a.settings.muted.toSet()
            a.updateSettings { it.muted.clear() }
            a.flash("Following every service", "Undo") { a.updateSettings { s -> s.muted.clear(); s.muted.addAll(before) } }
        })
        othersSection.addView(othersHeader.view, lp())
        othersSection.addView(others.view, lp())
        col.addView(othersSection, lp().margins(top = a.dp(Tokens.Space.SM)))

        for (s in services) {
            val mark = a.iconButton(R.drawable.lucide_bookmark, WC.TEXT_MUTED, "Follow ${s.name}", 18, 44)
            mark.setOnClickListener {
                val wasFollowing = !a.settings.isMuted(s.name)
                Haptics.toggle(it, !wasFollowing)
                a.toggleMuted(s.name)
                a.flash(if (wasFollowing) "Unfollowed ${s.name}" else "Following ${s.name}", "Undo") { a.toggleMuted(s.name) }
            }
            val row = ServiceRow(a, s, card = false, trailing = mark)
            rows[s.name] = row to mark
        }
    }

    override fun render() {
        val snap = a.snapshot
        val statuses = snap?.services
        val changes = snap?.changes ?: emptyMap()
        val failed = a.error != null && statuses == null
        val settings = a.settings
        val now = System.currentTimeMillis()

        val followed = services.filter { !settings.isMuted(it.name) }
                .sortedBy { ServiceFilter.severityRank(statuses?.get(it.name)) } // stable: catalog order within a status
        val unfollowed = services.filter { settings.isMuted(it.name) }
        count.text = "${followed.size}/${services.size}"
        followingHeader.setCount(followed.size)
        othersHeader.setCount(unfollowed.size)

        when {
            !settings.enabled -> callout.show(R.drawable.lucide_bell_off, WC.DEGRADED, "Alerts are off",
                    "Your watchlist is kept, but nothing alerts until you turn alerts back on.", "Turn on") {
                a.updateSettings { it.enabled = true }
                if (a.device.permission != MainActivity.PERMISSION_GRANTED) a.requestNotificationPermission()
            }
            a.device.permission != MainActivity.PERMISSION_GRANTED -> callout.show(R.drawable.lucide_bell_off, WC.OUTAGE,
                    "Notifications are blocked", "Android won't show alerts for this watchlist until you allow them.",
                    if (a.device.permission == MainActivity.PERMISSION_BLOCKED) "Open settings" else "Allow") { a.requestNotificationPermission() }
            else -> callout.hide()
        }

        val fk = followed.joinToString("|") { it.name }
        if (fk != followingKey) {
            followingKey = fk
            following.setRows(followed.map { rows.getValue(it.name).first.view })
        }
        val ok = unfollowed.joinToString("|") { it.name }
        if (ok != othersKey) {
            othersKey = ok
            others.setRows(unfollowed.map { rows.getValue(it.name).first.view })
        }
        following.view.visibility = if (followed.isEmpty()) View.GONE else View.VISIBLE
        if (followed.isEmpty()) {
            followingEmpty.show(R.drawable.lucide_bookmark, WC.TEXT_SECONDARY, "Your watchlist is empty",
                    "Follow services to get an alert when they have a problem.", "Follow all") { a.updateSettings { it.muted.clear() } }
        } else {
            followingEmpty.hide()
        }
        othersSection.visibility = if (unfollowed.isEmpty()) View.GONE else View.VISIBLE

        for (s in services) {
            val (row, mark) = rows.getValue(s.name)
            val on = !settings.isMuted(s.name)
            mark.setImageSafely(if (on) R.drawable.lucide_bookmark_check else R.drawable.lucide_bookmark)
            mark.imageTintList = csl(if (on) WC.TEXT else WC.TEXT_MUTED)
            mark.contentDescription = if (on) "Unfollow ${s.name}" else "Follow ${s.name}"
            mark.tooltipText = mark.contentDescription
            row.bind(statuses?.get(s.name), changes[s.name], failed, now)
        }
    }

    override fun tick(now: Long) {
        for ((row, _) in rows.values) if (row.view.isShown) row.tick(now)
    }

    override fun focusables(): List<View> = rows.values.map { it.first.view }.filter { it.isShown }
}
