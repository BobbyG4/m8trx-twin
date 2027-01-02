package com.m8trx.twin.storeops

import com.fasterxml.jackson.databind.JsonNode
import com.m8trx.twin.connect.ConnectConfig
import com.m8trx.twin.connect.ReceiveStock
import com.m8trx.twin.connect.model.ConnectMappers
import com.m8trx.twin.history.ChainKeys
import com.m8trx.twin.storeday.StoreState
import com.m8trx.twin.storeday.buildSim
import com.m8trx.twin.storeday.storeChainDir
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.system.exitProcess

private val log = LoggerFactory.getLogger("com.m8trx.twin.storeops.DailyDelivery")

/**
 * `./gradlew dailyDelivery` - every store-local morning before opening a delivery replaces what the store sold, then the stock is put away
 * and the floor topped up ([DailyDelivery]). DRY by default: per store the order, the units to receive, the requests, the rack put-away and
 * the top-up batches, the estimated minutes and the first bodies; writes `<out>/<slug>/delivery-<date>/` (schedule.jsonl, order.csv, report.md)
 * and sends nothing (no client is built). LIVE only with `M8TRX_DELIVERY_LIVE=true` AND `M8TRX_DELIVERY_CONFIRM=<sites csv>` (equal to `M8TRX_DELIVERY_SITES`).
 *
 * Env: `M8TRX_DELIVERY_SITES` (csv; dry defaults to the ten chain stores, live requires it) -
 * `M8TRX_DELIVERY_DATE` (store-local date; default today there) -
 * `M8TRX_DELIVERY_OUT` (`out/delivery`) - `M8TRX_STREAM_SOLD_LOG` (`.twin-state/sold-epcs.txt`; its parent is the state dir, as the reset reads it) -
 * `M8TRX_CHAIN_DIR` - `M8TRX_DELIVERY_RECEIVE_LANES` (1, max 4) - `M8TRX_DELIVERY_MOVE_EVERY_S` (7.5, never less) - `M8TRX_DELIVERY_ALLOW_OPEN`
 * (true: a live run may start after the store's opening) - `M8TRX_DELIVERY_HOLD_FILE` (`$M8TRX_OPS_DIR/delivery-HOLD`) - `M8TRX_STORE_OPS_OWNER_FILE` -
 * `M8TRX_RESET_BACKROOM_COVER_DAYS` (7) and `M8TRX_RESET_BACKROOM_CASE_PACK` (1), as the reset reads them - credentials from the environment only.
 *
 * `M8TRX_DELIVERY_PHASE` picks the run ([DeliveryPhase]):
 *  - `morning` (default), before opening: the receive lane and the top-up side by side (a top-up of a received unit waits for the receive
 *    answer that counted its tag), every move verified through the results route. The put-away is NOT sent: its due times, spread over the
 *    store's quiet hours ([QuietHours]), are written to `putaway-due.tsv`. On a closed day (no quiet hours) the put-away follows at once.
 *  - `putaway`, every hour through the day: sends the frozen morning plan's put-away batches that are due by now and not yet sent, verified.
 *    Sends nothing (exit 0) while there is no morning run or its receives are not all accepted. The last one writes `delivery-complete.json`.
 *  - `backlog`, once, by hand: puts away the received stock that was never put away ([PutAwayBacklog], CORE-REQ-010), to the rack the
 *    ledger books it on, after an items/details read drops what the platform does not hold in_stock. Out dir `<out>/<slug>/putaway-backlog/`.
 * One store at a time (so 200 items a minute is the TOTAL). Exit: 0 done (or nothing due), 1 halted (a refused unit, a warning or failed
 * outcome, a send answered after 10 s, a receive refusal), 3 refused, 6 HOLD. A halted or HOLD run resumes where it stopped when run again.
 * Run it under the shared lock: `flock /opt/m8trx/twin-ops/lock ./gradlew dailyDelivery` (the hourly pass skips while it holds the lock).
 */
object DailyDeliveryMain {
    private fun env(k: String) = System.getenv(k)?.takeIf { it.isNotBlank() }

    /** The delivery runs at most 3 receive lanes: the moves share the platform's worker pool with them. */
    const val MAX_RECEIVE_LANES = 3

    class StoreRun(
        val slug: String,
        val plan: DailyDelivery.Plan,
        val steady: SteadyState.Result,
        val window: String,
        val minutes: Double,
        val zone: ZoneId,
    )

    private fun fmt(d: Double) = "%.1f".format(d)

