package com.m8trx.twin.storeops

import com.fasterxml.jackson.databind.JsonNode
import com.m8trx.twin.history.RecentDay
import com.m8trx.twin.storeday.PeriodPlans
import com.m8trx.twin.storeday.Slot
import com.m8trx.twin.storeday.StoreState
import com.m8trx.twin.storeday.buildSim
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate

/** Offline: the weekly plan's fit figures, its send rules against a scripted platform, and the body a send would carry. No network. */
fun main() {
    class Fake(private val states: List<PlanState>, private val answer: String? = null) : PlanPort {
        var posts = 0
        private var i = 0
        override fun state(ref: String, slug: String): PlanState = states[minOf(i++, states.size - 1)]
        override fun post(body: JsonNode): String? = answer.also { posts++ }
    }
    var n = 0
    fun ok(name: String, cond: Boolean) {
        check(cond) { "FAILED: $name" }
        n++
        println("ok  $name")
    }
    val week = LocalDate.of(2026, 12, 28)
    val p = sitePlan("dec-kr-busan", week, "site-1")
    fun there(total: Int, resolved: Int) = PlanState.There("active", total, resolved, 0, null)
    val full = there(p.lines, p.lines)

    ok(
        "the id, start and stop are the week's",
        p.ref == "PLNW-dec-kr-busan-20261228" && p.body.path("effective_date").asText() == "2026-12-28" &&
            p.body.path("expiry_date").asText() == "2027-01-04",
    )
    ok(
        "every line carries the real site id",
        p.body.path("targets").size() == p.lines && p.body.path("targets").all { it.path("site_id").asText() == "site-1" },
    )
    ok("the same week builds the same body", sitePlan("dec-kr-busan", week, "site-1").body == p.body)

    Fake(listOf(PlanState.Absent, there(p.lines, 10), full)).let {
        ok(
            "absent: one post, confirmed once every line resolves",
            sendWeeklyPlan(p, it) == SendOutcome.SENT && it.posts == 1,
        )
    }
    Fake(listOf(full)).let { ok("there already: nothing posted", sendWeeklyPlan(p, it) == SendOutcome.ALREADY_THERE && it.posts == 0) }
    Fake(listOf(PlanState.Unknown("502"))).let {
        ok("no clear answer: nothing posted", sendWeeklyPlan(p, it) == SendOutcome.REFUSED && it.posts == 0)
    }
    Fake(listOf(PlanState.Absent, full), "timeout").let {
        ok(
            "a timed-out post that landed is confirmed, not repeated",
            sendWeeklyPlan(p, it) == SendOutcome.SENT && it.posts == 1,
        )
    }
    Fake(listOf(PlanState.Absent, there(p.lines, p.lines - 1))).let {
        ok(
            "a line without fixture or product is never a success",
            sendWeeklyPlan(p, it) == SendOutcome.UNCONFIRMED && it.posts == 1,
        )
    }

    val wed = LocalDate.of(2026, 12, 30)
    ok("this week and next may be sent", weekRefusal(week, wed) == null && weekRefusal(week.plusWeeks(1), wed) == null)
    ok(
        "a past week, a week too far and a non-Monday may not",
        listOf(week.minusWeeks(1), week.plusWeeks(2), wed).all {
            weekRefusal(it, wed) != null
        },
    )

    val a = Slot("F1", "e1")
    val b = Slot("F1", "e2")
    val f = planFit(mapOf(a to 4, b to 2, Slot("F2", "e1") to 2), mapOf(a to 9, b to 1))
    ok("a surplus on one fixture never fills another", f == PlanFit(lines = 3, planned = 8, inPlace = 5, full = 1, empty = 1))
    // ── the renewal: a scripted platform that remembers what was posted ──
    class World : PlanPort {
        val plans = HashMap<String, PlanState>()
        val posted = ArrayList<String>()
        var asked = 0
        var refuse = false
        override fun state(ref: String, slug: String): PlanState = (plans[ref] ?: PlanState.Absent).also { asked++ }
        override fun post(body: JsonNode): String? {
            if (refuse) return "503"
            val ref = body.path("external_directive_id").asText()
            posted += ref
            plans[ref] = PlanState.There("active", body.path("targets").size(), body.path("targets").size(), 0, null)
            return null
        }
    }
    val w = World()
    var clock = Instant.parse("2027-01-03T15:05:00Z") // Monday 00:05 in Korea, still Sunday in France
    val dir = Files.createTempDirectory("weekplan")
    fun renewal(held: Boolean = false) =
        WeeklyPlanRenewal(w, dir, { clock }, LocalDate.of(2027, 1, 4), held = held) { s, wk -> sitePlan(s, wk, "site-1") }
    val two = listOf("dec-kr-busan", "dec-fr-marseille")
    ok(
        "Monday 00:05 in Korea: Busan's plan goes, Marseille's Sunday is left alone",
        renewal().pass(two).isEmpty() && w.posted == listOf("PLNW-dec-kr-busan-20270104"),
    )
    w.asked = 0
    ok("an hour later: nothing sent, nothing asked", renewal().pass(two).isEmpty() && w.posted.size == 1 && w.asked == 0)
    clock = Instant.parse("2027-01-03T23:05:00Z")
    ok("Monday 00:05 in France: HOLD sends nothing and says so", renewal(held = true).pass(two).single().contains("HOLD") && w.posted.size == 1)
    w.refuse = true
    ok("a refused post is a problem", renewal().pass(two).size == 1 && w.posted.size == 1)
    w.refuse = false
    ok("the next pass makes it up", renewal().pass(two).isEmpty() && w.posted.last() == "PLNW-dec-fr-marseille-20270104")
    clock = clock.plusSeconds(24 * 3600)
    w.plans["PLNW-dec-kr-busan-20270104"] = PlanState.There("expired", 1, 1, 1, null)
    ok("a plan that ended early is reported, never sent again", renewal().pass(two).single().contains("NO PLAN IN FORCE") && w.posted.size == 2)

    // ── the changes from 2027-01-04 ──
    val changesFrom = LocalDate.of(2027, 1, 4)
    for (slug in StoreState.CHAIN_SLUGS) {
        val periods = buildSim(slug).periods
        val before = periods.periodOf(week)
        val after = periods.periodOf(changesFrom)
        check(before.changes.none { it.kind == "refit" || it.kind == "season" }) { "$slug: a week before 2027-01-04 changed" }
        PeriodPlans.SHORT_FIXTURE[slug]?.let { (f, fits) ->
            val levels = after.lines.filter { it.fixture == f }.groupBy { it.level }.mapValues { (_, l) -> l.sumOf { it.facings } }
            check(levels.isNotEmpty() && levels.values.all { it <= fits }) { "$slug $f: $levels over $fits" }
        }
        val season = generateSequence(changesFrom) {
            it.plusWeeks(1)
        }.take(12).flatMap { periods.periodOf(it).changes }.filter { it.kind == "season" }.toList()
        check(season.all { it.to.substringAfter(":") in periods.model.demand }) { "$slug: a seasonal product the site does not carry" }
        check(season.all { it.from.substringBefore(":") != it.to.substringBefore(":") }) { "$slug: a seasonal change inside one department" }
        check(periods.periodOf(changesFrom).digest == buildSim(slug).periods.periodOf(changesFrom).digest) {
            "$slug: the same week came out differently"
        }
        println("    $slug: ${after.changes.count { it.kind == "refit" }} refit and ${season.size} seasonal changes in 12 weeks")
    }
    ok("all ten sites: earlier weeks untouched, the short PE fixture fits, seasonal products are the site's own", true)

    fun mixedLines(slug: String, dept: String, wk: String) = buildSim(slug).periods.let { p ->
        val l = p.periodOf(LocalDate.parse(wk)).lines
        val mixed = l.groupBy { it.fixture }.filter { (_, ls) -> ls.map { it.department }.distinct().size > 1 }.keys
        l.count { it.fixture in mixed && it.department == dept }
    }
    ok(
        "snow gains in January and thins out by mid March",
        mixedLines("dec-us-denver", "snow", "2027-01-25").let {
            it > mixedLines("dec-us-denver", "snow", "2026-12-28") &&
                it > mixedLines("dec-us-denver", "snow", "2027-03-15")
        },
    )
    ok("running gains in January", mixedLines("dec-fr-lille", "running", "2027-01-25") > mixedLines("dec-fr-lille", "running", "2026-12-28"))

    // ── the 2027 calendar ──
    fun plan(slug: String, d: String) = buildSim(slug).overlay.plan(LocalDate.parse(d))
    ok(
        "1 Jan 2027: France closed, Korea and the US open",
        plan("dec-fr-lille", "2027-01-01").closed && !plan("dec-kr-busan", "2027-01-01").closed && !plan("dec-us-nyc", "2027-01-01").closed,
    )
    ok(
        "Seollal is Sunday 7 Feb 2027, Chuseok Wednesday 15 Sep",
        plan("dec-kr-seoul", "2027-02-07").closed && plan("dec-kr-seoul", "2027-09-15").closed,
    )
    ok("the spring promo week is on", plan("dec-us-denver", "2027-03-15").promo == "Spring Sports Days")
    ok("the live stream is closed in France on 1 Jan", RecentDay().let { !it.isOpen(it.store("dec-fr-paris"), LocalDate.of(2027, 1, 1)) })
    println("weekly plan self-test: $n passed")
}
