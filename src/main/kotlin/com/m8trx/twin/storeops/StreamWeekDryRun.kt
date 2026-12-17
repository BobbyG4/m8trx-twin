package com.m8trx.twin.storeops

import com.m8trx.twin.connect.DatedStream
import com.m8trx.twin.connect.ReceiveStock
import com.m8trx.twin.connect.RestockMoves
import com.m8trx.twin.connect.csvSplit
import com.m8trx.twin.history.ChainKeys
import com.m8trx.twin.history.RecentDay
import com.m8trx.twin.ops.StoreStock
import com.m8trx.twin.storeday.buildSim
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.system.exitProcess

/**
 * `./gradlew streamWeekDryRun` - OFFLINE acceptance of the stream + the daily delivery over N consecutive days. A COPY of the box ledger
 * ([ENV_STATE]) is made in a temp dir and only the copy is ever written. Per store and day, in this order (sales are drawn AFTER the
 * morning top-up): the REAL [DailyDeliveryMain.build] plans the morning delivery from the temp ledger; every item is booked with the
 * live run's own [ResetBooks]; the day's baskets ([RecentDay]) are allocated to real units ([DatedStream.allocate]) from the temp
 * ledger; the allocated EPCs are appended to the temp `sold-epcs.txt` so the next morning's delivery sees them gone. Nothing is sent.
 *
 * Env: `M8TRX_WEEK_STATE` (required) - `M8TRX_WEEK_FROM` (2026-12-18) - `M8TRX_WEEK_DAYS` (7) - `M8TRX_WEEK_STORES` - `M8TRX_STREAM_SEED`
 * (20261016) - `M8TRX_CHAIN_DIR` - `M8TRX_STREAM_SUB_MAX_RATIO` (read as the stream reads it) - thresholds `M8TRX_WEEK_MAX_DEV` (0.10),
 * `M8TRX_WEEK_MAX_LOST` (0.10), `M8TRX_WEEK_PREMIUM_PER_WEEK` (3, scaled by days/7, rounded up).
 */
object StreamWeekDryRun {
    private const val PREMIUM_USD = 2000.0
    private const val DEFAULT_STORES = "dec-fr-lille,dec-fr-bordeaux,dec-fr-lyon,dec-fr-marseille,dec-kr-seoul,dec-kr-busan,dec-fr-paris"

    private fun env(k: String) = System.getenv(k)?.takeIf { it.isNotBlank() }

    class DayRow(
        val slug: String,
        val date: LocalDate,
        val closed: Boolean,
        val planned: Double,
        val soldUsd: Double,
        val soldLocal: Double,
        val units: Int,
        val wanted: Int,
        val substituted: Int,
        val lost: Int,
        val lostUsd: Double,
        val wantedUsd: Double,
        val premium: Int,
        val topUpUnits: Int,
        val receivedUnits: Int,
        val dept: Map<String, DatedStream.DeptStats>,
    )

    /** price_usd / price_local per EAN from the store's assortment. */
    private fun loadPrices(file: Path): Map<String, Pair<Double, Double>> {
        val lines = Files.readAllLines(file)
        val h = csvSplit(lines.first())
        val iE = h.indexOf("ean")
        val iU = h.indexOf("price_usd")
        val iL = h.indexOf("price_local")
        return lines.drop(1).mapNotNull { l ->
            val c = csvSplit(l)
            val u = c.getOrNull(iU)?.toDoubleOrNull() ?: return@mapNotNull null
            c[iE].trim() to (u to (c.getOrNull(iL)?.toDoubleOrNull() ?: 0.0))
        }.toMap()
    }

    /**
     * The ONE place the day's allocation is called, with the store's rolling premium allowance (as `DatedStream.run` passes it).
     */
    private fun allocateDay(
        day: RecentDay.Day,
        rows: List<DatedStream.EpcRow>,
        exclude: Set<String>,
        runId: String,
        catalog: Map<String, Pair<String, Double>>,
        maxRatio: Double,
        premiumAllowance: Int,
    ): DatedStream.StorePlan = DatedStream.allocate(day, rows, exclude, runId, catalog, maxRatio, premiumAllowance, PREMIUM_USD)

