package com.m8trx.twin.storeops

import com.fasterxml.jackson.databind.JsonNode
import com.m8trx.twin.storeday.Slot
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
    println("weekly plan self-test: $n passed")
}
