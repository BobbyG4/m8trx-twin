package com.m8trx.twin.storeops

import com.m8trx.twin.connect.Sgtin96
import com.m8trx.twin.connect.model.ConnectMappers
import com.m8trx.twin.ops.StoreStock
import com.m8trx.twin.storeday.Slot
import com.m8trx.twin.storeday.StoreDayModel
import com.m8trx.twin.storeday.StoreState
import com.m8trx.twin.storeday.buildSim
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import kotlin.system.exitProcess

/** `./gradlew dailyDeliverySelfTest` - the daily delivery, offline: no network, no credentials; files only under `build/delivery-selftest/`. */
private val OUT: Path = Path.of("build/delivery-selftest")
private const val DENVER = "dec-us-denver"
private val DATE: LocalDate = LocalDate.parse("2026-11-22")
private var failures = 0

private fun check(ok: Boolean, msg: () -> String) {
    if (!ok) {
        failures++
        println("      FAIL ${msg()}")
    }
}

private fun item(kind: String, id: String, vararg epcs: String, dest: String = "@backroom_zone:BR-01"): SendItem {
    val payload = ConnectMappers.snake.createObjectNode()
    payload.put("external_movement_id", id)
    payload.put("to_zone_id", dest)
    val a = payload.putArray("items")
    epcs.forEach { a.addObject().put("epc", it) }
    return SendItem(0, 0, 1, kind, id, payload, epcs.toList())
}

private fun entry(key: String, outcome: String, moved: Int = 0, skipped: Int = 0, superseded: Int = 0, refused: Int = 0) =
    ResultEntry(key, outcome, moved, skipped, superseded, refused, """{"idempotency_key":"$key","outcome":"$outcome"}""")

private fun topupMarker() {
    val dir = Files.createTempDirectory("topup-marker")
    try {
        val day = DailyDeliveryMain.outDir(dir, "dec-us-denver", java.time.LocalDate.of(2026, 12, 18))
        check(!Files.exists(DeliveryLiveRun.topupMarker(day))) { "no marker before the morning's top-up" }
        DeliveryLiveRun.writeTopupMarker(day, "dec-us-denver", java.time.LocalDate.of(2026, 12, 18), java.time.Instant.parse("2026-12-18T15:30:00Z"))
        val text = Files.readString(day.resolve("topup-complete.json"))
        check(text.trim() == "{\"slug\":\"dec-us-denver\",\"date\":\"2026-12-18\",\"at\":\"2026-12-18T15:30:00Z\"}") { "marker content: $text" }
        check(!Files.exists(day.resolve("topup-complete.json.tmp"))) { "written atomically (no temp left)" }
    } finally {
        dir.toFile().deleteRecursively()
    }
}

fun main() {
    Files.createDirectories(OUT)
    val clientsBefore = LiveClients.constructed
    orderRounding()
    planOnDenver()
    planOnYongsan()
    quietHours()
    backlog()
    phases()
    verifier()
    reviewRules()
    senderAndBooks()
    gates()
    parsing()
    topupMarker()
    check(LiveClients.constructed == clientsBefore) { "a dry path built a live client" }
    println(if (failures == 0) "dailyDeliverySelfTest: ALL PASS" else "dailyDeliverySelfTest: $failures FAILURE(S)")
    exitProcess(if (failures == 0) 0 else 1)
}

private fun orderRounding() {
    println("[order] target - on hand, positive gaps only, rounded to the NEAREST case (bikes singles)")
    val cs = { ean: String -> if (ean == "BIKE") 1 else 6 }
    val o = DailyDelivery.order(
        mapOf("A" to 4, "B" to 2, "C" to 0, "BIKE" to 1),
        mapOf("A" to 7, "B" to 0, "C" to 5, "BIKE" to 1),
        mapOf("A" to 3, "B" to 9, "C" to 5, "BIKE" to 0),
        cs,
    )
    val m = o.associateBy { it.ean }
    check(m["A"]?.qty == 6) { "A: target 11, on hand 3, gap 8 is one case, got ${m["A"]?.qty}" }
    check(m["B"] == null && m["C"] == null) { "no order for a met or exceeded target" }
    check(m["BIKE"]?.qty == 2) { "a bike orders singles: gap 2, got ${m["BIKE"]?.qty}" }
    // the ruling: shortfall 1-2 orders nothing, 3-8 one case, 9-14 two, 15-20 three
    val expect = mapOf(1 to 0, 2 to 0, 3 to 6, 8 to 6, 9 to 12, 14 to 12, 15 to 18, 20 to 18, 21 to 24)
    expect.forEach { (gap, qty) ->
        val q = DailyDelivery.order(mapOf("X" to gap), emptyMap(), emptyMap(), cs).firstOrNull()?.qty ?: 0
        check(q == qty) { "shortfall $gap orders $qty, got $q" }
    }
    check(
        o.all {
            it.qty % cs(it.ean) == 0 && Math.abs(it.qty - it.gap) <= cs(it.ean) / 2
        },
    ) { "every line is the nearest whole case, within 3 of its gap" }
}

