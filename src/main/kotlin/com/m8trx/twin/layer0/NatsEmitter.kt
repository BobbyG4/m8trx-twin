package com.m8trx.twin.layer0

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.m8trx.twin.TwinConfig
import com.m8trx.twin.domain.AlarmEvent
import com.m8trx.twin.domain.Crossing
import com.m8trx.twin.domain.FittingRoomAddItem
import com.m8trx.twin.domain.FittingRoomEntry
import com.m8trx.twin.domain.FittingRoomExit
import com.m8trx.twin.domain.NatsEnvelope
import com.m8trx.twin.domain.ObjEviction
import com.m8trx.twin.domain.ObjLocation
import io.nats.client.Connection
import io.nats.client.Nats
import org.slf4j.LoggerFactory

/**
 * NATS Layer 0 publisher.
 *
 * Dual-publishes on legacy subject `area.<spaceIdNoHyphens>.<eventType>` AND
 * new subject `m8trx.<tenantId>.<siteId>.<domain>.<eventType>` — matches
 * core's AreaEventPublisher dual-publish pattern (Phase 1, 2026-05-09).
 *
 * Domain mapping mirrors AreaEventPublisher.eventDomain().
 *
 * [link] is for the real-time feed only (it drops instead of failing); without one, a broker problem fails the run, as a replay must.
 */
class NatsEmitter(private val config: TwinConfig, private val mapper: ObjectMapper = jacksonObjectMapper(), private val link: LiveLink? = null) {
    private val log = LoggerFactory.getLogger(NatsEmitter::class.java)
    private val conn: Connection? = if (link == null) Nats.connect(config.natsUrl) else null

    init {
        conn?.let { log.info("NATS connected to {} status={}", config.natsUrl, it.status) }
    }

    /** Positions the [link] dropped so far. */
    val dropped: Long get() = link?.dropped ?: 0

    /** Evictions the [link] could not deliver (see [LiveLink.settle]). */
    fun undeliveredEvictions(): Int = link?.settle() ?: 0

    /** False only when a [link] could not take the event. */
    fun <T : Any> publish(eventType: String, domain: String, body: T, ts: Long, id: String): Boolean {
        val envelope = NatsEnvelope(
            type = eventType,
            ts = ts,
            id = id,
            areaId = config.spaceIdNoHyphens,
            body = body,
        )
        val bytes = mapper.writeValueAsBytes(envelope)

        val legacy = "area.${config.spaceIdNoHyphens}.$eventType"
        val modern = modernSubject(config.tenantId, config.siteId, domain, eventType)

        val sent = if (link == null) {
            conn!!.publish(legacy, bytes)
            conn.publish(modern, bytes)
            true
        } else {
            val person = (body as? ObjLocation)?.objectId ?: (body as? ObjEviction)?.objectId
            link.publish(listOf(legacy, modern), bytes, person, leaving = body is ObjEviction)
        }

        if (sent && log.isDebugEnabled) log.debug("published {} → [{}, {}]", eventType, legacy, modern)
        return sent
    }

    fun close() {
        link?.close() ?: conn?.close()
    }

    companion object {
        /** The one place the `m8trx.<tenant>.<site>.<domain>.<type>` subject is built. */
        fun modernSubject(tenantId: String, siteId: String, domain: String, eventType: String): String = "m8trx.$tenantId.$siteId.$domain.$eventType"

        /** The xovis-domain subject of [eventType] (`objLocation` / `objEviction`): the domain comes from the same table [publish] uses. */
        fun xovisSubject(tenantId: String, siteId: String, eventType: String): String =
            modernSubject(tenantId, siteId, natsDomain(eventType), eventType)

        /** The envelope bytes exactly as [publish] puts them on the wire. */
        fun <T : Any> envelopeBytes(mapper: ObjectMapper, areaId: String?, eventType: String, ts: Long, id: String, body: T): ByteArray =
            mapper.writeValueAsBytes(NatsEnvelope(type = eventType, ts = ts, id = id, areaId = areaId, body = body))
    }
}

/** The domain tag of an event type (`objLocation` -> `xovis`), as [NatsEmitter.publish] callers pass it. */
fun natsDomain(eventType: String): String = domain(eventType)

/** Domain tag per AreaEventPublisher.eventDomain() */
private fun domain(eventType: String): String = when (eventType) {
    "objLocation", "objEviction", "crossing", "fixtureImpression",
    "dwellingNearbyFixture", "lookingAtFixture", "walkingPath",
    "personStateChange", "xovisTrackedPosition",
    -> "xovis"

    "fittingRoomEntry", "fittingRoomExit", "fittingRoomAddItem",
    "fittingRoom.service.new", "fittingRoom.service.accept",
    "fittingRoom.service.cancel", "fittingRoom.service.complete.timeout",
    "fittingRoom.service.complete.delivered", "fittingRoom.service.complete.canceled",
    -> "fitting"

    "alarmEvent" -> "eas"

    "scanEvent", "inventoryUpdate" -> "rfid"

    "arDevicePosition", "xovisCalibration.progress", "xovisCalibration.complete" -> "ar"

    else -> "edge"
}

/** Extension to make NatsEmitter satisfy the NATS-side of AtomEmitters easily. */
fun NatsEmitter.objLocation(body: ObjLocation, ts: Long, id: String) = publish("objLocation", domain("objLocation"), body, ts, id)

fun NatsEmitter.objEviction(body: ObjEviction, ts: Long, id: String) = publish("objEviction", domain("objEviction"), body, ts, id)

fun NatsEmitter.crossing(body: Crossing, ts: Long, id: String) = publish("crossing", domain("crossing"), body, ts, id)

fun NatsEmitter.fittingRoomEntry(body: FittingRoomEntry, ts: Long, id: String) = publish("fittingRoomEntry", domain("fittingRoomEntry"), body, ts, id)

fun NatsEmitter.fittingRoomExit(body: FittingRoomExit, ts: Long, id: String) = publish("fittingRoomExit", domain("fittingRoomExit"), body, ts, id)

fun NatsEmitter.fittingRoomAddItem(body: FittingRoomAddItem, ts: Long, id: String) =
    publish("fittingRoomAddItem", domain("fittingRoomAddItem"), body, ts, id)

fun NatsEmitter.easAlarm(body: AlarmEvent, ts: Long, id: String) = publish("alarmEvent", domain("alarmEvent"), body, ts, id)
