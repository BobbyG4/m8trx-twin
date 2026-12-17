package com.m8trx.twin.connect

import com.m8trx.twin.history.RecentDay
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.util.Locale

/**
 * Offline, read only: every SUBSTITUTED unit the dated stream sold, per store, from a COPY of the box's ledger.
 *
 * The plan files keep only receipt → units, not what each shopper wanted. The wanted baskets are rebuilt with the sampler as it ran
 * before the floor-demand change (`RecentDay(floorDemand = false)`, byte for byte the old draw) and lined up with the receipt's units:
 * receipt `…-<slug>-NNNN` is the day's transaction NNNN; its units are the basket's lines in order, a lost line leaving no unit. A unit
 * whose EAN is the wanted line's is sold as wanted; one of another EAN in the same department is a substitute. The old stream lost a line
 * only when its department had no stock left that day, so a lost line can never shift a later unit onto the wrong line.
 *
 * The rebuild is checked, not trusted: each receipt's time must equal its transaction's, and every unit must fit a line. A receipt that
 * fails either is counted as UNMATCHED and listed apart, never guessed.
 *
 * Prices: sent = what the stream sent for that unit (the store's price book at the sale moment: the twin's sent price memory, else the
 * list price, in the store's currency); wanted = the wanted EAN's price from the same book at the same moment. USD = the catalog price.
 * A unit is listed as sent when its receipt is in the `.sent` ledger and the unit is in the sold-log. Recorded floor-guard swaps are
 * applied (same EAN, another tag); a unit the guard dropped is listed as not sent.
 *
 * Env: `M8TRX_SUBLIST_STATE` (the ledger copy, a `.twin-state` dir; `/opt/m8trx` refused) · `M8TRX_SUBLIST_FROM` / `_TO` (yyyy-mm-dd,
 * inclusive; default every plan file) · `M8TRX_SUBLIST_STORES` (the six) · `M8TRX_SUBLIST_SEED` (20261016) · `M8TRX_SUBLIST_OUT`
 * (`out/substitute-sales`). Writes `<out>/<slug>.csv`, `<out>/unmatched.csv` and `<out>/summary.tsv`. Sends nothing.
 */
private val log = LoggerFactory.getLogger("SubstituteSalesList")

private val SIX = listOf("dec-fr-lille", "dec-fr-bordeaux", "dec-fr-lyon", "dec-fr-marseille", "dec-kr-seoul", "dec-kr-busan")

internal data class LineUp(val wanted: List<Int?>, val ok: Boolean)

/**
 * Lines up [unitEans] (a receipt's units, in order) with [wanted] (the basket's lines: EAN + department): for each unit the index of the
 * line it filled. A unit of the line's own EAN fills it as wanted; otherwise the first remaining line of the unit's department is a
 * substitute, skipping lost lines before it. Not ok when a unit fits no remaining line.
 */
internal fun lineUp(unitEans: List<String>, unitDept: (String) -> String?, wanted: List<Pair<String, String>>): LineUp {
    var j = 0
    val out = ArrayList<Int?>(unitEans.size)
    for (ean in unitEans) {
        val d = unitDept(ean)
        var k = j
        while (k < wanted.size && wanted[k].first != ean && wanted[k].second != d) k++
        if (k >= wanted.size) return LineUp(out + List(unitEans.size - out.size) { null }, false)
        out += k
        j = k + 1
    }
    return LineUp(out, true)
}

