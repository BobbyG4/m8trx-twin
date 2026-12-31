package com.m8trx.twin.livefloor

/** The edge that belongs to one floor store: its broker's port on the edge host, and the `server_name` that broker must answer with. */
class OwnEdge(val port: Int, val serverName: String)

/**
 * Floor stores whose people ALSO go to the store's own edge, beside the shared twin edge (CORE-REQ-011 item 2). [EDGES] is the whole list, in code
 * on purpose: a setting can switch one on, but can never name another store, port or server. Off unless [ENV] says so.
 */
object OwnEdges {
    /** `<slug>=<url>`, comma separated, e.g. `dec-kr-busan=nats://192.168.55.29:4224`. */
    const val ENV = "M8TRX_LIVE_FLOOR_OWN_EDGES"

    /** Bob, 2027-01-01: Busan only. */
    val EDGES: Map<String, OwnEdge> = mapOf("dec-kr-busan" to OwnEdge(4224, "edge-twin-busan"))

    private fun entries(raw: String?): List<Pair<String, String>> = (raw ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        .map { it.substringBefore("=").trim() to it.substringAfter("=", "").trim() }

    /** Slug to url. Only for a [raw] that [problems] finds nothing wrong with. */
    fun parse(raw: String?): Map<String, String> = entries(raw).toMap()

    /** Everything wrong with [raw] when [floorStores] get the floor feed. Empty = fine. */
    fun problems(raw: String?, floorStores: List<String>): List<String> {
        val all = entries(raw)
        val twice = all.groupBy { it.first }.filter { it.value.size > 1 }.keys.map { "$ENV: '$it' is named twice" }
        return twice + all.mapNotNull { (slug, url) ->
            val own = EDGES[slug]
            when {
                own == null -> "$ENV: '$slug' has no edge of its own (allowed: ${EDGES.keys})"
                slug !in floorStores -> "$ENV: '$slug' is not in ${LiveFloorDrive.ENV_STORES}"
                else -> LiveFloorDrive.urlProblem(url, own.port)?.let { "$ENV: $slug: $it" }
            }
        }
    }
}

/**
 * Where one floor store's messages go: the [shared] twin edge, and the store's [own] edge when it is switched on. Each has its own link, so trouble
 * on one never holds back or stops the other. What [publish] and [undeliveredEvictions] report is the shared edge, as before there was a second.
 */
class FloorOutlets(private val shared: FloorPublisher, private val own: FloorPublisher? = null) : AutoCloseable {
    /** Messages that went to the store's own edge. */
    var ownSent = 0L
        private set

    val hasOwn: Boolean get() = own != null

    fun publish(wire: LiveFloorFeed.Wire): Boolean {
        if (own?.publish(wire) == true) ownSent++
        return shared.publish(wire)
    }

    fun undeliveredEvictions(): Int = shared.undeliveredEvictions()

    fun ownUndeliveredEvictions(): Int = own?.undeliveredEvictions() ?: 0

    override fun close() {
        runCatching { shared.close() }
        runCatching { own?.close() }
    }
}
