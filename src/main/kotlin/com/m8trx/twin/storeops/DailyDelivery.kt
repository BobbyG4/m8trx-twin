package com.m8trx.twin.storeops

import com.fasterxml.jackson.databind.JsonNode
import com.m8trx.twin.connect.Sgtin96
import com.m8trx.twin.connect.model.ConnectMappers
import com.m8trx.twin.connect.model.bearer.ItemReceiveRequest
import com.m8trx.twin.connect.model.bearer.ReceiveItem
import com.m8trx.twin.connect.model.webhook.InventoryMovement
import com.m8trx.twin.connect.model.webhook.MovementItem
import com.m8trx.twin.storeday.Slot
import com.m8trx.twin.storeday.StoreDayModel
import com.m8trx.twin.storeday.StoreState
import java.time.LocalDate

/**
 * The daily delivery, PURE (nothing is read or sent here): every store-local morning before opening a delivery replaces what the store
 * sold, then staff put the stock on the shelves.
 *
 *  1. **Order** per EAN = target - on hand, only the positive gaps, each rounded to the NEAREST whole case ([StoreDayModel.caseSize]: 6, bikes singles; half a case rounds up).
 *     target = the period plan's floor quantity + the back-room cover (`StoreDayModel.backroomTarget`); on hand = every unit the ledger
 *     holds (floor, back room, anywhere). It replaces what sold and heals any drift.
 *  2. **Receive** the order into the stockroom as new EPCs minted from the store's delivery serial block (never one the ledger has used).
 *  3. **Top-up**, before opening: from the back room (units already on its racks, oldest first, then the received units straight from the
 *     delivery) to the floor cells below their plan quantity, most-short first, until the floor reaches plan or the back room runs out of
 *     that EAN. Never past plan, never more than the back room holds. A received unit that goes to the floor is moved there once, from the
 *     stockroom, with no stop on a rack.
 *  4. **Put-away**, later the same day: every received unit the top-up did not take goes by `inventory_movement` (`to_zone_id` only) to
 *     its EAN's back-room RACK, spread over the store's quiet hours ([QuietHours]; Bob's ruling 2026-12-15, "delivery to fixture B": same
 *     day over 4 to 8 quiet hours, so up to one day's delivery is "arrived, not yet placed" and it is back to about zero by closing).
 *     Every received unit gets a move: a receive alone leaves the unit at the stockroom SPACE with no fixture (CORE-REQ-010).
 */
object DailyDelivery {
    /** A live receive request carries at most 50 tags (a 200-tag request got a 504). */
    const val RECEIVE_CHUNK = 50

    /** A move batch carries at most 25 units; one batch every 7.5 s is 200 items a minute, the platform's bulk-move ceiling. */
    const val MOVE_CHUNK = 25
    const val MOVE_SPACING_MS = 7_500L

    /** While a receive lane runs the cap is 150 items a minute: one 25-unit batch every 10 s. */
    const val MOVE_SPACING_WITH_RECEIVES_MS = 10_000L
    const val MAX_ITEMS_PER_MINUTE = 200

    /** One expected receive request: what the daily run estimates for it (one request of 50 tags, measured at about 1 s a tag). */
    const val RECEIVE_EST_MS = 50_000L

    class OrderLine(val ean: String, val target: Int, val onHand: Int, val qty: Int) {
        val gap: Int get() = target - onHand
    }

    /** Positive gaps only, in EAN order, each rounded to the nearest case of [caseSize] (shortfall 1-2 orders nothing, 3-8 one case, 9-14 two); a line that rounds to 0 is dropped. */
    fun order(floorTarget: Map<String, Int>, backTarget: Map<String, Int>, onHand: Map<String, Int>, caseSize: (String) -> Int): List<OrderLine> =
        (floorTarget.keys + backTarget.keys).toSortedSet().mapNotNull { ean ->
            val target = (floorTarget[ean] ?: 0) + (backTarget[ean] ?: 0)
            val have = onHand[ean] ?: 0
            val gap = target - have
            val cs = caseSize(ean)
            val qty = if (gap <= 0) 0 else Math.floorDiv(gap + cs / 2, cs) * cs
            if (qty <= 0) null else OrderLine(ean, target, have, qty)
        }

