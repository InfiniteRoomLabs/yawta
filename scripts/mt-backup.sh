#!/usr/bin/env -S usage bash
# MT-006 (a backup and a restore keep what spec section 6 says and leave the rest out) on an emulator,
# driven from outside with the repository's adb: `mise run mt:backup`. The rule files
# (res/xml/data_extraction_rules.xml and backup_rules.xml) are read by the platform's backup manager, so
# only a real backup and a real restore show what they do (Phase 10); `BackupRulesTest` reads the same
# files on the JVM. Not part of the gate: run it by hand, on the second machine or here, before a
# release that touches the stores, the rule files, or the manifest (TESTING.md).
#
# What it uses: the emulator's own local backup transport (`com.android.localtransport`, with
# `backup_local_transport_parameters=is_encrypted=true`, as the platform's "Test backup and restore" page
# does: a phone with a screen lock), `bmgr backupnow`, an uninstall, and the install that follows (the platform restores the app's
# data from the transport when the app is installed again). The cloud transport of Google Play services
# and the device-to-device transport are not on the emulator image: the cloud-backup rules are the ones
# this shows, and the device-transfer section and the Android 11 file hold the same lists
# (`BackupRulesTest`); a transfer between two phones stays a person's look (MT-006).
#
# It prints PASS or FAIL for each step and stops at the first FAIL:
#   device    one emulator, without the app (refused otherwise; see scripts/lib/device.sh)
#   install   the debug APK installs, and the app is started once (an app in the stopped state is
#             "not allowed" to back up)
#   seed      the files of every kind the app can have are written into its own files (run-as; the
#             debug build is debuggable): the plan, the progress, and the settings, which a backup keeps;
#             the timer, the set-aside plan, the reset notice, and the three temporary files of an
#             interrupted write, which it leaves out. The SHA-256 of each kept file is read back
#   transport the local transport is selected and takes encrypted backups (BLOCKED when the image has none)
#   backup    `bmgr backupnow` of the app reports Success
#   restore   the app is removed (its data goes with it) and installed again; every kept file is back, byte
#             for byte, and every file that must not travel is not, and nothing else came back
#   launch    the restored app starts and stays up, sets nothing aside, and tells the user of no reset
#             (the restored stores were readable); the results are read from its files
#   clean     the app's backup set is taken out of the transport (`bmgr wipe`), the app is removed again, and the backup
#             manager is put back as it was
#
# It records one line in the manual test's results file (`--no-record` does not), with runner=script.
# It touches an emulator only, never a phone, and reads no signing input.
#
# Exit status: 0 every step passed; 1 a step failed, or `usage` itself refused the arguments (an
# unknown flag or a stray word); 2 refused or not run (no emulator, more than one, the app already
# installed there, a gate, a Gradle daemon, or another run busy on this machine, no APK, a bad value
# of a flag), or BLOCKED (no local transport on the image).
#USAGE flag "--serial <serial>" help="The emulator to use (adb's serial); a phone is refused even when named. Default: the one emulator adb lists"
#USAGE flag "--apk <path>" default="app/build/outputs/apk/debug/app-debug.apk" help="The debug APK to install (mise run gradle -- :app:assembleDebug)"
#USAGE flag "--results <file>" default="app/src/test/manual/MT-006-backup-and-restore.results" help="The results file to append the line to"
#USAGE flag "--no-record" help="Do not append a line to the results file"
#USAGE flag "--run <seconds>" default="10" help="How long the restored app runs before its files are read"
#USAGE flag "--poll <seconds>" default="5" help="Seconds between looks at the device (the script tests use a fraction of a second)"

# shellcheck disable=SC2154 # the usage_* variables are set by the usage shebang from the #USAGE lines above
set -Eeuo pipefail

script_name=mt-backup
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"
# shellcheck source=lib/device.sh
source scripts/lib/device.sh

[[ "${usage_poll:-}" =~ ^[0-9]+(\.[0-9]+)?$ ]] || dev_refuse "--poll must be a number of seconds"
[[ "${usage_run:-}" =~ ^[0-9]+(\.[0-9]+)?$ ]] || dev_refuse "--run must be a number of seconds"
apk=$(dev_find_file "$usage_apk" || true)
[ -f "$apk" ] || dev_refuse "no APK at $usage_apk: build it with 'mise run gradle -- :app:assembleDebug' (nothing was changed)"
plan_template=app/src/androidTest/assets/e2e/values.plan.json
[ -f "$plan_template" ] || dev_refuse "$plan_template is missing"

