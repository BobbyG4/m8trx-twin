package com.m8trx.twin.connect

import com.fasterxml.jackson.module.kotlin.readValue
import com.m8trx.twin.connect.model.ConnectMappers
import com.m8trx.twin.connect.model.bearer.AlertClearAck
import com.m8trx.twin.connect.model.bearer.AlertClearRequest
import com.m8trx.twin.connect.model.bearer.AlertIngestAck
import com.m8trx.twin.connect.model.bearer.AlertQueryRequest
import com.m8trx.twin.connect.model.bearer.AlertQueryResponse
import com.m8trx.twin.connect.model.bearer.ChannelConfig
import com.m8trx.twin.connect.model.bearer.CreateIntegrationRequest
import com.m8trx.twin.connect.model.bearer.ImpressionQueryRequest
import com.m8trx.twin.connect.model.bearer.ImpressionQueryResponse
import com.m8trx.twin.connect.model.bearer.ReadCaps
import com.m8trx.twin.connect.model.bearer.SpatialIdentityRequest
import com.m8trx.twin.connect.model.bearer.SpatialIdentityResponse
import com.m8trx.twin.connect.model.bearer.TaskQueryRequest
import com.m8trx.twin.connect.model.outbound.StocktakeResult
import com.m8trx.twin.connect.model.webhook.DirectiveTarget
import com.m8trx.twin.connect.model.webhook.InventoryMovement
import com.m8trx.twin.connect.model.webhook.MovementItem
import com.m8trx.twin.connect.model.webhook.PlanogramDirective
import com.m8trx.twin.connect.model.webhook.PlanogramDocument
import com.m8trx.twin.connect.model.webhook.PricingUpdate
import com.m8trx.twin.connect.model.webhook.ProductCatalogItem
import com.m8trx.twin.connect.model.webhook.SaleEvent
import com.m8trx.twin.connect.model.webhook.ShipmentLine
import com.m8trx.twin.connect.model.webhook.ShipmentManifest
import com.m8trx.twin.connect.model.webhook.WebhookAck
import com.m8trx.twin.connect.setup.ApiKeyBootstrap
import com.m8trx.twin.connect.setup.Provisioner
import com.m8trx.twin.connect.sim.AlarmDriver
import com.m8trx.twin.connect.sim.FullLoopDriver
import com.m8trx.twin.connect.sim.OutboundReceiver
import com.m8trx.twin.connect.sim.PlanogramDirectiveDriver
import com.m8trx.twin.connect.sim.RemediateMode
import com.m8trx.twin.connect.sim.SaleArm
import com.m8trx.twin.connect.sim.SftpDropDriver
import com.m8trx.twin.connect.sim.StressHarness
import com.m8trx.twin.history.ChainKeys
import com.m8trx.twin.history.RecentDay
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path

/**
 * Offline self-test harness for the M8TRX Connect simulators (CORE-REQ-003).
 *
 * Runs with ZERO core dependency — it proves the parts that must be correct before any live wiring:
 * HMAC sign↔verify, the two-mapper casing split, and the full OutboundReceiver loop (accept /
 * dedupe / tamper-reject / fail-mode) via a localhost round-trip. The live drivers' offline paths
 * (dry-run request shapes + the SFTP CSV formatter) are checked too.
 *
 * Run: `./gradlew connectSelfTest`. Assertions use `check(...)`; any failure aborts non-zero.
 */
private val log = LoggerFactory.getLogger("com.m8trx.twin.connect.ConnectHarness")

fun main() {
    log.info("=== M8TRX Connect simulators — OFFLINE self-tests (zero core dependency) ===")
    hmacRoundTrip()
    dtoCasingRoundTrip()
    outboundReceiverLoopback()
    dryRunAndFormatterChecks()
    saleStreamEpcLoader()
    planogramDirectiveCasing()
    inventoryMovementCasing()
    alarmEnvelopeCasing()
    readPlaneCasing()
    readPlaneCaps()
    fullLoopPlan()
    stressPlan()
    tenStorePlanRefs()
    datedSaleOccurredAt()
    datedStreamSellsOnHand()
    datedStreamTopupGate()
    alarmDayEnvelope()
    multiStoreMoves()
    restockMovesPlan()
    receiveStockPlan()
    pricingUnitsGuard()
    datedPricingGuard()
    eurBaseGuard()
    priceMemoryGuard()
    saleTillPriceGuard()
    saleCurrencyIsStoresGuard()
    log.info("=== ALL OFFLINE SELF-TESTS PASSED ===")
}

/**
 * §6.5 is the one response shape on the whole surface that carries BOTH casings — snake_case
 * envelopes and refs, camelCase impression rows mirroring the ingest response. A field added without
 * its `@JsonProperty` serializes camelCase, the server ignores it as unknown, and the read silently
 * answers a different question than the one asked. This pins both halves.
 */
private fun readPlaneCasing() {
    // ── requests: refs are snake, always ──
    val impressionReq =
        ImpressionQueryRequest(siteRef = "dec-us-denver", spaceRef = "Sales Floor", zoneRef = "GF-R6-U1", from = "0", to = "1", limit = 500)
    val impressionJson = ConnectMappers.camel.writeValueAsString(impressionReq)
    listOf("site_ref", "space_ref", "zone_ref", "from", "to", "limit").forEach {
        check(impressionJson.contains("\"$it\"")) { "impression query must serialize snake ref $it: $impressionJson" }
    }
    listOf("siteRef", "spaceRef", "zoneRef").forEach {
        check(!impressionJson.contains(it)) { "read plane must not leak camelCase ref $it: $impressionJson" }
    }

    val spatialJson = ConnectMappers.camel.writeValueAsString(
        SpatialIdentityRequest(siteRef = "dec-us-denver", includeZones = false, zoneTypes = listOf("fixture")),
    )
    listOf("site_ref", "include_zones", "zone_types").forEach {
        check(spatialJson.contains("\"$it\"")) { "spatial/identity must serialize snake field $it: $spatialJson" }
    }
    val taskJson = ConnectMappers.camel.writeValueAsString(
        TaskQueryRequest(directiveRef = "PLN-1", siteRef = "dec-us-denver", status = listOf("open")),
    )
    check(taskJson.contains("\"directive_ref\"")) { "tasks/query must serialize directive_ref: $taskJson" }
    check(!taskJson.contains("directiveRef")) { "tasks/query must not leak directiveRef: $taskJson" }

    // ── response: snake envelope, CAMEL rows. Both must deserialize off the SAME mapper. ──
    val body = """
        {"site_id":"s-1","from":"2026-07-30T07:00:00Z","to":"2026-07-30T08:00:00Z","count":2,"truncated":true,
         "summary":{"zones":2,"sessions":2,"view_time_seconds":12.5,"dwell_time_seconds":9.25},
         "impressions":[
           {"id":"i-1","personSessionId":"ps-1","zoneId":"z-1","zoneCode":"PI-01","zoneName":"Promo Island 1",
            "spaceId":"sp-1","firstLook":"2026-07-28T04:30:46.691Z","lastLook":"2026-07-28T04:30:54.691Z",
            "firstDwell":"2026-07-28T04:30:46.891Z","lastDwell":"2026-07-28T04:30:54.491Z",
            "viewTimeSeconds":8.0,"dwellTimeSeconds":7.6,"classification":"adult","recordedAt":"2026-07-30T07:00:01Z"},
           {"id":"i-2","personSessionId":"ps-2","zoneId":"z-2","zoneCode":"GPS-04","firstLook":2000,"lastLook":6500,
            "viewTimeSeconds":4.5,"dwellTimeSeconds":4.1,"recordedAt":"2026-07-30T07:01:00Z"}]}
    """.trimIndent()
    val parsed = ConnectMappers.camel.readValue<ImpressionQueryResponse>(body)
    check(parsed.count == 2) { "snake envelope field count must bind" }
    check(parsed.truncated) { "truncated must bind — ignoring it turns a page into an answer" }
    check(parsed.siteId == "s-1") { "snake site_id must bind to siteId" }
    check(parsed.summary?.viewTimeSeconds == 12.5) { "snake summary view_time_seconds must bind" }
    check(parsed.impressions.size == 2) { "rows must bind" }
    val first = parsed.impressions.first()
    check(first.personSessionId == "ps-1") { "CAMEL row field personSessionId must bind off the same mapper" }
    check(first.zoneCode == "PI-01") { "CAMEL row field zoneCode must bind" }
    // The clocks are ISO-8601 STRINGS on the wire (measured live 2026-07-31), not epoch millis. A
    // Long here compiles and passes a hand-written fixture, then throws on the first real call — so
    // this fixture uses the shape the server actually sent, and row 2 keeps the millis form to prove
    // the accessor tolerates both.
    check(first.firstLook == "2026-07-28T04:30:46.691Z") { "row clocks bind as the ISO strings the server sends" }
    check(first.firstLookMs == java.time.Instant.parse("2026-07-28T04:30:46.691Z").toEpochMilli()) {
        "ISO clock must parse to millis: ${first.firstLookMs}"
    }
    check(parsed.impressions[1].firstLookMs == 2000L) { "an epoch-millis clock must still parse: ${parsed.impressions[1].firstLookMs}" }
    check(first.lastLookMs!! - first.firstLookMs!! == 8_000L) { "parsed clocks must support arithmetic" }
    check(first.recordedAt == "2026-07-30T07:00:01Z") { "recordedAt (event time, == firstLook) must bind" }
    check(parsed.impressions[1].classification == null) { "an absent optional row field must stay null, not throw" }

    // Unknown keys must not break the read — responses carry more than twin models.
    val withExtra = ConnectMappers.camel.readValue<ImpressionQueryResponse>(
        """{"count":1,"truncated":false,"someFutureField":"x","impressions":[{"id":"i-9","zoneCode":"RR-02","unknownRowField":7}]}""",
    )
    check(withExtra.impressions.first().zoneCode == "RR-02") { "unknown keys must be tolerated on both envelope and row" }

    val spatial = ConnectMappers.camel.readValue<SpatialIdentityResponse>(
        """{"sites":[{"site_id":"s-1","slug":"dec-us-denver","spaces":[{"space_id":"sp-1","space_type":"sales_floor",
           "zones":[{"zone_id":"z-1","code":"GB-R3-U1","external_code":null,"zone_type":"fixture","enabled":true}]}]}],
           "site_count":1,"space_count":1,"zone_count":1,"truncated":false}""",
    )
    check(spatial.sites.first().spaces.first().zones.first().code == "GB-R3-U1") { "zone code must bind — it is the key to map on, not name" }
    check(spatial.sites.first().spaces.first().zones.first().externalCode == null) { "external_code stays null until registered" }
    check(spatial.zoneCount == 1) { "snake zone_count must bind" }
    log.info("[PASS] §6.5 read-plane casing — snake envelopes/refs + camel impression rows, one mapper")
}

/**
 * The caps are refusals, not clamps: an over-max `limit` comes back 400 rather than silently
 * answering a narrower question. Twin checks locally first so that costs zero round trips, and so a
 * caller cannot mistake a clamped answer for a complete one.
 */
private fun readPlaneCaps() {
    val client =
        ConnectClient(
            ConnectConfig(
                apiBase = "http://localhost:1/api/v2",
                webhookBase = "",
                tenantId = null,
                integrationSlug = null,
                serviceBearer = "m8trx_x",
                webhookApiKey = null,
                inboundHmacSecret = null,
                outboundVerifySecret = null,
            ),
        )
    var refused = false
    try {
        client.queryImpressions(ImpressionQueryRequest(siteRef = "s", limit = ReadCaps.ROWS_MAX + 1))
    } catch (e: IllegalArgumentException) {
        refused = true
        check(e.message!!.contains("${ReadCaps.ROWS_MAX}")) { "the refusal must name the ceiling: ${e.message}" }
    }
    check(refused) { "an over-max impression limit must be refused locally, not sent" }

    refused = false
    try {
        client.spatialIdentity(SpatialIdentityRequest(limit = ReadCaps.ZONES_MAX + 1))
    } catch (e: IllegalArgumentException) {
        refused = true
    }
    check(refused) { "an over-max zone limit must be refused locally, not sent" }
    check(ReadCaps.ROWS_DEFAULT == 500 && ReadCaps.ZONES_DEFAULT == 2_000 && ReadCaps.WINDOW_MAX_DAYS == 31L) {
        "documented §6.5 ceilings must not drift silently from the API doc"
    }
    log.info("[PASS] §6.5 caps refuse locally and name the ceiling")
}

