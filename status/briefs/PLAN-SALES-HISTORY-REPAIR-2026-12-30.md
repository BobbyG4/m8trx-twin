# Plan: repair the Decathlon sales history

Written 2026-12-30 by the Twin lane (iMac) for Bob. **Only the 3-receipt trial below has been sent. Every other step waits for Bob's word.**

## What is wrong

When a site ran out of the item a customer wanted, the Twin sold something else, often a bike worth thousands of dollars.
The cause was fixed on 17 December. The old sales are still on file.

| Site | 21 Nov to 17 Dec: units | Sent | Wanted | Earlier burst (2026) | Units | Sent | Void the burst by |
|---|---|---|---|---|---|---|---|
| Lille | 1,470 | $2,914,590 | $39,469 | 22 Oct | 142 | $267,729 | 20 Jan |
| Lyon | 991 | $1,364,918 | $45,323 | 23-24 Oct | 390 | $326,527 | 21 Jan |
| Seoul | 1,158 | $1,441,538 | $54,494 | 24 Oct | 185 | $290,131 | 22 Jan |
| San Francisco | 0 | 0 | 0 | 31 Oct-1 Nov | 410 | $345,190 | 29 Jan |
| Bordeaux | 491 | $1,315,108 | $15,478 | 1-2 Nov | 331 | $205,195 | 30 Jan |
| Busan | 2,241 | $362,075 | $56,122 | 2-3 Nov | 87 | $164,197 | 31 Jan |
| Denver | 0 | 0 | 0 | 6-7 Nov | 407 | $350,309 | 4 Feb |
| Marseille | 959 | $868,850 | $27,759 | 8-9 Nov | 219 | $139,694 | 6 Feb |
| New York | 0 | 0 | 0 | 9-10 Nov | 56 | $322,874 | 7 Feb |
| Paris | 0 | 0 | 0 | 13-14 Nov | 54 | $323,446 | 11 Feb |
| **Total** | **7,310** | **$8.27M** | **$0.24M** | | **2,281** | **$2.74M** | |

- The platform accepts a void up to 90 days after the sale. The 21 Nov to 17 Dec sales start to pass that limit on 19 February.
- By money it is mostly expensive bikes. Busan is running shoes. Marseille also has road cycling shoes.
- Only sales outside the price band are listed. A substitute at a similar price is normal and stays.
- Smaller bad sales on other days in October and early November are not in the table and would stay.

## The trial (30 Dec, 22:07 KST, Bordeaux)

3 receipts, 5 bikes. All 5 were accepted and came back in stock within about 6 seconds. On the receipt that also held
two normal goods, those two stayed sold. Not checked: the daily sales totals, which change only after the rollup re-run.

## What a void leaves behind

A void puts the goods back on the floor. In all six sites every unit sold from 21 November was an extra delivery that came
only because the site kept re-ordering. So a full void brings back 7,310 units the sites do not need (491 at Bordeaux).
Those units should go back to a distribution centre (DC). The platform has a "return to DC" order for that, but this tenant
has no DC site to send to. The Twin has not tried that order yet.

## Steps

1. A DC site (type: warehouse) is added to the tenant. Bob agreed on 2026-12-31. The product has no way to create one yet: TWIN-REQ-008.
2. Finish Bordeaux: void the other 397 receipts (486 units), then return all 491 units to the DC.
3. Bob re-runs the sales rollup for Bordeaux, 21 Nov to 17 Dec, with his own login.
4. Check Bordeaux: daily sales, stock per fixture, compliance score, restock tasks. Stop here and show Bob.
5. On Bob's word, the October and November bursts, in the order of the last column.
6. On Bob's word, the other five sites, 21 Nov to 17 Dec, one site at a time, with the same check after each.

Sending takes about 2 seconds a unit: about 16 minutes for the rest of Bordeaux, about 5 and a half hours for everything.
It is kept under 200 units a minute and sent away from the hourly runs and any open count at the office.

## What to expect after

- The repaired days will look a little low. Bordeaux goes from about $53,000 a day to about $4,300; since the fix it sells
  about $6,700. The sales customers wanted were lost because the item was out, and we do not invent them.
- A void cannot be undone. The bike would have to be sold again.
- The Twin's own record needs no change once the units have gone to the DC. Until then the Twin counts them as sold while
  the platform holds them in stock.

## Before step 2 the Twin needs

A proper void sender and return sender: they print what they would send by default, need two switches to send, keep a record
so a stopped run carries on where it was, and have tests. The trial used a one-off script.