    fun outDir(root: Path, slug: String, date: LocalDate): Path = root.resolve(slug).resolve("delivery-$date")

    /** Builds one store's plan from the ledger files in [stateDir]; never sends. */
    fun build(slug: String, date: LocalDate, chainDir: Path, stateDir: Path, lanes: Int): StoreRun {
        val sim = buildSim(slug, chainDir = chainDir)
        val model = sim.model
        val period = sim.periods.forDate(date)
        val inputs = StoreDayReset.loadInputs(chainDir, stateDir, slug)
        val keys = ChainKeys.load(chainDir.resolve(ChainKeys.DEFAULT_PATH.fileName)).store(slug)
        val zoneIds = keys.zones.associate { it.code to it.zoneId }
        val rackDefault = model.stockPlan.filter { it.kind == "backroom" }.minOfOrNull { it.zone } ?: "BR-01"
        val shape = sim.overlay.plan(date).shape
        val quiet = if (shape == null) emptyList() else QuietHours.pick(shape.curve, shape.open, date, keys.zone)
        val plan = DailyDelivery.plan(
            slug, date, model, period.required, inputs.ledger.byFixture, inputs.reserved, zoneIds, rackDefault, quietHours = quiet,
        )
        val steady = SteadyState.simulate(model, period.required, date)
        val minutes = plan.estimateMinutes(lanes)
        val open = model.hoursOn(date.dayOfWeek)?.first
        val window = if (open == null) {
            "closed on $date (${date.dayOfWeek}); no opening to beat"
        } else {
            val z = keys.zone
            val openAt = date.atTime(open).atZone(z)
            val latest = openAt.minusSeconds((minutes * 60).toLong() + 15 * 60)
            "opens $open ${z.id}; start by ${latest.toLocalTime().withSecond(0).withNano(0)} local " +
                "(${latest.withZoneSameInstant(ZoneId.of("Asia/Seoul")).toLocalTime().withSecond(0).withNano(0)} KST) to finish 15 min before opening"
        }
        return StoreRun(slug, plan, steady, window, minutes, keys.zone)
    }

    fun writePlan(out: Path, r: StoreRun, cover: String) {
        Files.createDirectories(out)
        Files.newBufferedWriter(out.resolve("schedule.jsonl")).use { w ->
            r.plan.items.forEach { i ->
                val n = ConnectMappers.snake.createObjectNode()
                n.put("seq", i.seq)
                n.put("due_offset_ms", i.dueMs)
                n.put("kind", i.kind)
                n.put("route", i.route.label)
                n.put("ext_id", i.extId)
                n.put("units", i.epcs.size)
                n.put("after_local_midnight", false)
                n.set<JsonNode>("payload", i.payload)
                w.write(ConnectMappers.snake.writeValueAsString(n))
                w.write("\n")
            }
        }
        Files.writeString(
            out.resolve("order.csv"),
            "ean,target,on_hand,gap,order_qty\n" + r.plan.order.joinToString("") { "${it.ean},${it.target},${it.onHand},${it.gap},${it.qty}\n" },
        )
        Files.writeString(out.resolve("report.md"), report(r, cover))
        Files.writeString(dueFile(out), r.plan.putAwayDueMs.entries.joinToString("") { "${it.key}\t${it.value}\n" })
    }

    /** The put-away's due times: `extId<TAB>epoch ms` (0 = right after the morning run). A frozen plan without it (before 2026-12-15) is all due. */
    fun dueFile(out: Path): Path = out.resolve("putaway-due.tsv")

    fun readDue(out: Path): Map<String, Long> = if (!Files.exists(dueFile(out))) {
        emptyMap()
    } else {
        Files.readAllLines(dueFile(out)).filter { '\t' in it }.associate { it.substringBefore('\t') to it.substringAfter('\t').trim().toLong() }
    }

