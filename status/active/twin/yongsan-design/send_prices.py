#!/usr/bin/env python3
"""
Send Yongsan's new products' prices through Connect, on Bob's existing key (twin-po-sim-2), from the GPU box.

  send_prices.py euro|won all|one [--send]

euro: product_catalog with unit_price + currency EUR (the web import drops both). Our estimates, see build_catalog_import.py.
won:  pricing_update with price_zone KR: the Korea price. It leaves the base price and currency alone. Keyed by SKU on
      the platform, so this refuses to run if two of our products, or one of the chain's, share a SKU.
one:  the first product of the list; all: every product.

The rows are built here and piped to the box with the sender; nothing is written there and the key is never printed.
Without --send it is a dry run. At most four deliveries at once (Connect's limit), each product once, and it stops at the first refusal.
"""
import csv
import glob
import json
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
SHARED = ["-o", "ControlPath=" + os.environ.get("M8_BOX_SOCKET", "/private/tmp/claude-501/s/312236523153/scratchpad/cm")]  # an open box connection, if there is one
ROOT = os.path.abspath(os.path.join(HERE, "../../../.."))

REMOTE = r'''
import http.client, json, re, sys, threading, time, urllib.parse
env = {}
for line in open("/opt/m8trx/twin/.env"):
    m = re.match(r"\s*(?:export\s+)?(M8TRX_\w+)\s*=\s*(.*?)\s*$", line)
    if m:
        env[m[1]] = m[2].strip("\"'")
key = env["M8TRX_TWIN_WEBHOOK_KEY"]
base, tenant, slug = env["M8TRX_CONNECT_WEBHOOK_BASE"], env["M8TRX_TENANT_ID"], env["M8TRX_CONNECT_INTEGRATION_SLUG"]
assert key.startswith("m8trx_54"), "not Bob's twin-po-sim-2 key"
assert tenant == "ecfa6903-5c50-439f-8f80-185982de944e" and slug == "twin-pos", (tenant, slug)
u = urllib.parse.urlparse(base)
print("to", base, slug, TYPE, len(ROWS), "first", json.dumps(ROWS[0], ensure_ascii=False), flush=True)
if not SEND:
    sys.exit("dry run, nothing sent")
t, ok, bad, stop = time.time(), [], [], threading.Event()
def work(rows):
    conn = http.client.HTTPSConnection(u.netloc, timeout=20)
    for row in rows:
        if stop.is_set():
            return
        try:
            conn.request("POST", f"{u.path}/{tenant}/{slug}", json.dumps(row).encode(), {"Content-Type": "application/json", "X-Data-Type": TYPE, "X-API-Key": key})
            r = conn.getresponse()
            body = r.read().decode()
            good = r.status == 200 and '"accepted":true' in body
        except Exception as e:
            good, body = False, repr(e)
        if not good:
            stop.set()
            bad.append((row["gtin"], body[:300]))
            return
        ok.append(row["gtin"])
threads = [threading.Thread(target=work, args=(ROWS[n::4],)) for n in range(4)]
[x.start() for x in threads]
[x.join() for x in threads]
print(f"accepted {len(ok)} of {len(ROWS)} in {time.time() - t:.0f} s")
if bad:
    sys.exit(f"STOPPED: {bad}")
'''


def read(name):
    with open(os.path.join(HERE, name), encoding="utf-8") as f:
        return list(csv.DictReader(f))


def main():
    kind, which = sys.argv[1], sys.argv[2]
    assert kind in ("euro", "won") and which in ("one", "all")
    rows = read("catalog-import-one.csv") + read("catalog-import-rest.csv")
    assert len(rows) == 407 and len({r["ean"] for r in rows}) == 407
    won = {r["ean"]: int(r["price_krw"]) for r in read("yongsan-new-products.csv")}
    skus = {r["item_cd"] for r in rows}
    assert len(skus) == 407, "two of our products share a SKU"
    for path in glob.glob(os.path.join(ROOT, "reference/data/chain/stores/*/assortment.csv")):
        with open(path, encoding="utf-8") as f:
            shared = skus & {r["item_cd"] for r in csv.DictReader(f)}
        assert not shared, (path, shared)
    if kind == "euro":
        data_type = "product_catalog"
        out = [{"sku": r["item_cd"], "name": r["name_en"], "gtin": r["ean"], "unit_price": float(r["price_local"]), "currency": "EUR"} for r in rows]
    else:
        data_type = "pricing_update"
        out = [{"sku": r["item_cd"], "gtin": r["ean"], "price_minor": won[r["ean"]], "currency": "KRW", "price_zone": "KR"} for r in rows]
    if which == "one":
        out = out[1:2]  # a product without a hand-set Korea price, unlike the beanie
    head = f"TYPE = {data_type!r}\nSEND = {'--send' in sys.argv}\nimport json\nROWS = json.loads({json.dumps(out)!r})\n"
    sys.exit(subprocess.run(["ssh", "-o", "ConnectTimeout=10", *SHARED, "m8trx-gpu", "python3 -"], input=(head + REMOTE).encode()).returncode)


main()