private fun planOnDenver() {
    println("[plan] on the real Denver model: collisions, put-away by to_zone_id, top-up bounded by plan and back room")
    val chain = Path.of("reference/data/chain")
    val model = StoreDayModel(DENVER, chain, 7)
    val period = buildSim(DENVER).periods.forDate(DATE)
    val seed = StoreStock.load(chain, OUT.resolve("empty-state"), DENVER)
    val zoneIds = com.m8trx.twin.history.ChainKeys.load(chain.resolve(com.m8trx.twin.history.ChainKeys.DEFAULT_PATH.fileName)).store(DENVER)
        .zones.associate { it.code to it.zoneId }

    // the seed ledger with its floor sold down: 40% of the floor units gone, plus ONE cell emptied entirely
    val ledger = HashMap<String, List<String>>()
    seed.byFixture.forEach { (loc, epcs) -> ledger[loc] = if (loc.startsWith("BR-")) epcs else epcs.filterIndexed { i, _ -> i % 5 >= 2 } }
    val reserved = (seed.byFixture.values.flatten() + seed.byFixture.values.flatten()).toSet()
    val shape = buildSim(DENVER).overlay.plan(DATE).shape!!
    val zone = com.m8trx.twin.history.ChainKeys.load().store(DENVER).zone
    val quiet = QuietHours.pick(shape.curve, shape.open, DATE, zone)
    val plan = DailyDelivery.plan(DENVER, DATE, model, period.required, ledger, reserved, zoneIds, quietHours = quiet)
    check(plan.order.isNotEmpty() && plan.received.isNotEmpty()) { "a sold-down store has an order" }
    check(plan.received.size == plan.order.sumOf { it.qty }) { "units received = the order's units" }
    check(plan.received.toSet().size == plan.received.size) { "minted EPCs are distinct" }
    check(plan.received.none { it in reserved }) { "no minted EPC is one the ledger has used" }
    check(
        plan.received.all {
            Sgtin96.serial(it) >= StoreState.deliveryBase(DENVER) && Sgtin96.serial(it) < StoreState.deliveryEnd(DENVER)
        },
    ) { "serials stay in the delivery block" }
    val decodedOrder = plan.received.groupBy { Sgtin96.decodeEan(it) }.mapValues { it.value.size }
    check(plan.order.all { decodedOrder[it.ean] == it.qty }) { "each line's EPCs decode to its EAN, qty times" }
    check(plan.order.all { it.qty % model.caseSize(it.ean) == 0 }) { "orders are whole cases" }

    // a second run on a ledger that already holds the first run's EPCs mints past them
    val again = DailyDelivery.plan(DENVER, DATE, model, period.required, ledger, reserved + plan.received, zoneIds)
    check(again.received.none { it in plan.received }) { "a re-plan with the received EPCs reserved collides with nothing" }

    val moves = plan.items.filter { it.kind == "move" }
    check(
        moves.all {
            it.payload.path("to_fixture_code").isMissingNode || it.payload.path("to_fixture_code").isNull
        },
    ) { "no move goes by to_fixture_code" }
    check(moves.all { it.payload.path("to_zone_id").asText().isNotBlank() }) { "every move has a to_zone_id" }
    val pa = plan.items.filter(DailyDelivery::isPutAway)
    check(
        pa.isNotEmpty() && pa.all {
            it.payload.path("to_zone_id").asText().startsWith(Placeholders.ZONE_PREFIX)
        },
    ) { "put-away goes to a back-room rack zone" }
    val topEpcs = plan.topUp.flatMap { it.epcs }.toSet()
    val paEpcs = pa.flatMap { it.epcs }.toSet()
    check(paEpcs + plan.received.filter { it in topEpcs } == plan.received.toSet()) {
        "every received unit gets a move: to the floor in the top-up, or to its rack in the put-away (CORE-REQ-010)"
    }
    check(paEpcs.none { it in topEpcs }) { "a received unit the top-up takes to the floor is not also put away on a rack" }
    check(plan.receivedToFloor == plan.received.count { it in topEpcs } && plan.receivedToFloor > 0) {
        "received units go straight to the floor where the floor is short (${plan.receivedToFloor})"
    }
    check(pa.all { (plan.putAwayDueMs[it.extId] ?: -1L) > 0L }) { "every put-away has a due time in the quiet hours" }
    val close = DATE.atTime(buildSim(DENVER).model.hoursOn(DATE.dayOfWeek)!!.second).atZone(zone).toInstant().toEpochMilli()
    val open = DATE.atTime(shape.open).atZone(zone).toInstant().toEpochMilli()
    check(
        plan.putAwayDueMs.values.all {
            it >= open && it < close - 3_600_000L
        },
    ) { "the put-away is due after opening and done an hour before closing" }
    check(plan.putAwayDueMs.values.zipWithNext().all { (a, b) -> a <= b }) { "due times follow the plan order" }
    check(moves.all { it.epcs.size <= DailyDelivery.MOVE_CHUNK }) { "move batches carry at most 25 units" }
    check(plan.items.filter { it.kind == "receive" }.all { it.epcs.size <= DailyDelivery.RECEIVE_CHUNK }) { "receive requests carry at most 50 tags" }
    val firstPa = plan.items.indexOfFirst(DailyDelivery::isPutAway)
    check(firstPa < 0 || plan.items.drop(firstPa).none(DailyDelivery::isTopUp)) { "every top-up precedes every put-away" }

    // top-up: never past plan, never more than the back room holds of the EAN
    val fixtureOfZone = zoneIds.entries.associate { it.value to it.key }
    val floorNow = HashMap<Slot, Int>()
    ledger.forEach { (loc, epcs) -> if (!loc.startsWith("BR-")) epcs.forEach { floorNow.merge(Slot(loc, Sgtin96.decodeEan(it)), 1, Int::plus) } }
    val backHolds = HashMap<String, Int>()
    ledger.forEach { (loc, epcs) -> if (loc.startsWith("BR-")) epcs.forEach { backHolds.merge(Sgtin96.decodeEan(it), 1, Int::plus) } }
    plan.received.forEach { backHolds.merge(Sgtin96.decodeEan(it), 1, Int::plus) }
    val movedTo = HashMap<Slot, Int>()
    val movedEan = HashMap<String, Int>()
    plan.items.filter(DailyDelivery::isTopUp).forEach { m ->
        val fx = fixtureOfZone.getValue(m.payload.path("to_zone_id").asText())
        m.epcs.forEach {
            val ean = Sgtin96.decodeEan(it)
            movedTo.merge(Slot(fx, ean), 1, Int::plus)
            movedEan.merge(ean, 1, Int::plus)
        }
    }
    check(movedTo.all { (s, n) -> (floorNow[s] ?: 0) + n <= (period.required[s] ?: 0) }) { "a cell is never topped up past its plan quantity" }
    check(movedEan.all { (e, n) -> n <= (backHolds[e] ?: 0) }) { "top-up never moves more of an EAN than the back room holds" }
    val reachable = period.required.entries.filter { it.value > 0 }.groupBy({ it.key.ean }, { it.key }).all { (ean, cells) ->
        val deficit = cells.sumOf { maxOf(0, (period.required[it] ?: 0) - (floorNow[it] ?: 0)) }
        (movedEan[ean] ?: 0) == minOf(deficit, backHolds[ean] ?: 0)
    }
    check(reachable) { "the floor reaches plan, or the back room runs out of that EAN (top-up moves exactly min(short, back room))" }
    check(plan.topUp.flatMap { it.epcs }.toSet().size == plan.topUp.sumOf { it.epcs.size }) { "no unit is topped up twice" }

    // most short first: for an EAN with several cells and some top-up, the cell with the largest deficit received units
    val mostShortOk = period.required.entries.filter { it.value > 0 }.groupBy({ it.key.ean }, { it.key }).all { (ean, cells) ->
        val deficit = cells.associateWith { maxOf(0, (period.required[it] ?: 0) - (floorNow[it] ?: 0)) }
        val most = deficit.maxOf { it.value }
        (movedEan[ean] ?: 0) == 0 || most == 0 || deficit.filter { it.value == most }.keys.any { (movedTo[it] ?: 0) > 0 }
    }
    check(mostShortOk) { "the most short cell of an EAN is served first" }

    // a store already at target orders nothing; a store at target minus a few orders only that
    val full = HashMap<String, List<String>>()
    val fullPlan = DailyDelivery.plan(DENVER, DATE, model, period.required, ledger, reserved, zoneIds)
    full.putAll(ledger)
    full["BR-99"] = fullPlan.received + fullPlan.order.flatMap { emptyList<String>() }
    val topped = DailyDelivery.plan(DENVER, DATE, model, period.required, full, reserved + fullPlan.received, zoneIds)
    check(topped.order.isEmpty() && topped.received.isEmpty()) { "a store holding its target orders nothing (${topped.order.size} lines left)" }

    // the dry plan writes files and builds no client
    val before = LiveClients.constructed
    val steady = SteadyState.simulate(model, period.required, DATE)
    check(steady.meanUnits > 0 && steady.meanLines > 0) { "the steady-state simulation orders something" }
    check(steady.minutes() < 60.0) { "a steady day's morning run (receive + top-up) fits in the hour before opening: ${steady.minutes()} min" }
    check(steady.meanUnits == SteadyState.simulate(model, period.required, DATE).meanUnits) { "the steady-state simulation is deterministic" }
    check(LiveClients.constructed == before) { "planning built a live client" }
    println(
        "      Denver sold-down: order ${plan.order.size} lines / ${plan.orderUnits} units, ${plan.receiveRequests} requests, " +
            "${plan.putAway.size} put-away + " +
            "${plan.topUp.size} top-up batches, ${"%.1f".format(plan.estimateMinutes())} min; steady ${"%.0f".format(steady.meanUnits)} units a day",
    )
}

