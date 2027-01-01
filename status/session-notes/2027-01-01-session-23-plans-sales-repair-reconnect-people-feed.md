# Session 23 — weekly plans, sales repair, edge reconnect, walking people as test data (2026-12-16 → 2027-01-01)

**Seat / machine:** gmail seat, iMac. Live work ran on the GPU box on Bob's word. **Continues on the MacBook CLI:** [handover](../active/twin/HANDOVER-MACBOOK-2027-01-01.md).

## Shipped (main)

| Merge | What |
|---|---|
| `be67f94` 12-17 | Sold-out goods are replaced only within a price band; demand and a weekly cap for premium units. This stopped the false sales jump |
| `a3caaa3` 12-30, `9322fac`, `f0bbbbd` | Weekly plans renew themselves; 2027 plans; own lock |
| `e270fa4` 12-30 | Restock tasks close after the delivery that fills them |
| `38f5e60`, `42c0681`, `e61dd9c`, `ad087e8`, `ef6eaec` 12-31 | Sign-in renewal, Denver holidays, test clean-up, read-only sales repair tools, store models on the corrected layout |
| `6290467` 12-31 | Live feeds reconnect after an edge restart, and alert after 5 minutes down. **On the box since 23:11 KST** |
| `7f2cd07` 01-01 | CORE-REQ-011 items 1, 2 and 4: answer key, Busan's own edge (off), Denver's two doors. **Not on the box** |

Not merged: `feat/sale-void-return-senders` (`f6f244a`). The two lines of `docs/twin-req-008` came in with this close, so that branch is no longer needed.

## Decisions (Bob)

- Undo the false sales by voiding them, one site first (Bordeaux), then return the goods to a DC site. Never fake data.
- French deliveries on 1 January may run; leave it simple.
- Busan's people go to both edges, port 4224 for Busan only; ask him before it goes on the box.

## Found out

- **A plain reconnect was unsafe.** The NATS library sends its queued messages to whichever server answers first: 2,751 reached a wrongly named one in a test. Each attempt is now a new, empty connection, used only after the server's name is checked.
- On 31 December Denver's feed stopped without a Slack alert after an edge restart; Busan's did alert.
- A void puts goods back on the floor, and there is no DC to send them to: TWIN-REQ-008.
- Denver's `layout.json` has one gate where the platform has two doors. Fixed in code; the file is unchanged.
- Busan's people were said to walk along an area border. They also stand on it (PE-02, PW-02). Core proved that one border causes 87% of the false moves.
- The same "second edge for Busan" was built on 27 November and never merged. Look for old branches before building.

## Mistakes, not to repeat

- I said the live program gives up "without a Slack alert". True for Denver only.
- Three quick probes counted nothing because the script read the wrong field. Check that a count is not zero before using it.
- I asked Bob to hold core's step 3 over Busan's map. Core's code read says it is safe; nobody has tried it.

## Tests at close

`7f2cd07`: floor 13/13, links 10/10, lint clean, and every other offline suite passed (those ran just before the doors fix, which none of them uses). A real 10-minute Denver dry run: same 47 people in feed and key, all 27 comings and goings at a door. Not tested: Busan's real edge; a real outage.