    fun report(r: StoreRun, cover: String): String {
        val p = r.plan
        val sb = StringBuilder()
        sb.appendLine("# Daily delivery ${r.slug} ${p.date}")
        sb.appendLine()
        sb.appendLine("- back-room cover: $cover")
        sb.appendLine("- on hand ${p.onHandUnits} units of target ${p.targetUnits}; floor short of plan ${p.floorShort} units")
        sb.appendLine(
            "- order: ${p.order.size} lines, ${p.orderUnits} units to receive in ${p.receiveRequests} request(s) of at most ${DailyDelivery.RECEIVE_CHUNK}",
        )
        sb.appendLine(
            "- top-up before opening: ${p.topUp.size} batch(es), ${p.topUpUnits} units to the floor (${p.receivedToFloor} of them straight from the delivery)",
        )
        val z = r.zone
        val hours = if (p.putAwayHours.isEmpty()) {
            "right after the morning run (no quiet hours: closed day)"
        } else {
            "spread over ${p.putAwayHours.size} quiet hour(s) " + p.putAwayHours.joinToString(", ") {
                Instant.ofEpochMilli(it).atZone(z).toLocalTime().toString()
            } + " (${z.id})"
        }
        sb.appendLine("- put-away to the racks: ${p.putAway.size} batch(es), ${p.putAway.sumOf { it.epcs.size }} units, $hours")
        sb.appendLine(
            "- estimated ${fmt(
                r.minutes,
            )} min before opening (receive lane and top-up side by side, a batch of at most 25 every 10 s while receives run)",
        )
        sb.appendLine("- window: ${r.window}")
        val s = r.steady
        sb.appendLine(
            "- steady state at target (seeded Poisson, ${s.days} days): ${fmt(s.meanUnits)} units a day in ${fmt(s.meanLines)} lines " +
                "(expected sold ${fmt(s.expectedSoldPerDay)} a day), about ${fmt(s.minutes())} min a day",
        )
        sb.appendLine()
        sb.appendLine("## First bodies")
        listOf(
            "receive" to p.items.firstOrNull { it.kind == "receive" },
            "put-away" to p.items.firstOrNull(DailyDelivery::isPutAway),
            "top-up" to p.items.firstOrNull(DailyDelivery::isTopUp),
        ).forEach { (k, i) -> if (i != null) sb.appendLine("- $k ${i.extId}: ${i.payload.toString().take(400)}") }
        return sb.toString()
    }

    fun run(): Int {
        val live = env("M8TRX_DELIVERY_LIVE")?.toBoolean() == true
        val chainDir = Path.of(env("M8TRX_CHAIN_DIR") ?: "reference/data/chain")
        val stateDir = (env("M8TRX_STREAM_SOLD_LOG")?.let(Path::of) ?: Path.of(".twin-state/sold-epcs.txt")).let {
            it.parent ?: Path.of(".twin-state")
        }
        val outRoot = Path.of(env("M8TRX_DELIVERY_OUT") ?: "out/delivery")
        val sites =
            env("M8TRX_DELIVERY_SITES")?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
                ?: if (live) emptyList() else StoreState.CHAIN_SLUGS
        val lanes = env("M8TRX_DELIVERY_RECEIVE_LANES")?.toIntOrNull() ?: 1
        val moveSpacingMs = ((env("M8TRX_DELIVERY_MOVE_EVERY_S")?.toDouble() ?: (DailyDelivery.MOVE_SPACING_MS / 1000.0)) * 1000).toLong()
        val ops = env("M8TRX_OPS_DIR") ?: "/opt/m8trx/twin-ops"
        val ownerFile = Path.of(env("M8TRX_STORE_OPS_OWNER_FILE") ?: "$ops/store-ops-owner.csv")
        val phase = DeliveryPhase.parse(env("M8TRX_DELIVERY_PHASE"))
        if (phase == null) {
            log.error("REFUSING: M8TRX_DELIVERY_PHASE must be morning, putaway or backlog, got '{}'", env("M8TRX_DELIVERY_PHASE"))
            return 3
        }
        if (lanes !in 1..MAX_RECEIVE_LANES) {
            log.error("REFUSING: M8TRX_DELIVERY_RECEIVE_LANES must be 1..{}, got {}", MAX_RECEIVE_LANES, lanes)
            return 3
        }
        // A store outside the chain has never delivered live: it takes its own word, so the chain's live flags cannot start it by accident.
        val outside = sites.filter { it !in StoreState.CHAIN_SLUGS }
        if (live && outside.isNotEmpty() && env("M8TRX_DELIVERY_OUTSIDE_CHAIN") != "yes") {
            log.error("REFUSING live delivery for {}: not one of the chain's stores. M8TRX_DELIVERY_OUTSIDE_CHAIN=yes allows it", outside)
            return 3
        }
        val refusals = DeliveryGate.check(
            live,
            sites.toSet(),
            env("M8TRX_DELIVERY_CONFIRM"),
            ::env,
            ownerFile,
            DailyDelivery.MOVE_CHUNK,
            moveSpacingMs,
        )
        if (refusals.isNotEmpty()) {
            refusals.forEach { log.error("REFUSING: {}", it) }
            return 3
        }
        val unknown = sites.filter { it !in StoreState.STORE_SLUGS }
        if (unknown.isNotEmpty()) {
            log.error("REFUSING: unknown store(s) {}", unknown)
            return 3
        }
        val noModel = sites.filter { !Files.exists(storeChainDir(it, chainDir).resolve("stores/$it/model/profile.json")) }
        if (noModel.isNotEmpty()) {
            log.error("REFUSING: no store model for {} under {}; Yongsan needs M8TRX_CHAIN_DIR=reference/data/yongsan", noModel, chainDir)
            return 3
        }
        val cover = env("M8TRX_RESET_BACKROOM_COVER_DAYS")?.let {
            "$it days, case pack ${env("M8TRX_RESET_BACKROOM_CASE_PACK") ?: "model (6)"}"
        } ?: "NOT SET (M8TRX_RESET_BACKROOM_COVER_DAYS): the stock plan's own back-room rows"
        log.info("dailyDelivery {} {} {} sites, state={}, back-room cover: {}", phase, if (live) "LIVE" else "DRY RUN", sites.size, stateDir, cover)

        val rows = ArrayList<StoreRun>()
        for (slug in sites) {
            val zone = ChainKeys.load(chainDir.resolve(ChainKeys.DEFAULT_PATH.fileName)).store(slug).zone
            val date = env("M8TRX_DELIVERY_DATE")?.let(LocalDate::parse) ?: LocalDate.now(zone)
            val out = outDir(outRoot, slug, date)
            if (live) {
                val code = DeliveryLiveRun(slug, date, chainDir, stateDir, out, lanes, moveSpacingMs, ops, phase).run()
                if (code != 0) return code
                continue
            }
            if (phase == DeliveryPhase.BACKLOG) {
                val found = PutAwayBacklog.load(stateDir, slug)
                val read = env("M8TRX_BACKLOG_READ")?.toBoolean() == true
                val (keep, dropped) = if (read) {
                    val details = ExistenceCheck.liveDetails() // paced as the live path: 1 read / 0.5 s
                    PutAwayBacklog.inStockOnPlatform(found.units) { chunk -> details(chunk).also { Thread.sleep(500) } }
                } else {
                    found.units to
                        emptyList()
                }
                val bItems = PutAwayBacklog.items(slug, date, keep)
                val bOut = DeliveryLiveRun.backlogDir(out)
                Files.createDirectories(bOut)
                Files.writeString(bOut.resolve("report.md"), PutAwayBacklog.report(slug, date, found, keep, dropped, bItems))
                log.info(
                    "{} backlog: {} unit(s) received, in stock, on a rack, never moved; {} to put away in {} batch(es){}; report {}",
                    slug,
                    found.units.size,
                    keep.size,
                    bItems.size,
                    if (read) " (platform read: ${dropped.size} not in_stock)" else " (no platform read)",
                    bOut.resolve("report.md"),
                )
                continue
            }
            if (phase == DeliveryPhase.PUTAWAY) {
                val due = readDue(out)
                val now = System.currentTimeMillis()
                log.info("{} {} putaway (dry): {} batch(es) in the plan, {} due by now", slug, date, due.size, due.values.count { it <= now })
                continue
            }
            val r = build(slug, date, chainDir, stateDir, lanes)
            writePlan(out, r, cover)
            rows += r
            val p = r.plan
            log.info(
                "{} {}: on hand {} of {}, order {} lines / {} units in {} request(s), put-away {} batch(es), top-up {} batch(es) ({} units), {} min; {}",
                slug, date, p.onHandUnits, p.targetUnits, p.order.size, p.orderUnits, p.receiveRequests, p.putAway.size, p.topUp.size, p.topUpUnits,
                fmt(r.minutes), r.window,
            )
            p.items.take(3).forEach { log.info("  body {} {}: {}", it.kind, it.extId, it.payload.toString().take(300)) }
        }
        if (!live && phase == DeliveryPhase.MORNING) {
            val summary =
                StringBuilder(
                    "slug\tdate\ton_hand\ttarget\torder_lines\tunits\treceive_requests\tputaway_batches\ttopup_batches\tminutes\tsteady_units\tsteady_lines\tsteady_minutes\n",
                )
            rows.forEach {
                val p = it.plan
                summary.append(
                    "${it.slug}\t${p.date}\t${p.onHandUnits}\t${p.targetUnits}\t${p.order.size}\t${p.orderUnits}\t${p.receiveRequests}\t" +
                        "${p.putAway.size}\t" +
                        "${p.topUp.size}\t${fmt(
                            it.minutes,
                        )}\t${fmt(it.steady.meanUnits)}\t${fmt(it.steady.meanLines)}\t${fmt(it.steady.minutes())}\n",
                )
            }
            Files.createDirectories(outRoot)
            Files.writeString(outRoot.resolve("summary.tsv"), summary.toString())
            log.info("DRY RUN: nothing sent, no client built; plans under {}, summary {}", outRoot, outRoot.resolve("summary.tsv"))
        }
        return 0
    }
}

