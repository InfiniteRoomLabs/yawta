# shellcheck shell=bash
# shellcheck disable=SC2154 # out, err, status, t, repo, and the made-up values come from scripts/tests/run.sh and lib.sh
# shellcheck disable=SC2016 # scripts/check.sh's text is matched literally: its $ is not meant to expand
# Tests of scripts/lib/e2e-device.sh, which decides what devices the gate's `e2e` step may run the
# instrumented tests on: against the fake adb of scripts/tests/fakes/adb. The step installs the debug
# build and removes the app, data included, from every device it is given, so the choice fails
# closed: an emulator is taken only when the app's absence is SHOWN (a booted device, a positive
# control, no copy for any user), and the step fails when it cannot be shown. Nothing reaches a device.

# pick <E2E_DEVICE_SERIAL text>: the library's choice against the fake, in this shell; sets $status,
# $out, and e2e_serials. Devices come from adb_setup.
pick() {
  # shellcheck source=/dev/null
  source "$repo_root/scripts/lib/e2e-device.sh"
  call e2e_pick_devices "$ANDROID_HOME/platform-tools/adb" "${1:-}" com.infiniteroomlabs.yawta
}

device_setup() {
  adb_setup "${@:-emulator-5554:device:1}"
}

test_happy_an_emulator_without_the_app_is_taken() {
  device_setup
  pick
  expect_status 0
  expect_eq "$e2e_serials" "emulator-5554" "the serials chosen"
}

test_happy_a_phone_next_to_an_emulator_is_left_alone() {
  device_setup PHONE0000SERIAL:device:0 emulator-5554:device:1
  pick
  expect_status 0
  expect_out "not using PHONE0000SERIAL: it is not an emulator"
  expect_eq "$e2e_serials" "emulator-5554" "the serials chosen"
  # What was asked of the phone: its kind, and nothing that reads or changes the app there.
  expect_no_call adb "-s PHONE0000SERIAL shell pm"
  expect_no_call adb "-s PHONE0000SERIAL shell dumpsys"
  expect_no_call adb "-s PHONE0000SERIAL install"
}

test_sad_an_emulator_that_has_the_app_is_skipped_not_taken() {
  device_setup
  : >"$t/adb/installed"
  pick
  expect_status 0
  expect_out "not using emulator-5554: com.infiniteroomlabs.yawta is installed there"
  expect_eq "$e2e_serials" "" "the serials chosen"
}

test_raging_an_emulator_whose_app_is_installed_for_another_user_only_is_skipped_not_taken() {
  # `pm path` and `pm list packages` see the current user only: this was read as "absent", the
  # app was replaced and then removed. `dumpsys package` names the copy.
  device_setup
  adb_flag other-user
  pick
  expect_status 0
  expect_out "not using emulator-5554: com.infiniteroomlabs.yawta is installed there (for some user"
  expect_eq "$e2e_serials" "" "the serials chosen"
}

test_raging_an_emulator_that_has_not_finished_booting_fails_the_step_and_is_not_taken() {
  # `pm path` answers empty with status 0 while an emulator boots: the old guard took it.
  device_setup
  : >"$t/adb/installed"
  adb_flag not-booted
  pick
  expect_status 1
  expect_out "cannot tell whether com.infiniteroomlabs.yawta is installed on the emulator emulator-5554"
  expect_out "this step does not guess"
  expect_eq "${e2e_serials:-}" "" "the serials chosen"
}

test_raging_a_package_manager_that_answers_nothing_fails_the_step() {
  # No positive control: an empty answer proves nothing about the app.
  device_setup
  adb_flag pm-silent
  pick
  expect_status 1
  expect_out "cannot tell whether"
}

test_raging_a_package_list_without_the_platforms_own_package_fails_the_step() {
  device_setup
  adb_flag packages-answer "package:com.android.shell"
  pick
  expect_status 1
  expect_out "cannot tell whether"
}

test_raging_a_device_that_answers_with_a_command_runs_nothing_on_this_machine() {
  device_setup
  adb_flag packages-answer "package:android
\$(touch $t/marker)
package:com.example.other"
  pick
  expect_status 0
  expect_no_path "$t/marker"
  expect_eq "$e2e_serials" "emulator-5554" "the serials chosen"
}

test_edge_one_emulator_that_has_the_app_does_not_stop_another_that_is_clean() {
  device_setup emulator-5554:device:1 emulator-5556:device:1
  : >"$t/adb/installed"
  # The fake's one app state is shared by both serials, so the second is shown clean by a flag
  # only the first lacks: the test of the second alone is the first test; here, both skipped.
  pick
  expect_status 0
  expect_out "not using emulator-5554"
  expect_out "not using emulator-5556"
  expect_eq "$e2e_serials" "" "the serials chosen"
}

test_happy_two_clean_emulators_are_both_taken() {
  device_setup emulator-5554:device:1 emulator-5556:device:1
  pick
  expect_status 0
  expect_eq "$e2e_serials" "emulator-5554,emulator-5556" "the serials chosen"
}

test_happy_a_named_device_is_taken_as_it_is_and_its_app_is_not_looked_at() {
  device_setup PHONE0000SERIAL:device:0
  : >"$t/adb/installed"
  pick PHONE0000SERIAL
  expect_status 0
  expect_eq "$e2e_serials" "PHONE0000SERIAL" "the serials chosen"
  expect_no_call adb "shell pm"
  expect_no_call adb "shell dumpsys"
}

test_sad_a_named_serial_that_adb_does_not_list_fails_the_step() {
  device_setup
  pick GONE00000SERIAL
  expect_status 1
  expect_out "E2E_DEVICE_SERIAL names GONE00000SERIAL, which adb does not list as a usable device"
  expect_out "this step fails rather than runs elsewhere"
}

test_sad_a_device_adb_calls_unauthorized_is_not_used() {
  device_setup 0123456789AB:unauthorized:0
  pick
  expect_status 0
  expect_out "not using 0123456789AB: adb reports it as 'unauthorized'"
  expect_eq "$e2e_serials" "" "the serials chosen"
}

test_edge_no_device_listed_leaves_the_managed_device_to_the_step() {
  adb_setup
  pick
  expect_status 0
  expect_eq "$e2e_serials" "" "the serials chosen"
  expect_eq "$e2e_listed" "" "the devices listed"
}

test_sad_an_adb_that_cannot_list_devices_fails_the_step() {
  device_setup
  rm "$t/adb/devices"
  pick
  expect_status 1
  expect_out "could not list devices"
}

test_corner_the_gate_script_uses_this_choice_and_no_longer_asks_pm_path() {
  # The wiring: scripts/check.sh sources the library and asks it, and the weak question is gone.
  local text
  slurp "$repo_root/scripts/check.sh" text
  expect_in "$text" 'source scripts/lib/e2e-device.sh' "check.sh sources the library"
  expect_in "$text" 'e2e_pick_devices "$adb"' "check.sh asks the library"
  expect_not_in "$text" 'shell pm path' "check.sh no longer asks pm path"
}
