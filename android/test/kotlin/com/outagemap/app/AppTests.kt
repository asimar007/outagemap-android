package com.outagemap.app

import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.exitProcess
import org.json.JSONObject

/** Plain tests (no JUnit needed). Run by scripts/test-android.sh. */
object AppTests {
    private var passed = 0
    private val failures = ArrayList<String>()

    private fun check(name: String, ok: Boolean) {
        if (ok) passed++ else failures.add(name)
    }

    private fun eq(name: String, expected: Any?, actual: Any?) {
        if (expected == actual) passed++ else failures.add("$name\n      expected: $expected\n      actual:   $actual")
    }

    @JvmStatic
    fun main(args: Array<String>) {
        alertRules()
        settings()
        snapshot()
        notificationText()
        checker()
        screen()
        filters()
        catalog(args.getOrNull(0))

        println("$passed passed, ${failures.size} failed")
        for (f in failures) println("  FAIL $f")
        if (failures.isNotEmpty()) exitProcess(1)
    }

    /* ---------- AlertRules ---------- */

    private val ORDER = listOf("A", "B", "C")

    private fun st(a: String?, b: String?, c: String?): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        if (a != null) m["A"] = a
        if (b != null) m["B"] = b
        if (c != null) m["C"] = c
        return m
    }

    private fun kinds(alerts: List<AlertRules.Alert>) = alerts.joinToString(",") { "${it.service}:${it.kind}" }

    private fun alertRules() {
        val OP = Status.OPERATIONAL
        val DEG = Status.DEGRADED
        val OUT = Status.OUTAGE
        val MAINT = Status.MAINTENANCE
        val FAIL = Status.FETCH_FAILED
        val s = NotifySettings() // defaults: outages + degraded, recoveries, no maintenance
        val state = AlertRules.State()
        var t = 1_000_000_000_000L

        eq("first check alerts for problems already ongoing", "A:problem,C:problem",
                kinds(AlertRules.apply(state, ORDER, st(OUT, OP, DEG), s, t)))
        eq("no changes recorded on first check", 0, state.changes.size)
        check("no start time for a problem first seen mid-incident", state.downSince.isEmpty())
        t += 60000
        eq("same statuses again: nothing", "", kinds(AlertRules.apply(state, ORDER, st(OUT, OP, DEG), s, t)))

        t += 60000
        val downAt = t
        eq("B goes down", "B:problem", kinds(AlertRules.apply(state, ORDER, st(OUT, OUT, DEG), s, downAt)))
        eq("change recorded with the previous status", OP, state.changes["B"]?.from)
        eq("change time recorded", downAt, state.changes["B"]?.at)
        t += 60000
        eq("still down: one alert per incident", "", kinds(AlertRules.apply(state, ORDER, st(OUT, OUT, DEG), s, t)))

        t += 60000
        eq("page stops answering: no alert", "", kinds(AlertRules.apply(state, ORDER, st(OUT, FAIL, FAIL), s, t)))
        eq("baseline keeps last known status", OUT, state.baseline["B"])
        t += 60000
        eq("page answers again, still down: no repeat", "", kinds(AlertRules.apply(state, ORDER, st(OUT, OUT, DEG), s, t)))

        t += 30 * 60000
        val upAt = t
        val rec = AlertRules.apply(state, ORDER, st(OUT, OP, DEG), s, upAt)
        eq("B recovers", "B:recovered", kinds(rec))
        eq("recovery knows when trouble started", downAt, rec[0].downSince)
        check("downSince cleared after recovery", !state.downSince.containsKey("B"))

        t += 60000
        eq("C: degraded -> outage escalates", "C:escalated", kinds(AlertRules.apply(state, ORDER, st(OUT, OP, OUT), s, t)))
        t += 60000
        val eased = AlertRules.apply(state, ORDER, st(OUT, OP, DEG), s, t)
        eq("C: outage -> degraded eases quietly", "C:eased", kinds(eased))
        eq("eased alert carries the previous status", OUT, eased[0].previous)

        // What the user was told: problems not yet notified alert on the next check that can notify
        val nobodyTold = AlertRules.State()
        AlertRules.apply(nobodyTold, ORDER, st(OP, OP, OP), s, 1)
        eq("phone offline while it went down: alert on the first check back online", "A:problem",
                kinds(AlertRules.apply(nobodyTold, ORDER, st(OUT, OP, OP), s, 30 * 60000L)))

        val blocked = AlertRules.State()
        AlertRules.apply(blocked, ORDER, st(OP, OP, OP), s, 1)
        eq("notifications blocked: nothing posted", "", kinds(AlertRules.apply(blocked, ORDER, st(OUT, OP, OP), s, 2, canNotify = false)))
        eq("notifications blocked: still not marked as told", null, blocked.notified["A"])
        eq("notifications allowed again: the ongoing outage alerts", "A:problem",
                kinds(AlertRules.apply(blocked, ORDER, st(OUT, OP, OP), s, 3)))
        eq("and only once", "", kinds(AlertRules.apply(blocked, ORDER, st(OUT, OP, OP), s, 4)))
        AlertRules.apply(blocked, ORDER, st(OUT, DEG, OP), s, 5)
        eq("escalation while blocked waits", "", kinds(AlertRules.apply(blocked, ORDER, st(OUT, OUT, OP), s, 6, canNotify = false)))
        eq("escalation goes out once allowed", "B:escalated", kinds(AlertRules.apply(blocked, ORDER, st(OUT, OUT, OP), s, 7)))
        eq("recovery while blocked only clears", "A:cleared", kinds(AlertRules.apply(blocked, ORDER, st(OP, OUT, OP), s, 8, canNotify = false)))

        val refollow = AlertRules.State()
        val mutedA = NotifySettings().also { it.muted.add("A") }
        AlertRules.apply(refollow, ORDER, st(OP, OP, OP), s, 1)
        eq("goes down while unfollowed: quiet", "", kinds(AlertRules.apply(refollow, ORDER, st(OUT, OP, OP), mutedA, 2)))
        eq("followed again while still down: alerts", "A:problem", kinds(AlertRules.apply(refollow, ORDER, st(OUT, OP, OP), s, 3)))
        eq("unfollowing clears its alert", "A:cleared", kinds(AlertRules.apply(refollow, ORDER, st(OUT, OP, OP), mutedA, 4)))
        val alertsOff = NotifySettings().also { it.enabled = false }
        AlertRules.apply(refollow, ORDER, st(OP, OUT, DEG), s, 5)
        eq("switching alerts off clears every alert", "B:cleared,C:cleared",
                kinds(AlertRules.apply(refollow, ORDER, st(OP, OUT, DEG), alertsOff, 6)))
        eq("switching alerts on again re-alerts what is still down", "B:problem,C:problem",
                kinds(AlertRules.apply(refollow, ORDER, st(OP, OUT, DEG), s, 7)))

        // Recovery passing through "no data"
        val st2 = AlertRules.State()
        AlertRules.apply(st2, ORDER, st(OP, OP, OP), s, 1)
        AlertRules.apply(st2, ORDER, st(OUT, OP, OP), s, 2)
        AlertRules.apply(st2, ORDER, st(FAIL, OP, OP), s, 3)
        eq("down, no data, operational: recovered", "A:recovered", kinds(AlertRules.apply(st2, ORDER, st(OP, OP, OP), s, 4)))

        // Major outages only
        val outagesOnly = NotifySettings().also { it.minSeverity = NotifySettings.SEVERITY_OUTAGE }
        val st3 = AlertRules.State()
        AlertRules.apply(st3, ORDER, st(OP, OP, OP), outagesOnly, 1)
        eq("outages only: degraded is quiet", "", kinds(AlertRules.apply(st3, ORDER, st(DEG, OP, OP), outagesOnly, 2)))
        eq("outages only: degraded -> outage is a new problem", "A:problem", kinds(AlertRules.apply(st3, ORDER, st(OUT, OP, OP), outagesOnly, 3)))
        eq("outages only: outage -> degraded clears it", "A:cleared", kinds(AlertRules.apply(st3, ORDER, st(DEG, OP, OP), outagesOnly, 4)))
        eq("outages only: degraded -> operational is quiet", "", kinds(AlertRules.apply(st3, ORDER, st(OP, OP, OP), outagesOnly, 5)))

        // Recoveries off
        val noRecovery = NotifySettings().also { it.recovery = false }
        val st4 = AlertRules.State()
        AlertRules.apply(st4, ORDER, st(OP, OP, OP), noRecovery, 1)
        AlertRules.apply(st4, ORDER, st(OUT, OP, OP), noRecovery, 2)
        eq("recoveries off: the stale alert is cleared", "A:cleared", kinds(AlertRules.apply(st4, ORDER, st(OP, OP, OP), noRecovery, 3)))

        // Maintenance
        val st5 = AlertRules.State()
        AlertRules.apply(st5, ORDER, st(OP, OP, OP), s, 1)
        eq("maintenance off by default", "", kinds(AlertRules.apply(st5, ORDER, st(MAINT, OP, OP), s, 2)))
        val withMaint = NotifySettings().also { it.maintenance = true }
        val st6 = AlertRules.State()
        AlertRules.apply(st6, ORDER, st(OP, OP, OUT), withMaint, 1)
        eq("maintenance on: alerts", "A:problem", kinds(AlertRules.apply(st6, ORDER, st(MAINT, OP, OUT), withMaint, 2)))
        eq("maintenance -> degraded escalates", "A:escalated", kinds(AlertRules.apply(st6, ORDER, st(DEG, OP, OUT), withMaint, 3)))
        eq("outage -> maintenance eases", "C:eased", kinds(AlertRules.apply(st6, ORDER, st(DEG, OP, MAINT), withMaint, 4)))
        val st7 = AlertRules.State()
        AlertRules.apply(st7, ORDER, st(OUT, OP, OP), s, 1)
        eq("outage -> maintenance with maintenance off clears", "A:cleared", kinds(AlertRules.apply(st7, ORDER, st(MAINT, OP, OP), s, 2)))

        // Unfollowed services and alerts switched off
        val muted = NotifySettings().also { it.muted.add("B") }
        val st8 = AlertRules.State()
        AlertRules.apply(st8, ORDER, st(OP, OP, OP), muted, 1)
        eq("unfollowed service is quiet", "A:problem", kinds(AlertRules.apply(st8, ORDER, st(OUT, OUT, OP), muted, 2)))
        eq("but its status is still tracked", OUT, st8.baseline["B"])
        val off = NotifySettings().also { it.enabled = false }
        val st9 = AlertRules.State()
        AlertRules.apply(st9, ORDER, st(OP, OP, OP), off, 1)
        eq("alerts off: nothing", "", kinds(AlertRules.apply(st9, ORDER, st(OUT, OUT, OUT), off, 2)))
        eq("alerts off: changes still recorded for the app", 3, st9.changes.size)

        // Several at once come out in display order
        val st10 = AlertRules.State()
        AlertRules.apply(st10, ORDER, st(OP, OP, OP), s, 1)
        eq("simultaneous alerts in display order", "A:problem,B:problem,C:problem",
                kinds(AlertRules.apply(st10, ORDER, st(DEG, OUT, DEG), s, 2)))

        // Retention and catalog pruning
        val st11 = AlertRules.State()
        AlertRules.apply(st11, ORDER, st(OP, OP, OP), s, 0)
        AlertRules.apply(st11, ORDER, st(OUT, OP, OP), s, 1000)
        AlertRules.apply(st11, ORDER, st(OUT, OP, OP), s, 1000 + AlertRules.CHANGE_RETENTION_MS + 1)
        check("changes older than a day are dropped", st11.changes.isEmpty())
        AlertRules.apply(st11, ORDER, st(OUT, OP, OUT), s, 1_999_999_999L)
        AlertRules.apply(st11, listOf("A", "B"), st(OUT, OP, null), s, 2_000_000_000L)
        check("services gone from the catalog are forgotten", !st11.baseline.containsKey("C") && !st11.notified.containsKey("C"))

        // State survives a round trip through storage
        val round = AlertRules.State.fromJson(state.toJson())
        eq("state round trip: baseline", state.baseline, round.baseline)
        eq("state round trip: changes", state.changes.keys, round.changes.keys)
        eq("state round trip: change.from", state.changes["C"]?.from, round.changes["C"]?.from)
        eq("state round trip: downSince", state.downSince, round.downSince)
        eq("state round trip: notified", state.notified, round.notified)
        check("state round trip: something was notified", state.notified.isNotEmpty())
        check("corrupt state starts fresh", AlertRules.State.fromJson("{oops").baseline.isEmpty())
        check("unknown statuses are not loaded", AlertRules.State.fromJson("{\"baseline\":{\"A\":\"fetch_failed\"}}").baseline.isEmpty())
        // The exact string the Java version stored still loads.
        val legacy = AlertRules.State.fromJson(
                "{\"baseline\":{\"Stripe\":\"outage\"},\"changes\":{\"Stripe\":{\"from\":\"operational\",\"at\":1700000000000}},\"downSince\":{\"Stripe\":1700000000000}}")
        check("state written by the Java version loads", legacy.baseline["Stripe"] == OUT &&
                legacy.changes["Stripe"]?.at == 1700000000000L && legacy.downSince["Stripe"] == 1700000000000L)
        eq("older state has nothing marked as told", 0, legacy.notified.size)
    }

    /* ---------- Settings ---------- */

    private fun settings() {
        val d = NotifySettings()
        check("defaults: on", d.enabled)
        eq("defaults: outages and degraded", "degraded", d.minSeverity)
        eq("defaults: every 15 minutes", 15, d.intervalMinutes)
        check("defaults: recoveries on, maintenance off", d.recovery && !d.maintenance)
        check("alertsFor defaults", d.alertsFor(Status.OUTAGE) && d.alertsFor(Status.DEGRADED) &&
                !d.alertsFor(Status.MAINTENANCE) && !d.alertsFor(Status.OPERATIONAL) && !d.alertsFor(Status.FETCH_FAILED))

        val p = NotifySettings.fromJson(
                "{\"enabled\":false,\"minSeverity\":\"outage\",\"maintenance\":true,\"recovery\":false,\"intervalMinutes\":60,\"muted\":[\"Stripe\",3,\"AWS\"]}")
        check("parsed flags", !p.enabled && p.maintenance && !p.recovery)
        eq("parsed severity", "outage", p.minSeverity)
        eq("parsed interval", 60, p.intervalMinutes)
        eq("parsed muted skips non-strings", setOf("Stripe", "AWS"), p.muted)
        eq("round trip", p.toJson(), NotifySettings.fromJson(p.toJson()).toJson())
        eq("copy is equal", p.toJson(), p.copy().toJson())
        check("copy is independent", p.copy().also { it.muted.clear() }.let { p.muted.size == 2 })

        val bad = NotifySettings.fromJson("{\"intervalMinutes\":5,\"minSeverity\":\"panic\",\"enabled\":\"yes\"}")
        eq("invalid interval falls back", 15, bad.intervalMinutes)
        eq("invalid severity falls back", "degraded", bad.minSeverity)
        check("non-boolean flag ignored", bad.enabled)
        eq("garbage gives defaults", NotifySettings().toJson(), NotifySettings.fromJson("not json").toJson())
        eq("null gives defaults", NotifySettings().toJson(), NotifySettings.fromJson(null).toJson())
    }

    /* ---------- The stored snapshot ---------- */

    private fun snapshot() {
        eq("ISO time like toISOString()", "1970-01-01T00:00:00.000Z", AlertRules.isoTime(0))
        eq("ISO time with millis", "2026-10-04T12:34:56.789Z", AlertRules.isoTime(1791117296789L))

        val state = AlertRules.State()
        val s = NotifySettings()
        AlertRules.apply(state, ORDER, st("operational", "operational", "operational"), s, 1)
        val fresh = st("outage", "fetch_failed", "operational")
        AlertRules.apply(state, ORDER, fresh, s, 5000)
        val json = AlertRules.snapshotJson(fresh, 5000, state)
        val snap = JSONObject(json)
        eq("snapshot services include no-data entries", "fetch_failed", snap.getJSONObject("services").getString("B"))
        eq("snapshot lastUpdated", "1970-01-01T00:00:05.000Z", snap.getString("lastUpdated"))
        eq("snapshot change.from", "operational", snap.getJSONObject("changes").getJSONObject("A").getString("from"))
        eq("snapshot change.at is epoch ms", 5000L, snap.getJSONObject("changes").getJSONObject("A").getLong("at"))

        val parsed = Snapshot.parse(json)
        eq("parsed snapshot: statuses", fresh, parsed?.services)
        eq("parsed snapshot: check time", 5000L, parsed?.checkedAt)
        eq("parsed snapshot: change", "operational", parsed?.changes?.get("A")?.from)
        eq("epoch 0 means never checked", null, Snapshot.parse("{\"services\":{},\"lastUpdated\":\"1970-01-01T00:00:00.000Z\"}")?.checkedAt)
        eq("garbage snapshot", null, Snapshot.parse("{oops"))
        eq("empty snapshot", null, Snapshot.parse(""))
    }

    /* ---------- Notification wording ---------- */

    private fun notificationText() {
        val down = AlertRules.Alert("Stripe", AlertRules.PROBLEM, Status.OUTAGE, Status.OPERATIONAL, 0)
        eq("problem title", "Stripe: Major outage", NotificationText.title(down, "Stripe"))
        eq("problem body", "Reported on status.stripe.com.", NotificationText.body(down, "status.stripe.com", 0))

        val worse = AlertRules.Alert("OpenAI", AlertRules.ESCALATED, Status.OUTAGE, Status.DEGRADED, 0)
        eq("escalated body", "Was degraded performance. Reported on status.openai.com.",
                NotificationText.body(worse, "status.openai.com", 0))

        val back = AlertRules.Alert("Stripe", AlertRules.RECOVERED, Status.OPERATIONAL, Status.OUTAGE, 1000)
        eq("recovered title", "Stripe is operational again", NotificationText.title(back, "Stripe"))
        eq("recovered body", "Recovered after about 42 min. Reported on status.stripe.com.",
                NotificationText.body(back, "status.stripe.com", 1000 + 42 * 60000L))
        val backUnknown = AlertRules.Alert("Stripe", AlertRules.RECOVERED, Status.OPERATIONAL, Status.OUTAGE, 0)
        eq("recovered without a start time", "Was major outage. Reported on x.", NotificationText.body(backUnknown, "x", 99))

        eq("duration < 1 min", "a minute", NotificationText.duration(30000))
        eq("duration minutes", "59 min", NotificationText.duration(59 * 60000L))
        eq("duration hours", "2 h", NotificationText.duration(120 * 60000L))
        eq("duration hours and minutes", "1 h 5 min", NotificationText.duration(65 * 60000L))
        eq("duration days", "1 d 3 h", NotificationText.duration(27 * 3600000L))

        check("notification ids never collide with the test notification",
                NotificationText.idFor("") != NotificationText.TEST_ID && NotificationText.idFor("x") > NotificationText.TEST_ID)
        // Same ids as the Java version, so a recovery replaces an outage notice posted before the update.
        eq("notification id unchanged from the Java version", "Stripe".hashCode() and 0x7fffffff, NotificationText.idFor("Stripe"))
    }

    /* ---------- StatusChecker with a fake network ---------- */

    private class FakeFetcher : StatusChecker.Fetcher {
        val script = LinkedHashMap<String, List<Any>>()
        val counts = LinkedHashMap<String, AtomicInteger>()

        fun on(url: String, vararg responses: Any): FakeFetcher {
            script[url] = responses.toList()
            counts[url] = AtomicInteger()
            return this
        }

        fun calls(url: String) = counts.getValue(url).get()

        override fun get(url: String, accept: String): StatusChecker.Response {
            val n = counts.getValue(url).getAndIncrement()
            val r = script.getValue(url)
            val next = r[minOf(n, r.size - 1)]
            if (next is IOException) throw next
            if (next is Long) {
                try {
                    Thread.sleep(next)
                } catch (e: InterruptedException) {
                    throw IOException("interrupted")
                }
                return StatusChecker.Response(200, "{\"status\":{\"indicator\":\"none\"}}")
            }
            return next as StatusChecker.Response
        }
    }

    private fun ok(body: String) = StatusChecker.Response(200, body)

    private fun checker() {
        val minor = "{\"status\":{\"indicator\":\"minor\"}}"
        val f = FakeFetcher()
                .on("u1", StatusChecker.Response(503, ""), ok(minor))
                .on("u2", StatusChecker.Response(500, ""))
                .on("u3", ok("<html>Just a moment</html>"), ok(minor))
                .on("u4", ok("{\"something\":\"else\"}"))
                .on("u5", IOException("reset"), ok(minor))
                .on("u6", ok("{\"status\":[null]}"))
        eq("retry after a 503", "degraded", StatusChecker.fetchStatus(f, "u1", "statuspage"))
        eq("two attempts after a 503", 2, f.calls("u1"))
        eq("two failures: no data", null, StatusChecker.fetchStatus(f, "u2", "statuspage"))
        eq("never more than two attempts", 2, f.calls("u2"))
        eq("retry after invalid JSON", "degraded", StatusChecker.fetchStatus(f, "u3", "statuspage"))
        eq("unknown shape: no data", null, StatusChecker.fetchStatus(f, "u4", "statuspage"))
        eq("unknown shape is not retried", 1, f.calls("u4"))
        eq("retry after a network error", "degraded", StatusChecker.fetchStatus(f, "u5", "statuspage"))
        eq("parser TypeError counts as failure", null, StatusChecker.fetchStatus(f, "u6", "heroku"))
        eq("parser TypeError is retried", 2, f.calls("u6"))

        val services = listOf(
                ServiceInfo("A", "AI", "https://a", "shared", "statuspage"),
                ServiceInfo("B", "AI", "https://b", "shared", "statuspage"),
                ServiceInfo("C", "AI", "https://c", "down", "statuspage"),
                ServiceInfo("D", "AI", "https://d", "slow", "statuspage"))
        val g = FakeFetcher()
                .on("shared", ok("{\"status\":{\"indicator\":\"major\"}}"))
                .on("down", StatusChecker.Response(404, ""))
                .on("slow", 5000L)
        val start = System.nanoTime()
        val all = StatusChecker.checkAll(services, g, 4, 600)
        val tookMs = (System.nanoTime() - start) / 1000000
        eq("checkAll covers every service in order", listOf("A", "B", "C", "D"), ArrayList(all.keys))
        eq("shared endpoint applies to both", "outage|outage", all["A"] + "|" + all["B"])
        eq("shared endpoint fetched once", 1, g.calls("shared"))
        eq("failed page is no data", "fetch_failed", all["C"])
        eq("page past the deadline is no data", "fetch_failed", all["D"])
        check("deadline is honoured (took $tookMs ms)", tookMs < 2000)
    }

    /* ---------- The screen's verdicts and wording (banner.tsx, dashboard.tsx, status-meta.ts) ---------- */

    private fun screen() {
        val svc = listOf(
                ServiceInfo("A", "AI", "https://status.a.com/", "https://status.a.com/api/v2/status.json", "statuspage"),
                ServiceInfo("B", "AI", "https://b", "https://b/x", "statuspage"),
                ServiceInfo("C", "Cloud", "https://c", "https://c/x", "statuspage"))
        fun banner(a: String, b: String, c: String) = StatusMeta.banner(st(a, b, c), svc, false).let { "${it.tone}|${it.title}" }
        val OP = Status.OPERATIONAL
        val FAIL = Status.FETCH_FAILED
        eq("banner while loading", "fetch_failed|Checking 3 status pages", StatusMeta.banner(null, svc, false).let { "${it.tone}|${it.title}" })
        eq("banner when loading failed", "Couldn't load statuses", StatusMeta.banner(null, svc, true).title)
        eq("banner: all fine", "operational|All systems operational", banner(OP, OP, OP))
        eq("banner: one silent page", "operational|All reporting services operational", banner(OP, FAIL, OP))
        eq("banner: one outage", "outage|Major outage at B", banner(OP, Status.OUTAGE, OP))
        eq("banner: one degraded", "degraded|Degraded performance at C", banner(OP, OP, Status.DEGRADED))
        eq("banner: several, worst wins", "outage|2 services are reporting problems", banner(Status.DEGRADED, OP, Status.OUTAGE))
        eq("banner: maintenance", "maintenance|A is under maintenance", banner(Status.MAINTENANCE, OP, OP))
        eq("banner: nobody answered", "fetch_failed|No status pages answered", banner(FAIL, FAIL, FAIL))
        eq("banner: missing status counts as no data", "fetch_failed|No status pages answered",
                StatusMeta.banner(emptyMap(), svc, false).let { "${it.tone}|${it.title}" })

        eq("freshness: checked", "Checked 2m ago", StatusMeta.freshness(true, false, 0, 120_000))
        eq("freshness: first load failed", "Retrying every minute", StatusMeta.freshness(false, true, null, 0))
        eq("freshness: nothing yet", "", StatusMeta.freshness(false, false, null, 0))

        eq("active issues worst first", "C:outage,A:degraded,B:maintenance",
                StatusMeta.activeIssues(st(Status.DEGRADED, Status.MAINTENANCE, Status.OUTAGE), svc)
                        .joinToString(",") { "${it.first.name}:${it.second}" })
        eq("was note", " Was operational 5m ago.", StatusMeta.wasNote(AlertRules.Change(OP, 0), 300_000))
        eq("group summary: affected", "1 of 2 affected" to Status.OUTAGE, StatusMeta.groupSummary(svc.take(2), st(OP, Status.OUTAGE, OP)))
        eq("group summary: fine", "2" to null, StatusMeta.groupSummary(svc.take(2), st(OP, OP, OP)))

        val mixed = st(Status.OPERATIONAL, Status.FETCH_FAILED, Status.OUTAGE)
        eq("counts: worst first, empty statuses left out", listOf(Status.OUTAGE to 1, OP to 1, FAIL to 1), StatusMeta.counts(mixed, svc))
        eq("counts: a missing status is no data", listOf(OP to 2, FAIL to 1), StatusMeta.counts(st(OP, OP, null), svc))
        eq("strip: one bar per service, worst first", listOf(Status.OUTAGE, OP, FAIL), StatusMeta.stripOrder(mixed, svc))
        eq("strip: every service gets a bar", 3, StatusMeta.stripOrder(emptyMap(), svc).size)
        eq("legend words", "operational|degraded|outage|maintenance|no data",
                listOf(OP, Status.DEGRADED, Status.OUTAGE, Status.MAINTENANCE, FAIL).joinToString("|") { StatusMeta.shortLabel(it) })
        eq("row note: a problem started", "started 12m ago",
                StatusMeta.rowNote(Status.OUTAGE, AlertRules.Change(OP, 0), 12 * 60_000L))
        eq("row note: recovered", "recovered 5m ago",
                StatusMeta.rowNote(OP, AlertRules.Change(Status.DEGRADED, 0), 5 * 60_000L))
        eq("row note: changed between problems", "was degraded performance 1h ago",
                StatusMeta.rowNote(Status.OUTAGE, AlertRules.Change(Status.DEGRADED, 0), 60 * 60_000L))
        eq("row note: nothing changed", null, StatusMeta.rowNote(OP, null, 0))
        eq("row note: no note without data", null, StatusMeta.rowNote(FAIL, AlertRules.Change(OP, 0), 0))
        eq("row note: no note while loading", null, StatusMeta.rowNote(null, AlertRules.Change(OP, 0), 0))

        eq("relative: just now", "just now", StatusMeta.relativeTime(0, 4_000))
        eq("relative: seconds", "5s ago", StatusMeta.relativeTime(0, 4_600))
        eq("relative: minutes round like Math.round", "2m ago", StatusMeta.relativeTime(0, 90_000))
        eq("relative: hours", "3h ago", StatusMeta.relativeTime(0, 3 * 3600_000L))
        eq("relative: days", "2d ago", StatusMeta.relativeTime(0, 48 * 3600_000L))
        eq("relative: future clamps", "just now", StatusMeta.relativeTime(10_000, 0))

        check("footer: off", StatusMeta.footerNote(0).contains("every minute while the app is open. "))
        check("footer: hourly", StatusMeta.footerNote(60).contains("every hour in the background"))

        eq("search: name prefix", 1.0, StatusMeta.searchScore("cl", listOf("Claude", "AI")))
        eq("search: word start", 0.8, StatusMeta.searchScore("face", listOf("Hugging Face", "AI")))
        eq("search: category below names", 0.5, StatusMeta.searchScore("cl", listOf("AWS", "Cloud")))
        eq("search: substring last", 0.3, StatusMeta.searchScore("hub", listOf("GitHub", "Developer Tools")))
        eq("search: no match", 0.0, StatusMeta.searchScore("zzz", listOf("GitHub", "Developer Tools")))
        eq("search: empty matches all", 1.0, StatusMeta.searchScore("  ", listOf("GitHub")))
    }

    /* ---------- What the screens list, and in what order (ServiceFilter) ---------- */

    private fun filters() {
        val OP = Status.OPERATIONAL
        val svc = listOf(
                ServiceInfo("Zeta", "Cloud", "https://z", "https://z/x", "statuspage"),
                ServiceInfo("Alpha", "AI", "https://a", "https://a/x", "statuspage"),
                ServiceInfo("Mid", "Developer Tools", "https://m", "https://m/x", "statuspage"),
                ServiceInfo("Gone", "Email", "https://g", "https://g/x", "statuspage"),
                ServiceInfo("Down", "Cloud", "https://d", "https://d/x", "statuspage"),
                ServiceInfo("Slow", "AI", "https://s", "https://s/x", "statuspage"),
                ServiceInfo("Fix", "Databases", "https://f", "https://f/x", "statuspage"))
        val statuses = mapOf("Zeta" to OP, "Alpha" to OP, "Mid" to OP, "Gone" to Status.FETCH_FAILED,
                "Down" to Status.OUTAGE, "Slow" to Status.DEGRADED, "Fix" to Status.MAINTENANCE)
        fun names(l: List<ServiceInfo>) = l.joinToString(",") { it.name }
        fun run(state: ServiceFilter.State, st: Map<String, String>? = statuses) = names(ServiceFilter.apply(svc, st, state))

        eq("filter: default is worst first, catalog order within a status, no data last",
                "Down,Slow,Fix,Zeta,Alpha,Mid,Gone", run(ServiceFilter.State()))
        eq("filter: by name", "Alpha,Down,Fix,Gone,Mid,Slow,Zeta", run(ServiceFilter.State(sort = ServiceFilter.Sort.NAME)))
        eq("filter: category", "Down,Zeta", run(ServiceFilter.State(category = "Cloud")))
        eq("filter: issues are outages, degradations and maintenance", "Down,Slow,Fix",
                run(ServiceFilter.State(scope = ServiceFilter.Scope.ISSUES)))
        eq("filter: one status", "Slow", run(ServiceFilter.State(scope = ServiceFilter.Scope.DEGRADED)))
        eq("filter: no data", "Gone", run(ServiceFilter.State(scope = ServiceFilter.Scope.NO_DATA)))
        eq("filter: operational", "Zeta,Alpha,Mid", run(ServiceFilter.State(scope = ServiceFilter.Scope.OPERATIONAL)))
        eq("filter: a missing status counts as no data", "Gone,Fix",
                run(ServiceFilter.State(scope = ServiceFilter.Scope.NO_DATA), statuses - "Fix"))
        eq("filter: search ranks name prefix, then category, then substring", "Alpha,Slow,Zeta",
                run(ServiceFilter.State(query = "a")))
        eq("filter: equal search scores fall back to the sort (worst first)", "Down,Zeta", run(ServiceFilter.State(query = "cl")))
        eq("filter: search by name prefix", "Slow", run(ServiceFilter.State(query = "s")))
        eq("filter: search matches a category word", "Mid", run(ServiceFilter.State(query = "tools")))
        eq("filter: search with no match", "", run(ServiceFilter.State(query = "zzz")))
        eq("filter: category and status together", "Down", run(ServiceFilter.State(category = "Cloud", scope = ServiceFilter.Scope.ISSUES)))
        eq("filter: while loading, search and category apply", "Zeta,Down", run(ServiceFilter.State(category = "Cloud"), null))
        eq("filter: while loading, a status scope shows nothing", "", run(ServiceFilter.State(scope = ServiceFilter.Scope.ISSUES), null))

        val st = ServiceFilter.State(query = "x", category = "AI", scope = ServiceFilter.Scope.OUTAGE, sort = ServiceFilter.Sort.NAME)
        check("state: not default", !st.isDefault && st.hasSheetFilters)
        st.reset()
        check("state: reset", st.isDefault && !st.hasSheetFilters)
        check("state: search alone isn't a sheet filter", ServiceFilter.State(query = "a").let { !it.isDefault && !it.hasSheetFilters })

        eq("chips: preferred categories first, under short names, then the rest",
                "Cloud,AI,Dev Tools,Database,Email", ServiceFilter.chipCategories(svc).joinToString(",") { ServiceFilter.chipLabel(it) })
        eq("chip label: unknown categories keep their name", "Payments", ServiceFilter.chipLabel("Payments"))

        eq("counts per scope", "7,3,1,1,1,3,1", ServiceFilter.Scope.values().filter { it != ServiceFilter.Scope.ALL }
                .let { listOf(ServiceFilter.Scope.ALL) + it }.joinToString(",") { ServiceFilter.count(it, svc, statuses).toString() })
        eq("counts while loading: only all", "7,0", "${ServiceFilter.count(ServiceFilter.Scope.ALL, svc, null)},${ServiceFilter.count(ServiceFilter.Scope.ISSUES, svc, null)}")
        eq("metric scopes", "OUTAGE,DEGRADED,MAINTENANCE,OPERATIONAL,null",
                listOf(Status.OUTAGE, Status.DEGRADED, Status.MAINTENANCE, OP, Status.FETCH_FAILED).joinToString(",") { "${ServiceFilter.scopeFor(it)}" })

        val changes = mapOf("Zeta" to AlertRules.Change(Status.DEGRADED, 100), "Down" to AlertRules.Change(OP, 300),
                "Removed" to AlertRules.Change(OP, 500))
        eq("recent changes: newest first, only known services", "Down,Zeta",
                ServiceFilter.recentChanges(svc, changes).joinToString(",") { it.first.name })

        eq("compact labels", "Operational|Degraded|Outage|Maintenance|No data|No data",
                listOf(OP, Status.DEGRADED, Status.OUTAGE, Status.MAINTENANCE, Status.FETCH_FAILED, null).joinToString("|") { StatusMeta.compactLabel(it) })
        fun mon(h: Boolean, f: Boolean, o: Boolean) = StatusMeta.monitoring(h, f, o).let { "${it.label}|${it.tone}" }
        eq("monitoring: live", "Monitoring active|operational", mon(true, false, false))
        eq("monitoring: first check", "Connecting|fetch_failed", mon(false, false, false))
        eq("monitoring: offline", "Offline|degraded", mon(true, true, true))
        eq("monitoring: refresh failed", "Refresh failed|degraded", mon(true, true, false))
        eq("monitoring: nothing reached", "Can't reach status pages|degraded", mon(false, true, false))
    }

    /* ---------- The real service list ---------- */

    private fun catalog(servicesJson: String?) {
        if (servicesJson == null) return
        val list = ServiceInfo.parseList(File(servicesJson).readText(Charsets.UTF_8))
        eq("53 services", 53, list.size)
        val types = setOf("statuspage", "atlassian_summary", "instatus", "railway_html", "flashduty_html", "google", "rss",
                "heroku", "statusio", "slack", "incidentio", "betterstack")
        for (s in list) {
            check("${s.name}: known parser ${s.apiType}", s.apiType in types)
            check("${s.name}: https endpoint", s.apiUrl.startsWith("https://"))
            check("${s.name}: host", s.host().isNotEmpty() && !s.host().startsWith("www.") && !s.host().contains("/"))
        }
        eq("unique names", 53, list.map { it.name }.toSet().size)
        eq("unique notification ids", 53, list.map { NotificationText.idFor(it.name) }.toSet().size)
        eq("www. is dropped from hosts", "vercel-status.com", list.first { it.name == "Vercel" }.host())
        val chips = ServiceFilter.chipCategories(list)
        eq("chips start with the design's categories", "Cloud,AI,Dev Tools,Database,Communication,CDN",
                chips.take(6).joinToString(",") { ServiceFilter.chipLabel(it) })
        eq("chips reach every category", list.map { it.category }.toSet(), chips.toSet())
        check("every service has a logo name", list.all { it.name.isNotEmpty() })
    }
}