transport=com.android.localtransport/.LocalTransport
kept="plan/active.json datastore/progress.json datastore/settings.json"
# What must not travel: the timer (a transferred one could resume on another phone), the plan the app
# set aside, the reset notice, and the temporary files of an interrupted write (their names cannot be
# written as a rule: a path takes no wildcard).
left_out="datastore/timer.json plan/active.json.bad datastore/reset plan/active-123.json.tmp datastore/progress.json.tmp datastore/settings.json.tmp"
version=unknown
kept_back=0
left_behind=0
undo=()
# 1 once the transport step has selected the local transport: from then on a backup set of the app may be in it.
wipe=0
work=$(mktemp -d)

# results_line <PASS|FAIL>: the line for the results file (dev_finish calls it after the clean step).
results_line() {
  printf '%s\n' "ts=$(dev_timestamp) test=MT-006 repo=yawta result=$1 version=$version build=debug runner=script live=$steps_run failed=$steps_failed transport=local kept=$kept_back left_out=$left_behind$outcome note=\"emulator, the local transport, the cloud-backup rules; the cloud transport, a transfer between two phones, and the owner's data stay a person's check\""
}

# put_back: takes this run's backup set out of the local transport, then puts the backup manager back as it was found (what the
# transport step changed). The set goes first and by itself (`bmgr wipe <transport> <package>`): the set of a run that was
# left in the transport, with the manager enabled, restored seeded data into the next install on that emulator (Phase 10 QA-3).
# Nothing else of the transport is touched by it. `bmgr enable false`, which puts back a manager that was disabled, wipes the
# whole transport, but a disabled manager takes no backups and the image starts disabled and empty, so little else is in it;
# a manager that was enabled is never turned off.
put_back() {
  if [ "$wipe" = 1 ]; then
    a shell bmgr wipe "$transport" "$app_id" >/dev/null 2>&1 ||
      echo "$script_name: could not wipe the backup set of $app_id from $transport on $serial; the next install there may restore seeded data" >&2
  fi
  local step
  for step in ${undo[@]+"${undo[@]}"}; do
    a shell "$step" >/dev/null 2>&1 || echo "$script_name: could not undo '$step' on $serial; look at it by hand" >&2
  done
}

finish() {
  local status=$?
  trap - EXIT
  if [ "${#undo[@]}" -gt 0 ] || [ "$wipe" = 1 ]; then put_back; fi
  dev_finish "$status"
}

# Set before the device is looked at, so a refusal there removes the scratch directory too.
trap finish EXIT
dev_exclusive
dev_adb_path
dev_pick "${usage_serial:-}"
trap 'echo "$script_name: a command failed near line $LINENO" >&2' ERR
dev_pass device "$serial is an emulator without $app_id; adb server: $adb_server"

# run_as <commands>: the commands in the app's own directory, as the app (the debug build is debuggable).
run_as() { a shell "run-as $app_id sh -c '$1'"; }

# files_of_app: the regular files under files/, one path each, relative to files/, sorted; every line
# is checked, since a device's text is data.
files_of_app() {
  local line
  run_as 'cd files && find . -type f | sort' >"$work/files.raw" || return 1
  while IFS= read -r line; do
    [ -n "$line" ] || continue
    [[ "$line" =~ ^\./[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+)*$ ]] || return 1
    printf '%s\n' "${line#./}"
  done <"$work/files.raw"
}

# digest_of <path under files/>: its SHA-256, or nothing; checked to be 64 hex digits.
digest_of() {
  local out
  out=$(run_as "sha256sum files/$1" 2>/dev/null | awk '{ print $1; exit }') || return 1
  [[ "$out" =~ ^[0-9a-f]{64}$ ]] || return 1
  printf '%s\n' "$out"
}

# --- install -------------------------------------------------------------------------------------
dev_install_or_fail install "$apk" "adb install -R failed (a copy of the app there is never replaced)"
version=$(dev_version)
if ! [[ "$version" =~ ^[0-9A-Za-z.+-]{1,40}$ ]]; then
  version=invalid
  dev_fail install "the device reports a version name that is not one"