    class Plan(
        val slug: String,
        val date: LocalDate,
        val order: List<OrderLine>,
        val received: List<String>,
        val putAway: List<ResetPlanner.Move>,
        val topUp: List<ResetPlanner.Move>,
        val items: List<SendItem>,
        val nextSerial: Long,
        val onHandUnits: Int,
        val targetUnits: Int,
        val floorShort: Int,
        val topUpUnits: Int,
        /** Received units the top-up takes straight to the floor (no rack); the rest of [received] is put away. */
        val receivedToFloor: Int = 0,
        /** Put-away item extId to the wall-clock time (epoch ms) it is due; 0 = right after the morning run (a closed day, or no window). */
        val putAwayDueMs: Map<String, Long> = emptyMap(),
        /** The quiet hours the put-away is spread over (start of each hour, epoch ms, chronological); empty = right after the morning. */
        val putAwayHours: List<Long> = emptyList(),
    ) {
        val receiveRequests: Int get() = items.count { it.kind == "receive" }
        val orderUnits: Int get() = order.sumOf { it.qty }

        /**
         * Minutes of the MORNING run (before opening): the receive lane and the top-up side by side (a top-up of received units waits for
         * their receive answer; the longer of the two), plus about a minute for the results route to confirm the last batches. The put-away
         * is not in it: it runs later, in the quiet hours.
         */
        fun estimateMinutes(receiveLanes: Int = 1): Double {
            val receive = receiveRequests * RECEIVE_EST_MS / maxOf(1, receiveLanes)
            return (maxOf(receive, topUp.size * MOVE_SPACING_WITH_RECEIVES_MS) + 60_000) / 60_000.0
        }
    }

    /** First serial a mint may take: the store's delivery base, or one past the highest ledger serial inside its block. */
    fun serialStart(slug: String, reserved: Set<String>): Long {
        val base = StoreState.deliveryBase(slug)
        val taken = reserved.mapNotNull { runCatching { Sgtin96.serial(it) }.getOrNull() }.filter { it >= base && it < StoreState.deliveryEnd(slug) }
        return maxOf(base, (taken.maxOrNull() ?: (base - 1)) + 1)
    }

    fun ymd(date: LocalDate): String = date.toString().replace("-", "")

    fun isTopUp(item: SendItem): Boolean = item.kind == "move" && "-t-" in item.extId

    fun isPutAway(item: SendItem): Boolean = item.kind == "move" && "-p-" in item.extId

    /** The units of each EAN the ledger holds, any location; EPCs that do not decode, or whose EAN is not in [known], are not counted. */
    fun onHandByEan(byFixture: Map<String, List<String>>, known: Set<String>): Map<String, Int> {
        val out = HashMap<String, Int>()
        byFixture.values.forEach { l ->
            l.forEach { epc ->
                val ean = runCatching { Sgtin96.decodeEan(epc) }.getOrNull()
                if (ean != null && ean in known) out.merge(ean, 1, Int::plus)
            }
        }
        return out
    }

