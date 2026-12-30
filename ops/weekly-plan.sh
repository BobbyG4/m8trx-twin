#!/usr/bin/env bash
# weekly-plan.sh - one pass of the weekly plan renewal over the ten sites (./gradlew weeklyPlanRenewal), under the shared twin lock.
# Run hourly at :05 by m8trx-twin-weekly-plan.timer. A site's plan goes on its own Monday just after midnight, before the platform ends the
# old one at :45. A pass with nothing to do sends nothing. The last line printed is the reason, which twin-alert.sh posts to Slack on failure.
#   weekly-plan.sh          READ-ONLY: says what is missing
#   LIVE=1 weekly-plan.sh   sends
set -uo pipefail
OPS="${M8TRX_OPS_DIR:-/opt/m8trx/twin-ops}"
cd "${M8TRX_TWIN_DIR:-/opt/m8trx/twin}" || { echo "weekly plan FAILED: no twin folder"; exit 1; }
[[ "${LIVE:-0}" == "1" ]] && export M8TRX_RENEWAL_LIVE=true
# the service key reads every site; M8TRX_TWIN_BEARER does not (Busan 403)
[[ -n "${M8TRX_TWIN_SERVICE_BEARER:-}" ]] && export M8TRX_TWIN_BEARER="$M8TRX_TWIN_SERVICE_BEARER"
mkdir -p "$OPS/log"
LOG="$OPS/log/weekly-plan.log"
OUT="$(mktemp)"
trap 'rm -f "$OUT"' EXIT
flock -w 1800 -E 75 "$OPS/lock" ./gradlew -q weeklyPlanRenewal >"$OUT" 2>&1
RC=$?
{ echo "[$(date -u +%FT%TZ)] exit $RC"; grep -vE 'DEBUG|^\s*$' "$OUT"; } >>"$LOG"
[[ $RC -eq 0 ]] && exit 0
if [[ $RC -eq 75 ]]; then echo "weekly plan FAILED: the twin lock was busy for 30 minutes"; exit 1; fi
WHY="$(grep -m1 'weekly plan FAILED' "$OUT" | sed 's/^.*weekly plan FAILED/weekly plan FAILED/')"
echo "${WHY:-weekly plan FAILED before it could check the sites, see $LOG}"
exit 1
