package com.m8trx.twin.storeops

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.m8trx.twin.connect.http.ConnectError
import com.m8trx.twin.connect.http.ConnectResponse
import java.net.URI
import java.net.URLDecoder
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

/* The fake platform, clock and bench of the two repair senders' self-tests. No network. */

internal class FakeClock(start: String = "2026-12-31T03:00:00Z") : RepairClock {
    var at: Instant = Instant.parse(start)
    var onSleep: () -> Unit = {}

    override fun now(): Instant = at

    override fun sleep(ms: Long) {
        at = at.plusMillis(ms)
        onSleep()
    }
}

/** The process dies here: nothing in the sender catches it. */
internal class Killed : Error()

internal data class Call(val at: Instant, val method: String, val url: String, val headers: Map<String, String>, val body: JsonNode?) {
    val route: String get() = URI.create(url).path.substringAfterLast('/')
}

/** Holds unit states and answers the routes both senders use. [before] replaces an answer; [after] runs once the effect is in. */
internal class FakePlatform(private val clock: FakeClock) : Wire {
    val states = HashMap<String, String>()
    val calls = ArrayList<Call>()
    var before: (Call) -> ConnectResponse? = { null }
    var after: (Call) -> Unit = {}

    /** Per event key, how many results reads answer pending first. */
    var pendingReads = 0

    /** Edits a results entry before it goes out. */
    var result: (ObjectNode) -> Unit = {}
    private val voids = LinkedHashMap<String, ObjectNode>()
    private val voidIds = HashSet<String>()
    private val reads = HashMap<String, Int>()
    private val orders = LinkedHashMap<String, Pair<String, List<String>>>()
    private val shipped = HashSet<String>()

    fun posts(route: String) = calls.filter { it.method == "POST" && it.route == route }

    val voidPosts: List<Call> get() = calls.filter { it.headers["X-Data-Type"] == "sale_void" }
    val ordersMade: Int get() = orders.size

    private fun ok(n: JsonNode) = ConnectResponse.Ok(200, n.toString())

    override fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): ConnectResponse {
        val call = Call(clock.at, method, url, headers, body?.let { repairJson.readTree(it) })
        calls += call
        before(call)?.let { return it }
        val answer = handle(call)
        after(call)
        return answer
    }

    private fun handle(c: Call): ConnectResponse = when {
        c.route == "details" -> ok(
            repairJson.createArrayNode().also { a ->
                strings(c.body!!.path("epcs")).forEach { epc -> a.addObject().put("epc", epc).put("state", states[epc]) }
            },
        )

        c.route == "results" -> results(c)

        c.headers["X-Data-Type"] == "sale_void" -> void(c.body!!)

        c.route == "create" -> {
            val ref = c.body!!.path("externalOrderId").asText()
            val created = ref !in orders
            if (created) orders[ref] = "id-$ref" to c.body.path("lines").map { it.path("epc").asText() }
            ok(order(orders.getValue(ref).first, if (ref in shipped) "left" else "to_pick").put("created", created))
        }

        c.route == "pick" -> ok(
            perLine(
                c.body!!,
                strings(
                    c.body.path("lines").let { l ->
                        repairJson.createArrayNode().also { a -> l.forEach { a.add(it.path("epc")) } }
                    },
                ),
                "picking",
            ),
        )

        c.route == "ship" -> {
            val epcs = strings(c.body!!.path("epcs"))
            epcs.forEach { states[it] = "in_transit" }
            val ref = orders.entries.first { it.value.first == c.body.path("orderId").asText() }.key
            val again = !shipped.add(ref)
            ok(perLine(c.body, if (again) emptyList() else epcs, "left"))
        }

        else -> ConnectResponse.Err(ConnectError(404, null, "no such route ${c.url}", "", null))
    }

    private fun order(id: String, state: String): ObjectNode {
        val n = repairJson.createObjectNode()
        n.putObject("order").put("orderId", id).put("state", state).putObject("shipment").put("shipmentId", "sh-$id")
        return n
    }

    private fun perLine(body: JsonNode, epcs: List<String>, state: String): ObjectNode {
        val n = order(body.path("orderId").asText(), state)
        val a = n.putArray("lines")
        epcs.forEach { a.addObject().put("epc", it).put("status", "applied") }
        return n
    }

    private fun void(body: JsonNode): ConnectResponse {
        val key = "key-" + voids.size
        val first = voidIds.add(body.path("external_void_id").asText())
        val e = repairJson.createObjectNode().put("idempotency_key", key).put("outcome", "processed").putNull("error")
        val units = e.putObject("result").put("type", "sale_void").putArray("units")
        strings(body.path("epc_list")).forEach {
            units.addObject().put("epc", it).put("state", "in_stock").put("outcome", if (first) "restored" else "already_voided")
            states[it] = "in_stock"
        }
        voids[key] = e
        return ok(repairJson.createObjectNode().put("accepted", true).put("eventKey", key))
    }

    private fun results(c: Call): ConnectResponse {
        val keys = URI.create(c.url).rawQuery.split("&").map { URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8) }
        val n = repairJson.createObjectNode()
        val a = n.putArray("results")
        keys.forEach { key ->
            val seen = reads.merge(key, 1, Int::plus)!!
            val e = voids[key]
            when {
                e == null -> a.addObject().put("idempotency_key", key).put("outcome", "not_found")
                seen <= pendingReads -> a.addObject().put("idempotency_key", key).put("outcome", "pending")
                else -> a.add(e.deepCopy().also(result))
            }
        }
        return ok(n)
    }
}

internal fun refusal(status: Int, code: String, retryAfter: Long? = null) =
    ConnectResponse.Err(ConnectError(status, code, "$code from the fake", "", retryAfter))

/** A temp folder, a fake platform and the environment of one sender. */
internal class Bench(prefix: String) {
    val dir: Path = Files.createTempDirectory(prefix)
    val clock = FakeClock()
    val fake = FakePlatform(clock)
    val env = HashMap<String, String>()
    val said = ArrayList<String>()
    var wires = 0

    val wire: () -> Wire = {
        wires++
        fake
    }

    fun text(): String = said.joinToString("\n")

    init {
        Files.writeString(dir.resolve("site_ids.csv"), "store_code,site_id\ndec-x,$SITE_ID\n")
        env["M8TRX_CONNECT_API_BASE"] = "https://fake.test/server/api/v2"
        env["M8TRX_CONNECT_WEBHOOK_BASE"] = "https://fake.test/server/v1/webhook"
        env["M8TRX_TENANT_ID"] = "tenant"
        env["M8TRX_CONNECT_INTEGRATION_SLUG"] = "slug"
        env["M8TRX_TWIN_WEBHOOK_KEY"] = "secret-webhook-key"
        env["M8TRX_TWIN_SERVICE_BEARER"] = "secret-bearer"
    }

    companion object {
        const val SITE_ID = "11111111-1111-1111-1111-111111111111"
        const val DC_ID = "22222222-2222-2222-2222-222222222222"
    }
}

internal class Checks(private val name: String) {
    private var passed = 0
    private var failed = 0

    operator fun invoke(ok: Boolean, what: String) {
        if (ok) {
            passed++
        } else {
            failed++
            println("  FAIL: $what")
        }
    }

    /** Prints the count; true when nothing failed. */
    fun finish(): Boolean {
        println("$name: $passed passed, $failed failed")
        return failed == 0
    }
}
