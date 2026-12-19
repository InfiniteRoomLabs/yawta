# shellcheck shell=bash
# shellcheck disable=SC2154 # out, err, status, t, repo, and the made-up values come from scripts/tests/run.sh and lib.sh
# Tests of scripts/mt-backup.sh (MT-006, a real backup and restore on an emulator): against the fake adb
# of scripts/tests/fakes/adb, which keeps the app's files, takes a backup of the three files a correct
# rule set carries, and restores them when the app is installed again. Nothing reaches a device.

backup_setup() {
  adb_setup "${@:-emulator-5554:device:1}"
  adb_flag real-run-as
  own_repo
}

backup_run() {
  run_script mt-backup --apk "$t/app.apk" --results "$t/results" --poll 0.01 --run 0 "$@"
}

test_happy_every_step_passes_and_one_line_is_recorded() {
  backup_setup
  backup_run
  expect_status 0
  expect_out "PASS  device    emulator-5554 is an emulator without com.infiniteroomlabs.yawta"
  expect_out "PASS  install   version 0.0.0-dev installed and started once"
  expect_out "PASS  seed      3 files a backup keeps and 6 it must leave out are in the app's files"
  expect_out "PASS  transport the local transport takes encrypted backups"
  expect_out "PASS  backup    bmgr backupnow of the app: Success"
  expect_out "PASS  restore   3 files are back byte for byte, 6 did not travel, and nothing else came back"
  expect_out "PASS  launch    the restored app runs, set no plan aside, and reset no store"
  expect_out "PASS  clean"
  expect_out "mt-backup: PASS (8 steps, 0 failed)"
  expect_no_out "FAIL"
  expect_call adb "-s emulator-5554 uninstall com.infiniteroomlabs.yawta"
  expect_call adb "bmgr backupnow com.infiniteroomlabs.yawta"
  slurp "$t/results" line
  expect_in "$line" "test=MT-006 repo=yawta result=PASS version=0.0.0-dev build=debug runner=script live=8 failed=0 transport=local kept=3 left_out=6" "the results line" "the results line"
}

test_happy_the_seed_holds_the_kept_files_and_the_files_that_must_not_travel() {
  backup_setup
  # Stops after the backup, so the fake's app files are those of the seed (and restore-nothing keeps
  # the restore from putting anything back).
  adb_flag restore-nothing
  backup_run
  expect_status 1
  local path
  for path in plan/active.json plan/active.json.bad plan/active-123.json.tmp datastore/progress.json datastore/progress.json.tmp \
    datastore/settings.json datastore/settings.json.tmp datastore/timer.json datastore/reset; do
    expect_no_path "$t/adb/appdata/files/$path"
  done
  expect_file "$t/adb/backup.wiped/files/plan/active.json"
  expect_file "$t/adb/backup.wiped/files/datastore/progress.json"
  expect_file "$t/adb/backup.wiped/files/datastore/settings.json"
  expect_no_path "$t/adb/backup.wiped/files/datastore/timer.json"
  slurp "$t/adb/backup.wiped/files/datastore/settings.json" settings
  expect_in "$settings" '"remindersEnabled":true' "the seeded settings"
  expect_in "$settings" '"lastReminder"' "the member a rule file cannot cut out"
  slurp "$t/adb/backup.wiped/files/datastore/progress.json" progress
  expect_in "$progress" '"squat":{"weight":45}' "a tracked value"
}

test_happy_the_backup_manager_is_put_back_as_it_was_found() {
  backup_setup
  adb_flag transport "com.android.example/.CloudTransport"
  adb_flag bmgr-disabled
  adb_flag params "is_encrypted=false"
  backup_run
  expect_status 0
  expect_call adb "bmgr enable false"
  expect_call adb "bmgr transport com.android.example/.CloudTransport"
  expect_call adb "settings put secure backup_local_transport_parameters is_encrypted=false"
  expect_no_call adb "settings delete secure backup_local_transport_parameters"
}

test_happy_the_apps_backup_set_is_taken_out_of_the_transport_when_the_run_ends() {
  # Phase 10 QA-3: with the backup manager enabled, the set stayed in the transport, and a later plain
  # install on that emulator restored the seeded plan, progress, and settings.
  backup_setup
  backup_run
  expect_status 0
  expect_call adb "bmgr wipe com.android.localtransport/.LocalTransport com.infiniteroomlabs.yawta"
  expect_no_path "$t/adb/backup"
  # The manager was enabled, so it is not turned off (that would wipe every app's set).
  expect_no_call adb "bmgr enable false"
}

