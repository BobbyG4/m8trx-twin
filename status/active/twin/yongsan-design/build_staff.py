#!/usr/bin/env python3
"""
Build the Yongsan staff list: same columns and rules as reference/data/chain/staff/roster.csv
(scripts/build_staff_roster.py), eight people, same names pool.

Two differences from the other stores, both on purpose:
- Emails end in @m8trx.test, not @decathlon-demo.com. These people are invited through the web app, and the dev
  server catches mail to m8trx.test instead of sending it. decathlon-demo.com is not registered to anyone.
- Every one is active. The other stores carry some deliberately inactive accounts.

Out: staff-yongsan.csv. The chain roster is not touched.
"""
import csv
import os
import random
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "../../../.."))
sys.path.insert(0, os.path.join(ROOT, "scripts"))
from chain_config import NAME_POOLS, ROLE_LABELS  # noqa: E402

SITE = "dec-kr-yongsan"
DOMAIN = "m8trx.test"
REGIONAL_DIRECTOR = "EMP-00017"  # Jang Su-bin, South Korea

# role, department, which earlier person they report to (None = regional director), role in the web app
TEAM = [
    ("store_manager", "", None, "Site Manager"),
    ("assistant_manager", "", 0, "Site Manager"),
    ("sales_associate", "Running & Footwear", 1, "Floor Associate"),
    ("sales_associate", "Running & Footwear", 1, "Floor Associate"),
    ("sales_associate", "Apparel", 1, "Floor Associate"),
    ("sales_associate", "Outdoor", 1, "Floor Associate"),
    ("cashier", "", 1, "Floor Associate"),
    ("stock_logistics", "", 1, "Floor Associate"),
]

with open(os.path.join(ROOT, "reference/data/chain/staff/roster.csv"), encoding="utf-8") as f:
    chain = list(csv.DictReader(f))
cols = list(chain[0])
taken = {p["email"].split("@")[0] for p in chain}
last = max(int(p["staff_id"][4:]) for p in chain)
assert any(p["staff_id"] == REGIONAL_DIRECTOR and p["role"] == "regional_director" and p["region"] == "KR" for p in chain)

rng = random.Random(f"{SITE}-staff")
pool = NAME_POOLS["KR"]
out = []
for i, (role, dept, boss, app_role) in enumerate(TEAM):
    while True:
        gh, gr = rng.choice(pool["given"])
        fh, fr = rng.choice(pool["family"])
        local = f"{gr}.{fr}".replace("-", "").lower()
        if local not in taken:  # nobody in the chain shares a name with a Yongsan person
            taken.add(local)
            break
    out.append({
        "staff_id": f"EMP-{last + 1 + i:05d}", "full_name": f"{fr} {gr}", "name_local": f"{fh}{gh}",
        "role": role, "role_label": ROLE_LABELS[role], "department": dept, "region": "KR", "home_store_id": SITE,
        "manager_id": REGIONAL_DIRECTOR if boss is None else out[boss]["staff_id"], "timezone": "Asia/Seoul",
        "email": f"{local}@{DOMAIN}", "status": "active", "status_reason": "",
        "hire_date": f"2026-{rng.randint(10, 12)}-{rng.randint(1, 28):02d}", "web_app_role": app_role,
    })

path = os.path.join(HERE, "staff-yongsan.csv")
with open(path, "w", newline="", encoding="utf-8") as f:
    w = csv.DictWriter(f, fieldnames=cols + ["web_app_role"])
    w.writeheader()
    w.writerows(out)
print(f"{len(out)} people -> {path}")
for p in out:
    print(p["staff_id"], p["full_name"], p["name_local"], p["role_label"], p["department"], p["manager_id"], p["email"])