fun main() {
    val env = System.getenv()
    val stateDir = Path.of(env["M8TRX_SUBLIST_STATE"] ?: error("M8TRX_SUBLIST_STATE (a COPY of .twin-state) is required"))
    require(!stateDir.toAbsolutePath().normalize().toString().startsWith("/opt/m8trx")) { "refusing the live box ledger: copy it first" }
    val seed = env["M8TRX_SUBLIST_SEED"]?.toLongOrNull() ?: RecentDay.HISTORY_SEED
    val stores = env["M8TRX_SUBLIST_STORES"]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: SIX
    val from = env["M8TRX_SUBLIST_FROM"]?.let { LocalDate.parse(it) }
    val to = env["M8TRX_SUBLIST_TO"]?.let { LocalDate.parse(it) }
    val out = Path.of(env["M8TRX_SUBLIST_OUT"] ?: "out/substitute-sales")
    val chainDir = Path.of("reference/data/chain")
    val streamDir = stateDir.resolve("stream")
    Files.createDirectories(out)

    val dates = Files.list(streamDir).use { s ->
        s.map { it.fileName.toString() }
            .filter { it.startsWith("twin-day-") && it.endsWith("-$seed.plan.csv") }
            .map { LocalDate.parse(it.removePrefix("twin-day-").substring(0, 8), java.time.format.DateTimeFormatter.BASIC_ISO_DATE) }
            .toList()
    }.filter { (from == null || !it.isBefore(from)) && (to == null || !it.isAfter(to)) }.sorted()
    log.info("{} plan dates {}..{} · stores {}", dates.size, dates.firstOrNull(), dates.lastOrNull(), stores)

    // EPC → EAN over every unit the stream could have sold: each store's seed plus everything received anywhere
    val received = ReceiveStock.readStock(stateDir.resolve("receive/received-stock.csv"))
    val eanByEpc = HashMap<String, String>()
    stores.forEach { s -> DatedStream.loadEpcRows(chainDir.resolve("stores/$s/epcs.csv")).forEach { eanByEpc[it.epc] = it.ean } }
    received.forEach { eanByEpc.putIfAbsent(it.epc, it.ean) }
    val sold = Files.readAllLines(stateDir.resolve("sold-epcs.txt")).map { it.trim().substringBefore(",") }.filter { it.isNotEmpty() }.toHashSet()
    val catalogs = stores.associateWith { DatedStream.loadCatalog(chainDir.resolve("stores/$it/assortment.csv")) }
    val names = stores.associateWith { s -> loadAssortment(chainDir.resolve("stores/$s/assortment.csv")).associate { it.ean to it } }
    val book = PriceBook(
        PriceBook.listOf(stores.associateWith { loadAssortment(chainDir.resolve("stores/$it/assortment.csv")) }),
        PriceMemory.read(stateDir.resolve("pricing-sent.csv")),
    )
    val recent = RecentDay(seed, chainDir, floorDemand = false)

    val header = "date,receipt,occurred_at,item_tag,sent,ean_sent,item_sent,department,price_sent,ean_wanted,item_wanted,price_wanted," +
        "currency,usd_sent,usd_wanted,ratio,in_new_band"
    val rowsBy = stores.associateWith { ArrayList<String>() }
    val unmatched = ArrayList<String>()
    data class Sum(
        var receipts: Int = 0,
        var units: Int = 0,
        var subUnits: Int = 0,
        var subSent: Int = 0,
        var subReceipts: Int = 0,
        var usdSent: Double = 0.0,
        var usdWanted: Double = 0.0,
        var outOfBand: Int = 0,
        var outOfBandUsdSent: Double = 0.0,
        var outOfBandUsdWanted: Double = 0.0,
        var premium: Int = 0,
        var unmatched: Int = 0,
        var local: Double = 0.0,
        var localWanted: Double = 0.0,
        var currency: String = "",
    )
    val sums = stores.associateWith { Sum() }
    fun csv(s: String) = if (s.contains(',') || s.contains('"')) "\"" + s.replace("\"", "\"\"") + "\"" else s
    fun money(minor: Long?, cur: String?): String = when {
        minor == null || cur == null -> ""
        cur == "KRW" || cur == "JPY" -> minor.toString()
        else -> String.format(Locale.ROOT, "%.2f", minor / 100.0)
    }
    fun major(minor: Long, cur: String): Double = if (cur == "KRW" || cur == "JPY") minor.toDouble() else minor / 100.0

    for (date in dates) {
        val runId = "twin-day-${date.toString().replace("-", "")}-$seed"
        val plan = DatedStream.readPlan(streamDir.resolve("$runId.plan.csv"))
        val sentIds = streamDir.resolve("$runId.sent").let {
            if (Files.exists(it)) Files.readAllLines(it).map { l -> l.trim() }.toHashSet() else HashSet()
        }
        val swaps = DatedStream.readSwaps(streamDir.resolve("$runId.swaps.csv")).associate { it.orig to it.new }
        for (slug in stores) {
            val sales = plan.filter { it.store == slug }
            if (sales.isEmpty()) continue
            val day = recent.run(slug, date)
            val sum = sums.getValue(slug)
            val cat = catalogs.getValue(slug)
            for (s in sales) {
                sum.receipts++
                sum.units += s.epcs.size
                val idx = s.saleId.substringAfterLast('-').toIntOrNull()
                val txn = idx?.let { day?.txns?.getOrNull(it - 1) }
                val eans = s.epcs.map { eanByEpc[it] ?: "?" }
                val lu = if (txn != null && txn.at == s.at) {
                    lineUp(eans, { cat[it]?.first }, txn.lines.map { it.ean to it.department })
                } else {
                    LineUp(emptyList(), false)
                }
                if (!lu.ok || txn == null) {
                    sum.unmatched++
                    unmatched +=
                        "$date,${s.saleId},${s.at},${s.epcs.size},${if (txn == null || txn.at != s.at) "time_or_txn" else "unit_fits_no_line"}"
                    continue
                }
                val receiptSent = sentIds.any { it == s.saleId || it.startsWith(s.saleId + "#") }
                var any = false
                s.epcs.forEachIndexed { u, epc ->
                    val line = txn.lines[lu.wanted[u]!!]
                    val ean = eans[u]
                    if (ean == line.ean) return@forEachIndexed
                    any = true
                    val tag = swaps[epc] ?: epc
                    val dropped = tag == DatedStream.DROPPED
                    val wasSent = receiptSent && !dropped && tag in sold
                    val ps = book.at(slug, ean, s.at)
                    val pw = book.at(slug, line.ean, s.at)
                    val usdS = cat[ean]?.second ?: 0.0
                    val usdW = line.priceUsd
                    val ratio = if (usdS > 0 && usdW > 0) maxOf(usdS, usdW) / minOf(usdS, usdW) else Double.NaN
                    val inBand = !ratio.isNaN() && ratio <= DatedStream.SUB_MAX_RATIO_DEFAULT
                    sum.subUnits++
                    if (wasSent) {
                        sum.subSent++
                        sum.usdSent += usdS
                        sum.usdWanted += usdW
                        if (ps != null) {
                            sum.local += major(ps.minor, ps.currency)
                            sum.currency = ps.currency
                        }
                        if (pw != null) sum.localWanted += major(pw.minor, pw.currency)
                        if (!inBand) {
                            sum.outOfBand++
                            sum.outOfBandUsdSent += usdS
                            sum.outOfBandUsdWanted += usdW
                        }
                        if (usdS >= DatedStream.PREMIUM_USD_DEFAULT) sum.premium++
                    }
                    rowsBy.getValue(slug) += listOf(
                        date.toString(),
                        s.saleId,
                        s.at.toString(),
                        if (dropped) epc else tag,
                        if (wasSent) "yes" else "no",
                        ean,
                        csv(names.getValue(slug)[ean]?.name ?: ""),
                        line.department,
                        money(ps?.minor, ps?.currency),
                        line.ean,
                        csv(names.getValue(slug)[line.ean]?.name ?: ""),
                        money(pw?.minor, pw?.currency),
                        ps?.currency ?: pw?.currency ?: "",
                        String.format(Locale.ROOT, "%.2f", usdS),
                        String.format(Locale.ROOT, "%.2f", usdW),
                        if (ratio.isNaN()) "" else String.format(Locale.ROOT, "%.2f", ratio),
                        if (inBand) "yes" else "no",
                    ).joinToString(",")
                }
                if (any) sum.subReceipts++
            }
        }
        log.info("{} done", date)
    }

    stores.forEach { s -> Files.write(out.resolve("$s.csv"), listOf(header) + rowsBy.getValue(s)) }
    Files.write(out.resolve("unmatched.csv"), listOf("date,receipt,occurred_at,units,why") + unmatched)
    val sh = "store\treceipts\tunits\tunmatched_receipts\tsub_units\tsub_units_sent\tsub_receipts\tsent_local\twanted_local\tcurrency\t" +
        "sent_usd\twanted_usd\tout_of_band_sent\toob_sent_usd\toob_wanted_usd\tunits_2000usd_plus"
    Files.write(
        out.resolve("summary.tsv"),
        listOf(sh) + stores.map { s ->
            val m = sums.getValue(s)
            listOf(
                s, m.receipts, m.units, m.unmatched, m.subUnits, m.subSent, m.subReceipts,
                String.format(Locale.ROOT, "%.2f", m.local), String.format(Locale.ROOT, "%.2f", m.localWanted), m.currency,
                String.format(Locale.ROOT, "%.2f", m.usdSent), String.format(Locale.ROOT, "%.2f", m.usdWanted),
                m.outOfBand, String.format(Locale.ROOT, "%.2f", m.outOfBandUsdSent), String.format(Locale.ROOT, "%.2f", m.outOfBandUsdWanted),
                m.premium,
            ).joinToString("\t")
        },
    )
    stores.forEach { s ->
        val m = sums.getValue(s)
        log.info(
            "{}: {} receipts ({} unmatched) · {} substituted units, {} sent · sent \${} vs wanted \${} · out of band {} (\${} vs \${}) · \$2000+ {}",
            s, m.receipts, m.unmatched, m.subUnits, m.subSent, "%.0f".format(m.usdSent), "%.0f".format(m.usdWanted),
            m.outOfBand, "%.0f".format(m.outOfBandUsdSent), "%.0f".format(m.outOfBandUsdWanted), m.premium,
        )
    }
    log.info("written to {} — nothing sent", out.toAbsolutePath())
}