    private fun copyDir(from: Path, to: Path) {
        Files.walk(from).use { s ->
            s.forEach { p ->
                val t = to.resolve(from.relativize(p).toString())
                if (Files.isDirectory(p)) Files.createDirectories(t) else Files.copy(p, t, StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }

    private fun dayOf(
        slug: String,
        date: LocalDate,
        recent: RecentDay,
        chainDir: Path,
        state: Path,
        runId: String,
        maxRatio: Double,
        prices: Map<String, Pair<Double, Double>>,
        catalog: Map<String, Pair<String, Double>>,
        zoneCode: Map<String, String>,
        model: com.m8trx.twin.storeday.StoreDayModel,
        seed: Long,
        /** Premium units this tool already sold for the store in the 6 days before [date] (its own simulated days). */
        priorPremium: Int,
    ): DayRow {
        val day = recent.run(slug, date)
            ?: return DayRow(slug, date, true, 0.0, 0.0, 0.0, 0, 0, 0, 0, 0.0, 0.0, 0, 0, 0, emptyMap())
        // 1. morning delivery: the real planner on the temp ledger, every item booked as the live run books an accepted one
        val run = DailyDeliveryMain.build(slug, date, chainDir, state, 1)
        val rackDefault = model.stockPlan.filter { it.kind == "backroom" }.minOfOrNull { it.zone } ?: "BR-01"
        val books = ResetBooks(state, slug, date, zoneCode, "receive-delivery") { ean -> model.homeRack[ean] ?: rackDefault }
        run.plan.items.forEach { books.record(it) }
        // 2. sales: as DatedStream.run does for one store (priorSold + reservedElsewhere + missing; on-hand from received + placements)
        val sold = StoreStock.readLines(state.resolve("sold-epcs.txt"))
        val missing = StoreStock.readLines(StoreStock.missingFile(state))
        val reserved = reservedByPlans(state.resolve("stream"))
        val received = ReceiveStock.readStock(ReceiveStock.stockFile(state.resolve("receive"))).filter { it.slug == slug }
        val rows = DatedStream.onHand(chainDir, slug, received, RestockMoves.readPlacements(state.resolve("moves/placements.csv")))
        // the live allowance: the real plan files of the 6 prior dates (present in the copy for days before the window) + this tool's days
        val fromPlans = DatedStream.premiumAllowanceFromPlans(
            state.resolve("stream"),
            date,
            seed,
            slug,
            rows.associate { it.epc to it.ean },
            catalog.mapValues { it.value.second },
            PREMIUM_USD,
            DatedStream.PREMIUM_PER_WEEK_DEFAULT,
        )
        val allowance = maxOf(0, fromPlans - priorPremium)
        val plan = allocateDay(day, rows, sold + missing + reserved, runId, catalog, maxRatio, allowance)
        // 3. apply: the next morning's ledger sees these units gone
        val epcs = plan.sales.flatMap { it.epcs }
        StoreStock.appendLines(state.resolve("sold-epcs.txt"), epcs)
        val eanOf = rows.associate { it.epc to it.ean }
        val ps = epcs.map { prices[eanOf[it]] ?: (0.0 to 0.0) }
        return DayRow(
            slug, date, false, day.cents / 100.0, ps.sumOf { it.first }, ps.sumOf { it.second }, epcs.size,
            plan.byDepartment.values.sumOf { it.wantedLines }, plan.substitutedLines, plan.lostLines, plan.lostUsd, plan.wantedUsd,
            ps.count { it.first >= PREMIUM_USD }, run.plan.topUpUnits, run.plan.received.size, plan.byDepartment,
        )
    }

    private fun reservedByPlans(dir: Path): Set<String> {
        if (!Files.isDirectory(dir)) return emptySet()
        return Files.list(dir).use { it.toList() }.filter { it.fileName.toString().endsWith(".plan.csv") }
            .flatMap { DatedStream.readPlan(it).flatMap { p -> p.epcs } }.toSet()
    }

    private fun pct(x: Double) = "%.1f%%".format(x * 100)

    fun run(): Int {
        val src = Path.of(
            env("M8TRX_WEEK_STATE") ?: error("M8TRX_WEEK_STATE (a COPY of the box .twin-state) is required"),
        ).toAbsolutePath().normalize()
        require(Files.isDirectory(src)) { "M8TRX_WEEK_STATE $src is not a directory" }
        require(!src.toString().startsWith("/opt/m8trx")) { "REFUSING: $src looks like the live box state; pass a copy" }
        val from = LocalDate.parse(env("M8TRX_WEEK_FROM") ?: "2026-12-18")
        val days = env("M8TRX_WEEK_DAYS")?.toInt() ?: 7
        val stores = (env("M8TRX_WEEK_STORES") ?: DEFAULT_STORES).split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val seed = env("M8TRX_STREAM_SEED")?.toLongOrNull() ?: 20261016L
        val chainDir = Path.of(env("M8TRX_CHAIN_DIR") ?: "reference/data/chain")
        val maxRatio = env("M8TRX_STREAM_SUB_MAX_RATIO")?.trim()?.toDoubleOrNull()?.takeIf { it > 1.0 } ?: DatedStream.SUB_MAX_RATIO_DEFAULT
        val maxDev = env("M8TRX_WEEK_MAX_DEV")?.toDouble() ?: 0.10
        val maxLost = env("M8TRX_WEEK_MAX_LOST")?.toDouble() ?: 0.10
        val premCap = ceil((env("M8TRX_WEEK_PREMIUM_PER_WEEK")?.toDouble() ?: 3.0) * days / 7.0).toInt()

        val state = Files.createTempDirectory("week-dry-run-state")
        copyDir(src, state)
        println("state copy: $src -> $state (only the copy is written)")
        // 0. units already committed to earlier days' plans count as sold
        val committed = reservedByPlans(state.resolve("stream"))
        StoreStock.appendLines(state.resolve("sold-epcs.txt"), committed.sorted())
        println("committed by existing stream plans: ${committed.size} units; from=$from days=$days seed=$seed maxRatio=$maxRatio stores=$stores")

        val recent = RecentDay(seed, chainDir)
        val keys = ChainKeys.load(chainDir.resolve(ChainKeys.DEFAULT_PATH.fileName))
        val perStore = stores.associateWith { mutableListOf<DayRow>() }
        val ctx = stores.associateWith { slug ->
            Triple(
                buildSim(slug).model,
                keys.store(slug).zones.associate { it.zoneId to it.code },
                loadPrices(chainDir.resolve("stores/$slug/assortment.csv")) to
                    DatedStream.loadCatalog(chainDir.resolve("stores/$slug/assortment.csv")),
            )
        }
        for (d in 0 until days) {
            val date = from.plusDays(d.toLong())
            for (slug in stores) {
                val (model, zoneCode, pc) = ctx.getValue(slug)
                val runId = "week-dry-${date.toString().replace("-", "")}-$seed"
                val prior = perStore.getValue(slug).filter { !it.date.isBefore(date.minusDays(6)) }.sumOf { it.premium }
                perStore.getValue(slug) +=
                    dayOf(slug, date, recent, chainDir, state, runId, maxRatio, pc.first, pc.second, zoneCode, model, seed, prior)
            }
        }

        val out = ArrayList<String>()
        val tsv = ArrayList<String>()
        tsv += "section\tstore\tkey\tplanned\tsold_usd\tsold_local\tunits\twanted\tsubstituted\tlost\tlost_usd\tpremium\ttopup\treceived"
        var allPass = true
        for (slug in stores) {
            val rs = perStore.getValue(slug)
            out += ""
            out += "== $slug =="
            out += "date        planned_usd  sold_usd  sold_local  units  wanted  subst  lost  lost_usd  premium  topup  received"
            rs.forEach { r ->
                if (r.closed) {
                    out += "${r.date}  closed"
                    tsv += "day\t$slug\t${r.date}\tclosed"
                } else {
                    out += "%s  %11.0f  %8.0f  %10.0f  %5d  %6d  %5d  %4d  %8.0f  %7d  %5d  %8d".format(
                        r.date, r.planned, r.soldUsd, r.soldLocal, r.units, r.wanted, r.substituted, r.lost, r.lostUsd, r.premium,
                        r.topUpUnits, r.receivedUnits,
                    )
                    tsv += "day\t$slug\t${r.date}\t%.2f\t%.2f\t%.2f\t%d\t%d\t%d\t%d\t%.2f\t%d\t%d\t%d".format(
                        r.planned, r.soldUsd, r.soldLocal, r.units, r.wanted, r.substituted, r.lost, r.lostUsd, r.premium, r.topUpUnits,
                        r.receivedUnits,
                    )
                }
            }
            val planned = rs.sumOf { it.planned }
            val soldUsd = rs.sumOf { it.soldUsd }
            val lostUsd = rs.sumOf { it.lostUsd }
            val wantedUsd = rs.sumOf { it.wantedUsd }
            val premium = rs.sumOf { it.premium }
            val dev = if (planned > 0) soldUsd / planned - 1 else 0.0
            val lostPct = if (wantedUsd > 0) lostUsd / wantedUsd else 0.0
            out += "total: planned %.0f sold %.0f (local %.0f) units %d wanted %d subst %d lost %d (%.0f) premium %d topup %d received %d".format(
                planned, soldUsd, rs.sumOf { it.soldLocal }, rs.sumOf { it.units }, rs.sumOf { it.wanted }, rs.sumOf { it.substituted },
                rs.sumOf { it.lost }, lostUsd, premium, rs.sumOf { it.topUpUnits }, rs.sumOf { it.receivedUnits },
            )
            out += "sold vs planned ${pct(dev)} | lost ${pct(lostPct)} | premium units $premium"
            tsv += "total\t$slug\t-\t%.2f\t%.2f\t%.2f\t%d\t%d\t%d\t%d\t%.2f\t%d\t%d\t%d".format(
                planned, soldUsd, rs.sumOf { it.soldLocal }, rs.sumOf { it.units }, rs.sumOf { it.wanted }, rs.sumOf { it.substituted },
                rs.sumOf { it.lost }, lostUsd, premium, rs.sumOf { it.topUpUnits }, rs.sumOf { it.receivedUnits },
            )
            out += "department            wanted  wanted_usd  as_wanted  substituted  sub_wanted_usd->sub_sold_usd  lost  lost_usd"
            val depts = rs.flatMap { it.dept.keys }.toSortedSet()
            depts.forEach { dn ->
                val s = rs.mapNotNull { it.dept[dn] }
                out += "%-20s  %6d  %10.0f  %9d  %11d  %14.0f -> %-10.0f  %4d  %8.0f".format(
                    dn, s.sumOf { it.wantedLines }, s.sumOf { it.wantedUsd }, s.sumOf { it.asWantedLines }, s.sumOf { it.subLines },
                    s.sumOf { it.subWantedUsd }, s.sumOf { it.subSoldUsd }, s.sumOf { it.lostLines }, s.sumOf { it.lostUsd },
                )
                tsv += "dept\t$slug\t$dn\t-\t%.2f\t-\t-\t%d\t%d\t%d\t%.2f\t-\t-\t-".format(
                    s.sumOf { it.soldUsd },
                    s.sumOf { it.wantedLines },
                    s.sumOf { it.subLines },
                    s.sumOf { it.lostLines },
                    s.sumOf { it.lostUsd },
                )
            }
            val fails = buildList {
                if (abs(dev) > maxDev) add("|sold vs planned| ${pct(abs(dev))} > ${pct(maxDev)}")
                if (lostPct >= maxLost) add("lost ${pct(lostPct)} >= ${pct(maxLost)}")
                if (premium > premCap) add("premium $premium > $premCap")
            }
            if (fails.isNotEmpty()) allPass = false
            val verdict = if (fails.isEmpty()) "PASS $slug" else "FAIL $slug: ${fails.joinToString("; ")}"
            tsv += "verdict\t$slug\t$verdict"
            out += verdict
        }
        out += ""
        out += "== summary =="
        tsv.filter { it.startsWith("verdict") }.forEach { out += it.substringAfterLast('\t') }
        out.forEach(::println)
        val file = Path.of("out/week-dry-run/$from-${days}d.tsv")
        Files.createDirectories(file.parent)
        Files.write(file, tsv, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)
        println("wrote $file (temp state $state)")
        // a FAIL verdict is a report line, not a build failure, unless M8TRX_WEEK_STRICT=true
        return if (allPass || env("M8TRX_WEEK_STRICT")?.toBoolean() != true) 0 else 1
    }
}

fun main() {
    exitProcess(StreamWeekDryRun.run())
}
