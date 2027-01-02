# Project Status — M8TRX Twin

**Last Updated:** 2027-01-02 KST — the lane stays on the iMac (gmail seat), on Bob's word. The MacBook pickup planned for the night of 1 January did not happen.

---

## ⚠ NEXT SESSION PRIORITIES (updated **2027-01-02** — the lane is on the iMac; the MacBook pickup did not happen)

**Entry point:** `status/active/twin/HANDOVER-MACBOOK-2027-01-01.md` (state, the whole to-do list, Bob's rules, how to start).

1. **Busan's second edge on the box** (CORE-REQ-011 item 2): needs core's answer on double pins, then Bob's word.
2. **Mon 4 Jan, first real weekly plan run:** watch it from 00:05 KST, then count leftover restock tasks.
3. **Sales history repair:** paused until the tenant has a DC site (TWIN-REQ-008). First void limit 20 January (Lille). The void and return senders are on `main` since 2027-01-02 (`334c83a`), off by default, not on the box. **Before their first live run** (code review, 2027-01-02):
   - `SaleVoidSend.kt`: a unit answered `already_voided` is booked as done even if it still reads `sold`. It must halt instead.
   - `SaleVoidSend.kt`: a receipt whose result came back failed can never be sent again (`RESEND` does not act on it), and the units restored by a partial result are not passed on to the return.
   - The `early` list is 5,714 units; the plan's table has 2,281 burst units. Filter it, or get Bob's word on the larger set, before any `early` run. `main` matches the plan (7,310).
   - Tests are missing for these cases, and the return order has never been tried live.
4. **Busan's border:** stays at y 5,500 (see CORE-REQ-011 below).
6. **New store, Yongsan (Bob, 2027-01-02):** the ten existing stores stay as they are; a realistic one is designed from the real store's photos in `status/active/twin/yongsan-design/` (225 m²). Two seasons are planned on paper, January and 1 March, with the changeover on 15 and 22 February (`plan.py`, checked by `check_plan.py`; page `yongsan-plan.html`). It uses our own catalog plus 70 styles (432 products, 407 of them new to us) from decathlon.co.kr with barcode, won price and photo link (`yongsan-new-products.csv`). **Nothing is created or loaded on the platform.** Still to do: summer and autumn, seasons in the Twin's sales per product. Next: Bob's view, then how to create the site (TWIN-REQ-006 and TWIN-REQ-008). The Busan redesign in `status/active/twin/busan-layout-draft/` is for reference only. **Setup (Bob, 2027-01-02): no direct database push; it comes online through the web app and Connect as a test of onboarding.** Plan, gaps found and the go needed per round: `status/active/twin/yongsan-design/SETUP-PLAN.md`. **Site created 2027-01-02 17:12 KST** (id `4283d78d-b32a-43de-892b-710268da1446`); two spaces with real borders (Sales Floor 214 m², Back Room 11 m²); the whole sales floor drawn by hand (93 fixtures, 6 areas, identical to the design); 86 fixtures have their kind and face their shoppers (14 kinds added to the account's fixture library); the entrance, back room door and seven back room shelving units are in; all 407 new products are in the catalog with photo, euro base price (our estimate) and won price; the January shelf plan (2,047 lines) runs 3 January to 15 February and the store scores 100% on it; eight staff invited, all pending until 16 January; **opening stock in: 6,937 units on 86 fixtures.** First sales day 2027-01-03, sent hourly from the iMac (branch `feat/yongsan-store`, own store folder `reference/data/yongsan`, the ten stores untouched). Ranked list for core: `CORE-PROBLEMS.md`. `UX-LOG.md` beside it has 74 snags and our recommendations for the top bar, the blueprint upload and one map for the whole floor.
5. **Denver to the walking feed** (item 3): on core's date only.

## ▶ CORE-REQ-011 — walking people as test data for people movement (2027-01-01) — items 1, 2 and 4 BUILT, on `main`

**For the core people-movement lane.** Brief: `m8trx-shared/twin/requirements/CORE-REQ-011-walking-people-feed-as-test-data.md`. All three are on **`main`** (merged on Bob's word). Not on the box: that is a separate step he is asked about.

| Item | State |
|---|---|
| 1. Answer key | **Built.** Use it from `main` now; a dry run needs nothing else. |
| 2. Busan to its own edge as well | **Built, off by default.** Switching it on is a box change Bob is asked about separately. |
| 3. Denver to the walking feed | **Not started, waits for your date here or in the brief.** Read "Before item 3" below. |
| 4. Denver's doors | **Fixed: the platform's two doors are right.** They were drawn in the editor on 2026-11-11, after our file was made. |

**Item 1: how to make the files.** Same settings as your runs (`./gradlew connectLivePeople`, `M8TRX_PEOPLE_LIVE=false`). Beside each `<slug>-<date>-<HHmm>.ndjson` there is now `…-key.ndjson`, one line per person heard in the feed file and nobody else. The feed file's bytes did not change (same SHA-256 as before, Busan).

- `person` (the wire `objectId`), `staff` (= `hasTag`), `came_in`, `left`, `window_from`, `window_to` (exclusive), `stops[]`. All times are epoch ms on the wire's `ts` clock. Stays and stops are the WHOLE true visit, also outside the window, so clip them to the window yourself.
- Each stop: `fixture`, `arrived`, `left` (when the person really stood there), `doing` = `browse` / `help` / `fitting` / `idle`.
- Customers only: `visit` = `browse` / `try_on` / `checkout` / `grab`; `picked_up`, `tried_on`, `bought` (counts); `impression`.
- **`impression` is the model's claim, not a measured look.** It is what the twin sends by REST for that stop. Judge your own look rule on positions, facing and `arrived`/`left`.
- **Staff `browse` is tidying, not shopping.** A few staff stops are under 3 s.
- `fitting_room` is not a fixture code from the layout. A checkout stop is `doing: browse`, `visit: checkout`, on a `CO-xx` fixture. Waits under 1 s at the door are left out.
- `bought` can be lower than the sale: the impulse item added at the checkout belongs to no stop.

**Can paths be attached to the visits that exist?** Yes for Busan. A stop the walker has no time for is left out of the walk, so I counted them:

| Site and day | Customers | Planned stops | Left out | Planned looks missing from the floor |
|---|---|---|---|---|
| Busan 2026-12-30 | 322 | 2,017 | 0 | 0 of 1,770 |
| Busan 2027-01-02 | 644 | 4,133 | 0 | 0 of 3,691 |
| Denver 2026-12-30 | 777 | 5,382 | 1 | 0 of 4,646 |
| Denver 2027-01-02 | 1,423 | 9,290 | 8 | 3 of 8,097 |

**Item 2: what it does.** `M8TRX_LIVE_FLOOR_OWN_EDGES=dec-kr-busan=nats://192.168.55.29:4224` sends every Busan message to `edge-twin-busan` as well as to the shared edge. Only Busan, only 4224, only that server name; 4222 stays refused and nothing goes out before the name is checked. Each edge has its own connection: if yours is down, hung or answers with another name, the shared feed carries on. Positions missed in an outage are dropped, not replayed; the message that a person left is sent late, and a repeat of it is possible. Subjects are only `m8trx.<tenant>.<site>.xovis.objLocation` and `…objEviction`, never `area.*`.

**Item 4: Denver's doors.** Your guess was right: our `layout.json` has one gate across the whole front. The walking people now come in and leave only by your two doors, the wider one taking more of them. Denver, 2026-12-30, customers and staff, comings and goings together (1,562): away from both doors 877 before, **0** now; Door 1 1,065, Door 2 497. People are first seen at y 700. `layout.json` itself is unchanged, and so is Busan's walk. **Make your Denver files again from `main`: the old ones have the old entrances.** The door figures are the ones in your brief; we have not read them from the platform ourselves. Denver's present live feed is a different program and is not changed.

**Busan's border: stays at y 5,500 (Bob, 2027-01-02). Core: please do not move it.** It was saved at 5,100 in Space Management this morning and put back the same day; both regions were read back at their old values (Hiking y 3,000, General y 5,500, each 8,000 by 2,500). No fixture moved and our `layout.json` is unchanged. Why: people stand in the aisle to look at a gondola, so a line along the gondola's back is not how a store is laid out. 5,900 has the same problem.
   - That leaves the crossings at Busan at about 88%. A real customer will also draw the line down the aisle, so we think the counting should handle it: walking along an aisle is not a change of area.
   - The deeper cause is our floor: the aisle is only 867 mm wide. Bob's decision is to leave the ten stores as they are and build a new, realistic store: `status/active/twin/yongsan-design/`.

**Busan's border at y 5,500, our measurement of 1 January.** We read your result (one border makes 87% of the false moves) and our own measurement agrees that this is the one to move. On our walk for 2026-12-30 it has far the most walking close to it (1.8% of customers' walking time within 100 mm; no other area border is over 0.7%), and people also **stand** on it: 7.5% of all standing time, at **PE-02 and PW-02**. That may be why spreading the walkers hardly helped. When you choose the side, please check that the new line is clear of where people stand at those two. Our `layout.json` can change the same day as the platform, on Bob's word. Item 5: withdrawn, nothing built.

**Before item 2 is switched on:**
1. **Open, for you: who draws Busan's pins once both boxes hear Busan?** If both make pins for the same person numbers, the live map could show or flicker doubles. Does Busan's box make pins from this feed?
2. **Answered 2027-01-01, thank you:** your step 3 does not make Denver's box ignore Busan's people, because the new parts are off. That is from reading the code; please look at Busan's map before and after the restart.

**Before item 3.** The walking feed has more people than Denver's present feed: 777 customers planned for 2026-12-30, against 430 in the present feed's plan for 2026-12-31. Denver's visits will step up on the day it switches, so agree the date and mark it. The walking feed also sends staff (`hasTag=true`); the present one does not.

**Also new on `main` (2026-12-31, live on the box):** both live feeds now keep reconnecting after an edge restart, and post in Slack when a link has been down for 5 minutes.

## Session 20 priorities, historical (updated **2026-11-22** — **Session 20 CLOSED on the Mac; the lane is the GPU box session `twin-box`**)

**Entry point:** `status/active/twin/HANDOVER-BOX-2026-11-22.md` (standing rules, what runs, NYC step by step, week plan), then `status/PLAN-STORE-REALISM-2026-11-17.md` § 12.17. Goal (Bob): finish CORE-REQ-009 this week and run without the Mac.
1. NYC rebuild (from 11-22 11:05 KST) → verify → plan swap → timer. 2. Paris the same in the Paris night. 3. NYC + SF people history; rollups via the Platform lead with Bob's login. 4. Rack pass + a full comparison the twin runs itself. 5. Failure alert, nightly drift check, scheduled stolen counts, plan renewal. 6. Hands-off Thu–Fri; Friday sign-off.
**Blocked on core (not filed yet):** a per-site read of every unit's state and fixture for the drift check — file a TWIN-REQ if fixture paging does not cover it. **Rulings 2026-11-27 (plan § 12.18):** shortened-PE plan targets wait for the Mon 11-30 weekly plan; Denver's 11-23 to 11-26 people gap and Busan's live-floor gap stay unfilled. **Platform findings passed on:** people batches slow with history; plan end leaves restock tasks open; late rollups need a login.
The older `NEXT SESSION PRIORITIES` (2026-08-05) below is historical.

## ▶ CORE-REQ-010 — received stock put away (Session 22, 2026-12-15→16) — ✅ DONE twin-side