test_happy_the_set_is_wiped_before_the_manager_is_put_back_and_before_the_transport_is_changed() {
  backup_setup
  adb_flag transport "com.android.example/.CloudTransport"
  adb_flag bmgr-disabled
  backup_run
  expect_status 0
  local calls
  fake_calls adb
  local before_wipe=${calls%%bmgr wipe*} before_off=${calls%%bmgr enable false*} before_back=${calls%%bmgr transport com.android.example/.CloudTransport*}
  [[ "$calls" == *"bmgr wipe"* ]] || note_failure "the set was not wiped"
  (( ${#before_wipe} < ${#before_off} )) || note_failure "the manager was turned off before the set was wiped"
  (( ${#before_wipe} < ${#before_back} )) || note_failure "the old transport was put back before the set was wiped"
  expect_no_path "$t/adb/backup"
}

test_sad_a_backup_that_fails_still_has_its_set_wiped_and_the_manager_put_back() {
  backup_setup
  adb_flag backup-rejected
  adb_flag bmgr-disabled
  backup_run
  expect_status 1
  expect_call adb "bmgr wipe com.android.localtransport/.LocalTransport com.infiniteroomlabs.yawta"
  expect_call adb "bmgr enable false"
}

test_sad_a_wipe_that_fails_is_said_and_the_rest_is_still_put_back() {
  backup_setup
  adb_flag wipe-fails
  adb_flag bmgr-disabled
  backup_run
  expect_status 0
  expect_err "could not wipe the backup set of com.infiniteroomlabs.yawta"
  expect_call adb "bmgr enable false"
}

test_sad_a_run_that_stops_before_the_transport_wipes_nothing() {
  backup_setup
  adb_flag install-fails
  backup_run
  expect_status 1
  expect_no_call adb "bmgr wipe"
}

test_happy_an_untouched_default_is_put_back_by_deleting_the_setting() {
  backup_setup
  backup_run
  expect_status 0
  expect_call adb "settings delete secure backup_local_transport_parameters"
  expect_no_call adb "bmgr enable false"
}

test_happy_no_record_leaves_the_results_file_alone() {
  backup_setup
  backup_run --no-record
  expect_status 0
  expect_out "--no-record: nothing was written to the results file"
  expect_no_path "$t/results"
}

test_happy_a_phone_next_to_the_emulator_is_left_alone() {
  backup_setup PHONE0000SERIAL:device:0 emulator-5554:device:1
  backup_run
  expect_status 0
  expect_out "not using PHONE0000SERIAL: it is not an emulator"
  expect_device_untouched PHONE0000SERIAL
}

test_sad_a_phone_named_with_serial_is_refused() {
  backup_setup PHONE0000SERIAL:device:0
  backup_run --serial PHONE0000SERIAL
  expect_status 2
  expect_out "not using PHONE0000SERIAL: it is not an emulator"
  expect_err "is not a usable emulator that adb lists"
  expect_device_untouched PHONE0000SERIAL
  expect_no_path "$t/results"
}

test_sad_an_emulator_that_already_has_the_app_is_refused_and_nothing_is_changed() {
  backup_setup
  : >"$t/adb/installed"
  backup_run
  expect_status 2
  expect_err "com.infiniteroomlabs.yawta is installed on emulator-5554: its data would be replaced"
  expect_no_call adb "uninstall"
  expect_no_call adb "bmgr"
  expect_no_call adb "install"
}

test_sad_no_apk_is_a_refusal() {
  backup_setup
  run_script mt-backup --apk "$t/missing.apk" --results "$t/results" --poll 0.01 --run 0
  expect_status 2
  expect_err "missing.apk: build it with"
  expect_no_call adb "install"
}

test_sad_a_failed_install_stops_before_anything_else() {
  backup_setup
  adb_flag install-fails
  backup_run
  expect_status 1
  expect_out "FAIL  install   adb install -R failed"
  expect_no_call adb "bmgr"
  expect_no_call adb "uninstall"
}

test_sad_an_image_without_the_local_transport_is_blocked_never_passed() {
  backup_setup
  adb_flag no-local-transport
  backup_run
  expect_status 2
  expect_out "BLOCKED  transport this emulator image has no local backup transport"
  expect_no_out "PASS  backup"
  expect_no_call adb "bmgr backupnow"
  # The app it installed is removed again, and the line says BLOCKED.
  expect_call adb "-s emulator-5554 uninstall com.infiniteroomlabs.yawta"
  slurp "$t/results" line
  expect_in "$line" "result=BLOCKED" "the results line"
  expect_in "$line" " step=transport detail=" "the results line"
}

test_sad_a_transport_that_rejects_the_app_fails_the_backup_step_with_its_words() {
  backup_setup
  adb_flag backup-rejected
  backup_run
  expect_status 1
  expect_out "FAIL  backup    bmgr did not report Success for the app: Package com.infiniteroomlabs.yawta with result: Transport rejected package"
  expect_no_out "PASS  restore"
  expect_call adb "-s emulator-5554 uninstall com.infiniteroomlabs.yawta"
}

test_sad_rules_that_carry_everything_fail_on_the_first_file_that_must_not_travel() {
  backup_setup
  adb_flag backup-everything
  backup_run
  expect_status 1
  expect_out "PASS  backup"
  expect_out "FAIL  restore   datastore/timer.json came back, and must not travel"
  expect_no_out "PASS  launch"
  slurp "$t/results" line
  expect_in "$line" "result=FAIL" "the results line"
  expect_in "$line" " step=restore detail=" "the results line"
}

test_sad_a_kept_file_the_backup_dropped_fails_the_restore() {
  local path
  for path in plan/active.json datastore/progress.json datastore/settings.json; do
    backup_setup
    adb_flag backup-drops "$path"
    backup_run
    expect_status 1
    expect_out "FAIL  restore   $path was not restored"
  done
}

test_sad_a_kept_file_that_came_back_changed_fails_the_restore() {
  backup_setup
  adb_flag backup-corrupts datastore/progress.json
  backup_run
  expect_status 1
  expect_out "FAIL  restore   datastore/progress.json came back changed"
}

test_sad_a_restore_that_brings_nothing_back_fails_the_restore() {
  backup_setup
  adb_flag restore-nothing
  backup_run
  expect_status 1
  expect_out "FAIL  restore   plan/active.json was not restored"
}

test_sad_a_file_no_rule_names_that_comes_back_fails_the_restore() {
  backup_setup
  adb_flag restore-extra datastore/surprise.json
  backup_run
  expect_status 1
  expect_out "FAIL  restore   files came back that no rule names: datastore/surprise.json"
}

test_sad_an_app_that_sets_the_restored_plan_aside_fails_the_launch() {
  backup_setup
  adb_flag set-plan-aside-on-start
  backup_run
  expect_status 1
  expect_out "PASS  restore"
  expect_out "FAIL  launch    the app set the restored plan aside: it was unreadable"
}

test_sad_an_app_that_resets_a_restored_store_fails_the_launch() {
  backup_setup
  adb_flag reset-notice-on-start
  backup_run
  expect_status 1
  expect_out "FAIL  launch    the app wrote its reset notice: a restored store was unreadable"
}

# A value read from the device is data (CLAUDE.md, Gotchas): it is matched before it reaches a
# test, a file name, or a results line, and a planted answer runs nothing here.
test_raging_a_device_that_answers_a_command_as_a_digest_runs_nothing() {
  backup_setup
  adb_flag digest-answer "a[\$(touch $t/marker)]"
  backup_run
  expect_status 1
  expect_out "FAIL  seed      the digest of "
  expect_no_path "$t/marker"
}

test_raging_a_device_that_answers_a_command_as_a_file_name_runs_nothing() {
  backup_setup
  adb_flag files-answer "./a\$(touch $t/marker)"
  backup_run
  expect_status 1
  expect_out "FAIL  seed      the app's files could not be listed"
  expect_no_path "$t/marker"
}

test_raging_hostile_transport_parameters_are_not_put_back_as_a_command() {
  backup_setup
  adb_flag params "x;touch $t/marker"
  backup_run
  expect_status 1
  expect_out "FAIL  transport the backup manager's local transport parameters are not text this script puts back"
  expect_no_path "$t/marker"
  expect_no_call adb "settings put secure backup_local_transport_parameters is_encrypted=true"
}

test_raging_a_hostile_version_name_never_reaches_the_results_file() {
  backup_setup
  printf 'version=1.0;touch x\n' >"$t/app.apk"
  backup_run
  expect_status 1
  expect_out "FAIL  install   the device reports a version name that is not one"
  slurp "$t/results" line
  expect_in "$line" "version=invalid" "the results line"
  expect_not_in "$line" "touch" "the results line"
}

test_edge_the_app_is_started_before_the_backup_since_a_stopped_app_is_not_allowed() {
  backup_setup
  backup_run
  expect_status 0
  fake_calls adb
  [[ "$calls" == *"am start"*"bmgr backupnow"* ]] || note_failure "the app was not started before the backup"
  # After the removal it is started again, so the launch step looks at a running restored app.
  [[ "$calls" == *"uninstall"*"am start"* ]] || note_failure "the restored app was not started"
}
