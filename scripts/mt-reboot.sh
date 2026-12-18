#!/usr/bin/env -S usage bash
# MT-004 (the session reminder still comes after a restart) on an emulator, driven from outside
# with the repository's adb: `mise run mt:reboot`. A device test cannot restart the device it runs
# on, so this is a script (Phase 9.2); it is not part of the gate. Run it by hand, on the second
# machine or here, before a release that touches `alerts` or the manifest (TESTING.md).
#
# It prints PASS or FAIL for each step and stops at the first FAIL:
#   device    one emulator, without the app (refused otherwise; see scripts/lib/device.sh)
#   install   the debug APK installs, and POST_NOTIFICATIONS is granted (granting kills nothing)
#   seed      the synthetic reminder plan (app/src/androidTest/assets/e2e/reminders.plan.json) with
#             its session a few minutes off, and reminders turned on, are written into the app's
#             own files (run-as; the debug build is debuggable): the files a user's import and the
#             one-time question would have written
#   armed     the app is started once, as a launcher does, and the alarm manager holds the app's
#             reminder alarm for the time the session's start minus its lead gives
#   restart   `adb reboot`, then the device boots (sys.boot_completed) before that time
#   rearmed   with the app NOT started, the alarm manager holds the alarm again: the boot
#             completed broadcast reached the app's receiver and it set the alarm (a restart
#             drops every alarm, so this is the receiver's doing, not leftover state)
#   posted    the session reminder is posted by that alarm, no later than 120 seconds after its time
#   clean     the app is removed again, data included
# It does not tap the notification (opening the app from it is E2E-06's check on the managed
# device) and it does not look at a phone's lock screen: that stays a person's look (MT-004).
#
# It records one line in the manual test's results file (`--no-record` does not), with
# runner=script. It touches an emulator only, never a phone, and reads no signing input.
#
# Exit status: 0 every step passed; 1 a step failed; 2 refused or not run (no emulator, more than
# one, the app already installed there, no APK, a bad flag).
#USAGE flag "--serial <serial>" help="The emulator to use (adb's serial); a phone is refused even when named. Default: the one emulator adb lists"
#USAGE flag "--apk <path>" default="app/build/outputs/apk/debug/app-debug.apk" help="The debug APK to install (mise run gradle -- :app:assembleDebug)"
#USAGE flag "--results <file>" default="app/src/test/manual/MT-004-reminder-after-a-reboot.results" help="The results file to append the line to"
#USAGE flag "--no-record" help="Do not append a line to the results file"
#USAGE flag "--minutes <minutes>" default="6" help="How many whole minutes from now the reminder is due (the restart must finish before; 4 to 30)"
#USAGE flag "--settle <seconds>" default="20" help="Seconds to wait between starting the app and the restart: the system writes the app's launched state to disk some seconds later, and a restart before that leaves the app stopped, which no broadcast reaches"
#USAGE flag "--poll <seconds>" default="5" help="Seconds between looks at the device (the script tests use a fraction of a second)"

# shellcheck disable=SC2154 # the usage_* variables are set by the usage shebang from the #USAGE lines above
set -Eeuo pipefail

script_name=mt-reboot
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"
# shellcheck source=lib/device.sh
source scripts/lib/device.sh

[[ "${usage_minutes:-}" =~ ^[0-9]+$ ]] && [ "$usage_minutes" -ge 4 ] && [ "$usage_minutes" -le 30 ] ||
  dev_refuse "--minutes must be a whole number from 4 to 30"
[[ "${usage_poll:-}" =~ ^[0-9]+(\.[0-9]+)?$ ]] || dev_refuse "--poll must be a number of seconds"
[[ "${usage_settle:-}" =~ ^[0-9]+(\.[0-9]+)?$ ]] || dev_refuse "--settle must be a number of seconds"
apk=$(dev_find_file "$usage_apk" || true)
[ -f "$apk" ] || dev_refuse "no APK at $usage_apk: build it with 'mise run gradle -- :app:assembleDebug' (nothing was changed)"
plan_template=app/src/androidTest/assets/e2e/reminders.plan.json
[ -f "$plan_template" ] || dev_refuse "$plan_template is missing"