/** The keystone: a signature verifies against the exact bytes it signed, and nothing else. */
private fun hmacRoundTrip() {
    val secret = "inbound-hmac-secret"
    val body = """{"hello":"world"}""".toByteArray()
    val sig = Hmac.signatureHeader(secret, body)

    check(sig.startsWith("sha256=")) { "signature header must carry the sha256= prefix" }
    check(Hmac.verify(secret, body, sig)) { "verify must accept the signature it produced" }
    check(Hmac.verify(secret, body, sig.removePrefix("sha256="))) { "verify must accept a bare hex signature" }
    check(!Hmac.verify(secret, body, "sha256=deadbeef")) { "verify must reject a wrong signature" }
    check(!Hmac.verify("other-secret", body, sig)) { "verify must reject under a different secret" }
    check(!Hmac.verify(secret, """{"hello":"WORLD"}""".toByteArray(), sig)) { "verify must reject a tampered body" }
    check(!Hmac.verify(secret, body, null)) { "verify must reject a missing signature" }
    log.info("[PASS] HMAC sign↔verify round-trip")
}

/** snake-case on the §8 webhook plane; camelCase on the bearer + §9 outbound plane. */
private fun dtoCasingRoundTrip() {
    val sale = SaleEvent.bySku("run1-sale-1", "2026-06-27T10:00:00Z", "site-1", "SKU-1", 2)
    val saleJson = ConnectMappers.snake.writeValueAsString(sale)
    listOf("external_sale_id", "site_id", "occurred_at", "sku", "quantity").forEach {
        check(saleJson.contains("\"$it\"")) { "sale_event must serialize snake field $it: $saleJson" }
    }
    check(!saleJson.contains("epc_list")) { "null one-of fields must be omitted (NON_NULL): $saleJson" }
    check(!saleJson.contains("externalSaleId")) { "webhook plane must not leak camelCase: $saleJson" }

    // External-store path (Connect multi-site) — store_id/store_name present, site_id omitted (one-of).
    val storeSale = SaleEvent.byStore("run1-sale-2", "2026-06-27T10:00:00Z", "SMOKE-9999", "Smoke Test", "SKU-1", 1)
    val storeJson = ConnectMappers.snake.writeValueAsString(storeSale)
    listOf("store_id", "store_name", "sku", "quantity").forEach {
        check(storeJson.contains("\"$it\"")) { "sale_event store path must serialize snake field $it: $storeJson" }
    }
    check(!storeJson.contains("site_id")) { "store path must omit site_id (NON_NULL one-of): $storeJson" }
    check(!storeJson.contains("storeId")) { "webhook plane must not leak camelCase: $storeJson" }

    val shipJson = ConnectMappers.snake.writeValueAsString(ShipmentManifest("ext-1", "site-1", listOf(ShipmentLine("SKU-1", 5))))
    listOf("external_shipment_id", "destination_site_id", "items", "expected_quantity").forEach {
        check(shipJson.contains("\"$it\"")) { "shipment_manifest must serialize snake field $it: $shipJson" }
    }
    // gtin rides both catalog and pricing as a snake-plane field, and is OMITTED when absent (NON_NULL)
    // so the payload stays byte-identical for a consumer that has not adopted the re-key yet.
    val pricedByGtin = ConnectMappers.snake.writeValueAsString(PricingUpdate("5391035", 8000, gtin = "3608392174964"))
    check(pricedByGtin.contains("\"gtin\":\"3608392174964\"")) { "pricing_update must carry gtin: $pricedByGtin" }
    check(pricedByGtin.contains("\"sku\":\"5391035\"")) { "pricing_update keeps sku alongside gtin: $pricedByGtin" }
    check(!ConnectMappers.snake.writeValueAsString(PricingUpdate("SKU-1", 1)).contains("gtin")) {
        "gtin must be omitted entirely when null, not serialized as null"
    }
    val catByGtin = ConnectMappers.snake.writeValueAsString(ProductCatalogItem("5391035", "Quechua MH500", gtin = "3608392174988"))
    check(catByGtin.contains("\"gtin\":\"3608392174988\"")) { "product_catalog must carry gtin: $catByGtin" }
    val priced = ConnectMappers.snake.writeValueAsString(PricingUpdate("SKU-1", 2999))
    check(priced.contains("\"price_minor\":2999")) { "pricing_update must serialize price_minor: $priced" }
    // CORE-REQ-007: every pricing_update names its currency, and it is the catalog's — a price_minor sent bare is
    // read as US cents whatever it was, which is how 81,000 won became 810.00 USD.
    check(priced.contains("\"currency\":\"USD\"")) { "pricing_update must carry currency USD on every event: $priced" }
    check(pricedByGtin.contains("\"currency\":\"USD\"")) { "pricing_update keyed by gtin must carry currency too: $pricedByGtin" }

    val ctrlReq = CreateIntegrationRequest(
        name = "posfeed",
        integrationType = "sale_event",
        channels = listOf(ChannelConfig("inbound", "sale_event", "generic_rest_webhook", mapOf("hmac_secret" to "s"))),
    )
    val ctrlJson = ConnectMappers.camel.writeValueAsString(ctrlReq)
    listOf("integration_type", "data_type", "endpoint_config").forEach {
        check(ctrlJson.contains("\"$it\"")) { "control-plane @JsonProperty snake field $it must be present: $ctrlJson" }
    }
    check(ctrlJson.contains("\"name\"")) { "control-plane camelCase fields must serialize: $ctrlJson" }

    val stk = StocktakeResult("sess-1", "site-1", "complete", 10, 10, 0, 0, 0.0, "2026-06-27T10:00:00Z")
    val stkJson = ConnectMappers.camel.writeValueAsString(stk)
    listOf("sessionId", "siteId", "totalExpected", "completedAt").forEach {
        check(stkJson.contains("\"$it\"")) { "stocktake_result (§9 outbound) must be camelCase $it: $stkJson" }
    }
    check(ConnectMappers.camel.readValue<StocktakeResult>(stkJson) == stk) { "stocktake_result must round-trip" }
    log.info("[PASS] DTO casing + round-trip (snake webhook / camel bearer+outbound)")
}

/**
 * §8.1 `alarm` — the seventh inbound data-type, and the one twin drives as an outside vendor.
 *
 * Two things are pinned here because getting either wrong sends an alarm that acks `200` and then
 * dead-letters, which is the exact defect family this arc exists to close:
 *
 *  1. **The vendor's own fields must land at the TOP level, keys verbatim.** §8.1's *"anything else —
 *     your fields stay yours"* is served by `@JsonAnyGetter`, and any-getter keys bypass the naming
 *     strategy. Supply them snake_case or they arrive camelCase and are silently ignored.
 *  2. **Both subject spellings must survive**, because §8.1 (`subject_id`, exampled as a UUID) and
 *     `DESIGN` §2 (`subject_ref`) disagree, and a vendor holds an EPC, never a UUID. Twin sends the
 *     ref and reports the substitution rather than resolving the disagreement unilaterally.
 */
private fun alarmEnvelopeCasing() {
    val driver = AlarmDriver(WebhookClient(ConnectConfig.fromEnv()))
    val epc = "30395DFA819EE940001EACB5"
    val at = 1_785_458_523_115L

    val published = driver.gateExitUnpaid("twin-eas", "dec-us-denver", "CS-01", epc, at)
    val json = ConnectMappers.snake.writeValueAsString(published)
    listOf("source", "kind", "site_ref", "zone_ref", "occurred_at", "dedupe_key", "severity", "subject_type", "subject_ref").forEach {
        check(json.contains("\"$it\"")) { "alarm envelope must serialize snake field $it: $json" }
    }
    listOf("epc_list", "antenna_group", "native_level", "footfall_direction", "staff_mode_active", "gate_id").forEach {
        check(json.contains("\"$it\"")) { "§8.1 vendor fields must land TOP-LEVEL with keys verbatim, not nested or re-cased: $json" }
    }
    check(!json.contains("siteRef") && !json.contains("dedupeKey") && !json.contains("occurredAt")) {
        "webhook plane must not leak camelCase: $json"
    }
    check(!json.contains("\"payload\"")) { "the §8.1 shape must NOT nest under payload — that is the §2 shape: $json" }
    check(!json.contains("\"condition_key\"")) { "a point event carries dedupe_key and omits condition_key (NON_NULL): $json" }
    check(json.contains("\"$epc\"")) { "the subject EPC must appear — it is the only item identifier a gate vendor holds: $json" }
    check(published.dedupeKey == "CS-01:$epc:$at") { "dedupe_key must be stable across a retry: ${published.dedupeKey}" }

    // The DESIGN §2 shape: same facts, detail nested. Both must be expressible from one DTO.
    val designShape = driver.gateExitUnpaidDesignShape("twin-eas", "dec-us-denver", "CS-01", epc, at)
    val designJson = ConnectMappers.snake.writeValueAsString(designShape)
    check(designJson.contains("\"payload\"")) { "the §2 shape must nest vendor detail under payload: $designJson" }
    check(designJson.contains("\"antenna_group\"")) { "nested vendor keys stay verbatim inside payload: $designJson" }

    // ★ THE INVARIANT THAT MAKES ONE ENVELOPE SAFE ON TWO PLANES.
    // The same AlarmEnvelope now goes to the §8 webhook plane (snake mapper) and to the §6.6 Bearer
    // arm `POST /alerts` (camel mapper, via ConnectClient). Every property carries an explicit
    // @JsonProperty, so both mappers must emit BYTE-IDENTICAL JSON. Without that, the Bearer send
    // would have emitted siteRef/occurredAt/dedupeKey — rejected, or worse, silently mis-parsed while
    // the webhook send stayed green. Assert equality rather than trusting the annotations.
    check(ConnectMappers.camel.writeValueAsString(published) == json) {
        "AlarmEnvelope must serialize identically through BOTH mappers — the Bearer arm uses camel:\n" +
            "camel: ${ConnectMappers.camel.writeValueAsString(published)}\nsnake: $json"
    }

    // The §6.6 ingest ack: camelCase, and the three severity fields must bind SEPARATELY.
    val ingestAck = ConnectMappers.camel.readValue<AlertIngestAck>(
        """{"alertId":"al-1","disposition":"recorded","dedupeKey":"CS-01:$epc:$at","severity":"info",
           "autoRegistered":true,"proposedSeverityIgnored":"critical","warnings":["kind auto-registered"]}
        """.trimIndent(),
    )
    check(ingestAck.severity == "info" && ingestAck.proposedSeverityIgnored == "critical" && ingestAck.autoRegistered == true) {
        "severity (routed) · proposedSeverityIgnored (dropped) · autoRegistered (unreviewed kind) are THREE facts, not one"
    }
    check(ingestAck.dedupeKey == published.dedupeKey) { "the ack must echo the dedupe_key that was sent" }
    check(ingestAck.disposition == "recorded") { "first raise is 'recorded'; a retry must come back 'deduped'" }

    // Clear is keyed on the VENDOR's dedupe_key, snake on the wire, and `cleared:0` is a success.
    val clearJson = ConnectMappers.camel.writeValueAsString(
        AlertClearRequest(dedupeKey = published.dedupeKey!!, reason = "no_longer_present", source = "twin-eas", siteRef = "dec-us-denver"),
    )
    listOf("dedupe_key", "reason", "source", "site_ref").forEach {
        check(clearJson.contains("\"$it\"")) { "alerts/clear must serialize snake field $it: $clearJson" }
    }
    check(!clearJson.contains("dedupeKey")) { "alerts/clear must not leak camelCase: $clearJson" }
    check(ConnectMappers.camel.readValue<AlertClearAck>("""{"cleared":0}""").cleared == 0) {
        "cleared:0 must bind as 0, not null — it is an idempotent SUCCESS and must not read as 'no answer'"
    }

    // §8's ack is camelCase even though its request bodies are snake — parse it with the right mapper.
    val ack = ConnectMappers.camel.readValue<WebhookAck>(
        """{"accepted":true,"integrationId":"5dfba5cd-fd74-4fb8-9c73-2a495419f863","receivedAt":"2026-08-01T00:00:00Z"}""",
    )
    check(ack.accepted == true && ack.integrationId != null) { "the §8 ack binds off the CAMEL mapper, not snake" }

    // The read half is written against the contract, since no key holds alert:read yet.
    val q = ConnectMappers.camel.writeValueAsString(AlertQueryRequest(siteRef = "dec-us-denver", source = listOf("twin-eas"), limit = 500))
    listOf("site_ref", "source", "limit").forEach { check(q.contains("\"$it\"")) { "alerts/query must serialize snake field $it: $q" } }
    check(!q.contains("siteRef")) { "alerts/query must not leak camelCase: $q" }
    // ⚠ This fixture is the shape the DEPLOYED SERVER SENT on 2026-08-01, not the shape §8.2 describes:
    // snake_case ENVELOPE (`site_id`) with camelCase ROWS (`alertId`, `nativeLevel`, `dedupeKey`), the
    // same split §6.5's impression rows use. It was authored snake-all-through, which made it agree with
    // a real DTO bug — three fields bound to null and twin's first read-back nearly reported them as
    // "the server omits these". A fixture copied from a doc validates the doc, not the integration.
    val row = ConnectMappers.camel.readValue<AlertQueryResponse>(
        """{"site_id":"84f2a1c1","count":1,"truncated":false,"summary":{"active":1},
           "alerts":[{"alertId":"a-1","source":"twin-eas","kind":"gate_exit_unpaid","severity":"info",
           "nativeLevel":"critical","status":"active","dedupeKey":"CS-01:$epc:$at","zoneCode":"CS-01",
           "occurredAt":"2026-08-01T03:16:00Z","subjectRef":"$epc","payload":{"antenna_group":"A2"}}]}
        """.trimIndent(),
    )
    check(row.siteId == "84f2a1c1" && row.summary["active"] == 1) { "the ENVELOPE is snake_case: site_id + summary must bind" }
    val r = row.alerts.single()
    check(r.severity == "info" && r.nativeLevel == "critical") {
        "severity (routed) and nativeLevel (proposed) must bind SEPARATELY — reporting one without the other loses the finding"
    }
    check(r.alertId == "a-1" && r.dedupeKey == "CS-01:$epc:$at" && r.zoneCode == "CS-01" && r.occurredAt != null) {
        "camelCase ROW fields must bind: alertId/dedupeKey/zoneCode/occurredAt — snake names here silently yield null"
    }
    check(r.subjectRef == epc) { "subjectRef must bind at the TOP level of a row, not only inside payload" }
    check(r.payload["antenna_group"] == "A2") { "the vendor's own fields must come back verbatim in payload" }
    log.info(
        "[PASS] §8.1 alarm envelope — top-level vendor fields · both subject spellings · §2 nesting · " +
            "BYTE-IDENTICAL through both mappers · §6.6 ingest ack (3 severity facts) · clear keyed on dedupe_key",
    )
}