/** The store outside the chain data: its own folder, its designed plan, its opening tags and its serial block. */
private fun planOnYongsan() {
    println("[yongsan] the designed plan, the opening stock and a day's delivery of the store outside the chain data")
    val slug = StoreState.YONGSAN
    val dir = Path.of("reference/data/yongsan")
    val sim = buildSim(slug, chainDir = dir)
    val period = sim.periods.forDate(DATE)
    check(period.lines === sim.model.lines && period.changes.isEmpty()) { "the designed plan must be the plan of every week" }
    check(period.required.values.sum() == 6937) { "the floor requirement is the plan's 6,937 units, got ${period.required.values.sum()}" }
    val stock = StoreStock.load(dir, Files.createTempDirectory("yongsan-state"), slug)
    val opening = stock.byFixture.values.flatten().toSet()
    val start = sim.initialState()
    val minted = start.locations().filterNot(start::isBackroomLoc).flatMap { loc -> start.eansAt(loc).flatMap { start.epcsAt(loc, it) } }
    check(minted.toSet() == opening) { "the offline initial floor must carry the real opening tags" }

    val keys = com.m8trx.twin.history.ChainKeys.load(com.m8trx.twin.history.ChainKeys.beside(dir)).store(slug)
    val zoneIds = keys.zones.associate { it.code to it.zoneId }
    val plan = DailyDelivery.plan(slug, DATE, sim.model, period.required, stock.byFixture, opening, zoneIds)
    check(plan.received.isNotEmpty() && plan.receivedToFloor == 0) { "a full floor and an empty back room: a delivery, all to the racks" }
    val serials = plan.received.map(Sgtin96::serial)
    check(serials.all { it >= StoreState.deliveryBase(slug) && it < StoreState.deliveryEnd(slug) }) { "serials outside Yongsan's block" }
    check(plan.received.none { it in opening }) { "a delivery reused an opening tag" }
    check(plan.putAway.sumOf { it.epcs.size } == plan.received.size) { "every received unit has a rack" }
    val racks = (1..7).map { "BR-0$it" }.toSet()
    check(plan.putAway.map { it.dest }.toSet() == racks) { "put-away uses ${plan.putAway.map { it.dest }.toSortedSet()}" }
}

