package com.m8trx.twin.storeops

import com.m8trx.twin.connect.http.ConnectResponse
import java.io.IOException
import java.nio.file.Files
import java.time.Duration
import kotlin.system.exitProcess

private val check = Checks("saleVoidSelfTest")

/** `twin-day-<sale date>-20261016-dec-x-<n>`. */
private fun rc(n: Int, date: String = "20261213") = "twin-day-$date-20261016-dec-x-%04d".format(n)

private fun epc(n: Int) = "E%06d".format(n)

private class VoidBench(rows: List<String>, live: Boolean = true) {
    val b = Bench("salevoid")
    val env get() = b.env
    val fake get() = b.fake

    init {
        val list = b.dir.resolve("list.csv")
        Files.write(list, rows)
        env["M8TRX_VOID_LIST"] = list.toString()
        env["M8TRX_VOID_SITE"] = "dec-x"
        env["M8TRX_VOID_CHAIN_DIR"] = b.dir.toString()
        env["M8TRX_VOID_OUT"] = b.dir.resolve("out").toString()
        env["M8TRX_VOID_HOLD"] = b.dir.resolve("HOLD").toString()
        if (live) {
            env["M8TRX_VOID_LIVE"] = "true"
            env["M8TRX_VOID_CONFIRM"] = "dec-x"
        }
        rows.forEach { fake.states[it.split(",")[1]] = "sold" }
    }

    fun run(): Int {
        b.said.clear()
        return SaleVoidSend(env::get, b.clock, b.wire) { b.said += it }.run()
    }

    val ledger get() = b.dir.resolve("out/dec-x/ledger.jsonl")

    fun confirmed(): List<String> = if (!Files.exists(ledger)) {
        emptyList()
    } else {
        Files.readAllLines(ledger).map { repairJson.readTree(it) }.filter { it.path("phase").asText() == "done" }
            .flatMap { strings(it.path("epcs")) }.sorted()
    }

    fun sentReceipts() = fake.voidPosts.map { it.body!!.path("external_sale_id").asText() }
}

private fun row(n: Int, receipt: String, site: String = "dec-x", usd: String = "10.00", group: String = "main") =
    "$site,${epc(n)},$receipt,$usd,$group"

/** Three receipts of 3, 1 and 2 units. */
private val THREE = listOf(row(1, rc(1)), row(2, rc(1)), row(3, rc(1)), row(4, rc(2), usd = "2500.50"), row(5, rc(3)), row(6, rc(3)))

private fun dryAndSwitches() {
    println("[dry] no network call, no client, counts and first bodies")
    val clientsBefore = LiveClients.constructed
    val dry = VoidBench(THREE, live = false)
    check(dry.run() == 0, "dry exits 0")
    check(dry.b.wires == 0 && dry.fake.calls.isEmpty(), "dry built no transport and made no call")
    check(!Files.exists(dry.ledger) && !Files.exists(dry.ledger.parent), "dry writes nothing")
    check("3 receipt(s), 6 unit(s), \$2,550.50, 0.1 min at 60 units a minute" in dry.b.text(), "dry counts and dollars: ${dry.b.text()}")
    check("\"external_void_id\":\"twin-void-${rc(2)}\"" in dry.b.text(), "dry prints the first bodies")
    check("secret" !in dry.b.text(), "no key is printed")

    println("[switches] each missing switch refuses to send")
    val noLive = VoidBench(THREE).also { it.env.remove("M8TRX_VOID_LIVE") }
    check(noLive.run() == 0 && noLive.fake.calls.isEmpty(), "CONFIRM without LIVE stays dry")
    val noConfirm = VoidBench(THREE).also { it.env.remove("M8TRX_VOID_CONFIRM") }
    check(noConfirm.run() == 3 && noConfirm.fake.calls.isEmpty(), "LIVE without CONFIRM is refused")
    val wrong = VoidBench(THREE).also { it.env["M8TRX_VOID_CONFIRM"] = "dec-y" }
    check(wrong.run() == 3 && wrong.fake.calls.isEmpty(), "a CONFIRM for another site is refused")
    val two = VoidBench(THREE).also { it.env["M8TRX_VOID_SITE"] = "dec-x,dec-y" }
    check(two.run() == 3 && two.fake.calls.isEmpty(), "two sites in one run are refused")
    listOf("M8TRX_TWIN_WEBHOOK_KEY", "M8TRX_TWIN_SERVICE_BEARER", "M8TRX_TENANT_ID", "M8TRX_CONNECT_WEBHOOK_BASE").forEach { k ->
        val t = VoidBench(THREE).also { it.env.remove(k) }
        check(t.run() == 3 && t.fake.calls.isEmpty(), "live without $k is refused")
    }
    val fast = VoidBench(THREE).also { it.env["M8TRX_VOID_UNITS_PER_MIN"] = "201" }
    check(fast.run() == 3 && fast.fake.calls.isEmpty(), "a pace above 200 is refused")
    val badList = VoidBench(THREE + "dec-x,E999999,${rc(9)},ten,main")
    check(badList.run() == 3 && badList.fake.calls.isEmpty() && "lines [7]" in badList.b.text(), "a line that does not read refuses the list")
    check(LiveClients.constructed == clientsBefore, "no live client was built")
}

