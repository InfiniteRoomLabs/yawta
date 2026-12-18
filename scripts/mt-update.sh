#!/usr/bin/env -S usage bash
# MT-001 (a release installs over the previous release, and the app's data is intact) rehearsed on an
# emulator, with the real published APKs: `mise run mt:update`. Not part of the gate; run it by hand
# after a release is published, and before the next minor release (TESTING.md).
#
# What can and cannot be rehearsed without the release key (Phase 9.2):
#   - A build of this branch is signed with the debug key, so it cannot replace a published release:
#     the platform refuses (INSTALL_FAILED_UPDATE_INCOMPATIBLE). `--debug-apk` shows that refusal
#     once; it is the platform's check, and a reason the update must be tried with two published
#     releases, which share the owner's key.
#   - So this takes two PUBLISHED releases (the two newest, or --from and --to): downloads each
#     (`gh release download`, no other source), checks each against its .sha256 file and its signing
#     certificate against the repository variable YAWTA_CERT_SHA256 (read through `gh`, the same as
#     `mise run release:verify`; no signing input is read), installs the older, writes state into
#     its private files, installs the newer OVER it with `adb install -r`, and reads the state back.
#   - A release APK is not debuggable, so `run-as` cannot reach its files; the emulator image gives
#     root (`su`), which the script uses to write and read them. An image without root: BLOCKED.
#   - The state is written as files in the formats of the stores (spec section 6): an imported plan,
#     a progress file with a tapped set and a tracked value, and settings with reminders on and a
#     sets choice. The older version is then started once, so it reads them. They are not made by
#     tapping through the screens.
#   - Still a person's check on the phone: the phone's own package installer (the download in its
#     browser, the "Update" button, the allow-installs question), the owner's real data (never
#     read by an agent), and the release that is about to be tagged, which is not published, so not
#     installable here: run `mise run mt:update -- --from v<this> --to v<next>` once it is published.
#
# Steps (PASS or FAIL for each, stopping at the first FAIL; BLOCKED when the step cannot run here):
#   device    one emulator, without the app (refused otherwise)
#   download  both releases hold exactly yawta-<version>.apk and its .sha256
#   checksum  each APK matches its .sha256 file
#   signer    each APK verifies with apksigner and has the certificate the repository variable names
#   install   the older release installs, with the version name and code its tag gives
#   seed      the state is written, and the older version started once reads it
#   update    `adb install -r` of the newer release succeeds, and the version name and code are its
#   data      right after the update (the new version's update receiver may already have run), the
#             stored files are byte for byte what they were
#   launch    the new version starts, stays up, and the stored values are still there
#   refused   (only with --debug-apk) the debug build over the release build is refused
#   clean     the app is removed again, data included
#
# One line goes to the manual test's results file (runner=script; `--no-record` does not). An
# emulator only, never a phone; a named phone is refused. No keystore, no YAWTA_* input.
#
# Exit status: 0 every step passed; 1 a step failed, or `usage` itself refused the arguments (an
# unknown flag or a stray word); 2 refused (no emulator, a gate, a Gradle daemon, or another run busy
# on this machine, a bad value of a flag), not run, or BLOCKED.
#USAGE flag "--from <tag>" help="The older published release (default: the second newest)"
#USAGE flag "--to <tag>" help="The newer published release (default: the newest)"
#USAGE flag "--debug-apk <path>" help="Also show that this debug build cannot replace the release (the platform refuses a changed signing key); give it a higher version code than the release, or the refusal is a downgrade"
#USAGE flag "--serial <serial>" help="The emulator to use (adb's serial); a phone is refused even when named"
#USAGE flag "--dir <dir>" default="build/mt-001" help="Where the release files are downloaded, relative to the repository root; it must not exist, and it is removed at the end"
#USAGE flag "--results <file>" default="app/src/test/manual/MT-001-update-keeps-data.results" help="The results file to append the line to"
#USAGE flag "--no-record" help="Do not append a line to the results file"
#USAGE flag "--run <seconds>" default="10" help="How long each version runs before its files are read"
#USAGE flag "--poll <seconds>" default="5" help="Seconds between looks at the device (the script tests use a fraction of a second)"

# shellcheck disable=SC2154 # the usage_* variables are set by the usage shebang from the #USAGE lines above
set -Eeuo pipefail

script_name=mt-update
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"
# shellcheck source=lib/device.sh
source scripts/lib/device.sh
# shellcheck source=lib/release.sh
source scripts/lib/release.sh

repo_slug=InfiniteRoomLabs/yawta
cert_variable=YAWTA_CERT_SHA256 # the repository variable (a public digest), read with gh; never an environment input

