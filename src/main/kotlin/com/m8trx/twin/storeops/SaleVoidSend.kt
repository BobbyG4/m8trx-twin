package com.m8trx.twin.storeops

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.m8trx.twin.connect.http.ConnectResponse
import org.slf4j.LoggerFactory
import java.io.IOException
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import kotlin.system.exitProcess

/** One listed unit: `site,epc,receipt,usd,group`. [receipt] carries no `#n` suffix. */
data class VoidRow(val site: String, val epc: String, val receipt: String, val usd: Double, val group: String)

data class VoidReceipt(val id: String, val rows: List<VoidRow>) {
    val epcs: List<String> get() = rows.map { it.epc }
}

object SaleVoidList {
    val GROUPS = setOf("main", "early")

    /** The CSV has no header. Any line that does not read refuses the whole list. */
    fun parse(lines: List<String>): List<VoidRow> {
        val bad = ArrayList<Int>()
        val rows = lines.mapIndexedNotNull { i, line ->
            if (line.isBlank()) return@mapIndexedNotNull null
            val f = line.split(",").map { it.trim() }
            val usd = f.getOrNull(3)?.toDoubleOrNull()
            val receipt = f.getOrNull(2)?.replace(Regex("#\\d+$"), "").orEmpty()
            if (f.size != 5 || f[0].isEmpty() || f[1].isEmpty() || receipt.isEmpty() || usd == null || f[4] !in GROUPS) {
                bad += i + 1
                null
            } else {
                VoidRow(f[0], f[1].uppercase(), receipt, usd, f[4])
            }
        }
        if (bad.isNotEmpty()) refuse("${bad.size} line(s) of the list do not read as site,epc,receipt,usd,main|early: lines ${bad.take(10)}")
        return rows
    }

    /** One entry per receipt of [site] and [group], fewest units first, then receipt id. A unit listed twice on a receipt counts once. */
    fun receipts(rows: List<VoidRow>, site: String, group: String): List<VoidReceipt> = rows
        .filter { it.site == site && it.group == group }
        .groupBy { it.receipt }
        .map { (id, r) -> VoidReceipt(id, r.distinctBy { it.epc }) }
        .sortedWith(compareBy({ it.rows.size }, { it.id }))

    /** The sale's date: the first `yyyymmdd` in the receipt id, or null. */
    fun saleDate(receipt: String): LocalDate? {
        val m = Regex("(?<!\\d)20\\d{6}(?!\\d)").find(receipt) ?: return null
        return try {
            LocalDate.parse(m.value, DateTimeFormatter.BASIC_ISO_DATE)
        } catch (e: DateTimeParseException) {
            null
        }
    }
}

/** Where one receipt stands in the ledger (its last line). */
private data class Standing(
    val phase: String,
    val sent: List<String>,
    val already: List<String>,
    val skipped: List<String>,
    val done: List<String>,
    val key: String?,
    /** False on a `done` line of a receipt whose units were already in stock: nothing went out, so its void id is unused. */
    val posted: Boolean,
)

private data class Posted(val receipt: String, val sent: List<String>, val already: List<String>, val skipped: List<String>, val key: String)

/**
 * `./gradlew saleVoidSend` - voids listed units of old substitute sales, one `sale_void` per receipt, through the Connect webhook.
 *
 * DRY by default: no network. LIVE with `M8TRX_VOID_LIVE=true` AND `M8TRX_VOID_CONFIRM=<the site>`. Env: `M8TRX_VOID_LIST`,
 * `M8TRX_VOID_SITE`, `M8TRX_VOID_GROUP` (main), `M8TRX_VOID_MAX_RECEIPTS`, `M8TRX_VOID_UNITS_PER_MIN` (60, max 200),
 * `M8TRX_VOID_BATCH` (10 receipts per state read, max 40), `M8TRX_VOID_OUT` (`out/sale-void`), `M8TRX_VOID_HOLD`,
 * `M8TRX_VOID_RESEND` / `M8TRX_VOID_SKIP` (receipt ids, csv), `M8TRX_VOID_CHAIN_DIR`.
 *
 * Ledger `<out>/<site>/ledger.jsonl`, per receipt: `sending` (before the post) -> `accepted` (eventKey) -> `done` (confirmed on
 * the results route). `refused` = a 429 that never cleared, so nothing was taken. A receipt left at `accepted` is re-read by key;
 * one left at `sending` (no answer) is done if its units read in stock, else it halts until named in `M8TRX_VOID_RESEND`.
 */
