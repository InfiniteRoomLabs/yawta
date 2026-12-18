# shellcheck shell=bash
# shellcheck disable=SC2154 # out, err, status, t, repo, and the made-up values come from scripts/tests/run.sh and lib.sh
# Tests of scripts/mt-reboot.sh (MT-004 on an emulator): against the fake adb of
# scripts/tests/fakes/adb, which answers from files the test writes and keeps the device's
# state (installed or not, the clock, restarted or not). Nothing reaches a device.

# A device that behaves: the alarm is set when the app starts and again by the boot completed
# broadcast, and the reminder is posted 10 seconds after its time.
reboot_setup() {
  local due
  adb_setup "${@:-emulator-5554:device:1}"
  due=$(due_of 6)
  adb_flag alarm_ms "$((due * 1000))"
  adb_flag rearm-on-boot
  adb_flag notice_when_ms "$(((due + 10) * 1000))"
  own_repo
}

reboot_run() {
  run_script mt-reboot --apk "$t/app.apk" --results "$t/results" --poll 0.01 --settle 0 "$@"
}

# What the script must not do to a device it was not given: no call of this fake changes anything
# (install, uninstall, reboot, push, grant, start, run-as).
expect_device_untouched() { # <serial>
  local verb
  for verb in install uninstall reboot push "shell pm grant" "shell am start" "shell run-as"; do
    expect_no_call adb "-s $1 $verb"
  done
}

test_happy_every_step_passes_and_one_line_is_recorded() {
  reboot_setup
  reboot_run
  expect_status 0
  expect_out "PASS  device    emulator-5554 is an emulator without com.infiniteroomlabs.yawta"
  expect_out "PASS  install"
  expect_out "PASS  seed"
  expect_out "PASS  armed"
  expect_out "PASS  restart"
  expect_out "PASS  rearmed   the boot receiver set the alarm again, with the app not started"
  expect_out "PASS  posted    the session reminder for "
  expect_out "10 seconds after its time"
  expect_out "PASS  clean"
  expect_out "mt-reboot: PASS (8 steps, 0 failed)"
  expect_no_out "FAIL"
  # The order of what it did to the device: install, grant, seed, start, restart, and the app removed.
  expect_call adb "-s emulator-5554 install"
  expect_call adb "pm grant com.infiniteroomlabs.yawta android.permission.POST_NOTIFICATIONS"
  expect_call adb "-s emulator-5554 reboot"
  expect_call adb "-s emulator-5554 uninstall com.infiniteroomlabs.yawta"
  fake_calls adb
  expect_in "$calls" "am start" "the app was started"
  [[ "$calls" == *"am start"*"reboot"* ]] || note_failure "the app was not started before the restart"
  # The plan it wrote has its session where the reminder's time and the lead put it.
  expect_file "$t/adb/pushed/mt004-plan.json"
  slurp "$t/results" line
  expect_in "$line" "test=MT-004 repo=yawta result=PASS version=0.0.0-dev build=debug runner=script live=8 failed=0"
  expect_in "$line" "reminders=on lead=15"
  expect_in "$line" "reminder=10"
}

test_happy_the_plan_it_seeds_has_its_session_where_the_reminder_is_due() {
  reboot_setup
  reboot_run
  expect_status 0
  local due start
  due=$(due_of 6)
  start=$(date -u -d "@$((due + 900))" +%H:%M)
  slurp "$t/adb/pushed/mt004-plan.json" plan
  expect_in "$plan" "\"start\": \"$start\""
  expect_not_in "$plan" "@START@" "the plan's placeholder"
  slurp "$t/adb/pushed/mt004-settings.json" settings
  expect_in "$settings" '"remindersEnabled":true'
  expect_in "$settings" '"reminderLeadMinutes":15'
}

test_happy_no_record_leaves_the_results_file_alone() {
  reboot_setup
  reboot_run --no-record
  expect_status 0
  expect_out "--no-record: nothing was written to the results file"
  expect_no_path "$t/results"
}

test_happy_a_phone_next_to_the_emulator_is_left_alone() {
  reboot_setup R5CT1234ABC:device:0 emulator-5554:device:1
  reboot_run
  expect_status 0
  expect_out "not using R5CT1234ABC: it is not an emulator"
  expect_device_untouched R5CT1234ABC
  expect_call adb "-s emulator-5554 install"
}

test_edge_a_named_serial_picks_one_of_two_emulators() {
  reboot_setup emulator-5554:device:1 emulator-5556:device:1
  reboot_run --serial emulator-5556
  expect_status 0
  expect_out "emulator-5556 is an emulator"
  expect_device_untouched emulator-5554
  expect_call adb "-s emulator-5556 install"
}

test_sad_a_restart_that_does_not_set_the_alarm_again_fails_rearmed() {
  reboot_setup
  rm -f "$t/adb/rearm-on-boot"
  reboot_run
  expect_status 1
  expect_out "PASS  armed"
  expect_out "PASS  restart"
  expect_out "FAIL  rearmed   after the restart the alarm manager holds no reminder alarm, and the app was not started"
  expect_no_out "PASS  posted"
  expect_out "mt-reboot: FAIL (6 steps, 1 failed)"
  slurp "$t/results" line
  expect_in "$line" "result=FAIL"
  # The app is removed again even though a step failed.
  expect_call adb "-s emulator-5554 uninstall com.infiniteroomlabs.yawta"
}

test_sad_no_reminder_posted_fails_posted() {
  reboot_setup
  rm -f "$t/adb/notice_when_ms"
  reboot_run
  expect_status 1
  expect_out "PASS  rearmed"
  expect_out "FAIL  posted    no session reminder was posted within 120 seconds after its time"
}

