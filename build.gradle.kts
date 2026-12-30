plugins {
    application
    alias(deps.plugins.kotlinJvm)
    alias(deps.plugins.ktlint)
}

application {
    mainClass.set("com.m8trx.twin.MainKt")
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("io.nats:jnats:${deps.versions.jnats.get()}")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin:${deps.versions.jackson.get()}")
    implementation("com.fasterxml.jackson.core:jackson-databind:${deps.versions.jackson.get()}")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:${deps.versions.coroutines.get()}")
    implementation("ch.qos.logback:logback-classic:${deps.versions.logback.get()}")
}

kotlin {
    jvmToolchain(21)
}

ktlint {
    version.set("1.8.0")
    android.set(false)
    outputToConsole.set(true)
}

// Outbound receiver runner (Connect §9, C3) — stands up OutboundReceiver on a LAN-reachable address
// for M8TRX's OutboundWebhookDispatcher to POST a signed stocktake_result. Blocks until killed.
tasks.register<JavaExec>("connectOutboundReceiver") {
    group = "verification"
    description = "Run the §9 OutboundReceiver on a LAN address (verify sig + dedupe + 200/401/500). Blocks until killed."
    mainClass.set("com.m8trx.twin.connect.ConnectOutboundReceiverKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Offline self-tests for the M8TRX Connect simulators (CORE-REQ-003) — no core dependency.
tasks.register<JavaExec>("connectSelfTest") {
    group = "verification"
    description = "Run the M8TRX Connect simulator offline self-tests (HMAC, DTO casing, OutboundReceiver loopback)."
    mainClass.set("com.m8trx.twin.connect.ConnectHarnessKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Live smoke — fire one sale_event at the configured Connect webhook (env-driven; reads M8TRX_* vars).
tasks.register<JavaExec>("connectLiveSmoke") {
    group = "verification"
    description = "Fire one live sale_event at the configured Connect webhook through the twin's WebhookClient."
    mainClass.set("com.m8trx.twin.connect.ConnectLiveSmokeKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Multi-site behavioral smoke (BACKEND S188 hand-off) — fires TWO sale_events: a normal EPC sale
// (→ PROCESS) and an unknown external store_id (→ QUARANTINE + unmapped integration_site_xref row).
tasks.register<JavaExec>("connectMultiSiteSmoke") {
    group = "verification"
    description = "Fire the multi-site smoke pair (normal EPC → PROCESS, store_id SMOKE-9999 → QUARANTINE) at the Connect webhook."
    mainClass.set("com.m8trx.twin.connect.MultiSiteSmokeKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Live sale-stream driver (COORD S11 hand-off) — drive a realistic, paced EPC sale_event stream
// through the proven webhook plane from seeded in-stock Denver floor inventory (fills cockpit + analytics).
tasks.register<JavaExec>("connectSaleStream") {
    group = "verification"
    description = "Drive a paced live sale_event stream at the Connect webhook from seeded Denver floor EPCs (webhook-plane only)."
    mainClass.set("com.m8trx.twin.connect.SaleStreamKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Multi-site scan sweep (S11) — §6 RFID scan-presence stream via the Bearer (scan:submit).
// SAFE: dry-run by default (plans batches, sends nothing); M8TRX_SCAN_LIVE=true to actually POST /scans.
tasks.register<JavaExec>("connectScanSweep") {
    group = "verification"
    description = "Plan/drive a multi-site RFID scan-presence stream (§6 POST /scans). Dry-run unless M8TRX_SCAN_LIVE=true."
    mainClass.set("com.m8trx.twin.connect.ScanStreamKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Self-verify (Connect §6 read-side) — read back EPC state via the Bearer (inventory:read); read-only.
tasks.register<JavaExec>("connectSelfVerify") {
    group = "verification"
    description = "Read back server-side EPC state (sold/in_stock) via /api/v2/inventory/items/details — closes the loop, fires nothing."
    mainClass.set("com.m8trx.twin.connect.ConnectSelfVerifyKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Planogram-directive drive (Mode 3 — PLANOGRAM-RESOLVED-DESIGN §6) — posts each store's
// m8trx_standard planogram as a directive_kind='planogram' envelope at the inbound-directive channel.
// SAFE: dry-run by default (builds + logs the envelope, sends nothing). M8TRX_PLANOGRAM_LIVE=true to
// send — additionally gated on core shipping the channel (mig 152a / fork #11).
tasks.register<JavaExec>("connectPlanogramDrive") {
    group = "verification"
    description = "Drive store planogram directives (Mode 3, directive_kind='planogram'). Dry-run unless M8TRX_PLANOGRAM_LIVE=true."
    mainClass.set("com.m8trx.twin.connect.ConnectPlanogramDriveKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Inventory-movement drive (remediation demo, Backend's AS-PROPOSED contract services S178) — relocates
// from-location EPCs onto a compliance fixture so a drifted compliance_target can climb back to compliant.
// SAFE: dry-run by default (builds + logs the movement envelope, sends nothing). M8TRX_MOVEMENT_LIVE=true
// to send — additionally HOLD FIRE until Backend confirms the inventory_movement ingester deployed.
tasks.register<JavaExec>("connectMovementDrive") {
    group = "verification"
    description = "Drive an inventory_movement relocation (remediation demo). Dry-run unless M8TRX_MOVEMENT_LIVE=true."
    mainClass.set("com.m8trx.twin.connect.ConnectMovementDriveKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Item-receive drive (compliance-remediation demo, #7 receive→relocate) — fires the existing
// DeviceDriver.receive (§6 Bearer data-plane, POST /inventory/items/receive) to receive an EPC
// list into inventory at a target site/space.
// SAFE: dry-run by default (builds + logs the request envelope, sends nothing). M8TRX_RECEIVE_LIVE=true
// to send — HOLD until you have a real Denver space UUID + Bearer (receive CREATES inventory server-side).
tasks.register<JavaExec>("connectReceiveDrive") {
    group = "verification"
    description = "Receive items into inventory (§6 Bearer data-plane). Dry-run unless M8TRX_RECEIVE_LIVE=true."
    mainClass.set("com.m8trx.twin.connect.ConnectReceiveDriveKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// §A alarm-chain drive — twin as a THIRD-PARTY EAS GATE VENDOR pushing alarms in over Connect §8.1
// (the seventh inbound data-type). §A of the Connect definition of done is the one item where "done"
// means something TRAVERSED the path: external source → alert row → routed to an LP role → visible on
// /alerts → dispositioned. Sends A1 (published §8.1 shape) → A1 byte-identical (dedupe) → A2 (DESIGN §2
// shape, distinct dedupe_key), then re-probes every documented diagnostic and reports the step it
// stopped at. A 200 is a receipt, never evidence — ingest is @Async and can still dead-letter.
// SAFE: dry-run by default (prints the exact bytes). M8TRX_ALARM_LIVE=true to send.
tasks.register<JavaExec>("connectAlarmDrive") {
    group = "verification"
    description = "Drive the §8.1 alarm chain as an outside EAS vendor. Dry-run unless M8TRX_ALARM_LIVE=true."
    mainClass.set("com.m8trx.twin.connect.ConnectAlarmDriveKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Full-loop drive (CORE-REQ-005 part 1) — composes the built P0 drivers into ONE parameterized run of the
// path-(b) demo-nucleus loop: (opt) directive → sale-drift → items/details assert (SOLD) → movement/scan
// remediate → items/details assert (present) → per-target compliance expectation (the backend session's oracle).
// SAFE: dry-run by default (plans + logs the whole loop + expectation, sends nothing). M8TRX_LOOP_LIVE=true
// drives it (needs M8TRX_TWIN_WEBHOOK_KEY + M8TRX_TWIN_BEARER in .env). Re-runnable per surface smoke + at scale.
tasks.register<JavaExec>("connectFullLoop") {
    group = "verification"
    description = "Drive the full path-(b) loop (directive→drift→assert→remediate→assert). Dry-run unless M8TRX_LOOP_LIVE=true."
    mainClass.set("com.m8trx.twin.connect.ConnectFullLoopKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Launch-quality stress drive (CORE-REQ-005 part 2) — concurrent multi-arm sale_event storm across the retail
// stores (scale · concurrency · NoScope/store-xref/site-scoped arms · dedup+unmapped probes · breakage report).
// SAFE: dry-run by default (reports the campaign volume, sends nothing). M8TRX_STRESS_LIVE=true hammers the
// tenant — ONLY after a coordinated clear-to-hammer (needs M8TRX_TWIN_WEBHOOK_KEY + M8TRX_TWIN_BEARER in .env).
tasks.register<JavaExec>("connectStress") {
    group = "verification"
    description = "Drive the at-scale sale-load stress test (concurrent, multi-arm). Dry-run unless M8TRX_STRESS_LIVE=true."
    mainClass.set("com.m8trx.twin.connect.ConnectStressKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Multi-site chain-activity stream (COORD S11 "broaden the fill") — weighted sale/restock/pricing/
// catalog mix across all 10 stores on the webhook plane (no Bearer needed).
tasks.register<JavaExec>("connectChainActivity") {
    group = "verification"
    description = "Drive a multi-store webhook-plane activity mix (sale/restock/pricing/catalog) at the Connect webhook."
    mainClass.set("com.m8trx.twin.connect.ChainActivityStreamKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Site-scope confinement audit (Strand V / SECHARDEN) — coordinator-invocable acceptance gate. Logs in the
// labeled test cohort as real users (public login → JWT) and probes site confinement across token / store-
// picker / Hasura-read planes → RED/GREEN matrix; optional at-scale stress. Public-surface only (no psql;
// psql cohort-shaping stays coordinator/core-side per the twin HARD RULE). Confused-deputy WRITES stay GATED
// until core provisions throwaway targets. Needs M8TRX_AUDIT_PASSWORD (+ M8TRX_HASURA_URL / M8TRX_AUDIT_SCALE).
tasks.register<JavaExec>("connectSiteScopeAudit") {
    group = "verification"
    description = "Probe site-scope confinement (token/picker/reads) as cohort users → RED/GREEN matrix. Needs M8TRX_AUDIT_PASSWORD."
    mainClass.set("com.m8trx.twin.connect.ConnectSiteScopeAuditKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Layer-1 people/impression conformance harness (BRIEF-TWIN-SPINE 3.2/3.3). Offline: no network, no
// credentials, no mother UUIDs — runs against the committed layout.json. Proves an emit stream would
// actually satisfy core's fixture-impression rule BEFORE it is fired live, because the failure mode is
// silent (below ~1 Hz, both clocks reset every sample and nothing can ever fire).
tasks.register<JavaExec>("peopleSelfTest") {
    group = "verification"
    description = "Assert the people-emit stream satisfies core's impression rule (distance + dwell + view, >1Hz floor)."
    mainClass.set("com.m8trx.twin.layer1.PeopleSelfTestKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Drive core's REAL fixture-impression pipeline over NATS into the twin edge (BRIEF-TWIN-SPINE 3.2).
// Prints the ImpressionOracle prediction BEFORE publishing so it cannot be retrofitted to the result.
// SAFE BY DEFAULT — dry-run; M8TRX_PEOPLE_LIVE=true fires. Two interlocks guard the production office
// edge on the same host: NATS server_name must be 'edge-twin-denver', and the office space is denylisted.
tasks.register<JavaExec>("connectPeopleDrive") {
    group = "verification"
    description = "Publish objLocation at Xovis fidelity into the twin edge; predict impressions first, then compare."
    mainClass.set("com.m8trx.twin.layer1.PeopleDriveKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Layer-3 scenario harness (BRIEF-TWIN-SPINE 3.3). Generates a whole day headlessly at rate=+inf and
// asserts the STORE-OPERATING-MODEL §1 reconciliation identity, determinism from seed, and — the part that
// matters — that the emitted dwell streams would actually fire impressions on the real pipeline. The oracle
// was validated 7/7 against the live twin edge, so its offline verdict is trustworthy. No network.
tasks.register<JavaExec>("scenarioSelfTest") {
    group = "verification"
    description = "Generate a day offline; assert §1 reconciliation, determinism, and that dwell fires impressions."
    mainClass.set("com.m8trx.twin.layer3.ScenarioSelfTestKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Drive a whole generated store day into the twin edge (BRIEF-TWIN-SPINE 3.3 -> 3.2). The day is generated
// and oracle-checked OFFLINE first, so the expected impression count is known before publishing. PACING:
// episode deltas replay at REAL time and only inter-episode gaps are divided — compressing episodes would
// push dwell under the 5000ms threshold and yield zero impressions from a run that looks healthy.
// SAFE BY DEFAULT — dry-run; M8TRX_DAY_LIVE=true fires. Same two edge interlocks as connectPeopleDrive.
tasks.register<JavaExec>("connectDayDrive") {
    group = "verification"
    description = "Generate a full store day, verify offline, then replay it live with gap-only compression."
    mainClass.set("com.m8trx.twin.layer3.DayDriveKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

tasks.register<JavaExec>("lossAudit") {
    group = "verification"
    description = "Size the impression-cache working set of the S15 runs; localise the fullday-0728 persistence loss."
    mainClass.set("com.m8trx.twin.layer3.LossAuditKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

tasks.register<JavaExec>("impressionWatch") {
    group = "verification"
    description = "Twin's in-code wire counter for the people plane; dedupes by id and writes a citable CSV. Blocks until killed."
    mainClass.set("com.m8trx.twin.layer1.ImpressionWatcherKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

tasks.register<JavaExec>("oracleDump") {
    group = "verification"
    description = "Dump per-impression oracle predictions for a drive slice, for the oracle-vs-actual diff."
    mainClass.set("com.m8trx.twin.layer3.OracleDumpKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// ── Connect §6.5 READ half (live 2026-07-30, PR #210) ───────────────────────────────────────────
// Reachable != callable: @ConnectExposed opens the endpoint, but the KEY still needs the capability.
// Pre-SEC-3 keys hold no vision_ai:* and no task:read, so probe before assuming a 403 is a core bug.
tasks.register<JavaExec>("connectReadProbe") {
    group = "verification"
    description = "Which of the four §6.5 reads does THIS key hold? Names the missing capability. Read-only."
    mainClass.set("com.m8trx.twin.connect.ConnectReadProbeKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Reads back twin's OWN persisted impressions. There is no cursor, so the window IS the cursor:
// this walks the range in slices and halves any slice the server marks truncated. Diffing against an
// oracleDump measures MODEL + TRANSPORT combined — pair with impressionWatch to attribute a gap.
tasks.register<JavaExec>("impressionVerify") {
    group = "verification"
    description = "Read back persisted impressions via POST /visionai/impressions/query; optional oracle diff. Read-only."
    mainClass.set("com.m8trx.twin.connect.ImpressionVerifyKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// ── THE CONNECT SHIP GATE (Bob's ruling, 2026-07-31) ────────────────────────────────────────────
// M8TRX's paid API surface has no automated regression coverage: every CI security suite drives a
// human JWT against frontEnd RLS or greps source. None drives a Connect key against a Connect
// endpoint. Until a CI deploy gate with live keys exists, THIS is the gate. Green before ship.
// Coverage gaps are printed alongside failures — a run that silently skips an endpoint is the
// false-green class this exists to prevent. Exit 0 = pass; 1 = fail OR indeterminate.
tasks.register<JavaExec>("connectAcceptance") {
    group = "verification"
    description = "Connect ship gate: §6.5 site-scope confinement (incl. the omitted-site rule), typed refusals, reachability. Read-only."
    mainClass.set("com.m8trx.twin.connect.ConnectAcceptanceKt")
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// History generator (BRIEF-TWIN-HISTORY-GENERATOR-2026-10-11) — the chain's simulated year as the CSV contract
// mig 259 loads core-side. OFFLINE: no network, no credentials, nothing published. Same seed → byte-identical
// files. Env: M8TRX_HISTORY_SEED (20261016) · M8TRX_HISTORY_FROM (2026-01-01) · M8TRX_HISTORY_TO (2026-10-04) ·
// M8TRX_HISTORY_OUT (out/history-2026-10) · M8TRX_HISTORY_STORES · M8TRX_HISTORY_THREADS.
tasks.register<JavaExec>("historyGenerate") {
    group = "verification"
    description = "Generate the chain's history (Jan 1 → Oct 4) offline as mig 259's eleven-file CSV contract."
    mainClass.set("com.m8trx.twin.history.HistoryGenerateKt")
    classpath = sourceSets["main"].runtimeClasspath
    maxHeapSize = "8g"
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

tasks.register<JavaExec>("historySelfTest") {
    group = "verification"
    description = "Offline self-tests for the history generator: hours, keys, conversion <= 1, sums, totals vs model, determinism, MANIFEST."
    mainClass.set("com.m8trx.twin.history.HistorySelfTestKt")
    classpath = sourceSets["main"].runtimeClasspath
    maxHeapSize = "8g"
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// Stock-depth file (2026-10-12): the new stockroom units a numbered migration loads so the restock moves can refill the walls
// Oct 5 -> Oct 16. OFFLINE; reads .twin-state, writes only out/stock-depth-2026-10/. Env: see StockDepthReport.kt.
tasks.register<JavaExec>("stockDepthReport") {
    group = "verification"
    description = "Write out/stock-depth-2026-10/stock_depth.csv + MANIFEST.csv + summary.md (offline, no sends)."
    mainClass.set("com.m8trx.twin.history.StockDepthReport")
    classpath = sourceSets["main"].runtimeClasspath
    maxHeapSize = "8g"
    javaLauncher.set(
        javaToolchains.launcherFor {
            languageVersion.set(JavaLanguageVersion.of(21))
        },
    )
}

// The offline suite in one go — every self-test that needs no network, no credentials and no edge.
tasks.register("offlineSelfTest") {
    group = "verification"
    description = "Run every offline self-test: scenarioSelfTest, peopleSelfTest, connectSelfTest, historySelfTest, storeModelSelfTest."
    dependsOn("scenarioSelfTest", "peopleSelfTest", "connectSelfTest", "historySelfTest")
}

// ── Store model, Phase 1 (all ten stores): profile, fixture kits, demand, planogram v2, stock to plan — files only ─────────
// Python 3 stdlib; reads and writes nothing outside the repo, talks to no server. Rebuilds the model twice to prove
// byte-identical output, checks the committed files, and that no file the live box reads differs from origin/main.
tasks.register<Exec>("storeModelSelfTest") {
    group = "verification"
    description = "Offline: store model self-test for all ten stores (kits, demand, planogram v2, stock plan, determinism, live files untouched)."
    workingDir = projectDir
    commandLine("python3", "scripts/store_model_selftest.py")
}
tasks.named("offlineSelfTest") { dependsOn("storeModelSelfTest") }

// ── Store operations for the demo sprint (2026-10-13): stock · fixmoves · tasks ─────────────────
// All three act as the store's own staff (user JWT, the shared demo password out of band) because the count inbox, the
// zone update and the task lifecycle are not on the Connect surface. SAFE BY DEFAULT — dry run; <PREFIX>_LIVE=true sends.
fun opsTask(name: String, main: String, text: String) = tasks.register<JavaExec>(name) {
    group = "verification"
    description = text
    mainClass.set(main)
    classpath = sourceSets["main"].runtimeClasspath
    maxHeapSize = "4g"
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}
opsTask(
    "connectStockDrive",
    "com.m8trx.twin.ops.StockDriveKt",
    "Real cloud counts per store per day (count inbox). Dry-run unless M8TRX_STOCK_LIVE=true.",
)
opsTask(
    "stolenCountTargets",
    "com.m8trx.twin.ops.StolenCountTargetsKt",
    "Offline, read-only: stolen-epcs.txt + a platform units CSV (M8TRX_PLATFORM_UNITS_CSV) -> the M8TRX_STOCK_TARGET string for connectStockDrive.",
)
opsTask(
    "connectFixtureMoves",
    "com.m8trx.twin.ops.FixtureMoveDriveKt",
    "Small movable fixtures only (promo tables first), 1-2 per store per week on the planogram period's Monday, to a free slot of their region (PUT /zones/{id}). Dry-run unless M8TRX_FIXMOVES_LIVE=true.",
)
opsTask(
    "connectFixtureRevert",
    "com.m8trx.twin.ops.FixtureRevertKt",
    "One-shot: put back the fixtures the old step should not have moved (Denver GF-R2-U2, GB-R3-U5). Dry-run unless M8TRX_REVERT_LIVE=true.",
)
opsTask(
    "connectRestockClose",
    "com.m8trx.twin.ops.RestockCloseKt",
    "Read-only: the open restock tasks per site whose plan line the platform counts as full again (a live connectTaskDay closes them).",
)
opsTask("connectTaskDay", "com.m8trx.twin.ops.TaskDriveKt", "The day's task work per store (task REST). Dry-run unless M8TRX_TASKS_LIVE=true.")
opsTask(
    "demoStepsSelfTest",
    "com.m8trx.twin.ops.DemoStepsSelfTestKt",
    "Offline: the stock/fixmoves/tasks generators + the traffic9 file set, deterministic seeds.",
)
opsTask(
    "demoStepsStubRun",
    "com.m8trx.twin.ops.DemoStepsStubRunKt",
    "Offline: drive the three steps' LIVE paths against a local stub HTTP server; prints the request shapes.",
)
tasks.named("offlineSelfTest") { dependsOn("demoStepsSelfTest") }

// ── The people plane LIVE (2026-10-14): wall-clock pace × speed, each store on its own local day ─────────────────────
// SAFE BY DEFAULT — dry run (plans every requested store, prints the rates, the cap and the first 60 s of events for
// Denver and Paris); M8TRX_PEOPLE_LIVE=true publishes through the twin edge. On the box it runs as m8trx-twin-live.service
// from a copy of the runtime classpath (liveDist), never under gradle, so it holds no gradle lock while it runs.
tasks.register<JavaExec>("connectLivePeople") {
    group = "verification"
    description = "Live people plane (M8TRX_PEOPLE_MODE=live): every store on its own local day at wall pace x M8TRX_LIVE_SPEED. Dry-run by default."
    mainClass.set("com.m8trx.twin.layer1.PeopleDriveKt")
    classpath = sourceSets["main"].runtimeClasspath
    maxHeapSize = "6g"
    environment("M8TRX_PEOPLE_MODE", System.getenv("M8TRX_PEOPLE_MODE") ?: "live")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}

tasks.register<JavaExec>("liveSelfTest") {
    group = "verification"
    description = "Offline: the live people mode — clock, scale cap, shift, 5 Hz cadence at any speed, thinning, edge binding, Denver's plan."
    mainClass.set("com.m8trx.twin.layer3.LiveSelfTestKt")
    classpath = sourceSets["main"].runtimeClasspath
    maxHeapSize = "4g"
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}
tasks.named("offlineSelfTest") { dependsOn("liveSelfTest") }

// The live service's classpath: the main jar + every runtime jar, copied to M8TRX_LIVE_DIST (on the box
// /opt/m8trx/twin-ops/live-dist) so a later `./gradlew build` by the hourly pass never rewrites a jar under a running JVM.
tasks.register<Sync>("liveDist") {
    group = "distribution"
    description = "Copy the live service's runtime classpath (main jar + dependencies) to M8TRX_LIVE_DIST (default build/live-dist)."
    from(tasks.named("jar"))
    from(configurations.named("runtimeClasspath"))
    into(System.getenv("M8TRX_LIVE_DIST") ?: layout.buildDirectory.dir("live-dist").get().asFile.path)
}

// ── TWIN-REQ-007 shopper behavior (behavior/) ─────────────────────────────────────────────────────────
// Shopper agents whose impressions, dwell, engagement and sales all come from the same person and respond to
// what is on each fixture (the six truths, reference/data/behavior/<site>.json). Offline unless a *_LIVE flag.
fun behaviorTask(name: String, main: String, desc: String) = tasks.register<JavaExec>(name) {
    group = "verification"
    description = desc
    mainClass.set(main)
    classpath = sourceSets["main"].runtimeClasspath
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}

behaviorTask(
    "behaviorSelfTest",
    "com.m8trx.twin.behavior.BehaviorSelfTestKt",
    "Offline: determinism, the six truths (off/on/doubled), sales per cell, plan-reset before/after, oracle = trace, reconciliation.",
)
behaviorTask(
    "behaviorHistory",
    "com.m8trx.twin.behavior.BehaviorHistoryKt",
    "RECORD mode: 8–12 weeks of seeded history with the scripted reset ~6 weeks back, written to build/behavior/. Sends nothing.",
)
behaviorTask(
    "behaviorDrive",
    "com.m8trx.twin.behavior.BehaviorDriveKt",
    "Drive a slice of a simulated day: positions → twin edge :4223 (interlocked), baskets → Connect sale_event. RECORD unless M8TRX_BEHAVIOR_LIVE=true.",
)
behaviorTask(
    "behaviorBackdateProbe",
    "com.m8trx.twin.behavior.BackdateProbeKt",
    "Req 9 re-measure: one backdated episode to the twin edge (+ one backdated sale_event if keyed). Dry-run unless M8TRX_PROBE_LIVE=true.",
)

// ── Store day, Phase 2a-2b (ten stores): stock-aware shoppers + staff + deliveries → a wire plan and a truth ledger ─────────
// OFFLINE and RECORD-ONLY: these tasks write files under out/day/ and reference/data/.../model/calibration.json; nothing in
// com.m8trx.twin.storeday opens a socket. Names start with storeDay* so no live-prefix filter ever matches them.
fun storeDayTask(name: String, main: String, desc: String) = tasks.register<JavaExec>(name) {
    group = "verification"
    description = desc
    mainClass.set(main)
    classpath = sourceSets["main"].runtimeClasspath
    maxHeapSize = "6g"
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}
storeDayTask(
    "storeDayRun",
    "com.m8trx.twin.storeday.StoreDayRunKt",
    "Offline: simulate N store days for one store or all ten (M8TRX_STORE_DAY_SITE/FROM/DAYS/SEED) into out/day/<slug>/. Record only.",
)
storeDayTask(
    "storeDayCalibrate",
    "com.m8trx.twin.storeday.StoreDayCalibrateKt",
    "Offline: fit the department stop scales and buy scale so a fully stocked day sells demand.csv; writes model/calibration.json + out/day CALIBRATION.md.",
)
storeDayTask(
    "storeDaySelfTest",
    "com.m8trx.twin.storeday.StoreDaySelfTestKt",
    "Offline: ordering rule, sold-from-fixture, no double sale, conservation, 28-day band, weekday/weekend, department shares, determinism.",
)
tasks.named("offlineSelfTest") { dependsOn("storeDaySelfTest") }
storeDayTask(
    "storeDayDwellReport",
    "com.m8trx.twin.storeday.DwellReportKt",
    "Offline: per-kind mean dwell per engaged visit, store mean vs the operating model, session length (M8TRX_STORE_DAY_SITE comma list, M8TRX_STORE_DAY_DWELL=off for the 2d floor).",
)
storeDayTask(
    "storeDayPlantRun",
    "com.m8trx.twin.storeday.PlantRunKt",
    "Offline: plant the eval scenarios in Denver and Paris, simulate, write out/scenarios/<run>/answer-key.json + VERIFY.md. Record only.",
)
storeDayTask(
    "storeDayPlantSelfTest",
    "com.m8trx.twin.storeday.PlantSelfTestKt",
    "Offline: every planted scenario verifies in a 28-day Denver + Paris run; non-planted stores byte-identical; the key matches the eval's fields; determinism.",
)
tasks.named("offlineSelfTest") { dependsOn("storeDayPlantSelfTest") }
storeDayTask(
    "storeProfilesSelfTest",
    "com.m8trx.twin.storeday.StoreProfilesSelfTestKt",
    "Offline: the D3 store profiles are obeyed: weekly hours per store, closed Sundays, Saturday lift, window-independent visitors, delivery at open minus lead, volume ordering over 28 days.",
)
tasks.named("offlineSelfTest") { dependsOn("storeProfilesSelfTest") }

// ── Store ops, Phase 3 TOOLING (2026-11-17): the Denver reset, the live ops driver, the gap check — DRY-RUN ONLY ─────────────
// Nothing here sends: com.m8trx.twin.storeops builds its one live class (LiveSender) only behind an explicit live flag and a
// confirmation, and no task below sets either. Names start with storeDay*/storeOps* (never connect/people/live/day).
fun storeOpsTask(name: String, main: String, desc: String) = tasks.register<JavaExec>(name) {
    group = "verification"
    description = desc
    mainClass.set(main)
    classpath = sourceSets["main"].runtimeClasspath
    maxHeapSize = "6g"
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}
storeOpsTask(
    "storeDayReset",
    "com.m8trx.twin.storeops.StoreDayResetKt",
    "Denver reset: DRY RUN by default (maps the ledger to the period plan; writes schedule, post-reset state and report under out/reset/; sends nothing). LIVE only with M8TRX_RESET_LIVE=true AND M8TRX_RESET_CONFIRM=<slug>: runs the frozen schedule (1-4 receive lanes M8TRX_RESET_RECEIVE_LANES + a move lane, directives last after local midnight), resumable, HOLD file stops it; refuses (exit 3) without owner=storeday, a passing receive-probe result, the old directive, the spot count and the keys. Run-card: ops/INSTALL.md.",
)
storeOpsTask(
    "storeDayResetOldDirective",
    "com.m8trx.twin.storeops.ResetLiveMainKt",
    "Offline file converter: M8TRX_RESET_COMPLIANCE_JSON (the store's /compliance/state JSON) to <state>/reset/old-directive-<slug>.json, the file storeDayReset reads to end the old directive. Sends nothing.",
)
storeOpsTask(
    "storeOpsLiveDryRun",
    "com.m8trx.twin.storeops.StoreOpsLiveKt",
    "Dry run of the live ops driver against a simulated clock: a store-day sent in plan order, ordering asserted, would-send.jsonl under out/store-ops/. Sends nothing.",
)
storeOpsTask(
    "storeDayGapCheck",
    "com.m8trx.twin.storeops.StoreDayGapCheckKt",
    "Read-only design: print the gap ledger's planned check list (signal -> platform read surface or 'no surface') and write the template. No network.",
)
storeOpsTask(
    "storeDayReceiveProbe",
    "com.m8trx.twin.storeops.ReceiveProbeKt",
    "Design only, never sends: print the one-unit receive probe (receive, read back product and location, move, sell, read the sale line; F-9).",
)
storeOpsTask(
    "storeOpsSelfTest",
    "com.m8trx.twin.storeops.StoreOpsSelfTestKt",
    "Offline: reset mapping conserves units, pace and ordering, idempotent ids, driver dry run, backoff rules, no live client in dry paths, LiveDrive default unchanged.",
)
tasks.named("offlineSelfTest") { dependsOn("storeOpsSelfTest") }
storeOpsTask(
    "storeDayPeopleRestDryRun",
    "com.m8trx.twin.storeops.PeopleRestDryRunKt",
    "Dry run: the nine non-Denver stores' people as Connect REST (sessions + impressions from the store-day shoppers), people-rest.jsonl per store-day, paced under one key's cap against a simulated clock. Sends nothing; live and backfill are refused.",
)
storeOpsTask(
    "storeDayPeopleRestSelfTest",
    "com.m8trx.twin.storeops.PeopleRestSelfTestKt",
    "Offline: people-by-REST mapping equals the truth ledger, session and impression invariants, Denver refused, determinism, pacing under the cap, backoff, no live client.",
)
tasks.named("offlineSelfTest") { dependsOn("storeDayPeopleRestSelfTest") }
storeOpsTask(
    "storeDayPeopleRestLive",
    "com.m8trx.twin.storeops.PeopleRestLiveMainKt",
    "People-by-REST live sender for the nine non-Denver stores. DRY (prints the exact expected counts, sends nothing) unless M8TRX_PEOPLE_REST_LIVE=true AND M8TRX_PEOPLE_REST_CONFIRM=<slugs of the run> AND M8TRX_TWIN_PEOPLE_BEARER. Scope: _STORES, _DATE, _FROM/_UNTIL (store-local HH:mm). Backfill and Denver are refused. Frozen plan, sent-ledger, progress, people-HOLD. Run-card: ops/INSTALL.md.",
)
storeOpsTask(
    "storeDayPeopleRestLiveSelfTest",
    "com.m8trx.twin.storeops.PeopleRestLiveSelfTestKt",
    "Offline (fake transport, simulated clock): live people-by-REST refusals, window rule, begin-before-impression, resume, cap, retry decisions.",
)
tasks.named("offlineSelfTest") { dependsOn("storeDayPeopleRestLiveSelfTest") }
storeOpsTask(
    "storeDayPeopleRestBackfill",
    "com.m8trx.twin.storeops.PeopleRestBackfillMainKt",
    "People-by-REST BACKFILL for the nine non-Denver stores, 2026-10-05 to the first live day (11-20 gap-only: sessions in no live sent-ledger). DRY by default (per-day table + summary, sends nothing). LIVE only with M8TRX_PEOPLE_BACKFILL_LIVE=true AND M8TRX_PEOPLE_BACKFILL_CONFIRM=<one slug> AND M8TRX_TWIN_PEOPLE_BEARER. Env: _STORES, _FROM, _LEDGER_DIR, _CAP_PER_MIN (60; batch mode max 120), _REPORT (csv).",
)
storeOpsTask(
    "storeDayPeopleRestBackfillSelfTest",
    "com.m8trx.twin.storeops.PeopleRestBackfillSelfTestKt",
    "Offline: backfill date range, first-live-day gap (no session counted twice), partial sessions, ledger reading, LIVE gate.",
)
tasks.named("offlineSelfTest") { dependsOn("storeDayPeopleRestBackfillSelfTest") }

storeOpsTask(
    "reconcileSend",
    "com.m8trx.twin.storeops.ReconSendMainKt",
    "Reconcile sender (sales | moves | racks from the twin-vs-platform differences CSV, through Connect). DRY by default (counts per site, first bodies, frozen plan; sends nothing). LIVE only with M8TRX_RECON_LIVE=true AND M8TRX_RECON_CONFIRM=<sites csv>. Env: M8TRX_RECON_DIFF, _KIND, _SITES, _STREAM_DIR, _OUT, _HOLD (recon-HOLD). 16 sends a minute, one store at a time, smallest first, sent-ledger resume. Run under the shared lock.",
)
storeOpsTask(
    "reconcileSelfTest",
    "com.m8trx.twin.storeops.ReconSelfTestKt",
    "Offline: reconcile batching (<= 25, one destination, to_zone_id only), deterministic ids, unresolved zones refused, sale resend keeps occurred_at with only unlanded units, dry run sends nothing, halt on a refused item, resume, placements.",
)
tasks.named("offlineSelfTest") { dependsOn("reconcileSelfTest") }

storeOpsTask(
    "dailyDelivery",
    "com.m8trx.twin.storeops.DailyDeliveryMainKt",
    "Daily delivery (replaces what each store sold: receive + top-up before opening, put-away to the racks in the quiet hours; M8TRX_DELIVERY_PHASE=morning|putaway|backlog, backlog = the one-off put-away of received stock never put away). DRY by default (order, units, requests, top-up and put-away batches, quiet hours, minutes, first bodies, steady-state size; sends nothing). LIVE only with M8TRX_DELIVERY_LIVE=true AND M8TRX_DELIVERY_CONFIRM=<sites csv>; refuses after the store's opening unless M8TRX_DELIVERY_ALLOW_OPEN=true. Moves verified through the results route. Env: M8TRX_DELIVERY_SITES, _DATE, _OUT, M8TRX_STREAM_SOLD_LOG. Run under the shared lock. Run-card: ops/INSTALL.md.",
).configure {
    // the back room holds 7 days of cover in single units (the reset's setting) unless the caller says otherwise
    environment("M8TRX_RESET_BACKROOM_COVER_DAYS", System.getenv("M8TRX_RESET_BACKROOM_COVER_DAYS") ?: "7")
    environment("M8TRX_RESET_BACKROOM_CASE_PACK", System.getenv("M8TRX_RESET_BACKROOM_CASE_PACK") ?: "1")
}
storeOpsTask(
    "dailyDeliverySelfTest",
    "com.m8trx.twin.storeops.DailyDeliverySelfTestKt",
    "Offline: order = target - on hand rounded to cases, no EPC collision, put-away by to_zone_id, top-up never past plan or the back room's stock, results-route booking only on confirmed moved, dry sends nothing.",
)
tasks.named("offlineSelfTest") { dependsOn("dailyDeliverySelfTest") }

// The store-ops service's classpath, copied like liveDist so the hourly pass's build never rewrites a jar under a running JVM.
tasks.register<Sync>("storeOpsDist") {
    group = "distribution"
    description = "Copy the store-ops service's runtime classpath (main jar + dependencies) to M8TRX_STORE_OPS_DIST (default build/store-ops-dist)."
    from(tasks.named("jar"))
    from(configurations.named("runtimeClasspath"))
    into(System.getenv("M8TRX_STORE_OPS_DIST") ?: layout.buildDirectory.dir("store-ops-dist").get().asFile.path)
}

// The live floor map's people from the store-day model (the walking model + the xovis-only feed). Offline: dry mode only, no connection.
storeOpsTask(
    "liveFloorSelfTest",
    "com.m8trx.twin.livefloor.LiveFloorSelfTestKt",
    "Offline: the live floor walking model for all ten stores (>= 0.3 m from fixtures, 0.25 m at the face, speeds, no jumps), walker ids = the REST trackingIds, gender mix, staff, determinism, and the dry-mode xovis-only feed for dec-kr-busan. No network.",
)
tasks.named("offlineSelfTest") { dependsOn("liveFloorSelfTest") }
storeOpsTask(
    "liveFloorDiagnose",
    "com.m8trx.twin.livefloor.LiveFloorDiagnosisKt",
    "Offline, read only: where each store's floor is cut off from the entrance at the 0.3 m rule (raw and with runs joined), the pinch that links each cut-off part, and the smallest clearance connecting every fixture's best stand and the checkout.",
)

storeOpsTask(
    "streamWeekDryRun",
    "com.m8trx.twin.storeops.StreamWeekDryRunKt",
    "Offline: N days (M8TRX_WEEK_DAYS, 7) x stores of the real morning delivery + the real stream allocation on a COPY of the box ledger (M8TRX_WEEK_STATE), each day's sales and deliveries carried into the next; per-site per-day report, PASS/FAIL, TSV under out/week-dry-run/. Sends nothing.",
).configure {
    environment("M8TRX_RESET_BACKROOM_COVER_DAYS", System.getenv("M8TRX_RESET_BACKROOM_COVER_DAYS") ?: "7")
    environment("M8TRX_RESET_BACKROOM_CASE_PACK", System.getenv("M8TRX_RESET_BACKROOM_CASE_PACK") ?: "1")
}
storeOpsTask(
    "weeklyPlanPreview",
    "com.m8trx.twin.storeops.WeeklyPlanPreviewKt",
    "Offline, read only: each site's weekly plan for M8TRX_PLANPREVIEW_WEEK (a Monday), its fit to a COPY of the box ledger (M8TRX_PLANPREVIEW_STATE) and the changes of the next weeks, under out/weekly-plan/. Sends nothing.",
)
storeOpsTask(
    "weeklyPlanSelfTest",
    "com.m8trx.twin.storeops.WeeklyPlanSelfTestKt",
    "Offline: the weekly plan's fit figures, its send rules against a scripted platform, and the body a send would carry. No network.",
)
tasks.named("offlineSelfTest") { dependsOn("weeklyPlanSelfTest") }
storeOpsTask(
    "weeklyPlanSend",
    "com.m8trx.twin.storeops.WeeklyPlanSendKt",
    "One week's plan to the platform, site by site. DRY by default (sends nothing). LIVE only with M8TRX_WEEKPLAN_LIVE=true AND M8TRX_WEEKPLAN_CONFIRM equal to M8TRX_WEEKPLAN_SITES. Leaves a plan that is already there alone.",
)
storeOpsTask(
    "weeklyPlanRenewal",
    "com.m8trx.twin.storeops.WeeklyPlanRenewalKt",
    "One pass of the weekly plan renewal over the ten sites: sends a site's current week's plan if it was never sent, exits 1 if any site has none in force. Read-only unless M8TRX_RENEWAL_LIVE=true.",
)
storeOpsTask(
    "substituteSalesList",
    "com.m8trx.twin.connect.SubstituteSalesListKt",
    "Offline, read only: every substituted unit the dated stream sold at the six general-goods sites, rebuilt from a COPY of the box ledger (M8TRX_SUBLIST_STATE): receipt, item tag, price sent, price wanted, date; per-site CSV + summary under out/substitute-sales/. Sends nothing.",
)
storeOpsTask(
    "streamDayReport",
    "com.m8trx.twin.connect.StreamDayReportKt",
    "Offline, read only: one date's real stream sales vs plan per site (six general-goods sites + Paris) from a COPY of the box ledger (M8TRX_DAYREPORT_STATE, M8TRX_DAYREPORT_DATE): sold vs planned, substitutes, out-of-band, lost, \$2,000+ units. TSV under out/stream-day-report/. Sends nothing.",
)