/** The richest offline test: a localhost POST loop through the real OutboundReceiver. */
private fun outboundReceiverLoopback() {
    val secret = "outbound-verify-secret"
    val receiver = OutboundReceiver(verifySecret = secret, port = 0, path = "/hooks/m8trx")
    val port = receiver.start()
    try {
        val http = HttpClient.newHttpClient()
        val url = "http://127.0.0.1:$port/hooks/m8trx"
        val stk = StocktakeResult("sess-loop-1", "site-1", "complete", 100, 100, 0, 0, 0.0, "2026-06-27T10:00:00Z")
        val body = ConnectMappers.camel.writeValueAsBytes(stk)
        val sig = Hmac.signatureHeader(secret, body)

        check(post(http, url, body, sig).statusCode() == 200) { "valid signed stocktake_result must ack 200" }

        val replay = post(http, url, body, sig)
        check(replay.statusCode() == 200) { "replayed sessionId must still ack 200" }
        check(replay.body().contains("dedup")) { "replay must be flagged deduped: ${replay.body()}" }

        val tampered = ConnectMappers.camel.writeValueAsBytes(stk.copy(missingCount = 5))
        check(post(http, url, tampered, sig).statusCode() == 401) { "tampered body (stale sig) must be rejected 401" }
        check(post(http, url, body, null).statusCode() == 401) { "missing signature must be rejected 401" }

        receiver.failMode = true
        val stk2 = stk.copy(sessionId = "sess-loop-2")
        val body2 = ConnectMappers.camel.writeValueAsBytes(stk2)
        check(post(http, url, body2, Hmac.signatureHeader(secret, body2)).statusCode() == 500) {
            "failMode must return 500 to drive core retry/poison"
        }
        receiver.failMode = false

        check(receiver.accepted.get() == 1) { "accepted should be 1, got ${receiver.accepted.get()}" }
        check(receiver.deduped.get() == 1) { "deduped should be 1, got ${receiver.deduped.get()}" }
        check(receiver.rejected.get() == 2) { "rejected should be 2 (tamper + missing-sig), got ${receiver.rejected.get()}" }
        check(receiver.failed.get() == 1) { "failed should be 1, got ${receiver.failed.get()}" }
        log.info("[PASS] OutboundReceiver loopback: accept / dedupe / tamper-reject / missing-sig-reject / failMode")
    } finally {
        receiver.stop()
    }
}

/** The live drivers' OFFLINE paths: dry-run request bodies + the pure SFTP CSV formatter. */
private fun dryRunAndFormatterChecks() {
    val client = ConnectClient(ConnectConfig.fromEnv())

    val provisionJson = Provisioner(client).dryRunInboundWebhook("posfeed", listOf("sale_event", "product_catalog"), hmacSecret = "s3cr3t")
    listOf("integration_type", "data_type", "endpoint_config", "hmac_secret").forEach {
        check(provisionJson.contains("\"$it\"")) { "dryRunInboundWebhook must contain $it: $provisionJson" }
    }

    val keyJson = ApiKeyBootstrap(client).dryRun(name = "twin-sim", scopes = listOf("scan:submit", "inventory:create"))
    check(keyJson.contains("scan:submit")) { "api-key dry-run must contain the requested scopes: $keyJson" }

    val csv = SftpDropDriver.pricingUpdatesCsv(listOf("SKU-1" to 1999L, "SKU-2" to 2999L))
    check(csv.startsWith("sku,price_minor,currency\r\n")) { "SFTP CSV must have a header row with currency: $csv" }
    check(csv.contains("SKU-1,1999,USD\r\n")) { "SFTP CSV must carry the currency on every data row: $csv" }

    val quoted = SftpDropDriver.toCsv(listOf("a", "b"), listOf(listOf("x,y", "he said \"hi\"")))
    check(quoted.contains("\"x,y\"")) { "SFTP CSV must quote comma fields: $quoted" }
    check(quoted.contains("\"he said \"\"hi\"\"\"")) { "SFTP CSV must double internal quotes: $quoted" }
    log.info("[PASS] dry-run request shapes + SFTP CSV formatter")
}

/** The sale-stream EPC loader (SaleStream.loadFloorEpcs): floor-only, artifacts excluded, distinct. */
private fun saleStreamEpcLoader() {
    val denver = Path.of("reference/data/chain/stores/dec-us-denver/epcs.csv")
    if (!Files.exists(denver)) {
        log.warn("[SKIP] sale-stream EPC loader — {} not found (run from repo root)", denver)
        return
    }
    val excl = setOf("3039606303C19FC0008F4287")
    val epcs = loadFloorEpcs(denver, excl)
    check(epcs.isNotEmpty()) { "loadFloorEpcs returned no floor EPCs" }
    check(epcs.toSet().size == epcs.size) { "loadFloorEpcs must return distinct EPCs" }
    check(excl.none { it in epcs }) { "loadFloorEpcs must drop excluded EPCs" }
    check(epcs.none { it.isBlank() }) { "loadFloorEpcs must drop blank EPCs" }
    log.info("[PASS] sale-stream EPC loader: {} floor EPCs (distinct, BOH + artifacts excluded)", epcs.size)
}

/**
 * Mode-3 planogram directive (AS-BUILT ingest #64): snake_case on the inbound plane, round-trips, and the
 * driver maps the REAL builder output (`build_planogram.py` → planogram.json) to the as-built directive.
 */
private fun planogramDirectiveCasing() {
    val directive = PlanogramDirective(
        name = "Twin planogram — dec-us-denver (smoke)",
        externalDirectiveId = "TWIN-PLN-TEST-1",
        effectiveDate = "2026-07-01T00:00:00Z",
        targets = listOf(
            DirectiveTarget(
                siteId = "site-uuid-1",
                rawFixtureCode = "GB-R3-U1",
                rawItemIdentifier = "3608449847032",
                requiredQuantity = 4,
                facingCount = 1,
                positionSequence = 1,
                displayLevel = 2,
            ),
            DirectiveTarget(siteId = "site-uuid-1", rawFixtureCode = "WALL-A2", requiredQuantity = 8),
        ),
    )
    val json = ConnectMappers.snake.writeValueAsString(directive)
    listOf(
        "external_directive_id", "effective_date", "targets", "site_id", "raw_fixture_code",
        "raw_item_identifier", "required_quantity", "facing_count", "position_sequence", "display_level",
    ).forEach {
        check(json.contains("\"$it\"")) { "planogram_directive must serialize snake field $it: $json" }
    }
    listOf("externalDirectiveId", "rawFixtureCode", "requiredQuantity", "facingCount").forEach {
        check(!json.contains(it)) { "inbound plane must not leak camelCase $it: $json" }
    }
    check(json.contains("\"raw_item_identifier\":\"3608449847032\"")) { "first target keeps its EAN: $json" }
    check(ConnectMappers.snake.readValue<PlanogramDirective>(json) == directive) { "planogram_directive must round-trip" }

    // map the REAL Denver doc → directive (proves build_planogram.py ⇄ the as-built mapping agree)
    val denver = Path.of("reference/data/chain/stores/dec-us-denver/planogram.json")
    if (Files.exists(denver)) {
        val doc = ConnectMappers.snake.readValue<PlanogramDocument>(Files.readAllBytes(denver))
        val driver = PlanogramDirectiveDriver(WebhookClient(ConnectConfig.fromEnv()))
        val mapped = driver.toDirective(doc, siteId = "denver-uuid", fixtures = setOf("GB-R3-U1"))
        check(mapped.targets.isNotEmpty()) { "GB-R3-U1 slice must produce targets" }
        check(mapped.targets.all { it.siteId == "denver-uuid" && it.rawFixtureCode == "GB-R3-U1" && it.requiredQuantity > 0 }) {
            "mapped targets must carry the site UUID + fixture + a positive qty"
        }
        check(mapped.targets.all { it.rawItemIdentifier?.length == 13 }) { "EAN raw_item_identifier must be 13 digits" }
        log.info("[PASS] planogram directive (as-built #64): casing + round-trip + mapped {} Denver GB-R3-U1 targets", mapped.targets.size)
    } else {
        log.warn("[PASS] planogram directive (as-built #64): casing + round-trip (Denver planogram.json absent — run scripts/build_planogram.py)")
    }
}