test_sad_the_alarm_for_another_time_fails_armed() {
  reboot_setup
  adb_flag alarm_ms "$((($(due_of 6) + 600) * 1000))"
  reboot_run
  expect_status 1
  expect_out "FAIL  armed     the alarm is for "
  expect_call adb "uninstall"
  expect_no_call adb "reboot"
}

test_sad_no_alarm_when_the_app_starts_fails_armed() {
  reboot_setup
  adb_flag no-alarm-on-start
  reboot_run
  expect_status 1
  expect_out "FAIL  armed     the alarm manager holds no reminder alarm of the app after the app started"
  expect_no_call adb "reboot"
}

test_sad_a_failed_install_stops_before_anything_else() {
  reboot_setup
  adb_flag install-fails
  reboot_run
  expect_status 1
  expect_out "FAIL  install   adb install failed"
  expect_no_call adb "reboot"
  expect_no_call adb "pm grant"
  # Nothing was installed by the script, so it removes nothing.
  expect_no_call adb "uninstall"
}

test_raging_a_reminder_for_another_session_is_not_this_one() {
  reboot_setup
  adb_flag notice-start 07:07
  reboot_run
  expect_status 1
  expect_out "FAIL  posted    the reminder posted is for the session at 07:07, not "
}

test_raging_a_reminder_posted_before_its_time_fails() {
  reboot_setup
  adb_flag notice_when_ms "$((($(due_of 6) - 100) * 1000))"
  reboot_run
  expect_status 1
  expect_out "FAIL  posted    the reminder was posted 100 seconds BEFORE its time"
}

test_raging_a_reminder_later_than_the_grace_is_no_pass() {
  reboot_setup
  adb_flag notice_when_ms "$((($(due_of 6) + 200) * 1000))"
  adb_flag tick 40
  reboot_run
  expect_status 1
  expect_out "FAIL  posted    "
}

test_edge_a_boot_that_ends_after_the_reminders_time_fails_restart() {
  reboot_setup
  adb_flag late-boot
  reboot_run
  expect_status 1
  expect_out "FAIL  restart   the device finished booting "
  expect_out "use a larger --minutes"
}

test_edge_a_restart_that_did_not_happen_fails_restart() {
  reboot_setup
  adb_flag same-boot-id
  reboot_run
  expect_status 1
  expect_out "FAIL  restart   the device did not restart and finish booting"
  expect_no_out "PASS  rearmed"
}

test_edge_an_app_left_stopped_by_a_restart_before_its_state_was_written_is_the_harness() {
  reboot_setup
  adb_flag stopped-after-reboot
  reboot_run
  expect_status 1
  expect_out "FAIL  restart   the app is in the stopped state after the restart"
  expect_out "this is the harness, not the app"
}

test_sad_a_phone_is_refused_even_when_named() {
  reboot_setup R5CT1234ABC:device:0
  reboot_run --serial R5CT1234ABC
  expect_status 2
  expect_err "--serial R5CT1234ABC is not a usable emulator that adb lists"
  expect_out "not using R5CT1234ABC: it is not an emulator"
  expect_device_untouched R5CT1234ABC
  expect_no_path "$t/results"
}

test_sad_a_phone_alone_is_refused_without_a_name() {
  reboot_setup R5CT1234ABC:device:0
  reboot_run
  expect_status 2
  expect_err "adb lists no usable emulator"
  expect_device_untouched R5CT1234ABC
}

test_sad_no_device_is_refused() {
  reboot_setup
  printf 'List of devices attached\n' >"$t/adb/devices"
  reboot_run
  expect_status 2
  expect_err "adb lists no usable emulator"
  expect_no_call adb "install"
}

test_sad_an_offline_emulator_is_not_used() {
  reboot_setup emulator-5554:offline:1
  reboot_run
  expect_status 2
  expect_out "not using emulator-5554: adb reports it as 'offline'"
  expect_no_call adb "install"
}

test_sad_two_emulators_without_a_name_are_refused() {
  reboot_setup emulator-5554:device:1 emulator-5556:device:1
  reboot_run
  expect_status 2
  expect_err "adb lists more than one emulator (emulator-5554 emulator-5556): name one with --serial"
  expect_no_call adb "install"
}

test_sad_an_emulator_that_has_the_app_is_refused_and_keeps_it() {
  reboot_setup
  : >"$t/adb/installed"
  reboot_run
  expect_status 2
  expect_err "com.infiniteroomlabs.yawta is installed on emulator-5554: its data would be replaced"
  expect_device_untouched emulator-5554
  expect_file "$t/adb/installed"
  expect_no_path "$t/results"
}

test_sad_a_missing_apk_is_refused_before_the_device_is_looked_at() {
  reboot_setup
  rm -f "$t/app.apk"
  reboot_run
  expect_status 2
  expect_err "app.apk: build it with"
  expect_no_calls adb
}

test_raging_a_flag_out_of_range_is_refused() {
  reboot_setup
  reboot_run --minutes 3
  expect_status 2
  expect_err "--minutes must be a whole number from 4 to 30"
  reboot_run --minutes soon
  expect_status 2
  expect_err "--minutes must be a whole number from 4 to 30"
  reboot_run --poll often
  expect_status 2
  expect_err "--poll must be a number of seconds"
  expect_no_calls adb
}

test_raging_no_signing_input_is_read_or_passed_on() {
  reboot_setup
  signing_env
  reboot_run
  expect_status 0
  # run_in already fails the test when a secret value shows in the output; the fake's calls too.
  local secret
  for secret in "${secret_values[@]}"; do
    expect_no_call adb "$secret"
  done
  slurp "$t/results" line
  expect_not_in "$line" "$made_up_store_password" "the results line"
}
