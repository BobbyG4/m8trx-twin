package com.m8trx.twin.storeops

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.m8trx.twin.connect.DatedStream
import com.m8trx.twin.connect.http.ConnectHttp
import com.m8trx.twin.connect.http.ConnectResponse
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Duration
import java.time.Instant

/*
 * What the two sales-history repair senders (`saleVoidSend`, `dcReturnSend`) share: the transport and clock seams the self-tests
 * replace, the append-only journal, the run lock, the HOLD file, the bounded retry and the two-switch gate.
 * Exit codes: 0 done, 1 halted, 3 refused, 6 HOLD.
 */

/** One HTTP exchange. A lost answer is an [IOException]. The live one is [liveRepairWire]; the self-tests give a fake. */
fun interface Wire {
    fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): ConnectResponse
}

/** Built only on a live run. */
fun liveRepairWire(): Wire {
    LiveClients.constructed++
    val http = ConnectHttp(requestTimeout = Duration.ofSeconds(90))
    return Wire { method, url, headers, body -> http.send(method, url, headers, body) }
}

interface RepairClock {
    fun now(): Instant

    fun sleep(ms: Long)
}

object SystemRepairClock : RepairClock {
    override fun now(): Instant = Instant.now()

    override fun sleep(ms: Long) = Thread.sleep(ms)
}

/** Ends a run with [exit]. */
class RepairStop(val exit: Int, message: String) : RuntimeException(message)

internal fun halt(message: String): Nothing = throw RepairStop(1, message)

internal fun refuse(message: String): Nothing = throw RepairStop(3, message)

internal val repairJson = ObjectMapper()

internal fun jsonBytes(n: JsonNode): ByteArray = repairJson.writeValueAsBytes(n)

internal fun strings(n: JsonNode): List<String> = n.map { it.asText() }

internal fun ObjectNode.putStrings(field: String, values: Collection<String>): ObjectNode {
    val a = putArray(field)
    values.forEach { a.add(it) }
    return this
}

internal fun readBody(raw: String): JsonNode = try {
    repairJson.readTree(raw) ?: repairJson.nullNode()
} catch (e: IOException) {
    halt("the answer is not JSON: ${raw.take(200)}")
}

internal fun describe(r: ConnectResponse): String = when (r) {
    is ConnectResponse.Ok -> "${r.status} ${r.rawBody.take(300)}"
    is ConnectResponse.Err -> "${r.status} ${r.error.code ?: ""} ${r.error.message ?: r.rawBody.take(300)}"
}

/** Environment reading and the refusals both senders share. */
internal class RepairEnv(private val get: (String) -> String?) {
    fun opt(key: String): String? = get(key)?.trim()?.takeIf { it.isNotEmpty() }

    fun required(key: String): String = opt(key) ?: refuse("$key is not set")

    fun int(key: String, default: Int, range: IntRange): Int {
        val raw = opt(key) ?: return default
        val v = raw.toIntOrNull()
        if (v == null || v !in range) refuse("$key must be a whole number from ${range.first} to ${range.last}, got '$raw'")
        return v
    }

    /** Units a minute: default 60, never above 200. */
    fun pace(key: String): Int = int(key, DEFAULT_PACE, 1..MAX_PACE)

    /** `<prefix>_LIVE=true` asks to send; `<prefix>_CONFIRM` must then equal the site. Without the first the run is dry. */
    fun live(prefix: String, site: String): Boolean {
        if (opt("${prefix}_LIVE") != "true") return false
        val confirm = opt("${prefix}_CONFIRM")
        if (confirm != site) refuse("a live run needs the second switch ${prefix}_CONFIRM=$site (got '${confirm ?: ""}')")
        return true
    }

    fun site(key: String): String {
        val s = required(key)
        if (s.contains(',')) refuse("$key names exactly one site per run, got '$s'")
        return s
    }

    fun siteId(chainKey: String, slug: String): String {
        val file = Path.of(opt(chainKey) ?: "reference/data/chain").resolve("site_ids.csv")
        return DatedStream.readSiteIds(file)[slug] ?: refuse("no site id for '$slug' in $file")
    }

    companion object {
        const val DEFAULT_PACE = 60
        const val MAX_PACE = 200
    }
}

/**
 * Append-only JSON lines, forced to disk before the call it announces goes out. A last line cut off by a kill is dropped
 * (and cut from the file when [repair] is set, which only a run holding the lock does); any other unreadable line refuses the run.
 */
