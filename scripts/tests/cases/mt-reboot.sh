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

test_happy_every_step_passes_and_one_line_is_recorded() {
  reboot_setup
  reboot_run
  expect_status 0
  expect_out "PASS  device    emulator-5554 is an emulator without com.infiniteroomlabs.yawta"
  expect_out "PASS  install"
  expect_out "PASS  seed"
  expect_out "PASS  armed"
  expect_out "PASS  restart"
  expect_out "PASS  rearmed   the boot completed broadcast reached the app's receiver, which set the alarm again, with the app not started"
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
  reboot_setup PHONE0000SERIAL:device:0 emulator-5554:device:1
  reboot_run
  expect_status 0
  expect_out "not using PHONE0000SERIAL: it is not an emulator"
  expect_device_untouched PHONE0000SERIAL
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
  expect_out "FAIL  install   adb install -R failed"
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
  adb_flag notice_when_ms "$((($(due_of 6) + 121) * 1000))"
  adb_flag tick 40
  reboot_run
  expect_status 1
  expect_out "FAIL  posted    the reminder was posted 121 seconds after its time (more than 120)"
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
  reboot_setup PHONE0000SERIAL:device:0
  reboot_run --serial PHONE0000SERIAL
  expect_status 2
  expect_err "--serial PHONE0000SERIAL is not a usable emulator that adb lists"
  expect_out "not using PHONE0000SERIAL: it is not an emulator"
  expect_device_untouched PHONE0000SERIAL
  expect_no_path "$t/results"
}

test_sad_a_phone_alone_is_refused_without_a_name() {
  reboot_setup PHONE0000SERIAL:device:0
  reboot_run
  expect_status 2
  expect_err "adb lists no usable emulator"
  expect_device_untouched PHONE0000SERIAL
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

# A value read from the device is data. hostile_answer gives the fake, as one answer, shell code
# that creates $t/ran when this machine ever runs it: as an arithmetic expression (an array
# subscript of a variable that is set, so `set -u` does not stop it first), or, for `sed`, as a
# program with the `e` flag. Each test expects a FAIL of the step and no $t/ran.
hostile_answer() { # <file of the fake> arithmetic|sed
  export HOSTILE_RAN="$t/ran"
  # shellcheck disable=SC2016 # the code is meant to reach the script unexpanded
  case $2 in
  arithmetic) adb_flag "$1" 'BASH_VERSINFO[$(touch${IFS}$HOSTILE_RAN)]' ;;
  sed) adb_flag "$1" '";touch $HOSTILE_RAN;"/e;#' ;;
  esac
}

test_raging_a_clock_that_answers_shell_code_fails_seed_and_runs_nothing() {
  reboot_setup
  hostile_answer clock-answer arithmetic
  reboot_run
  expect_status 1
  expect_out "FAIL  seed      the device's clock did not answer a number of seconds"
  expect_no_path "$t/ran"
  expect_no_call adb "reboot"
}

test_raging_a_clock_after_the_restart_that_answers_shell_code_fails_restart_and_runs_nothing() {
  reboot_setup
  hostile_answer clock-answer arithmetic
  adb_flag clock-answer-after-boot
  reboot_run
  expect_status 1
  expect_out "PASS  armed"
  expect_out "FAIL  restart   the device's clock did not answer a number of seconds after the restart"
  expect_no_path "$t/ran"
}

test_raging_a_session_start_that_answers_shell_code_fails_seed_and_runs_nothing() {
  reboot_setup
  hostile_answer start-answer sed
  reboot_run
  expect_status 1
  expect_out "FAIL  seed      the device did not answer the session's start as HH:MM"
  expect_no_path "$t/ran"
  expect_no_call adb "push"
}

test_raging_a_reminder_time_that_is_shell_code_fails_posted_and_runs_nothing() {
  reboot_setup
  hostile_answer when-answer arithmetic
  reboot_run
  expect_status 1
  expect_out "PASS  rearmed"
  expect_out "FAIL  posted    the reminder's time in the notification record is not a number of milliseconds"
  expect_no_path "$t/ran"
}

