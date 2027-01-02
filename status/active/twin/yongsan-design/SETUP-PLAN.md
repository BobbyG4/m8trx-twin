# Yongsan: bringing the store online like a real customer

Written 2027-01-02. **Site created the same day, 17:12 KST** (Decathlon demo account, id `4283d78d-b32a-43de-892b-710268da1446`). Its two spaces followed the same evening, with their real borders. The sales floor is fully drawn: 93 fixtures and 6 areas, identical to the design. 86 fixtures have their kind (shelves, rails, hooks) and face their shoppers. The entrance, the back room door (our assumption where) and seven back room shelving units are in. One of the 407 new products is loaded as a test. No staff or stock yet. Snags and recommendations: [UX-LOG.md](UX-LOG.md).

**The rule (Bob, 2027-01-02):** no direct push into the database. The store comes online through the web app, and through Connect where a customer's own system would do the job. The setup is also the test: is the web app right, and is everything a small site needs built?

**How this was checked:** by reading the app files that dev.m8trx.com serves to every browser, and the published Connect reference (last changed 2026-12-18), both on 2 January. No screen was clicked through: the browser was signed out. "Built" below means the screen or call exists, not that it was tried.

## Answer

**Enough is built to start, and probably to finish, without the database.** The web app can create the site, its spaces, the floor, the products, the price zone, the shelf plan and the staff. Connect can load the opening stock, the photos, the prices and the full plan, then run the sales.

Connect cannot do it alone: it cannot create a site, a space or a fixture (TWIN-REQ-006, still open). So a person does the store, and the customer's systems do the goods. That is also how a small store would really do it.

## Step by step

| # | Step | Who and where | State | What to watch |
|---|---|---|---|---|
| 1 | Create the site | Person: Sites, New Site | Built | **The form asks for opening hours but does not send them.** The first-site form for new accounts does. |
| 2 | Create two spaces: sales floor 225 m², back room 11 m² | Person: the site's Spaces, New Space | Built | The form asks for name, floor and size only. **Nothing marks a space as the back room.** |
| 3 | Make the fixture kinds: gondola, wall bay, rack, shoe display, table | Person: Fixture templates | Built | **Done 2027-01-02:** 14 kinds, set on 86 fixtures. Our heights are assumptions. |
| 4 | Draw the floor: 93 fixtures and 6 regions, the border, the entrance line | Person: Space Management | Built, slow | Shapes can be copied with Ctrl/Cmd+C and V, several at once, but no button or hint says so; each copy is then named and placed by hand. **No layout import was found.** A floor plan picture can be shown behind the drawing, but the page has no way to upload one. |
| 5 | Add the 407 new products | Person: Catalog, Import from CSV; Connect: price and currency | Built, in two parts | **Done 2027-01-02.** The import brings the photo but drops price and currency, so `send_prices.py euro` follows it. Files: `build_catalog_import.py`, `send_prices.py`. **Danger of the import, see below.** |
| 6 | ~~Add the photos~~ | Comes with step 5 | Not needed | The import takes the photo's web address. |
| 7 | Set won prices | Connect sends the prices to the Korea price zone | Built | **Done 2027-01-02 for the 407 new products** (`send_prices.py won`). The 25 we already sold keep the Korea price they had: changing it would change Seoul and Busan too. |
| 8 | Make the shelf plan | Connect: the full January plan | Built | **Done 2027-01-02,** in force 3 January to 15 February: 2,047 lines, all matched (`send_plan.py`, reference `PLN-dec-kr-yongsan-january-2027`). The editor run by hand was not tried. |
| 9 | Invite a manager and staff | Person: Users, Invite | Built | **Eight invited 2027-01-02, all pending** until 16 January. Bob accepts them from the Dev Inbox. See Staff below. |
| 10 | Make the store's key | Person: Connect, credentials | Built | **Prices need no new key:** Bob's `twin-po-sim-2` (integration `twin-pos`, all sites) already sends catalog and prices, and was in use 2027-01-02. The box holds it. Stock and sales can use a key tied to Yongsan. |
| 11 | Load the opening stock: 6,937 units | Connect: receive into the back room, then move to the fixtures | Built | **Done 2027-01-02:** 56 minutes, nothing refused. Tag serials 250,000,000,000 upward, clear of every other store. |
| 12 | Count people | M8TRX installs the edge and cameras | **Not self-service** | The site's Sensors page says cameras and readers are "Not built yet". Realistic: we would install these ourselves. |
| 13 | Open: sales, deliveries, put-away | Connect, from the Twin | Built | Needs the Twin changes below. |