/**
 * Inventory-movement (remediation demo, AS-PROPOSED services S178): snake_case on the inbound plane,
 * round-trips. Mirrors [planogramDirectiveCasing]'s casing assertion shape for the new ingester.
 */
private fun inventoryMovementCasing() {
    val movement = InventoryMovement(
        externalMovementId = "TWIN-MOV-TEST-1",
        siteId = "site-uuid-1",
        toFixtureCode = "GB-R3-U1",
        items = listOf(
            MovementItem(epc = "3039606303C19FC00021C51C"),
            MovementItem(epc = "3039606303C19FC0005756B1"),
        ),
        movementType = "relocation",
    )
    val json = ConnectMappers.snake.writeValueAsString(movement)
    listOf(
        "external_movement_id",
        "site_id",
        "to_fixture_code",
        "items",
        "epc",
        "movement_type",
    ).forEach {
        check(json.contains("\"$it\"")) { "inventory_movement must serialize snake field $it: $json" }
    }
    listOf("externalMovementId", "toFixtureCode", "movementType").forEach {
        check(!json.contains(it)) { "inbound plane must not leak camelCase $it: $json" }
    }
    check(!json.contains("to_zone_id")) { "null one-of fields must be omitted (NON_NULL): $json" }
    check(json.contains("\"to_fixture_code\":\"GB-R3-U1\"")) { "to_fixture_code must carry the target fixture: $json" }
    check(ConnectMappers.snake.readValue<InventoryMovement>(json) == movement) { "inventory_movement must round-trip" }
    log.info("[PASS] inventory movement (as-proposed S178): casing + round-trip, {} items", movement.items.size)
}

/**
 * Full-loop plan integrity (CORE-REQ-005 part 1): [FullLoopDriver.plan] is pure/offline (reads local data
 * files, no core), so we assert the composed plan's invariants on the REAL Denver GB-R3-U1 slice — drift is
 * bounded by on-floor stock, floor (drift) and back-of-house (relocate) pools are disjoint, BOH is consumed
 * once, and remediation never lowers observed. This proves the composition before any live wiring.
 */
private fun fullLoopPlan() {
    val siteIds = Path.of("reference/data/chain/site_ids.csv")
    val denverPj = Path.of("reference/data/chain/stores/dec-us-denver/planogram.json")
    val denverEpcs = Path.of("reference/data/chain/stores/dec-us-denver/epcs.csv")
    if (!Files.exists(siteIds) || !Files.exists(denverPj) || !Files.exists(denverEpcs)) {
        log.warn("[SKIP] full-loop plan — site_ids.csv / Denver planogram.json / epcs.csv absent (run from repo root)")
        return
    }
    val plan = FullLoopDriver(ConnectConfig.fromEnv()).plan(
        FullLoopDriver.LoopParams(
            stores = listOf("dec-us-denver"),
            fixtures = setOf("GB-R3-U1"),
            driftPerTarget = 2,
            remediate = RemediateMode.BOTH,
            seed = 42L,
        ),
    )
    if (plan.targets.isEmpty()) {
        log.warn("[SKIP] full-loop plan — 0 targets (GB-R3-U1 not in Denver planogram, or Denver not in site_ids)")
        return
    }
    val allDrift = ArrayList<String>()
    val allReloc = ArrayList<String>()
    for (t in plan.targets) {
        check(t.requiredQty > 0) { "target ${t.fixture}/${t.sku} must have required_qty > 0" }
        check(t.driftPicks.size == minOf(2, t.onFloorNow)) { "driftPerTarget=2 → picks=min(2,onFloor): ${t.fixture}/${t.sku}" }
        check(t.driftPicks.toSet().size == t.driftPicks.size) { "drift picks must be distinct: ${t.fixture}/${t.sku}" }
        check(t.survivingFloor.size == t.onFloorNow - t.driftPicks.size) { "surviving = onFloor - drift: ${t.fixture}/${t.sku}" }
        check(t.driftPicks.toSet().intersect(t.survivingFloor.toSet()).isEmpty()) { "drift ∩ surviving must be empty: ${t.fixture}" }
        check(t.driftPicks.toSet().intersect(t.relocatePicks.toSet()).isEmpty()) { "floor(drift) ∩ BOH(relocate) must be empty: ${t.fixture}" }
        check(t.relocatePicks.size <= t.bohAvailable) { "relocate picks can't exceed BOH available: ${t.fixture}/${t.sku}" }
        check(t.observedAfterRemediate >= t.observedAfterDrift) { "remediation must not lower observed: ${t.fixture}/${t.sku}" }
        allDrift += t.driftPicks
        allReloc += t.relocatePicks
    }
    check(allDrift.toSet().size == allDrift.size) { "no EPC may be drifted by two targets" }
    check(allReloc.toSet().size == allReloc.size) { "no BOH EPC may be relocated by two targets (consumption)" }
    log.info(
        "[PASS] full-loop plan (CORE-REQ-005): {} Denver GB-R3-U1 target(s), drift+relocate disjoint + BOH consumed once",
        plan.targets.size,
    )
}

/**
 * Stress-campaign plan integrity (CORE-REQ-005 part 2): [StressHarness.plan] is pure/offline, so we assert
 * the campaign it builds on the real Denver floor — every requested arm is represented, NoScope jobs carry a
 * distinct unsold EPC while the SKU arms carry none, and the dedup-replay + unmapped-store edge probes are
 * present. Proves the at-scale campaign shape before any live fire.
 */
private fun stressPlan() {
    val siteIds = Path.of("reference/data/chain/site_ids.csv")
    val denverEpcs = Path.of("reference/data/chain/stores/dec-us-denver/epcs.csv")
    if (!Files.exists(siteIds) || !Files.exists(denverEpcs)) {
        log.warn("[SKIP] stress plan — site_ids.csv / Denver epcs.csv absent (run from repo root)")
        return
    }
    val plan = StressHarness(ConnectConfig.fromEnv()).plan(
        StressHarness.StressParams(stores = listOf("dec-us-denver"), salesPerStore = 30, seed = 7L),
    )
    check(plan.jobs.isNotEmpty()) { "stress plan produced no jobs" }
    check(plan.jobs.map { it.arm }.toSet() == setOf(SaleArm.NOSCOPE, SaleArm.STORE_XREF, SaleArm.SITE_SCOPED)) {
        "all three site-resolution arms must be represented"
    }
    val noscope = plan.jobs.filter { it.arm == SaleArm.NOSCOPE && it.note.isEmpty() }
    check(noscope.all { it.epc != null }) { "NoScope jobs must carry an EPC" }
    check(noscope.mapNotNull { it.epc }.toSet().size == noscope.size) { "NoScope EPCs must be distinct (no double-sell)" }
    check(plan.jobs.filter { it.arm != SaleArm.NOSCOPE }.all { it.epc == null && it.sku.isNotEmpty() }) {
        "SKU arms must carry a SKU and no EPC"
    }
    check(plan.jobs.any { it.storeCode == StressHarness.UNMAPPED_STORE }) { "unmapped-store quarantine probe must be present" }
    check(plan.jobs.groupingBy { it.saleId }.eachCount().any { it.value > 1 }) { "dedup-replay (duplicate external_sale_id) must be present" }
    log.info("[PASS] stress plan (CORE-REQ-005 part 2): {} jobs across 3 arms + dedup + unmapped probes", plan.jobs.size)
}

private fun post(http: HttpClient, url: String, body: ByteArray, signature: String?): HttpResponse<String> {
    val builder = HttpRequest.newBuilder().uri(URI.create(url)).header("Content-Type", "application/json")
    if (signature != null) builder.header("X-M8TRX-Signature", signature)
    builder.POST(HttpRequest.BodyPublishers.ofByteArray(body))
    return http.send(builder.build(), HttpResponse.BodyHandlers.ofString())
}

// ── recent window (2026-10-12) ────────────────────────────────────────────────────────────────────────────

private val CHAIN: Path = Path.of("reference/data/chain")

/**
 * The ten-store plans: one external ref per store (a shared ref would make each send rebuild the last store's
 * targets), and the curated 28-line grain spread over every department wall a store has.
 */
private fun tenStorePlanRefs() {
    val keys = ChainKeys.load()
    val date = java.time.LocalDate.of(2026, 10, 12)
    val refs = keys.stores.map { PlanogramDirectiveDriver.externalRef(it.slug, date) }
    check(refs.size == 10) { "ten stores in the key export, got ${refs.size}" }
    check(refs.toSet().size == refs.size) { "per-store external refs must be distinct: $refs" }
    check(refs.all { Regex("PLN-dec-[a-z]{2}-[a-z]+-20261012").matches(it) }) { "ref shape PLN-<slug>-<yyyymmdd>: $refs" }
    check(PlanogramDirectiveDriver.externalRef("dec-us-nyc", date.plusDays(1)) != PlanogramDirectiveDriver.externalRef("dec-us-nyc", date)) {
        "a new plan version must get a new ref"
    }
    val driver = PlanogramDirectiveDriver(WebhookClient(ConnectConfig.fromEnv()))
    for (st in keys.stores) {
        val walls = st.fixtures.filter { !it.department.isNullOrBlank() }.associate { it.code to it.department!! }
        val doc = driver.loadDocument(CHAIN.resolve("stores/${st.slug}/planogram.json"))
        val lines = PlanogramDirectiveDriver.curate(doc, walls)
        check(lines.size == PlanogramDirectiveDriver.CURATED_LINES) { "${st.slug}: curated plan must be 28 lines, got ${lines.size}" }
        check(lines.all { it.fixtureCode in walls }) { "${st.slug}: every curated line sits on a department wall" }
        val wallsInPlan = doc.lines.map { it.fixtureCode }.filter { it in walls }.toSet()
        val distinctWalls = lines.map { it.fixtureCode }.toSet().size
        check(distinctWalls == minOf(28, wallsInPlan.size)) {
            "${st.slug}: one line per wall while walls last — $distinctWalls of ${wallsInPlan.size}"
        }
        check(
            lines.map {
                walls.getValue(it.fixtureCode)
            }.toSet() == wallsInPlan.map { walls.getValue(it) }.toSet(),
        ) { "${st.slug}: every department is covered" }
        check(lines.map { it.fixtureCode to it.ean }.toSet().size == lines.size) { "${st.slug}: no duplicate (wall, sku) target" }
        check(PlanogramDirectiveDriver.curate(doc, walls) == lines) { "${st.slug}: curation must be deterministic" }
    }
    log.info("[recent] ten-store plans: 10 distinct refs, 28 curated lines each, every department wall covered ✓")
}