test_raging_a_version_name_that_is_shell_code_fails_install_and_is_not_recorded() {
  reboot_setup
  hostile_answer version-answer arithmetic
  printf 'version=%s\nsigner=debug\n' "$(<"$t/adb/version-answer")" >"$t/app.apk"
  reboot_run
  expect_status 1
  expect_out "FAIL  install   the device reports a version name that is not one"
  expect_no_path "$t/ran"
  slurp "$t/results" line
  expect_in "$line" "result=FAIL version=invalid build=debug" "the results line"
  expect_not_in "$line" "BASH_VERSINFO" "the results line"
  # The app the script installed is removed again.
  expect_call adb "-s emulator-5554 uninstall com.infiniteroomlabs.yawta"
}

# The app's absence is believed only from a device that answers: a device still booting, a package
# manager that does not answer, or a copy of another user is a refusal, never "not installed".
test_sad_an_emulator_that_has_not_finished_booting_is_refused() {
  reboot_setup
  adb_flag not-booted
  reboot_run
  expect_status 2
  expect_err "emulator-5554 has not finished booting (sys.boot_completed is not 1)"
  expect_device_untouched emulator-5554
  expect_no_path "$t/results"
}

test_sad_a_package_manager_that_does_not_answer_is_refused() {
  reboot_setup
  adb_flag pm-silent
  reboot_run
  expect_status 2
  expect_err "did not list the platform's own package"
  expect_device_untouched emulator-5554
}

test_sad_an_app_installed_for_another_user_is_refused_and_kept() {
  reboot_setup
  adb_flag other-user
  reboot_run
  expect_status 2
  expect_err "com.infiniteroomlabs.yawta is installed on emulator-5554: its data would be replaced"
  expect_device_untouched emulator-5554
}

test_raging_a_copy_that_appears_before_the_install_is_neither_replaced_nor_removed() {
  reboot_setup
  adb_flag appears-on-install
  reboot_run
  expect_status 1
  expect_out "FAIL  install   adb install -R failed (a copy of the app there is never replaced)"
  expect_call adb "-s emulator-5554 install -R"
  expect_no_call adb "uninstall"
  expect_file "$t/adb/installed"
  slurp "$t/adb/first_install" first
  expect_eq "$first" "2020-01-01 00:00:00" "the first install time of the copy that was there"
}

test_raging_another_copy_of_the_app_after_the_restart_is_not_removed() {
  reboot_setup
  adb_flag reinstalled-on-reboot
  reboot_run
  expect_status 1
  expect_err "not removing com.infiniteroomlabs.yawta from emulator-5554: it is not the copy this run installed"
  expect_no_call adb "uninstall"
  expect_out "mt-reboot: FAIL"
  slurp "$t/results" line
  expect_in "$line" "result=FAIL" "the results line"
  expect_in "$line" " step=clean detail=\"the app there is not the copy this run installed\"" "the results line"
}

test_happy_the_device_step_names_the_adb_server_it_drives() {
  reboot_setup
  reboot_run --no-record
  expect_status 0
  expect_out "PASS  device    emulator-5554 is an emulator without com.infiniteroomlabs.yawta; adb server: this machine's default (localhost:5037)"
}

test_happy_the_device_step_names_the_local_end_of_a_tunnel() {
  reboot_setup
  ANDROID_ADB_SERVER_PORT=15037 reboot_run --no-record
  expect_status 0
  expect_out "PASS  device    emulator-5554 is an emulator without com.infiniteroomlabs.yawta; adb server: the one at localhost:15037 (ANDROID_ADB_SERVER_ADDRESS or _PORT)"
}

test_sad_a_refused_device_leaves_no_scratch_directory() {
  reboot_setup
  printf 'List of devices attached\n' >"$t/adb/devices"
  mkdir -p "$t/tmp"
  TMPDIR="$t/tmp" reboot_run
  expect_status 2
  expect_err "adb lists no usable emulator"
  local left
  left=$(find "$t/tmp" -mindepth 1 | head -n 1)
  expect_eq "$left" "" "what the refused run left in its temporary directory"
}

# A FAIL line says as much as a PASS line: which step failed and why, and only what happened.
test_sad_a_failed_line_names_the_step_and_why() {
  reboot_setup
  rm -f "$t/adb/rearm-on-boot"
  reboot_run
  expect_status 1
  slurp "$t/results" line
  expect_in "$line" "result=FAIL" "the results line"
  expect_in "$line" "failed=1 reminders=on lead=15" "the results line"
  expect_in "$line" ' step=rearmed detail="after the restart the alarm manager holds no reminder alarm, and the app was not started"' "the results line"
}

