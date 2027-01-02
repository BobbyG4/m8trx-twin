package com.m8trx.twin.storeops

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import kotlin.system.exitProcess

private val check = Checks("dcReturnSelfTest")

private val UNITS = (1..5).map { "E%06d".format(it) }

private class ReturnBench(live: Boolean = true, chunk: Int = 3) {
    val b = Bench("dcreturn")
    val env get() = b.env
    val fake get() = b.fake
    private val epcFile: Path = b.dir.resolve("epcs.txt")

    init {
        Files.write(epcFile, UNITS)
        env["M8TRX_DCRETURN_EPCS"] = epcFile.toString()
        env["M8TRX_DCRETURN_SITE"] = "dec-x"
        env["M8TRX_DCRETURN_DC_SITE_ID"] = Bench.DC_ID
        env["M8TRX_DCRETURN_CHAIN_DIR"] = b.dir.toString()
        env["M8TRX_DCRETURN_OUT"] = b.dir.resolve("out").toString()
        env["M8TRX_DCRETURN_HOLD"] = b.dir.resolve("HOLD").toString()
        env["M8TRX_DCRETURN_CHUNK"] = chunk.toString()
        if (live) {
            env["M8TRX_DCRETURN_LIVE"] = "true"
            env["M8TRX_DCRETURN_CONFIRM"] = "dec-x"
        }
        UNITS.forEach { fake.states[it] = "in_stock" }
    }

    fun run(): Int {
        b.said.clear()
        return DcReturnSend(env::get, b.clock, b.wire) { b.said += it }.run()
    }

    fun writes() = fake.calls.filter { it.route in setOf("create", "pick", "ship") }.map { it.route }

    fun allInTransit() = UNITS.all { fake.states[it] == "in_transit" }
}

private fun dryAndSwitches() {
    println("[dry] no network call; switches and the DC site")
    val clientsBefore = LiveClients.constructed
    val dry = ReturnBench(live = false)
    check(dry.run() == 0 && dry.b.wires == 0 && dry.fake.calls.isEmpty(), "dry makes no call")
    check("5 unit(s) on 2 order(s)" in dry.b.text(), "dry counts: ${dry.b.text()}")
    check("\"fulfillmentType\":\"hq_return\"" in dry.b.text() && "Receiving at the DC is not part of this" in dry.b.text(), "bodies and the note")
    check(!Files.exists(dry.b.dir.resolve("out")), "dry writes nothing")
    val noLive = ReturnBench().also { it.env.remove("M8TRX_DCRETURN_LIVE") }
    check(noLive.run() == 0 && noLive.fake.calls.isEmpty(), "CONFIRM without LIVE stays dry")
    val noConfirm = ReturnBench().also { it.env.remove("M8TRX_DCRETURN_CONFIRM") }
    check(noConfirm.run() == 3 && noConfirm.fake.calls.isEmpty(), "LIVE without CONFIRM is refused")
    val noDc = ReturnBench().also { it.env.remove("M8TRX_DCRETURN_DC_SITE_ID") }
    check(noDc.run() == 3 && noDc.fake.calls.isEmpty(), "no DC site, no send")
    val self = ReturnBench().also { it.env["M8TRX_DCRETURN_DC_SITE_ID"] = Bench.SITE_ID }
    check(self.run() == 3, "the source site is not a DC")
    val both = ReturnBench().also { it.env["M8TRX_DCRETURN_LEDGER"] = "x" }
    check(both.run() == 3, "two inputs are refused")
    check(LiveClients.constructed == clientsBefore, "no live client was built")
}

