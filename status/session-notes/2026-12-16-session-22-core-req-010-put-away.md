# Session 22 — CORE-REQ-010: received stock put away (2026-12-15→16)

**Seat / machine:** gmail seat, iMac. Live reads and sends ran on the GPU box (the iMac `.env` is a stale June copy without the service key).
**Brief:** `m8trx-shared/twin/requirements/CORE-REQ-010-received-stock-is-never-put-away.md` (filed by Backend/Web 2026-12-15). Its closing header is the core lane's to write.

## Result

All ten SITES' backlog put away on 2026-12-16, 00:09–06:46 UTC, one SITE at a time with Bob's go before each:

| SITE | moved | already there | batches | UTC |
|---|---|---|---|---|
| Denver | 12,163 | 3 | 490 | 00:09–01:16 |
| NYC | 4,636 | 2 | 187 | 01:33–01:59 |
| Paris | 4,049 | 0 | 167 | 02:10–02:33 |
| SF | 3,347 | 0 | 138 | 03:08–03:27 |
| Seoul | 3,318 | 0 | 136 | 03:31–03:50 |
| Lille | 2,083 | 0 | 86 | 04:34–04:46 |
| Bordeaux | 1,557 | 0 | 64 | 04:47–04:56 |
| Lyon | 2,206 | 1 | 91 | 05:31–05:44 |
| Marseille | 1,637 | 11 | 67 | 06:25–06:34 |
| Busan | 1,561 | 279 | 76 | ~06:36–06:46 |
| **Total** | **36,557** | **296** | **1,502** | |

0 refused, 0 superseded, 0 unconfirmed; every SITE back on the hourly pass after its run. Checked by reading every batch's outcome back from the results route (`GET …/results?idempotency_key=`).

## What changed (main)

- `50eb449` every received unit gets a move; the morning sends receives, top-ups and only the put-aways already due; the rest wait for the quiet hours; one-off backlog put-away (`PutAwayBacklog`), with an in-stock read on the platform first (paced 1 read / 0.5 s; a read failure stops the run).
- `188f22e` backlog batches per back-room fixture, not per fixture and EAN: the dry run went from 17,691 batches (~37 h) to 1,402 (~3 h).
- `7b9494d` the dry backlog's platform read paced like the live one.
- `959c55d` put-away timers for Paris and NYC (the first eight missed the two SITES whose delivery timers were hand-installed).
- On the box: clone pulled to `959c55d`; `m8trx-twin-putaway@.service` + ten `m8trx-twin-putaway-<slug>.timer` installed and enabled ~03:23 UTC (Bob's word for sudo).

## Checks before and around the run

- Dry run on a read-only copy of the box ledger: 36,869 units (36,730 from the 11-19/11-21 rebuilds, 139 from the stopped 12-10/12-11 deliveries), none off-rack. Platform in-stock read: 36,869 of 36,869 in stock (185 reads).
- The stopped 12-10/12-11 deliveries (the `internal_error` stop, Backend/Web's): every unchecked batch looked up on the results route and the ledger before its SITE ran. Failed batches whose units were later put on the floor or sold were left out; units never moved went in as first moves. Lyon's 4FA8 (1) and Marseille's 11 were predicted "already there" and came back so.
- No count open at the office; the 12-16 release (merged 03:53 UTC) restarted the main server between or around runs; runs wait out a restart of up to 10 minutes.
- Put-away timers' first runs (03:30, 04:30 UTC): exit 0, nothing to send, SITE flipped back to hourly. Paris's 04:00 morning, first on the new code: 378 tags received, 190 top-up batches, 54 put-away batches left for its quiet hours (from 08:30 UTC).

## Decisions (Bob)

- Live backlog one SITE at a time, asked before each, deploys between SITES.
- Skip any unit no longer in stock; never re-send a stopped batch blind.
- Denver 8,851 over target (40,722 on hand vs 31,871): left to sell down, since each day's order skips products over target; re-check against target on **2026-12-23**.

## Not checked / open

- Per-unit location is not readable by twin (`items/details` gives state, not fixture). Backend/Web can confirm "in stock on no fixture" ≈ 0 per SITE.
- Busan's earlier +279 ledger surplus very likely equals the 279 "already there" (probably the 11-21 recon placing units without `placements.csv` rows). Not verified.
- First quiet-hour put-away sends not yet seen at time of writing.
- A future backlog run must go before a SITE's morning, or it re-sends that morning's put-aways (harmless "already there").
- Paris and NYC delivery timers are still hand-installed on the box, not in `ops/`.
- `storeOpsSelfTest` LiveDrive golden hash fails on main; pre-existing.

## Errors (mine)

- Estimated the in-stock read at ~5 h; it takes 200 EPCs per read, so ~3 min. Corrected to Bob.
- The first timer set missed Paris and NYC.
- A wait loop matched `23:00:00` for `00:0`; rewritten to match the exact hour.