private fun grouping() {
    println("[grouping] one void per receipt, listed units only, fewest units first, group and site filters")
    val rows = THREE + row(7, rc(1) + "#2") + row(8, rc(4), group = "early") + row(9, rc(5), site = "dec-y")
    val t = VoidBench(rows)
    check(t.run() == 0, "run exits 0: ${t.b.text()}")
    check(t.sentReceipts() == listOf(rc(2), rc(3), rc(1)), "order by units then id: ${t.sentReceipts()}")
    val last = t.fake.voidPosts.last().body!!
    check(strings(last.path("epc_list")) == listOf(epc(1), epc(2), epc(3), epc(7)), "#n rows join their receipt: $last")
    check(last.path("site_id").asText() == Bench.SITE_ID && last.path("external_void_id").asText() == "twin-void-${rc(1)}", "site and void id: $last")
    check(t.fake.voidPosts.all { it.body!!.path("epc_list").size() > 0 }, "epc_list is never empty")
    check(t.fake.voidPosts.all { it.url == "https://fake.test/server/v1/webhook/tenant/slug" }, "webhook url")
    check(t.fake.voidPosts.first().headers["X-API-Key"] == "secret-webhook-key", "webhook key header")
    check(t.fake.posts("details").first().headers["Authorization"] == "Bearer secret-bearer", "bearer on the state read")
    check(t.fake.calls.first().route == "details", "states are read before the first send")
    check(t.confirmed() == (1..7).map { epc(it) }, "all listed main units confirmed: ${t.confirmed()}")
    t.env["M8TRX_VOID_GROUP"] = "early"
    check(t.run() == 0 && t.sentReceipts().last() == rc(4) && t.fake.voidPosts.size == 4, "the early group is a separate choice")

    println("[limit] max receipts takes the smallest first, the next run takes the rest")
    val m = VoidBench(THREE).also { it.env["M8TRX_VOID_MAX_RECEIPTS"] = "1" }
    check(m.run() == 0 && m.sentReceipts() == listOf(rc(2)), "one receipt, the smallest: ${m.sentReceipts()}")
    m.env.remove("M8TRX_VOID_MAX_RECEIPTS")
    check(m.run() == 0 && m.sentReceipts() == listOf(rc(2), rc(3), rc(1)), "nothing sent twice: ${m.sentReceipts()}")
    val sends = m.fake.voidPosts.size
    check(m.run() == 0 && m.fake.voidPosts.size == sends, "a third run sends nothing")
}

private fun unitStates() {
    println("[states] in stock is done and not sent; any other state or no answer is skipped")
    val t = VoidBench(THREE)
    t.fake.states[epc(1)] = "in_stock"
    t.fake.states[epc(2)] = "missing"
    t.fake.states[epc(4)] = "in_stock"
    t.fake.states.remove(epc(5))
    check(t.run() == 0, "run exits 0: ${t.b.text()}")
    val sent = t.fake.voidPosts.associate { it.body!!.path("external_sale_id").asText() to strings(it.body.path("epc_list")) }
    check(sent == mapOf(rc(1) to listOf(epc(3)), rc(3) to listOf(epc(6))), "only sold units go: $sent")
    check(t.confirmed() == listOf(1, 3, 4, 6).map { epc(it) }, "in stock units are on the confirmed list: ${t.confirmed()}")
    check("${epc(2)}: state missing, not sent" in t.b.text() && "${epc(5)}: state not in the answer" in t.b.text(), "skips are reported")
    check(t.run() == 0 && t.fake.voidPosts.size == 2, "a re-run sends nothing more")

    println("[states] nothing posted and a unit unreadable: a later run sends it once it reads sold")
    val u = VoidBench(listOf(row(1, rc(1)), row(2, rc(1))))
    u.fake.states[epc(1)] = "in_stock"
    u.fake.states.remove(epc(2))
    check(u.run() == 0 && u.fake.voidPosts.isEmpty() && u.confirmed() == listOf(epc(1)), "first run posts nothing")
    u.fake.states[epc(2)] = "sold"
    check(u.run() == 0 && u.fake.voidPosts.map { strings(it.body!!.path("epc_list")) } == listOf(listOf(epc(2))), "then sent: ${u.b.text()}")
    check(u.confirmed().distinct() == listOf(epc(1), epc(2)), "both confirmed: ${u.confirmed()}")
}