    fun plan(
        slug: String,
        date: LocalDate,
        model: StoreDayModel,
        required: Map<Slot, Int>,
        byFixture: Map<String, List<String>>,
        reserved: Set<String>,
        /** Sales-floor fixture code to zone id (the keys export). */
        zoneIds: Map<String, String>,
        rackDefault: String = "BR-01",
        receiveChunk: Int = RECEIVE_CHUNK,
        moveChunk: Int = MOVE_CHUNK,
        /** The quiet hours to spread the put-away over ([QuietHours.pick]): each hour's start, epoch ms. Empty = due right after the morning. */
        quietHours: List<Long> = emptyList(),
    ): Plan {
        val known = model.demand.keys + required.keys.map { it.ean } + model.backroomTarget.keys
        val floorTarget = required.entries.filter { it.value > 0 }.groupBy({ it.key.ean }, { it.value }).mapValues { (_, v) -> v.sum() }
        val have = onHandByEan(byFixture, known)
        val order = order(floorTarget, model.backroomTarget, have, model::caseSize)
        fun rackOf(ean: String) = model.homeRack[ean] ?: rackDefault

        // ── mint ──
        var serial = serialStart(slug, reserved)
        val received = ArrayList<String>()
        val receivedByEan = java.util.TreeMap<String, ArrayList<String>>()
        for (line in order) {
            repeat(line.qty) {
                var epc: String
                do {
                    epc = Sgtin96.encode(line.ean, serial++)
                } while (epc in reserved)
                received += epc
                receivedByEan.getOrPut(line.ean) { ArrayList() } += epc
            }
        }
        check(serial <= StoreState.deliveryEnd(slug)) { "$slug: the delivery overran its serial block" }

        // ── top-up: back room to the cells below plan, most short first ──
        val floorHave = HashMap<Slot, Int>()
        val backUnits = HashMap<String, ArrayList<String>>()
        byFixture.toSortedMap().forEach { (loc, epcs) ->
            epcs.sorted().forEach { epc ->
                val ean = runCatching { Sgtin96.decodeEan(epc) }.getOrNull() ?: return@forEach
                if (loc.startsWith("BR-")) {
                    backUnits.getOrPut(ean) { ArrayList() } += epc
                } else {
                    floorHave.merge(Slot(loc, ean), 1, Int::plus)
                }
            }
        }
        val cellsOf = required.entries.filter { it.value > 0 }.groupBy({ it.key.ean }, { it.key })
        val topMoves = java.util.TreeMap<Pair<String, String>, ArrayList<String>>(compareBy({ it.first }, { it.second }))
        var floorShort = 0
        var topUpUnits = 0
        for (ean in (cellsOf.keys).toSortedSet()) {
            val deficit = cellsOf.getValue(ean).sorted().associateWith { maxOf(0, (required[it] ?: 0) - (floorHave[it] ?: 0)) }.toMutableMap()
            floorShort += deficit.values.sum()
            val supply = ArrayDeque<String>().also {
                it.addAll(backUnits[ean].orEmpty())
                it.addAll(receivedByEan[ean].orEmpty())
            }
            while (supply.isNotEmpty()) {
                val cell = deficit.entries.filter { it.value > 0 }.minWithOrNull(compareBy({ -it.value }, { it.key })) ?: break
                topMoves.getOrPut(cell.key.fixture to ean) { ArrayList() } += supply.removeFirst()
                deficit[cell.key] = cell.value - 1
                topUpUnits++
            }
        }
        val topUp = topMoves.flatMap { (k, epcs) -> epcs.chunked(moveChunk).map { ResetPlanner.Move(k.first, k.second, it) } }

        // ── put-away: every received unit the top-up did not take, to its EAN's rack ──
        val toFloor = topUp.flatMapTo(HashSet()) { it.epcs }.let { t -> received.filterTo(HashSet()) { it in t } }
        val putAway = receivedByEan.flatMap { (ean, epcs) ->
            epcs.filter { it !in toFloor }.chunked(moveChunk).map { ResetPlanner.Move(rackOf(ean), ean, it) }
        }

        // ── items ──
        val day = ymd(date)
        val items = ArrayList<SendItem>()
        var seq = 0
        var t = 0L
        received.chunked(receiveChunk).forEach { chunk ->
            val payload = ConnectMappers.camel.valueToTree<JsonNode>(ItemReceiveRequest("@site", "@backroom_space", chunk.map { ReceiveItem(it) }))
            items += SendItem(seq++, t, 0, "receive", "dly-$slug-$day-r-${SendItem.hash(chunk.joinToString(","))}", payload, chunk)
            t += RECEIVE_EST_MS
        }
        fun moveItem(m: ResetPlanner.Move, phase: String): SendItem {
            val id = "dly-$slug-$day-$phase-${SendItem.hash(m.dest, m.ean, m.epcs.joinToString(","))}"
            val mv = InventoryMovement(
                externalMovementId = id,
                // every move goes by to_zone_id, never to_fixture_code (see StoreDayReset.schedule); a rack is a placeholder resolved at run time
                toFixtureCode = null,
                toZoneId = if (m.toBack) {
                    "${Placeholders.ZONE_PREFIX}${m.dest}"
                } else {
                    zoneIds[m.dest] ?: error("no zone id for fixture ${m.dest} in the keys export")
                },
                items = m.epcs.map { MovementItem(epc = it) },
            )
            return SendItem(seq++, t, 1, "move", id, ConnectMappers.snake.valueToTree(mv), m.epcs).also { t += MOVE_SPACING_MS }
        }
        topUp.forEach { items += moveItem(it, "t") }
        val putAwayItems = putAway.map { moveItem(it, "p") }
        items += putAwayItems
        val due = QuietHours.spread(quietHours, putAwayItems.size)
        val putAwayDue = putAwayItems.mapIndexed { i, it -> it.extId to due[i] }.toMap()

        return Plan(
            slug, date, order, received, putAway, topUp, items, serial, have.values.sum(),
            (floorTarget.values.sum() + model.backroomTarget.filterKeys { it in known }.values.sum()), floorShort, topUpUnits,
            receivedToFloor = toFloor.size, putAwayDueMs = putAwayDue, putAwayHours = quietHours,
        )
    }
}

/**
 * When the day's put-away runs (Bob's ruling 2026-12-15, "delivery to fixture B": the same day, over 4 to 8 quiet hours). PURE.
 *
 * The quiet hours of a store-day are its open hours with the least traffic on the store's own hourly curve (the people generator's
 * curve, stretched onto the store's opening hours: `DayOverlay`): every open hour except the last one before closing is a candidate; the
 * hours at or below the day's median share are taken, at least [MIN_HOURS] and at most [MAX_HOURS], the quietest first (ties: the earlier
 * hour), then put back in time order. The last open hour is never used, so the put-away is done before closing.
 */
object QuietHours {
    const val MIN_HOURS = 4
    const val MAX_HOURS = 8

