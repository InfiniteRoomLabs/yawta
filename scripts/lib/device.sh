# shellcheck shell=bash
# shellcheck disable=SC2034 # the results of the functions below (adb, serial, work, ...) are read by the scripts that source this file
# shellcheck disable=SC2154 # script_name, work, and the usage_* variables come from the script that sources this file
# Helpers of the scripts that drive an emulator from outside with the repository's adb
# (`mise run mt:reboot`, `mise run mt:update`; Phase 9.2). Sourced, never run: no shebang, no mise
# task. The caller sets `script_name` (for its messages) and `work` (a scratch directory it removes).
#
# What these scripts may touch, in one place: an EMULATOR only (`ro.kernel.qemu` is 1), found with the
# repository's adb (`$ANDROID_HOME/platform-tools/adb`, never one on PATH), chosen more strictly than
# the `e2e` step chooses (TESTING.md, "Scripts that drive an emulator"): a named phone is refused, an
# emulator that already has the app is refused (its data would be replaced), and more than one
# emulator needs `--serial`. No signing input is ever read.
#
# Exit statuses of the scripts: 0 every step passed, 1 a step failed, 2 refused or not run (a bad
# value of a flag the scripts check themselves; `usage`'s own argument errors end with 1).

app_id=com.infiniteroomlabs.yawta
steps_run=0
steps_failed=0
failed_step=""
failed_detail=""
blocked=0
lock_held=""
installed=0
first_install=""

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
  # Which adb server every call reaches, for the device step to name: a tunnel to another machine
  # is a port or an address these variables give, and when nothing listens there adb starts a
  # server of THIS machine on it, which lists this machine's devices (CLAUDE.md, Gotchas).
  if [ -n "${ADB_SERVER_SOCKET:-}" ]; then
    adb_server="the one ADB_SERVER_SOCKET names ($ADB_SERVER_SOCKET)"
  elif [ -n "${ANDROID_ADB_SERVER_ADDRESS:-}${ANDROID_ADB_SERVER_PORT:-}" ]; then
    adb_server="the one at ${ANDROID_ADB_SERVER_ADDRESS:-localhost}:${ANDROID_ADB_SERVER_PORT:-5037} (ANDROID_ADB_SERVER_ADDRESS or _PORT)"
  else
    adb_server="this machine's default (localhost:5037)"
  fi
}