private fun quietHours() {
    println("[quiet] put-away hours: 4 to 8 of the quietest open hours, never the last, in time order; due times spread evenly")
    val z = java.time.ZoneId.of("America/Denver")
    val open = java.time.LocalTime.of(10, 0)
    val start = DATE.atTime(open).atZone(z).toInstant().toEpochMilli()
    val h = 3_600_000L
    // an 11-hour day: quiet morning, busy midday, quiet evening tail
    val curve = listOf(0.03, 0.05, 0.10, 0.13, 0.12, 0.11, 0.12, 0.13, 0.09, 0.07, 0.05)
    val q = QuietHours.pick(curve, open, DATE, z)
    check(q.size in QuietHours.MIN_HOURS..QuietHours.MAX_HOURS) { "${q.size} hours" }
    check(q == q.sorted()) { "chronological" }
    check(start + 10 * h !in q) { "the last open hour is never used" }
    check(start in q && start + h in q) { "the quietest hours are taken: $q" }
    check(start + 3 * h !in q && start + 7 * h !in q) { "the busiest hours are not" }
    check(QuietHours.pick(listOf(1.0), open, DATE, z).isEmpty()) { "a one-hour day has no quiet hours" }
    check(QuietHours.pick(List(6) { 1.0 / 6 }, open, DATE, z).size == 5) { "a flat 6-hour day: 5 candidates, all at the median" }
    check(QuietHours.pick(List(14) { 1.0 / 14 }, open, DATE, z).size == QuietHours.MAX_HOURS) { "never more than 8 hours" }
    val sp = QuietHours.spread(listOf(start, start + 5 * h), 4)
    check(sp == listOf(start, start + h / 2, start + 5 * h, start + 5 * h + h / 2)) { "two hours, four batches: $sp" }
    check(QuietHours.spread(emptyList(), 3) == listOf(0L, 0L, 0L)) { "no hours: all due at once" }
    check(QuietHours.spread(listOf(start), 0).isEmpty()) { "no batches" }
    // a closed day (no shape) plans the put-away at once
    val chain = Path.of("reference/data/chain")
    val model = StoreDayModel(DENVER, chain, 7)
    val period = buildSim(DENVER).periods.forDate(DATE)
    val seed = StoreStock.load(chain, OUT.resolve("empty-state"), DENVER)
    val zoneIds = com.m8trx.twin.history.ChainKeys.load().store(DENVER).zones.associate { it.code to it.zoneId }
    val ledger = seed.byFixture.mapValues { (loc, epcs) -> if (loc.startsWith("BR-")) epcs else epcs.filterIndexed { i, _ -> i % 5 >= 2 } }
    val p = DailyDelivery.plan(DENVER, DATE, model, period.required, ledger, seed.byFixture.values.flatten().toSet(), zoneIds)
    check(p.putAwayHours.isEmpty() && p.putAwayDueMs.values.all { it == 0L }) { "no quiet hours: every put-away is due right after the morning" }
}

