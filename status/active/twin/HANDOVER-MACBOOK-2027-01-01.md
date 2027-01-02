# Twin lane handover: iMac → MacBook CLI (2027-01-01, 18:30 KST)

> **2027-01-02: the move did not happen. Bob put the lane back on the iMac.** The state, to-do list and rules below still hold; skip § 6.

Bob picks this lane up tonight in the **CLI on the MacBook**, same seat (gmail), while the desktop app there runs the other seat.
Read this first, then `CLAUDE.md`. The iMac session stops writing when this lands: **one writer at a time.**

## 1. Where things stand

- `main` holds everything that is finished. The last code merge is `7f2cd07` (people movement, CORE-REQ-011). No code is half done.
- **The live Twin needs no Mac.** It runs on the GPU box from `6290467` (the edge reconnect fix). The box does not have `7f2cd07` yet, on purpose.
- Checked 18:11 KST: live program up, 689,241 Denver events since 23:11 last night, 0 dropped, no link loss; no failed services; hourly runs 0 errors; each of the ten sites' latest delivery finished without error. French sites had no shoppers today: they are closed on 1 January.

## 2. For the Backend/Web lane: where the Twin's work on CORE-REQ-011 is

- **The Twin's answer:** `m8trx-twin` `main`, `status/STATUS.md`, section **"▶ CORE-REQ-011"**.
- **The request and core's own notes:** `m8trx-shared/twin/requirements/CORE-REQ-011-walking-people-feed-as-test-data.md`.
- **Code:** merge `7f2cd07` (`livefloor/AnswerKey.kt`, `livefloor/OwnEdge.kt`, Denver's doors in `livefloor/Floor.kt`). How to switch item 2 on: `ops/INSTALL.md`, search `OWN_EDGES`.

| Item | State |
|---|---|
| 1. Answer key beside the dry-run file | Done, on `main` |
| 2. Busan's people also to Busan's own edge (`:4224`) | Built, on `main`, **off**. Not on the box. Never tried against the real Busan edge |
| 3. Denver to the walking feed | Waits for core's date. Visitor numbers will jump (777 planned on 12-30, against about 430 a day now) |
| 4. Denver's people use the two real doors | Done, on `main`. Core should make its Denver files again |
| 5. Spread people across the aisle | Withdrawn by core |

**Step 3 of core's release (Twin's edges to the new build): answered.** Core read its code: the part that ignores other sites' people is off at that step, so Busan's map should not go blank. Nobody has tried it. Look at Busan's map before and after the restart.

**Still open, for core:** once Busan's own edge also hears Busan, do **both** edges make live-map pins for the same people? That decides whether people could show twice. Wanted before item 2 goes on.

## 3. To do

**Needs Bob**
1. **Busan's second edge on the box** (after the pins answer). Pull `main`, add the setting, restart the live program between about 22:30 and 02:00 KST (both sites closed), check both links in the log, then look at Busan's map. Bob said: "Ask me before putting it on the box."
2. **Busan's border at y 5,500:** move it 400 mm? Core measured 88% right today and about 96% after. It changes the platform and our `layout.json` on the same day, and core writes the coordinates. The new line should be clear of where people stand at PE-02 and PW-02.
3. **A DC site** for returns. Core checked TWIN-REQ-008: the product cannot create one today; it is a small server and web change, and core has asked Bob whether to build it. Bordeaux is paused until then.
4. **Merge `feat/sale-void-return-senders`?** The void and return senders, off by default.
5. Is Busan's map still showing about 20 people who do not move? (Only Bob can see it.)
6. Old agent worktrees on the iMac: remove them? Nothing in them is missing from `main` or GitHub.

**The Twin can do without asking (reading only)**
1. **Mon 4 Jan:** the first real weekly plan run. Korea 00:05 KST, France 08:05, New York 14:05, Denver 16:05, San Francisco 17:05. Then count restock tasks left on lines the new plan dropped.
2. Seoul and Busan: restock tasks after deliveries close as planned.
3. Denver's 8,851 units over target, left to sell down. The 23 December re-check is not recorded anywhere, so treat it as not done.
4. Watch CORE-REQ-011 for core's replies.

