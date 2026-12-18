# shellcheck shell=bash
# shellcheck disable=SC2034 # the results of the functions below (adb, serial, work, ...) are read by the scripts that source this file
# shellcheck disable=SC2154 # script_name, work, and the usage_* variables come from the script that sources this file
# Helpers of the scripts that drive an emulator from outside with the repository's adb
# (`mise run mt:reboot`, `mise run mt:update`; Phase 9.2). Sourced, never run: no shebang, no mise
# task. The caller sets `script_name` (for its messages) and `work` (a scratch directory it removes).
#
# What these scripts may touch, in one place: an EMULATOR only (`ro.kernel.qemu` is 1), found with the
# repository's adb (`$ANDROID_HOME/platform-tools/adb`, never one on PATH), chosen exactly as the
# `e2e` step chooses one, and stricter in one point: where `e2e` takes a named serial of a phone, these
# refuse it, since they install and reboot and an agent never does that to a phone. An emulator that
# already has the app is refused too (its data would be replaced). No signing input is ever read.
#
# Exit statuses of the scripts: 0 every step passed, 1 a step failed, 2 refused or not run.

app_id=com.infiniteroomlabs.yawta
steps_run=0
steps_failed=0
step_names=()

dev_refuse() { # <message>: not run
  echo "$script_name: $*" >&2
  exit 2
}

# dev_adb_path: sets $adb to the repository's adb.
dev_adb_path() {
  [ -n "${ANDROID_HOME:-}" ] || dev_refuse "ANDROID_HOME is not set; run it as 'mise run <task>'"
  local sdk=$ANDROID_HOME
  if command -v cygpath >/dev/null 2>&1; then sdk=$(cygpath -u "$sdk"); fi
  adb="$sdk/platform-tools/adb"
  "$adb" version >/dev/null 2>&1 </dev/null || dev_refuse "the repository's adb ($sdk/platform-tools) does not run; install the SDK with 'mise run sdk'"
}

# ad <adb arguments...>: the chosen device's adb, standard input closed (an `adb shell` that read a
# script's own input would swallow the rest of it), and Git Bash's rewriting of device paths such as
# /data/local/tmp into Windows paths switched off for this one call. A path of THIS machine given to
# adb goes through dev_local.
ad() {
  MSYS_NO_PATHCONV=1 "$adb" -s "$serial" "$@" </dev/null
}

# dev_local <path>: a path of this machine in the spelling a native Windows adb reads (C:/Users/...);
# as it is where there is no cygpath.
dev_local() {
  if command -v cygpath >/dev/null 2>&1; then cygpath -m "$1"; else printf '%s\n' "$1"; fi
}

# a <adb arguments...>: ad, with the carriage returns Windows adb adds removed.
a() {
  ad "$@" | tr -d '\r'
}

# a_to <file> <adb arguments...>: the same, into a file (a large dump is read from a file, never
# through a pipe that a reader can close early).
a_to() {
  local file=$1
  shift
  ad "$@" >"$file.raw" || {
    rm -f "$file.raw"
    return 1
  }
  tr -d '\r' <"$file.raw" >"$file"
  rm -f "$file.raw"
}

# dev_pick <serial or empty>: sets $serial to the one emulator to use, or refuses (exit 2).
dev_pick() {
  local named=$1 listing this state candidates=() other
  listing=$(MSYS_NO_PATHCONV=1 "$adb" devices </dev/null | tr -d '\r') || dev_refuse "the repository's adb could not list devices"
  while read -r this state _; do
    [ -n "$this" ] || continue
    [ "$this" != List ] || continue
    if [ "$state" != device ]; then
      echo "$script_name: not using $this: adb reports it as '$state'."
      continue
    fi
    if [ -n "$named" ] && [ "$this" != "$named" ]; then continue; fi
    other=$(MSYS_NO_PATHCONV=1 "$adb" -s "$this" shell getprop ro.kernel.qemu </dev/null | tr -d '\r') || other=""
    if [ "$other" != 1 ]; then
      echo "$script_name: not using $this: it is not an emulator. These scripts install, restart, and remove the app, and never do that to a phone, a named serial included."
      continue
    fi
    candidates+=("$this")
  done <<<"$listing"
  if [ "${#candidates[@]}" -eq 0 ]; then
    if [ -n "$named" ]; then dev_refuse "--serial $named is not a usable emulator that adb lists (nothing was changed)"; fi
    dev_refuse "adb lists no usable emulator: boot one (CLAUDE.md, Gotchas: the managed device's definition, read-only, with no window) and run again (nothing was changed)"
  fi
  if [ "${#candidates[@]}" -gt 1 ]; then
    dev_refuse "adb lists more than one emulator (${candidates[*]}): name one with --serial (nothing was changed)"
  fi
  serial=${candidates[0]}
  if [ -n "$(a shell pm path "$app_id" || true)" ]; then
    dev_refuse "$app_id is installed on $serial: its data would be replaced. Remove it by hand if it is yours to remove, or use another emulator (nothing was changed)"
  fi
}