private fun backlog() {
    println("[backlog] received, in stock, on a rack, never moved: put away to the rack the ledger books, by to_zone_id, 25 a batch")
    val ean = "3608419297645"
    val e = { n: Int -> Sgtin96.encode(ean, 9_000_000L + n) }
    val d = LocalDate.parse("2026-11-21")
    val rows = listOf(
        com.m8trx.twin.connect.ReceiveStock.ReceivedRow(e(1), ean, DENVER, "BR-02", d), // never moved: put away
        com.m8trx.twin.connect.ReceiveStock.ReceivedRow(e(2), ean, DENVER, "BR-02", d), // moved to the floor: placed
        com.m8trx.twin.connect.ReceiveStock.ReceivedRow(e(3), ean, DENVER, "BR-02", d), // sold
        com.m8trx.twin.connect.ReceiveStock.ReceivedRow(e(4), ean, DENVER, "Z-01", d), // never moved, not on a rack: left alone
        com.m8trx.twin.connect.ReceiveStock.ReceivedRow(e(5), ean, "dec-kr-busan", "BR-01", d), // another store
    ) + (10 until 40).map { com.m8trx.twin.connect.ReceiveStock.ReceivedRow(e(it), ean, DENVER, "BR-05", d) }
    val f = PutAwayBacklog.find(DENVER, rows, setOf(e(2)), setOf(e(3).uppercase()))
    check(f.units.map { it.epc }.toSet() == (setOf(e(1)) + (10 until 40).map(e))) { "found ${f.units.size}" }
    check(f.notOnRack == listOf(e(4))) { "a never-moved unit off the racks is listed, not moved" }
    val items = PutAwayBacklog.items(DENVER, DATE, f.units)
    check(
        items.size == 3 && items.all {
            it.epcs.size <= DailyDelivery.MOVE_CHUNK
        },
    ) { "1 + 30 units: 3 batches of at most 25 (${items.map { it.epcs.size }})" }
    check(items.all(DailyDelivery::isPutAway)) { "a backlog batch counts as a put-away (an unconfirmed one halts)" }
    check(items.all { it.extId.startsWith("bkl-$DENVER-") }) { "backlog ids" }
    check(items.first { e(1) in it.epcs }.payload.path("to_zone_id").asText() == "${Placeholders.ZONE_PREFIX}BR-02") { "each unit to its own rack" }
    check(
        items.filter {
            it.epcs.any { x -> x == e(10) }
        }.single().payload.path("to_zone_id").asText() == "${Placeholders.ZONE_PREFIX}BR-05",
    ) { "rack BR-05" }
    check(items.all { it.payload.path("to_fixture_code").let { n -> n.isMissingNode || n.isNull } }) { "no move by to_fixture_code" }
    check(PutAwayBacklog.items(DENVER, DATE, f.units).map { it.extId } == items.map { it.extId }) { "deterministic ids" }
    // two EANs on one rack share a batch: the move pool counts batches, so a rack's mixed stock goes 25 at a time, not one EAN at a time
    val ean2 = "3608419297652"
    val mixed = (0 until 10).flatMap { n ->
        listOf(
            PutAwayBacklog.Unplaced(e(100 + n), ean, "BR-03", d),
            PutAwayBacklog.Unplaced(Sgtin96.encode(ean2, 9_100_000L + n), ean2, "BR-03", d),
        )
    }
    val mixedItems = PutAwayBacklog.items(DENVER, DATE, mixed)
    check(mixedItems.size == 1 && mixedItems.single().epcs.size == 20) {
        "20 units of 2 EANs on one rack: 1 batch (${mixedItems.map { it.epcs.size }})"
    }
    // the platform read drops what is not in_stock with an item id; a failed read stops
    val (keep, dropped) = PutAwayBacklog.inStockOnPlatform(f.units) { chunk ->
        chunk.map {
            com.m8trx.twin.connect.model.bearer.ItemDetail(
                it,
                if (it ==
                    e(11)
                ) {
                    null
                } else {
                    "id-$it"
                },
                state = if (it == e(12)) "sold" else "in_stock",
            )
        }
    }
    check(keep.size == f.units.size - 2 && dropped.size == 2) { "kept ${keep.size}, dropped $dropped" }
    val failed = runCatching { PutAwayBacklog.inStockOnPlatform(f.units) { null } }
    check(failed.isFailure) { "a failed platform read stops the plan" }
    check(PutAwayBacklog.report(DENVER, DATE, f, keep, dropped, items).contains("never moved")) { "report" }
}