lead=15 # the plan's own reminderLeadMinutes, and the setting the script writes
grace=120
boot_tries=90
installed=0
version=unknown
due_s=0
restarted=""
lateness=""
work=$(mktemp -d)
session_start=""

finish() {
  local status=$?
  trap - EXIT
  if [ "$installed" -eq 1 ]; then
    if a uninstall "$app_id" >/dev/null 2>&1; then
      [ "$status" -ne 0 ] || dev_pass clean "the app is removed again"
    else
      echo "$script_name: the app could not be removed from $serial; remove it by hand" >&2
      [ "$status" -ne 0 ] || status=1
    fi
  fi
  rm -rf "$work"
  if [ "$status" -eq 2 ] && [ "$steps_run" -eq 0 ]; then exit 2; fi
  local result=PASS
  [ "$status" -eq 0 ] || result=FAIL
  if [ "${usage_no_record:-}" = true ]; then
    echo "$script_name: --no-record: nothing was written to the results file"
  else
    dev_record "$usage_results" "ts=$(dev_timestamp) test=MT-004 repo=yawta result=$result version=$version build=debug runner=script live=$steps_run failed=$steps_failed reminders=on lead=$lead restarted=${restarted:-none} unlocked=not-needed reminder=${lateness:-none} opened=not-run restored=not-needed note=\"emulator; the lock screen, the tap on the notification, and a phone's own restart stay a person's check\""
  fi
  echo "$script_name: $result ($steps_run steps, $steps_failed failed)"
  exit "$status"
}

dev_adb_path
dev_pick "${usage_serial:-}"
trap 'echo "$script_name: a command failed near line $LINENO" >&2' ERR
trap finish EXIT
dev_pass device "$serial is an emulator without $app_id"

# --- install -------------------------------------------------------------------------------------
"$adb" -s "$serial" install "$apk" </dev/null >"$work/install" 2>&1 || {
  tr -d '\r' <"$work/install" | tail -n 3
  dev_fail install "adb install failed"
}
installed=1
version=$(dev_version)
a shell pm grant "$app_id" android.permission.POST_NOTIFICATIONS >/dev/null || dev_fail install "the notification permission was not granted"
dev_pass install "version $version installed, notifications allowed"

# --- seed ----------------------------------------------------------------------------------------
# Whole minutes on the device's own clock: the reminder is due at the start of a minute, so the
# alarm's time is exact and the posted notice's lateness is the platform's.
now_s=$(dev_epoch)
due_s=$(((now_s / 60 + 1 + usage_minutes) * 60))
start_s=$((due_s + lead * 60))
session_start=$(a shell date -d "@$start_s" +%H:%M)
sed "s/@START@/$session_start/" "$plan_template" >"$work/plan.json"
printf '{"version":1,"remindersEnabled":true,"reminderLeadMinutes":%s,"reminderPromptShown":true}' "$lead" >"$work/settings.json"
for file in plan settings; do
  "$adb" -s "$serial" push "$work/$file.json" "/data/local/tmp/mt004-$file.json" </dev/null >/dev/null 2>&1 || dev_fail seed "adb push failed"
done
a shell "run-as $app_id sh -c 'mkdir -p files/plan files/datastore && cp /data/local/tmp/mt004-plan.json files/plan/active.json && cp /data/local/tmp/mt004-settings.json files/datastore/settings.json'" >/dev/null ||
  dev_fail seed "the files could not be written into the app's private directory (is this a debug build?)"
a shell rm -f /data/local/tmp/mt004-plan.json /data/local/tmp/mt004-settings.json >/dev/null || true
dev_pass seed "a plan with its session at $session_start, reminders on with a $lead minute lead: due in $((due_s - now_s)) seconds"