test_sad_a_line_of_a_run_that_failed_before_the_seed_says_nothing_was_seeded() {
  reboot_setup
  adb_flag install-fails
  reboot_run
  expect_status 1
  slurp "$t/results" line
  expect_in "$line" "failed=1 reminders=none lead=none restarted=none" "the results line"
  expect_in "$line" " step=install " "the results line"
}

test_raging_a_run_that_a_failed_command_ended_counts_a_failed_step() {
  reboot_setup
  adb_flag boot-id-fails
  reboot_run
  expect_status 1
  expect_out "PASS  armed"
  expect_out "mt-reboot: FAIL (5 steps, 1 failed)"
  slurp "$t/results" line
  expect_in "$line" "result=FAIL" "the results line"
  expect_in "$line" "failed=1" "the results line"
  expect_in "$line" ' step=error detail=' "the results line"
}

# What set the alarm again: the broadcast history of the boot shows the boot completed broadcast
# delivered to the app's receiver, and no clock or zone change, which the receiver acts on the same way.
test_sad_an_alarm_set_again_without_the_boot_broadcast_reaching_the_receiver_fails_rearmed() {
  reboot_setup
  adb_flag rearm-without-boot-delivery
  reboot_run
  expect_status 1
  expect_out "FAIL  rearmed   the alarm is set again, but the broadcast history shows no BOOT_COMPLETED delivered to the app's SystemEventReceiver"
  expect_no_out "PASS  posted"
}

test_edge_a_clock_change_that_reached_the_receiver_too_fails_rearmed() {
  reboot_setup
  adb_flag time-set-after-boot
  reboot_run
  expect_status 1
  expect_out "FAIL  rearmed   a clock or time zone change reached the app's receiver in this boot too"
}

# A gate, a Gradle daemon, or another run of either script on the machine the script runs on: refused
# before the device is looked at, and the lock of the other run is left alone.
test_sad_a_gate_or_a_gradle_daemon_on_this_machine_refuses_the_run() {
  local kind
  for kind in gate gradle; do
    reboot_setup
    mkdir -p "$t/adb/pgrep"
    printf '4242\n' >"$t/adb/pgrep/$kind"
    reboot_run
    expect_status 2
    expect_err "mt-reboot: a "
    expect_err "(4242) is running on this machine"
    expect_no_calls adb
    expect_no_path "$t/results"
    expect_no_path "$t/tmp/yawta-device-scripts.lock"
  done
}

test_sad_another_run_holding_the_lock_refuses_this_one_and_keeps_its_lock() {
  reboot_setup
  mkdir -p "$t/tmp/yawta-device-scripts.lock"
  printf '%s\n' "$$" >"$t/tmp/yawta-device-scripts.lock/pid"
  reboot_run
  expect_status 2
  expect_err "another run of mt:reboot or mt:update (process $$) is using this machine"
  expect_no_calls adb
  expect_file "$t/tmp/yawta-device-scripts.lock/pid"
}

test_edge_a_lock_of_a_run_that_is_gone_is_taken_over_and_released() {
  reboot_setup
  mkdir -p "$t/tmp/yawta-device-scripts.lock"
  printf '99999999\n' >"$t/tmp/yawta-device-scripts.lock/pid"
  reboot_run --no-record
  expect_status 0
  expect_no_path "$t/tmp/yawta-device-scripts.lock"
}

test_happy_the_lock_is_released_when_a_step_fails() {
  reboot_setup
  rm -f "$t/adb/rearm-on-boot"
  reboot_run
  expect_status 1
  expect_no_path "$t/tmp/yawta-device-scripts.lock"
}

# A run that a failed command ended says so in the terminal too, with a FAIL line like a step's.
test_raging_a_run_that_a_failed_command_ended_prints_a_fail_line() {
  reboot_setup
  adb_flag boot-id-fails
  reboot_run --no-record
  expect_status 1
  expect_out "FAIL  error     a command failed (the lines above name where)"
  expect_out "mt-reboot: FAIL (5 steps, 1 failed)"
}
