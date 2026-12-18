# shellcheck shell=bash
# shellcheck disable=SC2154 # out, err, status, t, repo, and the made-up values come from scripts/tests/run.sh and lib.sh
# Tests of scripts/mt-update.sh (MT-001 on an emulator): against the fake adb
# (scripts/tests/fakes/adb) and the fake gh, whose `release download` copies the release files a
# test made up. Nothing reaches GitHub or a device; the made-up releases are text files.

# release_asset <tag> [signer]: the two files a release holds, a made-up APK and its .sha256.
release_asset() {
  local name=${1#v} d="$t/gh/downloads/$1"
  mkdir -p "$d"
  printf 'version=%s\nsigner=%s\n' "$name" "${2:-owner}" >"$d/yawta-$name.apk"
  (cd "$d" && sha256sum "yawta-$name.apk" >"yawta-$name.apk.sha256")
}

# update_setup [<device spec>...]: a device that behaves, two published releases signed alike, the
# answers gh gives, an APK that apksigner accepts, and a copy of the repository.
update_setup() {
  adb_setup "${@:-emulator-5554:device:1}"
  fake_sdk
  apksigner_ok "$digest_lower"
  release_asset v0.7.0
  release_asset v0.7.1
  gh_rule "release list --repo InfiniteRoomLabs/yawta --exclude-drafts --exclude-pre-releases --limit 2 *" 0 'v0.7.1\nv0.7.0\n'
  gh_rule "release view v0.7.[01] --repo InfiniteRoomLabs/yawta --json isDraft,isPrerelease --jq *" 0 'false\n'
  gh_rule "release download v0.7.0 --repo InfiniteRoomLabs/yawta --pattern yawta-* --dir *" 0 -
  gh_rule "release download v0.7.1 --repo InfiniteRoomLabs/yawta --pattern yawta-* --dir *" 0 -
  gh_rule "variable get YAWTA_CERT_SHA256 --repo InfiniteRoomLabs/yawta" 0 "$digest_keytool\\n"
  own_repo
}

update_run() {
  run_script mt-update --dir "$t/dl" --results "$t/results" --poll 0.01 --run 0 "$@"
}

test_happy_the_newest_release_installs_over_the_one_before_and_the_data_is_intact() {
  update_setup
  update_run
  expect_status 0
  expect_out "PASS  device    emulator-5554 is an emulator without com.infiniteroomlabs.yawta"
  expect_out "PASS  download  v0.7.0 and v0.7.1: each holds its APK and its .sha256 file"
  expect_out "PASS  checksum  both APKs match their .sha256 files"
  expect_out "PASS  signer    both APKs verify and carry the certificate the repository variable names"
  expect_out "PASS  install   v0.7.0 installed: version name 0.7.0, version code 7000"
  expect_out "PASS  seed"
  expect_out "PASS  update    v0.7.1 installed over v0.7.0: version name 0.7.1, version code 7001"
  expect_out "PASS  data      the plan, the progress, and the settings are byte for byte what 0.7.0 stored"
  expect_out "PASS  launch    0.7.1 runs"
  expect_out "PASS  clean"
  expect_out "mt-update: PASS (10 steps, 0 failed)"
  expect_no_out "FAIL"
  # The older version went in first and the newer one over it, with -r, from the downloaded files.
  fake_calls adb
  # (the path is spelled as the system spells it, so the match is on its tail)
  if [[ "$calls" == *"emulator-5554 install "*"/dl/v0.7.0/yawta-0.7.0.apk"*"emulator-5554 install -r "*"/dl/v0.7.1/yawta-0.7.1.apk"* ]]; then note_assert; else note_failure "the older release is not installed first and the newer one over it with -r: ${calls:0:400}"; fi
  expect_call adb "-s emulator-5554 uninstall com.infiniteroomlabs.yawta"
  slurp "$t/results" line
  expect_in "$line" "test=MT-001 repo=yawta result=PASS version=0.7.1 build=release runner=script live=10 failed=0 checksum=ok certificate=match from=0.7.0 install=ok to=0.7.1 data=intact"
  # What it downloaded is gone again, and gh was asked for the releases and the variable and nothing else.
  expect_no_path "$t/dl"
  fake_calls gh
  expect_not_in "$calls" "release create" "gh calls"
  expect_not_in "$calls" "secret" "gh calls"
}

test_happy_named_tags_need_no_list_of_releases() {
  update_setup
  update_run --from v0.7.0 --to v0.7.1
  expect_status 0
  expect_no_call gh "release list"
  expect_out "mt-update: PASS"
}

test_happy_a_debug_build_over_the_release_is_refused_for_its_key() {
  update_setup
  printf 'version=0.0.0-dev\nsigner=debug\n' >"$t/debug.apk"
  update_run --debug-apk "$t/debug.apk"
  expect_status 0
  expect_out "PASS  refused   a debug build cannot replace the release build: INSTALL_FAILED_UPDATE_INCOMPATIBLE"
  expect_out "mt-update: PASS (11 steps, 0 failed)"
}

test_sad_a_debug_build_that_replaced_the_release_fails() {
  update_setup
  printf 'version=0.0.0-dev\nsigner=owner\n' >"$t/debug.apk"
  update_run --debug-apk "$t/debug.apk"
  expect_status 1
  expect_out "FAIL  refused   a debug build replaced a release build"
}

test_sad_an_apk_that_does_not_match_its_checksum_file_fails_checksum() {
  update_setup
  printf 'tampered\n' >>"$t/gh/downloads/v0.7.1/yawta-0.7.1.apk"
  update_run
  expect_status 1
  expect_out "FAIL  checksum  yawta-0.7.1.apk does not match its .sha256 file"
  expect_no_call adb "install"
  expect_no_path "$t/dl"
}

test_sad_a_release_without_its_checksum_file_fails_download() {
  update_setup
  rm -f "$t/gh/downloads/v0.7.0/yawta-0.7.0.apk.sha256"
  update_run
  expect_status 1
  expect_out "FAIL  download  v0.7.0 holds 'yawta-0.7.0.apk ', not exactly yawta-0.7.0.apk and yawta-0.7.0.apk.sha256"
}

test_sad_a_certificate_other_than_the_variable_fails_signer() {
  update_setup
  # The first matching rule wins, so the answers of update_setup go: start the rules over.
  : >"$t/gh/rules"
  gh_rule "release list --repo InfiniteRoomLabs/yawta --exclude-drafts --exclude-pre-releases --limit 2 *" 0 'v0.7.1\nv0.7.0\n'
  gh_rule "release view * --repo InfiniteRoomLabs/yawta --json isDraft,isPrerelease --jq *" 0 'false\n'
  gh_rule "release download * --repo InfiniteRoomLabs/yawta *" 0 -
  gh_rule "variable get YAWTA_CERT_SHA256 --repo InfiniteRoomLabs/yawta" 0 "$digest_other\\n"
  update_run
  expect_status 1
  expect_out "FAIL  signer    v0.7.0 does not have the signing certificate the repository variable names"
  expect_no_call adb "install"
}

test_sad_an_update_that_wipes_the_data_fails_data() {
  update_setup
  adb_flag update-wipes-data
  update_run
  expect_status 1
  expect_out "PASS  update"
  expect_out "FAIL  data      the stored files are not what they were right after the update"
  slurp "$t/results" line
  expect_in "$line" "result=FAIL"
  expect_call adb "uninstall"
}

test_sad_a_new_version_that_resets_the_progress_fails_launch() {
  update_setup
  adb_flag reset-data-on-start
  update_run
  expect_status 1
  expect_out "FAIL  launch    the tapped set or the tracked value is gone from the progress file after 0.7.1 ran"
}

test_sad_a_new_version_that_crashes_fails_launch() {
  update_setup
  printf 'E AndroidRuntime: FATAL EXCEPTION: main\nE AndroidRuntime: Process: com.infiniteroomlabs.yawta, PID: 4242\n' >"$t/adb/crash-after-update"
  update_run
  expect_status 1
  expect_out "FAIL  launch    the new version crashed (a FATAL EXCEPTION of com.infiniteroomlabs.yawta is in the log)"
}

test_edge_a_crash_of_another_app_is_not_this_ones() {
  update_setup
  printf 'E AndroidRuntime: FATAL EXCEPTION: main\nE AndroidRuntime: Process: com.example.other, PID: 99\n' >"$t/adb/crash-after-update"
  update_run
  expect_status 0
  expect_out "mt-update: PASS"
}

test_sad_an_image_without_root_is_blocked_and_nothing_stays_installed() {
  update_setup
  adb_flag no-root
  update_run
  expect_status 2
  expect_out "BLOCKED  seed      this emulator image gives no root"
  expect_no_out "PASS  seed"
  expect_call adb "uninstall"
  slurp "$t/results" line
  expect_in "$line" "result=BLOCKED"
}

test_sad_a_failed_download_is_blocked_before_the_device_changes() {
  update_setup
  : >"$t/gh/rules"
  gh_rule "release list *" 0 'v0.7.1\nv0.7.0\n'
  gh_rule "release view *" 0 'false\n'
  gh_rule "release download * --dir *" 1 -
  update_run
  expect_status 2
  expect_out "BLOCKED  download  gh could not download v0.7.0 (no network or no login?)"
  expect_no_call adb "install"
  expect_no_path "$t/dl"
}

test_sad_no_older_release_is_nothing_to_update_from() {
  update_setup
  : >"$t/gh/rules"
  gh_rule "release list *" 0 'v0.1.0\n'
  update_run
  expect_status 1
  expect_out "FAIL  download  there is no release older than v0.1.0 to update from"
}

test_raging_the_older_tag_must_be_older() {
  update_setup
  update_run --from v0.7.1 --to v0.7.0
  expect_status 1
  expect_out "FAIL  download  v0.7.1 is not older than v0.7.0"
  expect_no_call adb "install"
}

test_raging_a_tag_that_is_not_a_release_tag_is_refused_before_anything_runs() {
  update_setup
  update_run --from latest
  expect_status 2
  expect_err "'latest' is not a release tag"
  expect_no_calls adb
  expect_no_calls gh
}

test_sad_an_existing_download_directory_is_refused_and_kept() {
  update_setup
  mkdir -p "$t/dl"
  printf 'mine\n' >"$t/dl/keep"
  update_run
  expect_status 2
  expect_err "exists: remove it"
  expect_file "$t/dl/keep"
  expect_no_calls adb
}

test_sad_a_phone_is_refused_even_when_named() {
  update_setup PHONE0000SERIAL:device:0
  update_run --serial PHONE0000SERIAL
  expect_status 2
  expect_err "--serial PHONE0000SERIAL is not a usable emulator that adb lists"
  expect_device_untouched PHONE0000SERIAL
  expect_no_calls gh
}

test_sad_an_emulator_that_has_the_app_is_refused_and_keeps_it() {
  update_setup
  : >"$t/adb/installed"
  update_run
  expect_status 2
  expect_err "is installed on emulator-5554: its data would be replaced"
  expect_device_untouched emulator-5554
  expect_file "$t/adb/installed"
  expect_no_calls gh
}

test_raging_no_signing_input_is_read_and_the_environment_digest_is_ignored() {
  update_setup
  signing_env
  # The digest the repository variable holds is the one that counts; a different one in the
  # environment (where release-build.sh reads its own) must change nothing.
  export YAWTA_CERT_SHA256="$digest_other"
  update_run
  expect_status 0
  fake_calls adb
  local secret
  for secret in "${secret_values[@]}"; do
    expect_no_call adb "$secret"
    expect_no_call gh "$secret"
  done
  slurp "$t/results" line
  expect_not_in "$line" "$made_up_store_password" "the results line"
}

test_raging_a_copy_that_appears_before_the_first_install_is_neither_replaced_nor_removed() {
  update_setup
  adb_flag appears-on-install
  update_run
  expect_status 1
  expect_out "FAIL  install   adb install -R of v0.7.0 failed (a copy of the app there is never replaced)"
  expect_no_call adb "uninstall"
  expect_no_call adb "shell su"
  expect_file "$t/adb/installed"
}

test_happy_the_two_newest_are_listed_without_drafts_and_pre_releases() {
  update_setup
  update_run
  expect_status 0
  expect_call gh "release list --repo InfiniteRoomLabs/yawta --exclude-drafts --exclude-pre-releases --limit 2"
  expect_call gh "release view v0.7.0 --repo InfiniteRoomLabs/yawta --json isDraft,isPrerelease"
  expect_call gh "release view v0.7.1 --repo InfiniteRoomLabs/yawta --json isDraft,isPrerelease"
}

test_sad_a_named_tag_that_is_a_draft_or_a_pre_release_is_not_taken_for_a_published_one() {
  update_setup
  # The first matching rule wins: v0.7.1 is a draft (or a pre-release) here.
  : >"$t/gh/rules"
  gh_rule "release view v0.7.0 *" 0 'false\n'
  gh_rule "release view v0.7.1 *" 0 'true\n'
  update_run --from v0.7.0 --to v0.7.1
  expect_status 1
  expect_out "FAIL  download  v0.7.1 is not a published release (a draft or a pre-release)"
  expect_no_call gh "release download"
  expect_no_call adb "install"
  expect_no_path "$t/dl"
}

test_edge_a_crash_an_earlier_run_left_in_the_log_is_not_the_new_versions() {
  update_setup
  printf 'E AndroidRuntime: FATAL EXCEPTION: main\nE AndroidRuntime: Process: com.infiniteroomlabs.yawta, PID: 1\n' >"$t/adb/logcat"
  update_run
  expect_status 0
  expect_call adb "-s emulator-5554 logcat -c"
  expect_out "PASS  launch"
}

test_sad_to_without_from_is_refused_before_anything_runs() {
  update_setup
  update_run --to v0.7.1
  expect_status 2
  expect_err "--to needs --from"
  expect_no_calls adb
  expect_no_calls gh
}

test_sad_a_refused_device_leaves_no_scratch_directory() {
  update_setup PHONE0000SERIAL:device:0
  mkdir -p "$t/tmp"
  TMPDIR="$t/tmp" update_run
  expect_status 2
  expect_err "adb lists no usable emulator"
  local left
  left=$(find "$t/tmp" -mindepth 1 | head -n 1)
  expect_eq "$left" "" "what the refused run left in its temporary directory"
}

test_sad_a_blocked_line_names_the_step_and_why() {
  update_setup
  adb_flag no-root
  update_run
  expect_status 2
  slurp "$t/results" line
  expect_in "$line" "result=BLOCKED" "the results line"
  expect_in "$line" ' step=seed detail="this emulator image gives no root (su), and a release APK is not debuggable' "the results line"
}

test_sad_a_gate_on_this_machine_refuses_the_run_before_the_device_is_looked_at() {
  update_setup
  mkdir -p "$t/adb/pgrep"
  printf '4242\n' >"$t/adb/pgrep/gate"
  update_run
  expect_status 2
  expect_err "mt-update: a gate(4242) is running on this machine"
  expect_no_calls adb
  expect_no_calls gh
  expect_no_path "$t/results"
}

test_sad_another_run_holding_the_lock_refuses_this_one() {
  update_setup
  mkdir -p "$t/tmp/yawta-device-scripts.lock"
  printf '%s\n' "$$" >"$t/tmp/yawta-device-scripts.lock/pid"
  update_run
  expect_status 2
  expect_err "another run of mt:reboot or mt:update (process $$) is using this machine"
  expect_no_calls adb
}