fi
# An app that was never started is in the stopped state, and the backup manager refuses it ("Backup
# is not allowed"); the seed below is written after the first start, so the app never sees it as
# something to read or set aside before the backup.
# start_app: starts the app and waits for its process.
start_app() {
  local pid=""
  a shell am start -n "$app_id/.ui.MainActivity" >/dev/null 2>&1 || return 1
  for _ in $(seq 1 40); do
    pid=$(a shell pidof "$app_id" || true)
    [[ "$pid" =~ ^[0-9]+( [0-9]+)*$ ]] && return 0
    sleep "$usage_poll"
  done
  return 1
}
start_app || dev_fail install "the app did not start"
dev_pass install "version $version installed and started once"

# --- seed ----------------------------------------------------------------------------------------
today=$(a shell date +%F)
[[ "$today" =~ ^20[0-9]{2}-[01][0-9]-[0-3][0-9]$ ]] || dev_fail seed "the device did not answer today's date as yyyy-mm-dd"
cp "$plan_template" "$work/plan.json"
printf '{"version":1,"plans":{"e2e-values":{"%s":{"items":{"squat":1},"values":{"squat":{"weight":45}}}}}}' "$today" >"$work/progress.json"
printf '{"version":1,"setsChoice":{"e2e-values":3},"remindersEnabled":true,"reminderLeadMinutes":15,"reminderPromptShown":true,"lastReminder":{"date":"2026-12-17","start":"18:00","label":"Lift"}}' >"$work/settings.json"
printf '{"version":1,"timer":{"label":"Rest","seconds":60,"endsAtElapsedMs":99999999,"bootCount":1}}' >"$work/timer.json"
for file in plan progress settings timer; do
  ad push "$(dev_local "$work/$file.json")" "/data/local/tmp/mt006-$file.json" >/dev/null 2>&1 || dev_fail seed "adb push failed"
done
# Each file that must not travel holds readable content, so that a restore of one would be a restore of
# something the app could read, and each has a name no rule lists but an include list leaves out.
run_as 'mkdir -p files/plan files/datastore && cd files
  cp /data/local/tmp/mt006-plan.json plan/active.json && cp /data/local/tmp/mt006-plan.json plan/active.json.bad && cp /data/local/tmp/mt006-plan.json plan/active-123.json.tmp
  cp /data/local/tmp/mt006-progress.json datastore/progress.json && cp /data/local/tmp/mt006-progress.json datastore/progress.json.tmp
  cp /data/local/tmp/mt006-settings.json datastore/settings.json && cp /data/local/tmp/mt006-settings.json datastore/settings.json.tmp
  cp /data/local/tmp/mt006-timer.json datastore/timer.json && : > datastore/reset' >/dev/null ||
  dev_fail seed "the files could not be written into the app's private directory (is this a debug build?)"
a shell rm -f /data/local/tmp/mt006-plan.json /data/local/tmp/mt006-progress.json /data/local/tmp/mt006-settings.json /data/local/tmp/mt006-timer.json >/dev/null || true
declare -A sum_before
for path in $kept; do
  sum_before[$path]=$(digest_of "$path" || true)
  [ -n "${sum_before[$path]}" ] || dev_fail seed "the digest of $path could not be read"
done
files_of_app >"$work/seeded" || dev_fail seed "the app's files could not be listed"
for path in $kept $left_out; do
  grep -qxF "$path" "$work/seeded" || dev_fail seed "$path is not there after the seed, so its absence after a restore would prove nothing"
done
dev_pass seed "$(wc -w <<<"$kept" | tr -d ' ') files a backup keeps and $(wc -w <<<"$left_out" | tr -d ' ') it must leave out are in the app's files"

# --- transport -----------------------------------------------------------------------------------
a_to "$work/transports" shell bmgr list transports || dev_fail transport "bmgr did not list the transports"
grep -qF "$transport" "$work/transports" ||
  dev_blocked transport "this emulator image has no local backup transport ($transport), so a backup cannot be taken here"
was_enabled=$(a shell bmgr enabled | tr -d '\r' || true)
case "$was_enabled" in
*"currently enabled"*) ;;
*"currently disabled"*) undo+=("bmgr enable false") ;;
*) dev_fail transport "bmgr did not say whether the backup manager is enabled" ;;
esac
was_params=$(a shell settings get secure backup_local_transport_parameters || true)
if [ "$was_params" = null ]; then
  undo+=("settings delete secure backup_local_transport_parameters")