/** Which part of the day's delivery a run does (`M8TRX_DELIVERY_PHASE`); see [DailyDeliveryMain]. */
enum class DeliveryPhase {
    MORNING,
    PUTAWAY,
    BACKLOG,
    ;

    companion object {
        fun parse(v: String?): DeliveryPhase? =
            if (v.isNullOrBlank()) MORNING else entries.firstOrNull { it.name.equals(v.trim(), ignoreCase = true) }
    }
}

/** One store's live delivery: the [phase] of it. */
class DeliveryLiveRun(
    private val slug: String,
    private val date: LocalDate,
    private val chainDir: Path,
    private val stateDir: Path,
    /** The day's delivery folder (`<out>/<slug>/delivery-<date>/`); the backlog runs in [backlogDir] beside it. */
    private val dayOut: Path,
    private val lanes: Int,
    private val moveSpacingMs: Long,
    private val ops: String,
    private val phase: DeliveryPhase = DeliveryPhase.MORNING,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private fun env(k: String) = System.getenv(k)?.takeIf { it.isNotBlank() }

    private val out: Path = if (phase == DeliveryPhase.BACKLOG) backlogDir(dayOut) else dayOut

    companion object {
        /** The backlog's own folder, per store: `<out>/<slug>/putaway-backlog/` (one backlog, whatever the date it is started). */
        fun backlogDir(dayOut: Path): Path = dayOut.resolveSibling("putaway-backlog")

        /** The put-away batches a `putaway` run sends now: due by [now] (0 = at once), in plan order. */
        fun dueNow(putAways: List<SendItem>, due: Map<String, Long>, now: Long): List<SendItem> = putAways.filter { (due[it.extId] ?: 0L) <= now }

        /**
         * `topup-complete.json` in the day's folder: the morning's receives and top-up moves are all confirmed on the results route. The
         * dated sale stream (`DatedStream`) draws a store's sales for the date only once it exists (or the store has opened), so a day's sales
         * come from a refilled floor. Written by [writeTopupMarker], never by a dry run.
         */
        fun topupMarker(dayOut: Path): Path = dayOut.resolve("topup-complete.json")

        fun writeTopupMarker(dayOut: Path, slug: String, date: LocalDate, at: Instant = Instant.now()) {
            ResetLivePlan.writeAtomic(topupMarker(dayOut), "{\"slug\":\"$slug\",\"date\":\"$date\",\"at\":\"$at\"}\n")
        }
    }

    fun run(): Int {
        val holdFile = DeliveryGate.holdFile(::env)
        if (Files.exists(holdFile)) {
            log.error("REFUSING: the stop file {} exists; nothing is sent until it is removed", holdFile)
            return 6
        }
        val keys = ChainKeys.load(chainDir.resolve(ChainKeys.DEFAULT_PATH.fileName)).store(slug)
        val model = buildSim(slug, chainDir = chainDir).model
        if (phase == DeliveryPhase.MORNING) {
            DeliveryGate.openRefusal(
                slug,
                date,
                model.hoursOn(date.dayOfWeek)?.first,
                keys.zone,
                nowMs(),
                env("M8TRX_DELIVERY_ALLOW_OPEN")?.toBoolean() == true,
            )?.let {
                log.error("REFUSING: {}", it)
                return 3
            }
        }
        val marker = ResetLivePlan.markerFile(out)
        val frozen = Files.exists(marker)
        if (phase == DeliveryPhase.PUTAWAY && !frozen) {
            // exit 0, not 3: the hourly timer must not raise an alarm every hour for a morning that did not run (the morning's own run does)
            log.warn("put-away {} {}: no morning run in {} (no {}); nothing to put away", slug, date, out, marker.fileName)
            return 0
        }
        val cover = env("M8TRX_RESET_BACKROOM_COVER_DAYS") ?: "plan rows"
        val built = if (frozen || phase != DeliveryPhase.MORNING) null else DailyDeliveryMain.build(slug, date, chainDir, stateDir, lanes)
        var backlogReport: String? = null
        val items = when {
            frozen -> ResetLivePlan.load(out)

            built != null -> built.plan.items

            else -> {
                // the backlog: the ledger's never-moved rack units, less what the platform does not hold in_stock (the read refuses on failure)
                val found = PutAwayBacklog.load(stateDir, slug)
                val (keep, dropped) = try {
                    val read = ExistenceCheck.liveDetails()
                    // one read of 200 EPCs every half second: a Denver backlog is about 60 reads
                    PutAwayBacklog.inStockOnPlatform(found.units) { chunk -> read(chunk).also { Thread.sleep(500) } }
                } catch (e: IllegalStateException) {
                    log.error("REFUSING: {}", e.message)
                    return 3
                }
                PutAwayBacklog.items(slug, date, keep).also { backlogReport = PutAwayBacklog.report(slug, date, found, keep, dropped, it) }
            }
        }
        log.info(
            "dailyDelivery LIVE {} {} {}: {} plan ({} items), out={}",
            phase,
            slug,
            date,
            if (frozen) "FROZEN (resuming)" else "fresh",
            items.size,
            out,
        )
        if (items.isEmpty()) {
            log.info("{} {}: nothing to send", phase, slug)
            if (phase == DeliveryPhase.MORNING) writeTopupMarker(out, slug, date)
            return 0
        }
        val oversize = ResetGate.oversizeReceives(items)
        if (oversize.isNotEmpty()) {
            log.error("REFUSING: receive requests carry at most {} tags; over the limit: {}", ResetGate.MAX_RECEIVE_TAGS, oversize.take(5))
            return 3
        }
        val space = ReceiveStock.readSpaces(stateDir.resolve("receive/stockroom-spaces.csv"))[slug]
        if (space == null) {
            log.error("REFUSING: no stockroom space id for {} in {}", slug, stateDir.resolve("receive/stockroom-spaces.csv"))
            return 3
        }
        val identity = BackroomZones.fetchIdentity(slug)
        val zones = BackroomZones.resolve(identity, space, BackroomZones.readOverride(BackroomZones.overrideFile(stateDir, slug)))
        val missing = BackroomZones.missing(items, zones)
        if (missing.isNotEmpty()) {
            log.error(
                "REFUSING: no stockroom zone id for rack(s) {}; write {} as 'BR-nn,<zone id>' lines",
                missing,
                BackroomZones.overrideFile(stateDir, slug),
            )
            return 3
        }
        val keyed = keys.zones.associate { it.code to FixtureZones.Keyed(it.zoneId, it.name) }
        val zoneProblems = FixtureZones.problems(identity, keys.salesFloorSpaceId, FixtureZones.needed(items, keyed))
        if (zoneProblems.isNotEmpty()) {
            zoneProblems.forEach { log.error("REFUSING: {}", it) }
            return 3
        }
        if (built != null) {
            DailyDeliveryMain.writePlan(out, built, "$cover days")
            ResetLivePlan.writeAtomic(marker, "{\"slug\":\"$slug\",\"date\":\"$date\",\"started\":\"${Instant.now()}\",\"items\":${items.size}}\n")
        } else if (!frozen) {
            // the backlog's plan is frozen the same way: a resume sends exactly the batches this run planned
            writeSchedule(out, items)
            Files.writeString(out.resolve("report.md"), backlogReport.orEmpty())
            ResetLivePlan.writeAtomic(marker, "{\"slug\":\"$slug\",\"backlog\":true,\"started\":\"${Instant.now()}\",\"items\":${items.size}}\n")
        }
        val runLog = out.resolve("live-run.log")

        fun event(s: String) {
            log.info("{}", s)
            synchronized(runLog) { Files.writeString(runLog, "${Instant.now()} $s\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND) }
        }
        event("LIVE RUN $phase start $slug $date frozen=$frozen items=${items.size}")

        val zoneCode = keys.zones.associate { it.zoneId to it.code }
        val placements = stateDir.resolve("moves/placements.csv")
        val answers = out.resolve("answers.tsv")
        val verifiedFile = out.resolve("verified.tsv")
        val rackDefault = model.stockPlan.filter { it.kind == "backroom" }.minOfOrNull { it.zone } ?: "BR-01"
        val ledger = SentLedger(ResetLivePlan.sentLedgerFile(out))
        val due = DailyDeliveryMain.readDue(out)
        val receives = items.filter { it.kind == "receive" }
        val topUps = items.filter(DailyDelivery::isTopUp)
        val putAways = items.filter(DailyDelivery::isPutAway)
        if (phase == DeliveryPhase.PUTAWAY && receives.any { !ledger.isSent(it.extId) }) {
            // the morning stopped before its receives were through (it raised its own alarm); a put-away now would move units not yet received
            event(
                "put-away waits: ${receives.count {
                    !ledger.isSent(it.extId)
                }} receive request(s) of the morning are not accepted; re-run the morning first",
            )
            return 0
        }
        val live = LiveSender.create(true, slug, chainDir, stateDir, zones)
        val sender = DeliverySender(
            live,
            slug,
            answers,
            limiter = RollingItemLimiter(),
            receivesRunning = { receives.any { !ledger.isSent(it.extId) } },
        )
        val verifier = MoveVerifier(
            LiveResults.reader(ConnectConfig.fromEnv()),
            { DeliveryBooks.bookMove(placements, it, zoneCode, date) },
            onEvent = ::event,
            onSettled = { id, how ->
                Files.writeString(verifiedFile, "$id\t$how\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND)
            },
        )
        live.onAnswer = { item, body ->
            val (key, at) = EventKey.of(body)
            sender.appendAnswer(item.extId, key, at)
            if (item.kind == "move") {
                if (key.isBlank()) {
                    verifier.fail("${item.extId}: the webhook answer carries no eventKey (is services #535 deployed?): ${body?.take(200)}")
                } else {
                    verifier.track(item, key)
                }
            }
        }
        // moves accepted by an earlier run but not yet verified there: read them again from their stored keys
        // only a batch the platform CONFIRMED is settled; one listed unconfirmed is read again
        val settledBefore = if (Files.exists(verifiedFile)) {
            Files.readAllLines(verifiedFile).filter { it.substringAfter('\t', "") == "booked" }.map { it.substringBefore('\t') }.toSet()
        } else {
            emptySet()
        }
        val keysByMove = DeliverySender.readKeys(answers)
        items.filter { it.kind == "move" && ledger.isSent(it.extId) && it.extId !in settledBefore }.forEach { m ->
            keysByMove[m.extId]?.takeIf { it.isNotBlank() }?.let { verifier.track(m, it) }
                ?: verifier.fail("${m.extId} was accepted by an earlier run but has no event key in $answers")
        }
        val poller = Thread({
            while (true) {
                try {
                    Thread.sleep(10_000)
                    verifier.poll()
                } catch (e: InterruptedException) {
                    return@Thread
                } catch (e: Exception) {
                    event("results read failed (tried again in 10 s): ${e.javaClass.simpleName}: ${e.message}")
                }
            }
        }, "delivery-verify").also {
            it.isDaemon = true
            it.start()
        }
        val books = DeliveryBooks(ResetBooks(stateDir, slug, date, zoneCode, "receive-delivery") { ean -> model.homeRack[ean] ?: rackDefault })
        val params = ResetLiveParams(
            receiveLanes = lanes,
            moveSpacingMs = moveSpacingMs,
            directiveSpacingMs = 2_000,
            healthPollMs = 5_000,
            idlePollMs = 1_000,
            midnightMs = 0,
        )

        fun send(name: String, list: List<SendItem>): ResetLiveRunner.Result {
            event("PHASE $name: ${list.count { !ledger.isSent(it.extId) }} of ${list.size} item(s) to send")
            return ResetLiveRunner(
                list, sender, RetryPolicy(), ledger, books, params,
                { Files.exists(holdFile) || verifier.bad != null || sender.slow != null },
                SystemResetClock, onEvent = ::event,
                onProgress = { p -> ResetLivePlan.writeAtomic(out.resolve("progress.json"), ResetLivePlan.progressJson(p)) },
                lanesNow = { lanes },
            ).run()
        }

        fun halted(r: ResetLiveRunner.Result?): Int? {
            verifier.bad?.let {
                event("HALT (results route): $it")
                return 1
            }
            sender.slow?.let {
                event("HALT slow answer, $it: the server's queue is full; tell the server lane, re-run resumes")
                return 1
            }
            if (r != null && r.end == ResetLiveRunner.End.HALTED) return 1
            if (r != null && r.end == ResetLiveRunner.End.HOLD) return 6
            return null
        }

        /** Sends [list] and waits until the results route settles it; null when it all went through, else the exit code. */
        fun sendVerified(name: String, list: List<SendItem>): Int? {
            val r = send(name, list)
            halted(r)?.let { return it }
            if (!verifier.drain(600_000)) {
                halted(null)?.let { return it }
                event("HALT: ${verifier.pendingCount} batch(es) of $name are not settled on the results route after 10 min; re-run resumes")
                return 1
            }
            return halted(null)
        }
        fun complete(): Int {
            val done = ConnectMappers.snake.createObjectNode()
            done.put("slug", slug)
            done.put("phase", phase.name.lowercase())
            done.put("date", date.toString())
            done.put("finished", Instant.now().toString())
            done.put("move_batches_booked", verifier.confirmedBatches)
            done.put("units_booked", verifier.confirmedUnits)
            done.putArray("unconfirmed").also { a -> verifier.unconfirmed.forEach { a.add(it) } }
            ResetLivePlan.writeAtomic(
                out.resolve(if (phase == DeliveryPhase.BACKLOG) "backlog-complete.json" else "delivery-complete.json"),
                ConnectMappers.snake.writerWithDefaultPrettyPrinter().writeValueAsString(done) + "\n",
            )
            event(
                "DONE $phase $slug $date: ${verifier.confirmedBatches} move batch(es) / ${verifier.confirmedUnits} unit(s) booked this run, " +
                    "${verifier.unconfirmed.size} unconfirmed",
            )
            return 0
        }
        try {
            when (phase) {
                DeliveryPhase.MORNING -> {
                    if (frozen && !Files.exists(DailyDeliveryMain.dueFile(out))) {
                        // a frozen plan from before 2026-12-15 (no due file) put every received unit on a rack and then topped up from the
                        // racks: run it in ITS order, or a put-away sent after the top-up would take a unit back off the floor
                        sendVerified("1 receive + put-away (older plan)", receives + putAways)?.let { return it }
                        sendVerified("2 top-up (older plan)", topUps)?.let { return it }
                        writeTopupMarker(out, slug, date)
                        return complete()
                    }
                    sendVerified("1 receive + top-up", receives + topUps)?.let { return it }
                    writeTopupMarker(out, slug, date)
                    val now = dueNow(putAways, due, nowMs())
                    if (now.size < putAways.size) {
                        event("put-away: ${putAways.size - now.size} batch(es) wait for the quiet hours (putaway-due.tsv); ${now.size} go now")
                    }
                    if (now.isNotEmpty()) sendVerified("2 put-away", now)?.let { return it }
                    if (now.size < putAways.size) return 0
                }

                DeliveryPhase.PUTAWAY -> {
                    if (Files.exists(out.resolve("delivery-complete.json")) && putAways.all { ledger.isSent(it.extId) } &&
                        verifier.pendingCount == 0
                    ) {
                        log.info("put-away {} {}: the day's delivery is complete", slug, date)
                        return 0
                    }
                    val now = dueNow(putAways, due, nowMs())
                    sendVerified("put-away (due by now)", now)?.let { return it }
                    val left = putAways.count { !ledger.isSent(it.extId) }
                    if (left > 0) {
                        event("put-away: $left batch(es) not yet due")
                        return 0
                    }
                }

                DeliveryPhase.BACKLOG -> sendVerified("backlog put-away", items)?.let { return it }
            }
        } finally {
            poller.interrupt()
        }
        return complete()
    }

    /** The schedule file a frozen plan is loaded from ([ResetLivePlan.load]), for a plan that is not a delivery's (the backlog). */
    private fun writeSchedule(out: Path, items: List<SendItem>) {
        Files.createDirectories(out)
        Files.newBufferedWriter(out.resolve("schedule.jsonl")).use { w ->
            items.forEach { i ->
                val n = ConnectMappers.snake.createObjectNode()
                n.put("seq", i.seq)
                n.put("due_offset_ms", i.dueMs)
                n.put("kind", i.kind)
                n.put("route", i.route.label)
                n.put("ext_id", i.extId)
                n.put("units", i.epcs.size)
                n.put("after_local_midnight", false)
                n.set<JsonNode>("payload", i.payload)
                w.write(ConnectMappers.snake.writeValueAsString(n))
                w.write("\n")
            }
        }
    }
}

fun main() {
    exitProcess(DailyDeliveryMain.run())
}
