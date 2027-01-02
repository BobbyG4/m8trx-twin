#!/usr/bin/env python3
"""
Load Yongsan's opening stock through Connect, from the GPU box, on the two keys the Twin already uses.

  load_stock.py state   all|<fixture,...>    read only: does the platform know the tags, in what state, as which product
  load_stock.py receive all|<fixture,...>    receive into the Back Room (items/receive, 50 tags a request)
  load_stock.py move    all|<fixture,...>    move to the fixtures (inventory_movement), then read every move's outcome

Safe to run again: a tag already received is not made twice, and a unit already on its fixture is skipped.
receive sends only tags the platform does not know yet, and stops at the first refusal. move paces itself
(RATE units a minute; the platform's limit for everybody together is about 200), and stops when one is refused.
The lists are piped to the box; nothing is written there and no key is printed.
"""
import collections
import csv
import glob
import json
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
SHARED = ["-o", "ControlPath=" + os.environ.get("M8_BOX_SOCKET", "/private/tmp/claude-501/s/312236523153/scratchpad/cm")]  # an open box connection, if there is one
ROOT = os.path.abspath(os.path.join(HERE, "../../../.."))
WORKERS = int(os.environ.get("WORKERS", "2"))
RATE = int(os.environ.get("RATE", "150"))

REMOTE = r'''
import collections, json, re, sys, threading, time, urllib.error, urllib.parse, urllib.request
SITE, BACK = "4283d78d-b32a-43de-892b-710268da1446", "f685a78d-56d4-4084-9398-e154cdcea890"
env = {}
for line in open("/opt/m8trx/twin/.env"):
    m = re.match(r"\s*(?:export\s+)?(M8TRX_\w+)\s*=\s*(.*?)\s*$", line)
    if m:
        env[m[1]] = m[2].strip("\"'")
tenant, slug = env["M8TRX_TENANT_ID"], env["M8TRX_CONNECT_INTEGRATION_SLUG"]
assert tenant == "ecfa6903-5c50-439f-8f80-185982de944e" and slug == "twin-pos", (tenant, slug)
API, HOOK = env["M8TRX_CONNECT_API_BASE"], f'{env["M8TRX_CONNECT_WEBHOOK_BASE"]}/{tenant}/{slug}'
BEARER, KEY = {"Authorization": "Bearer " + env["M8TRX_TWIN_SERVICE_BEARER"]}, {"X-API-Key": env["M8TRX_TWIN_WEBHOOK_KEY"]}
def call(url, body=None, headers={}, timeout=130):
    try:
        data = None if body is None else json.dumps(body, separators=(",", ":")).encode()
        with urllib.request.urlopen(urllib.request.Request(url, data, {"Content-Type": "application/json", **headers}), timeout=timeout) as r:
            return r.status, r.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()
def say(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)
def chunks(x, n):
    return [x[i:i + n] for i in range(0, len(x), n)]
def details(epcs):
    out = {}
    for part in chunks(epcs, 500):
        s, b = call(API + "/inventory/items/details", {"epcs": part}, BEARER)
        if s != 200:
            sys.exit(f"details {s} {b[:300]}")
        out.update({r["epc"]: r for r in json.loads(b)})
    return out
def state():
    d = details(list(ROWS))
    known = {e: r for e, r in d.items() if r.get("itemId")}
    say("tags", len(ROWS), "| known", len(known), "| states", dict(collections.Counter(r["state"] for r in known.values())), "| wrong product", sum(r["sku"] != ROWS[e][1] for e, r in known.items()))
    return known
t0 = time.time()
known = state()
if MODE == "receive":
    todo = [e for e in ROWS if e not in known]
    q, lock, stop, done = chunks(todo, 50), threading.Lock(), threading.Event(), [0]
    def work():
        while not stop.is_set():
            with lock:
                if not q:
                    return
                part = q.pop(0)
            for attempt in range(40):
                s, b = call(API + "/inventory/items/receive", {"siteId": SITE, "spaceId": BACK, "items": [{"epc": e} for e in part]}, BEARER)
                if s != 429:
                    break
                time.sleep(6)
            r = json.loads(b) if s == 200 else {}
            if s != 200 or r.get("errors") or r.get("received") != len(part):
                stop.set()
                say("STOPPED", s, b[:600])
                return
            with lock:
                done[0] += len(part)
                say("received", done[0], "of", len(todo), f"({done[0] / (time.time() - t0) * 60:.0f} a minute)")
    ts = [threading.Thread(target=work) for _ in range(WORKERS)]
    [t.start() for t in ts]
    [t.join() for t in ts]
    state()
    if stop.is_set():
        sys.exit(1)
if MODE == "move":
    if len(known) != len(ROWS) or any(r["state"] != "in_stock" for r in known.values()):
        sys.exit("not every unit is received and in stock: nothing moved")
    by = collections.defaultdict(list)
    for e, (fx, _) in ROWS.items():
        by[fx].append(e)
    posts = [(fx, part) for fx, es in by.items() for part in chunks(es, 50)]
    keys, total = {}, collections.Counter()
    reasons = collections.Counter()
    def settle(wait_all):
        for _ in range(60):
            for part in chunks(list(keys), 40):
                s, b = call(HOOK + "/results?" + "&".join("idempotency_key=" + k for k in part), None, KEY)
                if s != 200:
                    sys.exit(f"results {s} {b[:300]}")
                for e in json.loads(b)["results"]:
                    if e["outcome"] in ("pending", "not_found"):
                        continue
                    r = e.get("result") or {}
                    for k in ("moved", "skipped", "superseded", "refused"):
                        total[k] += r.get(k) or 0
                    reasons.update(r.get("refused_reasons") or {})
                    if e["outcome"] != "processed":
                        say("STOPPED", keys[e["idempotency_key"]], json.dumps(e)[:600])
                        sys.exit(1)
                    del keys[e["idempotency_key"]]
            if not wait_all or not keys:
                return
            time.sleep(5)
        sys.exit(f"{len(keys)} moves still pending after 5 minutes: {list(keys.values())[:5]}")
    t1, sent = time.time(), 0
    for n, (fx, part) in enumerate(posts):
        pause = t1 + sent / RATE * 60 - time.time()
        if pause > 0:
            time.sleep(pause)
        s, b = call(HOOK, {"external_movement_id": f"yongsan-opening-{fx}-{part[0][-8:]}", "site_id": SITE, "to_fixture_code": fx, "movement_type": "relocation", "items": [{"epc": e} for e in part]}, {**KEY, "X-Data-Type": "inventory_movement"})
        if s != 200 or '"accepted":true' not in b:
            sys.exit(f"REFUSED {fx} {s} {b[:400]}")
        keys[json.loads(b)["eventKey"]] = fx
        sent += len(part)
        if n % 6 == 5:
            settle(False)
            say("sent", sent, "of", len(ROWS), "|", dict(total), "| waiting", len(keys))
            if sum(1 for _ in keys) > 20:
                settle(True)
    settle(True)
    say("moves", len(posts), "|", dict(total), "| refused because", dict(reasons))
say(f"{time.time() - t0:.0f} s")
'''