# --- armed ---------------------------------------------------------------------------------------
a shell am start -n "$app_id/.ui.MainActivity" >/dev/null || dev_fail armed "the app did not start"
alarm=""
for _ in $(seq 1 40); do
  alarm=$(dev_alarm_ms || true)
  [ -z "$alarm" ] || break
  sleep "$usage_poll"
done
[ -n "$alarm" ] || dev_fail armed "the alarm manager holds no reminder alarm of the app after the app started"
[ "$alarm" = "$((due_s * 1000))" ] || dev_fail armed "the alarm is for $alarm ms, not for the due time $((due_s * 1000)) ms"
dev_pass armed "the alarm manager holds the reminder alarm for the due time"
sleep "$usage_settle"
boot_before=$(a shell cat /proc/sys/kernel/random/boot_id)

# --- restart -------------------------------------------------------------------------------------
"$adb" -s "$serial" reboot </dev/null >/dev/null 2>&1 || dev_fail restart "adb reboot failed"
restarted=$(date -u +%H:%M:%SZ)
booted=""
for _ in $(seq 1 "$boot_tries"); do
  sleep "$usage_poll"
  booted=$(a shell getprop sys.boot_completed 2>/dev/null || true)
  boot_now=$(a shell cat /proc/sys/kernel/random/boot_id 2>/dev/null || true)
  [ "$booted" = 1 ] && [ -n "$boot_now" ] && [ "$boot_now" != "$boot_before" ] && break
  booted=""
done
[ "$booted" = 1 ] || dev_fail restart "the device did not restart and finish booting ($boot_tries looks, $usage_poll seconds apart: the boot id did not change, or sys.boot_completed did not come back)"
back_s=$(dev_epoch)
[ "$back_s" -lt "$due_s" ] || dev_fail restart "the device finished booting $((back_s - due_s)) seconds after the reminder's time: use a larger --minutes (this test is about a restart BEFORE the time)"
a_to "$work/package" shell dumpsys package "$app_id"
if awk '/ stopped=true/ { found = 1 } END { exit !found }' "$work/package"; then
  dev_fail restart "the app is in the stopped state after the restart, which no broadcast reaches: its launched state was not written to disk before the restart (give --settle more seconds); this is the harness, not the app"
fi
dev_pass restart "the device restarted and finished booting $((due_s - back_s)) seconds before the reminder's time"

# --- rearmed -------------------------------------------------------------------------------------
# No `am start` here: only the broadcasts of the boot can have set the alarm.
alarm=""
for _ in $(seq 1 40); do
  alarm=$(dev_alarm_ms || true)
  [ -z "$alarm" ] || break
  [ "$(dev_epoch)" -lt "$due_s" ] || break
  sleep "$usage_poll"
done
[ -n "$alarm" ] || dev_fail rearmed "after the restart the alarm manager holds no reminder alarm, and the app was not started"
[ "$alarm" = "$((due_s * 1000))" ] || dev_fail rearmed "the alarm after the restart is for $alarm ms, not for the due time $((due_s * 1000)) ms"
dev_pass rearmed "the boot receiver set the alarm again, with the app not started"

# --- posted --------------------------------------------------------------------------------------
notice=""
while :; do
  notice=$(dev_reminder_notice || true)
  [ -z "$notice" ] || break
  [ "$(dev_epoch)" -le $((due_s + grace)) ] || break
  sleep "$usage_poll"
done
[ -n "$notice" ] || dev_fail posted "no session reminder was posted within $grace seconds after its time"
read -r notice_start notice_when <<<"$notice"
[ "$notice_start" = "$session_start" ] || dev_fail posted "the reminder posted is for the session at $notice_start, not $session_start"
lateness=$((notice_when / 1000 - due_s))
[ "$lateness" -ge 0 ] || dev_fail posted "the reminder was posted $((-lateness)) seconds BEFORE its time"
[ "$lateness" -le "$grace" ] || dev_fail posted "the reminder was posted $lateness seconds after its time (more than $grace)"
dev_pass posted "the session reminder for $session_start was posted $lateness seconds after its time, by the alarm"