Brief: `m8trx-shared/twin/requirements/CORE-REQ-010-received-stock-is-never-put-away.md` (filed by Backend/Web 12-15: 36,677 units in stock at a site and on no fixture). Its closing header is the core lane's to write; twin's result is below.
- **Cause:** a receive puts a unit at the stockroom space with no fixture; only an `inventory_movement` to `@backroom_zone:BR-nn` places it. The daily delivery sent moves for top-ups only, and the 11-19/11-21 rebuilds left their surplus unmoved.
- **Fix (main `50eb449`, `188f22e`, `7b9494d`, `959c55d`):** every received unit gets a move; the morning sends receives, top-ups and only the put-aways already due; the rest go in the quiet hours from a new hourly put-away timer (`m8trx-twin-putaway@.service` + ten `m8trx-twin-putaway-<slug>.timer`, installed on the box 12-16 ~03:23 UTC with Bob's word). One-off backlog put-away: one batch of ≤25 units per back-room fixture, in-stock read on the platform first (units no longer in stock are skipped).
- **Backlog run 12-16 00:09–06:46 UTC, one site at a time with Bob's go before each:** 1,502 batches, **36,557 moved, 296 already there, 0 refused, 0 superseded, 0 unconfirmed** — every outcome read back on the results route. Denver 12,163 · NYC 4,636 · Paris 4,049 · SF 3,347 · Seoul 3,318 · Lyon 2,206 · Lille 2,083 · Marseille 1,637 · Busan 1,561 · Bordeaux 1,557.
- **Stopped 12-10/12-11 deliveries** (the `internal_error` stop): every unchecked batch was looked up on the results route and the ledger before its site ran; none was re-sent blind. Lyon's 1 and Marseille's 11 came back "already there" as predicted.
- **Busan's +279 ledger surplus** is very likely the 279 Busan units the platform already had on their back-room fixtures (not verified: probably placed by the 11-21 recon without `placements.csv` rows).
- **Denver 8,851 over target** (40,722 on hand vs 31,871): Bob agreed 12-16 to let it sell down, since each day's order skips products over target. **Re-check against target on 2026-12-23.**
- **Not checked by twin:** per-unit location (the platform read gives state, not fixture). Backend/Web can confirm "in stock on no fixture" is now ≈ 0 per site.
- **Watch:** the first quiet-hour put-away sends (Paris from 08:30 UTC 12-16; its morning left 54 batches). A future backlog run must go before a site's morning, or it re-sends that morning's put-aways (harmless "already there"). The Paris and NYC **delivery** timers are still hand-installed on the box and not in the repo. `storeOpsSelfTest`'s LiveDrive golden hash fails on main (pre-existing, not from this work).

## ▶ PROGRESS on PLAN-STORE-REALISM (2026-11-17, Session 20)

- **2026-11-21 — stock and ledger put right (plan § 12.16):** stream sells all on-hand stock and only floor units; ledger reconciled unit-for-unit with the platform (left: stolen 2 Busan, rack put-aways); Busan + Marseille restocked to plan + 7 days; Bordeaux running, 6 stores to go; daily delivery and people backfill built, not yet live.
- **2026-11-20 12:17 KST — people for the nine stores LIVE daily:** four box timers (kr / fr / us-east / us-west, 00:02 store-local, caps 80/120/50/50 = 300/min), runbook in `ops/INSTALL.md`. Today: kr from 12:20 KST (10,797 planned), fr full day (33,136), US from their midnight. Past days not yet sent (no backfill built).
- **2026-11-20 — Denver plan in force; own-code proven; people step 1 PASSED live (plan § 12.15):** new plan `PLNW-dec-us-denver-20261116` posted first (09:37, 6,365/6,365 resolved, 10.7 s), old plan ended 09:41. The server does not evaluate a pushed plan on activation (all pending); B/W #532 adds a first pass from the record. The own-code move test passed (skipped 1). People by REST (#42): Seoul 10:30–11:30 live test, 59 sessions / 321 impressions / 59 closes, 0 refused, matched exactly by B/W. Next: nine stores daily.
- **2026-11-20 05:35 KST — Denver reset DONE (plan § 12.14):** 36,910 receives (36,860 created), 5,346/5,346 move batches, 28,061 units placed, 0 refused, 0 retries; plans held. Location post-check 4 of 5,921 off (0.07 %). New stock reconciles exactly with the server; the platform holds 48 more pre-existing units than the ledger (follow-up). Denver back on the hourly pass (06:00 pass 100 ok / 0 err); owner file `hourly`.
- **2026-11-19 23:13 KST — Denver reset night RUNNING (Bob's go; plan § 12.13):** #39/#40/#41 merged (live path, plans held, every move by `to_zone_id`). First start 22:07 stopped at its own gate (10-12 units on BR racks, never moved; nothing corrupt). Running at 4 receive lanes since 23:21 with the server lane watching; 36,910 receives + 5,346 moves, plans held (webhook cap 256 KiB; to_fixture_code resolves by name only — 123 of 124 Denver codes resolve to nothing). Hourly passes skipped until it ends.
- **2026-11-19 18:28 KST — plan fix proven live (§ 12.11):** one-byte-different re-send of `twin-probe-plan-20261119` → `product_name` filled at +5 s (an identical body is dropped server-side as a duplicate, § 12.10). Reset night has Bob's go (one night if possible); its live path is being wired on a branch; concurrency asked of B/W over the direct line.
- **2026-11-19 18:13 KST — step 3's first receive PASSED (services 502b6863, F-9 fixed):** reset seq 0, 50 EPCs into Denver's Back Room → 200 `received 50, created 50, errors []` in 50 s; all 50 read back `in_stock` with sku (4236779 ×8, 827034 ×42). Location read is B/W's. Plan re-send of `twin-probe-plan-20261119`: `expiry_date` now returned (pass), `product_name` still null (fix not proven; asked B/W, plan § 12.9). Reset night waits on Bob.
- **2026-11-19 — fixture moves weekly (Bob: "only small fixtures move … once a week … weekly planograms are the norm"):** #38 merged (`d97ca6b`): `fixmoves` moves only on each store's period Monday, `M8TRX_FIXMOVES_PER_WEEK` (1, max 2), promo islands first, round racks only if no promo unit has a slot; gondolas never. **Box clone pulled to `d97ca6b` at 08:25 KST** (fast-forward from `57283a6`; local SIM-RUN-LOG.md kept byte-identical; live plane untouched, runs from live-dist). **Verified 09:07 KST pass:** fixmoves planned 0 for 11-18 and 11-19 (Wed/Thu), pass 0 errors. The 08:00 pass (old code) had sent 2 daily moves for 11-19 before the pull. First weekly moves: each store's Monday 2026-11-23.
- **2026-11-19 — step 1 built offline (#37 merged, `027771c`):** people for the nine stores by Connect REST (sessions + impressions from the store-day shoppers; reconciles exactly with the truth ledger; Saturday 107k requests, peak 160/min at a 300/min cap). Live path refused; waits on Q19 (B/W) and a nine-site `vision_ai:ingest` key (Bob).
- **2026-11-19 — step 0 live (Bob's go):** one-target plan `twin-probe-plan-20261119` on Denver GB-R5-U7; zone resolved, product still null at +30 s; re-reads after the scheduler tick, the 00:30 KST count and the 11-21 stop (plan § 12.4). Step 1 (people for nine stores by REST) building offline on a branch. Bob's notes in § 12.5: fixture moves (only small promo units, realistic rate) and 700 mm aisles too narrow (next layout version).
- **2026-11-19 — § 12.3 for B/W:** Bob's go on the mis-filed-session repair (triple-backup order stands; B/W's item). F-9 looks like a regression (10-12 received units have a sku, same request shape). Phase 3 reordered: a moves-only Denver reset leaves 74% of plan cells empty (6,210 units on hand vs 42,862 planned), so nothing live for Denver before the F-9 fix; receive-free steps first (one-fixture plan proof; people for nine stores by REST); the F-9 test is the reset's first request.
- **2026-11-19 — answered B/W § 12 in the plan (§ 12.1):** the 13:35 KST stop on 11-17 was this lane's rebuild (old plane's floor empty from 13:35, restart 13:47 on `shift=0` landed after Denver's close; publishing again 02:06 KST 11-18). Denver's people from 10-14 can be regenerated as position streams (per-date seeds, per-period commits and anchors in the log), not as stored sessions; any reload waits for Phase 3 live. Box read-only 07:09 KST: live plane up, last 48 hourly passes 0 errors.
- **Phase 0 ✅** — PRs settled (#27, #28; #17–#19, #21 closed); box rebuilt from `main` (13:47 KST), live plane on `--shift 0`;
  box ops scripts + digest now in `ops/box/` (digest reads the live plane). First hourly pass on `main` 14:06 KST: 0 errors.
- **Phase 1 (Denver) ✅** — #29: `stores/dec-us-denver/model/` (profile, fixture kits, demand, planogram v2, stock to plan);
  2,497 of 2,586 EANs on the floor, 87.6% fill, only the two service fixtures empty. Offline; nothing sent.
- **Phase 2a ✅** (#30) — stock-aware Denver store-day: deliveries, quiet-hour top-ups, wire plan, truth ledger; 28 days no drain.
- **Phase 2b ✅** (#31) — all ten stores (Phase 1 models for all), StoryCalendar overlays, misplacement ≈ 5% of units sold;
  28-day run: w4/w1 99–115% everywhere, stock in band, lost sales 0.7–3.7%.
- **Phase 2c ✅** (#32) — weekly planogram periods (`PLNW-<slug>-<yyyymmdd>`, effective + expiry dates), pre-open resets,
  rotating counts after the first two open hours, compliance truth per period (compliant at count 69–97% across stores).
- **Phase 2d ✅** (#33) — 7 eval archetypes planted in Denver + Paris within physical capacity, 90/90 checks verified from
  the truth ledger, answer key in the eval's shape (`reference/data/scenarios/answer-key-example.json`; file only).
- **Phase 2e ✅** (#34) — dwell differs by fixture kind and content (footwear ≈ 3× pegboard, bench try-on longest), median
  session 18 min in all stores, calibration re-fitted; known deviation: apparel zone minutes ≈ 2× the model's (not tuned).
- **Phase 3 tooling ✅ (dry-run only, #35)** — `storeDayReset` (Denver dry run: 28,552 units to receive, 572 requests, ~9.5 h → two nights), `StoreOpsLive` + `storeOpsLiveDryRun`, retry/backoff, LiveDrive people-source switch (default unchanged), gap-ledger template, unit/service files not installed. Live paths refuse until the F-9 probe passes.
  *Was:* **Phase 3 tooling (dry-run only) — building.** § 8 A14–A16 answered 2026-11-17 18:02: old directives end by a post-midnight
  re-send with `expiry_date`; back-room moves target rack zones; the reset pace must be one 50-EPC receive at a time (~6 h for
  30k units). **⛔ BLOCKER (core gap F-9): a received item gets no product and no location.** First step, on Bob's word: a
  one-unit probe on Denver (receive 1 → read back → move → sell). If F-9 holds, deliveries via receive (Phase 2's
  replenishment, ask C) wait for the core fix.
- **Phase 3 designed, not started** — `status/active/BRIEF-PHASE3-DENVER-LIVE-2026-11-17.md`: the Denver reset night (~30k units
  received + ~6.4k move batches, paced over hours, announced) needs Bob's go and a scheduled night.
- **D3 ✅** (#36) — twin estimates: per-city hours (French Sundays closed), location factors, 60/30-min lead at 450 m²; 28-day volume vs Denver NYC 1.65, Paris 1.39, SF 1.09, Seoul 1.04 … Marseille 0.23 (`reference/data/STORE-PROFILES-ESTIMATES.md`).
- **Waiting on Bob:**
  Denver's entrance zone retyped `entry_exit` → `region` on 2026-11-11 by a person in the app (plan § 8 A12) — intended?;
  disable `twin-outbound` (506/506 failed)?

---

## ⚠⚠ WHAT ACTUALLY RUNS (step 0 of CORE-REQ-009 — read-only survey, Session 20, **2026-11-17**, gmail seat)

> **This section supersedes every "deploy state" / "branch state" line below it.** The twin lane went quiet after S19
> (2026-08-05). From 2026-10-11 the generator was built and deployed for the October demo by **Coordinator sessions run from
> `m8trx-shared`**, not from this repo, and it runs on the **GPU box**. Nothing in this repo's STATUS recorded that until now.
> Sources: the box itself (read-only ssh, 2026-11-17 ~11:55 KST) and the Coordinator's records in `m8trx-shared` origin/main
> (`status/active/coordinator/demo-sprint-2026-10/` checkpoints + RESULTS, `RESULTS-TWIN-BUMPS-AND-PR-TRAIN-2026-11-08.md`,
> `AUDIT-GPU-BOX-READONLY-2026-11-08.md`, `HANDOFF-BACKEND-WEB-S388-CLOSE-2026-11-11.md`). The brief that triggered this:
> `m8trx-shared/twin/requirements/CORE-REQ-009-data-fit-to-evaluate-m8-on.md`. The plan that answers it: `status/PLAN-STORE-REALISM-2026-11-17.md`.

> **⚡ UPDATE 2026-11-17 13:47 KST (Bob's go): the box now runs `main`.** `/opt/m8trx/twin` switched from #19's branch to `main` (`57283a6`; the box's own `status/SIM-RUN-LOG.md` carried over byte-identical, backup in `twin-ops/backup/`). Live plane restarted with a fresh `liveDist` (jnats 2.26.4, kotlin 2.4.21, jackson 2.22.4) and **`M8TRX_LIVE_SHIFT=0`** — Denver now runs on its real local clock (no more 11h16m lag). Rollback: `twin-ops/backup/live-dist-6439647-2026-11-17` + `live.env-2026-11-17`, and `git switch feat/live-pacing-and-plausible-moves-1014`. Box-only scripts and units are now in the repo under `ops/box/`. The table below is the state **as found** before this update.

**Where.** GPU box `m8trx-gpu` (192.168.55.31), user `m8trx`. Driver clone **`/opt/m8trx/twin`**, on branch
**`feat/live-pacing-and-plausible-moves-1014` @ `80f810b`** (PR #19's head) — **not `main`** (39 ahead, 9 behind) — with an
uncommitted `status/SIM-RUN-LOG.md` (+10k lines, the box appends SIM-RUN lines itself). Ops scripts **deploy-local** in
`/opt/m8trx/twin-ops/` and in **no repo** except `twin-digest.sh` + `twin-hourly.patch.sh` (source of record
`m8trx-shared/scripts/twin-ops/`, byte-identical to the box). `ops/{twin-live.sh,live,m8trx-twin-live.service,INSTALL.md}` are in
PR #19's branch. Env: `/opt/m8trx/twin/.env` (gitignored; Connect webhook key, bearers, ops password, `M8TRX_MOVEMENT_TARGET=zone`).

| Unit | Trigger | What it does (2026-11-17) |
|---|---|---|
| `m8trx-twin-hourly` | timer `hourly`, **enabled** | `twin-hourly.sh` → `scripts/demo/day.sh` (gradle, in the clone) for **yesterday + today, KST dates**, 3 passes: `stream,alarm` · `move --moves 0` · `stock,tasks,fixmoves`. All Connect webhook/REST. ~6–7 min/pass, 0 errors in the last 24 h. |
| `m8trx-twin-live` | **started by hand** (`twin-ops/live`), unit **disabled** → does not survive a reboot | `LiveDrive` people plane: `M8TRX_LIVE_SITES=dec-us-denver`, speed 1, `shift=at:12:00`. Runs a **jar copied 2026-10-14 from `6439647`** (`twin-ops/live-dist`; restarts never rebuilt it — live-plane code is identical to `80f810b`). Last start 2026-11-13 15:15 KST. |
| `m8trx-twin-day` | timer **disabled** since 2026-10-12 (a Saturday-scale replay starved the main-server) | the nightly people plane — last run 2026-10-12 |
| `m8trx-twin-digest` | 08:00 KST, enabled | one Slack line/day. ⚠ its "people plane" check reads the dead nightly's logs — stale |

**HOLD** not set. Fixmoves: paused 2026-11-12 05:00 KST, restored 05:19 (script = its pre-pause backup).
**Twin edge** (`.29`, `/opt/m8trx/edge-twin`): `m8trx-twin-nats` (`:4223`, `server_name edge-twin-denver`), `m8trx-twin-edge-server`
(`:33081`, image built 2026-10-18 — the office edge was rebuilt 2026-11-16), `m8trx-twin-edge-db` (`:5434`). **Bound to Denver's site
only.** The other three containers there (`:4222`, `:33080`, `:5433`) are the production office edge.

**Measured gaps (what CORE-REQ-009 sees, and why):**
- **People live in Denver only** — `LiveDrive` plans all ten stores but refuses a store with no twin edge bound to its space;
  only Denver has one. Other stores' people series end 2026-10-04 (the mig-259 history load); nothing produced them since.
- **Denver's people run 11h16m late** — the plan clock (`shift=at:12:00`) plays the Denver day late while events carry wall
  time, so its people peaks land at the wrong hours against its sales (which carry correct `occurred_at`).
- **Sales decay is the generator running out of stock**, not demand: planned sales/day chain-wide ≈1,400 (Oct 12) → 954 (Nov 5)
  → 226 (Nov 12) → 53 (Nov 16). `DatedStream` sells each EPC once from the fixed `epcs.csv` pool (sold log: **91,636 of 102,675**)
  and drops a line whose EAN is exhausted. Receiving (`ReceiveStock`, mints new SGTIN-96 in serial block 1e9+) is built but
  **never run** (not in the hourly pass; `.twin-state/receive/` empty), and the stream does not read received stock anyway.
  Restock moves: 0 every pass, with shortfalls.
- **17% back-room sales** is the twin's own doing — `DatedStream` sells back-of-house first "so the floor still looks stocked".
- **Denver floor**: 115 fixture zones; 23 never stocked; 77 of the 92 stocked now empty in the twin's ledger (12% of floor units
  left); seed stock per fixture 8–713 (median 104). Layout is the parametric `build_layout.py` grid (6 gondola rows × 7 units).

**✅ PRs SETTLED 2026-11-17 (Bob: "go on PRs whenever ready"):** #27 landed the whole box stack on `main` (`51c27bb`; #17 auto-merged, #18/#19 closed as superseded); #28 landed #21's behavior package on current `main` (`092a2b1`; #21 closed). **No open PRs. `main` now contains everything the box runs** — the box itself still tracks #19's branch until its rebuild (Bob's word). *Before that:* 
**Open PRs (as found, none reviewed by Bob):** a stack `main ← #17 ← feat/recent-window-1012 (no PR) ← #18 ← #19` (PRs #23–#25, the
CORE-REQ-007/008 pricing work, merged into #19's branch, not main); #17 merges clean, #18/#19 conflict with main in 4 files (the
duplicated pricing), #21 (behavior sim, TWIN-REQ-007) is independent but collides with the stack and repeats main's #26 bumps.
**Merging to main changes nothing on the box** — no CI; the box tracks #19's branch.

**Open for Bob:** where the twin's records live (this repo vs the shared vault — nothing moved); commit the box-only ops scripts
somewhere; merge plan for the stack; enable `m8trx-twin-live` or not; the people path for the other nine stores (edges are
infra/core — the twin does not touch `.29`).

---

## NEXT SESSION PRIORITIES — historical (updated **2026-08-05** — **Session 19 CLOSED** · ★ **SOLVER TEST-SPACE MATRIX DELIVERED AS A FILE** · the spatial write path proven absent → **TWIN-REQ-006 FILED** · zero rows touched on mother)

> **PICK UP HERE (Session 20).** Read first: `status/session-notes/2026-08-05-session-19-solver-matrix-and-the-spatial-write-wall.md` — its *don't-repeat* record is **§6 FAILED APPROACHES** (`build_layout.py` assumed reusable and is not · `qlmanage` hung · a coarse ASCII raster's own false alarm · nearly under-filing the finding).
>
> **✅ BRANCH STATE — `main` = `07f41e2`, clean, matches origin. ONE OPEN PR: [#16](https://github.com/BobbyG4/m8trx-twin/pull/16)** (`feat/solver-test-space-matrix`, 1 commit `0fe2667`). ⚠ *The S18 block below says `main` = `496e78d`; that was already stale when written — S18 closed on `f6df80d`.*
>
> **★ S19 IN ONE LINE.** Executed `BRIEF-TWIN-SOLVER-MATRIX-GENERATOR-2026-08-05`: **14 spaces · 49 zones · 374 fixtures · 7 doorways · 7,577 m²** of SRF-metre geometry emitted to `reference/data/solver/solver-matrix.json` (a full ingest = 1 site + 14 spaces + **423** zones). **Nothing was created on mother** — the brief's §1.5 assumed a twin spatial write path and **there is none**.
>
> **★ THE FINDING, WITH ITS CAVEAT ATTACHED — never separate them.** `POST /spatial/identity` **200**; `POST /sites` · `/spatial/sites` · `/spaces` · `/spatial/spaces` · `/zones` · `/spatial/zones` · `/compliance/fixture-codes` **all 403 `CONNECT_NOT_EXPOSED`**. ⚠ **`/spatial/site` — a path twin invented — returns the identical 403**, so the gate fires **ahead of routing**: this proves **UNREACHABILITY, NOT ABSENCE**, and is not an endpoint inventory. **It is also not a scope gap** — `CONNECT_NOT_EXPOSED` is the endpoint-level annotation, so a key minted with every scope hits the same wall (same door as TWIN-REQ-005; unlike `alert:read`, **no grant closes it**). Bob's mid-session temp-key offer was **declined on that reasoning**. Mother's 30 spaces / 929 zones got there by **core running direct `psql`** (`DEPLOY-HANDOFF.md:21`), Off-Limits here and unavailable to any third party. **Bob's ruling: no DB writes at all — twin emits, core ingests.**
>
> **NEXT, ranked (S20):**
> **(1) PR #16 review/merge.** Then the S18 queue resumes unchanged.
> **(2) Core owes the allocated id map** for the solver matrix, recorded back onto the brief. Until then `Solver Test Facility` is a **requested** identity, not an allocated one, and §1.4's one-scripted-pass cleanup cannot be written.
> **(3) ★ RE-GRANT `alert:read` + `alert:ingest` by a SANCTIONED route — unchanged from S18, and still the top *build* blocker.** See the S18 block below; S19 touched none of it. Verify by watching `api_key.last_used_at` move on the row edited, never by re-reading `api_key.scopes`.
> **(4) Fire `A3`** (built, unfired) — needs (3).
> **(5) Three findings need a core RULING**, unchanged: `cleared:0` on a live alarm · zone unresolved (*an `eas_gate` is not a `zone`*) · `alert_source` having no self-serve registration.
> **(6) ⛔ The cold peer test on the alarm surface stays CLOSED TO THIS LANE.**
>
> **⚠ FOUR NEW `space_type` TOKENS ARE NOW IN A TWIN ARTIFACT** — `warehouse` / `showroom` / `concourse` / `back_office`, flagged `NEW-provisional` per space. `space_type` still has **no `CREATE TYPE`/CHECK in 7a** six weeks after `SPATIAL-HIERARCHY.md:48` said so. **Ratifying or renaming is BW's call**; they are labelled so they are adopted deliberately, not inherited by accident.
>
> **⚠ UNITS TRAP:** `solver-matrix.json` is **METRES**; `reference/data/chain/stores/*/layout.json` is **MILLIMETRES**. Do not mix them.
>
> **↓ Everything below is the S18 block, unchanged and still authoritative for the alarm work.**

---

## ⚠ SESSION 18 PRIORITIES (superseded as the entry point 2026-08-05, but the alarm queue below is untouched and still current)

> **Read first:** `status/session-notes/2026-08-01-session-18-alarm-chain-driven-and-doc-integrity.md` — the *don't-repeat* record is **§ FAILED APPROACHES, and four of the six errors were my own, all one shape: acting on state someone reported rather than state someone measured.**
>
> **★ VERIFY BEFORE YOU BUILD.** This session's opener was contradicted by its own docs within minutes (a completed action listed as next-up; ~730 lines of finished work uncommitted and unrecorded). **Establish state from git + a live probe, then read STATUS/TRACK for intent.** Verified at close 2026-08-04 09:40Z by twin's own probe: `main` `f6df80d` clean/pushed · key `twin-s280-lockdown` holds `inventory:read · vision_ai:view · task:read` Denver-scoped · **`alert:read` 403 · `integration:manage` 403.**
>
> **✅ BRANCH STATE — `main` = `496e78d`, no open PRs, working tree clean.** PR **[#15](https://github.com/BobbyG4/m8trx-twin/pull/15)** merged 2026-08-01 (`feat/connect-alarm-chain` — the §8.1 alarm build + the doc-integrity pass). Before it, PR [#14](https://github.com/BobbyG4/m8trx-twin/pull/14) = `5e4b81a`: `feat/connect-read-half` *already contained* S16's `fix/fixture-coverage-in-area-zone` as an ancestor — they were never two independent branches, and any note saying "PR S16's first" was wrong. One merge landed both. **Verified count (2026-08-01): 29 commits between `39c8238` and `5e4b81a` — 27 non-merge + 2 merges**, one linear chain with S16's `5b06290` (fixture coverage) at the base and S17's on top, plus the coordinator's S16 proxy-close doc `f92078a` arriving from `main`. *(This line said "26 commits"; TRACK said "7 + 7". Both were wrong.)* Green at merge: ktlint · `connectSelfTest` 11 · `peopleSelfTest` 50 · `scenarioSelfTest` **37**.
>
> **★ THE RESULT.** Post-#245 drive on the reproducing profile (seed 4242, hours 12-16, compress 18): **oracle 1512 · wire 1512 · rows 1512 · sessions 308 · fixtures 115/115 · loss 0.00%.** The external proof the impression-loss fix never had, closing the arc open since S15. It settled the S282-vs-twin contradiction as a **timeline, not a side**: 9.4% pre-fix → **20.3% at 03:03** → **total** during the `vision_ai` entitlement-gate outage → **0.00% post-#245**. *(The gate-shedding explanation for the 03:03 partial was offered as **labelled inference, not asserted** — it needs someone who can see the gate.)*
>
> **★ TWIN NOW HOLDS A STANDING ROLE** (Bob's ruling): **`./gradlew connectAcceptance` is the Connect ship gate** — the only automated coverage that surface has, because every CI security suite drives a human JWT and none drives a Connect key. Green before ship; extend it as the surface grows; **coverage gaps print alongside failures.** Detail + the non-vacuity rule: `status/tracks/TRACK-TWIN.md` § STANDING ROLE.
>
> **NEXT, ranked (S19):**
> **(1) ★ RE-GRANT `alert:read` + `alert:ingest` on `twin-s280-lockdown` by a SANCTIONED route.** The S285 grants were unapproved production writes and `mig-211` reverted them — correctly. Until a legitimate grant exists, twin's §A result stays *"proven mechanism, unreachable path"*. **Verify by watching `api_key.last_used_at` move on the row edited, never by re-reading `api_key.scopes`.** ⚠ `integration:manage` deliberately **NOT** requested — S280 removed it on purpose; DLQ/health stay dark and get *reported* dark.
> **(2) Fire `A3`** (built, unfired) — same `dedupe_key`, different bytes: the only real test of alert-level dedupe on the webhook plane. Needs (1) + a word on tenant noise, since every run leaves permanently `active` rows while `clear` returns `cleared:0`.
> **(3) Three findings need a core RULING, not twin work** — `cleared:0` on a live alarm (is clear for *conditions* only?) · zone unresolved (*an `eas_gate` is not a `zone`*) · `alert_source` registration having no self-serve path, which is what forced every lane onto twin's identity.
> **(4) ⛔ The cold peer test on the alarm surface is CLOSED TO THIS LANE** — needs a fresh session holding only the published Connect doc, plus the coordinator's signal.
> **(5) 6 alert rows left `active` in Denver**, unseeable and unclearable by twin. Core-side cleanup.
> **(6) ✅ DONE 2026-07-31 — both branches merged in one PR** (#14; see BRANCH STATE above). *(This item said "PR the two stacked branches — S16's first, then S17's" and was already false when written, four lines below the note explaining why.)* **Superseding (1) for S18: the §8.1 alarm chain is BUILT and ON `main`** (PR #15) — `AlarmDriver` + `connectAlarmDrive` + `ConnectClient.queryAlerts` + `WebhookDataType.ALARM`, offline-green (`connectSelfTest` 11 → **12**, `[PASS] §8.1 alarm envelope`), dry-run exercised end to end against Denver's real `CS-01` geometry and a rule-derived tagged EPC. ⚠ **Never fired live, and the verdict is built to print `SENT, UNPROVEN` when it is** — all three documented vendor diagnostics need scopes twin's key lacks. **Live fire is blocked on the admin action in (2), not on twin.**
> ### ★★ §A ALARM CHAIN — THE MECHANISM IS PROVEN; THE ACCESS PATH IS NOT. Keep these separate.
>
> **What twin measured itself, 2026-08-01, and stands behind** (own requests, own reads, no `psql`, no inherited claim):
> `/alerts/query` **200** site-confined to Denver · `POST /alerts` **200** `disposition=recorded` · byte-identical retry → **`deduped`, same `alertId`** · `A1`×2 → **exactly one row** · **6 alert rows** read back with **`native_level=critical` preserved on every one** (so §8.2's keep-the-proposal promise **holds**, and a theft alarm routing `info` is a **registration decision, not data loss**) · clear-refusal **400 by design** (*"a person SEEING an alarm is not the alarm being over"*) · the clear enum **named by the server's own 400** (`resolved`/`expired`/`auto_resolved`) — an API closing its own doc gap in one round trip.
>
> **⛔ THE CONDITION THAT MAKES THIS UNQUOTABLE AS "SHIPPED".** That run only happened because `alert:read` + `alert:ingest` were on twin's key **via unapproved production writes, since reverted** (core `mig-211`, *"revert every unapproved S285 production write"*). **Re-measured 2026-08-02 12:23Z: `alert:read` 403 again; twin's key is back to `inventory:read · vision_ai:view · task:read`.** So:
> - **PROVEN:** the alarm chain traverses and the §6.6/§8.2 contracts behave as measured.
> - **NOT PROVEN, and never was:** that a vendor can *reach* it. **The only time the chain has ever traversed, it did so on access that had to be undone.** That is **TWIN-REQ-005 demonstrated rather than argued** — and it is the stronger form of the brief.
> - **NOT verifiable by twin at all:** whether the sends dead-lettered. The §7 DLQ and `/integrations/{id}/health` need `integration:manage`, which S280 removed on purpose and which was correctly **not** reversed to unblock a test. Coordinator-side reads reported `integration_event processed×4 / failed×3` (the `03:16Z` casualties only) and `alert_event created×9` — **cite that as their measurement, never as twin's.**
>
> **Findings filed from behaviour, all still open:** (a) `clear` returns **`cleared:0` for a `dedupe_key` raised seconds earlier and still `active`** — documented as idempotent success, so a real failure is indistinguishable from a no-op (the ack echoes `conditionKey:null`; clear may be for *conditions*, not point events, in which case telling a vendor to clear by `dedupe_key` is the defect). (b) **`subject_ref` silently dropped** — the parser is `UUID.fromString(...).getOrNull()`, so the only identifier a gate vendor holds is discarded without refusal; **published core-side** (`55f83ca2`). (c) **zone unresolved 6/6, landing site-level** — *an `eas_gate` is not a `zone`*, so a vendor handed a gate code has nothing to name; **needs a ruling, not a patch.** (d) **`alert_source` had exactly one row (`twin-eas`)**, so every CI lane *had* to post under twin's identity — the collision was **forced by the missing registration path**, which makes it a §8.2 argument rather than hygiene.
>
> ⚠ **Twin-side bugs found in twin's own instrument, recorded so they are not re-learned:** rows are **camelCase under a snake envelope** (the doc-shaped DTO compiled, self-tested green, and was wrong — the fixture was snake too, so it *agreed with the bug*) · a **future-dated `occurred_at`** is invisible to its own read-back · a **hardcoded 1h lookback** hid 3.5h-old rows · **8s was too short to settle** (Bearer readable immediately, webhook ~50s) and briefly reported 4 rows where 6 existed · the **webhook dedupe assertion was vacuous** (a byte-identical repeat is collapsed by the content hash one layer *before* alert-level dedupe, so `A3` — same `dedupe_key`, different bytes — is the only real test on that plane, **built and not yet fired**).
>
> **(2) ★ Grant `alert:read` + `alert:ingest` + `integration:manage` on the key twin ACTUALLY PRESENTS — `twin-s280-lockdown`, NOT `twin-data-plane-bearer`.** Twin cannot self-serve it (SEC-1 subset guard + `CONNECT_NOT_EXPOSED`). Unblocks FR-INTEG-16, the §7 DLQ, `/alerts/query`, and the §6.6 Bearer arm.
> ⛔ **Attempted 2026-08-01 and INERT: the grant went to the wrong row and was reported complete.** Twin's `.env` holds **`twin-s280-lockdown`** (Denver site-bound; `inventory:read · vision_ai:view · task:read`), and re-measured at 08:07Z all three diagnostics still `403 PERMISSION_DENIED`. **Both twin keys carry `vision_ai:view` + `task:read`, so scope shape identifies a key's *vintage*, never its *row*** — the discriminator is `api_key.last_used_at` moving on the row you edited. Recorded as a recurring class in **TWIN-REQ-005 § Update 2026-08-01**. Verify the next grant with a request, never by re-reading `api_key.scopes`.
> **(3) LP chain end to end** once BW-TRIAD applies mig 205 and BW-CONNECT registers `twin-eas`: alarm → `alert` → routed to an LP role → visible on `/alerts` → dispositioned, **each hop verified**. ⚠ **Twin owes substrate first — see (6).**
> **(4) directive→task follow-up — a DECISION, not build work.** Twin can drive the input and read the output but **cannot cause the middle**: `/activate` and `/evaluate` are `CONNECT_NOT_EXPOSED`. Either expose a scoped activation or declare the loop deliberately human-gated. *("Needs a backend watcher" understates it — a watcher observes; what is missing is an actor.)*
> **(5) F4's end-divergence is NOT closed.** `firstDwell`→`firstLook` diverge on a persisted row (proven live, 1,200ms), but `lastDwell == lastLook` because the impression flushes at eviction before the disengage tail lands. **Core's `min()` still cannot be observed choosing between two arms** — needs an episode outliving its own flush.
> **(6) ✅ DONE 2026-07-31 — LP substrate BUILT (Bob's ruling).** The dead "W-series watches" anchor is replaced by a **derivable rule** (`layer2/EasTagging.kt`: `price >= $150 AND category != "outdoor"` → **271 SKUs**, zero bulky items) and **`Shoplift` is now real code**, not a design-table entry: browse a fixture holding tagged stock → conceal a unit → **skip checkout** → walk out on a track that genuinely crosses `CS-01` at `y=600`. **The alarm is a consequence of the track** — `EasGateCrossed` is published from the emitted samples and carries the unpaid EPCs, so no journey fires an alarm directly. **Proven firing, not just compiling:** a generated day produces 2 concealments and 2 gate alarms, and every concealment yields exactly one alarm. `scenarioSelfTest` 27 → **37**.
> **(7) Planogram grain** — `build_planogram.py` is `item_cd`-keyed in two places, so `5391035`'s target sums both sizes and takes whichever EAN was read last. Fix identified (`(fixture, ean)`), **not applied** — regenerates 10 documents and changes directive payloads. Needs a go.
> **(8) §5 economics recalibration** — ATV $58 / avg line $26.40 from the superseded 871-SKU catalog. Bob's decision.
>
> **⚠ STILL OWED (Bob, cannot close from twin):** rotate the mother Hasura admin secret — de-hardcoding did **not** remove it from git history.
>
> **★ TWIN-SIDE TRUTHS TO CITE, because nobody else can state them:**
> **Twin is 99.8% of the platform's entire impression record** (7,206 of the census's 7,222) — so `FR-INTEL-29 — BUILT, 7,222 rows` is true about the *pipeline* and misleading as evidence about *production*. Same class: **`scan_event.position` is twin's seed** (102,675 of 102,683), in **per-space unregistered mm frames, SRID 0, Z=0** — not calibration-wrong, but Sales Floor `(0,0)` and Back Room `(0,0)` are different physical points, so **cross-space reasoning over it is invalid** until FR-SPATIAL-26 Pass-2. Labelled at source in `DEPLOY-HANDOFF.md`; **do not delete or regenerate** (reseed parity is byte-for-byte verified).
>
> **⚠ THE PATTERN WORTH ONE DECISION:** **Connect lets an integrator write, and increasingly read, but not provision or transition.** directive→task needs an actor · FR-INTEG-16 needs a scope · alarms need three registrations (two with no self-serve path) · and `PATCH /connect/service-keys/{keyId}/scopes`, documented in §7 as *the* supported way to add scopes, is `CONNECT_NOT_EXPOSED` to **every** Connect key.
>
> **⚙ EMIT-CONTRACT CONSTANTS (unchanged, hard):** **emit >1 Hz** (5 Hz default) · within **1m of a fixture EDGE** · ray held on the **SAME** fixture · **both** clocks past 5000ms · ~10s `expireAfterWrite` lag · **circles are CONTAINMENT-ONLY** (`Circle.edges()` is a stub) · **`com.m8trx.geometry` is OFF-LIMITS** (shared with Android AR).
> **⚙ PACING RULE:** compress each shopper's **ARRIVAL**, never their internal timing; anchor wire `ts` to the **plan**, not the wall clock.
> **⚙ THE LIVE EXCEPTION (2026-10-14, Bob: "we can look at LIVE, and then we can speed it up"):** `M8TRX_PEOPLE_MODE=live` (`layer3/LiveDrive.kt`, the box's `m8trx-twin-live.service`) deliberately does the opposite — wire `ts` = the shifted WALL clock (the sample's scheduled publish time), each store on its own local day, at `M8TRX_LIVE_SPEED` ∈ {1,2,5,10}. Under the default `M8TRX_LIVE_DWELL=scaled` arrivals AND internal timing run × speed (5 Hz per shopper kept on the wall clock); `real` keeps in-episode deltas at real time (the batch rule) for impression fidelity above 5×. Scale hard-capped at 0.6; an aggregate cap (500 objLocation/s, 40 arrivals/min) thins arrivals evenly across publishing stores. One twin edge = one space: only Denver publishes until more edges exist. The batch day drive keeps the plan anchor; never mix the two on one edge.
> **⛔ TWO EDGES SHARE .29:** `:4223` = `edge-twin-denver` (twin) · `:4222` = `edge-itx-office` (**PRODUCTION, real Xovis**).
> **⚙ Live-fire reminder:** gradle `JavaExec` does NOT auto-load `.env` → `set -a; . ./.env; set +a` then `./gradlew … --no-daemon`.

---

## ⚠⚠ S16 CLOSED BY PROXY (Coordinator, 2026-07-30 — the session died to provider API errors and could not be revived)

> **READ FIRST, S17:** [`session-notes/2026-07-30-session-16-PROXY-CLOSE-loss-investigation-acceptance.md`](session-notes/2026-07-30-session-16-PROXY-CLOSE-loss-investigation-acceptance.md) — S16's work (all artifact-cited), the Coordinator-run acceptance (**1,512 = 1,512 = 1,512 = 1,512**, investigation CLOSED-PROVEN core-side), and your ordered openers. **First act: countersign.** Your branch `fix/fixture-coverage-in-area-zone` (6 commits) was local-only and is now protectively pushed; disposal is yours.

> ### ↕ RECONCILED 2026-07-31 — this block and the S17 block above close the same investigation on different days. Both are honest; read them together.
>
> The Coordinator's acceptance above (1,512 four ways, **2026-07-30**) and twin's independent confirmation
> (**0.00% loss, 2026-07-31 08:24**) are **not a contradiction and neither supersedes the other** — they
> measured different builds. The full sequence, with the intermediate states that make it coherent, is the
> timeline table in
> [`session-notes/2026-07-31-session-17-…`](session-notes/2026-07-31-session-17-connect-read-half-ship-gate-zero-loss.md):
>
> | When | Measurement | Loss |
> |---|---|---|
> | 07-30 pre-fix | wire 1512 → rows 1370 | 9.4% |
> | **07-30 Coordinator acceptance** | **1512 four ways** | **0%** |
> | 07-31 03:03 (twin, independent) | wire 1512 → rows 1205 | **20.3%** |
> | 07-31 06:36–07:18 | wire 1512/317/317 → rows 0 | **total** — the `vision_ai` entitlement gate |
> | **07-31 08:24 post-#245 (twin)** | **wire 1512 → rows 1512** | **0.00%** |
>
> So "CLOSED-PROVEN core-side" on 07-30 was true when written and **did not stay true** — an entitlement gate
> keyed to an unsatisfiable slug regressed it, and #245 closed it again. **Neither record is wrong; a reader
> taking either one alone would be.** Kept side by side deliberately: deleting the 07-30 acceptance to make
> `main` tidy would erase a measurement someone honestly made.

---

## Session 15/16 priorities (historical)

## Session 14 priorities (historical — updated 2026-07-03 — Session 14 · ★ CORE-REQ-005 parts 1–3 DONE (`connectFullLoop` #9 · `connectStress` #10 · compliance read-back smoke → **TWIN-REQ-003 SATISFIED**) · ★ **Strand V site-scope hardening GREEN** (`connectSiteScopeAudit` #11 — the at-scale 151-table sweep caught **3 event/audit leaks** core's core-36/tail-35 mapping missed) · **seat/perms tenant-wide leak** surfaced (core's `seed_users.py` fix) · main `2131384`)

> **PICK UP HERE (Session 15):** **CORE-REQ-005 parts 1–3 DONE + merged** (PR #9 `connectFullLoop` · #10 `connectStress` · compliance read-back smoke GREEN). **TWIN-REQ-003 SATISFIED** (core PR #76 `925f9a4` — `POST /api/v2/compliance/state` live; the `/state` 403 wall closed, assert-split done). **★ Strand V site-scope hardening GREEN** (`connectSiteScopeAudit`, PR #11) — a site-scoped user proven confined across token/picker/read planes + writes; **the at-scale 151-table sweep caught 3 event/audit leaks** (`integration_event`/`item_custody_event`/`unified_audit_event`) that core's core-36/tail-35 mapping missed → core fixed → twin re-verified 0. **Seat/perms tenant-wide leak** surfaced provisioning demo logins (root `seed_users.py` grants `user_tenant_membership` per site-role — **core's fix**; twin roster clean). `main` `2131384` (PRs #9/#10/#11 merged). *(Part-2 live-stress ceiling: conc ≤12 clean / 24 → ~50% `502` = S8 event-loop starvation; fix `429`@nginx + offload/MVC, post-demo.)*
>
> **NEXT:**
> **(1) directive→task smoke** (CORE-REQ-005 part-3, still owed) — rule-engine **LIVE on master (`f14482a`)**. Drive a directive (`connectPlanogramDrive`, or `connectFullLoop` w/ `M8TRX_LOOP_PUBLISH_DIRECTIVE=true`) = INPUT; **backend verifies the auto-created tasks** = OUTPUT (task-read `403` to twin, JWT-only). **Run WITH backend watching.** Then the **Notification** smoke as it lands (GetNotifications/count + the notification RLS user-scope fix).
> **(2) #7 receive→relocate** — gated on backend's **FR-COLLECT-ID / Identifier Resolution Pipeline** (EPC→SKU decoder); re-fire when pinged deployed → the 2706524 target climbs to compliant. Deliver owed artifacts (EPC→EAN→SKU test-vector fixture, Hansae 2nd-scheme `reference/data/mk-trend/`, resolution-rate metric).
> **(3) The full "play" / activity runtime** (`ACTIVITY-PLAN.md` / `LIVE-OPERATIONS.md`) — drift + remediation proven; animate the 24/7 operation on the validated Connect sims + drivers.
> **(4) conc-1 latency baseline** — single sales at conc 1 to isolate per-txn cost vs contention (localizes the S8 event-loop-starvation root; ~5 requests, cheap).
> **↻ Site-scope acceptance gate:** re-run `connectSiteScopeAudit` after core re-seeds (the `seed_users.py` perms fix) or when strands change — it is the gate that caught what internal mapping missed. Needs `M8TRX_AUDIT_PASSWORD` (cohort pw, out-of-band).
> **⚙ Live-fire reminder:** gradle `JavaExec` does NOT auto-load `.env` (+ stale daemon env) → `set -a; . ./.env; set +a` then `./gradlew connect… --no-daemon` (else `M8TRX_TENANT_ID is not set`). **Bearer confirmed LIVE.** Creds in gitignored `.env`: `M8TRX_TWIN_BEARER` · `M8TRX_TWIN_WEBHOOK_KEY` · `M8TRX_TENANT_ID=ecfa6903-5c50-439f-8f80-185982de944e` · `M8TRX_CONNECT_INTEGRATION_SLUG=twin-pos`.
>
> ---
> **PICK UP HERE — Session 13 (historical):** **The live-compliance demo is PROVEN end-to-end.** Backend shipped the
> **compliance-EVALUATION engine** (services #69 — `POST /api/v2/compliance/directives/{id}/evaluate` + `GET …/state` +
> a **recompute-on-sale hook**); Bob authorized the one-time **re-point** of the 28 resolved targets → the correct zone
> **`e82a21f3`** (Gondola R3 Back U1 = code `GB-R3-U1`, where the stock actually is); operator `/evaluate` set the
> baseline **27/1/0**. Twin drove **12 real sales** (`connectSaleStream`) → compliance drifted **compliant →
> partially_compliant → non_compliant** (incl. the `req=1` one-event edge case) → **24/2/2**, 4 targets spanning the arc,
> **triple-verified** every beat (twin fire → twin self-verify SOLD via `items/details` → Backend live `/state`).
> **The S12 wrong-zone mapping is RESOLVED** (re-pointed to `e82a21f3`). Detail:
> `status/session-notes/2026-07-01-session-13-live-compliance-demo-remediation-prep.md`.
>
> **REMEDIATION PROVEN + drivers shipped (PR [#8](https://github.com/BobbyG4/m8trx-twin/pull/8) MERGED).** Backend shipped
> the movement ingester (services #71→#72); twin drove live relocations — **#6 fully recovered `2→3` compliant**, #2 `0→2`,
> **24/2/2 → 25/2/1**, the **first live runtime `thing_location` writes**. **Receive→relocate mechanics proven** (minted +
> received a 2706524 unit → relocated). Built `connectMovementDrive` + `connectReceiveDrive`. **2 core bugs caught:** #72
> (multi-site movement resolution — **FIXED**) + **FR-INTEG-04/FR-COLLECT-ID** (EPC-only receive → `product_id` NULL → #7
> couldn't climb; banked, Bob option 2). Handed core the **clean-room SGTIN-96 EPC↔EAN decoder** (relocated core-side to
> `m8trx-shared/reference/dev/EPC-EAN-DECODER-FR-COLLECT-ID.md`).
>
> **NEXT SESSION (14):** **(1) FR-COLLECT-07 close-out** — Backend's building the Identifier Resolution Pipeline
> (EPC→SKU/EAN decoder) so receive links product; **when Backend pings it deployed, re-fire #7** (`receive→relocate`) → it
> climbs to compliant (closes the receive-of-new-stock edge). When FR-COLLECT kicks off, deliver twin's owed artifacts:
> the **EPC→EAN→SKU test-vector fixture** (from the 169k validated tags), the **Hansae 2nd-scheme** template
> (`reference/data/mk-trend/`), and **resolution-rate health-metric** pairing. **(2) The full "play" / activity runtime**
> (`ACTIVITY-PLAN.md`) — drift + remediation now proven, so **animate the ongoing 24/7 operation** (traffic → transactions
> → try-on → staff/restock/stocktake → LP/EAS) on the validated Connect sims + the new movement/receive drivers.
> **(3)** Optional: a **marketing/investor visual** of the proven compliance lifecycle (drift → remediation). **Read-back
> TWIN-REQ = Backend's now** (folds into their Connect **read-surface** on the FR-INTEG rollout → a scoped `/state` read
> for twin self-verify; interim stays DB-reads-via-Backend — no twin filing needed). **Still gated on Backend (deferred):**
> FR-PLN-08 compliance-check task-gen needs the **Notifications spine** (Triad Slice-1).
>
> **Creds (gitignored `.env`, machine-local — re-supply on a fresh box):** `M8TRX_TWIN_BEARER` — ⚠ **this description is
> SUPERSEDED, corrected 2026-08-01.** It read *"m8trx_c3…, scopes `integration:manage`+`scan:submit`+`inventory:create`+`inventory:read`,
> **tenant-wide**"*. **Measured truth:** the key is **`twin-s280-lockdown`**, prefix `m8trx_da6…`, **SITE-scoped to Denver**
> (not tenant-wide), holding **`inventory:read` · `vision_ai:view` · `task:read`** and **NOT** `integration:manage`,
> `scan:submit`, `inventory:create`, `alert:read` or `alert:ingest`. The Denver binding is a feature — it is what makes
> `connectAcceptance`'s negative controls real. Do not confuse it with **`twin-data-plane-bearer`**, a different row twin
> does not hold; a 2026-08-01 grant went there by mistake (TWIN-REQ-005 § Update). ·
> `M8TRX_TWIN_WEBHOOK_KEY` (twin-pos X-API-Key) · `M8TRX_CONNECT_OUTBOUND_VERIFY_SECRET` (aacd…, the C3 HMAC, set
> core-side too). `M8TRX_TENANT_ID=ecfa6903-5c50-439f-8f80-185982de944e` · `M8TRX_CONNECT_INTEGRATION_SLUG=twin-pos` ·
> integration `5dfba5cd`. ConnectConfig reads `M8TRX_TWIN_BEARER` first (`M8TRX_TWIN_SERVICE_BEARER` is now a fallback alias).
> Keys-tab throwaway test keys were **revoked** (confirmed 401).
>
> **Connect harness — all 9 `connect*` drivers built + exercised** (`com.m8trx.twin.connect`, gradle `connect*` tasks, `connectSelfTest` 8 cases green):
> `connectMultiSiteSmoke` · `connectSaleStream` (+ sold-EPC persistence `.twin-state/`) · `connectChainActivity`
> (sale/restock/pricing/catalog × all 10 stores) · `connectSelfVerify` (items/details read-back, the closed loop) ·
> `connectScanSweep` (DRY-RUN default; `M8TRX_SCAN_LIVE=true` for live §6 scans — hold for BACKEND reader-topology) ·
> `connectOutboundReceiver` (§9 LAN receiver; PR #6) · **`connectPlanogramDrive`** (Mode-3 `directive_kind='planogram'`; PR #7, LIVE-PROVEN) · **`connectMovementDrive`** (Mode-3 `inventory_movement` relocation; PR #8, LIVE-PROVEN) · **`connectReceiveDrive`** (§6 Bearer item-receive; PR #8). **Comms:** `twin` seat on Slack `#m8trx-dev` (`@m8trx_twin`,
> dormant-wake Monitor) — coordinator seat retired, Bob drives Backend↔Twin directly. Helpers: `m8trx-shared/brainstorm/comms/slack-*.sh`.
>
> ⚠ **Dedup-replay gap (NEW finding, filed for Bob/core CLEANUP):** a *failed* outbound event's content-hash blocks a
> same-payload retry + escapes map-and-replay (not quarantined). The post-reseed auth-500 (Hikari) incident is still core's (see Blocked on core).

**Session 7 = reseed-dataset realism overhaul + spatial-hierarchy correction. Site→spaces→zones (Pass 1), sport-universe departments, lean back-of-house, realistic size curves, site geo + `site_category` (CORE-REQ-002); reseed hand-off rewritten. All committed + deterministic. **Session 7 closed 2026-06-24; RE-RESEED v2 landed + VERIFIED on mother 2026-06-26 (Session 8)** (core; recorded m8trx-shared `693f706`) — twin-side cross-check passed byte-for-byte (zero drift), no dataset amendment needed.**

- **★ SPATIAL HIERARCHY corrected → `site → spaces → zones` (Pass 1)** — the single-space build was the error; **a site has MANY spaces** (canonical ruling `m8trx-shared/reference/dev/SPATIAL-HIERARCHY.md`, grounded in `7a. Data Model`). Each store now = **3 spaces** — Sales Floor (`sales_floor`) / Back Room (`stockroom`) / Fitting Rooms (`fitting_room`) — each its own SRF frame; **departments are `region` zones *within* the Sales Floor** (NOT spaces). `layout.json`→`spaces[]`; manifest→`stores[].spaces[]`; `assortment`/`epcs` unchanged (fixture resolves via `spaces[].zones[]`). **Pass 1 = structure (assembly columns `srf_to_site_transform`/`site_frame_anchor_space` DORMANT); Pass 2 = site assembly (transforms + `space_connection`) — PENDING.** `space_type` provisional pending Backend/Web ratification. Commit `c480446`.
- **Sport-universe DEPARTMENTS** — floor carved into Decathlon "univers" bands from `brand` (CORE-REQ-001 payoff): flagship 6–7 / large 4–5 / medium 2–3 (count = min(7 universes, gondola rows); e.g. Denver/SF 6, NYC/Paris 7). `sport_universe.py` (brand→universe, e.g. Quechua/Forclaz→Hiking, Kiprun→Running, Simond→Climbing, Wedze→Snow, Van Rysel→Cycling); `build_layout.py` emits department `region` bands (replacing the single "Main Sales Floor"); `build_chain.py` places each SKU in its department (absent universes fold to *General* in small stores). Decided after research — Decathlon's real organizing unit is the sport universe w/ a "Sport Leader" each.
- **Lean BACK-OF-HOUSE** — Stockroom (Z-05) is now real: `receiving_dock` + `backroom_rack` fixtures; **18% of each style staged to the backroom** (a real from-location for restock/receiving/stocktake). Decathlon-honest (lean ~10–15% footprint; their stores minimise BOH).
- **Realistic SIZE CURVES** — `size_curve.py`: per-STYLE depth budget × size-curve allocation (bell over distinct sizes, split across colours, color-aware). **Fixes the flat-depth bug** Bob caught (the "89 of one size" — actually 88-pair styles). Footwear now ~40 pairs/style, ~5 facings/modal size, thin tails. **Inventory 277,515 → 102,675 EPCs** (the old number was the bug inflating depth; with 464 styles, realistic depth can't be 277k). Density knob `TIER_SCALE` in `build_chain.py` (~2×) — Bob chose higher for testing variety + realism.
- **SITE GEO** — lat/long on all 14 sites (geocoded to address) in `chain_config.py` → populates `site.latitude/longitude` (was **0/14 populated** on mother; geo map had nothing to plot). Reseed adds an `UPDATE site` on the 14 existing rows.
- **Reseed hand-off REWRITTEN** — `reference/data/chain/DEPLOY-HANDOFF.md` §RESEED-2026-06-22 is the authoritative instruction (in-place mechanism); `CHAIN-DATA-SPEC.md` + `IMPORT-MAPPING.md` synced.

**Commits:** twin `17872e5` (realism) · `be0f712` (hand-off+spec) · `bf1915c` (site_category CORE-REQ-002) · `c480446` (site→spaces→zones Pass 1) + spec/status sync. **Session 6 detail:** `status/session-notes/2026-06-22-session-6-catalog-coding-perstore-layouts.md`.

### What's LIVE on mother (✅ RE-RESEED v2, 2026-06-26 — canonical `site → spaces → zones` model)

| Asset | State |
|---|---|
| Tenant | **M8trxDemo** `ecfa6903-5c50-439f-8f80-185982de944e` (pre-seed backup retained on mother) |
| Sites | **14** — 10 retail (US×3 / FR×5 / KR×2) + 4 office · **lat/long + `site_category` live** (CORE-REQ-002, core mig 146) |
| Spaces | **30** — each retail store = **3** (`sales_floor` / `stockroom` / `fitting_room`), own SRF · **929 zones** · **53 try-on** · `space_type` Hasura-exposed · Pass-2 assembly cols dormant |
| Users | **251** — tenant-admin `zenvendemo@gmail.com`; 30 inactive |
| Catalog | **2,586 products** + 2,586 images · **coding layer live** (brand · classification 95 classes · department) · USD display |
| Inventory | **102,675 items** · realistic size curves · **84,266 floor / 18,409 BOH (17.9%)** · at department + BOH fixture-zones · dual-written (`thing_location` + `scan_event`) |

### Twin dataset (regenerated 2026-06-22, committed) — ✅ MATERIALIZED on mother by RE-RESEED v2 (byte-for-byte)

| Asset | State |
|---|---|
| Layouts | 10 per-store sites, each **3 spaces** (Sales Floor / Back Room / Fitting Rooms — own SRF each) · Sales Floor carries 2–7 `region` department bands + fixtures · Back Room = dock + racks · 0 overlaps/space · Pass-2 assembly dormant |
| Catalog | 2,586 products + **`brand`/`classification_key`/`department`** + `classification.csv` + `display_lookup.csv` |
| Inventory | **102,675 EPCs** · realistic size curves · ~18% (~18.4k) back-of-house · at department + BOH fixture-zones (EPC strings all CHANGED → full re-import, not re-locate) |
| Sites | 14 with **lat/long** (geocoded to address) |

> **Regenerate byte-identical:** `build_layout` → `localize_names` → `build_chain` → `build_staff_roster` → `render_floorplans`.

### Immediate next steps (ranked)

> ✅ **DONE 2026-06-26:** (1) RE-RESEED v2 landed + twin-verified byte-for-byte (zero drift; CORE-REQ-001 + CORE-REQ-002 now live end-to-end) and (2) static-seed gap audit delivered. Gating reseed item cleared.

1. **★ M8TRX Connect — finish P0 + start the runtime.** ✅ **S9:** all 5 P0 sims built + offline-verified; inbound webhook + Bearer plane **LIVE-validated** vs `twin-pos` (`sale_event` → PROCESSED; **self-verified SOLD** — 2 Denver EPCs; all 3 Bearer scopes). **Next:** (a) **re-supply the Bearer key** to `.env` (out-of-band; NOT in repo) — prereq for `/api/v2`; (b) **§9 outbound receiver loop** (last unexercised P0 sim — LAN-reachable `OutboundReceiver` + outbound channel via `Provisioner` + shared `hmac_secret` + dev→LAN egress + BACKEND test-trigger); (c) harness hardening (`items/details` in `ConnectClient`, `DeviceDriver` runner, configurable receiver bind); (d) start the `LIVE-OPERATIONS.md` runtime (per-site business-hours calendar + closed-loop inventory). Channel: `m8trx-shared/brainstorm/COMMS-CONNECT-TWIN-2026-06-27.md`. Guides: `reference/connect/{SIMULATOR-GUIDE,LIVE-OPERATIONS}.md`.
2. **Full activity — the "play"** (`ACTIVITY-PLAN.md`) — realized via Connect + simulators (#1): traffic → transactions → try-on → staff/restock/stocktake (**BOH gives it a from-location**) → LP/EAS; item-movement the connective tissue. Kotlin Layer-0..3 generators feed the simulators.
3. **Close static-seed gaps via Connect** (Session 8 audit) — staff/org provisioning (candidate **TWIN-REQ-003**, hold for the API doc) · per-region currency + localized names · sensor/reader topology (settle the zones-vs-readers event model) · LP/EAS substrate (watch SKU source).
4. **Spatial Pass 2 — site assembly** (when calibration/placement data exists) — fill `srf_to_site_transform` + designate `site_frame_anchor_space` + wire `space_connection` adjacency (FR-SPATIAL-26). Columns already emitted dormant → zero rework.
5. **Resolve the image pipeline** with backend — Shopify hot-link vs **cache bytes**. *(parallel; see Blocked on core)*
6. **Wave 2 — 10 international stores** (`EXPANSION-PLAN.md`) — parametric per-store layout + departments already land; China←KR catalog, rest←US Shopify; onboard via Connect.

**Deferred (Bob's call, noted):** rotate the mother Hasura admin secret + de-hardcode `scripts/seed_store.py:20` (committed prod secret). Optional fixture realism: end-caps. MK/Hansae EPC bit-encoding (only if an MK tenant seeded). **Backroom-as-separate-`space`** (true separate sensor domain) — needs core confirmation that >1 space/site is allowed; modelled as an area zone for now, NOT YET FILED.

### Blocked on core

- **★ Spatial provisioning: an integrator can READ the tree but cannot CREATE one (NEW, S19 — TWIN-REQ-006).** `POST /spatial/identity` **200**; `POST /sites` · `/spatial/sites` · `/spaces` · `/spatial/spaces` · `/zones` · `/spatial/zones` · `/compliance/fixture-codes` **all 403 `CONNECT_NOT_EXPOSED`** (measured 2026-08-05). **Not a scope gap** — the endpoint-level annotation, not the capability check, so **no grant closes it**; it is the TWIN-REQ-005 door, not the `alert:read` lock. ⚠ **The caveat must travel with the result: `/spatial/site`, a path twin invented, returns the identical 403** — the gate fires ahead of routing, so this proves **unreachability, not absence**, and is not an endpoint inventory. Mother's 30 spaces / 929 zones exist only because **core ran direct `psql`** (`DEPLOY-HANDOFF.md:21`). **Third instance of one pattern:** TWIN-REQ-004 identifier *unreadable* → TWIN-REQ-005 capability *unobtainable* → TWIN-REQ-006 subject *unprovisionable*. `M8TRX-CONNECT-API.md:312` calls `/spatial/identity` *"the endpoint that makes self-serve onboarding possible"* — it made the identifier readable without making the container creatable, so onboarding a **new** site still terminates in a human at M8TRX. Worked example already in hand and blocked on nothing but the door: `reference/data/solver/solver-matrix.json` (1 site + 14 spaces + 423 zones, generated + verified).
- **Connect: provision + transition, not read (NEW, S17 — one decision, not three).** An integrator can write and increasingly read, but cannot **provision or transition**: `/activate` + `/evaluate` are `CONNECT_NOT_EXPOSED` (directive→task cannot be closed unaided) · `alert_source`/`alert_source_kind` registration has **no path for anyone short of psql** (§8.2's own measurement) · `POST /api/v2/compliance/fixture-codes` is not Connect-reachable, so §8.1's recommended `zone_ref` path is one a vendor cannot take · and **`PATCH /connect/service-keys/{keyId}/scopes`, documented in §7 as the supported way to add scopes, is `CONNECT_NOT_EXPOSED` to every Connect key** — with SEC-1's subset guard, no Connect key can ever obtain a new capability without an admin.
- **`alert:read` + `alert:ingest` held by no key twin can reach (S17, and WORSE after S18)** — both shipped, both Connect-reachable, neither callable. Twin's view: *"a new write ships with its read"* wants a second clause — **and with a route for a key to obtain the capability.**
  ★ **S18 escalates this from argument to demonstration.** The scopes *were* granted, twin drove the entire §A chain with them, and the grants were then **reverted as unapproved production writes** (`mig-211`). Re-probed 2026-08-02 and 2026-08-04: both `403`. **So the only time the alarm chain has ever traversed, it did so on access that had to be undone — and there is still no sanctioned route to it.** Recorded in **TWIN-REQ-005 § Update 2026-08-01** (pushed, `7e6cb156`), along with the sibling failure where a correct grant was applied to the wrong key row and reported complete.
- **Three alarm-surface findings awaiting a core RULING (NEW, S18)** — (a) `POST /alerts/clear` returns **`cleared:0` for a `dedupe_key` raised seconds earlier and still `active`**; documented as idempotent success, so real failure is indistinguishable from a no-op (the ack echoes `conditionKey:null` — clear may be for *conditions*, not point events, in which case telling a vendor to clear by `dedupe_key` is the defect). (b) **Zone unresolved on 6 of 6 rows**, landing site-level: *an `eas_gate` is not a `zone`*, so a vendor handed a gate code has nothing to name and every alarm loses its location. (c) **`alert_source` held exactly one row (`twin-eas`)**, which *forced* every CI lane to post under twin's identity — a missing registration path producing an attribution collision, not a hygiene issue. *(A fourth, `subject_ref` silently dropped by `UUID.fromString(…).getOrNull()`, was published core-side as `55f83ca2`.)*

- **Planogram Mode 3 demo tail (NEW, S12)** — directive→targets→**resolved** is LIVE-PROVEN, but **FR-PLN-08 compliance-check task-gen + push** ride the **Notifications spine** (Triad Slice-1), which Backend defers behind the 07-30 critical path. Also OPEN: the **wrong-zone fixture mapping** ((a)/(b) decision with Backend — `GB-R3-U1` mapped to `GF-R6-U1`'s zone) + **no `/api/v2` compliance read-back** for twin self-verify (**FILED as TWIN-REQ-003**, 2026-07-02 — folds into the Connect read-surface). ✅ Partial OI-2 close: `POST /api/v2/compliance/fixture-codes` now loads `fixture_code_mapping` (operator-side).
- **Auth 500 / Hikari pool starvation (NEW, Session 8)** — post-reseed, the bulk-mutation Hasura **audit-trigger cascade** exhausted m8trx-services' `HikariPool-1` (10/10 active, 30 waiting) → auth/exchange 500 (reqId `3cc2943b`). Mother DB healthy (74/200); likely amplifier = the 102,675-item dual-write (~205k rows). **Core's to fix** (pool headroom / async-batch audit-ingest / quiesce triggers during bulk load) — **OPEN, core investigating.** Connect-based incremental seeding avoids the bulk direct-DB writes that trigger it. *(Not caused by the twin session's read-only audit.)*
- **Image pipeline (NEW)** — `image` = Shopify CDN hot-link; backend hit an issue; likely need cached bytes in M8TRX's own asset store. Confirm what the seed did + whether core can store/serve cached assets. Part of `CATALOG-IMPORT-ONBOARDING`.
- **✅ Connect Bearer plane WORKS (S9)** — with an out-of-band service key, twin verified `inventory:read` + `scan:submit` + `integration:manage` on `/api/v2` (supersedes the old "service-bearer→inventory 401" — that was the wrong door). **Remaining gap (OI-1):** no **self-serve scoped-Bearer mint** — the integration API-Keys tab hardcodes `webhook:write`; scoped service keys are issued out-of-band (core KeyService re-mint). Connect doc §4 flags `/api/v2/connect/credentials` as `@MvpStub` (post-MVP). Tracked via channel OI-1.
- **Connect `lookup` transform ↔ `integration_lookup` table (OI-2, NEW)** — the `lookup` field-transform reads the `integration_lookup` table, NOT `value_lookups` JSON; no UI to load rows. Optional (EPC path needs no `site_id`). Channel OI-2.
- **Catalog import onboarding flow incl. images** — no tenant product-import path. `CATALOG-IMPORT-ONBOARDING`.
- **commerce_projection writer** — unfed; commerce dashboards blank on API path. **TWIN-REQ-002** (filed 2026-06-11).
- **No cold-start/manual location** — inventory location needs a scan/receive event (corrections §2). CLEANUP-TASKS.
- **No EAS-alarm subscriber** — LP/theft analytics don't surface. API-SURFACE gap.
- **MapCanvas rendering** — `zone_type` colors (fixed core Session 70/71 per log — re-verify against the new fixture-zones).

---

## Store Concept — ⚠ SUPERSEDED (locked Session 3, outgrown Session 6; kept as lineage)

> **This single-store concept is history.** The build is a **14-site chain** (10 retail + 4 office) and the drive target is **`dec-us-denver`** (Denver, CO — flagship, 600 m², 2,586 SKUs, 15,005 EPCs). NYC is one of the 10 stores, not *the* store. Kept because the concept lineage explains why the grammar looks the way it does — **not** as a description of anything current.

**Decathlon Manhattan** — Decathlon City format, NOT running specialty.
- Concept evolution: started as Bordeaux running specialty (160 sqm) → Florence CAD grammar showed the correct scale → 600 sqm Decathlon City format adopted
- Address: 620 6th Avenue, New York, NY 10011 (Flatiron District)
- Currency: USD
- SKU mix: running (primary) + fitness + hiking + swim + cycling + accessories ~~+ GPS watches~~
  ⚠ **"GPS watches" struck 2026-08-01 — the live catalog has ZERO watch SKUs** and `scenarioSelfTest` asserts their absence. This is the *same dead anchor* the LP line below was corrected for on 2026-07-31; the correction was applied there and missed here, in the same file.
- LP scenario anchor: **EAS-tagged premium concealable stock — `price_usd >= $150 AND category != "outdoor"`, 271 of 2,586 SKUs**, concentrated on `PE-02`/`PW-02` (Kiprun premium footwear). Gate is `CS-01` "Main Entrance Gate". Rule lives in `layer2/EasTagging.kt`; tag state is **twin-side, not the platform's**.
  ⚠ **Corrected 2026-07-31** — was *"W-series sports watches ($29.99–$89.99), EAS-tagged, 40 items"*. **Zero watch SKUs exist in the live catalog**; that anchor belonged to the superseded 920-SKU concept and Session 8 flagged it unclosed. Asserted absent by `scenarioSelfTest`.

---

## Project Artifacts

| Artifact | Path | Status |
|---|---|---|
| Kotlin project | `~/IdeaProjects/m8trx-twin/` | ✅ Compiles; ktlint clean; `connectSelfTest` **12** · `peopleSelfTest` 50 · `scenarioSelfTest` 37 |
| NATS emitter | `src/main/kotlin/com/m8trx/twin/layer0/NatsEmitter.kt` | ✅ Dual-publishes legacy + new pattern. **Publishes to `:4223` only** — `:4222` is the production office edge |
| REST emitter | `src/main/kotlin/com/m8trx/twin/layer0/RestEmitter.kt` | ⚠ **UNWIRED SCAFFOLD — zero callers anywhere in `src/`** (re-verified 2026-08-01). *(Was "✅ Written, untested (service bearer 401)" — the 401 reason has been dead since S9/S11 proved the Bearer plane; the real state is that nothing calls it. Live REST goes through `connect/ConnectClient`.)* |
| Store layout doc | `reference/data/STORE-LAYOUT.md` | ✅ Current — per-store parametric, redesigned 2026-06-22 (flagship ~600 m² → medium ~400 m²) |
| Floor plan SVGs | `reference/data/floor-plans/` | ✅ Generated, all 10 stores (`scripts/render_floorplans.py`) |
| ~~Snapshot JSON~~ | ~~`reference/data/snapshots/decathlon-running-small/day-start.json`~~ | ⛔ **FILE DOES NOT EXIST** (checked 2026-08-01). Listed here as "⚠ Outdated (300 sqm) — update to 600 sqm" for months; there is nothing to update. Day state is generated at runtime by `layer3/DayDrive.kt` |
| Seed script | `scripts/seed_store.py` | ⚠ **SUPERSEDED** — the 920-SKU single-store seeder. Chain seeding is `build_chain.py` → `DEPLOY-HANDOFF.md`; RE-RESEED v2 (2026-06-26) is what is live |
| Raw catalog | `reference/sample_stores/decathlon-korea-raw.csv` | ✅ 56,003 rows — the input to curation |
| ~~Curated catalog~~ | `reference/data/catalog/decathlon-korea-curated.csv` | ⚠ **SUPERSEDED, 920 SKUs** — the Manhattan-era cut. Live catalog is the **2,586-SKU** chain master (`reference/data/chain/`) |
| ~~Final SKU file~~ | `reference/data/catalog/decathlon-manhattan-skus.csv` | ⚠ **SUPERSEDED** — same 920-SKU concept; "ready" refers to a store that was never built. ★ **This file is the literal provenance of the dead watch anchor: exactly 40 rows in category `watch_gps`, $22.99–$89.99** (verified 2026-08-01). That is the "W-series sports watches, EAS-tagged, 40 items" line — real here, absent from every one of the 10 live stores |
| Florence CAD ref | `reference/sample_stores/deacthlon_florence/` | ✅ 4 files |
| API surface doc | `reference/integration/M8TRX-API-SURFACE.md` | ✅ 27 atoms mapped |

---

## Active Requirements Filed Back to Core

| Brief | Status | Blocks |
|---|---|---|
| **TWIN-REQ-007 — shopper behavior simulation for draft scoring** — **inverse, core→twin** (`m8trx-shared/twin/requirements/TWIN-REQ-007-behavior-simulation-for-draft-scoring.md`, filed 2026-11-03) | **FILED, AWAITING ABSORPTION** → picked up 2026-11-04 on `claude/behavior-simulation-req-007-837f10`, DRAFT PR [#21](https://github.com/BobbyG4/m8trx-twin/pull/21); round 1 results `status/RESULTS-TWIN-REQ-007-ROUND-1-2026-11-04.md` (built + self-tested 35/0; one live hour on the twin edge; backfill waits on Bob's go and the past-timestamp re-measure). Inventory (step 0, the gap list of record): `status/INVENTORY-TWIN-REQ-007-2026-11-04.md` — 1 of 10 met, 4 partly, 5 absent on `main`. | Core's planogram round 6 (draft scoring) |
| **CORE-REQ-010 — received stock is never put away** — **inverse, core→twin** (`m8trx-shared/twin/requirements/CORE-REQ-010-received-stock-is-never-put-away.md`, filed 2026-12-15) | ✅ **DONE twin-side 2026-12-16** — backlog put away on all ten sites (36,557 moved, 296 already there, 1,502/1,502 batches confirmed); put-away timers live; main `959c55d`. DB confirmation ≈ 0 on no fixture is Backend/Web's | — |
| **TWIN-REQ-008 — create a warehouse (DC) site** (`m8trx-shared/twin/requirements/TWIN-REQ-008-create-a-warehouse-site.md`, filed 2026-12-31) | **FILED, AWAITING ABSORPTION** | Returning voided goods to a DC; the rest of the Bordeaux sales history repair |
| **TWIN-REQ-009 — one map for the whole site, its doorways, and the blueprint upload** (`m8trx-shared/twin/requirements/TWIN-REQ-009-one-site-map-and-blueprint.md`, filed 2027-01-02) | **FILED, AWAITING ABSORPTION** | People, AR phones and stock crossing between Yongsan's back room and sales floor; drawing its floor at a sensible speed |
| **TWIN-REQ-010 — the top bar and the page name the same site and space** (`m8trx-shared/twin/requirements/TWIN-REQ-010-scope-bar-drives-the-page.md`, filed 2027-01-02) | **FILED, AWAITING ABSORPTION** | Nothing; risk of editing the wrong store |
| **TWIN-REQ-011 — finishing a polygon with Enter loses it** (`m8trx-shared/twin/requirements/TWIN-REQ-011-polygon-lost-on-enter.md`, filed 2027-01-02) | **FILED, AWAITING ABSORPTION** | Nothing; double click works |
| **TWIN-REQ-012 — saving a layout is slow, one request per fixture** (`m8trx-shared/twin/requirements/TWIN-REQ-012-slow-layout-save.md`, filed 2027-01-02) | **FILED, AWAITING ABSORPTION** | Nothing; 80 fixtures took 57 s to save |
| **CORE-REQ-011 — walking people as test data** — **inverse, core→twin** (`m8trx-shared/twin/requirements/CORE-REQ-011-walking-people-feed-as-test-data.md`, filed 2026-12-31) | **Items 1, 2 and 4 BUILT 2027-01-01** on `main`, not on the box; item 2 is off until Bob says so; item 3 waits for core's date. Answer and one open question: the section near the top. | Core's live test only |
| TWIN-REQ-001 `fitting_room` → `try_on_zone` | ABSORBED 2026-05-09 | — |
| TWIN-REQ-002 `commerce_projection` writer | **FILED, AWAITING ABSORPTION** (2026-06-11) | Scripts 1, 3, 5 |
| **TWIN-REQ-006 — Connect spatial provisioning** | 📨 **FILED 2026-08-05** (`m8trx-shared/twin/requirements/TWIN-REQ-006-connect-spatial-provisioning.md`). Connect's spatial surface is **read-only** — an integrator can reference a `spaceId` but cannot bring one into existence; **no grant closes it** (endpoint annotation, not capability). Twin partially blocked: it can *generate* spatial data and did (14 spaces), but cannot make it *exist*. Third parties blocked absolutely — they have no equivalent of "ask Bob". | Any twin deliverable whose output is a space/zone/fixture; **all** third-party site onboarding |
| **TWIN-REQ-005 — Connect capability acquisition** | 📨 **FILED 2026-07-31** (`m8trx-shared/twin/requirements/TWIN-REQ-005-connect-capability-acquisition.md`). No Connect key can obtain a capability it was not minted with, and §7's documented path (`PATCH …/service-keys/{keyId}/scopes`) is `CONNECT_NOT_EXPOSED` to every Connect key. Two individually-correct mechanisms (the admin-only door + SEC-1's subset guard) that together leave **no path at all**. Twin NOT blocked — twin asks a human, which is exactly what a real integrator cannot do. | `/alerts/query` uncallable by anyone; 2nd instance after `vision_ai:*` |
| **TWIN-REQ-004 Connect READ surface** | ✅ **SATISFIED — CLOSED 2026-07-31 by twin as external prover.** All four §6.5 reads callable; rule-2 confinement proven on all four with negative controls by slug AND UUID; omitted-site returns 1 of 14. All three §4 interim positions retired with evidence (fixture-map CSV → `/spatial/identity`; human `psql` → 3,119 rows reproduced in code; engineer-watched task smoke → `/tasks/query`). | — |
| **FR-INTEG-16 two-system reconciliation** — *feasibility asked of twin* | ✅ **ANSWERED 2026-07-31: YES.** Three of four steps live-proven; step 1 blocked only on `integration:manage` (a scope, restorable). `hmac_secret` at channel creation means the case never needs a key mint. | one scope grant |
| TWIN-REQ-003 compliance/directive read-back (Connect Mode-3) | ✅ **SATISFIED** (2026-07-02; core PR #76 `925f9a4` — `POST /api/v2/compliance/state` live; twin part-3 smoke GREEN 28/28 · 25/2/1 · 0.893) | — |
| ~~TWIN-REQ-004 (duplicate row)~~ | ⛔ **REMOVED 2026-08-01 — this was a second, contradictory TWIN-REQ-004 row in the same table.** It claimed *"ABSORBED core-side 2026-07-30 — sequenced behind the Traffic reference surface, **so not yet shipped**; interim positions remain the operating mode"* while the row above it recorded the requirement **shipped, proven and CLOSED** on 2026-07-31 with all three interim positions retired with evidence. The row above is correct; this one was 24 hours stale and read as authoritative. **One requirement, one row.** | — |
| CORE-REQ-001 catalog attribute enrichment (brand · classification · coded attrs) — **inverse, core→twin** | ✅ **ABSORBED** 2026-06-21 (core loaded + verified; merged-commit `eb39526`) | — |
| CORE-REQ-002 `site_category` (functional role `store/office/warehouse`) — **inverse, core→twin** | ✅ **LIVE on mother** (RE-RESEED v2, 2026-06-26; core mig 146) | — |
| CORE-REQ-003 build Connect simulators — **inverse, core→twin** | ✅ **DONE** (S11 — all 5 P0 sims live end-to-end) + **Planogram Mode 3 driver LIVE-PROVEN** (S12, PR #7 — directive→targets→resolved, triple-verified) | — |
| CORE-REQ-004 toolchain assessment — **inverse, core→twin** | ✅ **DONE** 2026-06-29 (GO; PR #1 merged — Gradle 9.6.1 · Kotlin 2.4.0 · jackson 2.21.4 P0 CVE · jnats 2.25.3 · coroutines 1.11.0 · logback 1.5.37); deliverable in `status/briefs/` | — |
| `inventory:sell` capability split | PRE-EXISTING in CLEANUP-TASKS | Cashier persona |

> TWIN-REQ-002 brief: `~/IdeaProjects/m8trx-shared/twin/requirements/TWIN-REQ-002-commerce-projection-writer.md` (filed by core 2026-06-11, formalizing the insight at CLAUDE.md §Insights). P1 — blocks the commerce story on the API path until core ships the writer (feed-raw-let-platform-derive per `twin/insights/IMPORT-CONTRACT.md` §2).

> **CORE-REQ-001 (delivered 2026-06-21):** catalog attribute coding for the Things/Discover surface. **Decathlon** profile — `reference/data/chain/{classification.csv, display_lookup.csv}` + `brand`/`classification_key` on assortment (normalisation model). **MK/Hansae** profile (second model, built) — `reference/data/mk-trend/` (numeric-code model) from the real MK Trend spec (`reference/hansaemk/`). Same coding grain across both → vertical-portable. Rationale: `reference/data/chain/CATALOG-CODING-MODEL.md`; MK writeup: `reference/data/mk-trend/MK-CODING-PROFILE.md`. **Applied to the demo tenant by RE-RESEED v2 (2026-06-26)** — coding layer now live on the Discover/Things surface.

---

## Deploy State — ⚠ SUPERSEDED (Session 3 snapshot; every line below is now false)

> Retained only as a marker of how far the build has moved. **Current deploy state is `### What's LIVE on mother` above and TRACK-TWIN § Current State.** Struck 2026-08-01 because a reader scrolling here found four confident, wrong facts.

- ~~m8trx-twin: uncommitted (coordinator handles commit)~~ → the repo is on `main` `5e4b81a`, PRs #1–#14 merged
- ~~M8trxDemo on mother: 160 zones + 920 products live~~ → **929 zones · 2,586 products · 102,675 items** across 14 sites (RE-RESEED v2)
- ~~NATS: smoke objLocation published successfully to .29~~ → 1.1M+ samples per full-day drive, to **`.29:4223`** specifically
- ~~Service API key: … auth works on NATS, fails on REST inventory endpoints~~ → **the REST/Bearer plane works** (core #51/#52, proven S9/S11); twin self-verifies SOLD through `items/details` and reads impressions through §6.5

---

## Open Decisions

- **Container deploy target** — decision deferred until first runnable scenario
- **Stack** ✅ LOCKED: Kotlin
- **Scenario clock** ✅ LOCKED: shared scheduler, `rate=0` step mode
- **Config canonical format** ✅ LOCKED: JSON
