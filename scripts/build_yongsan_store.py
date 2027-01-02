#!/usr/bin/env python3
"""
Yongsan as a store the Twin can run, in a folder of its own: reference/data/yongsan/ (use it as M8TRX_CHAIN_DIR).

The ten stores' files are only read, never written. Yongsan stays out of reference/data/chain until Bob says so,
because a row in the shared keys file or in site_ids.csv enrols a store in every job on the box at once.

Reads   status/active/twin/yongsan-design/{yongsan.json, yongsan-plan-january.csv, opening-stock.csv, yongsan-new-products.csv,
        catalog-import-*.csv, platform-zones.json}   (platform-zones.json = Connect's answer to /spatial/identity for the site)
Writes  keys-2026-10-11.csv      Yongsan's zones, plus Denver's rows copied: the sales volume is measured against Denver's area
        site_ids.csv             Yongsan only
        store-operating-model.json   the chain's model with Yongsan's hours: 10:30 to 20:30, ten hours, the last hour of the curve dropped.
                                 Friday and Saturday close later in reality; the model has one time for the whole week
        stores/dec-kr-yongsan/{layout.json, assortment.csv, epcs.csv}

Choices
- department: where the product hangs. Hiking = hike_camp, Running shoes and clothing = running, Accessories and the racks at the checkout = general.
- price_local: won. New products: Decathlon Korea's price. Products we already sell: the Seoul/Busan price, because the
  Korea price zone is shared. The few sold in neither: US price x 1,350, rounded to 100, the chain's own rule.
- price_usd: the chain's. New products have none: won / 1,350. It only steers what shoppers pick; no dollar price is sent.
- y grows into the store from the open front, as in the design. One crossing line over the whole front, no security gate.
"""
import csv
import glob
import json
import os
from collections import Counter, defaultdict

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CHAIN = os.path.join(ROOT, "reference/data/chain")
DESIGN = os.path.join(ROOT, "status/active/twin/yongsan-design")
OUT = os.path.join(ROOT, "reference/data/yongsan")
SLUG, SITE, KEYS = "dec-kr-yongsan", "4283d78d-b32a-43de-892b-710268da1446", "keys-2026-10-11.csv"
DEPT = {"Hiking": "hike_camp", "Running shoes": "running", "Running clothing": "running", "Accessories": "general"}
AREA_CODE = {"Hiking": "D-01", "Running shoes": "D-02", "Running clothing": "D-03", "Accessories": "D-04", "Checkout": "Z-02", "Fitting rooms": "Z-10",
             "Front entrance": "Z-01", "FR-01": "FR-01", "FR-02": "FR-02"}
CATEGORY = {"wall": "perimeter_wall", "gond": "gondola_front", "rack": "round_rack", "shoe": "footwear_display"}
KRW_PER_USD = 1350


def read(path):
    with open(path, encoding="utf-8") as f:
        return list(csv.DictReader(f))


