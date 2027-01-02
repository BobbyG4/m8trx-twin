package com.m8trx.twin.storeops

import com.m8trx.twin.connect.ConnectConfig
import com.m8trx.twin.connect.DatedStream
import com.m8trx.twin.storeday.PeriodPlans
import com.m8trx.twin.storeday.StoreState
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.system.exitProcess

private val log = LoggerFactory.getLogger("com.m8trx.twin.storeops.WeeklyPlanRenewal")

/**
 * The weekly renewal. Every pass, for each site: is the plan of the site's OWN current week on the platform and in force? If it was never sent,
 * send it. The hourly timer runs just after the hour, so a site's first pass on its Monday lands between its midnight and the platform's expiry
 * job at :45: the new plan is in force before the old one ends, and never waits as "scheduled". A failed or missed pass is made up by the next.
 *
 * [okDir] holds one file per confirmed plan, so a pass with nothing to do asks the platform nothing; a confirmed plan is looked at again after
 * [recheck], which is what finds a plan that ended or was removed. A plan that is there but not in force is never sent again: it is a problem.
 */
class WeeklyPlanRenewal(
    private val port: PlanPort,
    private val okDir: Path,
    private val now: () -> Instant = Instant::now,
    private val from: LocalDate,
    private val recheck: Duration = Duration.ofHours(20),
    private val held: Boolean = false,
    private val pause: () -> Unit = {},
    private val planOf: (String, LocalDate) -> SitePlan,
) {
    /** What went wrong, one line per site; empty when every site has its plan in force. */
    fun pass(sites: List<String>): List<String> = sites.mapNotNull { slug ->
        runCatching { site(slug) }.getOrElse { "$slug: ${it.javaClass.simpleName} ${it.message.orEmpty()}" }
    }

    private fun site(slug: String): String? {
        val week = PeriodPlans.periodStart(now().atZone(StoreDayReset.zoneOf(slug)).toLocalDate())
        if (week < from) return null.also { log.info("{}: the week of {} is before {}: left alone", slug, week, from) }
        val ref = "${PeriodPlans.ID_PREFIX}-$slug-${week.toString().replace("-", "")}"
        val ok = okDir.resolve("$ref.ok")
        if (Files.exists(ok) && Files.getLastModifiedTime(ok).toInstant().plus(recheck) > now()) return null
        val seen = port.state(ref, slug)
        if (seen is PlanState.Unknown) return "$slug: the platform gave no clear answer about $ref (${seen.why})"
        if (seen is PlanState.Absent) {
            if (held) return "$slug: NO PLAN IN FORCE, $ref not sent because HOLD is set"
            val sent = sendWeeklyPlan(planOf(slug, week), port, pause = pause)
            if (sent != SendOutcome.SENT) return "$slug: $ref $sent"
        }
        val after = if (seen is PlanState.There) seen else port.state(ref, slug)
        if (after !is PlanState.There || after.status != "active") return "$slug: NO PLAN IN FORCE, $ref is $after"
        Files.createDirectories(okDir)
        Files.writeString(
            ok,
            "${now()} ${after.status} lines=${after.total} resolved=${after.resolved} evaluated=${after.evaluated} score=${after.score}\n",
        )
        Files.setLastModifiedTime(ok, java.nio.file.attribute.FileTime.from(now()))
        log.info("{}: {} in force, {} of {} lines resolved", slug, ref, after.resolved, after.total)
        return null
    }
}

/**
 * `./gradlew weeklyPlanRenewal` - one pass over the ten sites. Without `M8TRX_RENEWAL_LIVE=true` it only reads and says what is missing.
 * Env: `M8TRX_OPS_DIR` (markers in `weekplan/`, `HOLD` respected) · `M8TRX_RENEWAL_FROM` (first week it owns, default 2027-01-04).
 * Exit 1 when any site is without its plan: the unit's failure alert posts the last line to Slack.
 */
fun main() {
    val live = System.getenv("M8TRX_RENEWAL_LIVE") == "true"
    val ops = Path.of(System.getenv("M8TRX_OPS_DIR")?.takeIf { it.isNotBlank() } ?: "/opt/m8trx/twin-ops")
    val ids = DatedStream.readSiteIds(Path.of("reference/data/chain/site_ids.csv"))
    val port = LivePlanPort(ConnectConfig.fromEnv(), live)
    val problems = WeeklyPlanRenewal(
        port,
        if (live) ops.resolve("weekplan") else Files.createTempDirectory("weekplan-dry"),
        from = LocalDate.parse(System.getenv("M8TRX_RENEWAL_FROM")?.takeIf { it.isNotBlank() } ?: "2027-01-04"),
        held = Files.exists(ops.resolve("HOLD")),
        pause = { Thread.sleep(if (live) 10_000 else 0) },
    ) { slug, week -> sitePlan(slug, week, ids[slug] ?: error("$slug has no site id")) }.pass(StoreState.CHAIN_SLUGS)
    if (problems.isEmpty()) {
        log.info("weekly plans: nothing missing")
        return
    }
    log.error("weekly plan FAILED at {} site(s): {}", problems.size, problems.joinToString(" | "))
    exitProcess(1)
}
