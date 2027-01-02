#!/usr/bin/env python3
"""
Yongsan's store model, from the DESIGNED January plan (never a generated one), so the store-day code and the daily delivery can run it.

    python3 scripts/build_yongsan_model.py            # writes
    python3 scripts/build_yongsan_model.py --check    # exit 1 if a committed file differs from what this would write

Run after scripts/build_yongsan_store.py (layout, assortment, tags and keys). Offline, stdlib only, deterministic.
Reads : status/active/twin/yongsan-design/yongsan-plan-january.csv, reference/data/yongsan/, store-operating-model.json,
        store-profiles.json (Denver's area), behavior/dec-us-denver.json; build_store_model.py and build_store_behavior.py (imported).
Writes: reference/data/yongsan/stores/dec-kr-yongsan/{planogram.json, model/{profile,fixtures,planogram}.json, model/{demand,stock-plan}.csv}
        and reference/data/behavior/dec-kr-yongsan.json. Nothing of the ten chain stores.

Choices
- Levels: the design counts from the top (1 = top), as the model does. Kept as designed, with positions, facings and quantities.
- Floor rows of stock-plan.csv are the plan's own rows in the plan's order, exactly (no 92/6/2 % scatter): that is the opening stock, and
  StoreState.initial then mints the tags of opening-stock.csv.
- Back room: one week of demand per product, rounded up to SINGLE units, at least one (profile `case_pack: 1`: cases of 6 of 1,906 products
  do not fit 11 m2). Spread evenly over BR-01..BR-07, in department and fixture order; capacity per rack is the chain's rack kit.
- Demand: the chain's own formula (build_store_model.build_demand), with location_factor 1.0 (an estimate, not decided by anyone).
- `weekly_plan_changes: false`: the designed plan stays, the Twin generates no weekly changes for this store.
- No entry in reference/data/store-profiles.json: that file is the chain builder's and holds the ten. The profile here is the only copy.
"""
import json
import math
import os
import sys
from collections import Counter, defaultdict

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import build_store_behavior as BEH  # noqa: E402
import build_store_model as B  # noqa: E402

SLUG = "dec-kr-yongsan"
ROOT = B.ROOT
DATA = os.path.join(ROOT, "reference/data/yongsan")
STORE = os.path.join(DATA, "stores", SLUG)
PLAN = os.path.join(ROOT, "status/active/twin/yongsan-design/yongsan-plan-january.csv")
AREA_SQM = 214.0
HOURS = {d: "10:30-20:30" for d in B.DAYS}
RACKS = ["BR-%02d" % n for n in range(1, 8)]
SOURCE = "Yongsan: area and hours of the real store (later on Fri/Sat, taken as 20:30); location_factor is an assumption"


def display(level, levels):
    return B.display_of((levels - level + 0.5) / levels)


