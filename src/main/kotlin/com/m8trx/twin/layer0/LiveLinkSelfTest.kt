package com.m8trx.twin.layer0

import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.m8trx.twin.TwinConfig
import com.m8trx.twin.domain.ObjEviction
import com.m8trx.twin.domain.ObjLocation
import com.m8trx.twin.livefloor.FloorOutlets
import com.m8trx.twin.livefloor.FloorPublisher
import com.m8trx.twin.livefloor.LiveFloorFeed
import com.m8trx.twin.livefloor.OwnEdges
import com.m8trx.twin.livefloor.SubjectGuard
import com.m8trx.twin.livefloor.SubjectRefused
import org.slf4j.LoggerFactory
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * `./gradlew liveLinkSelfTest` — offline tests of [LiveLink] against a stand-in broker on 127.0.0.1 (a random port) with the real jnats client;
 * part of `offlineSelfTest`.
 */
fun main() {
    // the drives run this package at INFO too
    (LoggerFactory.getLogger("com.m8trx.twin.layer0") as ch.qos.logback.classic.Logger).level = ch.qos.logback.classic.Level.INFO
    val tests = listOf<Pair<String, () -> Unit>>(
        "broker gone for more than 60 attempts, then back: positions flow again, nothing threw, nothing old replayed" to ::longOutage,
        "evictions of an outage arrive after it, only for people seen before it, without a new publish" to ::keptEvictions,
        "someone back on the floor is not evicted by the eviction still owed for them" to ::staleEviction,
        "back under another server name: nothing published; the right name again: resumes" to ::wrongName,
        "broker hangs with its socket open: noticed, publish never blocks, nothing queued reaches the next server" to ::hang,
        "EDGE LINK DOWN and UP AGAIN appear once each, with no publishing" to ::alarmLines,
        "close() while down is quick" to ::closeWhileDown,
        "FloorPublisher still refuses a wrong subject, link up or down" to ::floorGuard,
        "own edge setting: Busan on 4224 only; 4222, 4223, other stores and lists refused" to ::ownEdgeSetting,
        "both edges get every message; the own edge down, wrong or hung leaves the shared one untouched" to ::bothEdges,
    )
    var failed = 0
    for ((name, t) in tests) {
        try {
            t()
            println("PASS  $name")
        } catch (e: Throwable) {
            failed++
            println("FAIL  $name — ${e.message}")
        }
    }
    println("liveLinkSelfTest: ${tests.size - failed}/${tests.size} passed")
    if (failed > 0) error("$failed self-test(s) failed")
}

private const val NAME = "edge-twin-denver"

private class Pub(val server: String, val subject: String, val payload: String)

/** INFO / CONNECT / PING / PONG / PUB, nothing more. */
private class FakeBroker : AutoCloseable {
    @Volatile var name = NAME

    /** Stops reading and answering on every socket, and greets no new one, but closes nothing: a host that vanished. */
    @Volatile var hung = false
    val pubs = CopyOnWriteArrayList<Pub>()
    private val sockets = CopyOnWriteArrayList<Socket>()
    private var server: ServerSocket? = null
    var port = 0
        private set
    val url get() = "nats://127.0.0.1:$port"

    init {
        start()
    }

    fun start() {
        val ss = ServerSocket()
        ss.reuseAddress = true
        ss.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port))
        port = ss.localPort
        server = ss
        thread(isDaemon = true) {
            while (!ss.isClosed) {
                val s = runCatching { ss.accept() }.getOrNull() ?: break
                sockets.add(s)
                thread(isDaemon = true) { runCatching { serve(s) } }
            }
        }
    }

    fun stop() {
        server?.close()
        sockets.forEach { runCatching { it.close() } }
        sockets.clear()
    }

    private fun serve(s: Socket) {
        val mine = name
        if (hung) return
        val out = s.getOutputStream()
        out.write("INFO {\"server_id\":\"fake\",\"server_name\":\"$mine\",\"max_payload\":1048576}\r\n".toByteArray())
        val input = s.getInputStream().buffered()
        while (true) {
            val line = readLine(input) ?: return
            if (hung) {
                // never read on, even once closed: what is still buffered never reached a broker
                while (!s.isClosed) Thread.sleep(20)
                return
            }
            if (line == "PING") {
                out.write("PONG\r\n".toByteArray())
            } else if (line.startsWith("PUB ")) {
                val parts = line.split(" ")
                val body = input.readNBytes(parts.last().toInt())
                input.readNBytes(2)
                pubs.add(Pub(mine, parts[1], String(body)))
            }
        }
    }

    private fun readLine(input: InputStream): String? {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = input.read()
            if (c < 0) return null
            if (c == '\n'.code) return b.toString().trimEnd('\r')
            b.write(c)
        }
    }

    fun payloads() = pubs.map { it.payload }

    override fun close() = stop()
}

