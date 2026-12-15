package com.m8trx.twin.storeops

import com.m8trx.twin.connect.ReceiveStock
import com.m8trx.twin.connect.RestockMoves
import com.m8trx.twin.connect.model.ConnectMappers
import com.m8trx.twin.connect.model.bearer.ItemDetail
import com.m8trx.twin.connect.model.webhook.InventoryMovement
import com.m8trx.twin.connect.model.webhook.MovementItem
import com.m8trx.twin.ops.StoreStock
import java.nio.file.Path
import java.time.LocalDate

/**
 * Received stock that was never put away (CORE-REQ-010), PURE apart from [load]: a unit the twin received (`receive/received-stock.csv`),
 * still in stock in the twin's ledger (not sold, not missing, not stolen), booked on a back-room rack (`BR-nn`), and never moved
 * (no row in `moves/placements.csv`). On the platform such a unit sits at the stockroom SPACE with no fixture: a receive places a unit at a
 * space, only a move puts it on a fixture. The rebuilds of 11-19 to 11-23 left 36,975 of them (ResetPlanner sent no move for the back-room
 * cover) and the deliveries stopped on 12-10 / 12-11 left a few more.
 *
 * The fix is what staff do with a carton found in the stockroom: SCAN each unit onto its rack, i.e. one `inventory_movement` per batch of
 * at most 25 units to the rack the ledger already books it on. Nothing else changes in the ledger: the rack it books is where it goes.
 */
object PutAwayBacklog {
    class Unplaced(val epc: String, val ean: String, val rack: String, val received: LocalDate)

    class Found(
        val units: List<Unplaced>,
        /** Received, in stock, never moved, but booked somewhere that is not a rack: left alone, listed. */
        val notOnRack: List<String>,
    )

    /** [placed] = every EPC that has a row in placements.csv (any destination); [gone] = sold, missing and stolen, upper-cased. */
    fun find(slug: String, received: List<ReceiveStock.ReceivedRow>, placed: Set<String>, gone: Set<String>): Found {
        val units = ArrayList<Unplaced>()
        val notOnRack = ArrayList<String>()
        received.asSequence()
            .filter { it.slug == slug }
            .distinctBy { it.epc.uppercase() }
            .filter { it.epc.uppercase() !in gone && it.epc !in placed && it.epc.uppercase() !in placed }
            .forEach { if (StoreStock.isBoh(it.fixture)) units += Unplaced(it.epc, it.ean, it.fixture, it.date) else notOnRack += it.epc }
        return Found(units.sortedWith(compareBy({ it.rack }, { it.ean }, { it.epc })), notOnRack.sorted())
    }

    /** The ledger files under [stateDir], as [StoreStock.load] reads them, plus `stock/stolen-epcs.txt`. */
    fun load(stateDir: Path, slug: String): Found {
        val received = ReceiveStock.readStock(ReceiveStock.stockFile(stateDir.resolve("receive")))
        val placed = RestockMoves.readPlacements(stateDir.resolve("moves").resolve("placements.csv")).keys
        val gone = StoreStock.readEpcs(stateDir.resolve("sold-epcs.txt")) +
            StoreStock.readEpcs(StoreStock.missingFile(stateDir)) +
            StoreStock.readEpcs(stateDir.resolve("stock").resolve("stolen-epcs.txt"))
        return find(slug, received, placed, gone)
    }

    /**
     * Keeps only the units the platform holds `in_stock` with an item id ([details] answers one chunk of at most [ExistenceCheck.CHUNK];
     * null = the read failed, which stops the plan). Returns the kept units and the dropped ones as "epc: state" lines.
     */
    fun inStockOnPlatform(units: List<Unplaced>, details: (List<String>) -> List<ItemDetail>?): Pair<List<Unplaced>, List<String>> {
        val keep = ArrayList<Unplaced>()
        val dropped = ArrayList<String>()
        units.chunked(ExistenceCheck.CHUNK).forEach { chunk ->
            val rows = details(chunk.map { it.epc }) ?: error("the items/details read failed")
            val byEpc = rows.associateBy { it.epc.uppercase() }
            chunk.forEach { u ->
                val d = byEpc[u.epc.uppercase()]
                if (d != null && d.itemId != null && d.state == "in_stock") keep += u else dropped += "${u.epc}: ${d?.state ?: "no row"}"
            }
        }
        return keep to dropped
    }

    /**
     * One move per batch of at most [chunk] units to one rack, any EANs mixed, by `to_zone_id` (the rack placeholder, resolved at run time), one
     * batch every [spacingMs]. Per rack, not per (rack, EAN): the server's move pool takes 8 batches a minute, and backlog stock is 1-2 units of
     * an EAN per rack, so per-EAN batches would run ~5x longer (12-16 dry run: Denver 2,247 batches vs ~490). The recon sends the same shape. The id `bkl-<slug>-<date>-p-<hash>` counts as a put-away ([DailyDelivery.isPutAway]): an unconfirmed one halts.
     */
    fun items(
        slug: String,
        date: LocalDate,
        units: List<Unplaced>,
        chunk: Int = DailyDelivery.MOVE_CHUNK,
        spacingMs: Long = DailyDelivery.MOVE_SPACING_MS,
    ): List<SendItem> {
        val day = DailyDelivery.ymd(date)
        var seq = 0
        return units.groupBy { it.rack }.toSortedMap().flatMap { (rack, us) ->
            us.sortedWith(compareBy({ it.ean }, { it.epc })).map { it.epc }.chunked(chunk).map { epcs ->
                val id = "bkl-$slug-$day-p-${SendItem.hash(rack, epcs.joinToString(","))}"
                val mv = InventoryMovement(
                    externalMovementId = id,
                    toFixtureCode = null,
                    toZoneId = "${Placeholders.ZONE_PREFIX}$rack",
                    items = epcs.map { MovementItem(epc = it) },
                )
                val s = seq++
                SendItem(s, s * spacingMs, 1, "move", id, ConnectMappers.snake.valueToTree(mv), epcs)
            }
        }
    }

    fun report(slug: String, date: LocalDate, found: Found, sent: List<Unplaced>, dropped: List<String>, items: List<SendItem>): String {
        val sb = StringBuilder()
        sb.appendLine("# Put-away of received stock never placed: $slug $date")
        sb.appendLine()
        sb.appendLine("- in the twin's ledger: ${found.units.size} unit(s) received, in stock, booked on a rack, never moved")
        found.units.groupingBy { it.received }.eachCount().toSortedMap().forEach { (d, n) -> sb.appendLine("  - received $d: $n") }
        if (found.notOnRack.isNotEmpty()) {
            sb.appendLine(
                "- left alone, booked off the racks: ${found.notOnRack.size} (first ${found.notOnRack.take(5)})",
            )
        }
        if (dropped.isNotEmpty()) sb.appendLine("- left alone, not in_stock on the platform: ${dropped.size} (first ${dropped.take(5)})")
        sb.appendLine("- to put away: ${sent.size} unit(s) in ${items.size} move batch(es) of at most ${DailyDelivery.MOVE_CHUNK}")
        sent.groupingBy { it.rack }.eachCount().toSortedMap().forEach { (r, n) -> sb.appendLine("  - $r: $n") }
        sb.appendLine(
            "- at 200 items a minute: about ${"%.0f".format(
                items.size * DailyDelivery.MOVE_SPACING_MS / 60_000.0,
            )} min, then the results route confirms",
        )
        items.firstOrNull()?.let { sb.appendLine("- first body ${it.extId}: ${it.payload.toString().take(400)}") }
        return sb.toString()
    }
}