def build():
    plan = B.read_csv(PLAN)
    assortment = {r["ean"]: r for r in B.read_csv(os.path.join(STORE, "assortment.csv"))}
    layout = json.load(open(os.path.join(STORE, "layout.json"), encoding="utf-8"))
    keys = {r["fixture_code"]: r for r in B.read_csv(os.path.join(DATA, "keys-2026-10-11.csv")) if r["site_slug"] == SLUG}
    zones = {z["code"]: z for s in layout["spaces"] for z in s["zones"]}
    assert set(RACKS) <= set(zones), "the layout lacks a back-room rack"
    tagged = Counter((r["ean"], r["fixture"]) for r in B.read_csv(os.path.join(STORE, "epcs.csv")))
    want = Counter()
    for r in plan:
        want[r["ean"], r["fixture"]] += int(r["quantity"])
    assert want == tagged, "the plan and epcs.csv differ: run scripts/build_yongsan_store.py"

    profile = {"store_id": SLUG, "timezone": "Asia/Seoul", "area_sqm": AREA_SQM, "hours": HOURS, "location_factor": 1.0,
               "delivery_lead_min": B.LEAD_SMALL_MIN, "saturday_lift": 1.0, "provisional": True, "source": SOURCE,
               "weekly_plan_changes": False, "case_pack": 1}
    denver_area = json.load(open(B.PROFILES, encoding="utf-8"))["stores"][B.REFERENCE_STORE]["area_sqm"]
    opm = json.load(open(B.OPMODEL, encoding="utf-8"))
    # new products carry no handle: their name is the style, so they are not all one size run
    rows = [dict(r, handle=r["handle"] or r["name_en"]) for r in assortment.values()]
    styles, share, arith, _ = B.build_demand(SLUG, rows, dict(profile, _denver_area=denver_area), opm)
    # the chain's function adds floats in set order, so the last digits move between runs: cut them off, for identical bytes
    share = {ean: float("%.12g" % v) for ean, v in share.items()}

    # ── the plan, v2 (what stock and delivery read) and v1 (what the shopper model reads) ──
    order = sorted(plan, key=lambda r: (r["fixture"], int(r["level"]), int(r["position"])))
    depth = defaultdict(int)
    for r in plan:
        depth[r["fixture"]] = max(depth[r["fixture"]], int(r["level"]))
    v2, v1, seq = [], [], Counter()
    for r in order:
        fx, level, item = r["fixture"], int(r["level"]), assortment[r["ean"]]
        v2.append({"fixture_code": fx, "zone_id": keys[fx]["zone_id"], "zone_name": keys[fx]["zone_name"], "level": level,
                   "form": B.LEVEL_CLASS[B.lc_of(item)][0], "position_sequence": int(r["position"]), "ean": r["ean"], "sku": item["item_cd"],
                   "facings": int(r["facings"]), "required_qty": int(r["quantity"]), "display_level": display(level, depth[fx]),
                   "department": item["department"], "role": r["role"]})
        seq[fx] += 1
        v1.append({"fixture_code": fx, "ean": r["ean"], "sku": item["item_cd"], "line_item_type": "product_placement",
                   "required_qty": int(r["quantity"]), "facings": int(r["facings"]), "position_sequence": seq[fx], "display_level": level})
    assert len({(l["fixture_code"], l["level"], l["position_sequence"]) for l in v2}) == len(v2)
    head = {"format": B.FORMAT, "directive_ref": "PLN-%s-january" % SLUG, "store_id": SLUG, "site_ref": SLUG}
    counts = {"lines": len(v2), "fixtures": len(depth), "skus": len(assortment), "total_required": sum(l["required_qty"] for l in v2)}

    fixtures = {}
    for fx in sorted(depth):
        levels = []
        for level in range(1, depth[fx] + 1):
            here = [l for l in v2 if l["fixture_code"] == fx and l["level"] == level]
            if not here:
                continue
            goods = Counter()
            for l in here:
                goods[B.lc_of(assortment[l["ean"]])] += l["facings"]
            main = min(goods, key=lambda g: (-goods[g], g))
            levels.append({"level": level, "form": B.LEVEL_CLASS[main][0], "goods": main, "facings": sum(goods.values()),
                           "display_level": display(level, depth[fx])})
        fixtures[fx] = {"zone_id": keys[fx]["zone_id"], "zone_name": keys[fx]["zone_name"], "space": "sales_floor", "zone_type": "fixture",
                        "fixture_category": zones[fx]["fixture_category"], "department": zones[fx].get("department", ""), "levels": levels}

    # ── stock to plan ──
    floor = [[r["ean"], r["fixture"], keys[r["fixture"]]["zone_id"], int(r["quantity"]), "floor"] for r in plan]
    home = {}
    for r in order:
        home.setdefault(r["ean"], r["fixture"])
    want_back = {ean: max(1, math.ceil(share[ean] * arith["units_week"] / 7.0 * B.COVER_DAYS)) for ean in assortment}
    per_metre, per_carton = B.BACKROOM[1], B.BACKROOM[2]
    capacity = int(1219 / 1000.0 * per_metre) * per_carton * B.BR_LEVELS  # one 1,219 mm shelving unit
    total = sum(want_back.values())
    assert total <= capacity * len(RACKS), "a week of demand (%d units) does not fit the back room (%d)" % (total, capacity * len(RACKS))
    each = math.ceil(total / len(RACKS))
    back, rack, load = [], 0, 0
    for ean in sorted(assortment, key=lambda e: (assortment[e]["department"], home[e], e)):
        if load >= each and rack < len(RACKS) - 1:
            rack, load = rack + 1, 0
        load += want_back[ean]
        assert load <= capacity, (RACKS[rack], load)
        back.append([ean, RACKS[rack], "", want_back[ean], "backroom"])

    behavior = behavior_file(profile, fixtures)
    outs = {
        "planogram.json": B.jdump(dict(head, version="v1", lines=v1)),
        "model/profile.json": B.jdump(profile),
        "model/fixtures.json": B.jdump({"store_id": SLUG, "fixtures": fixtures}),
        "model/demand.csv": B.demand_csv(styles, share, arith),
        "model/planogram.json": B.jdump(dict(head, version=B.VERSION, counts=counts, lines=v2)),
        "model/stock-plan.csv": B.csv_text(["ean", "zone_code", "zone_id", "qty", "kind"], floor + back),
    }
    files = {os.path.join(STORE, n): t for n, t in outs.items()}
    files[os.path.join(BEH.BEH, SLUG + ".json")] = behavior
    facts = {"products": len(assortment), "plan_lines": len(v2), "fixtures": len(fixtures), "floor_units": counts["total_required"],
             "back_room_units": total, "back_room_capacity": capacity * len(RACKS), "units_per_day_weekday": round(arith["units_weekday"], 1),
             "units_per_day_weekend": round(arith["units_weekend"], 1)}
    return files, facts


def behavior_file(profile, fixtures):
    """The nine stores' neutral behavior (Denver's numbers, truths off), by the same code; it reads the profile and kits we just built."""
    text_of = {os.path.join(SLUG, "model/profile.json"): profile, os.path.join(SLUG, "model/fixtures.json"): {"fixtures": fixtures}}
    for name, doc in text_of.items():  # build() reads files, so they go down first
        path = os.path.join(DATA, "stores", name)
        if "--check" not in sys.argv:
            os.makedirs(os.path.dirname(path), exist_ok=True)
            with open(path, "w", encoding="utf-8", newline="") as f:
                f.write(B.jdump(doc))
    BEH.CHAIN = os.path.join(DATA, "stores")
    BEH.SLUGS = BEH.SLUGS + [SLUG]  # last, as in StoreState.STORE_SLUGS: seed = Denver's + 10
    denver = json.load(open(os.path.join(BEH.BEH, BEH.DENVER + ".json"), encoding="utf-8"))
    return BEH.build(SLUG, denver).replace("scripts/build_store_behavior.py", "scripts/build_yongsan_model.py")


def main():
    files, facts = build()
    if "--check" in sys.argv:
        stale = [p for p, t in files.items() if not os.path.exists(p) or open(p, encoding="utf-8", newline="").read() != t]
        print("stale: " + ", ".join(stale) if stale else "up to date")
        sys.exit(1 if stale else 0)
    for path, text in files.items():
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8", newline="") as f:
            f.write(text)
        print("wrote", os.path.relpath(path, ROOT))
    print(json.dumps(facts))


if __name__ == "__main__":
    main()