[[ "${usage_run:-}" =~ ^[0-9]+(\.[0-9]+)?$ ]] || dev_refuse "--run must be a number of seconds"
[[ "${usage_poll:-}" =~ ^[0-9]+(\.[0-9]+)?$ ]] || dev_refuse "--poll must be a number of seconds"
debug_apk=""
if [ -n "${usage_debug_apk:-}" ]; then
  debug_apk=$(dev_find_file "$usage_debug_apk" || true)
  [ -f "$debug_apk" ] || dev_refuse "no APK at $usage_debug_apk (nothing was changed)"
fi
dir=$usage_dir
case "$dir" in /* | [A-Za-z]:*) ;; *) dir="$repo_root/$dir" ;; esac
[ ! -e "$dir" ] || dev_refuse "$usage_dir exists: remove it, or name another with --dir (nothing was changed)"
from_tag=${usage_from:-}
to_tag=${usage_to:-}
for tag in "$from_tag" "$to_tag"; do
  [ -z "$tag" ] || release_version "$tag" >/dev/null 2>&1 || dev_refuse "'$tag' is not a release tag: v<major>.<minor>.<patch>"
done
[ -n "$from_tag" ] || [ -z "$to_tag" ] || dev_refuse "--to needs --from (or give neither, for the two newest releases); nothing was changed"

made_dir=0
from_name=""
to_name=""
checksum=""
certificate=""
install_ok=""
data=""
work=$(mktemp -d)
state_files="plan/active.json datastore/progress.json datastore/settings.json"
data_dir=/data/data/$app_id

# results_line <PASS|FAIL|BLOCKED>: the line for the results file (dev_finish calls it after the clean step).
results_line() {
  printf '%s\n' "ts=$(dev_timestamp) test=MT-001 repo=yawta result=$1 version=${to_name:-unknown} build=release runner=script live=$steps_run failed=$steps_failed checksum=${checksum:-none} certificate=${certificate:-none} from=${from_name:-none} install=${install_ok:-none} to=${to_name:-none} data=${data:-none}$outcome note=\"emulator with the published releases; the phone's own installer and the owner's data stay a person's check\""
}

finish() {
  local status=$?
  trap - EXIT
  [ "$made_dir" -eq 0 ] || rm -rf "$dir"
  dev_finish "$status"
}

# Set before the device is looked at, so a refusal there removes the scratch directory too.
trap finish EXIT
dev_exclusive
dev_adb_path
dev_pick "${usage_serial:-}"
trap 'echo "$script_name: a command failed near line $LINENO" >&2' ERR
dev_pass device "$serial is an emulator without $app_id; adb server: $adb_server"

# --- download ------------------------------------------------------------------------------------
if [ -z "$to_tag" ]; then
  gh release list --repo "$repo_slug" --exclude-drafts --exclude-pre-releases --limit 2 --json tagName --jq '.[].tagName' >"$work/tags" 2>"$work/tags.err" ||
    dev_blocked download "gh could not list the releases (no network or no login?)"
  to_tag=$(sed -n 1p "$work/tags" | tr -d '\r')
  [ -n "$from_tag" ] || from_tag=$(sed -n 2p "$work/tags" | tr -d '\r')
fi
[ -n "$from_tag" ] || dev_fail download "there is no release older than $to_tag to update from"
release_version "$from_tag" >/dev/null 2>&1 || dev_fail download "'$from_tag' is not a release tag"
release_version "$to_tag" >/dev/null 2>&1 || dev_fail download "'$to_tag' is not a release tag"
release_version "$from_tag" 2>/dev/null
from_name=$release_version_name from_code=$release_version_code
release_version "$to_tag" 2>/dev/null
to_name=$release_version_name to_code=$release_version_code
[ "$from_code" -lt "$to_code" ] || dev_fail download "$from_tag is not older than $to_tag: an update goes to a higher version code"
# Only a published release, named or listed: a draft (a cancelled publish leaves one, and its files
# can still be replaced, docs/release.md) or a pre-release is not what a phone updates to.
for tag in "$from_tag" "$to_tag"; do
  unpublished=$(gh release view "$tag" --repo "$repo_slug" --json isDraft,isPrerelease --jq '.isDraft or .isPrerelease' 2>"$work/view.err" | tr -d '\r') ||
    dev_blocked download "gh could not read the release $tag (no network, no login, or no such release?)"
  [ "$unpublished" = false ] || dev_fail download "$tag is not a published release (a draft or a pre-release)"
done
made_dir=1
mkdir -p "$dir"
for pair in "$from_tag:$from_name" "$to_tag:$to_name"; do
  tag=${pair%%:*}
  name=${pair#*:}
  gh release download "$tag" --repo "$repo_slug" --pattern 'yawta-*' --dir "$dir/$tag" >"$work/download.out" 2>&1 ||
    dev_blocked download "gh could not download $tag (no network or no login?)"
  files=$(cd "$dir/$tag" && printf '%s ' *)
  [ "$files" = "yawta-$name.apk yawta-$name.apk.sha256 " ] ||
    dev_fail download "$tag holds '$files', not exactly yawta-$name.apk and yawta-$name.apk.sha256"
done
dev_pass download "$from_tag and $to_tag: each holds its APK and its .sha256 file"

# --- checksum and signer ---------------------------------------------------------------------------
for pair in "$from_tag:$from_name" "$to_tag:$to_name"; do
  tag=${pair%%:*}
  name=${pair#*:}
  (cd "$dir/$tag" && sha256sum --check --strict "yawta-$name.apk.sha256") >"$work/sum.out" 2>&1 || {
    cat "$work/sum.out"
    dev_fail checksum "yawta-$name.apk does not match its .sha256 file"
  }
  [ "$(tr -d '\r' <"$work/sum.out")" = "yawta-$name.apk: OK" ] || dev_fail checksum "the check of $tag printed more than one OK line"
done
checksum=ok
dev_pass checksum "both APKs match their .sha256 files"

expected=$(gh variable get "$cert_variable" --repo "$repo_slug" 2>/dev/null | tr -d '\r') ||
  dev_blocked signer "gh could not read the repository variable $cert_variable (no network or no login?)"
for pair in "$from_tag:$from_name" "$to_tag:$to_name"; do
  tag=${pair%%:*}
  name=${pair#*:}
  release_check_certificate "$dir/$tag/yawta-$name.apk" "$expected" >"$work/cert.out" 2>"$work/cert.err" || {
    if grep -q "no apksigner" "$work/cert.err"; then dev_blocked signer "no apksigner in the repository's SDK: run 'mise run sdk'"; fi
    tail -n 3 "$work/cert.err"
    dev_fail signer "$tag does not have the signing certificate the repository variable names"
  }
done
certificate=match
dev_pass signer "both APKs verify and carry the certificate the repository variable names"

# --- install and seed ------------------------------------------------------------------------------
from_apk="$dir/$from_tag/yawta-$from_name.apk"
to_apk="$dir/$to_tag/yawta-$to_name.apk"
dev_install "$(dev_local "$from_apk")" || {
  tr -d '\r' <"$work/install.out" | tail -n 3
  dev_fail install "adb install -R of $from_tag failed (a copy of the app there is never replaced)"
}
installed=1
first_install=$(dev_first_install)
[ "$(dev_version)" = "$from_name" ] && [ "$(dev_version_code)" = "$from_code" ] ||
  dev_fail install "the device holds version $(dev_version) ($(dev_version_code)), not $from_name ($from_code)"
install_ok=ok
dev_pass install "$from_tag installed: version name $from_name, version code $from_code"

dev_has_root || dev_blocked seed "this emulator image gives no root (su), and a release APK is not debuggable, so its files cannot be written or read; use an image whose adb can run su"
today=$(a shell date +%F)
cp app/src/androidTest/assets/e2e/values.plan.json "$work/plan.json"
printf '{"version":1,"plans":{"e2e-values":{"%s":{"items":{"squat":1},"values":{"squat":{"weight":45}}}}}}' "$today" >"$work/progress.json"
printf '{"version":1,"setsChoice":{"e2e-values":3},"timerSound":true,"remindersEnabled":true,"reminderLeadMinutes":15,"reminderPromptShown":true}' >"$work/settings.json"
for file in plan progress settings; do
  ad push "$(dev_local "$work/$file.json")" "/data/local/tmp/mt001-$file.json" >/dev/null 2>&1 || dev_fail seed "adb push failed"
done
uid=$(dev_root "stat -c %u $data_dir")
[[ "$uid" =~ ^[0-9]+$ ]] || dev_fail seed "the app's user id could not be read"
dev_root "mkdir -p $data_dir/files/plan $data_dir/files/datastore && cp /data/local/tmp/mt001-plan.json $data_dir/files/plan/active.json && cp /data/local/tmp/mt001-progress.json $data_dir/files/datastore/progress.json && cp /data/local/tmp/mt001-settings.json $data_dir/files/datastore/settings.json && chown -R $uid:$uid $data_dir/files && chmod -R go-rwx $data_dir/files && restorecon -R $data_dir/files >/dev/null 2>&1 && rm -f /data/local/tmp/mt001-plan.json /data/local/tmp/mt001-progress.json /data/local/tmp/mt001-settings.json" >/dev/null ||
  dev_fail seed "the state could not be written into the app's files"

# sums: the SHA-256 of each stored file, one line each, in a fixed order.
sums() {
  local file
  for file in $state_files; do
    dev_root "sha256sum $data_dir/files/$file" | awk '{ print $1 }'
  done
}

# run_app: starts the app and waits for its process, then lets it run for --run seconds.
run_app() {
  local pid=""
  a shell am start -n "$app_id/.ui.MainActivity" >/dev/null 2>&1 || return 1
  for _ in $(seq 1 40); do
    pid=$(a shell pidof "$app_id" || true)
    [ -z "$pid" ] || break
    sleep "$usage_poll"
  done
  [ -n "$pid" ] || return 1
  sleep "$usage_run"
}

run_app || dev_fail seed "the older version did not start"
before=$(sums)
[ "$(printf '%s\n' "$before" | wc -l | tr -d ' ')" -eq 3 ] || dev_fail seed "a stored file is missing after the older version ran"
dev_pass seed "a plan, a tapped set with a tracked value, and settings with reminders on are stored, and $from_name has read them"

# --- update ---------------------------------------------------------------------------------------
# The log is cleared first: a crash an earlier run left there is not the new version's.
ad logcat -c >/dev/null 2>&1 || true
ad install -r "$(dev_local "$to_apk")" >"$work/update.out" 2>&1 || {
  tr -d '\r' <"$work/update.out" | tail -n 3
  dev_fail update "adb install -r of $to_tag over $from_tag failed: not the same signing key, or not a higher version code"
}
[ "$(dev_version)" = "$to_name" ] && [ "$(dev_version_code)" = "$to_code" ] ||
  dev_fail update "after the update the device holds version $(dev_version) ($(dev_version_code)), not $to_name ($to_code)"
dev_pass update "$to_tag installed over $from_tag: version name $to_name, version code $to_code"

after=$(sums || true)
[ "$after" = "$before" ] || dev_fail data "the stored files are not what they were right after the update"
dev_pass data "the plan, the progress, and the settings are byte for byte what $from_name stored"

# --- launch ---------------------------------------------------------------------------------------
run_app || dev_fail launch "the new version did not start"
[ -n "$(a shell pidof "$app_id" || true)" ] || dev_fail launch "the new version is not running after $usage_run seconds"
a_to "$work/log" logcat -d
if awk -v pkg="$app_id" '/FATAL EXCEPTION/ { near = 4 } near > 0 { if (index($0, "Process: " pkg) > 0) found = 1; near-- } END { exit !found }' "$work/log"; then
  dev_fail launch "the new version crashed (a FATAL EXCEPTION of $app_id is in the log)"
fi
progress=$(dev_root "cat $data_dir/files/datastore/progress.json")
settings=$(dev_root "cat $data_dir/files/datastore/settings.json")
[[ "$progress" == *'"squat":1'* && "$progress" == *'"weight":45'* ]] ||
  dev_fail launch "the tapped set or the tracked value is gone from the progress file after $to_name ran"
[[ "$settings" == *'"remindersEnabled":true'* && "$settings" == *'"setsChoice":{"e2e-values":3}'* ]] ||
  dev_fail launch "the reminders switch or the sets choice is gone from the settings file after $to_name ran"
[ "$(dev_root "sha256sum $data_dir/files/plan/active.json" | awk '{ print $1 }')" = "$(printf '%s\n' "$before" | sed -n 1p)" ] ||
  dev_fail launch "the stored plan changed after $to_name ran"
data=intact
dev_pass launch "$to_name runs, and the tapped set, the tracked value, the settings, and the plan are all still there"

# --- refused --------------------------------------------------------------------------------------
if [ -n "$debug_apk" ]; then
  if ad install -r "$(dev_local "$debug_apk")" >"$work/debug.out" 2>&1; then
    dev_fail refused "a debug build replaced a release build: the platform did not check the signing key"
  fi
  if grep -q "INSTALL_FAILED_VERSION_DOWNGRADE" "$work/debug.out"; then
    dev_fail refused "the debug build was refused as a DOWNGRADE, which hides the signing key check: build it with a higher version code (mise run gradle -- :app:assembleDebug -Pyawta.versionCode=9000000)"
  fi
  grep -q "INSTALL_FAILED_UPDATE_INCOMPATIBLE" "$work/debug.out" ||
    dev_fail refused "the debug build was refused, but not for its signing key: $(tr -d '\r' <"$work/debug.out" | grep . | tail -n 1)"
  dev_pass refused "a debug build cannot replace the release build: INSTALL_FAILED_UPDATE_INCOMPATIBLE"
fi
