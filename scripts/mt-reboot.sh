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
# Exit status: 0 every step passed; 1 a step failed, or `usage` itself refused the arguments (an
# unknown flag or a stray word); 2 refused or not run (no emulator, more than one, the app already
# installed there, a gate, a Gradle daemon, or another run busy on this machine, no APK, a bad value
# of a flag).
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
version=unknown
restarted=""
seeded=""
lead_field=none
lateness=""
work=$(mktemp -d)

# results_line <PASS|FAIL>: the line for the results file (dev_finish calls it after the clean step).
results_line() {
  printf '%s\n' "ts=$(dev_timestamp) test=MT-004 repo=yawta result=$1 version=$version build=debug runner=script live=$steps_run failed=$steps_failed reminders=${seeded:-none} lead=$lead_field restarted=${restarted:-none} unlocked=not-needed reminder=${lateness:-none}${lateness:+s} opened=not-run restored=not-needed$outcome note=\"emulator; the lock screen, the tap on the notification, and a phone's own restart stay a person's check\""
}

finish() {
  local status=$?
  trap - EXIT
  dev_finish "$status"
}

# Set before the device is looked at, so a refusal there removes the scratch directory too.
trap finish EXIT
dev_exclusive
dev_adb_path
dev_pick "${usage_serial:-}"
trap 'echo "$script_name: a command failed near line $LINENO" >&2' ERR
dev_pass device "$serial is an emulator without $app_id; adb server: $adb_server"

# --- install -------------------------------------------------------------------------------------
dev_install "$(dev_local "$apk")" || {
  tr -d '\r' <"$work/install.out" | tail -n 3
  dev_fail install "adb install -R failed (a copy of the app there is never replaced)"
}
installed=1
first_install=$(dev_first_install)
version=$(dev_version)
# A value read from the device is data: each is checked against a pattern before it reaches $(( )),
# a test, a file of the app, or the tracked results file (bash evaluates a variable named in $(( ))
# as an expression, and an array subscript there runs a command substitution).
if ! [[ "$version" =~ ^[0-9A-Za-z.+-]{1,40}$ ]]; then
  version=invalid
  dev_fail install "the device reports a version name that is not one"
fi
a shell pm grant "$app_id" android.permission.POST_NOTIFICATIONS >/dev/null || dev_fail install "the notification permission was not granted"
dev_pass install "version $version installed, notifications allowed"

# --- seed ----------------------------------------------------------------------------------------
# Whole minutes on the device's own clock: the reminder is due at the start of a minute, so the
# alarm's time is exact and the posted notice's lateness is the platform's.
now_s=$(dev_epoch)
[[ "$now_s" =~ ^[0-9]{9,11}$ ]] || dev_fail seed "the device's clock did not answer a number of seconds"
due_s=$(((now_s / 60 + 1 + usage_minutes) * 60))
start_s=$((due_s + lead * 60))
session_start=$(a shell date -d "@$start_s" +%H:%M)
[[ "$session_start" =~ ^([01][0-9]|2[0-3]):[0-5][0-9]$ ]] || dev_fail seed "the device did not answer the session's start as HH:MM"
plan=$(<"$plan_template")
printf '%s\n' "${plan//@START@/"$session_start"}" >"$work/plan.json"
printf '{"version":1,"remindersEnabled":true,"reminderLeadMinutes":%s,"reminderPromptShown":true}' "$lead" >"$work/settings.json"
for file in plan settings; do
  ad push "$(dev_local "$work/$file.json")" "/data/local/tmp/mt004-$file.json" >/dev/null 2>&1 || dev_fail seed "adb push failed"
done
a shell "run-as $app_id sh -c 'mkdir -p files/plan files/datastore && cp /data/local/tmp/mt004-plan.json files/plan/active.json && cp /data/local/tmp/mt004-settings.json files/datastore/settings.json'" >/dev/null ||
  dev_fail seed "the files could not be written into the app's private directory (is this a debug build?)"
a shell rm -f /data/local/tmp/mt004-plan.json /data/local/tmp/mt004-settings.json >/dev/null || true
dev_pass seed "a plan with its session at $session_start, reminders on with a $lead minute lead: due in $((due_s - now_s)) seconds"
seeded=on lead_field=$lead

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
ad reboot >/dev/null 2>&1 || dev_fail restart "adb reboot failed"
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
[[ "$back_s" =~ ^[0-9]{9,11}$ ]] || dev_fail restart "the device's clock did not answer a number of seconds after the restart"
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
# What set it: this boot's broadcast history (it starts empty at each boot) must show BOOT_COMPLETED
# delivered to the app's receiver, and no clock or zone change delivered to it, which the same
# receiver acts on the same way (an emulator can get one from its network time after a boot).
dev_receiver_deliveries >"$work/deliveries"
grep -qx 'BOOT_COMPLETED DELIVERED' "$work/deliveries" ||
  dev_fail rearmed "the alarm is set again, but the broadcast history shows no BOOT_COMPLETED delivered to the app's SystemEventReceiver"
if grep -qE '^(TIME_SET|TIMEZONE_CHANGED) DELIVERED$' "$work/deliveries"; then
  dev_fail rearmed "a clock or time zone change reached the app's receiver in this boot too, so it cannot be told which broadcast set the alarm: run again"
fi
dev_pass rearmed "the boot completed broadcast reached the app's receiver, which set the alarm again, with the app not started"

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
[[ "$notice_when" =~ ^[0-9]{1,15}$ ]] || dev_fail posted "the reminder's time in the notification record is not a number of milliseconds"
lateness=$((notice_when / 1000 - due_s))
[ "$lateness" -ge 0 ] || dev_fail posted "the reminder was posted $((-lateness)) seconds BEFORE its time"
[ "$lateness" -le "$grace" ] || dev_fail posted "the reminder was posted $lateness seconds after its time (more than $grace)"
dev_pass posted "the session reminder for $session_start was posted $lateness seconds after its time, by the alarm"