private fun phases() {
    println("[phases] morning / putaway / backlog; the put-away sends what is due by now")
    check(DeliveryPhase.parse(null) == DeliveryPhase.MORNING && DeliveryPhase.parse("") == DeliveryPhase.MORNING) { "default morning" }
    check(DeliveryPhase.parse("PutAway") == DeliveryPhase.PUTAWAY && DeliveryPhase.parse("backlog") == DeliveryPhase.BACKLOG) { "parse" }
    check(DeliveryPhase.parse("rack") == null) { "unknown phase refused" }
    val a = item("move", "dly-x-20261122-p-a", "E1")
    val b = item("move", "dly-x-20261122-p-b", "E2")
    val c = item("move", "dly-x-20261122-p-c", "E3")
    val due = mapOf(a.extId to 0L, b.extId to 1_000L, c.extId to 5_000L)
    check(DeliveryLiveRun.dueNow(listOf(a, b, c), due, 1_000L) == listOf(a, b)) { "due by now, in order" }
    check(DeliveryLiveRun.dueNow(listOf(a, b, c), emptyMap(), 0L).size == 3) { "no due file (an older plan): all due" }
    val dir = OUT.resolve("phases/dec-us-denver/delivery-2026-11-22")
    check(DeliveryLiveRun.backlogDir(dir) == OUT.resolve("phases/dec-us-denver/putaway-backlog")) { "backlog folder beside the day's" }
    Files.createDirectories(dir)
    Files.writeString(DailyDeliveryMain.dueFile(dir), "${a.extId}\t0\n${b.extId}\t1000\n")
    check(DailyDeliveryMain.readDue(dir) == mapOf(a.extId to 0L, b.extId to 1000L)) { "due file round trip" }
}

private fun verifier() {
    println("[verify] results route: book only on confirmed moved; halt on refused / warning / failed; pending waits")
    var t = 0L
    val booked = ArrayList<String>()
    val calls = ArrayList<Int>()
    var answers: Map<String, ResultEntry> = emptyMap()
    val v = MoveVerifier({ keys ->
        calls += keys.size
        keys.mapNotNull { answers[it] }
    }, { booked += it.extId }, { t }, minAgeMs = 1_000, timeoutMs = 60_000)
    v.track(item("move", "m-ok", "E1", "E2"), "k-ok")
    v.track(item("move", "m-pend", "E3"), "k-pend")
    v.track(item("move", "m-sup", "E4", "E5"), "k-sup")
    v.track(item("move", "m-skip", "E6", "E7"), "k-skip")
    answers = mapOf(
        "k-ok" to entry("k-ok", "processed", moved = 2),
        "k-pend" to entry("k-pend", "pending"),
        "k-sup" to entry("k-sup", "processed", moved = 1, superseded = 1),
        "k-skip" to entry("k-skip", "processed", moved = 1, skipped = 1),
    )
    v.poll()
    check(booked.isEmpty()) { "nothing is read before the minimum age" }
    t = 2_000
    v.poll()
    check(booked.toSet() == setOf("m-ok", "m-skip")) { "booked $booked: a fully moved batch and one with units already at the destination" }
    check(v.unconfirmed.size == 1 && v.unconfirmed[0].startsWith("m-sup")) { "a superseded unit is listed unconfirmed, not booked" }
    check(v.bad == null && v.pendingCount == 1) { "pending stays pending, no halt yet (${v.bad})" }
    answers = answers + ("k-pend" to entry("k-pend", "processed", moved = 1))
    t = 4_000
    v.poll()
    check("m-pend" in booked && v.pendingCount == 0) { "the pending batch is booked once processed" }
    check(v.confirmedUnits == 2 + 1 + 2) { "confirmed units counted (${v.confirmedUnits})" }

    for ((label, e) in listOf(
        "refused" to entry("k", "processed", moved = 1, refused = 1),
        "warning" to entry("k", "warning", moved = 1),
        "failed" to entry("k", "failed"),
    )) {
        val b = ArrayList<String>()
        val w = MoveVerifier({ listOf(e) }, { b += it.extId }, { 10_000 }, minAgeMs = 0)
        w.track(item("move", "m-$label", "E1", "E2"), "k")
        w.poll()
        check(w.bad != null && b.isEmpty()) { "$label halts the site and books nothing" }
    }
    val stale = MoveVerifier({ keys -> keys.map { entry(it, "not_found") } }, {}, { t }, minAgeMs = 0, timeoutMs = 5_000)
    t = 0
    stale.track(item("move", "m-lost", "E1"), "kx")
    stale.poll()
    check(stale.bad == null) { "not_found right after the post is only pending" }
    t = 6_000
    stale.poll()
    check(stale.bad != null) { "not_found past the timeout halts" }

    val many = MoveVerifier({ keys ->
        calls += keys.size
        keys.map { entry(it, "processed", moved = 1) }
    }, {}, { 100_000 }, minAgeMs = 0)
    calls.clear()
    repeat(85) { many.track(item("move", "m$it", "E$it"), "k$it") }
    many.poll()
    check(calls == listOf(40, 40, 5) && many.pendingCount == 0) { "keys go 40 to a request: $calls" }
    check(many.drain(1_000) { }) { "drain returns once everything settled" }
}

