#!/usr/bin/env python3
"""
Sell one day at Yongsan, from a machine without the Connect key. The key stays on the GPU box, where nothing is changed.

  yongsan_sales.py plan 2027-01-03            plan the day once (gradle dry run, exported to out/yongsan/); kept if it exists
  yongsan_sales.py due  2027-01-03 [--send]   send what is due by now and not yet sent (dry run without --send)
  yongsan_sales.py day  2027-01-03            plan, then send what is due every hour until the store is closed

State in .twin-state/yongsan/ (not in git): sales-<date>.sent (id, event key) and sold-epcs.txt, which keeps a sold unit
out of later days. An id is written down only once Connect has accepted it, and a second send of the same id is dropped
there, so an interrupted run can simply be run again. It stops at the first refusal and writes the reason.
"""
import datetime as dt
import json
import os
import subprocess
import sys
import time

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
STATE = os.path.join(ROOT, ".twin-state/yongsan")
SHARED = ["-o", "ControlPath=" + os.environ.get("M8_BOX_SOCKET", "/private/tmp/claude-501/s/312236523153/scratchpad/cm")]
SLUG = "dec-kr-yongsan"

REMOTE = r'''
import json, re, sys, time, urllib.error, urllib.request
env = {}
for line in open("/opt/m8trx/twin/.env"):
    m = re.match(r"\s*(?:export\s+)?(M8TRX_\w+)\s*=\s*(.*?)\s*$", line)
    if m:
        env[m[1]] = m[2].strip("\"'")
tenant, slug = env["M8TRX_TENANT_ID"], env["M8TRX_CONNECT_INTEGRATION_SLUG"]
assert tenant == "ecfa6903-5c50-439f-8f80-185982de944e" and slug == "twin-pos", (tenant, slug)
HOOK, KEY = f'{env["M8TRX_CONNECT_WEBHOOK_BASE"]}/{tenant}/{slug}', {"X-API-Key": env["M8TRX_TWIN_WEBHOOK_KEY"]}
def call(url, body=None, **h):
    try:
        data = None if body is None else json.dumps(body).encode()
        with urllib.request.urlopen(urllib.request.Request(url, data, {"Content-Type": "application/json", **KEY, **h}), timeout=30) as r:
            return r.status, r.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()
keys = {}
for r in ROWS:
    s, b = call(HOOK, r["event"], **{"X-Data-Type": "sale_event"})
    if s != 200 or '"accepted":true' not in b:
        print("STOP", r["id"], s, b[:300], flush=True)
        break
    keys[json.loads(b)["eventKey"]] = r["id"]
    print("SENT", r["id"], json.loads(b)["eventKey"], flush=True)
    time.sleep(0.15)
left = list(keys)
for _ in range(40):
    time.sleep(3)
    again = []
    for i in range(0, len(left), 40):
        part = left[i:i + 40]
        s, b = call(HOOK + "/results?" + "&".join("idempotency_key=" + k for k in part))
        for e in json.loads(b)["results"] if s == 200 else [{"idempotency_key": k, "outcome": "pending"} for k in part]:
            if e["outcome"] in ("pending", "not_found"):
                again.append(e["idempotency_key"])
            else:
                print("RESULT", keys[e["idempotency_key"]], e["outcome"], json.dumps({"error": e.get("error"), "site_id": e.get("site_id"), "result": e.get("result")}), flush=True)
    left = again
    if not left:
        break
for k in left:
    print("RESULT", keys[k], "pending", "{}", flush=True)
'''


def say(*a):
    print(time.strftime("%H:%M:%S"), *a, flush=True)


def plan(day):
    path = os.path.join(ROOT, f"out/yongsan/sales-{day}.jsonl")
    if not os.path.exists(path):
        env = {**os.environ, "M8TRX_CHAIN_DIR": "reference/data/yongsan", "M8TRX_STREAM_DATE": day, "M8TRX_STREAM_STORES": SLUG, "M8TRX_STREAM_LIVE": "false",
               "M8TRX_RUN_ID": "twin-yongsan-" + day.replace("-", ""), "M8TRX_STREAM_SOLD_LOG": ".twin-state/yongsan/sold-epcs.txt", "M8TRX_STREAM_EXPORT": path}
        r = subprocess.run(["./gradlew", "connectSaleStream", "-q", "--no-daemon"], cwd=ROOT, env=env, capture_output=True, text=True)
        if r.returncode or not os.path.exists(path):
            sys.exit("plan failed\n" + (r.stdout + r.stderr)[-3000:])
    with open(path, encoding="utf-8") as f:
        rows = [json.loads(x) for x in f]
    assert rows and len({r["id"] for r in rows}) == len(rows) and all(SLUG in r["id"] and r["event"]["currency"] == "KRW" for r in rows)
    return rows


def units(e):
    return e.get("epc_list") or [e["epc"]]


def due(day, send):
    rows, led = plan(day), os.path.join(STATE, f"sales-{day}.sent")
    os.makedirs(STATE, exist_ok=True)
    sent = {x.split("\t")[0] for x in open(led)} if os.path.exists(led) else set()
    now = dt.datetime.now(dt.timezone.utc)
    todo = [r for r in rows if r["id"] not in sent and dt.datetime.fromisoformat(r["at"].replace("Z", "+00:00")) <= now]
    say(day, "events", len(rows), "| sent", len(sent), "| due now", len(todo), "| later", len(rows) - len(sent) - len(todo))
    if not todo or not send:
        return True
    by, bad = {r["id"]: r for r in todo}, 0
    p = subprocess.Popen(["ssh", "-o", "ConnectTimeout=10", "-o", "ServerAliveInterval=30", *SHARED, "m8trx-gpu", "python3 -u -"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
    p.stdin.write(f"import json\nROWS = json.loads({json.dumps(todo)!r})\n" + REMOTE)
    p.stdin.close()
    out = {}
    for line in p.stdout:
        w = line.rstrip("\n").split(" ", 3)
        if w[0] == "SENT":
            with open(led, "a") as f:
                f.write(w[1] + "\t" + w[2] + "\n")
            with open(os.path.join(STATE, "sold-epcs.txt"), "a") as f:
                f.writelines(e + "\n" for e in units(by[w[1]]["event"]))
        elif w[0] == "RESULT":
            out[w[2]] = out.get(w[2], 0) + 1
            if w[2] != "processed":
                bad += 1
                say("LOOK", line.strip()[:500])
            elif out[w[2]] == 1:
                say("first result", line.strip()[:400])
        else:
            bad += 1
            say(line.strip()[:500])
    say("outcomes", out, "| box exit", p.wait())
    return bad == 0 and p.returncode == 0


def main():
    what, day = sys.argv[1], sys.argv[2]
    dt.date.fromisoformat(day)
    if what == "plan":
        say(len(plan(day)), "events planned")
    elif what == "due":
        sys.exit(0 if due(day, "--send" in sys.argv) else 1)
    elif what == "day":
        last = max(dt.datetime.fromisoformat(r["at"].replace("Z", "+00:00")) for r in plan(day))
        while True:
            ok = due(day, True)
            if not ok:
                sys.exit("stopped: see above")
            now = dt.datetime.now(dt.timezone.utc)
            if now > last:
                say("day done")
                return
            time.sleep(max(60, 3600 - (now.minute * 60 + now.second) + 300))  # five past the next hour
    else:
        sys.exit(__doc__)


main()
