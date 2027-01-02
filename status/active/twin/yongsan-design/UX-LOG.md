# Yongsan onboarding: UX log

One new store, set up through the web app by a tenant admin (Bob's sign-in, Claude at the keyboard) in the Decathlon demo account on dev.m8trx.com. Every snag is written down as met. **High** = wrong or lost data, or a step that cannot be done. **Medium** = slow or confusing. **Low** = polish.

**Sent to core 2027-01-02:** TWIN-REQ-009 (number 21 and 31), TWIN-REQ-010 (11 and 20), TWIN-REQ-011 (24 to 28), TWIN-REQ-012 (34). The rest wait for the end of the run.

## Progress

| Step | When (KST) | Result |
|---|---|---|
| Create the site | 2027-01-02 17:12 | Done. Decathlon Yongsan, id `4283d78d-b32a-43de-892b-710268da1446`. Name, address, city, postcode, pin and time zone read back right. |
| Two spaces | 2027-01-02 | Done, both on floor 5. Sales Floor 214 m² (`6bf34027-dd46-43b0-b50c-11d5d63ffddd`), Back Room 11 m² (`f685a78d-56d4-4084-9398-e154cdcea890`). |
| Real shape of both | 2027-01-02 | Done. Sales floor 18,750 x 12,000 mm with the back room's corner cut out; back room 5,500 x 2,000 mm. Saved, reloaded, areas read back 214 and 11 m². |
| Running shoes section | 2027-01-02, 18:02 to 18:06 | Done: 13 fixtures and the region. Saved, reloaded, every corner compared: all 13 match the design to the mm. The region's right edge is at 15,400, not 15,450, because corners snap to 100 mm. No fixture kinds or heights set yet. |
| The other 80 and 5 areas | 2027-01-02, 18:08 to 18:20 | Done. The floor now has all 93 (91 fixtures, 2 fitting rooms as Try-On Zones), 5 regions and a checkout area. Reloaded: all 93 names and positions are identical to our design. Two region edges are 50 mm short, like Running shoes (Running clothing 10,200, Accessories 18,700). No kinds, heights, entrance line or back room fixtures yet. |
| Fixture kinds | 2027-01-02, until 18:52 | Done. 14 kinds added to Decathlon's fixture library and set on 86 fixtures; 40 racks turned to face their shoppers. Reloaded: all kinds as planned, all 93 positions unchanged. Without a kind: the two counters (number 47) and three things that hold no stock (platform, seat, mountain panel). Shelf heights, and the 1,600 / 2,000 / 1,500 mm fixture heights, are our assumptions. |
| Entrance line | 2027-01-02, about 19:38 | Done. "Main entrance", an event line across the whole open front: X 0 to 18,750, 300 mm inside, trigger Cross, both directions. Reloaded: exact, and all 93 positions and 86 kinds unchanged. Not tested with people. |
| Door areas | 2027-01-02, evening | Done. "Front entrance" across the whole front, 500 mm deep; "Staff door to back room", 900 mm wide at X 17,250, Y 9,700. In 3D the front is now open. **The back room door's place is our assumption.** |
| Back room | 2027-01-02, evening | Done. Seven steel shelving units (1,219 x 457 mm, BR-01 to BR-07), three on the door wall and four on the back wall, all facing in, and "Door to sales floor" at X 4,000, lined up with the other side. Saved, reloaded, all exact. Our layout, not the real store's. |
| One new product | 2027-01-02 20:16 | Kiprun Warm+ Running Beanie, by CSV on Append: 1 inserted, 0 deleted, catalog from 2,587 to 2,588. Name, barcode, category, color and photo right. **Base price and currency wrong** (number 59). Won price 11,900 set by hand and read back right. |
| The other 406 products | | Ready (`catalog-import-rest.csv`), waiting for Bob: number 59 |
| January shelf plan | 2027-01-02, 22:21 | **Done, through Connect** (`send_plan.py`), one fixture first, then all. 2,047 lines, 86 fixtures, 6,937 units. Read back: every line has its fixture and product, and fixture, product, position and quantity equal the file on 2,047 of 2,047. **Scheduled, not in force:** 11 January to 15 February, Seoul midnight. Shelf and facings were sent but cannot be checked before it starts (68, 69) |
| Opening stock | 2027-01-02, 22:33 to 23:29 | **Done, through Connect** (`build_opening_stock.py`, `load_stock.py`), one fixture first, then the rest in six groups. 6,937 units received into the back room and moved to 86 fixtures: 6,937 moved, 0 refused, 0 wrong product. The Stock page says 6,937 on the sales floor, 0 in the back room, ₩517.92M. The plan's start was then moved from 11 January to 3 January |
| Plan in force | 2027-01-03, 00:05 | **Done. The store scores 100%:** 1,984 of 1,984 lines, 6,937 units planned and 6,937 there. Shelf 1 is the top, as in our plan (the rail at 1,450 mm), and sizes, quantities and facings came through. Sent once more at 00:06 with one line per product per fixture, see 73 |
| Price fix, one product | 2027-01-02, 21:51 | **Works, through Connect.** One `product_catalog` delivery for the beanie with `unit_price` and `currency` EUR, on the existing key `twin-po-sim-2`. Dollars became euros, €10.87 shows, still one product (2,588 in all), and the ₩11,900 Korea price, photo, color and Korean name are unchanged. Script: now `send_prices.py` |
| The other 406 products | 2027-01-02, 21:58 to 22:03 | **Done.** Imported on Append: 406 inserted, 0 deleted, 2,994 in the catalog. Then through Connect (`send_prices.py`): 407 euro prices and 407 Korea prices. Connect's results list says all 814 were applied; five products from ₩4,900 to ₩89,900 and the beanie were opened and match. Euro prices are our estimates |
| Staff | 2027-01-02, evening | **Invited, not joined.** All eight in `staff-yongsan.csv`, one at a time through the web app: two Site Managers, six Floor Associates, Yongsan only (checked on the form before each send). All show Pending, expiring 16 January. Next: a platform admin opens the links in the Dev Inbox and sets the passwords |

Address and hours come from Decathlon Korea's store page: 55 Hangang-daero 23-gil, I'Park Mall Fashion Park, 5th floor; Sunday to Thursday 10:30 to 20:30, Friday and Saturday 10:30 to 21:00.

## What worked well

- The Korean street address was found as typed, and the pin landed on the mall.
- State, country and postcode filled themselves in.
- The store got its price zone (KR, won) by itself.
- The whole form fits on one screen.
- A copied fixture keeps its kind and direction. So: set the kind first, then copy. That would have saved most of our 86 steps.
- The doors look right on the map: sliding at the front, a swing door for the back room.
- The product photo came in with the CSV, from its web address.
- A store price in won works next to another base currency, with a price history.
- The 3D view is very good: real shelves, rails and hooks, with the fixtures' names. It is where we caught the racks facing the wrong way.
- A kind can hold bays, shelves, rails and hook rows, with a live 3D picture while you edit.

## Snags and improvements

| # | Where | What happened | Level | Suggestion |
|---|---|---|---|---|
| 1 | New Site | Opening hours are asked for and then lost. We typed 10:30 to 20:30; the form does not send them (read in the page's code), and the site's page shows no hours anywhere. | High | Save them, and show them on the site's page. |
| 2 | New Site | One opening and one closing time for the whole week. Yongsan closes later on Friday and Saturday. No holidays either. | Medium | Hours per day, plus closed days. |
| 3 | New Site | **Fixed the same day:** the app was updated while we worked; the form now has the choice and Yongsan shows Store. Before: no choice of store, office or warehouse. "Site type" offers only Managed and External / Ghost, which a store manager would not understand. | High | Core has built this (services 759, web 415, not merged). Explain or hide Managed / External. |
| 4 | New Site | City stayed blank for a Seoul address; Seoul went into State / Province only. | Medium | Copy it to City where the city is the province (Seoul, Busan). |
| 5 | New Site | Typing the store's name in Address gives no suggestions and no message. Only a street address works. | Medium | Search by place name too, or say "no match, type the street address". |
| 6 | New Site | The address was typed in Korean and saved in English. | Low | Keep both, or follow the site's language. |
| 7 | New Site | Nowhere to enter the floor or unit in a mall ("5F"), a phone number or a store code. | Medium | A second address line and a store code. The code is what other systems call the store. |
| 8 | New Site | Create took more than 3 seconds with only a small spinner. | Low | Say "Creating the site". The button is locked meanwhile, which is right. |
| 9 | After creating | You stay on the list. Nothing says what to do next: spaces, floor, products, staff. | High | Open the new site with a short setup checklist. |
| 10 | Site page | It says ACTIVE with no space, no staff and no stock. | Medium | A "Setting up" state until it is ready. |
| 11 | Top bar | Opening a site or a space adds it to what was already chosen. After Busan we had "2 sites" and "3 spaces" while editing one space of Yongsan. | **High** | See "The top bar" below. |
| 12 | Menu | Sites are under both "Sites" and "Manage, Site setup". Opening one from Site setup moved us to the other, and the Manage menu closed. | Medium | One place for sites. |
| 13 | Site list | The time zone is cut off and Status, Spaces and Created are off the right side, with no sign of more columns. | Low | Shorten the address, keep status in view. |
| 14 | Site page | Name and time zone can be edited on both Overview and Settings. | Low | One place. |
| 15 | Site page, Activity | One creation shows as three entries: "Site added" twice and "Site updated". | Low | Show one. |
| 16 | Site page, Settings | "Editing arrives in a later slice, set through the platform API for now. Nothing here saves." A customer should not read this. | Medium | Hide it until it works. |
| 17 | Add Space | Asks for name, floor and size only. Nothing marks a back room, which is where deliveries go. | High | A choice of Sales floor or Back room. |
| 18 | Add User | The button says Add User, the form says Invite User. It takes one person at a time by email, and there is no way here to add someone who already works at another site. | Medium | Pick existing people, and invite several at once. |
| 19 | Add User | The form does not say which site the person will join. | Low | "Invite to Decathlon Yongsan". |

| 20 | Space Management | The heading says only "Sales Floor". Busan and Yongsan were both ticked and both have a Sales Floor, so nothing in the editor itself says whose floor is being changed. | High | "Decathlon Yongsan, Sales Floor", always. |
| 21 | Space Management | **No blueprint upload.** The viewer is still in the page (show, hide, move, fade, save position), but nothing lets you add the picture. Bob remembers it being there. | High | Bring it back first. See "The blueprint" below. |
| 22 | Space Management | The fixture template button says "Templates (not built yet)". | High | Place a fixture from a template. |
| 23 | New space | The size becomes a square: 214 m² came out as 14,628 x 14,628 mm. No real store is square, so every border is drawn again. | Medium | Ask for width and depth, or start from the blueprint. |
| 24 | Polygon tool | **Finishing with Enter loses the whole drawing.** The same corners finished with a double click were kept. In the page's code, Enter appears to use an out-of-date save step. | High | Fix. |
| 25 | Polygon tool | No hint how to finish. Clicking the first corner again, which most drawing tools accept, does not close the shape. | Medium | Close on the first corner, and show a one-line hint. |
| 26 | Polygon tool | Two quick clicks at different places count as a double click and can end the drawing early (likely cause of our first failed try). | Low | Only count clicks at the same place. |
| 27 | Polygon tool | Corners snap to 100 mm. Ours fall on 50s (18,750 and 13,250), so we drew it narrower and stretched it. A customer would not find that. | Medium | Type each corner's X and Y, or choose the snap step. |
| 28 | New shape | A shape not yet saved shows a red "Could not load. No fixture matches that id in your tenant." | Medium | Show nothing until it is saved. |
| 29 | Side panel | Going from Zones to Properties took a second click three times. | Low | Check; it may be the click that also selects the row. |
| 30 | Border | Its name follows the tool ("Polygon") until it is saved. | Low | Name it Boundary at once. |
| 31 | All floor pages | **No page shows a site's spaces together on one map.** Bob remembers one. Today each space is its own island: nothing says the Back Room is the corner cut out of the Sales Floor. | High | See "One map for the whole floor" below. |
| 32 | Properties | Changing a drawn rectangle's size moves it: X went from 7,000 to 7,025. It grows from the center while X and Y show the top left corner. Borders and polygons keep their corner. | Medium | Keep the corner that is shown. |
| 33 | Change counter | It counts every letter of a name: naming one region made 14 changes. It stops at 100, so it says nothing true about 13 fixtures. | Medium | Count fixtures changed, and undo a whole name at once. |
| 34 | Save | **Very slow** (Bob saw it too). Fixtures go one at a time: 80 took 57 seconds, about 0.7 s each, with only "Saving…" on screen. Not the network. Later the same evening: 86 kinds took 117 s (1.4 s each), 40 turns took 40 s. | High | One save for everything, all or nothing, with progress. |
| 35 | Map | Fixtures are dark gray on dark gray, and names show only on hover. Hard to see what is where. | Medium | More contrast, and names on the map when there is room. |
| 36 | New fixture | **The front side is hidden.** A new fixture always faces down or left on the map, and the 2D map does not show it. Ours came out with 40 racks facing the wrong way: wall shelves open to the wall, and both halves of a gondola facing the same side. We only saw it in 3D. Typing 180 in "Shape (°)" turns one around. | High | Draw the front edge on the map, add a "turn around" button, and face wall units away from the wall. |
| 37 | New region | Drawn as a fixture first, so it covers everything under it until its type is changed. | Low | Pick the type before drawing. |
| 38 | Several selected | W and D change meaning. One turned gondola shows W 1,000, D 470; five of them show W 470, D 1,000. | Medium | Keep W as the long side. |
| 39 | Copies | Every copy is named "SRW-01 (copy)" and has to be renamed by hand, 65 times here. | Medium | Number them: SRW-02, SRW-03. Or rename a selection with a pattern. |
| 40 | Fitting room | One room draws as two booths with a line between them. | Low | One room, one booth. |
| 41 | New template | After Start, the form opens at the top of a long page, off the screen. It looks as if nothing happened. | High | Scroll to it, or open it in a window. |
| 42 | New template | It starts with every level written out (40 for a gondola). Changing bays or shelves per bay then does nothing until all 40 are removed one by one. | High | Settings redraw the levels, or one "Clear levels" button. |
| 43 | Fixture templates | No way to copy a kind and change it. We made 14, most of them nearly alike. | Medium | A Duplicate button. |
| 44 | Several selected | **Kind cannot be set for a selection.** 86 fixtures, one at a time. | High | Kind in the panel for several. This alone turns 86 steps into 13. |
| 45 | Kind list | Typing to find a kind is caught by the map's one-letter shortcuts (C, G, M, P) while the list has the focus. We renamed a kind to get around it. | Medium | No map shortcuts while a list or field has the focus. |
| 46 | Height | A fixture shows "1500, default" though its kind is 1,600 or 2,000 mm. Things without a kind are drawn 1,500 mm high, so the low display platform hides the shoes and mannequin standing on it. | Medium | Take the height from the kind. |
| 47 | Kind list | Our counter is in the library but missing from the list. By the page's code a counter is only offered for a shape of type Checkout. Nothing says so. | Medium | Show it grayed out with the reason. |
| 48 | Kind names | "Wall bay" is an electronics demo wall; ordinary wall shelving is "wall unit". | Low | Rename, or show a picture in the list. |
| 49 | 3D to 2D | Coming back from 3D, the map sits in another place at another scale. A click then hits a different fixture. | Medium | Keep the map where it was. |
| 50 | 3D, mannequin | One drawn as an oval shows as a barrel, even with the mannequin kind. | Low | Draw the kind, whatever the outline. |
| 51 | 3D, Door view | It looks in from the back wall, without saying why. Drawing the entrance line did not change that. | Low | "No entrance yet", with what to draw. |
| 52 | Entrance | **It takes two shapes and nothing says so.** An event line has a crossing trigger; by the page's code, a doorway in the walls comes from a separate "Entry Exit" area. With only the line, 3D Walls closes the whole open front. | Medium | One "Entrance" tool that makes both. |
| 53 | Event line | The trigger offers Cross, Entry, Exit and Bidirectional with no explanation. Cross and Bidirectional sound the same. | Medium | One line of help for each, and an arrow on the map showing which way is in. |
| 54 | Sign-in | We were signed out within about 40 minutes of the last save. The floor opened, then jumped to the sign-in page with no reason given. We had no unsaved edits; someone who had might lose them (not tested). | Medium | Warn first, say "You were signed out", and come back to the same page. |
| 55 | Doors | **The app cannot tell the main entrance from a staff door.** Since we drew the back room door, 3D Overview looks in from the side instead of the front. Renaming the door did not help. | Medium | A "main entrance" mark. |
| 56 | Doors | One doorway has to be drawn twice, once in each space, and nothing links or lines up the two. | Medium | Draw it once. Part of the joined map (TWIN-REQ-009). |
| 57 | Fixture library | "Add" on a ready-made kind adds nothing. It opens a second form far down the page, out of sight. We left thinking it was added. | Medium | Add at once, or open the form in view. |
| 58 | Sign-in | Each browser tab needs its own sign-in. | Medium | One sign-in for all tabs. |
| 59 | Catalog import | **It ignores our price and currency.** The file said 10.99 EUR (columns `price_local`, `currency`); the product was saved as USD with no price, and nothing was reported. The product's Edit form cannot change the currency either. | High | Read the currency from the file, or say which columns were ignored. |
| 60 | Catalog import | No sample file and no list of columns. "Raw, curated, site-list and chain formats are auto-detected" means nothing to a store manager. We only knew a working shape from our own files. | High | A sample file to download, and a column-matching step. |
| 61 | Catalog import | It goes back to Replace every time the page opens, with a warning that it will delete ALL products. Core's own reference says it no longer deletes, but marks the missing ones discontinued. | High | Start on Append, and make the warning true. |
| 62 | Won price | Shown as 11900.00 while typing; won has no decimals. | Low | Follow the currency. |
| 63 | Add User | The Profile list has 23 entries, including Developer, Field Installer and nine that cannot be picked here. It offers both "Staff" and "Floor Associate" and does not say how they differ. | Medium | Show only what can be picked for a store, each with one line of explanation. |
| 64 | Invitations | The list shows only email, status and dates. After sending, nothing shows the person's name, role or site, so a wrong role or store cannot be spotted. | High | Show name, role and site, and allow correcting them. |
| 65 | People | Yongsan says "21 people at this site" before anyone has joined: these are company-wide people. The eight we invited are not listed or mentioned. | High | Count the store's own team first, company-wide people apart, and show who is invited. |
| 66 | Product page | After a price arrives through Connect, the price itself changes at once but Price history follows later (under ten minutes), so for a while the two disagree. First logged as "history never shows it", which was wrong. | Low | Update both together, or say "updating". |
| 67 | Connect | A batch of prices is answered "accepted" long before it is applied: the last of 407 took about a minute. Nothing in the web app says the batch is finished. | Medium | Show a batch as "273 of 407 applied" on the integration. |
| 68 | Planogram | **A plan that starts later cannot be looked at.** The page says "No plan in force here" and "91 fixtures with no plan". The plan is only named under Ledger, History, and opening it says "there is no moment to read its lines at". A manager cannot check next week's plan or prepare for it. | High | Show coming plans beside the current one, and open them on the floor and on the shelf. |
| 69 | Connect | The plan read-back (`/compliance/state`) leaves out the shelf and the facings we sent, so an outside system cannot confirm them. | Medium | Return `display_level` and `facing_count` on each line. |
| 70 | Site compliance | With a plan scheduled, it says "Publish a plan to this site", as if there were none. | Medium | "Yongsan January plan starts 11 January". |
| 71 | Stock | A store filled an hour ago is red all over: "72 h+ or never" on all 98 fixtures, because nobody has counted. A new manager sees a problem where there is none. | Medium | Gray for "never counted", apart from "counted long ago". |
| 72 | Connect | A shelf plan sent again with a new date answers at once, but the old date still shows for about 15 seconds. We took the old answer for a failure. | Low | A version or "updated at" on the plan read-back. |
| 73 | Planogram | **A product on two shelves of one fixture loses the second.** Connect accepted 2,047 lines; the page showed 1,984 and 6,580 units instead of 6,937. In the compliance score both lines stay, each judged against everything on the fixture, so a half-empty shelf passes. 63 products here. We joined them into one line. | High | Keep both lines and judge the fixture's total, or refuse the second with a reason. |
| 74 | Planogram | "201 over capacity" in the corner, with no list of which ones and no reason. We could not tell whether our plan or the fixture kind is wrong. | Medium | Make it a button that shows the places. |

Numbers 17 to 19 come from opening the forms and closing them; nothing was sent.

## How much work is a floor by hand?

With Claude at the keyboard, knowing every position beforehand:

| | Fixtures | Time |
|---|---|---|
| Running shoes, mostly one at a time | 13 | 2 min 18 s |
| The rest, whole runs copied | 80 | 5 min 56 s |
| Saving the 80 | | 57 s |
| Setting 86 kinds | 86 | about 2 min 30 s |
| Saving the kinds | 86 | 1 min 57 s |
| Turning 40 racks and saving | 40 | about 2 min |

Making the 14 kinds came before that and is not in the table.

**A person, our estimate (not timed),** knowing the shortcuts and with every position on paper:

| | Time |
|---|---|
| Draw and name 93 fixtures and 6 areas | 45 to 60 min |
| Make 14 kinds | about 30 min |
| Set 86 kinds, turn 40 racks | about 15 min |
| Waiting for saves | about 4 min |
| **Total** | **about 1.5 to 2 hours** |

Someone doing it for the first time, without the shortcuts, would more likely need three hours or more. Measuring the store comes on top. With kinds for a selection, a duplicate button and templates placed in rows, we think the same floor could take about half an hour.

Most customers will not have positions in millimetres, only a drawing or a tape measure, so the blueprint still matters more than faster typing.

**What helped, and it is good:** select a run, copy it, paste it, type one X or Y for the whole run, and nudge with the arrow keys (100 mm; with Shift 1,000; with Alt 10). 20 gondolas were placed in under a minute, exact to the mm. **Nobody would find it:** there is no button, menu or hint for any of it. Show the shortcuts.

**What took the time:** naming each copy, and setting kinds one by one.

## Inviting a team

Bob, watching the eight invitations go out: "way too clunky and slow". He is right, and a real store has more people than this.

**What it took, per person:** open the form, type the email, type the name, find the role among 23, find the store among 15, send. Six steps, and the form starts empty every time. For eight people that is 48 steps, although seven of the eight answers to "which store" and "which role" were the same as the one before. Yongsan was already chosen in the top bar and still had to be ticked each time.

**What we recommend, in order**
1. **Invite a whole team on one screen.** Paste or type a list of emails (with names if you have them), one row per person. Choose the store and role once for all, change a single row where it differs, then one "Send 8 invitations". A bad or already used address is marked on its row and does not stop the others.
2. **Know the store.** Opened from a store, or with one store chosen in the bar, the form says "Invite to Decathlon Yongsan" and that store is already ticked.
3. **Show only the roles a store uses,** each with one line on what it can do: Site Manager and Floor Associate first, the rest under "More roles". Roles that cannot be picked here are not listed.
4. **Keep the form open after sending,** with store and role kept, for adding one more.
5. **Add someone who already works for the company** by searching their name: no email, no new account, just one more store.
6. **Load a staff file** (name, email, role, store), with a sample to download. Chains have this list already. It uses the same check screen as number 1.
7. **A link or QR code for the store,** for floor staff without a work email. They scan it, give their name and wait for the manager's OK. It expires and can be switched off.
8. **See and fix what was sent.** The list shows name, role, store and who invited them. Role and store can be corrected before the person accepts, and several can be sent again at once.

Numbers 1 to 3 turn 48 steps into about 11: open, paste the list, choose the store and role once, set the two managers' role, send. Number 7 needs a decision from core on security before it is built.

## The top bar

Bob's rule: the bar drives what you see. Today it only half does.

**What we saw**
- Changing the bar moves the editor. That part works.
- Moving around the app does not move the bar; it adds to it. Choices pile up and never clear.
- With "2 sites" and "3 spaces" the editor shows one space and does not say which store it belongs to.
- With one site chosen, the bar says "All 2 spaces" while the editor shows only the Back Room.
- In the list, the box ticks or unticks, but the name means "only this one". Clicking Busan's ticked name, to untick it, dropped Yongsan and put us on Busan's live floor. The word "only" shows faintly, and only on hover.

**Why it matters:** a manager can change the wrong store's floor and not know it.

**What we recommend**
1. **One truth.** The bar, the heading and the page always name the same site and space. If they differ, it is a bug.
2. **Opening replaces, never adds.** Opening Yongsan sets the bar to Yongsan. Only ticking in the bar itself adds.
3. **The page decides how many.** Pages that change one thing (Space Management, a site's page, Planogram drafts) take one site and one space, and the list becomes pick-one. Pages that compare (Sales, Traffic, Stock) take many.
4. **Come back to what you had.** Leaving an editing page gives back the earlier choice of several sites.
5. **Say names, not counts.** "Yongsan, Busan" rather than "2 sites"; a count only from three up.
6. **The whole row does one thing.** Click anywhere on it to tick or untick. "Only" is its own visible button.
7. **Ask before switching with unsaved edits.** Not tested here; worth checking.

Numbers 2, 3 and 1 fix most of it.

## The blueprint

Yongsan is a small store and still needs 93 fixtures and 6 regions. A large store would need many hundreds. Drawn one by one, that is not workable.

**What we recommend, in order**
1. **Upload a floor plan** (picture or PDF) for a space, right when the space is made.
2. **Set the scale** by clicking two points and typing the real distance between them. The border can then be traced, and the size follows.
3. **Draw on top of it.** The fade, lock and hide controls already exist.
4. **Place from templates, in rows:** pick "gondola, 1,000 mm", say "10 in a row, 1,200 mm aisle", and get them named in order.
5. **Load a fixture list** from a file (name, type, X, Y, width, depth). Chains already have this in their store planning tools.
6. **Later: read the plan.** M8 proposes the walls and fixtures from the picture, and a person confirms them.

Numbers 1 to 3 make it usable. Number 4 or 5 is what makes a large store possible.

## One map for the whole floor

Checked 2027-01-02 in the app's files and on five pages, with both Yongsan spaces ticked.

| Page | What it shows |
|---|---|
| Stock | Both spaces, as two separate maps one above the other, each at its own scale |
| Live floor | Sales Floor only, while the bar says "All 2 spaces" |
| Analytics, Floor | Sales Floor only, same |
| Planogram | One space ("No fixtures in this space") |
| Space Management | One space |

**Is the old view still in the code?** No trace of it in the files the app serves today: nothing places one space beside another. Whether an older version had it, only core can tell from the web project's history. Our own notes say the data was designed for it (each space holds its position on the site's floor, and one space is the origin) but call that part "pending" and left empty.

**One useful leftover:** the blueprint is stored per site and floor, not per space. So one picture of floor 5 was meant to sit under every space on it. That is the natural base for a joined map.

**What we recommend**
1. **A floor view:** every space of one floor on one map, in its real place. Open Space Management there, then click a space to edit it, with the others faded behind.
2. **Place a space** by dragging it against its neighbor or typing its X and Y. For Yongsan, the Back Room goes at X 13,250, Y 10,000.
3. **Use the blueprint to place them,** since it covers the whole floor.
4. **Use the same view on Live floor, Stock and Analytics** whenever more than one space is ticked. Until then, a page that shows one space must not say "All 2 spaces".
5. **Doorways between spaces** (Bob: not a later extra, but the reason for the map). People go back and forth, AR positioning (ARLS) has to carry a phone through the door, and stock moves from back room to floor. Each should stay one person, one phone, one unit across it.