private fun senderAndBooks() {
    println("[sender] answers.tsv row written before the post, slow answers halt, moves never booked on acceptance")
    val dir = OUT.resolve("sender")
    dir.toFile().deleteRecursively()
    Files.createDirectories(dir)
    val answers = dir.resolve("answers.tsv")
    var clock = 0L
    var rowsAtSend = -1
    val inner = object : OpsSender {
        override fun health() = 200 to "{\"status\":\"ok\"}"

        override fun send(item: SendItem): Outcome {
            rowsAtSend = Files.readAllLines(answers).size
            clock += 11_000
            return Outcome.Accepted
        }
    }
    val s = DeliverySender(inner, DENVER, answers, clockMs = { clock })
    s.send(item("move", "m1", "E1"))
    check(rowsAtSend == 1) { "the answers row exists before the post ($rowsAtSend)" }
    check(s.slow != null) { "an answer after 11 s halts the site" }
    // a restart: health 502, a move that hangs 11 s and fails, then a slow answer just after - none of it is a full queue; far later it is
    var down = true
    var takes = 11_000L
    var out: Outcome = Outcome.Unreachable("reset")
    val flaky = object : OpsSender {
        override fun health() = if (down) 502 to null else 200 to "{\"status\":\"ok\"}"

        override fun send(item: SendItem): Outcome {
            clock += takes
            return out
        }
    }
    val s2 = DeliverySender(flaky, DENVER, dir.resolve("answers2.tsv"), clockMs = { clock })
    s2.health()
    s2.send(item("move", "m5", "E5"))
    check(s2.slow == null) { "a move that hung 11 s and failed is not a full queue: ${s2.slow}" }
    down = false
    out = Outcome.Accepted
    s2.send(item("move", "m6", "E6"))
    check(s2.slow == null) { "a slow answer within 2 minutes of the outage is the server coming back: ${s2.slow}" }
    clock += 300_000
    s2.send(item("move", "m7", "E7"))
    check(s2.slow != null) { "a slow answer long after any trouble still halts" }
    s.appendAnswer("m1", "abc", "2026-11-22T00:00:00Z")
    check(DeliverySender.readKeys(answers)["m1"] == "abc") { "the later row fills the key" }
    check(EventKey.of("""{"accepted":true,"eventKey":"ff00","receivedAt":"t"}""") == ("ff00" to "t")) { "eventKey parsed from the 200" }
    check(EventKey.of("not json").first.isEmpty()) { "an answer without a key gives a blank" }

    val state = dir.resolve("state")
    val placed = state.resolve("moves/placements.csv")
    val recv = ArrayList<String>()
    val books = DeliveryBooks { recv += it.extId }
    books.record(item("move", "m2", "E1"))
    check(recv.isEmpty()) { "an accepted move is not booked by the runner" }
    books.record(SendItem(0, 0, 0, "receive", "r1", ConnectMappers.snake.createObjectNode(), listOf("E1")))
    check(recv == listOf("r1")) { "a counted receive goes to the receive books" }
    DeliveryBooks.bookMove(placed, item("move", "m3", "E8", "E9", dest = "@backroom_zone:BR-04"), emptyMap(), DATE)
    DeliveryBooks.bookMove(placed, item("move", "m4", "E7", dest = "Z-1"), mapOf("Z-1" to "GF-A1"), DATE)
    val p = com.m8trx.twin.connect.RestockMoves.readPlacements(placed)
    check(p["E8"] == "BR-04" && p["E9"] == "BR-04" && p["E7"] == "GF-A1") { "confirmed moves book the rack or the fixture code: $p" }
}

private fun gates() {
    println("[gates] live refusals, opening time, pace")
    val owner = OUT.resolve("owner.csv")
    Files.createDirectories(OUT)
    Files.writeString(owner, "slug,owner\n$DENVER,storeday\ndec-fr-paris,hourly\n")
    val full = mapOf(
        "M8TRX_TWIN_WEBHOOK_KEY" to "k",
        "M8TRX_TENANT_ID" to "t",
        "M8TRX_CONNECT_INTEGRATION_SLUG" to "s",
        "M8TRX_TWIN_SERVICE_BEARER" to "b",
    )
    val ok = DeliveryGate.check(true, setOf(DENVER), DENVER, { full[it] }, owner, 25, 7_500)
    check(ok.isEmpty()) { "a fully keyed live run passes: $ok" }
    check(DeliveryGate.check(false, emptySet(), null, { null }, owner, 99, 1).isEmpty()) { "a dry run is never refused" }
    check(DeliveryGate.check(true, setOf(DENVER), null, { full[it] }, owner, 25, 7_500).any { "second key" in it }) { "no confirm refused" }
    check(
        DeliveryGate.check(true, setOf(DENVER, "dec-fr-paris"), DENVER, {
            full[it]
        }, owner, 25, 7_500).any { "second key" in it },
    ) { "confirm must equal the sites" }
    check(
        DeliveryGate.check(true, setOf("dec-fr-paris"), "dec-fr-paris", {
            full[it]
        }, owner, 25, 7_500).any { "hourly" in it },
    ) { "an hourly-owned store is refused" }
    check(DeliveryGate.check(true, setOf(DENVER), DENVER, { null }, owner, 25, 7_500).size >= 4) { "missing credentials refused" }
    check(DeliveryGate.check(true, setOf(DENVER), DENVER, { full[it] }, owner, 26, 7_500).isNotEmpty()) { "a batch over 25 is refused" }
    check(
        DeliveryGate.check(true, setOf(DENVER), DENVER, {
            full[it]
        }, owner, 25, 7_000).isNotEmpty(),
    ) { "a pace over 200 items a minute is refused" }
    val z = java.time.ZoneId.of("America/Denver")
    val open = java.time.LocalTime.of(10, 0)
    val at = { h: Int -> DATE.atTime(h, 0).atZone(z).toInstant().toEpochMilli() }
    check(DeliveryGate.openRefusal(DENVER, DATE, open, z, at(8), false) == null) { "before opening is allowed" }
    check(DeliveryGate.openRefusal(DENVER, DATE, open, z, at(10), false) != null) { "at opening is refused" }
    check(DeliveryGate.openRefusal(DENVER, DATE, open, z, at(11), true) == null) { "ALLOW_OPEN overrides" }
    check(DeliveryGate.openRefusal(DENVER, DATE, null, z, at(11), false) == null) { "a closed day has no opening to beat" }
    check(DailyDelivery.MOVE_CHUNK * 60_000.0 / DailyDelivery.MOVE_SPACING_MS <= DailyDelivery.MAX_ITEMS_PER_MINUTE) {
        "25 every 7.5 s is at most 200 a minute"
    }
}