/** A backdated sale carries its own `occurred_at`, inside the store's hours, spread across the day; each EPC sells once. */
private fun datedSaleOccurredAt() {
    val recent = RecentDay(chainDir = CHAIN)
    val date = java.time.LocalDate.of(2026, 10, 6) // a Tuesday in the recent window, already in the past
    val day = checkNotNull(recent.run("dec-us-denver", date)) { "Denver is open on $date" }
    val plan = DatedStream.allocate(
        day,
        DatedStream.loadEpcRows(CHAIN.resolve("stores/dec-us-denver/epcs.csv")),
        emptySet(),
        "selftest",
        DatedStream.loadCatalog(CHAIN.resolve("stores/dec-us-denver/assortment.csv")),
    )
    check(plan.sales.size in 150..450) { "Denver weekday volume from the model, got ${plan.sales.size} transactions" }
    val first = plan.sales.first()
    val json = ConnectMappers.snake.writeValueAsString(DatedStream.toSaleEvent(first))
    check(json.contains("\"occurred_at\":\"${first.at}\"")) { "a backdated sale must carry its own occurred_at (${first.at}): $json" }
    check(first.at.isBefore(java.time.Instant.now())) { "the self-test day is in the past" }
    val zone = recent.store("dec-us-denver").zone
    val local = plan.sales.map { it.at.atZone(zone) }
    check(local.all { it.toLocalDate() == date && it.hour in 10..20 }) { "every sale on $date inside 10:00–21:00 local" }
    check(local.map { it.hour }.toSet().size >= 10) { "sales spread across the operating hours, not a burst: hours ${local.map { it.hour }.toSet()}" }
    val epcs = plan.sales.flatMap { it.epcs }
    check(epcs.toSet().size == epcs.size) { "each EPC sells once" }
    // since the substitute price band (2026-12) a line may be dropped as out of band; a department running OUT is still not expected
    check(plan.droppedLines == plan.droppedOutOfBand && plan.droppedOutOfBand <= 5) {
        "only a few out-of-band drops on a stocked store: ${plan.droppedLines} dropped, ${plan.droppedOutOfBand} out of band"
    }
    val brEpcs = DatedStream.loadEpcRows(CHAIN.resolve("stores/dec-us-denver/epcs.csv")).filter { it.backOfHouse }.map { it.epc }.toSet()
    check(brEpcs.isNotEmpty() && epcs.none { it in brEpcs }) { "a sale never takes a back-room unit" }
    check(plan.sales.map { it.saleId }.toSet().size == plan.sales.size) { "external_sale_id unique per sale" }
    check(json.contains("\"external_sale_id\"") && !json.contains("externalSaleId")) { "webhook plane stays snake_case: $json" }
    val again = DatedStream.allocate(
        day,
        DatedStream.loadEpcRows(CHAIN.resolve("stores/dec-us-denver/epcs.csv")),
        emptySet(),
        "selftest",
        DatedStream.loadCatalog(CHAIN.resolve("stores/dec-us-denver/assortment.csv")),
    )
    check(again.sales == plan.sales) { "allocation must be deterministic" }
    val excluded = DatedStream.allocate(
        day,
        DatedStream.loadEpcRows(CHAIN.resolve("stores/dec-us-denver/epcs.csv")),
        epcs.take(50).toSet(),
        "selftest",
        DatedStream.loadCatalog(CHAIN.resolve("stores/dec-us-denver/assortment.csv")),
    )
    check(excluded.sales.flatMap { it.epcs }.none { it in epcs.take(50).toSet() }) { "a sold/reserved EPC never sells again" }
    log.info(
        "[recent] dated sale: {} txn / {} units on {} (floor only, substituted {}), first occurred_at {} ✓",
        plan.sales.size,
        plan.units,
        date,
        plan.substitutedLines,
        first.at,
    )
}

/** A day alarm's envelope carries the crossing's own time as `occurred_at` and the store's gate as `zone_ref`. */
private fun alarmDayEnvelope() {
    val at = java.time.Instant.parse("2026-10-13T20:07:00Z")
    val a = AlarmDay.PlannedAlarm("dec-us-denver-s0", "dec-us-denver", at, "CS-01", "3039606303C19FC000000001", "3608439438110", scripted = true)
    val json = ConnectMappers.snake.writeValueAsString(
        AlarmDay.envelope(AlarmDriver(WebhookClient(ConnectConfig.fromEnv()), ConnectClient(ConnectConfig.fromEnv())), "twin-eas", a),
    )
    check(json.contains("\"occurred_at\":\"2026-10-13T20:07:00Z\"")) { "alarm occurred_at = the event time: $json" }
    check(json.contains("\"zone_ref\":\"CS-01\"") && json.contains("\"site_ref\":\"dec-us-denver\"")) { "gate code + site slug: $json" }
    check(json.contains("\"dedupe_key\":\"CS-01:3039606303C19FC000000001:${at.toEpochMilli()}\"")) { "dedupe key gate:epc:millis: $json" }
    val script = AlarmDay.parseScript("dec-us-denver@14:07, dec-kr-seoul@11:30")
    check(script == listOf("dec-us-denver" to java.time.LocalTime.of(14, 7), "dec-kr-seoul" to java.time.LocalTime.of(11, 30))) {
        "script parse: $script"
    }
    log.info("[recent] alarm day envelope: occurred_at = event time, zone_ref = gate ✓")
}

/** N moves per store: distinct ids and walls, back-of-house units only, never a unit twice. */
private fun multiStoreMoves() {
    val date = java.time.LocalDate.of(2026, 10, 12)
    val moves = ChainKeys.load().stores.flatMap { planMoves(CHAIN, it.slug, date, 3, RecentDay.HISTORY_SEED, emptySet()) }
    check(moves.size == 30) { "3 moves × 10 stores, got ${moves.size}" }
    check(moves.map { it.extId }.toSet().size == moves.size) { "movement ids distinct" }
    check(moves.groupBy { it.store }.values.all { ms -> ms.map { it.toFixture }.toSet().size == ms.size }) { "distinct walls per store-day" }
    val epcs = moves.flatMap { it.epcs }
    check(epcs.toSet().size == epcs.size) { "no unit moved twice" }
    check(moves.all { it.epcs.size in 2..6 }) { "2–6 units per move" }
    check(moves.all { it.toZoneId != null }) { "every destination wall has a zone in the key export" }
    check(
        planMoves(CHAIN, "dec-us-denver", date, 3, RecentDay.HISTORY_SEED, emptySet()) == moves.filter {
            it.store == "dec-us-denver"
        },
    ) { "deterministic" }
    log.info("[recent] multi-store moves: 30 moves, distinct ids/walls/units ✓")
}

/**
 * Restock moves on a synthetic store-day: picks exactly the sold wall units' EANs from the stockroom, skips
 * stockroom sales and unsent sales, honors the ledger on a re-run, resolves placements first, and reports shortfall.
 */
private fun restockMovesPlan() {
    val date = java.time.LocalDate.of(2026, 10, 6)
    fun row(n: Int, ean: String, fixture: String) = DatedStream.EpcRow("E%03d".format(n), ean, fixture)
    val rows = listOf(
        row(1, "A", "W1"), row(2, "A", "W1"), row(3, "A", "W1"), // wall W1 holds A x3
        row(4, "B", "W2"), // wall W2 holds B x1
        row(5, "D", "W3"), row(6, "D", "W3"), // wall W3 holds D x2 — the stockroom has none
        row(10, "A", "BR-01"), row(11, "A", "BR-01"), row(12, "A", "BR-02"), row(13, "A", "BR-02"), // stockroom A x6 with 16 and 17
        row(16, "A", "BR-02"), row(17, "A", "BR-01"),
        row(14, "B", "BR-01"), // stockroom B x1
        row(15, "A", "W1"), // a placed unit (see below)
    )
    val placements = mapOf("E015" to "W9") // E015 was moved onto W9 on an earlier day; the CSV still says W1
    val sales = listOf(
        DatedStream.PlannedSale("s-1", "s1", date.atStartOfDay().toInstant(java.time.ZoneOffset.UTC), listOf("E001", "E002", "E004", "E010")),
        DatedStream.PlannedSale("s-2", "s1", date.atStartOfDay().toInstant(java.time.ZoneOffset.UTC), listOf("E003")), // planned, never sent
        DatedStream.PlannedSale("s-3", "s1", date.atStartOfDay().toInstant(java.time.ZoneOffset.UTC), listOf("E005", "E006", "E015")),
        DatedStream.PlannedSale("o-1", "other", date.atStartOfDay().toInstant(java.time.ZoneOffset.UTC), listOf("E001")), // another store's row
    )
    val sent = setOf("s-1", "s-3", "o-1")
    // E010 sold from the stockroom (taken); E011 reserved by another date's plan
    val taken = setOf("E010", "E011") + placements.keys + setOf("E001", "E002", "E004", "E005", "E006")
    fun plan(ledger: Set<String>, pl: Map<String, String>, sentIds: Set<String> = sent, sl: List<DatedStream.PlannedSale> = sales) =
        RestockMoves.plan("s1", date, rows, sl, sentIds, taken, ledger, pl, mapOf("W1" to "zone-w1"))

    val p = plan(emptySet(), placements)
    val byKey = p.moves.associateBy { it.toFixture to it.ean }
    check(p.soldWallUnits == 6 && p.soldBohUnits == 1) { "sold: wall 6 (A x2 on W1, B on W2, D x2 on W3, A on W9), stockroom 1: $p" }
    check(byKey.keys == setOf("W1" to "A", "W2" to "B", "W9" to "A")) { "one move per sold (fixture, ean), placements resolved first: ${byKey.keys}" }
    check(byKey.getValue("W1" to "A").epcs == listOf("E012", "E013")) { "W1/A: the 2 sold, from the stockroom A (E010 sold, E011 reserved): $p" }
    check(byKey.getValue("W2" to "B").epcs == listOf("E014")) { "W2/B: the one stockroom B" }
    check(byKey.getValue("W9" to "A").epcs == listOf("E016")) { "W9/A: the placed unit that sold, next stockroom A: $p" }
    check(
        p.moves.all { m ->
            m.epcs.all { e -> rows.first { it.epc == e }.let { it.backOfHouse && it.ean == m.ean } }
        },
    ) { "only stockroom units of the sold EAN" }
    check(p.moves.flatMap { it.epcs }.toSet().size == p.units && p.units == 4) { "no unit moved twice, 4 units: $p" }
    check(p.shortfallUnits == 2) { "W3/D: 2 owed, the stockroom holds none → shortfall 2: $p" }
    check(byKey.getValue("W1" to "A").toZoneId == "zone-w1" && byKey.getValue("W2" to "B").toZoneId == null) { "zone ids from the key export" }
    check(p.moves.map { it.extId }.toSet().size == p.moves.size && p.moves.all { it.extId.startsWith("RS-s1-20261006-") }) { "ids distinct" }

    // a re-run after the sends is a no-op for the moves; the shortfall is still owed
    val sentEpcs = p.moves.flatMap { it.epcs }.toSet()
    val pl2 = placements + p.moves.flatMap { m -> m.epcs.map { it to m.toFixture } }
    val again = plan(sentEpcs, pl2)
    check(again.moves.isEmpty() && again.units == 0) { "idempotent re-run: ${again.moves}" }
    check(again.shortfallUnits == 2 && again.alreadyRestocked == 4) { "the shortfall persists, 4 already restocked: $again" }

    // more sales sent later the same date → only the new ones, with a fresh id suffix
    val later = sales + DatedStream.PlannedSale("s-4", "s1", date.atStartOfDay().toInstant(java.time.ZoneOffset.UTC), listOf("E003"))
    val laterPlan = plan(sentEpcs, pl2, sent + "s-4", later)
    check(laterPlan.moves.size == 1 && laterPlan.moves.single().let { it.toFixture == "W1" && it.epcs == listOf("E017") }) {
        "one new wall unit sold → one move of the next stockroom unit: ${laterPlan.moves}"
    }
    check(laterPlan.moves.single().extId.endsWith("-W1-A-2")) { "id suffix = units already moved: ${laterPlan.moves.single().extId}" }

    // nothing sent → nothing to restock
    check(plan(emptySet(), placements, emptySet()).let { it.moves.isEmpty() && it.shortfallUnits == 0 }) { "an unsent plan is not restocked" }

    // state files round-trip
    val dir = java.nio.file.Files.createTempDirectory("restock-selftest")
    val ledger = RestockMoves.ledgerFile(dir, date, 1L)
    RestockMoves.appendLedger(ledger, listOf("E012", "E013"))
    RestockMoves.appendLedger(ledger, listOf("E014"))
    check(RestockMoves.readLedger(ledger) == setOf("E012", "E013", "E014")) { "ledger round-trip" }
    val pf = dir.resolve("placements.csv")
    RestockMoves.appendPlacements(pf, listOf("E012"), "W1", date)
    RestockMoves.appendPlacements(pf, listOf("E014"), "W2", date)
    check(RestockMoves.readPlacements(pf) == mapOf("E012" to "W1", "E014" to "W2")) { "placements round-trip" }
    check(RestockMoves.readLedger(dir.resolve("absent")).isEmpty() && RestockMoves.readPlacements(dir.resolve("absent")).isEmpty()) {
        "absent = empty"
    }
    log.info("[restock] picks the sold EANs from the stockroom, skips unsent/stockroom sales, idempotent on re-run, shortfall counted ✓")
}