class SaleVoidSend(env: (String) -> String?, private val clock: RepairClock, private val wire: () -> Wire, private val say: (String) -> Unit) {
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
        val group: String,
        val max: Int,
        val pace: Int,
        val batch: Int,
        val dir: Path,
        val hold: Path,
        val live: Boolean,
        val resend: Set<String>,
        val skip: Set<String>,
    )

    private class Keys(val apiBase: String, val bearer: String, val webhook: String, val key: String)

    private fun csvSet(key: String) = env.opt(key)?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet().orEmpty()

    private fun settings(): Settings {
        val site = env.site("M8TRX_VOID_SITE")
        val group = env.opt("M8TRX_VOID_GROUP") ?: "main"
        if (group !in SaleVoidList.GROUPS) refuse("M8TRX_VOID_GROUP must be main or early, got '$group'")
        return Settings(
            site,
            env.siteId("M8TRX_VOID_CHAIN_DIR", site),
            group,
            env.int("M8TRX_VOID_MAX_RECEIPTS", Int.MAX_VALUE, 1..Int.MAX_VALUE),
            env.pace("M8TRX_VOID_UNITS_PER_MIN"),
            env.int("M8TRX_VOID_BATCH", 10, 1..ResultsRoute.MAX_KEYS),
            Path.of(env.opt("M8TRX_VOID_OUT") ?: "out/sale-void").resolve(site),
            Path.of(env.opt("M8TRX_VOID_HOLD") ?: "/opt/m8trx/twin-ops/void-HOLD"),
            env.live("M8TRX_VOID", site),
            csvSet("M8TRX_VOID_RESEND"),
            csvSet("M8TRX_VOID_SKIP"),
        )
    }

    private fun keys(): Keys {
        val webhookBase = env.required("M8TRX_CONNECT_WEBHOOK_BASE")
        return Keys(
            env.required("M8TRX_CONNECT_API_BASE").trimEnd('/'),
            env.required("M8TRX_TWIN_SERVICE_BEARER"),
            "${webhookBase.trimEnd('/')}/${env.required("M8TRX_TENANT_ID")}/${env.required("M8TRX_CONNECT_INTEGRATION_SLUG")}",
            env.required("M8TRX_TWIN_WEBHOOK_KEY"),
        )
    }

    private fun body(receipt: String, epcs: List<String>, siteId: String): ObjectNode {
        // an empty or missing epc_list voids the whole receipt
        check(epcs.isNotEmpty()) { "a void without units is never built" }
        return repairJson.createObjectNode()
            .put("external_sale_id", receipt)
            .putStrings("epc_list", epcs)
            .put("site_id", siteId)
            .put("occurred_at", clock.now().truncatedTo(ChronoUnit.SECONDS).toString())
            .put("external_void_id", "twin-void-$receipt")
    }

    private fun standings(journal: Journal): LinkedHashMap<String, Standing> {
        val out = LinkedHashMap<String, Standing>()
        for (e in journal.entries) {
            val id = e.path("receipt").asText()
            val before = out[id]
            val phase = e.path("phase").asText()
            fun list(f: String, old: List<String>?) = if (e.has(f)) strings(e.path(f)) else old.orEmpty()
            out[id] = Standing(
                phase,
                list("sent", before?.sent),
                list("already", before?.already),
                list("skipped", before?.skipped),
                list("epcs", before?.done),
                e.path("eventKey").asText("").ifEmpty { before?.key },
                e.path("posted").asBoolean(true),
            )
        }
        return out
    }

    private fun send() {
        val s = settings()
        val keys = if (s.live) keys() else null
        val listFile = Path.of(env.required("M8TRX_VOID_LIST"))
        if (!Files.exists(listFile)) refuse("no list file $listFile")
        val receipts = SaleVoidList.receipts(SaleVoidList.parse(Files.readAllLines(listFile)), s.site, s.group)
        if (receipts.isEmpty()) refuse("the list holds nothing for ${s.site}, group ${s.group}")
        val lock = if (s.live) runLock(s.dir) else null
        lock.use {
            val journal = Journal.open(s.dir.resolve("ledger.jsonl"), repair = s.live)
            val standing = standings(journal)
            val plan = plan(s, receipts, standing)
            report(s, plan, standing)
            if (keys == null) {
                say("DRY RUN: nothing sent, no network call. Unit states are read only on a live run.")
                return
            }
            val caller = Caller(wire(), clock, s.hold, say)
            caller.checkHold()
            resolve(s, keys, caller, journal, standing)
            // resolving may have settled receipts that were planned for a resend; one already `done` before (nothing posted) stays planned
            val after = standings(journal)
            sendAll(s, keys, caller, journal, plan.fresh.filter { after[it.id]?.phase != "done" || standing[it.id]?.phase == "done" })
        }
    }

    private class Plan(val fresh: List<VoidReceipt>, val done: Int, val later: Int, val left: List<Pair<VoidReceipt, String>>)

    private fun plan(s: Settings, receipts: List<VoidReceipt>, standing: Map<String, Standing>): Plan {
        val today = LocalDate.ofInstant(clock.now(), ZoneOffset.UTC)
        val fresh = ArrayList<VoidReceipt>()
        val left = ArrayList<Pair<VoidReceipt, String>>()
        var done = 0
        for (r in receipts) {
            val st = standing[r.id]
            val date = SaleVoidList.saleDate(r.id)
            when {
                st?.phase == "done" && (r.epcs - st.done.toSet() - st.skipped.toSet()).isEmpty() -> done++

                st?.phase == "done" && st.posted -> {
                    // the platform keeps one void per id: a second one with other units would be taken as a resend and write nothing
                    left += r to "already voided with other units; this list names more"
                }

                r.id in s.skip -> left += r to "named in M8TRX_VOID_SKIP"

                st?.phase == "accepted" -> left += r to "sent, not yet confirmed: its result is read first"

                st?.phase == "sending" && r.id !in s.resend -> left += r to "sent, no answer: its unit states are read first"

                date == null -> left += r to "no readable sale date in the receipt id"

                ChronoUnit.DAYS.between(date, today) > MAX_AGE_DAYS -> left += r to "sold $date, older than $MAX_AGE_DAYS days"

                else -> fresh += r
            }
        }
        return Plan(fresh.take(s.max), done, (fresh.size - s.max).coerceAtLeast(0), left)
    }

    private fun report(s: Settings, p: Plan, standing: Map<String, Standing>) {
        val units = p.fresh.sumOf { it.rows.size }
        val usd = p.fresh.sumOf { r -> r.rows.sumOf { it.usd } }
        say("saleVoidSend ${s.site} group ${s.group} ${if (s.live) "LIVE" else "DRY RUN"}")
        say(
            "  to send: ${p.fresh.size} receipt(s), $units unit(s), \$${"%,.2f".format(java.util.Locale.US, usd)}, " +
                "${minutes(units, s.pace)} min at ${s.pace} units a minute",
        )
        say("  already confirmed: ${p.done}; over the receipt limit: ${p.later}; left out: ${p.left.size}")
        p.left.forEach { (r, why) -> say("  left out ${r.id} (${r.rows.size} unit(s)): $why") }
        val never = standing.values.filter { it.phase == "done" }.sumOf { it.skipped.size }
        if (never > 0) say("  not sent in earlier runs because of their state: $never unit(s)")
        val open = standing.filter { it.value.phase == "sending" || it.value.phase == "accepted" }
        if (open.isNotEmpty()) say("  unconfirmed in the ledger: ${open.size} (${open.keys.take(5).joinToString()})")
        p.fresh.take(3).forEach { say("  body: ${body(it.id, it.epcs, s.siteId)}") }
    }

    private fun done(s: Settings, journal: Journal, id: String, restored: List<String>, already: List<String>, skipped: List<String>) {
        journal.append(
            entry(s, id, "done")
                .putStrings("epcs", (already + restored).distinct())
                .putStrings("skipped", skipped),
        )
    }

    private fun entry(s: Settings, id: String, phase: String): ObjectNode = repairJson.createObjectNode()
        .put("phase", phase)
        .put("receipt", id)
        .put("site", s.site)
        .put("ts", clock.now().toString())

    /** Settles what earlier runs left open before anything new goes out. */
    private fun resolve(s: Settings, keys: Keys, caller: Caller, journal: Journal, standing: Map<String, Standing>) {
        val open = standing.filter { it.key !in s.skip }
        val silent = open.filter { it.value.phase == "sending" }
        if (silent.isNotEmpty()) {
            val states = caller.states(keys.apiBase, keys.bearer, silent.values.flatMap { it.sent })
            val stuck = ArrayList<String>()
            for ((id, st) in silent) {
                if (st.sent.all { states[it] == "in_stock" }) {
                    say("$id: no answer was recorded, and its units read in stock: confirmed")
                    done(s, journal, id, st.sent, st.already, st.skipped)
                } else if (id !in s.resend) {
                    stuck += id
                }
            }
            if (stuck.isNotEmpty()) {
                halt(
                    "${stuck.size} receipt(s) were sent with no answer and their units are not all in stock: ${stuck.joinToString()}. " +
                        "Check them; then M8TRX_VOID_RESEND=<ids> sends again under the same void id, or M8TRX_VOID_SKIP=<ids> leaves them.",
                )
            }
        }
        val accepted = open.filter { it.value.phase == "accepted" }
            .map { (id, st) -> Posted(id, st.sent, st.already, st.skipped, st.key ?: halt("$id: the ledger holds no eventKey")) }
        accepted.chunked(ResultsRoute.MAX_KEYS).forEach { confirm(s, keys, caller, journal, it) }
    }

    private fun sendAll(s: Settings, keys: Keys, caller: Caller, journal: Journal, fresh: List<VoidReceipt>) {
        var restored = 0
        var already = 0
        val skipped = ArrayList<String>()
        var nextAt = clock.now()
        for (batch in fresh.chunked(s.batch)) {
            caller.checkHold()
            val states = caller.states(keys.apiBase, keys.bearer, batch.flatMap { it.epcs })
            val posted = ArrayList<Posted>()
            for (r in batch) {
                val send = r.epcs.filter { states[it] == "sold" }
                val inStock = r.epcs.filter { states[it] == "in_stock" }
                val other = r.epcs - send.toSet() - inStock.toSet()
                other.forEach {
                    skipped += it
                    say("skipped ${r.id} $it: state ${states[it] ?: "not in the answer"}, not sent")
                }
                already += inStock.size
                if (send.isEmpty()) {
                    // nothing goes out; a unit with no readable state leaves the receipt open for a later run
                    if (inStock.isNotEmpty()) {
                        journal.append(entry(s, r.id, "done").put("posted", false).putStrings("epcs", inStock).putStrings("skipped", emptyList()))
                    }
                    continue
                }
                caller.pause(java.time.Duration.between(clock.now(), nextAt).toMillis())
                caller.checkHold()
                val key = post(s, keys, caller, journal, r.id, send, inStock, other)
                nextAt = clock.now().plusMillis(paceMs(send.size, s.pace))
                posted += Posted(r.id, send, inStock, other, key)
                restored += send.size
            }
            confirm(s, keys, caller, journal, posted)
        }
        say("done: $restored unit(s) voided and confirmed, $already already in stock (not sent), ${skipped.size} skipped")
    }

    private fun post(
        s: Settings,
        keys: Keys,
        caller: Caller,
        journal: Journal,
        id: String,
        send: List<String>,
        already: List<String>,
        skipped: List<String>,
    ): String {
        val body = body(id, send, s.siteId)
        journal.append(entry(s, id, "sending").putStrings("sent", send).putStrings("already", already).putStrings("skipped", skipped))
        val headers = mapOf("X-Data-Type" to "sale_void", "X-API-Key" to keys.key, "Content-Type" to "application/json")
        val r = try {
            caller.call("POST", keys.webhook, headers, jsonBytes(body))
        } catch (e: IOException) {
            halt("$id: the answer was lost (${e.message}); recorded as sent, unconfirmed")
        }
        if (r.status == 429) {
            journal.append(entry(s, id, "refused"))
            caller.checkHold()
            halt("$id: still 429 after ${Caller.MAX_RETRIES} retries; not taken, a re-run sends it")
        }
        if (r !is ConnectResponse.Ok) halt("$id: ${describe(r)}; recorded as sent, unconfirmed")
        val answer = readBody(r.rawBody)
        val key = answer.path("eventKey").asText("")
        if (!answer.path("accepted").asBoolean(false) || key.isEmpty()) {
            halt("$id: the answer does not say accepted with an eventKey (${r.rawBody.take(200)}); recorded as sent, unconfirmed")
        }
        journal.append(entry(s, id, "accepted").put("eventKey", key))
        return key
    }

    /** Accepted is not applied: reads the results until every receipt is final; anything not fully restored halts. */
    private fun confirm(s: Settings, keys: Keys, caller: Caller, journal: Journal, posted: List<Posted>) {
        val open = LinkedHashMap(posted.associateBy { it.key })
        val problems = ArrayList<String>()
        val deadline = clock.now().plusSeconds(RESULT_WAIT_S)
        while (open.isNotEmpty()) {
            caller.checkHold()
            val query = open.keys.joinToString("&") { "idempotency_key=" + URLEncoder.encode(it, Charsets.UTF_8) }
            val r = try {
                caller.call("GET", "${keys.webhook}/results?$query", mapOf("X-API-Key" to keys.key), null)
            } catch (e: IOException) {
                halt("the results read was lost (${e.message}); ${open.size} receipt(s) stay unconfirmed")
            }
            if (r !is ConnectResponse.Ok) {
                caller.checkHold()
                halt("results: ${describe(r)}; ${open.size} receipt(s) stay unconfirmed")
            }
            for (e in readBody(r.rawBody).path("results")) {
                val p = open[e.path("idempotency_key").asText()] ?: continue
                val outcome = e.path("outcome").asText("")
                if (outcome in NOT_FINAL) continue
                open.remove(p.key)
                val why = problem(e, p.sent)
                if (why == null) {
                    done(s, journal, p.receipt, p.sent, p.already, p.skipped)
                    notInStock(e, p)
                } else {
                    problems += "${p.receipt}: $why"
                }
            }
            if (open.isEmpty() || !clock.now().isBefore(deadline)) break
            caller.pause(POLL_MS)
        }
        open.values.forEach { problems += "${it.receipt}: still pending after $RESULT_WAIT_S s" }
        if (problems.isNotEmpty()) halt("not confirmed: ${problems.joinToString("; ")}. These stay unconfirmed in the ledger.")
    }

    private fun problem(e: JsonNode, sent: List<String>): String? {
        val outcome = e.path("outcome").asText("")
        val error = e.path("error")
        val units = e.path("result").path("units").associate { it.path("epc").asText().uppercase() to it.path("outcome").asText() }
        val unrestored = sent.filter { units[it] !in APPLIED }
        return when {
            !error.isNull && !error.isMissingNode -> "outcome $outcome, error ${error.asText()}"
            outcome != "processed" -> "outcome $outcome" + unrestored.joinToString("") { " $it=${units[it] ?: "not listed"}" }
            unrestored.isNotEmpty() -> "not restored:" + unrestored.joinToString("") { " $it=${units[it] ?: "not listed"}" }
            else -> null
        }
    }

    /** A void puts a unit back as it was before the sale, which can be `missing`: the return to the DC would refuse it. */
    private fun notInStock(e: JsonNode, p: Posted) {
        e.path("result").path("units").forEach {
            val state = it.path("state").asText("")
            if (state.isNotEmpty() && state != "in_stock") say("note: ${p.receipt} ${it.path("epc").asText()} is back as '$state', not in stock")
        }
    }

    companion object {
        /** The platform looks 90 days back from the sale. */
        const val MAX_AGE_DAYS = 89L
        const val RESULT_WAIT_S = 180L
        const val POLL_MS = 3_000L
        private val NOT_FINAL = setOf("", "pending", "not_found")
        private val APPLIED = setOf("restored", "already_voided")
    }
}

fun main() {
    val log = LoggerFactory.getLogger("com.m8trx.twin.storeops.SaleVoidSend")
    exitProcess(SaleVoidSend(System::getenv, SystemRepairClock, ::liveRepairWire) { log.info("{}", it) }.run())
}