## The danger in step 5

The import has two modes and **starts on Replace**. The page says Replace deletes every product in the account first. The Connect reference says it no longer deletes, but marks every product that is not in the file as discontinued. Either way, a 407-product file in that mode hits the 2,586 products that the ten live stores sell.

So: choose **Append**, check it on the screen before pressing Import, and try a file of one product first. A real customer adding a second store could fall into this. It is the first thing to report.

## The test run

I act as the store's manager in the browser. Bob signs in himself. Each step is logged: what was done, how long it took, where it got stuck, and whether a store manager could do it without help.

**Rules**
- Nobody at M8TRX fixes anything behind the scenes. If a step needs that, the step failed.
- A failed step is written up as a TWIN-REQ. If a real customer could do it through Connect, we go on that way; if not, we stop there.
- Briefs are written after the run, from what it proves, not from this reading.

**Round 1: the empty store** (steps 1 to 4). Create the site and spaces, draw one section (Running shoes) and time it. Then decide whether to draw the rest by hand or ask for a layout import first.

**Round 2: the goods** (steps 5 to 8). One product first, then all 407; photos, prices, plan.

**Round 3: the stock** (steps 9 to 11). One fixture first, then the whole floor. Check: units and places read back equal the plan.

**Round 4: opening day** (steps 12 and 13). Sales first. Walking people only when the edge is settled.

**Go needed from Bob** before each round. Rounds 1 and 2 show on the live demo account at once. From its first stock, the site's type is locked.

## What the Twin needs to run Yongsan

Yongsan lives in a store folder of its own, `reference/data/yongsan`, so the ten stores' files stay as they are. Nothing below is merged to main or installed on the box.

| | State, 3 January | Where |
|---|---|---|
| Tag numbers | Done. Opening stock from 250,000,000,000; deliveries from 230,000,000,000. No overlap with any store | `build_opening_stock.py` |
| Sales | **Running from the iMac**, hourly, first day Sunday 3 January: 102 receipts, 224 units, ₩8.1M planned, 10:30 to 20:30 | branch `feat/yongsan-store` |
| Sales on the box | Written, never run there | `ops/yongsan/INSTALL.md`, same branch |
| Deliveries and put-away | Dry run works; live is refused unless told otherwise | branch `feat/yongsan-delivery` |
| Weekly plan | Keeps the designed January plan. The 15 and 22 February changeover still has to be sent | `send_plan.py` |
| Walking people | Not started. No edge for Yongsan, and its whole 18.75 m front is open | |
| Seasonal sales | Not solved: sales follow a department's season, not a product's | |

**To look at before deliveries go live:** the first one fills an empty back room: 2,360 units into 11 m², over 300 a rack. A normal day is about 160. The put-away sends one batch per product, 1,906 that first day, which takes nearly all of the store's quiet hours.

## Staff

Our proposal for a 225 m² store: 8 people. One store manager, one assistant manager, four sales associates, one cashier, one for stock. (Busan, at 420 m², has 16.)

The app adds people by email invitation, one at a time. The other stores' staff have made-up addresses and were loaded into the database, so none ever accepted an invitation. Yongsan's eight are in `staff-yongsan.csv` (built by `build_staff.py`): same columns, roles and name pool as the chain's staff list, reporting to the South Korea regional director.

**Their addresses end in `@m8trx.test`, not `@decathlon-demo.com`.** The demo login note in the shared docs says invitations must never go to `@decathlon-demo.com`: dev would try to send a real email, and that domain is not registered to anyone (checked 2027-01-02). Mail to `@m8trx.test` is caught in the Dev Inbox, which only a platform admin can open. The Decathlon tenant admin gets a 403 there.

Manager and assistant get the Site Manager role, the other six Floor Associate, as in the other stores. To accept, each person opens the link and sets a password; Bob does that part.

## Timing

The January floor is planned to run until 15 February. If rounds 1 to 3 are done by the end of January, Yongsan opens in winter and we see one real changeover. If not, open straight on the 1 March plan.

## Open choices

1. **Which account?** Decided by Bob, 2027-01-02: the Decathlon demo account, as one more site.
2. **Where is the back room's door?** Drawn at X 17,250 to 18,150, between the checkout and the accessories wall; our assumption, Bob to confirm. The back room (X 13,250 to 18,750, Y 10,000 to 12,000) sits behind the checkout. Needed for TWIN-REQ-009 and for staff walking in and out.
3. **The edge:** which box hears Yongsan's people. Waits on core's answer about Busan showing each person twice.