**Later, small**
- If an edge is down when the live program **starts**, it can still give up. The reconnect fix covers a running program only, and it has not been through a real outage.
- The New York and Paris delivery timers are on the box but not in `ops/`.
- The test suites are slow (about 1 h 15 min in all; the floor test about 20 to 30 min on the iMac).
- Older branches never merged: `feat/floor-second-edge-busan` (27 Nov, the same idea as item 2, replaced by `OwnEdge.kt`), `fix/core-req-007-twin-prices`, `claude/behavior-simulation-req-007-837f10`. Read before deleting.

## 4. The sales history repair (paused)

- Plan: `status/briefs/PLAN-SALES-HISTORY-REPAIR-2026-12-30.md`. What is wrong: the Twin once sold expensive bikes in place of sold-out goods. Cause fixed 17 Dec.
- Trial done 30 Dec at Bordeaux: 3 receipts, 5 bikes voided, all back in stock. **Left at Bordeaux: 397 receipts, 486 units, plus an early burst of 331 units.** The other sites are not approved.
- The list, which lived only on the iMac, is now in `status/active/twin/sales-repair/`: `allbad.csv` (site, unit, receipt, price, `main` or `early`; 13,024 lines), the trial's input and its result. The `early` lines cover more than the burst days in the plan's table.
- **A void works up to 90 days after the sale and cannot be undone.** First limits: Lille 20 Jan, Lyon 21 Jan, Seoul 22 Jan, San Francisco 29 Jan, Bordeaux 30 Jan, Busan 31 Jan, Denver 4 Feb, Marseille 6 Feb, New York 7 Feb, Paris 11 Feb; the main batch from 19 Feb. A DC site by about 15 January keeps all of them in reach.
- If there is no DC in time: Bob adds one by hand, or the voids go without returns and the sites keep the extra units.
- After voids Bob re-runs the sales totals with his own login. Never ask for that login.

## 5. Bob's rules that are easy to miss

- Nothing on the box, `.28`, `.29`, mother or the dev database changes without Bob's own word in the session. A word passed on by another lane is not approval. No merge to `main` without his word; branches are free.
- **Never publish to `:4222`** (the real office). Live is `:4223`; `:4224` is for Busan only. The repo's `.env` on the Macs points at `:4222`: never source it for a drive.
- Everything goes through the product's own calls. Something missing becomes a TWIN-REQ, never a workaround. No edits in core's repositories except `m8trx-shared/twin/`.
- Do not re-run a stopped delivery until Bob says the cause is fixed or safe. Never touch `twin-ops/HOLD`. Before heavy work on the box, check for `/opt/m8trx/twin-ops/FLOOR-IN-USE`. Never edit under `/opt/m8trx/twin` by hand.
- Before a restart of the main server or a large burst of calls: no count open at the office, and tell Backend/Web.
- **"Reset" means the Claude usage reset.** Never reseed or reset a site's data.
- Protected files: each site's `assortment.csv`, `epcs.csv`, `layout.json`, `planogram.json`, `fixture_ids.csv`; `keys-*.csv`; `store-operating-model.json`; `behavior/dec-us-denver.json`; `scripts/demo/day.sh`; `ops/box/*`.
- Words: site, fixture, scan, integration, under/over. Reports: result first, plain and short; say what was checked and what was not.
- Routine work goes to Sonnet agents, and every agent call sets `model`.

## 6. Starting on the MacBook

1. In the CLI run `/status` and check it says the gmail seat. The CLI and the desktop app sign in separately.
2. `cd ~/IdeaProjects/m8trx-twin`, `git status`, then `git pull --ff-only`. If that checkout has changes of its own, stop and look first.
3. Set this clone's author so the log shows who wrote: `git config user.name "BobbyG4 (MacBook CLI)"`.
4. **`m8trx-shared` on that Mac is the other lane's working folder.** Do not pull, switch or commit there. Read with `git fetch` and `git show origin/main:<path>`; file a brief from a worktree of your own.
5. The box: `ssh m8trx@192.168.55.31`, clone `/opt/m8trx/twin`, operations `/opt/m8trx/twin-ops` (`live status`, `log/live.log`). It signs through 1Password, so Bob approves the first time. The box's `.env` is the current one; never print keys.
6. Java 21 is needed for gradle.

First message to paste:

> Read status/active/twin/HANDOVER-MACBOOK-2027-01-01.md and CLAUDE.md in m8trx-twin. You are the Twin lane, picked up from the iMac. Fetch both repositories, tell me in plain words what changed since 18:30 on 1 January and what needs me. Change nothing yet.
