#!/usr/bin/env bash
# twin-yongsan-sales.sh: Yongsan's sales, hourly, on the box. NOT INSTALLED: see INSTALL.md beside it (Bob's word first).
# Its own store folder and its own state, so the ten stores' hourly pass never sees it. Same hold switch and same lock.
# YONGSAN_FIRST_DAY (yyyy-mm-dd, required) is the first day the box sells. Days before it were sold from the iMac: planning
# one of them again here would pick other units and sell twice.
set -u
OPS="${TWIN_OPS_DIR:-/opt/m8trx/twin-ops}"
TWIN="${TWIN_DIR:-/opt/m8trx/twin}"
FIRST="${YONGSAN_FIRST_DAY:?set YONGSAN_FIRST_DAY, the first day the box sells}"
LIVE="${YONGSAN_LIVE:-false}"
[ -e "$OPS/HOLD" ] && exit 0
cd "$TWIN" || exit 1
STATE=.twin-state/yongsan
[ -s "$STATE/sold-epcs.txt" ] || { echo "no $STATE/sold-epcs.txt: copy the iMac's first, or sold units are sold again"; exit 1; }
mkdir -p "$OPS/log"
LOG="$OPS/log/yongsan-sales-$(TZ=Asia/Seoul date +%F).log"
exec 9>"$OPS/lock"
flock -w 900 9 || { echo "another twin run holds the lock: pass skipped, the next one catches up"; exit 0; }
RC=0
for D in "$(TZ=Asia/Seoul date -d yesterday +%F)" "$(TZ=Asia/Seoul date +%F)"; do
  [[ "$D" < "$FIRST" ]] && continue
  M8TRX_CHAIN_DIR=reference/data/yongsan M8TRX_STREAM_STORES=dec-kr-yongsan M8TRX_STREAM_DATE="$D" M8TRX_STREAM_LIVE="$LIVE" \
    M8TRX_RUN_ID="twin-yongsan-${D//-/}" M8TRX_STREAM_SOLD_LOG="$STATE/sold-epcs.txt" \
    ./gradlew connectSaleStream -q --no-daemon 9>&- >>"$LOG" 2>&1 || RC=1
done
grep -o 'SIM-RUN stream .*' "$LOG" | tail -2
exit $RC
