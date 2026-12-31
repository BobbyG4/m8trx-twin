package com.m8trx.twin.storeops

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.m8trx.twin.connect.http.ConnectResponse
import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.UUID
import kotlin.system.exitProcess

/** One return order as the ledger knows it. */
private class ReturnOrder(val ref: String, val epcs: List<String>, val dc: String) {
    var phase = "new"
    var orderId = ""
}

/**
 * `./gradlew dcReturnSend` - sends voided units from one site back to a distribution centre: one `hq_return` order per chunk,
 * create -> pick -> ship on `/inventory/outbound/orders/` (PHONE-NOTE-shipping-out.md). Receiving at the DC is not done here.
 *
 * DRY by default: no network. LIVE with `M8TRX_DCRETURN_LIVE=true` AND `M8TRX_DCRETURN_CONFIRM=<the source site>`. Env:
 * `M8TRX_DCRETURN_SITE` (source), `M8TRX_DCRETURN_DC_SITE_ID` (uuid, no default), one of `M8TRX_DCRETURN_LEDGER` (the void
 * sender's `ledger.jsonl`) or `M8TRX_DCRETURN_EPCS` (one EPC a line), `M8TRX_DCRETURN_UNITS_PER_MIN` (60, max 200),
 * `M8TRX_DCRETURN_CHUNK` (500, max 500), `M8TRX_DCRETURN_OUT` (`out/dc-return`), `M8TRX_DCRETURN_HOLD`,
 * `M8TRX_DCRETURN_CHAIN_DIR`.
 *
 * Ledger `<out>/<site>/ledger.jsonl`, per order: `creating` -> `created` -> `picked` -> `shipped` -> `verified`. The order's
 * `externalOrderId` and each `eventId` are fixed by its units, so sending a step again after a lost answer changes nothing.
 */
class DcReturnSend(env: (String) -> String?, private val clock: RepairClock, private val wire: () -> Wire, private val say: (String) -> Unit) {
    private val env = RepairEnv(env)

    fun run(): Int = try {
        send()
        0
    } catch (e: RepairStop) {
        val word = when (e.exit) {
            1 -> "HALTED"
            3 -> "REFUSING"
            else -> "STOPPED"
        }
        say("$word: ${e.message}")
        e.exit
    }

    private class Settings(
        val site: String,
        val siteId: String,
        val dc: String?,
        val pace: Int,
        val chunk: Int,
        val dir: Path,
        val hold: Path,
        val live: Boolean,
    )

    private fun settings(): Settings {
        val site = env.site("M8TRX_DCRETURN_SITE")
        val siteId = env.siteId("M8TRX_DCRETURN_CHAIN_DIR", site)
        val live = env.live("M8TRX_DCRETURN", site)
        val dc = env.opt("M8TRX_DCRETURN_DC_SITE_ID")?.lowercase()
        if (dc != null && runCatching { UUID.fromString(dc).toString() }.getOrNull() != dc) refuse("M8TRX_DCRETURN_DC_SITE_ID is not a uuid: $dc")
        if (dc == siteId.lowercase()) refuse("M8TRX_DCRETURN_DC_SITE_ID is the source site itself")
        if (live && dc == null) refuse("M8TRX_DCRETURN_DC_SITE_ID is not set: the DC site has no default")
        return Settings(
            site,
            siteId,
            dc,
            env.pace("M8TRX_DCRETURN_UNITS_PER_MIN"),
            env.int("M8TRX_DCRETURN_CHUNK", MAX_LINES, 1..MAX_LINES),
            Path.of(env.opt("M8TRX_DCRETURN_OUT") ?: "out/dc-return").resolve(site),
            Path.of(env.opt("M8TRX_DCRETURN_HOLD") ?: "/opt/m8trx/twin-ops/dcreturn-HOLD"),
            live,
        )
    }