private fun link(b: FakeBroker, alarmAfter: Duration = Duration.ofSeconds(60), serverName: String = NAME) = LiveLink(
    b.url,
    serverName,
    "dec-test",
    reconnectWait = Duration.ofMillis(50),
    connectionTimeout = Duration.ofMillis(500),
    pingInterval = Duration.ofMillis(200),
    maxPingsOut = 2,
    alarmAfter = alarmAfter,
)

private fun LiveLink.position(person: String, tag: String = person) = publish(listOf("t.pos"), "pos-$tag".toByteArray(), person)

private fun LiveLink.eviction(person: String) = publish(listOf("t.evict"), "evict-$person".toByteArray(), person, leaving = true)

private fun waitUntil(what: String, ms: Long = 5_000, cond: () -> Boolean) {
    val end = System.currentTimeMillis() + ms
    while (!cond()) {
        check(System.currentTimeMillis() < end) { "timed out after $ms ms waiting for $what" }
        Thread.sleep(10)
    }
}

private fun <T> timed(f: () -> T): Pair<T, Long> {
    val t = System.nanoTime()
    val r = f()
    return r to (System.nanoTime() - t) / 1_000_000
}

private fun longOutage() = FakeBroker().use { b ->
    val cfg = TwinConfig(b.url, "", "", "ten", "site", "space")
    link(b).use { l ->
        val emitter = NatsEmitter(cfg, link = l)
        fun send(id: String) = emitter.objLocation(ObjLocation(objectId = id, x = 1.0, y = 1.0, layoutId = "space"), 1L, id)
        check(send("before")) { "not sent on a healthy link" }
        waitUntil("the dual publish") { b.pubs.size == 2 }
        b.stop()
        waitUntil("the loss") { !l.isUsable }
        val threads = Thread.activeCount()
        var during = 0
        val end = System.currentTimeMillis() + 20_000
        while (l.attempts <= 70 && System.currentTimeMillis() < end) {
            check(!send("during-${during++}")) { "claimed to have sent with no broker" }
            Thread.sleep(20)
        }
        val attempts = l.attempts
        check(Thread.activeCount() < threads + 20) { "threads grew from $threads to ${Thread.activeCount()} over $attempts attempts" }
        check(emitter.dropped == during.toLong()) { "dropped ${emitter.dropped} of $during (a dual publish counts once)" }
        b.start()
        waitUntil("positions to flow again after $attempts attempts") { send("after") }
        waitUntil("the broker to get them") { b.payloads().any { "after" in it } }
        check(b.payloads().none { "during-" in it }) { "positions of the outage were replayed" }
        check(attempts > 60) { "only $attempts attempts" }
    }
}

private fun keptEvictions() = FakeBroker().use { b ->
    link(b).use { l ->
        check(l.position("ann") && l.position("bob")) { "not sent" }
        waitUntil("positions") { b.pubs.size == 2 }
        b.stop()
        waitUntil("the loss") { !l.isUsable }
        check(!l.position("cy")) { "sent with no broker" }
        check(!l.eviction("ann") && !l.eviction("cy")) { "claimed an eviction went" }
        check(l.settle(Duration.ofMillis(200)) == 1) { "undelivered should be ann only" }
        b.start()
        waitUntil("ann's eviction, with nothing else published") { "evict-ann" in b.payloads() }
        Thread.sleep(400)
        check(b.payloads().count { it == "evict-ann" } == 1) { "sent ${b.payloads().count { it == "evict-ann" }} times" }
        check("evict-cy" !in b.payloads()) { "evicted someone the floor never saw" }
        check("evict-bob" !in b.payloads()) { "evicted someone still walking" }
        check(l.settle() == 0) { "still owing" }
    }
}

private fun staleEviction() = FakeBroker().use { b ->
    link(b).use { l ->
        l.position("ann")
        b.stop()
        waitUntil("the loss") { !l.isUsable }
        l.eviction("ann")
        l.position("ann") // walking again, still during the outage
        b.start()
        waitUntil("the link") { l.isUsable }
        Thread.sleep(400)
        check("evict-ann" !in b.payloads()) { "a stale eviction went out" }
        check(l.eviction("ann")) { "the real one did not go" }
        waitUntil("the real eviction") { "evict-ann" in b.payloads() }
    }
}