def main():
    mode, pick = sys.argv[1], sys.argv[2]
    assert mode in ("state", "receive", "move")
    sku = {}
    for path in glob.glob(os.path.join(ROOT, "reference/data/chain/stores/*/assortment.csv")) + [os.path.join(HERE, f"catalog-import-{x}.csv") for x in ("one", "rest")]:
        with open(path, encoding="utf-8") as f:
            sku.update({r["ean"]: r["item_cd"] for r in csv.DictReader(f)})
    with open(os.path.join(HERE, "opening-stock.csv"), encoding="utf-8") as f:
        rows = list(csv.DictReader(f))
    assert len(rows) == 6937
    if pick != "all":
        want = set(pick.split(","))
        rows = [r for r in rows if r["fixture"] in want]
        assert {r["fixture"] for r in rows} == want
    data = {r["epc"]: (r["fixture"], sku[r["ean"]]) for r in rows}
    head = f"import json\nMODE, WORKERS, RATE = {mode!r}, {WORKERS}, {RATE}\nROWS = json.loads({json.dumps(data)!r})\n"
    sys.exit(subprocess.run(["ssh", "-o", "ConnectTimeout=10", "-o", "ServerAliveInterval=30", *SHARED, "m8trx-gpu", "python3 -u -"], input=(head + REMOTE).encode()).returncode)


main()
