package com.m8trx.twin.storeops

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.m8trx.twin.connect.ConnectConfig
import com.m8trx.twin.connect.DatedStream
import com.m8trx.twin.connect.model.ConnectMappers
import com.m8trx.twin.storeday.PeriodPlans
import com.m8trx.twin.storeday.StoreState
import com.m8trx.twin.storeday.buildSim
import org.slf4j.LoggerFactory
import java.nio.file.Path
import java.time.LocalDate
import kotlin.system.exitProcess

private val log = LoggerFactory.getLogger("com.m8trx.twin.storeops.WeeklyPlanSend")

/** What the platform says about one plan: absent, there, or no usable answer (then nothing is sent). */
sealed interface PlanState {
    data object Absent : PlanState
    data class There(val status: String, val total: Int, val resolved: Int, val evaluated: Int, val score: Double?) : PlanState
    data class Unknown(val why: String) : PlanState
}

/** The two calls a send needs, so the rules run without a network in the self-test. */
interface PlanPort {
    fun state(ref: String, slug: String): PlanState

    /** null = accepted; else why not. */
    fun post(body: JsonNode): String?
}

/** One site's plan for one week, ready to send: [body] carries the real site id. */
class SitePlan(val slug: String, val ref: String, val week: LocalDate, val lines: Int, val body: JsonNode)

enum class SendOutcome { SENT, ALREADY_THERE, REFUSED, UNCONFIRMED }

/**
 * Sends one weekly plan. It asks the platform first: a second post under one id REPLACES the plan's lines and loses their checks, so a
 * plan that is there is left alone, and an unclear answer sends nothing. One post, never repeated here; after it the plan is read back
 * until every line has its fixture and product, or [reads] reads have passed.
 */
fun sendWeeklyPlan(p: SitePlan, port: PlanPort, reads: Int = 12, pause: () -> Unit = {}): SendOutcome {
    when (val before = port.state(p.ref, p.slug)) {
        is PlanState.There -> {
            log.info("{} {} is there already ({}, {} lines): nothing sent", p.slug, p.ref, before.status, before.total)
            return SendOutcome.ALREADY_THERE
        }

        is PlanState.Unknown -> {
            log.error("{} {}: cannot tell whether it is there ({}): nothing sent", p.slug, p.ref, before.why)
            return SendOutcome.REFUSED
        }

        PlanState.Absent -> Unit
    }
    port.post(p.body)?.let {
        // a timeout can still have landed: the read-back decides, the post is not repeated
        log.warn("{} {}: post not acknowledged ({}); reading back", p.slug, p.ref, it)
    }
    repeat(reads) {
        pause()
        val s = port.state(p.ref, p.slug)
        if (s is PlanState.There && s.total == p.lines && s.resolved == p.lines) {
            log.info(
                "{} {}: {} · {} of {} lines resolved · {} evaluated · score {}",
                p.slug,
                p.ref,
                s.status,
                s.resolved,
                s.total,
                s.evaluated,
                s.score,
            )
            return SendOutcome.SENT
        }
        log.info("{} {}: waiting, {}", p.slug, p.ref, s)
    }
    log.error("{} {}: not confirmed with {} resolved lines after {} reads", p.slug, p.ref, p.lines, reads)
    return SendOutcome.UNCONFIRMED
}

/** Why [week] may not be sent on [today] (site-local), or null: only the week in force or the one after it, never a past one. */
fun weekRefusal(week: LocalDate, today: LocalDate): String? {
    val now = PeriodPlans.periodStart(today)
    return when {
        week != PeriodPlans.periodStart(week) -> "$week is not a Monday"
        week.isBefore(now) -> "the week of $week is over: a plan past its stop date is never switched on"
        week.isAfter(now.plusWeeks(1)) -> "the week of $week is more than one week ahead"
        else -> null
    }
}

fun sitePlan(slug: String, week: LocalDate, siteId: String): SitePlan {
    val sim = buildSim(slug)
    val plan = sim.periods.periodOf(week)
    val body = sim.periods.directiveJson(plan)
    body.path("targets").forEach { (it as ObjectNode).put("site_id", siteId) }
    return SitePlan(slug, sim.periods.directiveId(week), week, plan.lines.size, body)
}

/**
 * `./gradlew weeklyPlanSend` - one week's plan to the platform, site by site, stopping at the first that is not confirmed.
 *
 * DRY by default: builds the bodies and sends nothing. `M8TRX_WEEKPLAN_CHECK=true` adds the read of what the platform has now.
 * LIVE only with `M8TRX_WEEKPLAN_LIVE=true` AND `M8TRX_WEEKPLAN_CONFIRM` equal to `M8TRX_WEEKPLAN_SITES`.
 * Env: `M8TRX_WEEKPLAN_SITES` (csv, required) · `M8TRX_WEEKPLAN_WEEK` (a Monday, required) · credentials from the environment only.
 * Exit: 0 every site has the plan, 1 a site is not confirmed, 3 refused before sending.
 */
fun main() {
    fun env(k: String) = System.getenv(k)?.takeIf { it.isNotBlank() }
    fun refuse(why: String): Nothing {
        log.error("REFUSING: {}", why)
        exitProcess(3)
    }
    val sitesArg = env("M8TRX_WEEKPLAN_SITES") ?: refuse("M8TRX_WEEKPLAN_SITES is required")
    val sites = sitesArg.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    val week = env("M8TRX_WEEKPLAN_WEEK")?.let(LocalDate::parse) ?: refuse("M8TRX_WEEKPLAN_WEEK is required")
    val live = env("M8TRX_WEEKPLAN_LIVE") == "true"
    (sites - StoreState.CHAIN_SLUGS.toSet()).takeIf { it.isNotEmpty() }?.let { refuse("not a sales-floor site: $it") }
    if (live && env("M8TRX_WEEKPLAN_CONFIRM") != sitesArg) refuse("M8TRX_WEEKPLAN_CONFIRM must equal M8TRX_WEEKPLAN_SITES")
    sites.forEach { s -> weekRefusal(week, LocalDate.now(StoreDayReset.zoneOf(s)))?.let { refuse("$s: $it") } }
    val siteIds = DatedStream.readSiteIds(Path.of("reference/data/chain/site_ids.csv"))
    val plans = sites.map { sitePlan(it, week, siteIds[it] ?: refuse("$it has no site id")) }
    plans.forEach {
        log.info("{} {} {} lines, {} bytes", if (live) "[LIVE]" else "[DRY]", it.ref, it.lines, ConnectMappers.snake.writeValueAsBytes(it.body).size)
    }
    if (!live) {
        if (env("M8TRX_WEEKPLAN_CHECK") ==
            "true"
        ) {
            LivePlanPort(ConnectConfig.fromEnv(), live = false).let { p ->
                plans.forEach { log.info("{} on the platform: {}", it.ref, p.state(it.ref, it.slug)) }
            }
        }
        log.info("dry run: nothing sent")
        return
    }
    val port = LivePlanPort(ConnectConfig.fromEnv(), live = true)
    for (p in plans) {
        val o = sendWeeklyPlan(p, port) { Thread.sleep(10_000) }
        log.info("{} {}", p.slug, o)
        if (o != SendOutcome.SENT && o != SendOutcome.ALREADY_THERE) exitProcess(1)
    }
}