private fun happyPath() {
    println("[happy] create, pick, ship per order, states read before and after")
    val t = ReturnBench()
    check(t.run() == 0, "exit 0: ${t.b.text()}")
    check(t.writes() == listOf("create", "pick", "ship", "create", "pick", "ship"), "steps: ${t.writes()}")
    check(t.fake.calls.first().route == "details" && t.fake.calls.last().route == "details", "states before and after")
    val create = t.fake.posts("create").first().body!!
    check(create.path("siteId").asText() == Bench.SITE_ID && create.path("destinationSiteId").asText() == Bench.DC_ID, "sites: $create")
    check(create.path("allOrNothing").asBoolean() && create.path("lines").size() == 3, "all or nothing, 3 lines: $create")
    check(t.fake.posts("ship").all { it.body!!.has("acceptShort") && !it.body.path("acceptShort").asBoolean() }, "acceptShort is false")
    check(t.fake.posts("pick").first().body!!.let { !it.has("spaceId") && it.path("eventId").asText().endsWith("-pick") }, "pick body")
    check(t.fake.calls.first().url.startsWith("https://fake.test/server/api/v2/inventory/items/details"), "base is used as it is")
    check(t.allInTransit(), "units are in transit")
    val gap = Duration.between(t.fake.posts("create")[0].at, t.fake.posts("create")[1].at).seconds
    check(gap == 3L, "3 units at 60 a minute before the next order: $gap")
    val calls = t.fake.calls.size
    check(t.run() == 0 && t.fake.calls.size == calls, "a re-run has nothing to do")
    val a = ReturnBench(live = false).also { it.run() }
    val refs = Regex("twin-dcreturn-dec-x-[0-9a-f]{16}").find(a.b.text())?.value
    check(refs == create.path("externalOrderId").asText(), "the order id is fixed by site and units: $refs")
}

private fun refusals() {
    println("[refused] a unit not in stock, a refused line and the platform's refusals halt")
    val sold = ReturnBench()
    sold.fake.states[UNITS[4]] = "sold"
    check(sold.run() == 1 && sold.writes().isEmpty() && "${UNITS[4]}=sold" in sold.b.text(), "no order when a unit is not in stock")

    val line = ReturnBench()
    line.fake.before = {
        if (it.route == "pick") {
            val lines = UNITS.take(3).mapIndexed { i, e ->
                val status = if (i == 0) "refused" else "applied"
                """{"epc":"$e","status":"$status","reason":"not_in_stock"}"""
            }
            com.m8trx.twin.connect.http.ConnectResponse.Ok(200, """{"lines":[${lines.joinToString(",")}]}""")
        } else {
            null
        }
    }
    check(line.run() == 1 && line.writes() == listOf("create", "pick") && "refused not_in_stock" in line.b.text(), "a refused line halts before ship")

    val dc = ReturnBench()
    dc.fake.before = { if (it.route == "create") refusal(409, "DESTINATION_NOT_A_WAREHOUSE") else null }
    check(dc.run() == 1 && dc.writes() == listOf("create"), "a store as destination halts")
    check("409 DESTINATION_NOT_A_WAREHOUSE DESTINATION_NOT_A_WAREHOUSE from the fake" in dc.b.text(), "code and message shown: ${dc.b.text()}")
    dc.fake.before = { null }
    dc.env["M8TRX_DCRETURN_DC_SITE_ID"] = "33333333-3333-3333-3333-333333333333"
    check(dc.run() == 0 && dc.allInTransit(), "nothing was written, so a corrected DC goes through: ${dc.b.text()}")

    val busy = ReturnBench()
    var n = 0
    busy.fake.before = { if (it.route == "ship" && ++n == 1) refusal(503, "TRY_AGAIN", 2) else null }
    check(busy.run() == 0 && busy.allInTransit(), "TRY_AGAIN sends the same ship again")
    check(busy.fake.posts("ship")[0].body == busy.fake.posts("ship")[1].body, "same body, same eventId")

    val stuck = ReturnBench()
    stuck.fake.after = { c -> if (c.route == "ship") UNITS.forEach { stuck.fake.states[it] = "in_stock" } }
    check(stuck.run() == 1 && "do not read in_transit" in stuck.b.text(), "states after the ship are checked")
    stuck.fake.after = {}
    UNITS.take(3).forEach { stuck.fake.states[it] = "in_transit" }
    check(stuck.run() == 0 && stuck.fake.posts("ship").size == 2, "the re-run checks again without shipping the first order again")
}

