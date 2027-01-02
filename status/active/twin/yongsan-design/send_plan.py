#!/usr/bin/env python3
"""
Send Yongsan's January shelf plan through Connect, on Bob's existing key (twin-po-sim-2), from the GPU box.

  send_plan.py all|<fixture,...> [--send]      send (or dry run) the plan, then read it back
  send_plan.py all|<fixture,...> --read        only read it back and compare it with the file

One plan, one reference: sending again replaces it. Move the start by changing START and sending again.
In force from START to STOP, both midnight in Seoul; STOP is the day the first changeover plan takes over.
The lines are piped to the box; nothing is written there and no key is printed.
"""
import csv
import json
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
SHARED = ["-o", "ControlPath=" + os.environ.get("M8_BOX_SOCKET", "/private/tmp/claude-501/s/312236523153/scratchpad/cm")]  # an open box connection, if there is one
SITE = "4283d78d-b32a-43de-892b-710268da1446"
REF, NAME = "PLN-dec-kr-yongsan-january-2027", "Yongsan January plan"
START, STOP = "2027-01-03", "2027-02-15"

REMOTE = r'''
import collections, json, re, sys, time, urllib.error, urllib.request
env = {}
for line in open("/opt/m8trx/twin/.env"):
    m = re.match(r"\s*(?:export\s+)?(M8TRX_\w+)\s*=\s*(.*?)\s*$", line)
    if m:
        env[m[1]] = m[2].strip("\"'")
tenant, slug = env["M8TRX_TENANT_ID"], env["M8TRX_CONNECT_INTEGRATION_SLUG"]
assert env["M8TRX_TWIN_WEBHOOK_KEY"].startswith("m8trx_54"), "not Bob's twin-po-sim-2 key"
assert tenant == "ecfa6903-5c50-439f-8f80-185982de944e" and slug == "twin-pos", (tenant, slug)
def call(url, body, headers):
    try:
        with urllib.request.urlopen(urllib.request.Request(url, body, {"Content-Type": "application/json", **headers}), timeout=40) as r:
            return r.status, r.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()
T = PLAN["targets"]
if MODE != "read":
    body = json.dumps(PLAN, separators=(",", ":")).encode()
    print("plan", PLAN["external_directive_id"], PLAN["effective_date"], "to", PLAN["expiry_date"], "|", len(T), "lines,", len({t["raw_fixture_code"] for t in T}), "fixtures,", sum(t["required_quantity"] for t in T), "units,", len(body), "bytes", flush=True)
    print("first", T[0])
    if MODE != "send":
        sys.exit("dry run, nothing sent")
    s, b = call(f'{env["M8TRX_CONNECT_WEBHOOK_BASE"]}/{tenant}/{slug}', body, {"X-Data-Type": "planogram_directive", "X-API-Key": env["M8TRX_TWIN_WEBHOOK_KEY"]})
    print(s, b[:300], flush=True)
    if s != 200 or '"accepted":true' not in b:
        sys.exit("REFUSED")
for n in range(1 if MODE == "read" else 12):
    if MODE != "read":
        time.sleep(5)
    s, b = call(env["M8TRX_CONNECT_API_BASE"] + "/compliance/state", json.dumps({"directive_ref": PLAN["external_directive_id"], "site_ref": PLAN["targets"][0]["site_id"]}).encode(), {"Authorization": "Bearer " + env["M8TRX_TWIN_SERVICE_BEARER"]})
    d = json.loads(b) if s == 200 else {}
    # midnight in Seoul is 15:00 UTC the day before: a re-send that only moves the date has the same lines, so wait for the date too
    started = time.strftime("%Y-%m-%dT15:00:00Z", time.gmtime(time.mktime(time.strptime(PLAN["effective_date"], "%Y-%m-%d")) - time.timezone - 86400 + 43200))
    if d.get("total_targets") == len(T) and d.get("resolved_targets") == len(T) and d.get("effective_date") == started:
        break
if s != 200:
    sys.exit(f"read-back {s} {b[:400]}")
print({k: v for k, v in d.items() if k != "targets"})
got = d.get("targets") or []
if got:
    print("one line back:", got[0])
    print("without a product name:", sum(not g.get("product_name") for g in got), "| mapping:", dict(collections.Counter(str(g.get("mapping_status")) for g in got)))
    # the read-back has no shelf or facings: those are checked in the web app
    sent = collections.Counter((t["raw_fixture_code"], t["raw_item_identifier"], t["position_sequence"], t["required_quantity"]) for t in T)
    back = collections.Counter((g["zone_name"], g["item_identifier"], g["position"], g["required_quantity"]) for g in got)
    print("lines equal to the file (fixture, product, position, quantity):", sum((sent & back).values()), "of", len(T), "| missing", list(sent - back)[:3], "| extra", list(back - sent)[:3])
'''


def main():
    pick, mode = sys.argv[1], ("send" if "--send" in sys.argv else "read" if "--read" in sys.argv else "dry")
    with open(os.path.join(HERE, "yongsan-plan-january.csv"), encoding="utf-8") as f:
        rows = list(csv.DictReader(f))
    assert len(rows) == 2047
    if pick != "all":
        want = set(pick.split(","))
        rows = [r for r in rows if r["fixture"] in want]
        assert {r["fixture"] for r in rows} == want
    targets = [{"site_id": SITE, "raw_fixture_code": r["fixture"], "raw_item_identifier": r["ean"], "required_quantity": int(r["quantity"]),
                "position_sequence": int(r["position"]), "facing_count": int(r["facings"]), "display_level": int(r["level"])} for r in rows]
    # M8TRX keeps one line per product per fixture: of a product on two shelves the web app drops the second, and each of the two
    # is judged against everything on the fixture, so a shortage passes. So send one line, on the first shelf, with both quantities.
    one = {}
    for t in targets:
        k = (t["raw_fixture_code"], t["raw_item_identifier"])
        if k in one:
            one[k]["required_quantity"] += t["required_quantity"]
            one[k]["facing_count"] += t["facing_count"]
        else:
            one[k] = t
    targets = list(one.values())
    plan = {"name": NAME, "external_directive_id": REF, "effective_date": START, "expiry_date": STOP, "targets": targets}
    head = f"MODE = {mode!r}\nimport json\nPLAN = json.loads({json.dumps(plan)!r})\n"
    sys.exit(subprocess.run(["ssh", "-o", "ConnectTimeout=10", *SHARED, "m8trx-gpu", "python3 -"], input=(head + REMOTE).encode()).returncode)


main()