private fun wrongName() = FakeBroker().use { b ->
    link(b).use { l ->
        l.position("ann")
        b.stop()
        waitUntil("the loss") { !l.isUsable }
        l.eviction("ann")
        b.name = "edge-itx-office"
        b.start()
        repeat(40) {
            check(!l.position("bob")) { "claimed to publish to the wrong server" }
            Thread.sleep(20)
        }
        check(l.attempts > 2) { "stopped looking" }
        check(b.pubs.none { it.server != NAME }) { "published ${b.pubs.count { it.server != NAME }} messages to the wrong server" }
        b.stop()
        b.name = NAME
        b.start()
        waitUntil("the right server") { l.position("bob") }
        waitUntil("ann's eviction") { "evict-ann" in b.payloads() }
        check(b.pubs.none { it.server != NAME }) { "something reached the wrong server" }
    }
}

private fun hang() = FakeBroker().use { b ->
    link(b).use { l ->
        check(l.position("ann")) { "not sent" }
        waitUntil("the position") { b.pubs.size == 1 }
        b.hung = true
        var slowest = 0L
        var n = 0
        val big = ByteArray(2_000) { 'q'.code.toByte() }
        val (_, noticed) = timed {
            val end = System.currentTimeMillis() + 5_000
            while (l.isUsable && System.currentTimeMillis() < end) {
                repeat(200) {
                    val (_, ms) = timed { l.publish(listOf("t.old"), big, "p${n++}") }
                    slowest = maxOf(slowest, ms)
                }
                Thread.sleep(10)
            }
        }
        check(!l.isUsable) { "a hung broker was not noticed in $noticed ms" }
        check(slowest < 1_000) { "a publish blocked for $slowest ms" }
        check(!l.eviction("ann")) { "claimed an eviction went to a hung broker" }
        // the address is answered by another broker now: none of what was queued may reach it
        b.stop()
        b.hung = false
        b.name = "edge-itx-office"
        val before = b.pubs.size
        b.start()
        Thread.sleep(600)
        check(b.pubs.size == before) { "${b.pubs.size - before} queued messages reached the next server" }
        b.stop()
        b.name = NAME
        b.start()
        waitUntil("ann's eviction") { "evict-ann" in b.payloads() }
        check(b.pubs.drop(before).none { it.subject == "t.old" }) { "old positions were replayed" }
    }
}

private fun alarmLines() {
    val logger = LoggerFactory.getLogger(LiveLink::class.java) as ch.qos.logback.classic.Logger
    val seen = ListAppender<ILoggingEvent>().also { it.list = CopyOnWriteArrayList() }
    seen.start()
    logger.addAppender(seen)
    fun lines(marker: String) = seen.list.map { it.formattedMessage }.filter { marker in it }
    try {
        FakeBroker().use { b ->
            link(b, alarmAfter = Duration.ofMillis(600)).use { _ ->
                b.stop()
                waitUntil("the DOWN line") { lines("EDGE LINK DOWN").isNotEmpty() }
                Thread.sleep(900)
                check(lines("EDGE LINK UP AGAIN").isEmpty()) { "UP AGAIN while down" }
                b.start()
                waitUntil("the UP AGAIN line") { lines("EDGE LINK UP AGAIN").isNotEmpty() }
                Thread.sleep(900)
                // a short loss says neither
                b.stop()
                Thread.sleep(200)
                b.start()
                Thread.sleep(900)
            }
        }
        check(lines("EDGE LINK DOWN").size == 1 && "dec-test" in lines("EDGE LINK DOWN").single()) { "DOWN lines: ${lines("EDGE LINK DOWN")}" }
        check(lines("EDGE LINK UP AGAIN").size == 1) { "UP AGAIN lines: ${lines("EDGE LINK UP AGAIN")}" }
    } finally {
        logger.detachAppender(seen)
    }
}

private fun closeWhileDown() = FakeBroker().use { b ->
    val refused = link(b)
    refused.position("ann")
    b.stop()
    waitUntil("the loss") { !refused.isUsable }
    refused.eviction("ann")
    val (_, a) = timed { refused.close() }
    check(a < 3_000) { "close with the broker gone took $a ms" }
    // and while a connect attempt is waiting on a silent host
    b.start()
    val silent = link(b)
    b.hung = true
    waitUntil("the loss") { !silent.isUsable }
    Thread.sleep(150)
    val (_, c) = timed { silent.close() }
    check(c < 3_000) { "close during a hanging attempt took $c ms" }
}