# dev_epoch: the device's clock, in seconds since the epoch.
dev_epoch() { a shell date +%s; }

# --- steps ------------------------------------------------------------------------------------

dev_pass() { # <step> <detail>
  steps_run=$((steps_run + 1))
  step_names+=("$1")
  printf 'PASS  %-9s %s\n' "$1" "$2"
}

# dev_fail <step> <detail>: ends the run (the EXIT trap cleans up, records, and prints the verdict).
dev_fail() {
  steps_run=$((steps_run + 1))
  steps_failed=$((steps_failed + 1))
  step_names+=("$1")
  printf 'FAIL  %-9s %s\n' "$1" "$2"
  exit 1
}

# dev_record <results file> <line>: appends the line to a manual test's results file.
dev_record() {
  local file=$1
  mkdir -p "$(dirname "$file")"
  printf '%s\n' "$2" >>"$file"
}

dev_timestamp() { date -u +%Y-%m-%dT%H:%M:%SZ; }

# dev_version: the versionName the device holds for the app.
dev_version() {
  a_to "$work/package" shell dumpsys package "$app_id"
  awk -F= '/^ +versionName=/ { print $2; exit }' "$work/package"
}

# dev_alarm_ms: the time, in milliseconds, of the app's reminder alarm in the alarm manager, or
# nothing when it has none. `dumpsys alarm` prints "Alarm{<id> type <n> origWhen <ms> ... <package>}"
# and, on the next line, the tag with the action.
dev_alarm_ms() {
  a_to "$work/alarm" shell dumpsys alarm
  awk -v pkg="$app_id" '
    /Alarm\{/ {
      when = ""
      if (index($0, " " pkg "}") > 0 && match($0, /origWhen [0-9]+/)) when = substr($0, RSTART + 9, RLENGTH - 9)
      next
    }
    when != "" && index($0, "tag=") > 0 && index($0, pkg ".action.REMINDER") > 0 { print when; exit }
  ' "$work/alarm"
}

# dev_reminder_notice: "<start> <when in ms>" of the session reminder the app has posted, or nothing.
# `dumpsys notification --noredact` prints a record per notification; the app's reminder is the one
# of its channel `session_reminders`, with the start it was made for in the extras.
dev_reminder_notice() {
  a_to "$work/notices" shell dumpsys notification --noredact
  awk -v pkg="$app_id" '
    /NotificationRecord\(/ {
      if (start != "" && posted != "") { print start, posted; printed = 1; exit }
      inside = index($0, "pkg=" pkg " ") > 0 && index($0, "channel=session_reminders") > 0
      start = ""; posted = ""
      next
    }
    inside && /^ +when=/ { split($1, w, "[=/]"); posted = w[2] }
    inside && index($0, pkg ".extra.REMINDER_START=") > 0 {
      s = $0; sub(/.*REMINDER_START=String \(/, "", s); sub(/\).*/, "", s); start = s
    }
    END { if (!printed && start != "" && posted != "") print start, posted }
  ' "$work/notices"
}

# dev_find_file <path>: prints the path of an existing file: an absolute path as it is, a relative one
# first from the directory the task was started in (mise's MISE_ORIGINAL_CWD, as release-verify.sh
# reads a relative path), then from the repository root. Fails when there is none.
dev_find_file() {
  local path=$1 origin
  case "$path" in
  /* | [A-Za-z]:*)
    [ -f "$path" ] || return 1
    printf '%s\n' "$path"
    return 0
    ;;
  esac
  origin="${MISE_ORIGINAL_CWD:-$PWD}"
  if command -v cygpath >/dev/null 2>&1; then origin=$(cygpath -u "$origin"); fi
  if [ -f "$origin/$path" ]; then
    printf '%s\n' "$origin/$path"
  elif [ -f "$repo_root/$path" ]; then
    printf '%s\n' "$repo_root/$path"
  else
    return 1
  fi
}

# dev_blocked <step> <detail>: the step cannot be run here (no network, no root on this image, no
# apksigner); ends the run with status 2 and the result BLOCKED, never PASS.
dev_blocked() {
  steps_run=$((steps_run + 1))
  step_names+=("$1")
  blocked=1
  printf 'BLOCKED  %-9s %s\n' "$1" "$2"
  exit 2
}

# dev_root <commands>: runs the commands as root in the device's shell (an emulator image that gives
# `su`; the commands hold no single quote).
dev_root() { a shell "su 0 sh -c '$1'"; }

# dev_has_root: whether `su` gives root on this emulator.
dev_has_root() { [ "$(a shell su 0 id -u 2>/dev/null || true)" = 0 ]; }

# dev_version_code: the versionCode the device holds for the app.
dev_version_code() {
  a_to "$work/package" shell dumpsys package "$app_id"
  awk '/^ +versionCode=/ { sub(/versionCode=/, "", $1); print $1; exit }' "$work/package"
}

blocked=0
