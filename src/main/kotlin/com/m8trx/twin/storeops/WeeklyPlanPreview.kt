package com.m8trx.twin.storeops

import com.m8trx.twin.connect.Sgtin96
import com.m8trx.twin.connect.model.ConnectMappers
import com.m8trx.twin.ops.StoreStock
import com.m8trx.twin.storeday.PeriodPlan
import com.m8trx.twin.storeday.Slot
import com.m8trx.twin.storeday.StoreState
import com.m8trx.twin.storeday.buildSim
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.util.Locale
import kotlin.math.min

private val log = LoggerFactory.getLogger("WeeklyPlanPreview")

/** A plan against the units the ledger has on the floor: planned units, how many stand on their planned fixture, full and empty lines. */
internal data class PlanFit(val lines: Int, val planned: Int, val inPlace: Int, val full: Int, val empty: Int) {
    val inPlacePct: Double get() = if (planned == 0) 0.0 else 100.0 * inPlace / planned
    val fullPct: Double get() = if (lines == 0) 0.0 else 100.0 * full / lines
}

/** [required] and [onHand] are units per fixture and product; a slot's surplus never fills another slot. */
internal fun planFit(required: Map<Slot, Int>, onHand: Map<Slot, Int>): PlanFit {
    val want = required.filterValues { it > 0 }
    return PlanFit(
        lines = want.size,
        planned = want.values.sum(),
        inPlace = want.entries.sumOf { (s, q) -> min(q, onHand[s] ?: 0) },
        full = want.count { (s, q) -> (onHand[s] ?: 0) >= q },
        empty = want.count { (s, _) -> (onHand[s] ?: 0) == 0 },
    )
}

/**
 * Offline, read only: the weekly plan each site gets for a week, how well the floor already matches it, and what the next weeks change.
 *
 * The fit is measured on a COPY of the box's ledger (the twin's own record of its stock, not the platform's), for the week asked and for
 * the week of 2026-11-16, the last plan sent. With no ledger only the plans and their changes are written. Sends nothing: no client is built.
 *
 * Env: `M8TRX_PLANPREVIEW_WEEK` (a Monday) · `M8TRX_PLANPREVIEW_STATE` (the `.twin-state` copy; `/opt/m8trx` refused) ·
 * `M8TRX_PLANPREVIEW_SITES` (all ten) · `M8TRX_PLANPREVIEW_AHEAD` (8 more weeks) · `M8TRX_PLANPREVIEW_OUT` (`out/weekly-plan`).
 * Writes `<out>/<week>/<slug>.directive.json` (the exact body, `@site` unfilled), `fit.tsv` and `changes.tsv`.
 */
fun main() {
    fun env(k: String) = System.getenv(k)?.takeIf { it.isNotBlank() }
    val week = LocalDate.parse(env("M8TRX_PLANPREVIEW_WEEK") ?: error("M8TRX_PLANPREVIEW_WEEK (a Monday) is required"))
    val state = env("M8TRX_PLANPREVIEW_STATE")?.let(Path::of)
    require(state == null || !state.toRealPath().startsWith("/opt/m8trx")) { "refusing the live box ledger: copy it first" }
    require(state == null || Files.exists(state.resolve("sold-epcs.txt"))) { "$state has no sold-epcs.txt: not a ledger copy" }
    val sites = env("M8TRX_PLANPREVIEW_SITES")?.split(",")?.map { it.trim() } ?: StoreState.STORE_SLUGS
    val ahead = env("M8TRX_PLANPREVIEW_AHEAD")?.toInt() ?: 8
    val out = Path.of(env("M8TRX_PLANPREVIEW_OUT") ?: "out/weekly-plan").resolve(week.toString())
    val chainDir = Path.of("reference/data/chain")
    val lastSent = LocalDate.of(2026, 11, 16)
    Files.createDirectories(out)

    val fit =
        arrayListOf("site\tweek\tlines\tplanned_units\ton_their_fixture_pct\tlines_full_pct\tlines_empty\tlines_changed_since_last_sent\tbody_bytes")
    val changes = arrayListOf("site\tweek\tkind\tdepartment\tfixture\tean\tfrom\tto")
    for (slug in sites) {
        val sim = buildSim(slug)
        val plan = sim.periods.periodOf(week)
        val sent = sim.periods.periodOf(lastSent)
        val body = ConnectMappers.snake.writeValueAsBytes(sim.periods.directiveJson(plan))
        Files.write(out.resolve("$slug.directive.json"), body)
        val onHand = state?.let { dir ->
            StoreStock.load(chainDir, dir, slug).wall.flatMap { (fixture, epcs) ->
                epcs.mapNotNull { e -> runCatching { Sgtin96.decodeEan(e) }.getOrNull()?.let { Slot(fixture, it) } }
            }.groupingBy { it }.eachCount()
        }
        fun lineKeys(p: PeriodPlan) = p.lines.associate { Triple(it.fixture, it.level, it.position) to Triple(it.ean, it.facings, it.required) }
        val (a, b) = lineKeys(sent) to lineKeys(plan)
        val moved = (a.keys + b.keys).count { a[it] != b[it] }
        listOf(sent, plan).forEach { p ->
            val f = planFit(p.required, onHand.orEmpty())
            val measured = if (onHand == null) "\t\t" else "%.1f\t%.1f\t%d".format(Locale.ROOT, f.inPlacePct, f.fullPct, f.empty)
            fit +=
                "$slug\t${p.start}\t${p.lines.size}\t${f.planned}\t$measured\t${if (p === plan) moved else 0}\t${if (p === plan) body.size else ""}"
        }
        (0..ahead).map { sim.periods.periodOf(week.plusWeeks(it.toLong())) }.forEach { p ->
            p.changes.forEach { c -> changes += "$slug\t${p.start}\t${c.kind}\t${c.department}\t${c.fixture}\t${c.ean}\t${c.from}\t${c.to}" }
        }
        log.info("{}: {} lines, {} changed since the week of {}", slug, plan.lines.size, moved, lastSent)
    }
    Files.write(out.resolve("fit.tsv"), fit)
    Files.write(out.resolve("changes.tsv"), changes)
    log.info("written to {} - nothing sent", out.toAbsolutePath())
}