    /** The units to return, upper-cased, distinct, sorted. */
    private fun units(site: String): List<String> {
        val ledger = env.opt("M8TRX_DCRETURN_LEDGER")
        val plain = env.opt("M8TRX_DCRETURN_EPCS")
        if ((ledger == null) == (plain == null)) refuse("set exactly one of M8TRX_DCRETURN_LEDGER and M8TRX_DCRETURN_EPCS")
        val file = Path.of(ledger ?: plain!!)
        if (!Files.exists(file)) refuse("no input file $file")
        val epcs = if (plain != null) {
            val lines = Files.readAllLines(file).map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
            val bad = lines.filter { !it.matches(Regex("[0-9A-Fa-f]+")) }
            if (bad.isNotEmpty()) refuse("$file: ${bad.size} line(s) are not an EPC, first '${bad.first()}'")
            lines
        } else {
            val entries = Journal.open(file, repair = false).entries
            val others = entries.map { it.path("site").asText() }.filter { it != site }.distinct()
            if (others.isNotEmpty()) refuse("$file is the ledger of $others, not of $site")
            val open = entries.associate { it.path("receipt").asText() to it.path("phase").asText() }.count { it.value in OPEN_VOID }
            if (open > 0) say("note: $open receipt(s) in the void ledger are unconfirmed; their units are not included")
            entries.filter { it.path("phase").asText() == "done" }.flatMap { strings(it.path("epcs")) }
        }
        val out = epcs.map { it.uppercase() }.distinct().sorted()
        if (out.isEmpty()) refuse("$file holds no unit to return")
        return out
    }

    private fun orders(journal: Journal): LinkedHashMap<String, ReturnOrder> {
        val out = LinkedHashMap<String, ReturnOrder>()
        for (e in journal.entries) {
            val ref = e.path("ref").asText()
            when (val phase = e.path("phase").asText()) {
                // the platform refused the create and wrote nothing: the units are free to go on a new order
                "refused" -> out.remove(ref)

                "creating" -> out[ref] = ReturnOrder(ref, strings(e.path("epcs")), e.path("dc").asText()).also { it.phase = phase }

                else -> out[ref]?.let {
                    it.phase = phase
                    if (e.has("orderId")) it.orderId = e.path("orderId").asText()
                }
            }
        }
        return out
    }

    private fun send() {
        val s = settings()
        val api = if (s.live) env.required("M8TRX_CONNECT_API_BASE").trimEnd('/') else ""
        val bearer = if (s.live) env.required("M8TRX_TWIN_SERVICE_BEARER") else ""
        val units = units(s.site)
        val lock = if (s.live) runLock(s.dir) else null
        lock.use {
            val journal = Journal.open(s.dir.resolve("ledger.jsonl"), repair = s.live)
            val known = orders(journal).values.toList()
            val otherDc = known.filter { it.phase != "verified" && s.dc != null && it.dc != s.dc }
            if (otherDc.isNotEmpty()) refuse("the ledger has ${otherDc.size} open order(s) to another DC (${otherDc.first().dc})")
            val covered = known.flatMap { it.epcs }.toSet()
            val fresh = units.filter { it !in covered }
            val dc = s.dc ?: "<M8TRX_DCRETURN_DC_SITE_ID not set>"
            val todo = known.filter { it.phase != "verified" } + fresh.chunked(s.chunk).map { ReturnOrder(ref(s.site, it), it, dc) }
            report(s, units.size, known, todo)
            if (!s.live) {
                say("DRY RUN: nothing sent, no network call. Unit states are read only on a live run.")
            } else if (todo.isNotEmpty()) {
                val caller = Caller(wire(), clock, s.hold, say)
                caller.checkHold()
                precheck(caller, api, bearer, todo.filter { it.phase == "new" }.flatMap { it.epcs })
                todo.forEachIndexed { i, o ->
                    drive(s, caller, api, bearer, journal, o)
                    if (i < todo.lastIndex) caller.pause(paceMs(o.epcs.size, s.pace))
                }
                say("done: ${todo.sumOf { it.epcs.size }} unit(s) on ${todo.size} order(s) are in transit to the DC")
            }
            say("Receiving at the DC is not part of this: the units stay in transit until someone receives them there.")
        }
    }

