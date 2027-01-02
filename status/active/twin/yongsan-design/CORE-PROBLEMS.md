# Core problems found bringing Yongsan online

The short list, worst first, for core. Every detail and the smaller ones are in `UX-LOG.md` (numbers in brackets). **Started 2027-01-02; kept up to date as the run goes on.**

"Around it" is what we did instead. Nobody at M8TRX fixed anything for us, and nothing was written to the database.

## A. A customer could lose work or end up with wrong data

| | Problem | What it did to us | Around it | With core? |
|---|---|---|---|---|
| A1 | **The catalog import drops price and currency without saying so** (59) | 407 products saved as US dollars with no price. The web app cannot change a product's currency | Sent both again through Connect: 814 deliveries | Not yet |
| A2 | **The import opens on Replace, warning it deletes ALL products** (61) | One careless click away from the whole account's catalog, every store's | Chose Append each time and checked | Not yet |
| A3 | **You cannot tell whose floor you are editing** (11, 20) | Opening a site adds it to the top bar instead of replacing; the editor says only "Sales Floor". We landed on Busan's live floor | Checked the address each time | TWIN-REQ-010 |
| A4 | **A drawn polygon is lost when you finish with Enter** (24) | Drew the border again | Double click | TWIN-REQ-011 |
| A5 | **New Site asks for opening hours and then loses them** (1) | Yongsan has no hours anywhere | None | Not yet |
| A6 | **A new fixture faces the wrong way and the map does not show it** (36) | 40 racks faced the wall; seen only in 3D | Turned each by hand | Not yet |
| A7 | **A plan line is dropped without a word** when a product is on two shelves of one fixture, and the compliance score then hides shortages there (73) | 63 lines and 357 units gone from the plan; still scored 100% | Joined the two lines before sending | Not yet |

## B. Something a store needs is missing

| | Problem | What it did to us | Around it | With core? |
|---|---|---|---|---|
| B1 | **No blueprint upload and no one map of the floor** (21, 31, 56) | Every fixture placed by typing; back room and sales floor are two islands, and their door is drawn twice | Measured plan on paper | TWIN-REQ-009 |
| B2 | **No way to load or repeat a layout** (22, 39, 43, 44) | 93 fixtures named one by one, 86 kinds set one by one. 1.5 to 2 hours for a person, our estimate, for 225 m² | Copy and paste, which no button or hint shows | Not yet |
| B3 | **A plan that starts later cannot be seen** (68, 70) | 2,047 lines sent; the app says "No plan in force here" | Read back through Connect | Not yet |
| B4 | **Nothing marks a back room** (17) | Deliveries have no place the app knows as such | We name it in every delivery | Not yet |
| B5 | **Inviting a team is one person at a time** (18, 63, 64, 65) | 48 steps for eight people; afterwards their role and store cannot be seen | None | Not yet |
| B6 | **No setup path** (9, 10) | After New Site nothing says what comes next, and the empty store reads ACTIVE | Our own plan | Not yet |

## C. Too slow for a real store

| | Problem | Measured | With core? |
|---|---|---|---|
| C1 | **Saving a floor** (34) | 80 fixtures 57 s, 86 kinds 117 s, one at a time with no progress | TWIN-REQ-012 |
| C2 | **Receiving opening stock** | About 190 units a minute with three requests at once. Receiving and placing 6,937 units took 56 minutes, for a 225 m² store; a large store has ten times that | Not yet |
| C3 | **Moving stock to fixtures** | Connect asks senders to stay under 200 units a minute, shared by every customer on the server | Not yet |

## D. Connect says less than an outside system needs

| | Problem | With core? |
|---|---|---|
| D1 | "Accepted" comes before the work, and nothing in the web app says when a batch is finished (67) | Not yet |
| D2 | The plan read-back leaves out shelf and facings (69) | Not yet |
| D3 | The unit lookup (`items/details`) gives state and product but not the place, so "is every unit where I put it" cannot be asked directly | Not yet |
| D4 | **Everything drawn in the web app has no code, only a name.** `/spatial/identity` returns `code` null for all 110 shapes at Yongsan, though the reference says a code is "present on every live zone" and to key on it. Deliveries still land because names are matched too, so renaming a fixture in the web app would break every feed that points at it | Not yet |
| D5 | The same call returns `space_type` null for both spaces: an outside system cannot tell the back room from the sales floor except by its name (see B4) | Not yet |