/**
 * Receiving (the unit-creating step before the restock): SGTIN-96 round-trip against the chain's own EPCs, the manifest
 * rule shared with the stream, minted EPCs unique / in the reserved block / EAN-decodable, ledger re-run sends nothing,
 * and the end-to-end dry chain sell -> receive -> restock plan refills 100 %.
 */
private fun receiveStockPlan() {
    // 1. the encoder is the chain's own: every sampled epcs.csv row re-encodes to itself and decodes to its EAN
    val denver = Path.of("reference/data/chain/stores/dec-us-denver/epcs.csv")
    if (Files.exists(denver)) {
        val sample = DatedStream.loadEpcRows(denver).filterIndexed { i, _ -> i % 50 == 0 }
        check(sample.isNotEmpty()) { "no sample rows" }
        sample.forEach { r ->
            check(Sgtin96.decodeEan(r.epc) == r.ean) { "decode ${r.epc} != ${r.ean}" }
            check(Sgtin96.encode(r.ean, Sgtin96.serial(r.epc)) == r.epc) { "re-encode ${r.epc}" }
            check(Sgtin96.serial(r.epc) < ReceiveStock.SERIAL_BASE) { "chain serial inside the receiving block: ${r.epc}" }
        }
    }

    // 2. the manifest rule: most sold first (ties by key), rounded up to cases of 6, optional cap
    val rule = DatedStream.manifestLines(mapOf("a" to 1, "b" to 6, "c" to 7, "d" to 7, "e" to 0), 99)
    check(rule.map { it.sku to it.expectedQuantity } == listOf("c" to 12, "d" to 12, "b" to 6, "a" to 6)) { "manifest rule: $rule" }
    check(DatedStream.manifestLines(mapOf("a" to 1, "b" to 6, "c" to 7), 2).map { it.sku } == listOf("c", "b")) { "manifest cap" }

    // 3. a synthetic store-day: three item codes, one of them with two sizes (EANs)
    fun ean(prefix12: String): String {
        val d = prefix12.map { it - '0' }
        return prefix12 + ((10 - d.withIndex().sumOf { (i, x) -> if (i % 2 == 0) x else 3 * x } % 10) % 10)
    }
    val eA = ean("360844984703")
    val eB = ean("360844984704")
    val eC1 = ean("360844984705")
    val eC2 = ean("360844984706")
    var n = 0
    fun unit(ean: String, itemCd: String, fixture: String) = DatedStream.EpcRow(Sgtin96.encode(ean, 1000L + n++), ean, fixture, itemCd)
    val wallA = List(8) { unit(eA, "I1", "W1") }
    val wallB = List(3) { unit(eB, "I2", "W2") }
    val wallC1 = List(2) { unit(eC1, "I3", "W3") }
    val wallC2 = List(1) { unit(eC2, "I3", "W3") }
    val bohA = listOf(unit(eA, "I1", "BR-02"))
    val rows = wallA + wallB + wallC1 + wallC2 + bohA
    val at = java.time.Instant.parse("2026-10-06T12:00:00Z")
    val date = java.time.LocalDate.of(2026, 10, 6)
    fun sale(id: String, store: String, units: List<DatedStream.EpcRow>) = DatedStream.PlannedSale(id, store, at, units.map { it.epc })
    val sales = listOf(
        sale("s-1", "s1", wallA.take(7)), // I1: 7 sold -> a case-rounded 12
        sale("s-2", "s1", wallB.take(1) + wallC1 + wallC2), // I2: 1 -> 6; I3: 3 over two EANs -> 6
        sale("s-3", "s1", listOf(wallA[7])), // planned, never sent
        sale("o-1", "other", listOf(wallA[0])), // another store's row
    )
    val sent = setOf("s-1", "s-2", "o-1")
    val soldWall = sales.filter { it.saleId in sent && it.store == "s1" }.flatMap { it.epcs }.toSet()
    fun plan(
        ledger: Set<String> = emptySet(),
        taken: Set<String> = emptySet(),
        sl: List<DatedStream.PlannedSale> = sales,
        sentIds: Set<String> = sent,
    ) = ReceiveStock.plan("s1", date, 20261016L, rows, sl, sentIds, ledger, taken)

    val p = plan()
    check(p.lines.map { it.sku to it.expectedQuantity } == listOf("I1" to 12, "I3" to 6, "I2" to 6)) { "manifest lines: ${p.lines}" }
    check(p.lines == DatedStream.manifestLines(mapOf("I1" to 7, "I2" to 1, "I3" to 3))) { "receipt lines = the stream's manifest lines" }
    check(p.units == 24 && p.targetUnits == 24 && p.soldUnits == 11) { "24 units = the manifest's cases: $p" }
    val byEan = p.toReceive.groupingBy { it.ean }.eachCount()
    check(byEan == mapOf(eA to 12, eB to 6, eC1 to 5, eC2 to 1)) { "per-EAN split (sold, surplus on the best seller): $byEan" }
    check(p.toReceive.map { it.epc }.toSet().size == 24) { "minted EPCs unique" }
    check(p.toReceive.none { r -> rows.any { it.epc == r.epc } }) { "no collision with the store's epcs" }
    check(p.toReceive.all { Sgtin96.decodeEan(it.epc) == it.ean }) { "every minted EPC decodes to its EAN" }
    check(p.toReceive.all { Sgtin96.serial(it.epc) in ReceiveStock.SERIAL_BASE until ReceiveStock.SERIAL_BASE + ReceiveStock.SERIAL_SPAN }) {
        "serials inside the receiving block"
    }
    check(p.toReceive.all { it.fixture == "BR-02" }) { "booked to a BR fixture of the store: ${p.toReceive.map { it.fixture }.toSet()}" }
    check(plan().toReceive == p.toReceive) { "deterministic from (seed, slug, date, ean, index)" }
    check(plan(sl = emptyList()).units == 0 && plan(sentIds = emptySet()).units == 0) { "nothing sold/sent -> nothing received" }

    // 4. ledger: a re-run receives nothing; a half-done run resumes with the same EPCs; later sales add only the new units
    val all = p.toReceive.map { it.epc }.toSet()
    check(plan(ledger = all, taken = all).let { it.units == 0 && it.alreadyReceived == 24 }) { "ledger re-run receives nothing" }
    val firstFive = p.toReceive.take(5).map { it.epc }.toSet()
    val resumed = plan(ledger = firstFive, taken = firstFive)
    check(resumed.toReceive.map { it.epc }.toSet() == all - firstFive) { "a resumed run mints the same remaining EPCs" }
    val extra = List(6) { DatedStream.EpcRow(Sgtin96.encode(eA, 5000L + it), eA, "W1", "I1") } // 6 more I1 sold later the same date
    val more = sales + sale("s-4", "s1", extra)
    val moreRows = rows + extra
    val grown = ReceiveStock.plan("s1", date, 20261016L, moreRows, more, sent + "s-4", all, all)
    check(
        grown.units == 6 && grown.toReceive.all {
            it.ean == eA
        } && grown.toReceive.none { it.epc in all },
    ) { "13 sold -> 18: 6 new units only: ${grown.units}" }
    // a collision with an earlier receipt re-draws; the plan stays whole
    val clash = plan(taken = setOf(p.toReceive.first().epc))
    check(clash.units == 24 && clash.toReceive.first().epc != p.toReceive.first().epc && clash.toReceive.first().ean == p.toReceive.first().ean) {
        "a taken EPC is re-drawn, never reused"
    }

    // 5. state files round-trip
    val dir = Files.createTempDirectory("receive-selftest")
    ReceiveStock.appendStock(ReceiveStock.stockFile(dir), ReceiveStock.ledgerFile(dir, date, 1L), p.toReceive.take(3))
    ReceiveStock.appendStock(ReceiveStock.stockFile(dir), ReceiveStock.ledgerFile(dir, date, 1L), p.toReceive.drop(3).take(2))
    check(ReceiveStock.readStock(ReceiveStock.stockFile(dir)) == p.toReceive.take(5)) { "received-stock.csv round-trip" }
    check(RestockMoves.readLedger(ReceiveStock.ledgerFile(dir, date, 1L)) == p.toReceive.take(5).map { it.epc }.toSet()) { "receive ledger" }
    check(ReceiveStock.readStock(dir.resolve("absent")).isEmpty()) { "absent stock = empty" }

    // 6. the dry chain: sell -> (stockroom holds 1 A) restock refills little -> receive -> restock refills everything
    fun restock(extra: List<DatedStream.EpcRow>) = RestockMoves.plan("s1", date, rows + extra, sales, sent, soldWall, emptySet(), emptyMap())
    val before = restock(emptyList())
    check(before.soldWallUnits == 11 && before.units == 1 && before.shortfallUnits == 10) { "before receiving: 1 of 11 refilled: $before" }
    val after = restock(ReceiveStock.stockRows(p.toReceive, "s1"))
    check(after.soldWallUnits == 11 && after.units == 11 && after.shortfallUnits == 0) { "after receiving: 11 of 11 refilled, shortfall 0: $after" }
    check(after.moves.flatMap { it.epcs }.toSet().size == 11) { "no unit moved twice" }
    log.info(
        "[receive] SGTIN-96 round-trip, manifest rule shared, minted EPCs unique/in-block/EAN-decodable, ledger resume, dry chain refills 11/11 (was 1/11) ✓",
    )
}

/**
 * The dated stream sells what the store HOLDS (seed ∪ received, at current fixtures), not the seed alone: a store whose
 * seed is all sold still sells from received units; the sold-log and the missing list never sell; a moved unit carries
 * its moved fixture; a plan is deterministic and survives the plan file round-trip (the freeze).
 */