    private fun report(s: Settings, listed: Int, known: List<ReturnOrder>, todo: List<ReturnOrder>) {
        val units = todo.sumOf { it.epcs.size }
        say("dcReturnSend ${s.site} -> DC ${s.dc ?: "(not set)"} ${if (s.live) "LIVE" else "DRY RUN"}")
        say(
            "  listed: $listed unit(s); already shipped and checked: ${known.filter { it.phase == "verified" }.sumOf { it.epcs.size }}; " +
                "to do: $units unit(s) on ${todo.size} order(s), ${minutes(units, s.pace)} min at ${s.pace} units a minute",
        )
        todo.filter { it.phase != "new" }.forEach { say("  resuming ${it.ref} (${it.epcs.size} unit(s)) after '${it.phase}'") }
        todo.firstOrNull()?.let {
            say("  create: ${createBody(s, it)}")
            val id = it.orderId.ifEmpty { "<orderId from create>" }
            say("  pick: ${pickBody(s, it, id)}")
            say("  ship: ${shipBody(s, it, id)}")
        }
    }

    private fun epcLines(body: ObjectNode, epcs: List<String>): ObjectNode {
        val a = body.putArray("lines")
        epcs.forEach { a.addObject().put("epc", it) }
        return body
    }

    private fun createBody(s: Settings, o: ReturnOrder) = epcLines(
        repairJson.createObjectNode()
            .put("siteId", s.siteId)
            .put("externalOrderId", o.ref)
            .put("fulfillmentType", "hq_return")
            .put("destinationSiteId", o.dc)
            .put("allOrNothing", true),
        o.epcs,
    )

    private fun pickBody(s: Settings, o: ReturnOrder, orderId: String) = epcLines(
        repairJson.createObjectNode().put("siteId", s.siteId).put("orderId", orderId).put("eventId", "${o.ref}-pick"),
        o.epcs,
    )

    private fun shipBody(s: Settings, o: ReturnOrder, orderId: String) = repairJson.createObjectNode()
        .put("siteId", s.siteId)
        .put("orderId", orderId)
        .put("eventId", "${o.ref}-ship")
        .put("acceptShort", false)
        .putStrings("epcs", o.epcs)

    private fun precheck(caller: Caller, api: String, bearer: String, epcs: List<String>) {
        if (epcs.isEmpty()) return
        val states = caller.states(api, bearer, epcs)
        val wrong = epcs.filter { states[it] != "in_stock" }
        if (wrong.isNotEmpty()) {
            halt("${wrong.size} unit(s) are not in stock; no order made: " + wrong.take(20).joinToString { "$it=${states[it] ?: "unknown"}" })
        }
    }

    private fun entry(s: Settings, o: ReturnOrder, phase: String): ObjectNode =
        repairJson.createObjectNode().put("phase", phase).put("ref", o.ref).put("site", s.site).put("ts", clock.now().toString())

