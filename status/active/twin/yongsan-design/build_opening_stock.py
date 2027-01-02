#!/usr/bin/env python3
"""
Yongsan's opening stock: one tagged unit per unit of the January plan, 6,937 in all. Out: opening-stock.csv (epc, ean, fixture).

Tags are Decathlon SGTIN-96, made by the same function shape as scripts/build_chain.py (filter 1, partition 6).
Serial numbers: 250,000,000,000 upward, one counter. Every range the Twin uses ends below 230,000,000,000
(StoreState.kt: chain data, receiving block, offline snapshot, then deliveries for the ten stores). Note that the formula
there would give an eleventh store's first snapshot 30,000,000,000, which is Denver's delivery range: do not use it.
Yongsan's later deliveries can take 230,000,000,000 to 250,000,000,000, which is what that formula gives for deliveries.
Same input, same tags: running it again changes nothing.
"""
import csv
import glob
import os

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "../../../.."))
BASE = 250_000_000_000


def encode(ean, serial):
    return f"{int(f'{0x30:08b}{1:03b}{6:03b}{int(ean[:6]):020b}{0:04b}{int(ean[6:12]):020b}{serial:038b}', 2):024X}"


def decode(epc):
    b = f"{int(epc, 16):096b}"
    d = f"{int(b[14:34], 2):06d}{int(b[38:58], 2):06d}"
    return d + str(-sum(int(x) * (3 if i % 2 else 1) for i, x in enumerate(d)) % 10), int(b[58:], 2)


def main():
    with open(os.path.join(HERE, "yongsan-plan-january.csv"), encoding="utf-8") as f:
        plan = list(csv.DictReader(f))
    out, serial = [], BASE
    for r in plan:
        for _ in range(int(r["quantity"])):
            epc = encode(r["ean"], serial)
            assert decode(epc) == (r["ean"], serial), r
            out.append((epc, r["ean"], r["fixture"]))
            serial += 1
    assert serial < 1 << 38 and len(out) == len({e for e, _, _ in out}) == 6937
    mine, n = {e for e, _, _ in out}, 0
    for path in glob.glob(os.path.join(ROOT, "reference/data/chain/stores/*/epcs.csv")):
        with open(path, encoding="utf-8") as f:
            for r in csv.DictReader(f):
                n += 1
                assert r["epc"] not in mine, r
                if n % 5000 == 0 and len(r["ean"]) == 13:  # our encoder gives the chain's own tags back
                    assert encode(r["ean"], decode(r["epc"])[1]) == r["epc"], r
    with open(os.path.join(HERE, "opening-stock.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(("epc", "ean", "fixture"))
        w.writerows(out)
    print(f"{len(out)} units, {len({e for _, e, _ in out})} products, {len({x for _, _, x in out})} fixtures, serials {BASE:,} to {serial - 1:,}; no clash with the chain's {n:,} tags")


main()