def write(path, cols, rows):
    with open(path, "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=cols, lineterminator="\n", extrasaction="ignore")
        w.writeheader()
        w.writerows(rows)


def poly(r):
    x1, y1, x2, y2 = r
    return "POLYGON Z ((" + ", ".join(f"{x} {y} 0" for x, y in ((x1, y1), (x2, y1), (x2, y2), (x1, y2), (x1, y1))) + "))"


def zone(code, name, kind, rect, **more):
    x1, y1, x2, y2 = rect
    return {"code": code, "name": name, "zone_type": kind, "parent": "space", "geometry_type": "polygon", "geometry": poly(rect), "properties": {},
            "area_sqm": round((x2 - x1) * (y2 - y1) / 1e6, 1), "rect_mm": {"x1": x1, "y1": y1, "x2": x2, "y2": y2}, **more}


def main():
    d = json.load(open(os.path.join(DESIGN, "yongsan.json"), encoding="utf-8"))
    width, depth = d["size"]
    plan = read(os.path.join(DESIGN, "yongsan-plan-january.csv"))
    stock = read(os.path.join(DESIGN, "opening-stock.csv"))

    def area_of(rect):
        cx, cy = (rect[0] + rect[2]) / 2, (rect[1] + rect[3]) / 2
        hit = [n for n, rs in d["regions"].items() for r in rs if r[0] <= cx <= r[2] and r[1] <= cy <= r[3]]
        assert len(hit) == 1, (rect, hit)
        return hit[0]

    region = {f["code"]: area_of(f["rect"]) for f in d["fixtures"]}

    stocked = {r["fixture"] for r in plan}

    # ── layout ──
    floor = [zone("Z-01", "Front entrance", "entry_exit", (0, 0, width, 500), customer_accessible=True)]
    for name, rects in d["regions"].items():
        big = max(rects, key=lambda r: (r[2] - r[0]) * (r[3] - r[1]))  # the Twin takes one rectangle per area: the largest
        kind = "checkout" if name == "Checkout" else "region"
        if name != "Fitting rooms":
            floor.append(zone(AREA_CODE[name], name, kind, big, customer_accessible=True, **({"department": DEPT[name]} if name in DEPT else {})))
    stalls = []
    for f in d["fixtures"]:
        if f["kind"] == "stall":
            x1, y1, x2, y2 = f["rect"]
            stalls.append(zone(f["code"], f["name"], "try_on_zone", (x1 - 10250, y1 - 9000, x2 - 10250, y2 - 9000), try_on_profile="apparel_room"))
            continue
        dept = DEPT.get(region[f["code"]], "general" if f["code"] in stocked else None)
        floor.append(zone(f["code"], f["name"], "fixture", f["rect"], in_area_zone=AREA_CODE[region[f["code"]]],
                          fixture_category=CATEGORY.get(f["kind"], f["kind"]), **({"department": dept} if dept else {})))
    racks = [zone(f"BR-{n + 1:02d}", f"Back room shelving {n + 1}", "fixture", (1219 * n, 0, 1219 * n + 1219, 457)) for n in range(3)]
    racks += [zone(f"BR-{n + 4:02d}", f"Back room shelving {n + 4}", "fixture", (1219 * n, 1543, 1219 * n + 1219, 2000)) for n in range(4)]
    front = {"code": "CS-01", "name": "Main entrance", "zone_code": "Z-01", "y": 300, "x_start": 0, "x_end": width, "eas_gate": False}
    bx1, by1, bx2, by2 = d["back_room"]
    space = lambda code, kind, name, w, h, zones, **m: {"code": code, "space_type": kind, "name": name, "footprint_mm": {"width": w, "depth": h}, **m, "zones": zones}
    layout = {"store_id": SLUG, "tier": "city", "name": "dec-kr-yongsan, I'Park Mall 5F (225 m²)", "source": "scripts/build_yongsan_store.py",
              "coordinate_units": "millimeters",
              "departments": [{"code": c, "key": DEPT[n], "label": n} for n, c in AREA_CODE.items() if n in DEPT],
              "spaces": [space("SF", "sales_floor", "Sales Floor", width, depth, floor, crossing_slices=[front]),
                         space("BR", "stockroom", "Back Room", bx2 - bx1, by2 - by1, racks),
                         space("FT", "fitting_room", "Fitting rooms", 3000, 3000, stalls)]}

    # ── products ──
    known, krw = {}, {}
    for path in sorted(glob.glob(os.path.join(CHAIN, "stores/*/assortment.csv"))):
        for r in read(path):
            known.setdefault(r["ean"], r)
            if r["currency"] == "KRW":
                assert krw.setdefault(r["ean"], r["price_local"]) == r["price_local"], r["ean"]
    new = {r["ean"]: r for n in ("one", "rest") for r in read(os.path.join(DESIGN, f"catalog-import-{n}.csv"))}
    real = {r["ean"]: int(r["price_krw"]) for r in read(os.path.join(DESIGN, "yongsan-new-products.csv"))}
    place = defaultdict(Counter)
    for r in stock:
        place[r["ean"]][r["fixture"]] += 1
    source, products = Counter(), []
    for ean, where in place.items():
        fx = min(where, key=lambda c: (-where[c], c))
        r = dict(known[ean] if ean in known else new[ean])
        assert (ean in known) != (ean in new), ean
        if ean in new:
            r.update(price_local=real[ean], price_usd=f"{real[ean] / KRW_PER_USD:.2f}")
            source["Decathlon Korea's price"] += 1
        elif ean in krw:
            r["price_local"] = krw[ean]
            source["our Seoul/Busan price"] += 1
        else:
            r["price_local"] = round(float(r["price_usd"]) * KRW_PER_USD / 100) * 100
            source["US price x 1,350"] += 1
        r.update(currency="KRW", locale="ko-KR", fixture=fx, department=DEPT.get(region[fx], "general"), depth=where[fx])
        assert float(r["price_usd"]) > 0 and float(r["price_local"]) >= 1000, r
        products.append(r)
    item = {r["ean"]: r for r in products}

    # ── platform ids ──
    sites = json.load(open(os.path.join(DESIGN, "platform-zones.json"), encoding="utf-8"))["sites"]
    assert len(sites) == 1 and sites[0]["site_id"] == SITE
    sales = next(s for s in sites[0]["spaces"] if s["name"] == "Sales Floor")
    by_name = {f["code"]: f for f in d["fixtures"]}
    keys, drawn = [], set()
    for z in sales["zones"]:
        kind, name = z["zone_type"], z["name"]
        code = name if name in by_name else AREA_CODE.get(name)
        if kind == "event_line" or code is None:
            continue
        drawn.add(code)
        keys.append({"site_slug": SLUG, "timezone": "Asia/Seoul", "sales_floor_space_id": sales["space_id"], "area_sqm": f"{sales['area_sqm']:.2f}", "zone_id": z["zone_id"],
                     "zone_type": kind, "zone_name": name, "fixture_code": code, "department": DEPT.get(name) or (DEPT.get(region[code], "general" if code in stocked else "") if kind == "fixture" else "")})
    need = {r["fixture"] for r in plan} | set(AREA_CODE.values())
    assert need <= drawn, need - drawn
    chain_keys = read(os.path.join(CHAIN, KEYS))
    denver = [r for r in chain_keys if r["site_slug"] == "dec-us-denver"]

    store = os.path.join(OUT, "stores", SLUG)
    os.makedirs(store, exist_ok=True)
    with open(os.path.join(store, "layout.json"), "w", encoding="utf-8") as f:
        json.dump(layout, f, ensure_ascii=False, indent=1)
    write(os.path.join(store, "assortment.csv"), list(next(iter(known.values()))), products)
    write(os.path.join(store, "epcs.csv"), ["epc", "ean", "item_cd", "category", "fixture", "store_id"],
          [{**r, "item_cd": item[r["ean"]]["item_cd"], "category": item[r["ean"]]["category"], "store_id": SLUG} for r in stock])
    write(os.path.join(OUT, KEYS), list(chain_keys[0]), denver + keys)
    write(os.path.join(OUT, "site_ids.csv"), ["store_code", "site_id"], [{"store_code": SLUG, "site_id": SITE}])
    model = json.load(open(os.path.join(ROOT, "reference/data/store-operating-model.json"), encoding="utf-8"))
    model["store"]["operating_hours"].update(open="10:30", close="20:30", open_hours=10)
    for day in ("weekday", "weekend"):
        curve = model["traffic"]["hourly_curve"][day][:10]
        model["traffic"]["hourly_curve"][day] = [round(x / sum(curve), 6) for x in curve]
    with open(os.path.join(OUT, "store-operating-model.json"), "w", encoding="utf-8") as f:
        json.dump(model, f, ensure_ascii=False, indent=2)
    print(f"{len(products)} products, {len(stock)} units, {len(keys)} zones, {sales['area_sqm']} m²")
    print("departments", dict(Counter(r["department"] for r in products)), "| units", dict(Counter(item[r["ean"]]["department"] for r in stock)))
    print("prices", dict(source), "| stock at retail ₩{:,}".format(sum(int(float(item[r['ean']]['price_local'])) for r in stock)))


main()