elif [[ "$was_params" =~ ^[A-Za-z0-9_=,.-]{1,200}$ ]]; then
  undo+=("settings put secure backup_local_transport_parameters $was_params")
else
  dev_fail transport "the backup manager's local transport parameters are not text this script puts back"
fi
selected=$(grep -E '^ +\* ' "$work/transports" | head -n 1 | tr -d ' *' || true)
if [ "$selected" != "$transport" ]; then
  if [[ "$selected" =~ ^[A-Za-z0-9._/$-]{1,120}$ ]]; then undo+=("bmgr transport $selected"); fi
fi
wipe=1
a shell bmgr enable true >/dev/null || dev_fail transport "bmgr enable true failed"
a shell settings put secure backup_local_transport_parameters is_encrypted=true >/dev/null || dev_fail transport "the local transport could not be told to encrypt"
selection=$(a shell bmgr transport "$transport" || true)
[[ "$selection" == *"Selected transport"* ]] || dev_fail transport "bmgr did not select the local transport"
dev_pass transport "the local transport takes encrypted backups"

# --- backup --------------------------------------------------------------------------------------
a_to "$work/backup" shell bmgr backupnow "$app_id" || dev_fail backup "bmgr backupnow failed"
grep -qxF "Package $app_id with result: Success" "$work/backup" ||
  dev_fail backup "bmgr did not report Success for the app: $(grep -F "Package $app_id" "$work/backup" | tail -n 1 | tr -c 'A-Za-z0-9 .,:;()/_-' '_' | cut -c1-160)"
dev_pass backup "bmgr backupnow of the app: Success"

# --- restore -------------------------------------------------------------------------------------
installed=0
a uninstall "$app_id" >/dev/null 2>&1 || dev_fail restore "the app could not be removed before the restore"
dev_install_or_fail restore "$apk" "adb install -R failed after the removal"
# The platform restores the data during the install; the kept plan is what shows that it has.
for _ in $(seq 1 12); do
  files_of_app >"$work/restored" 2>/dev/null && grep -qxF plan/active.json "$work/restored" && break
  sleep "$usage_poll"
done
files_of_app >"$work/restored" || dev_fail restore "the app's files could not be listed after the restore"
for path in $kept; do
  grep -qxF "$path" "$work/restored" || dev_fail restore "$path was not restored"
  [ "$(digest_of "$path" || true)" = "${sum_before[$path]}" ] || dev_fail restore "$path came back changed"
  kept_back=$((kept_back + 1))
done
for path in $left_out; do
  if grep -qxF "$path" "$work/restored"; then dev_fail restore "$path came back, and must not travel"; fi
  left_behind=$((left_behind + 1))
done
# Nothing else: the app has not been started since the install, so nothing it makes by itself (the profile installer's `profileInstalled`, for one) exists yet, and an archive made under these rules holds only the three kept files (looked at on an emulator, Phase 10).
for path in $kept; do printf '%s\n' "$path"; done >"$work/expected"
extra=$(grep -vxFf "$work/expected" "$work/restored" || true)
[ -z "$extra" ] || dev_fail restore "files came back that no rule names: $(printf '%s' "$extra" | tr '\n' ' ' | cut -c1-160)"
dev_pass restore "$kept_back files are back byte for byte, $left_behind did not travel, and nothing else came back"

# --- launch --------------------------------------------------------------------------------------
start_app || dev_fail launch "the restored app did not start"
sleep "$usage_run"
pid=$(a shell pidof "$app_id" || true)
[[ "$pid" =~ ^[0-9]+( [0-9]+)*$ ]] || dev_fail launch "the restored app is not running after $usage_run seconds"
files_of_app >"$work/after" || dev_fail launch "the app's files could not be listed after it ran"
if grep -qxF datastore/reset "$work/after"; then dev_fail launch "the app wrote its reset notice: a restored store was unreadable"; fi
if grep -qxF plan/active.json.bad "$work/after"; then dev_fail launch "the app set the restored plan aside: it was unreadable"; fi
grep -qxF plan/active.json "$work/after" || dev_fail launch "the restored plan is gone after the app ran"
dev_pass launch "the restored app runs, set no plan aside, and reset no store"