    /** The start of each chosen hour (epoch ms, chronological). [curve] has one share per started open hour; empty on a closed day. */
    fun pick(curve: List<Double>, open: java.time.LocalTime, date: LocalDate, zone: java.time.ZoneId): List<Long> {
        if (curve.size < 2) return emptyList()
        val candidates = curve.indices.toList().dropLast(1)
        val median = curve.sorted().let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }
        val k = candidates.count { curve[it] <= median }.coerceIn(MIN_HOURS, MAX_HOURS).coerceAtMost(candidates.size)
        val start = date.atTime(open).atZone(zone).toInstant().toEpochMilli()
        return candidates.sortedWith(compareBy({ curve[it] }, { it })).take(k).sorted().map { start + it * 3_600_000L }
    }

    /**
     * Due times for [n] batches spread evenly over [hours] (each an hour long): batch i is due at minute i x (60 x hours) / n of the joined
     * quiet time, mapped back onto its hour. No hours: every batch is due at 0 (right after the morning run).
     */
    fun spread(hours: List<Long>, n: Int): List<Long> {
        if (hours.isEmpty() || n == 0) return List(n) { 0L }
        val total = hours.size * 3_600_000L
        return (0 until n).map { i ->
            val at = i * total / n
            hours[(at / 3_600_000L).toInt()] + at % 3_600_000L
        }
    }
}

/**
 * What a store's daily order would be if it were already AT target and only the sales of the days before had to be replaced: a seeded
 * Poisson simulation of the demand (`demand.csv` units/day, the store's own hours, Saturday lift), one order a day rounded to cases, the
 * first [burnIn] days dropped. Aggregate per EAN only (the order does not depend on where a unit stands).
 */
object SteadyState {
    class Day(val units: Int, val lines: Int, val batches: Int)

    class Result(val meanUnits: Double, val meanLines: Double, val meanBatches: Double, val expectedSoldPerDay: Double, val days: Int) {
        /**
         * One day's MORNING run: the receive lane (about 1 s a tag) and the top-up (about as many batches as the order has) side by side,
         * plus a minute to verify. The put-away runs later, in the quiet hours.
         */
        fun minutes(): Double {
            val withReceives = meanBatches * DailyDelivery.MOVE_SPACING_WITH_RECEIVES_MS
            return (maxOf(meanUnits * 1_000, withReceives) + 60_000) / 60_000.0
        }
    }

    private fun poisson(rnd: java.util.Random, mean: Double): Int {
        if (mean <= 0.0) return 0
        if (mean > 30) return maxOf(0, Math.round(mean + Math.sqrt(mean) * rnd.nextGaussian()).toInt())
        val l = Math.exp(-mean)
        var k = 0
        var p = 1.0
        do {
            k++
            p *= rnd.nextDouble()
        } while (p > l)
        return k - 1
    }

    fun rateOn(model: StoreDayModel, ean: String, day: java.time.DayOfWeek): Double {
        val d = model.demand[ean] ?: return 0.0
        return when {
            model.hoursOn(day) == null -> 0.0
            day.value <= 5 -> d.perDayWeekday
            day == java.time.DayOfWeek.SATURDAY -> d.perDayWeekend * model.saturdayLift
            else -> d.perDayWeekend
        }
    }

    fun simulate(model: StoreDayModel, required: Map<Slot, Int>, from: LocalDate, days: Int = 60, burnIn: Int = 20, seed: Long = 1L): Result {
        val floor = required.entries.filter { it.value > 0 }.groupBy({ it.key.ean }, { it.value }).mapValues { (_, v) -> v.sum() }
        val target = (floor.keys + model.backroomTarget.keys).associateWith { (floor[it] ?: 0) + (model.backroomTarget[it] ?: 0) }
        val onHand = target.toMutableMap()
        val rnd = java.util.Random(seed xor model.slug.hashCode().toLong())
        val out = ArrayList<Day>()
        var expected = 0.0
        for (i in 0 until days) {
            val date = from.minusDays((days - i).toLong())
            // the day's sales, then the next morning's order
            target.keys.forEach { ean ->
                val rate = rateOn(model, ean, date.dayOfWeek)
                if (i >= burnIn) expected += rate
                onHand[ean] = (onHand.getValue(ean) - poisson(rnd, rate)).coerceAtLeast(0)
            }
            val lines = DailyDelivery.order(floor, model.backroomTarget, onHand, model::caseSize)
            lines.forEach { onHand[it.ean] = onHand.getValue(it.ean) + it.qty }
            if (i >= burnIn) {
                val units = lines.sumOf { it.qty }
                // put-away: every unit goes to a rack in batches of 25 per EAN; top-up: about the same count again to the cells
                out += Day(units, lines.size, lines.sumOf { (it.qty + DailyDelivery.MOVE_CHUNK - 1) / DailyDelivery.MOVE_CHUNK })
            }
        }
        val n = out.size.toDouble()
        return Result(out.sumOf { it.units } / n, out.sumOf { it.lines } / n, out.sumOf { it.batches } / n, expected / n, out.size)
    }
}