internal class Journal private constructor(private val file: Path, val entries: MutableList<JsonNode>) {
    fun append(entry: ObjectNode) {
        file.toAbsolutePath().parent?.let { Files.createDirectories(it) }
        FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND).use { c ->
            val buf = ByteBuffer.wrap(jsonBytes(entry) + '\n'.code.toByte())
            while (buf.hasRemaining()) c.write(buf)
            c.force(true)
        }
        entries.add(entry) // a JsonNode is Iterable: += would add its fields
    }

    companion object {
        fun open(file: Path, repair: Boolean): Journal {
            val entries = ArrayList<JsonNode>()
            if (Files.exists(file)) {
                val text = Files.readString(file)
                val whole = text.substring(0, text.lastIndexOf('\n') + 1)
                // cut in place: a rewrite that was itself killed would lose the history
                if (repair && whole.length != text.length) {
                    FileChannel.open(file, StandardOpenOption.WRITE).use { it.truncate(whole.toByteArray().size.toLong()) }
                }
                whole.lines().filter { it.isNotBlank() }.forEachIndexed { i, line ->
                    val node = try {
                        repairJson.readTree(line)
                    } catch (e: IOException) {
                        refuse("$file line ${i + 1} is not readable; nothing is sent until the ledger is put right")
                    }
                    entries.add(node)
                }
            }
            return Journal(file, entries)
        }
    }
}

/** One run per site folder at a time. */
internal fun runLock(dir: Path): AutoCloseable {
    Files.createDirectories(dir)
    val channel = FileChannel.open(dir.resolve("lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
    val lock = try {
        channel.tryLock()
    } catch (e: OverlappingFileLockException) {
        null
    }
    if (lock == null) {
        channel.close()
        refuse("another run holds ${dir.resolve("lock")}")
    }
    return channel
}

/** The HOLD file, the pauses and the bounded retry around one [Wire]. */
internal class Caller(private val wire: Wire, private val clock: RepairClock, private val holdFile: Path, private val say: (String) -> Unit) {
    fun held(): Boolean = Files.exists(holdFile)

    fun checkHold() {
        if (held()) throw RepairStop(6, "HOLD: stop file $holdFile found; a re-run resumes")
    }

    /** Waits [ms] in one-second steps, ending early when the stop file appears. */
    fun pause(ms: Long) {
        var left = ms
        while (left > 0 && !held()) {
            val step = minOf(left, 1_000L)
            clock.sleep(step)
            left -= step
        }
    }

    /**
     * Sends, waiting out a 429 (and, with [retryTryAgain], a 503 `TRY_AGAIN`, which changes nothing) up to [MAX_RETRIES] times.
     * The last answer is returned as it is. The stop file ends the retrying. An [IOException] goes to the caller.
     */
    fun call(method: String, url: String, headers: Map<String, String>, body: ByteArray?, retryTryAgain: Boolean = false): ConnectResponse {
        var retries = 0
        while (true) {
            val r = wire.send(method, url, headers, body)
            if (r !is ConnectResponse.Err) return r
            val busy = r.status == 429 || (retryTryAgain && r.status == 503 && r.error.code == "TRY_AGAIN")
            if (!busy || retries >= MAX_RETRIES || held()) return r
            retries++
            val seconds = (r.error.retryAfterSeconds ?: 5L).coerceIn(1L, MAX_WAIT_S)
            say("${r.status}: waiting $seconds s, retry $retries of $MAX_RETRIES")
            pause(seconds * 1_000)
            if (held()) return r
        }
    }

    /** `POST /inventory/items/details`: state by upper-cased EPC. A tag with no item (unknown, or outside the key's sites) is absent. */
    fun states(apiBase: String, bearer: String, epcs: List<String>): Map<String, String> {
        val out = HashMap<String, String>()
        for (chunk in epcs.chunked(DETAILS_CHUNK)) {
            val body = repairJson.createObjectNode().putStrings("epcs", chunk)
            val r = try {
                call("POST", "$apiBase/inventory/items/details", bearerHeaders(bearer), jsonBytes(body))
            } catch (e: IOException) {
                halt("could not read unit states: ${e.message}")
            }
            if (r !is ConnectResponse.Ok) {
                checkHold()
                halt("could not read unit states: ${describe(r)}")
            }
            val rows = readBody(r.rawBody)
            if (!rows.isArray) halt("unit states: expected a JSON array, got ${r.rawBody.take(200)}")
            rows.forEach {
                val state = it.path("state")
                if (state.isTextual) out[it.path("epc").asText().uppercase()] = state.asText()
            }
        }
        return out
    }

    companion object {
        const val MAX_RETRIES = 5
        const val MAX_WAIT_S = 120L
        const val DETAILS_CHUNK = 500

        fun bearerHeaders(bearer: String) = mapOf("Authorization" to "Bearer $bearer", "Content-Type" to "application/json")
    }
}

internal fun paceMs(units: Int, perMin: Int): Long = units * 60_000L / perMin

internal fun minutes(units: Int, perMin: Int): String = "%.1f".format(java.util.Locale.ROOT, units.toDouble() / perMin)