    private fun drive(s: Settings, caller: Caller, api: String, bearer: String, journal: Journal, o: ReturnOrder) {
        val shippedEarlier = o.phase == "shipped"
        fun post(route: String, body: ObjectNode): ConnectResponse = try {
            caller.call("POST", "$api/inventory/outbound/orders/$route", Caller.bearerHeaders(bearer), jsonBytes(body), retryTryAgain = true)
        } catch (e: IOException) {
            halt("${o.ref} $route: the answer was lost (${e.message}); a re-run sends the same step again, which changes nothing twice")
        }

        fun ok(route: String, r: ConnectResponse): JsonNode {
            if (r is ConnectResponse.Ok) return readBody(r.rawBody)
            caller.checkHold()
            halt("${o.ref} $route refused: ${describe(r)}")
        }
        if (o.phase == "new" || o.phase == "creating") {
            caller.checkHold()
            val firstTry = o.phase == "new"
            if (firstTry) journal.append(entry(s, o, "creating").put("dc", o.dc).putStrings("epcs", o.epcs))
            val r = post("create", createBody(s, o))
            if (r is ConnectResponse.Err && nothingWritten(r, firstTry)) journal.append(entry(s, o, "refused"))
            val a = ok("create", r)
            val order = a.path("order")
            o.orderId = order.path("orderId").asText("")
            if (o.orderId.isEmpty()) halt("${o.ref} create: no orderId in ${a.toString().take(300)}")
            if (order.path("state").asText() in DEAD_ORDER) halt("${o.ref}: the order is ${order.path("state").asText()} on the platform")
            val short = a.path("availability").filter { it.path("notReserved").asInt(0) > 0 }
            if (a.path("created").asBoolean() && short.isNotEmpty()) halt("${o.ref} create: ${short.size} line(s) not held")
            journal.append(entry(s, o, "created").put("orderId", o.orderId))
            o.phase = "created"
        }
        if (o.phase == "created") {
            caller.checkHold()
            val a = ok("pick", post("pick", pickBody(s, o, o.orderId)))
            perLine(o, "pick", a)
            val answered = a.path("lines").map { it.path("epc").asText().uppercase() }.toSet()
            val absent = o.epcs.filter { it !in answered }
            if (absent.isNotEmpty()) halt("${o.ref} pick: no result for ${absent.size} unit(s), first ${absent.first()}")
            journal.append(entry(s, o, "picked"))
            o.phase = "picked"
        }
        if (o.phase == "picked") {
            caller.checkHold()
            val a = ok("ship", post("ship", shipBody(s, o, o.orderId)))
            perLine(o, "ship", a)
            // a ship sent again answers the order as it stands, so the order's state is what counts
            val state = a.path("order").path("state").asText()
            if (state != "left") halt("${o.ref} ship: the order is '$state', not 'left'")
            journal.append(entry(s, o, "shipped").put("shipmentId", a.path("order").path("shipment").path("shipmentId").asText("")))
            o.phase = "shipped"
        }
        val states = caller.states(api, bearer, o.epcs)
        val wrong = o.epcs.filter { states[it] != "in_transit" }
        if (wrong.isNotEmpty()) {
            val what = "${o.ref}: shipped, but ${wrong.size} unit(s) do not read in_transit: " +
                wrong.take(20).joinToString { "$it=${states[it] ?: "unknown"}" }
            // the run that shipped halts for a look; a later one goes on, since the DC may have received them meanwhile
            if (!shippedEarlier) halt(what)
            say("note: $what")
        }
        journal.append(entry(s, o, "verified"))
        say("${o.ref}: ${o.epcs.size} unit(s) shipped, in transit")
    }

    /**
     * On a first try a 4xx or TRY_AGAIN wrote nothing. On a resend the order may exist, so only an answer about the request itself
     * releases the units: an existing order is answered as it is. A released chunk keeps its id while its units stay the same.
     */
    private fun nothingWritten(r: ConnectResponse.Err, firstTry: Boolean): Boolean {
        val code = r.error.code.orEmpty()
        return code in CREATE_REFUSALS || r.status == 400 || (firstTry && (r.status in 400..499 || code == "TRY_AGAIN"))
    }

    private fun perLine(o: ReturnOrder, route: String, answer: JsonNode) {
        val bad = answer.path("lines").filter { it.path("status").asText() !in APPLIED }
        if (bad.isNotEmpty()) {
            val first = bad.take(10).joinToString { "${it.path("epc").asText()} ${it.path("status").asText()} ${it.path("reason").asText("")}" }
            halt("${o.ref} $route: ${bad.size} line(s) not applied: $first")
        }
    }

    companion object {
        const val MAX_LINES = 500
        private val APPLIED = setOf("applied", "duplicate")
        private val DEAD_ORDER = setOf("canceled", "expired")
        private val OPEN_VOID = setOf("sending", "accepted")
        private val CREATE_REFUSALS =
            setOf("SITE_HOLDS_NO_INVENTORY", "DESTINATION_HOLDS_NO_INVENTORY", "DESTINATION_NOT_A_WAREHOUSE", "SITE_NOT_FOUND", "UNAVAILABLE")

        fun ref(site: String, epcs: List<String>): String {
            val hash = MessageDigest.getInstance("SHA-256").digest(epcs.sorted().joinToString(",").toByteArray())
            return "twin-dcreturn-$site-" + hash.take(8).joinToString("") { "%02x".format(it) }
        }
    }
}

fun main() {
    val log = LoggerFactory.getLogger("com.m8trx.twin.storeops.DcReturnSend")
    exitProcess(DcReturnSend(System::getenv, SystemRepairClock, ::liveRepairWire) { log.info("{}", it) }.run())
}
