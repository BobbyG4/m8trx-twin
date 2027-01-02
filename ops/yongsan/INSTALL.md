# Yongsan's sales on the box

**Not installed.** Needs Bob's word twice: to merge `feat/yongsan-store`, and to change the box. Until then the iMac sells each day with `ops/yongsan_sales.py day <date>`.

What it does: every hour at 20 past, sends the sales that have fallen due at Yongsan, for yesterday and today. Nothing else: no deliveries, no walking people. The ten stores' jobs, files and state are not touched.

Do it after the iMac's last day is finished (after 20:35 in Seoul) and before 10:30 the next morning.

1. The merged code is on the box's checkout, `/opt/m8trx/twin`.
2. Copy the iMac's sold list, so no unit is sold twice: `.twin-state/yongsan/sold-epcs.txt` from the iMac's work folder to the same place under `/opt/m8trx/twin`. Compare the line counts.
3. In the service file set `YONGSAN_FIRST_DAY` to tomorrow's date. Days before it belong to the iMac.
4. Try it once with `YONGSAN_LIVE=false YONGSAN_FIRST_DAY=<tomorrow>`: it must plan and send nothing.
5. Copy the two unit files to `/etc/systemd/system/`, then `systemctl daemon-reload` and `systemctl enable --now m8trx-twin-yongsan-sales.timer`.
6. Stop the iMac's run for good. **Two senders for one day sell twice.**

Check the next day: `SIM-RUN stream` in `/opt/m8trx/twin-ops/log/yongsan-sales-<date>.log` with `sent_err=0`, and the Sales page for Yongsan.

To stop: `systemctl disable --now m8trx-twin-yongsan-sales.timer`. `HOLD` stops it too.
