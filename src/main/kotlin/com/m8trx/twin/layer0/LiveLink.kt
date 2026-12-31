package com.m8trx.twin.layer0

import io.nats.client.Connection
import io.nats.client.ErrorListener
import io.nats.client.Nats
import io.nats.client.Options
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * One connection for a REAL-TIME feed, kept up for as long as the process runs.
 *
 * A position that cannot go out now is dropped and counted, never queued for later, and [publish] neither throws nor blocks because of the
 * link. "Usable" = connected AND the broker's `server_name` is [serverName].
 *
 * WHY not jnats' own reconnect: it keeps whatever was still queued at the disconnect and sends it as soon as ANY server answers on the address,
 * before anyone can read that server's name. :4222 beside the twin edge is production. So every attempt here is a new, empty connection, and it
 * is used only after its name has been checked.
 *
 * A person leaving must not be lost (they would stay frozen on the floor map): the eviction of anyone with a position sent is owed until the
 * broker confirms it (a flush), and is sent again, first, on the next usable connection.
 */
class LiveLink(
    private val url: String,
    private val serverName: String,
    private val label: String,
    private val reconnectWait: Duration = Duration.ofSeconds(5),
    private val connectionTimeout: Duration = Duration.ofSeconds(5),
    pingInterval: Duration = Duration.ofSeconds(10),
    maxPingsOut: Int = 2,
    private val alarmAfter: Duration = Duration.ofMinutes(5),
    /** Failed attempts after a loss before giving up; -1 (the only production value) never gives up. */
    private val maxReconnects: Int = -1,
) : AutoCloseable {
    private class Owed(val subjects: List<String>, val bytes: ByteArray, var sent: Boolean = false)

    private val log = LoggerFactory.getLogger(LiveLink::class.java)
    private val options = Options.Builder()
        .server(url)
        .noReconnect()
        .connectionTimeout(connectionTimeout)
        .pingInterval(pingInterval)
        .maxPingsOut(maxPingsOut)
        .ignoreDiscoveredServers()
        .errorListener(Quiet())
        .build()

    // everything below is guarded by [lock]; connecting and flushing happen outside it
    private val lock = Any()
    private var conn: Connection? = null
    private val seen = HashSet<String>()
    private val owed = LinkedHashMap<String, Owed>()
    private var droppedCount = 0L
    private var lateCount = 0L
    private var downSince: Long? = null
    private var droppedBefore = 0L
    private var lateBefore = 0L
    private var alarmed = false
    private var wrongNameLogged = false
    private var nextAttempt = System.nanoTime()

    @Volatile private var closed = false

    /** Connection attempts since the link was last usable. */
    @Volatile var attempts = 0
        private set

    private val timer = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "live-link-$label").also { it.isDaemon = true } }

    init {
        attempt()
        synchronized(lock) {
            if (conn == null) {
                downSince = System.nanoTime()
                log.warn("edge link {}: not usable at start ({}); positions are dropped until it is", label, url)
            }
        }
        val tick = minOf(reconnectWait.toMillis(), 200L).coerceAtLeast(10L)
        timer.scheduleWithFixedDelay(::tick, tick, tick, TimeUnit.MILLISECONDS)
    }

    val dropped: Long get() = synchronized(lock) { droppedCount }

    val isUsable: Boolean get() = synchronized(lock) { usable() != null }

    /**
     * Hands one event to the broker on every one of [subjects] (a dual publish counts as one). [person] is whose it is, [leaving] marks their
     * eviction. True only when it went to a usable link now.
     */
    fun publish(subjects: List<String>, bytes: ByteArray, person: String? = null, leaving: Boolean = false): Boolean = synchronized(lock) {
        val c = usable()
        if (leaving) {
            val o = Owed(subjects, bytes)
            // never seen on the floor map = nothing to take off it
            if (person != null && person in seen) owed[person] = o
            o.sent = c != null && send(c, subjects, bytes)
            o.sent
        } else {
            // back on the floor: an eviction still owed for them is stale
            if (person != null) owed.remove(person)
            val sent = c != null && send(c, subjects, bytes)
            if (!sent) {
                droppedCount++
            } else if (person != null) {
                seen.add(person)
            }
            sent
        }
    }

    /** Sends what is owed and waits for the broker to confirm it. Returns the number of evictions still not delivered. */
    fun settle(timeout: Duration = Duration.ofSeconds(2)): Int {
        synchronized(lock) { sendOwed() }
        confirm(timeout)
        return synchronized(lock) { owed.size }
    }

    override fun close() {
        if (closed) return
        closed = true
        timer.shutdownNow()
        runCatching { timer.awaitTermination(2, TimeUnit.SECONDS) }
        settle()
        val c = synchronized(lock) { conn.also { conn = null } }
        if (c != null) retire(c).join(2_000)
    }

    private fun usable(): Connection? {
        val c = conn ?: return null
        if (c.status == Connection.Status.CONNECTED) return c
        conn = null
        downSince = System.nanoTime()
        droppedBefore = droppedCount
        lateBefore = lateCount
        owed.values.forEach { it.sent = false }
        nextAttempt = System.nanoTime()
        log.warn("edge link {} lost ({}); positions are dropped, not queued, until it is back", label, url)
        retire(c)
        return null
    }

    private fun send(c: Connection, subjects: List<String>, bytes: ByteArray): Boolean {
        // a broker that stopped reading fills the queue long before the ping notices; a full queue makes publish block, then throw
        if (c.outgoingPendingMessageCount() >= MAX_PENDING) return false
        return try {
            subjects.forEach { c.publish(it, bytes) }
            true
        } catch (e: IllegalStateException) {
            // queue full, or closed under us
            log.debug("edge link {}: dropped ({})", label, e.message)
            false
        }
    }

    private fun sendOwed() {
        val c = usable() ?: return
        for (o in owed.values) {
            if (o.sent) continue
            if (!send(c, o.subjects, o.bytes)) return
            o.sent = true
            lateCount++
        }
    }

    private fun confirm(timeout: Duration) {
        val (c, sent) = synchronized(lock) {
            val c = usable() ?: return
            c to owed.entries.filter { it.value.sent }.map { it.key to it.value }
        }
        if (sent.isEmpty() || runCatching { c.flush(timeout) }.isFailure) return
        synchronized(lock) {
            if (conn !== c) return
            sent.forEach { (person, o) ->
                if (owed[person] === o) {
                    owed.remove(person)
                    seen.remove(person)
                }
            }
        }
    }

    private fun tick() {
        // a throw would silently end the schedule, and with it every later reconnect
        try {
            val retry = synchronized(lock) {
                sendOwed()
                usable() == null && System.nanoTime() >= nextAttempt && attempts != maxReconnects
            }
            if (retry) attempt()
            confirm(connectionTimeout)
            synchronized(lock) { alarm() }
        } catch (t: Throwable) {
            log.error("edge link {}: {}", label, t.toString(), t)
        }
    }

    private fun attempt() {
        attempts++
        val c = try {
            Nats.connect(options)
        } catch (e: Exception) {
            log.debug("edge link {}: attempt {} failed ({})", label, attempts, e.toString())
            null
        }
        synchronized(lock) {
            nextAttempt = System.nanoTime() + reconnectWait.toNanos()
            if (c == null) return
            val name = c.serverInfo.serverName
            if (closed || name != serverName) {
                if (!closed && !wrongNameLogged) {
                    log.error(
                        "edge link {}: {} answers as server_name='{}', expected '{}' (:4222 is the PRODUCTION office edge); nothing is published",
                        label,
                        url,
                        name,
                        serverName,
                    )
                    wrongNameLogged = true
                }
                retire(c)
                return
            }
            up(c)
        }
    }

    private fun up(c: Connection) {
        conn = c
        attempts = 0
        wrongNameLogged = false
        sendOwed()
        val since = downSince ?: return log.info("edge link {} up: {} is '{}'", label, url, serverName)
        val secs = (System.nanoTime() - since) / 1_000_000_000
        log.info(
            "edge link {} back after {} s: {} positions dropped, {} evictions sent late",
            label,
            secs,
            droppedCount - droppedBefore,
            lateCount - lateBefore,
        )
        if (alarmed) log.warn("EDGE LINK UP AGAIN {} after {} s", label, secs)
        alarmed = false
        downSince = null
    }

    private fun alarm() {
        val since = downSince ?: return
        val down = System.nanoTime() - since
        if (alarmed || down < alarmAfter.toNanos()) return
        alarmed = true
        log.error("EDGE LINK DOWN {}: no usable link to {} for {} s; positions are being dropped", label, url, down / 1_000_000_000)
    }

    /** Closed off the caller's thread: closing a socket whose far end has vanished can take a while. */
    private fun retire(c: Connection): Thread = Thread({ runCatching { c.close() } }, "live-link-close-$label").also {
        it.isDaemon = true
        it.start()
    }

    /** The default listener writes two lines per failed attempt, all outage long; the lines that matter are logged above. */
    private inner class Quiet : ErrorListener {
        override fun errorOccurred(conn: Connection?, error: String?) = log.debug("edge link {}: {}", label, error)

        override fun exceptionOccurred(conn: Connection?, exp: Exception?) = log.debug("edge link {}: {}", label, exp.toString())

        override fun socketWriteTimeout(conn: Connection?) = log.debug("edge link {}: socket write timeout", label)
    }

    private companion object {
        /** Below jnats' own limit of 5,000 queued messages, where publish starts to block. */
        const val MAX_PENDING = 4_000L
    }
}