private fun stuckOrders() {
    println("[resume] a create that never arrived is released when its unit can no longer be held")
    for (answer in listOf(409 to "UNAVAILABLE", 400 to "INVALID_REQUEST")) {
        val t = ReturnBench()
        t.fake.before = { if (it.route == "create") throw Killed() else null }
        check(runCatching { t.run() }.exceptionOrNull() is Killed, "killed before the create arrived")
        t.fake.states[UNITS[0]] = "sold"
        t.fake.before = { if (it.route == "create") refusal(answer.first, answer.second) else null }
        check(t.run() == 1, "${answer.second} halts")
        t.fake.before = { null }
        check(t.run() == 1 && "${UNITS[0]}=sold" in t.b.text(), "the next run names the unit: ${t.b.text()}")
        Files.write(t.b.dir.resolve("epcs.txt"), UNITS.drop(1))
        check(t.run() == 0 && UNITS.drop(1).all { t.fake.states[it] == "in_transit" }, "the rest go: ${t.b.text()}")
    }

    println("[resume] units received at the DC before the check do not block the later orders")
    val r = ReturnBench()
    var reads = 0
    r.fake.before = { if (it.route == "details" && ++reads == 2) throw Killed() else null }
    check(runCatching { r.run() }.exceptionOrNull() is Killed, "killed before the check")
    r.fake.before = { null }
    UNITS.take(3).forEach { r.fake.states[it] = "in_stock" }
    check(r.run() == 0 && "do not read in_transit" in r.b.text(), "noted, not halted: ${r.b.text()}")
    check(UNITS.drop(3).all { r.fake.states[it] == "in_transit" } && r.fake.posts("ship").size == 2, "the second order went, once each")
}

private fun resume() {
    println("[resume] a kill or a lost answer at each step; one order per chunk, never a second ship of new units")
    for (step in listOf("create", "pick", "ship")) {
        for (kill in listOf(true, false)) {
            val t = ReturnBench()
            t.fake.after = { if (it.route == step) throw if (kill) Killed() else IOException("reset") }
            if (kill) {
                check(runCatching { t.run() }.exceptionOrNull() is Killed, "killed after $step")
            } else {
                check(t.run() == 1, "lost answer after $step halts")
            }
            t.fake.after = {}
            val before = t.writes().size
            check(t.run() == 0 && t.allInTransit(), "resume after $step finishes: ${t.b.text()}")
            check(t.writes()[before] == step, "resume repeats $step, not an earlier step: ${t.writes()}")
            check(t.fake.ordersMade == 2, "two orders in all, got ${t.fake.ordersMade}")
        }
    }
    println("[resume] a kill between steps, at the state read after the ship")
    val t = ReturnBench()
    var reads = 0
    t.fake.before = { if (it.route == "details" && ++reads == 2) throw Killed() else null }
    check(runCatching { t.run() }.exceptionOrNull() is Killed, "killed at the check after ship")
    t.fake.before = { null }
    check(t.run() == 0 && t.fake.posts("ship").size == 2, "one ship per order: ${t.fake.posts("ship").size}")

    println("[hold] checked between sends")
    val h = ReturnBench()
    h.fake.after = { if (it.route == "create") Files.writeString(h.b.dir.resolve("HOLD"), "") }
    check(h.run() == 6 && h.writes() == listOf("create"), "stops after the create: ${h.writes()}")
    h.fake.after = {}
    Files.delete(h.b.dir.resolve("HOLD"))
    check(h.run() == 0 && h.writes().drop(1).first() == "pick" && h.allInTransit(), "resumes at the pick")
}

private fun fromVoidLedger() {
    println("[input] the void ledger: confirmed units only, of this site only")
    val t = ReturnBench()
    val ledger = t.b.dir.resolve("void.jsonl")
    Files.write(
        ledger,
        listOf(
            """{"phase":"accepted","receipt":"r1","site":"dec-x","eventKey":"k"}""",
            """{"phase":"done","receipt":"r1","site":"dec-x","epcs":["${UNITS[0]}","${UNITS[1]}"]}""",
            """{"phase":"sending","receipt":"r2","site":"dec-x","sent":["${UNITS[2]}"]}""",
        ),
    )
    t.env.remove("M8TRX_DCRETURN_EPCS")
    t.env["M8TRX_DCRETURN_LEDGER"] = ledger.toString()
    check(t.run() == 0, "exit 0: ${t.b.text()}")
    check(t.fake.posts("ship").flatMap { strings(it.body!!.path("epcs")) } == UNITS.take(2), "only the confirmed units ship")
    check("1 receipt(s) in the void ledger are unconfirmed" in t.b.text(), "the open receipt is mentioned")
    t.env["M8TRX_DCRETURN_SITE"] = "dec-y"
    t.env["M8TRX_DCRETURN_CONFIRM"] = "dec-y"
    Files.writeString(t.b.dir.resolve("site_ids.csv"), "store_code,site_id\ndec-y,${Bench.SITE_ID}\n")
    check(t.run() == 3, "another site's ledger is refused")
}

fun main() {
    dryAndSwitches()
    happyPath()
    refusals()
    resume()
    stuckOrders()
    fromVoidLedger()
    if (!check.finish()) exitProcess(1)
}