private fun datedStreamSellsOnHand() {
    val slug = "dec-us-denver"
    val date = java.time.LocalDate.of(2026, 10, 6)
    val day = checkNotNull(RecentDay(chainDir = CHAIN).run(slug, date)) { "Denver is open on $date" }
    val seed = DatedStream.loadEpcRows(CHAIN.resolve("stores/$slug/epcs.csv"))
    val cat = DatedStream.loadCatalog(CHAIN.resolve("stores/$slug/assortment.csv"))
    val dir = java.nio.file.Files.createTempDirectory("onhand-selftest")
    try {
        // received: one new unit per seed unit, same EAN, booked to the stockroom
        val received = seed.mapIndexed { i, r ->
            ReceiveStock.ReceivedRow(Sgtin96.encode(r.ean, 9_000_000L + i), r.ean, slug, "BR-09", date.minusDays(1))
        }
        val other = received.first().copy(slug = "dec-fr-paris", epc = Sgtin96.encode(received.first().ean, 8_999_999L))
        val recFile = dir.resolve("receive/received-stock.csv")
        ReceiveStock.appendStock(recFile, dir.resolve("receive/x.sent"), received + other)
        val moved = received.take(5).map { it.epc }
        val plFile = dir.resolve("moves/placements.csv")
        RestockMoves.appendPlacements(plFile, moved, "FLOOR-MOVED", date.minusDays(1))
        val src = DatedStream.StockSources(recFile, plFile, dir.resolve("stock/missing-epcs.txt"))

        val held = DatedStream.onHand(CHAIN, slug, src)
        check(held.size == seed.size * 2) { "on hand = seed + received of THIS store only: ${held.size} vs ${seed.size * 2}" }
        check(held.map { it.epc }.toSet().size == held.size) { "de-duplicated by EPC" }
        check(held.none { it.epc == other.epc }) { "another store's received unit is not this store's stock" }
        check(held.filter { it.epc in moved }.all { it.fixture == "FLOOR-MOVED" && !it.backOfHouse }) { "a moved unit carries its moved fixture" }
        check(held.filter { it.epc in received.map { r -> r.epc } && it.epc !in moved }.all { it.fixture == "BR-09" && it.backOfHouse }) {
            "an unmoved received unit keeps its received fixture"
        }
        check(held.filter { it.epc in received.map { r -> r.epc } }.all { it.itemCd.isNotBlank() }) {
            "a received unit resolves its item code (the restock manifest counts by it)"
        }

        // zero seed left: every seed unit is in the sold-log, the stream sells from received
        val soldSeed = seed.map { it.epc }.toSet()
        val recSet = received.map { it.epc }.toSet()
        // only the 5 moved units are on the floor: a store whose floor is empty sells those and nothing from the back room
        val floorOnly = DatedStream.allocate(day, held, soldSeed, "selftest", cat)
        check(floorOnly.sales.flatMap { it.epcs }.all { it in moved }) { "floor guard: back-room (BR-09) units never sell" }
        val floorHeld = held.map { if (it.epc in recSet) it.copy(fixture = "FLOOR-MOVED") else it }
        val plan = DatedStream.allocate(day, floorHeld, soldSeed, "selftest", cat)
        val sold = plan.sales.flatMap { it.epcs }
        check(sold.isNotEmpty() && plan.droppedLines == 0) {
            "a store with no seed left still sells: ${sold.size} units, ${plan.droppedLines} dropped"
        }
        check(sold.all { it in recSet }) { "only received units sell when the seed is gone" }
        check(sold.none { it in soldSeed }) { "a sold-log unit never sells" }

        // sold-log + missing units from the received set are excluded too
        val gone = sold.take(40).toSet()
        val plan2 = DatedStream.allocate(day, floorHeld, soldSeed + gone, "selftest", cat)
        check(plan2.sales.flatMap { it.epcs }.none { it in gone }) { "sold/missing received units never sell again" }

        // back-of-house follows the CURRENT fixture: all received units moved to the floor = none sold from the back
        check(plan.units > moved.size) { "BOH follows the current fixture: once moved to the floor the received units sell" }
        check(floorOnly.units <= moved.size) { "received units in BR-09 are back-of-house; only the ${moved.size} moved ones are floor" }
        floorGuardSwap()
        substitutePriceBand()
        premiumCap()
        floorCarriedDemand()

        // a unit counted missing after the plan froze never goes on the wire: unsoldParts(priorSold + missing)
        val frozen = plan.sales.map { DatedStream.PricedPart(it, it.saleId, it.epcs, null, null, null) }
        val lost = sold.take(3).toSet()
        val kept = DatedStream.unsoldParts(frozen, lost).flatMap { it.epcs }
        check(kept.none { it in lost } && kept.size == sold.size - lost.size) { "a missing unit in a frozen plan is not sent" }

        // a malformed date on one row skips that row, never aborts the pass
        val badFile = dir.resolve("receive/bad.csv")
        java.nio.file.Files.write(
            badFile,
            listOf("epc,ean,slug,fixture,date", "E1,1,s,BR-01,2026-10-05", "E2,1,s,BR-01,not-a-date", "E3,1,s,BR-01,2026-10-06"),
        )
        check(ReceiveStock.readStock(badFile).map { it.epc } == listOf("E1", "E3")) { "a bad-date row is skipped, not fatal" }

        // freeze: deterministic, and the plan file round-trips unchanged
        check(DatedStream.allocate(day, floorHeld, soldSeed, "selftest", cat).sales == plan.sales) { "allocation must be deterministic" }
        val pf = dir.resolve("stream/plan.csv")
        java.nio.file.Files.createDirectories(pf.parent)
        DatedStream.writePlan(pf, plan.sales)
        check(DatedStream.readPlan(pf) == plan.sales) { "a persisted plan reads back identical (plan reuse)" }
    } finally {
        dir.toFile().deleteRecursively()
    }
    log.info("[recent] dated stream sells on-hand: seed ∪ received, current fixtures, sold-log/missing excluded, plan frozen ✓")
}

/** A substitute must price within the band of the line it replaces: a $30 line never becomes a $5,000 bike (2026-12 finding). */
private fun substitutePriceBand() {
    fun line(ean: String, price: Double) = com.m8trx.twin.domain.SaleLine("I$ean", ean, price, "general", "F-01")

    fun dayOf(vararg wants: com.m8trx.twin.domain.SaleLine): RecentDay.Day {
        val t0 = java.time.Instant.parse("2026-12-15T10:00:00Z")
        val txns = wants.mapIndexed { i, l -> com.m8trx.twin.history.HistoryDayRunner.Txn(t0.plusSeconds(60L * i), "C$i", listOf(l)) }
        return RecentDay.Day(
            "s1",
            java.time.LocalDate.of(2026, 12, 15),
            t0,
            t0.plusSeconds(36_000),
            txns,
            emptyList(),
            wants.size,
            wants.size,
            0L,
        )
    }

    val cheap = "CHEAP"
    val bike = "BIKE"
    val mid = "MID"
    val cat = mapOf(cheap to ("general" to 30.0), bike to ("general" to 5000.0), mid to ("general" to 50.0))
    val rows = listOf(DatedStream.EpcRow("C1", cheap, "F-01")) + (1..4).map { n -> DatedStream.EpcRow("B$n", bike, "F-01") }
    val out = DatedStream.allocate(dayOf(line(cheap, 30.0), line(cheap, 30.0), line(cheap, 30.0)), rows, emptySet(), "band", cat)
    val outEpcs = out.sales.flatMap { it.epcs }
    check(outEpcs == listOf("C1")) { "only the cheap unit sells; the bike is never a substitute: $outEpcs" }
    check(out.droppedLines == 2 && out.droppedOutOfBand == 2 && out.substitutedLines == 0) {
        "two lines dropped out of band, none substituted: dropped=${out.droppedLines} oob=${out.droppedOutOfBand} sub=${out.substitutedLines}"
    }
    val g = out.byDepartment.getValue("general")
    check(g.wantedLines == 3 && g.asWantedLines == 1 && g.subLines == 0 && g.lostLines == 2 && g.lostUsd == 60.0 && out.lostUsd == 60.0) {
        "department report: $g"
    }
    // in band (50 vs 30 = ratio 1.67) IS taken, in preference to the out-of-band bike
    val rows2 = rows + DatedStream.EpcRow("M1", mid, "F-01")
    val ok = DatedStream.allocate(dayOf(line(cheap, 30.0), line(cheap, 30.0)), rows2, emptySet(), "band", cat)
    val okEpcs = ok.sales.flatMap { it.epcs }
    check(okEpcs == listOf("C1", "M1") && ok.substitutedLines == 1 && ok.droppedOutOfBand == 0) {
        "a ratio-1.67 substitute is taken: $okEpcs sub=${ok.substitutedLines} oob=${ok.droppedOutOfBand}"
    }
    val g2 = ok.byDepartment.getValue("general")
    check(g2.subLines == 1 && g2.subWantedUsd == 30.0 && g2.subSoldUsd == 50.0 && g2.soldUsd == 80.0 && g2.lostLines == 0) {
        "department report: $g2"
    }
    // a wider band admits the bike only when asked to
    val wide = DatedStream.allocate(dayOf(line(cheap, 30.0), line(cheap, 30.0)), rows, emptySet(), "band", cat, maxRatio = 1000.0)
    check(wide.droppedOutOfBand == 0 && wide.substitutedLines == 1) { "maxRatio is honoured: oob=${wide.droppedOutOfBand}" }
}

/** The top-up gate and the per-store freeze of the dated stream's plan file. */
private fun datedStreamTopupGate() {
    val open = java.time.Instant.parse("2026-12-18T08:00:00Z")
    val before = open.minusSeconds(60)
    val after = open.plusSeconds(60)
    check(DatedStream.topupGate(true, before, open) == DatedStream.TopupGate.ALLOCATE) { "a marker allocates, even before opening" }
    check(DatedStream.topupGate(false, before, open) == DatedStream.TopupGate.WAIT) { "no marker before opening waits" }
    check(DatedStream.topupGate(false, open, open) == DatedStream.TopupGate.ALLOCATE_NO_MARKER) { "no marker at opening allocates (warned)" }
    check(DatedStream.topupGate(false, after, open) == DatedStream.TopupGate.ALLOCATE_NO_MARKER) { "no marker after opening allocates (warned)" }

    val dir = java.nio.file.Files.createTempDirectory("topup-selftest")
    try {
        val d = java.time.LocalDate.of(2026, 12, 18)
        check(!DatedStream.topupMarkerExists(dir, "s-a", d)) { "no marker file yet" }
        com.m8trx.twin.storeops.DeliveryLiveRun.writeTopupMarker(dir.resolve("s-a").resolve("delivery-$d"), "s-a", d)
        check(DatedStream.topupMarkerExists(dir, "s-a", d) && !DatedStream.topupMarkerExists(dir, "s-b", d)) { "marker is per store and date" }
        java.nio.file.Files.createDirectories(dir.resolve("s-b/delivery-$d"))
        java.nio.file.Files.writeString(dir.resolve("s-b/delivery-$d/delivery-complete.json"), "{}")
        check(DatedStream.topupMarkerExists(dir, "s-b", d)) { "delivery-complete.json also opens the gate" }

        // per-store freeze: plan holds A only -> a pass allowing A and B reuses A unchanged and appends B; the next pass changes nothing
        val t = java.time.Instant.parse("2026-12-18T09:00:00Z")
        val pf = dir.resolve("stream/run.plan.csv")
        java.nio.file.Files.createDirectories(pf.parent)
        val a = listOf(DatedStream.PlannedSale("A1", "s-a", t, listOf("E1")), DatedStream.PlannedSale("A2", "s-a", t, listOf("E2", "E3")))
        DatedStream.writePlan(pf, a)
        val all = listOf("s-a", "s-b", "s-c")
        check(DatedStream.frozenStores(pf, all) == all.toSet()) { "a plan file with no .allocated is a whole-file freeze (legacy)" }
        java.nio.file.Files.write(DatedStream.allocatedFile(pf), listOf("s-a"))
        check(DatedStream.frozenStores(pf, all) == setOf("s-a")) { "only A is frozen" }
        val bytesA = java.nio.file.Files.readString(pf)
        val b = listOf(DatedStream.PlannedSale("B1", "s-b", t, listOf("E4")))
        DatedStream.appendAllocation(pf, b, listOf("s-b", "s-c")) // s-c has no sales but is recorded
        check(java.nio.file.Files.readString(pf).startsWith(bytesA)) { "A's rows are untouched" }
        check(DatedStream.readPlan(pf) == a + b) { "B's rows are appended" }
        check(DatedStream.frozenStores(pf, all) == all.toSet()) { "a store with no sales is recorded, not drawn again" }
        val bytes = java.nio.file.Files.readString(pf)
        val alloc = java.nio.file.Files.readString(DatedStream.allocatedFile(pf))
        DatedStream.appendAllocation(pf, emptyList(), emptyList()) // the following pass: nothing fresh
        check(java.nio.file.Files.readString(pf) == bytes && java.nio.file.Files.readString(DatedStream.allocatedFile(pf)) == alloc) {
            "a following pass changes nothing"
        }
        // a waiting store is never recorded
        val pf2 = dir.resolve("stream/run2.plan.csv")
        DatedStream.appendAllocation(pf2, a, listOf("s-a"))
        check(DatedStream.frozenStores(pf2, all) == setOf("s-a")) { "a store skipped by the gate is not recorded" }
    } finally {
        dir.toFile().deleteRecursively()
    }
    log.info("[recent] dated stream top-up gate + per-store freeze ✓")
}

