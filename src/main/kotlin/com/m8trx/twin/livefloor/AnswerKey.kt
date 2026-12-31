package com.m8trx.twin.livefloor

import com.fasterxml.jackson.databind.node.ObjectNode
import com.m8trx.twin.behavior.Visit
import java.nio.file.Files
import java.nio.file.Path

/** One stay of the key, in epoch ms. [fixture] null is a wait on the open floor; [visit] is the store-day visit behind a customer's stop. */
class KeyStop(val fixture: String?, val arrivedMs: Long, val leftMs: Long, val doing: St, val visit: Visit?)

/**
 * The dry feed's answer key (CORE-REQ-011 item 1): what really happened to each person in the feed file, one JSON line each, taken from the same
 * [DayWalk] walkers the feed was drawn from. Times are the whole true stay, also before and after the window.
 */
object AnswerKey {
    /** A wait on the open floor shorter than this is not listed: the planner leaves milliseconds at the door between arriving and leaving. */
    const val MIN_OPEN_WAIT_MS = 1_000L

    /** `x.ndjson` -> `x-key.ndjson`, beside it. */
    fun pathFor(feed: Path): Path = feed.resolveSibling(feed.fileName.toString().removeSuffix(".ndjson") + "-key.ndjson")

    /** The walker's standing segments, joining those that follow on in time at the same spot, fixture and state. */
    fun standing(w: Walker): List<KeyStop> {
        val runs = ArrayList<MutableList<Seg>>()
        for (s in w.segs.filter { it.poly == null }) {
            val last = runs.lastOrNull()?.last()
            val same = last != null && last.t1 == s.t0 && last.fixture == s.fixture && last.state == s.state && last.x == s.x && last.y == s.y
            if (same) runs.last() += s else runs += mutableListOf(s)
        }
        return runs.map { KeyStop(it.first().fixture, it.first().t0, it.last().t1, it.first().state, null) }
    }

    /**
     * A customer's fixture stops are [Walker.stops] (they carry the visit) plus their waits away from any fixture. Staff have no `stops`, so
     * theirs are all standing segments.
     */
    fun stops(w: Walker): List<KeyStop> {
        val standing = standing(w).filter { it.fixture != null || it.leftMs - it.arrivedMs >= MIN_OPEN_WAIT_MS }
        if (w.staff) return standing
        val atFixtures = w.stops.map { s ->
            val seg = standing.firstOrNull { it.fixture == s.fixture && s.arrMs >= it.arrivedMs && s.arrMs < it.leftMs }
            requireNotNull(seg) { "${w.objectId}: the stop at ${s.fixture} at ${s.arrMs} has no standing segment" }
            KeyStop(s.fixture, s.arrMs, s.depMs, seg.doing, s.visit)
        }
        return (atFixtures + standing.filter { it.fixture == null }).sortedBy { it.arrivedMs }
    }

    private fun line(w: Walker, fromMs: Long, toMs: Long): ObjectNode {
        val n = LiveFloorFeed.mapper.createObjectNode()
        n.put("person", w.objectId).put("staff", w.staff).put("came_in", w.tEnterMs).put("left", w.tExitMs)
        n.put("window_from", fromMs).put("window_to", toMs)
        val stops = n.putArray("stops")
        for (s in stops(w)) {
            val o = stops.addObject()
            o.put("fixture", s.fixture).put("arrived", s.arrivedMs).put("left", s.leftMs).put("doing", s.doing.name.lowercase())
            val v = s.visit ?: continue
            o.put("visit", v.kind.name.lowercase()).put("impression", v.impression).put("picked_up", v.pickups.size)
            o.put("tried_on", v.pickups.count { it.tried }).put("bought", v.pickups.count { it.bought })
        }
        return n
    }

    /** Writes the key for [people] (those heard in the feed file), in order of arrival. */
    fun write(file: Path, people: List<Walker>, fromMs: Long, toMs: Long) {
        Files.newBufferedWriter(file).use { out ->
            for (w in people.sortedWith(compareBy({ it.tEnterMs }, { it.objectId }))) {
                out.write(LiveFloorFeed.mapper.writeValueAsString(line(w, fromMs, toMs)))
                out.write("\n")
            }
        }
    }
}