# dev_exclusive: refuses (exit 2) while a gate, or a Gradle daemon (a gate's, or anyone's: the two
# cannot be told apart), runs for this user on THIS machine, or while another run of mt:reboot or
# mt:update holds the lock; otherwise takes the lock, which dev_finish releases. A gate's emulator is
# listed without the app until Gradle installs it, so the scripts would take it, install, seed, and
# restart it under the gate. Where pgrep is missing (Git Bash on Windows) the process check is
# skipped, and the script says so; the lock holds there too. It sees only this machine: a tunnel to
# another machine's adb server does not carry that machine's gate (TESTING.md).
dev_exclusive() {
  local lock=${TMPDIR:-/tmp}/yawta-device-scripts.lock entry pids owner busy=""
  if command -v pgrep >/dev/null 2>&1; then
    for entry in 'a gate:scripts/check\.sh|mise run check' 'a Gradle daemon:GradleDaemon|GradleWrapperMain'; do
      pids=$(pgrep -u "$(id -u)" -f -- "${entry#*:}" 2>/dev/null || true)
      if [ -n "$pids" ]; then busy="$busy ${entry%%:*}(${pids//$'\n'/,})"; fi
    done
    [ -z "$busy" ] || dev_refuse "${busy# } is running on this machine: one heavy thing at a time, and an emulator a gate uses is not for these scripts (nothing was changed)"
  else
    echo "$script_name: there is no pgrep here, so a gate or a Gradle daemon on this machine cannot be seen; make sure none is running"
  fi
  if ! mkdir "$lock" 2>/dev/null; then
    owner=$(cat "$lock/pid" 2>/dev/null || true)
    if [[ "$owner" =~ ^[0-9]+$ ]] && kill -0 "$owner" 2>/dev/null; then
      dev_refuse "another run of mt:reboot or mt:update (process $owner) is using this machine; wait for it (nothing was changed)"
    fi
    rm -rf "$lock"
    mkdir "$lock" 2>/dev/null || dev_refuse "the lock $lock could not be taken (nothing was changed)"
  fi
  printf '%s\n' "$$" >"$lock/pid"
  lock_held=$lock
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
  # The app's absence is believed only from a device that has finished booting and whose package
  # manager answers with the platform's own package in its list (a positive control): an adb error,
  # an empty answer, or a booting device's silence is a refusal, never "not installed".
  [ "$(a shell getprop sys.boot_completed 2>/dev/null || true)" = 1 ] ||
    dev_refuse "$serial has not finished booting (sys.boot_completed is not 1): wait for it and run again (nothing was changed)"
  a_to "$work/packages" shell pm list packages || dev_refuse "the package manager on $serial did not answer (nothing was changed)"
  grep -qx 'package:android' "$work/packages" ||
    dev_refuse "the package manager on $serial did not list the platform's own package, so its silence about $app_id means nothing (nothing was changed)"
  # A copy of another user, or one removed with its data kept, is a block of `dumpsys package` too.
  a_to "$work/package" shell dumpsys package "$app_id" || dev_refuse "the package manager on $serial did not answer (nothing was changed)"
  if grep -qx "package:$app_id" "$work/packages" || grep -qF "Package [$app_id]" "$work/package"; then
    dev_refuse "$app_id is installed on $serial: its data would be replaced. Remove it by hand if it is yours to remove, or use another emulator (nothing was changed)"
  fi
}

# dev_install <apk>: the first install of a run, into $work/install.out. `-R` has the platform refuse
# it when the app is there after all (a plain `adb install` replaces an app signed with the same key).
dev_install() { ad install -R "$1" >"$work/install.out" 2>&1; }

# dev_install_or_fail <step> <local apk> <message>: installs as dev_install does, or prints the end of adb's
# answer and fails <step> with <message>; then marks the app installed and reads its first install time.
dev_install_or_fail() {
  dev_install "$(dev_local "$2")" || {
    tr -d '\r' <"$work/install.out" | tail -n 3
    dev_fail "$1" "$3"
  }
  installed=1
  first_install=$(dev_first_install)
}

# dev_first_install: when the app the device holds was first installed (dumpsys package), or nothing.
dev_first_install() {
  a_to "$work/first" shell dumpsys package "$app_id" || return 0
  awk -F= '/^ +firstInstallTime=/ { print $2; exit }' "$work/first"
}

# dev_ours: whether the app the device holds is still the copy this run installed (its first
# install time, $first_install, read right after the install): the clean-up removes nothing else,
# since another emulator may hold the serial by then, or the app was installed again meanwhile.
dev_ours() { [ -n "${first_install:-}" ] && [ "$(dev_first_install)" = "$first_install" ]; }

# dev_epoch: the device's clock, in seconds since the epoch.
dev_epoch() { a shell date +%s; }

# --- steps ------------------------------------------------------------------------------------

dev_pass() { # <step> <detail>
  steps_run=$((steps_run + 1))
  printf 'PASS  %-9s %s\n' "$1" "$2"
}