/** The send-time floor guard on a frozen plan: BR unit -> floor unit of the same EAN, DROPPED when none, idempotent, no reuse. */
private fun floorGuardSwap() {
    fun r(e: String, ean: String, f: String) = DatedStream.EpcRow(e, ean, f, "I$ean")
    val st = "s1"
    val stock = mapOf(
        st to listOf(
            r("B1", "A", "BR-01"), r("B2", "A", "BR-01"), r("B3", "B", "BR-01"), r("B4", "A", "BR-01"),
            r("F1", "A", "F-01"), r("F2", "A", "F-01"), r("F3", "A", "F-02"), r("F9", "A", "F-02"), r("G1", "C", "F-03"),
        ),
    )
    val t = java.time.Instant.parse("2026-11-21T01:00:00Z")
    val frozen = listOf(
        DatedStream.PlannedSale("S1", st, t, listOf("B1", "G1")),
        DatedStream.PlannedSale("S2", st, t, listOf("B2", "B3")),
        DatedStream.PlannedSale("S3", st, t.plusSeconds(99_999), listOf("B4")), // not yet due: left alone
        DatedStream.PlannedSale("S4", st, t, listOf("F1")),
    )
    val blocked = setOf("F9") // reserved elsewhere
    val g = DatedStream.guardFloor(frozen, emptyList(), stock, emptySet(), blocked) { it.at == t }
    val byId = g.sales.associateBy { it.saleId }
    check(byId.getValue("S1").epcs == listOf("F2", "G1")) {
        "BR unit swapped for a floor unit of the same EAN (F1 is in the plan, F9 reserved): ${byId["S1"]}"
    }
    check(byId.getValue("S2").epcs == listOf("F3")) {
        "second swap takes the next unit, the EAN-B unit has no floor unit and is dropped: ${byId["S2"]}"
    }
    check(g.fresh.single { it.orig == "B3" }.new == DatedStream.DROPPED) { "no floor unit of the EAN = DROPPED" }
    check(byId.getValue("S3").epcs == listOf("B4")) { "a part not yet due is not swapped" }
    check(g.sales.flatMap { it.epcs }.let { it.size == it.toSet().size }) { "no EPC is used twice" }
    check(g.sales.flatMap { it.epcs }.none { it == "F9" }) { "a reserved unit is never swapped in" }
    // rerun from the persisted swaps: identical outcome, nothing new chosen
    val dir = java.nio.file.Files.createTempDirectory("swaps-selftest")
    try {
        val f = dir.resolve("run.swaps.csv")
        DatedStream.appendSwaps(f, g.fresh)
        val again = DatedStream.guardFloor(frozen, DatedStream.readSwaps(f), stock, emptySet(), blocked) { it.at == t }
        check(again.sales == g.sales && again.fresh.isEmpty()) { "swaps.csv makes a re-run send the same EPCs" }
        // the swapped-in units are reserved for a later pass: a second plan cannot take them
        val other = DatedStream.guardFloor(
            listOf(DatedStream.PlannedSale("T1", st, t, listOf("B4"))),
            emptyList(),
            stock,
            emptySet(),
            blocked + DatedStream.readSwaps(f).map { it.new }.filter { it != DatedStream.DROPPED },
        ) { true }
        check(other.fresh.single().new == "F1") { "units swapped in elsewhere (F2, F3) are reserved, the free F1 is taken: ${other.fresh}" }
    } finally {
        dir.toFile().deleteRecursively()
    }
    // sold / missing units are not swapped, and a fresh allocation over the same stock never picks a BR unit
    val soldGuard = DatedStream.guardFloor(frozen, emptyList(), stock, setOf("B1"), blocked) { it.at == t }
    check(
        soldGuard.sales.first {
            it.saleId == "S1"
        }.epcs == listOf("B1", "G1") && soldGuard.fresh.none { it.orig == "B1" },
    ) { "sold unit left alone" }
    log.info("[recent] floor guard: BR unit swapped for same-EAN floor unit, dropped when none, idempotent via swaps.csv, never reused ✓")
}

/** The premium cap: units priced at or above the threshold sell only while the weekly allowance lasts; the rest are lost sales. */
private fun premiumCap() {
    fun line(ean: String, price: Double) = com.m8trx.twin.domain.SaleLine("I$ean", ean, price, "general", "F-01")
    val t0 = java.time.Instant.parse("2026-12-15T10:00:00Z")
    val txns = (0..2).map { i -> com.m8trx.twin.history.HistoryDayRunner.Txn(t0.plusSeconds(60L * i), "C$i", listOf(line("BIKE", 5000.0))) }
    val day = RecentDay.Day("s1", java.time.LocalDate.of(2026, 12, 15), t0, t0.plusSeconds(36_000), txns, emptyList(), 3, 3, 0L)
    val cat = mapOf("BIKE" to ("general" to 5000.0), "TENT" to ("general" to 4900.0))
    val rows = (1..4).map { DatedStream.EpcRow("B$it", "BIKE", "F-01") } + DatedStream.EpcRow("T1", "TENT", "F-01")
    val out = DatedStream.allocate(day, rows, emptySet(), "cap", cat, premiumAllowance = 1)
    check(out.units == 1 && out.droppedPremiumCap == 2 && out.droppedLines == 2) {
        "allowance 1: one premium unit sold, two dropped: units=${out.units} cap=${out.droppedPremiumCap} dropped=${out.droppedLines}"
    }
    val g = out.byDepartment.getValue("general")
    check(g.wantedLines == 3 && g.asWantedLines == 1 && g.lostLines == 2 && g.lostUsd == 10_000.0) { "department report: $g" }
    check(DatedStream.allocate(day, rows, emptySet(), "cap", cat, premiumAllowance = 0).units == 0) { "allowance 0 sells no premium unit" }
    check(
        DatedStream.allocate(day, rows, emptySet(), "cap", cat).let {
            it.units == 3 && it.droppedPremiumCap == 0
        },
    ) { "no allowance given = no cap" }
    check(DatedStream.allocate(day, rows, emptySet(), "cap", cat, premiumAllowance = 0, premiumUsd = 6000.0).units == 3) {
        "the threshold is honoured: 5000 is below 6000"
    }
    // a premium SUBSTITUTE counts too: BIKE sold out, TENT (4900, in band) would stand in
    val subDay = RecentDay.Day("s1", day.date, t0, t0.plusSeconds(36_000), txns.take(2), emptyList(), 2, 2, 0L)
    val subOut = DatedStream.allocate(
        subDay,
        listOf(DatedStream.EpcRow("B1", "BIKE", "F-01"), DatedStream.EpcRow("T1", "TENT", "F-01")),
        emptySet(),
        "cap",
        cat,
        premiumAllowance = 1,
    )
    check(subOut.units == 1 && subOut.droppedPremiumCap == 1) {
        "a premium substitute takes allowance: ${subOut.units} / ${subOut.droppedPremiumCap}"
    }
    // the allowance helper
    check(DatedStream.premiumAllowance(3, 0) == 3 && DatedStream.premiumAllowance(3, 2) == 1 && DatedStream.premiumAllowance(3, 9) == 0) {
        "allowance = max(0, perWeek - prior)"
    }
    val eanByEpc = rows.associate { it.epc to it.ean }
    val prior = listOf(
        DatedStream.PlannedSale("a", "s1", t0, listOf("B1", "T1")),
        DatedStream.PlannedSale("b", "s2", t0, listOf("B2")),
    )
    check(DatedStream.premiumUnits(prior, "s1", eanByEpc, cat.mapValues { it.value.second }, 2000.0) == 2) { "premium units counted per store" }
    log.info("[recent] premium cap: allowance 1 of 3 premium lines sells 1, drops 2 (counted); substitutes count; helper reusable ✓")
}

/** Floor-carried demand: the 50 % rule, the re-weighted sampler never draws a dropped department and holds the ATV. */
private fun floorCarriedDemand() {
    val dept = mapOf("a1" to "A", "a2" to "A", "b1" to "B", "b2" to "B", "b3" to "B", "b4" to "B", "c1" to "C")
    // A: 1 of 2 = 50 % (carried, boundary); B: 1 of 4 = 25 % (dropped); C: 1 of 1 (carried); a qty-0 or backroom row does not count
    val carried = com.m8trx.twin.history.FloorCarried.departments(dept, setOf("a1", "b1", "c1"))
    check(carried == setOf("A", "C")) { "50 % boundary inclusive, 25 % dropped: $carried" }
    val justBelow = com.m8trx.twin.history.FloorCarried.departments(dept + ("a3" to "A"), setOf("a1", "b1", "c1"))
    check(justBelow == setOf("C")) { "1 of 3 (33 %) is below the line: $justBelow" }
    val dir = java.nio.file.Files.createTempDirectory("floorcarried-selftest")
    try {
        val st = dir.resolve("stores/s1/model")
        java.nio.file.Files.createDirectories(st)
        java.nio.file.Files.write(
            dir.resolve("stores/s1/assortment.csv"),
            listOf("item_cd,ean,department") + dept.map { (e, d) -> "I$e,$e,$d" },
        )
        check(com.m8trx.twin.history.FloorCarried.departments("s1", dir) == setOf("A", "B", "C")) { "no stock plan = every department" }
        java.nio.file.Files.write(
            st.resolve("stock-plan.csv"),
            listOf(
                "ean,zone_code,zone_id,qty,kind",
                "a1,Z-01,,2,floor",
                "a2,BR-01,,6,backroom",
                "b1,Z-02,,0,floor",
                "b2,Z-02,,3,floor",
                "c1,BR-01,,6,backroom",
            ),
        )
        // A 1/2 floor (a2 backroom) = carried; B 1/4 (b1 has qty 0) = dropped; C backroom only = dropped
        check(com.m8trx.twin.history.FloorCarried.departments("s1", dir) == setOf("A")) { "read from files: qty>0 floor rows only" }
    } finally {
        dir.toFile().deleteRecursively()
    }

    // the real Lille: a re-weighted runner never draws a dropped department and lands the same mean line price
    val chain = Path.of(CHAIN.toString())
    val slug = "dec-fr-lille"
    val lille = com.m8trx.twin.history.FloorCarried.departments(slug, chain)
    val all = com.m8trx.twin.history.FloorCarried.allDepartments(slug, chain)
    check(lille.isNotEmpty() && lille.size < all.size) { "Lille drops a department: carried=$lille all=$all" }
    java.nio.file.Files.list(chain.resolve("stores")).use { it.map { d -> d.fileName.toString() }.sorted().toList() }.forEach { sl ->
        val c = com.m8trx.twin.history.FloorCarried.departments(sl, chain)
        log.info(
            "[recent] floor-carried {}: {} · dropped {}",
            sl,
            c.sorted(),
            (com.m8trx.twin.history.FloorCarried.allDepartments(sl, chain) - c).sorted(),
        )
    }
    val recent = RecentDay(chainDir = chain)
    val base = recent.newRunner(slug, null)
    val re = recent.newRunner(slug, lille)
    val dropped = all - lille
    val drawn = re.sampleLines(2_000, 99L)
    check(
        drawn.isNotEmpty() && drawn.none {
            it.department in dropped
        },
    ) { "no dropped department is ever drawn: ${drawn.map { it.department }.toSet()}" }
    check(base.sampleLines(2_000, 99L).any { it.department in dropped }) { "the un-reweighted runner does draw them (the test has teeth)" }
    check(re.departmentBase.filterKeys { it in dropped }.values.all { it == 0.0 }) { "dropped departments weigh exactly 0" }
    val seeds = (1L..5L)
    fun mean(r: com.m8trx.twin.history.HistoryDayRunner) = seeds.flatMap { r.sampleLines(4_000, it) }.let { l -> l.sumOf { it.priceUsd } / l.size }
    val mb = mean(base)
    val mr = mean(re)
    check(kotlin.math.abs(mr / mb - 1.0) <= 0.02) { "mean line price with floor demand $mr vs $mb (> 2 %)" }
    log.info(
        "[recent] floor-carried demand: 50 % rule, Lille drops {}, never drawn in 2,000 baskets, mean line ${"%.2f".format(
            mr,
        )} vs ${"%.2f".format(mb)} ✓",
        dropped.sorted(),
    )
}