private fun halts() {
    println("[results] pending is waited for; still pending, an error, a partial or a warning halts")
    val slow = VoidBench(THREE)
    slow.fake.pendingReads = 2
    check(slow.run() == 0 && slow.confirmed().size == 6, "pending twice, then confirmed")
    val never = VoidBench(THREE).also { it.env["M8TRX_VOID_BATCH"] = "1" }
    never.fake.pendingReads = 1_000
    val t0 = never.b.clock.at
    check(never.run() == 1 && never.fake.voidPosts.size == 1, "still pending halts before the next batch")
    check(Duration.between(t0, never.b.clock.at).seconds >= SaleVoidSend.RESULT_WAIT_S, "it waited the whole limit")
    check(never.confirmed().isEmpty(), "nothing booked while pending")
    never.fake.pendingReads = 0
    check(never.run() == 0 && never.confirmed().size == 6, "the re-run reads the open key first: ${never.b.text()}")
    check(never.fake.voidPosts.size == 3, "and does not send it again: ${never.sentReceipts()}")

    val error = VoidBench(THREE).also { it.env["M8TRX_VOID_BATCH"] = "1" }
    error.fake.result = { it.put("outcome", "failed").put("error", "site_not_in_key_scope") }
    check(error.run() == 1 && error.fake.voidPosts.size == 1 && "site_not_in_key_scope" in error.b.text(), "an error halts")
    check(error.run() == 1 && error.fake.voidPosts.size == 1, "and halts again without resending")
    error.env["M8TRX_VOID_SKIP"] = rc(2)
    error.fake.result = {}
    check(error.run() == 0 && error.sentReceipts() == listOf(rc(2), rc(3), rc(1)), "SKIP leaves it aside: ${error.sentReceipts()}")

    val partial = VoidBench(listOf(row(1, rc(1)), row(2, rc(1))))
    partial.fake.result = { (it.path("result").path("units")[1] as com.fasterxml.jackson.databind.node.ObjectNode).put("outcome", "not_voidable") }
    check(partial.run() == 1 && "${epc(2)}=not_voidable" in partial.b.text(), "a partial result halts: ${partial.b.text()}")
    check(partial.confirmed().isEmpty(), "a partial receipt is not done")
    val warn = VoidBench(THREE)
    warn.fake.result = { it.put("outcome", "warning") }
    check(warn.run() == 1 && warn.confirmed().isEmpty(), "a warning halts")

    println("[send errors] a 4xx or 5xx halts, unconfirmed; 429 is waited out a bounded number of times")
    val bad = VoidBench(THREE)
    bad.fake.before = { if (it.headers["X-Data-Type"] == "sale_void") refusal(500, "BOOM") else null }
    check(bad.run() == 1 && bad.fake.voidPosts.size == 1 && "unconfirmed" in bad.b.text(), "a 500 halts after one send")
    bad.fake.before = { null }
    check(bad.run() == 1 && bad.fake.voidPosts.size == 1, "a re-run with the unit still sold does not resend on its own")
    bad.env["M8TRX_VOID_RESEND"] = rc(2)
    check(bad.run() == 0 && bad.sentReceipts() == listOf(rc(2), rc(2), rc(3), rc(1)), "RESEND names it: ${bad.sentReceipts()}")
    check(bad.confirmed().size == 6, "and all confirm")

    val once = VoidBench(THREE)
    var hits = 0
    once.fake.before = { if (it.headers["X-Data-Type"] == "sale_void" && ++hits <= 2) refusal(429, "RATE_LIMITED", 30) else null }
    check(once.run() == 0 && once.confirmed().size == 6, "two 429s then taken")
    val at = once.fake.voidPosts.map { it.at }
    check(Duration.between(at[0], at[1]).seconds == 30L, "Retry-After is honoured")
    val always = VoidBench(THREE)
    always.fake.before = { if (it.headers["X-Data-Type"] == "sale_void") refusal(429, "RATE_LIMITED", 1) else null }
    check(always.run() == 1 && always.fake.voidPosts.size == 1 + Caller.MAX_RETRIES, "retries are bounded")
    always.fake.before = { null }
    check(always.run() == 0 && always.confirmed().size == 6, "a 429 took nothing, so the re-run sends it: ${always.b.text()}")
}