private fun parsing() {
    println("[results] parse and url")
    val body = """{"results":[{"idempotency_key":"a","outcome":"warning","result":{"moved":1,"skipped":0,"superseded":0,"refused":1,
        "refused_items":[{"epc":"E1","reason":"item_not_found"}]}},{"idempotency_key":"b","outcome":"not_found"}]}"""
    val e = ResultEntry.parse(body)
    check(e.size == 2 && e[0].refused == 1 && e[0].moved == 1 && e[0].outcome == "warning" && e[1].outcome == "not_found") { "entries parsed" }
    val cfg = com.m8trx.twin.connect.ConnectConfig("a", "https://h/v1/webhook", "T", "S", null, "K", null, null)
    check(ResultsReader.url(cfg, listOf("k1", "k2")) == "https://h/v1/webhook/T/S/results?idempotency_key=k1&idempotency_key=k2") {
        "the key is repeated once per event key: ${ResultsReader.url(cfg, listOf("k1", "k2"))}"
    }
}

private fun reviewRules() {
    println("[review] unconfirmed put-away halts; items-a-minute cap; no results read under the track lock")
    // 1. an unconfirmed put-away halts the site, books nothing, and stays pending (not settled)
    val booked = ArrayList<String>()
    val settled = ArrayList<String>()
    val v = MoveVerifier(
        { keys -> keys.map { entry(it, "processed", moved = 1, superseded = 1) } },
        { booked += it.extId },
        { 10_000 },
        minAgeMs = 0,
        onSettled = { id, how -> settled += "$id=$how" },
    )
    v.track(item("move", "dly-x-20261122-p-a", "E1", "E2"), "kp")
    v.poll()
    check(v.bad != null && "put-away not confirmed" in v.bad.orEmpty()) { "an unconfirmed put-away halts the site, entry printed: ${v.bad}" }
    check(booked.isEmpty() && settled.isEmpty() && v.pendingCount == 1) { "nothing booked, not settled (a resume reads it again)" }

    check(DailyDeliveryMain.MAX_RECEIVE_LANES == 3) { "the delivery caps receive lanes at 3" }

    // 2. rolling items a minute: 150 with a receive lane, 200 alone, shared across batches
    for ((cap, batches) in listOf(RollingItemLimiter.WITH_RECEIVES to 6, RollingItemLimiter.ALONE to 8)) {
        var t = 0L
        val lim = RollingItemLimiter({ t }, { t += it })
        repeat(batches) { lim.acquire(25, cap) }
        check(t == 0L) { "cap $cap: $batches batches of 25 fit in the first minute (t=$t)" }
        lim.acquire(25, cap)
        check(t >= 60_000) { "cap $cap: the next batch waits for the window to roll (t=$t)" }
    }
    var tt = 0L
    val l2 = RollingItemLimiter({ tt }, { tt += it })
    var sent = 0
    repeat(40) {
        l2.acquire(25, RollingItemLimiter.WITH_RECEIVES)
        sent += 25
    }
    check(sent * 60_000.0 / maxOf(1L, tt) <= 175) { "40 batches average about 150 items a minute (${sent * 60_000.0 / tt})" }

    // 3. a slow results read never blocks track() or a send
    val entered = java.util.concurrent.CountDownLatch(1)
    val release = java.util.concurrent.CountDownLatch(1)
    val slowV = MoveVerifier({ keys ->
        entered.countDown()
        release.await()
        keys.map { entry(it, "processed", moved = 1) }
    }, {}, { 100_000 }, minAgeMs = 0)
    slowV.track(item("move", "m-a", "E1"), "ka")
    val poller = Thread { slowV.poll() }
    poller.start()
    check(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)) { "the read started" }
    val tracker = Thread {
        slowV.track(item("move", "m-b", "E2"), "kb")
        slowV.fail("probe")
    }
    tracker.start()
    tracker.join(2_000)
    val blocked = tracker.isAlive
    release.countDown()
    poller.join(5_000)
    check(!blocked) { "track() and fail() completed while a results read was in flight" }
}
