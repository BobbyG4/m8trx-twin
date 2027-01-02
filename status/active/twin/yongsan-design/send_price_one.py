"""One product_catalog delivery for the Yongsan test beanie. Runs on the box from stdin; writes nothing there, never prints the key."""
import json, re, sys, urllib.error, urllib.request

BODY = {"sku": "2310968", "name": "Kiprun Warm+ Running Beanie", "gtin": "3608429818885", "unit_price": 10.87, "currency": "EUR"}
env = {}
for line in open("/opt/m8trx/twin/.env"):
    m = re.match(r"\s*(?:export\s+)?(M8TRX_\w+)\s*=\s*(.*?)\s*$", line)
    if m:
        env[m[1]] = m[2].strip("\"'")
key = env["M8TRX_TWIN_WEBHOOK_KEY"]
base, tenant, slug = env["M8TRX_CONNECT_WEBHOOK_BASE"], env["M8TRX_TENANT_ID"], env["M8TRX_CONNECT_INTEGRATION_SLUG"]
assert key.startswith("m8trx_54"), "not Bob's twin-po-sim-2 key"
assert tenant == "ecfa6903-5c50-439f-8f80-185982de944e" and slug == "twin-pos", (tenant, slug)
print("to", base, slug, json.dumps(BODY))
if "--send" not in sys.argv:
    sys.exit("dry run, nothing sent")
req = urllib.request.Request(f"{base}/{tenant}/{slug}", json.dumps(BODY).encode(), {"Content-Type": "application/json", "X-Data-Type": "product_catalog", "X-API-Key": key})
try:
    with urllib.request.urlopen(req, timeout=20) as r:
        print(r.status, r.read().decode()[:800])
except urllib.error.HTTPError as e:
    print(e.code, e.read().decode()[:800])