private fun kills() {
    println("[kill] between send and result: the result is read, nothing is sent again")
    val t = VoidBench(THREE)
    t.fake.before = { if (it.route == "results") throw Killed() else null }
    check(runCatching { t.run() }.exceptionOrNull() is Killed, "killed at the first results read")
    check(t.fake.voidPosts.size == 3 && t.confirmed().isEmpty(), "three sent, none booked")
    t.fake.before = { null }
    check(t.run() == 0 && t.confirmed().size == 6 && t.fake.voidPosts.size == 3, "resume confirms without sending: ${t.b.text()}")

    println("[kill] after the post, before the answer was recorded")
    val k = VoidBench(THREE)
    k.fake.after = { if (it.headers["X-Data-Type"] == "sale_void") throw Killed() }
    check(runCatching { k.run() }.exceptionOrNull() is Killed, "killed as the post landed")
    k.fake.after = {}
    check(k.run() == 0 && k.confirmed().size == 6, "resume finds the units in stock: ${k.b.text()}")
    check(k.sentReceipts() == listOf(rc(2), rc(3), rc(1)), "the landed one is not sent again: ${k.sentReceipts()}")

    println("[lost answer] recorded as sent; a torn last ledger line is dropped")
    val l = VoidBench(THREE)
    l.fake.after = { if (l.fake.voidPosts.size == 2 && it.headers["X-Data-Type"] == "sale_void") throw IOException("reset") }
    check(l.run() == 1 && "answer was lost" in l.b.text(), "a lost answer halts")
    l.fake.after = {}
    Files.writeString(l.ledger, "{\"phase\":\"sen", java.nio.file.StandardOpenOption.APPEND)
    check(l.run() == 0 && l.confirmed().size == 6 && l.fake.voidPosts.size == 3, "resume: each receipt sent once: ${l.b.text()}")
}

private fun ageHoldPace() {
    println("[age] older than 89 days or no readable date is reported and not sent")
    val rows = listOf(row(1, rc(1, "20261003")), row(2, rc(2, "20261002")), row(3, "till-receipt-77"), row(4, rc(4)))
    val t = VoidBench(rows)
    check(t.run() == 0 && t.sentReceipts() == listOf(rc(1, "20261003"), rc(4)), "89 days goes, 90 does not: ${t.sentReceipts()}")
    check("sold 2026-10-02, older than 89 days" in t.b.text() && "no readable sale date" in t.b.text(), "both are reported: ${t.b.text()}")

    println("[hold] the stop file is checked between sends")
    val h = VoidBench(THREE)
    Files.writeString(h.b.dir.resolve("HOLD"), "")
    check(h.run() == 6 && h.fake.calls.isEmpty(), "present at the start: exit 6, nothing sent")
    Files.delete(h.b.dir.resolve("HOLD"))
    h.fake.after = { if (it.headers["X-Data-Type"] == "sale_void") Files.writeString(h.b.dir.resolve("HOLD"), "") }
    check(h.run() == 6 && h.fake.voidPosts.size == 1, "appearing after one send stops the next")
    h.fake.after = {}
    Files.delete(h.b.dir.resolve("HOLD"))
    check(h.run() == 0 && h.confirmed().size == 6 && h.fake.voidPosts.size == 3, "resume finishes, each once")

    println("[pace] units a minute, default 60")
    val many = (1..30).map { row(it, rc(it / 10 + 1)) }
    fun gaps(perMin: String?): List<Long> {
        val p = VoidBench(many)
        if (perMin != null) p.env["M8TRX_VOID_UNITS_PER_MIN"] = perMin
        check(p.run() == 0, "paced run exits 0")
        val posts = p.fake.voidPosts
        return posts.zipWithNext { a, b -> Duration.between(a.at, b.at).toMillis() / a.body!!.path("epc_list").size() }
    }
    val dflt = gaps(null)
    check(dflt.isNotEmpty() && dflt.all { it >= 1_000 }, "at most one unit a second by default: $dflt")
    val max = gaps("200")
    check(max.all { it in 300..400 }, "300 ms a unit at 200 a minute: $max")

    println("[lock] a second run of the same site is refused")
    val lk = VoidBench(THREE)
    runLock(lk.ledger.parent).use { check(lk.run() == 3 && lk.fake.calls.isEmpty(), "refused while the lock is held") }
    check(lk.fake.send("GET", "https://fake.test/none", emptyMap(), null) is ConnectResponse.Err, "fake refuses unknown routes")
}

fun main() {
    dryAndSwitches()
    grouping()
    unitStates()
    halts()
    kills()
    ageHoldPace()
    if (!check.finish()) exitProcess(1)
}
