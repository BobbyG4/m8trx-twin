package com.m8trx.twin.connect

import com.m8trx.twin.history.RecentDay
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.util.Locale

/**
 * Offline, read only: one date's REAL stream sales against plan, per store, from a COPY of the box's ledger.
 *
 * Planned = the day's shoppers' basket value (`RecentDay`, the live sampler: floor-carried demand on), what the stream aimed at.
 * Sold = the catalog value (USD) of the units actually sent: receipt in the `.sent` ledger and unit in the sold-log, floor-guard swaps
 * applied. Each receipt's units are lined up with its shopper's basket ([lineUp]) to count lines sold as wanted, substituted (and how
 * many of those fall outside the 2x price band), and lost. Units of $2,000 and up are counted. A receipt whose time does not match its
 * shopper is counted as unmatched, never guessed.
 *
 * Env: `M8TRX_DAYREPORT_STATE` (the ledger copy; `/opt/m8trx` refused) · `M8TRX_DAYREPORT_DATE` (yyyy-mm-dd) · `M8TRX_DAYREPORT_STORES`
 * (the six + Paris) · `M8TRX_DAYREPORT_SEED` (20261016). Prints a table and writes `out/stream-day-report/<date>.tsv`. Sends nothing.
 */
private val log = LoggerFactory.getLogger("StreamDayReport")

private val SEVEN = listOf("dec-fr-lille", "dec-fr-bordeaux", "dec-fr-lyon", "dec-fr-marseille", "dec-kr-seoul", "dec-kr-busan", "dec-fr-paris")

fun main() {
    val env = System.getenv()
    val stateDir = Path.of(env["M8TRX_DAYREPORT_STATE"] ?: error("M8TRX_DAYREPORT_STATE (a COPY of .twin-state) is required"))
    require(!stateDir.toAbsolutePath().normalize().toString().startsWith("/opt/m8trx")) { "refusing the live box ledger: copy it first" }
    val date = LocalDate.parse(env["M8TRX_DAYREPORT_DATE"] ?: error("M8TRX_DAYREPORT_DATE is required"))
    val seed = env["M8TRX_DAYREPORT_SEED"]?.toLongOrNull() ?: RecentDay.HISTORY_SEED
    val stores = env["M8TRX_DAYREPORT_STORES"]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: SEVEN
    val chainDir = Path.of("reference/data/chain")
    val runId = "twin-day-${date.toString().replace("-", "")}-$seed"
    val streamDir = stateDir.resolve("stream")
    val plan = DatedStream.readPlan(streamDir.resolve("$runId.plan.csv"))
    val sentIds = streamDir.resolve("$runId.sent").let {
        if (Files.exists(it)) Files.readAllLines(it).map { l -> l.trim() }.toHashSet() else HashSet()
    }
    val swaps = DatedStream.readSwaps(streamDir.resolve("$runId.swaps.csv")).associate { it.orig to it.new }
    val allocated = DatedStream.allocatedFile(streamDir.resolve("$runId.plan.csv")).let {
        if (Files.exists(it)) Files.readAllLines(it).toSet() else null
    }
    val sold = Files.readAllLines(stateDir.resolve("sold-epcs.txt")).map { it.trim().substringBefore(",") }.filter { it.isNotEmpty() }.toHashSet()
    val eanByEpc = HashMap<String, String>()
    stores.forEach { s -> DatedStream.loadEpcRows(chainDir.resolve("stores/$s/epcs.csv")).forEach { eanByEpc[it.epc] = it.ean } }
    ReceiveStock.readStock(stateDir.resolve("receive/received-stock.csv")).forEach { eanByEpc.putIfAbsent(it.epc, it.ean) }
    val recent = RecentDay(seed, chainDir)

    val header = "store\tallocated\tplanned_usd\tsold_usd\tvs_plan_pct\twanted_lines\tas_wanted\tsubstituted\tsub_out_of_band\tlost_lines\t" +
        "lost_pct_usd\tunits_2000usd_plus\tunsent_units\tunmatched_receipts"
    val rows = ArrayList<String>()
    for (slug in stores) {
        val cat = DatedStream.loadCatalog(chainDir.resolve("stores/$slug/assortment.csv"))
        val day = recent.run(slug, date)
        if (day == null) {
            rows += "$slug\tclosed"
            continue
        }
        val planned = day.cents / 100.0
        val sales = plan.filter { it.store == slug }
        val byIdx = sales.associateBy { it.saleId.substringAfterLast('-').toIntOrNull() }
        var soldUsd = 0.0
        var wanted = 0
        var asWanted = 0
        var subs = 0
        var oob = 0
        var lostLines = 0
        var lostUsd = 0.0
        var wantedUsd = 0.0
        var premium = 0
        var unsent = 0
        var unmatched = 0
        day.txns.forEachIndexed { i, t ->
            wanted += t.lines.size
            wantedUsd += t.lines.sumOf { it.priceUsd }
            val s = byIdx[i + 1]
            if (s == null) {
                lostLines += t.lines.size
                lostUsd += t.lines.sumOf { it.priceUsd }
                return@forEachIndexed
            }
            val eans = s.epcs.map { eanByEpc[it] ?: "?" }
            val lu = if (t.at == s.at) lineUp(eans, { cat[it]?.first }, t.lines.map { it.ean to it.department }) else LineUp(emptyList(), false)
            if (!lu.ok) {
                unmatched++
                return@forEachIndexed
            }
            val filled = lu.wanted.filterNotNull().toSet()
            t.lines.forEachIndexed { j, l ->
                if (j !in filled) {
                    lostLines++
                    lostUsd += l.priceUsd
                }
            }
            val receiptSent = sentIds.any { it == s.saleId || it.startsWith(s.saleId + "#") }
            s.epcs.forEachIndexed { u, epc ->
                val line = t.lines[lu.wanted[u]!!]
                val ean = eans[u]
                val usd = cat[ean]?.second ?: 0.0
                if (ean == line.ean) {
                    asWanted++
                } else {
                    subs++
                    if (usd > 0 && line.priceUsd > 0 &&
                        maxOf(usd, line.priceUsd) / minOf(usd, line.priceUsd) > DatedStream.SUB_MAX_RATIO_DEFAULT
                    ) {
                        oob++
                    }
                }
                val tag = swaps[epc] ?: epc
                if (receiptSent && tag != DatedStream.DROPPED && tag in sold) {
                    soldUsd += usd
                    if (usd >= DatedStream.PREMIUM_USD_DEFAULT) premium++
                } else {
                    unsent++
                }
            }
        }
        val alloc = when {
            allocated == null && sales.isNotEmpty() -> "legacy"
            allocated != null && slug in allocated -> "yes"
            else -> "not_yet"
        }
        rows += listOf(
            slug, alloc, "%.0f".format(Locale.ROOT, planned), "%.0f".format(Locale.ROOT, soldUsd),
            if (planned > 0) "%+.1f".format(Locale.ROOT, (soldUsd - planned) / planned * 100) else "",
            wanted, asWanted, subs, oob, lostLines,
            if (wantedUsd > 0) "%.1f".format(Locale.ROOT, lostUsd / wantedUsd * 100) else "",
            premium, unsent, unmatched,
        ).joinToString("\t")
    }
    val out = Path.of("out/stream-day-report")
    Files.createDirectories(out)
    Files.write(out.resolve("$date.tsv"), listOf(header) + rows)
    log.info("{} — real stream sales vs plan (USD, catalog prices); nothing sent\n{}\n{}", date, header, rows.joinToString("\n"))
}