private fun floorGuard() = FakeBroker().use { b ->
    val guard = SubjectGuard("ten", listOf("site"))
    FloorPublisher(b.url, guard, NAME, "dec-test", link(b)).use { p ->
        val good = LiveFloorFeed.evictionWire("ann", "ten", "site", "space", 1L)
        val bad = LiveFloorFeed.Wire("area.space.objLocation", good.bytes, "objLocation", "ann")
        fun refused() = runCatching { p.publish(bad) }.exceptionOrNull() is SubjectRefused
        check(refused()) { "a wrong subject was accepted" }
        check(p.publish(good)) { "the right subject was not sent" }
        waitUntil("the eviction") { b.pubs.size == 1 }
        b.stop()
        Thread.sleep(300)
        check(refused()) { "a wrong subject was accepted while down" }
        check(b.pubs.all { it.subject == good.subject }) { "something else went out" }
    }
}

private fun ownEdgeSetting() {
    val busan = "dec-kr-busan"
    val floor = listOf(busan, "dec-kr-seoul")
    fun refused(raw: String, stores: List<String> = floor) = check(OwnEdges.problems(raw, stores).isNotEmpty()) { "accepted: $raw" }
    check(OwnEdges.EDGES.keys == setOf(busan)) { "only Busan has its own edge: ${OwnEdges.EDGES.keys}" }
    check(OwnEdges.EDGES.getValue(busan).let { it.port == 4224 && it.serverName == "edge-twin-busan" }) { "Busan's edge" }
    check(OwnEdges.problems(null, floor).isEmpty() && OwnEdges.parse(null).isEmpty()) { "off by default" }
    val good = "$busan=nats://192.168.55.29:4224"
    check(OwnEdges.problems(good, floor).isEmpty()) { "${OwnEdges.problems(good, floor)}" }
    check(OwnEdges.parse(good) == mapOf(busan to "nats://192.168.55.29:4224")) { "${OwnEdges.parse(good)}" }
    refused("$busan=nats://192.168.55.29:4222")
    refused("$busan=nats://192.168.55.29:4223")
    refused("$busan=nats://192.168.55.29")
    refused("$busan=")
    refused(busan)
    refused("dec-kr-seoul=nats://192.168.55.29:4224")
    refused("dec-us-denver=nats://192.168.55.29:4224", listOf(busan, "dec-us-denver"))
    refused("$good,nats://192.168.55.29:4222")
    refused("$good,$busan=nats://192.168.55.29:4222")
    refused(good, listOf("dec-kr-seoul"))
}

private fun bothEdges() = FakeBroker().use { shared ->
    FakeBroker().use { own ->
        own.name = "edge-twin-busan"
        fun out(b: FakeBroker, name: String) = FloorPublisher(b.url, SubjectGuard("ten", listOf("site")), name, "t", link(b, serverName = name))
        fun wire(id: String, type: String = "objLocation") = LiveFloorFeed.Wire("m8trx.ten.site.xovis.$type", id.toByteArray(), type, "ann")
        FloorOutlets(out(shared, NAME), out(own, "edge-twin-busan")).use { o ->
            check(o.publish(wire("a"))) { "not sent" }
            waitUntil("both edges to have it") { shared.payloads() == listOf("a") && own.payloads() == listOf("a") }

            own.stop()
            waitUntil("the shared edge while the own edge is down") { o.publish(wire("b")) && "b" in shared.payloads() }
            // ann leaves while her store's edge is away: the shared edge hears it at once, the own edge when it is back
            check(o.publish(wire("gone", "objEviction"))) { "the shared edge missed the eviction" }

            own.name = "edge-itx-office"
            own.start()
            Thread.sleep(500)
            check(own.pubs.none { it.server == "edge-itx-office" }) { "published to a server with another name" }
            own.stop()
            own.name = "edge-twin-busan"
            own.start()
            waitUntil("the late eviction on the own edge") { "gone" in own.payloads() }
            check("b" !in own.payloads()) { "an old position was replayed" }
            waitUntil("the own edge again") { o.publish(wire("c")) && "c" in own.payloads() }

            own.hung = true
            val (_, ms) = timed { repeat(3_000) { check(o.publish(wire("d$it"))) { "the shared edge dropped d$it" } } }
            check(ms < 2_000) { "a hung own edge held the feed for $ms ms" }
            waitUntil("all of it on the shared edge") { "d2999" in shared.payloads() }
            check(shared.pubs.all { it.server == NAME }) { "the shared edge changed" }
        }
    }
}