# dev_fail <step> <detail>: ends the run (the EXIT trap cleans up, records, and prints the verdict).
dev_fail() {
  steps_run=$((steps_run + 1))
  steps_failed=$((steps_failed + 1))
  failed_step=$1 failed_detail=$2
  printf 'FAIL  %-9s %s\n' "$1" "$2"
  exit 1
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
    inside && /^ +when=/ { split($1, w, "[=/]"); posted = (w[2] ~ /^[0-9]+$/) ? w[2] : "not-a-number" }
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
  blocked=1
  failed_step=$1 failed_detail=$2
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


# dev_failed_at <step> <detail>: a step that failed in the clean-up or through the error trap: counts
# it and prints its FAIL line, as dev_fail does, but does not exit (the run is already ending).
dev_failed_at() {
  steps_run=$((steps_run + 1))
  steps_failed=$((steps_failed + 1))
  failed_step=$1 failed_detail=$2
  printf 'FAIL  %-9s %s\n' "$1" "$2"
}

# dev_outcome <status>: sets $outcome, the end of a results line: nothing on a pass; on a FAIL
# or BLOCKED, the step and why, in characters a results line holds (the detail can carry text the
# device gave). A run that ended through `set -e` (the error trap names a line, not a step) counts
# one failed step and prints a FAIL line, never `failed=0` and no FAIL line.
dev_outcome() {
  outcome=""
  [ "$1" -ne 0 ] || return 0
  [ -n "$failed_step" ] || dev_failed_at error "a command failed (the lines above name where)"
  outcome=" step=$failed_step detail=\"$(printf '%s' "$failed_detail" | tr -c 'A-Za-z0-9 .,:;()+=/_-' '_' | cut -c1-200)\""
}

# dev_finish <status>: the end of a run, called by the script's EXIT handler once it has cleared its
# trap and done what is its own (the script defines `results_line <result>`, which prints the
# line for its results file after `clean` has run, since the line counts that step). Removes the
# app when this run installed it and it is still this run's copy, removes the scratch directory and
# the lock, appends the line (unless --no-record), prints the verdict, and exits.
dev_finish() {
  local status=$1 result=PASS
  if [ "$installed" -eq 1 ]; then
    if ! dev_ours; then
      echo "$script_name: not removing $app_id from $serial: it is not the copy this run installed (first installed ${first_install:-at a time the device did not give}); look at it by hand" >&2
      if [ "$status" -eq 0 ]; then
        status=1
        dev_failed_at clean "the app there is not the copy this run installed"
      fi
    elif a uninstall "$app_id" >/dev/null 2>&1; then
      [ "$status" -ne 0 ] || dev_pass clean "the app is removed again"
    else
      echo "$script_name: the app could not be removed from $serial; remove it by hand" >&2
      if [ "$status" -eq 0 ]; then
        status=1
        dev_failed_at clean "the app could not be removed"
      fi
    fi
  fi
  rm -rf "$work"
  [ -z "$lock_held" ] || rm -rf "$lock_held"
  if [ "$status" -eq 2 ] && [ "$steps_run" -eq 0 ]; then exit 2; fi
  [ "$status" -eq 0 ] || result=FAIL
  [ "$blocked" -eq 0 ] || result=BLOCKED
  dev_outcome "$status"
  if [ "${usage_no_record:-}" = true ]; then
    echo "$script_name: --no-record: nothing was written to the results file"
  else
    mkdir -p "$(dirname "$usage_results")"
    results_line "$result" >>"$usage_results"
  fi
  echo "$script_name: $result ($steps_run steps, $steps_failed failed)"
  exit "$status"
}

# dev_receiver_deliveries: "<action> <state>" for each broadcast in the device's broadcast history
# (`dumpsys activity broadcasts history`, since this boot) that went to the app's SystemEventReceiver:
# a record names its action, and each receiver is a state line (DELIVERED, SKIPPED, ...) and then its name.
dev_receiver_deliveries() {
  a_to "$work/broadcasts" shell dumpsys activity broadcasts history || return 0
  awk -v name="name=$app_id.alerts.SystemEventReceiver" '
    /BroadcastRecord\{/ {
      action = ""
      if (match($0, /android\.intent\.action\.[A-Z_]+/)) action = substr($0, RSTART + 22, RLENGTH - 22)
      next
    }
    /^ +[A-Z_]+ scheduled / { state = $1; next }
    action != "" && index($0, name) > 0 { print action, state }
  ' "$work/broadcasts" | sort -u
}
