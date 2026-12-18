# shellcheck shell=bash
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh and lib.sh, which source this file
# scripts/check-remote.sh (task check:remote) and scripts/lib/remote-gate.sh, the part that runs
# on the second machine. The machine is a directory of the test: a fake ssh runs the script it
# is sent there, with a fake mise (which prints what the gate prints, and ends with the status
# the test chose), pgrep, nice, and ionice first on its PATH (lib.sh: remote_setup). The host
# and the directory are made up, and the real settings are removed by the runner.

# --- the run ------------------------------------------------------------------------------

test_happy_check_remote_runs_the_full_gate_there_on_exactly_head() {
  local head clone
  remote_setup
  remote_commit
  head=$(git -C "$repo" rev-parse HEAD)
  clone="$t/ssh/remote-home/projects/clone"
  run_script check-remote
  expect_status 0
  expect_out "the full gate passed on the second machine for commit $head"
  expect_eq "$(git -C "$clone" rev-parse HEAD)" "$head" "the commit checked out there"
  expect_remote_call mise-calls "run check | "
  expect_remote_call mise-calls "| $head"
  expect_file "$repo/build/gate/remote.log"
  slurp "$repo/build/gate/remote.log" log
  expect_in "$log" "check.sh: all OK" "the log that came back"
  expect_in "$log" "remote-gate: commit $head status 0" "the log that came back"
}

test_happy_check_remote_runs_at_low_priority_and_nothing_but_the_gate() {
  local lines
  remote_setup
  run_script check-remote
  expect_status 0
  expect_remote_call priority-calls "nice -n 19"
  expect_remote_call priority-calls "ionice -c 3"
  # The gate, and the Gradle daemon's stop, and not one thing more.
  lines=$(grep -c . "$t/ssh/mise-calls")
  expect_eq "$lines" 2 "the number of calls of mise there"
  expect_remote_call mise-calls "run check | "
  expect_remote_call mise-calls "exec -- ./gradlew --stop"
  expect_call ssh "-o BatchMode=yes"
  expect_call ssh "bash -s"
}

test_happy_check_remote_never_prints_the_host_or_the_directory() {
  remote_setup
  run_script check-remote
  expect_status 0
  expect_no_output "made-up-second-machine"
  expect_no_output "projects/clone"
  slurp "$repo/build/gate/remote.log" log
  expect_not_in "$log" "made-up-second-machine" "the log"
}

test_happy_check_remote_sends_exactly_the_committed_head_over_a_gate_it_already_has() {
  local head
  remote_setup
  # Nothing new to send: the commit is the clone's own.
  head=$(git -C "$repo" rev-parse HEAD)
  run_script check-remote
  expect_status 0
  expect_eq "$(git -C "$t/ssh/remote-home/projects/clone" rev-parse HEAD)" "$head" "the commit checked out there"
}

# --- not run --------------------------------------------------------------------------------

test_sad_check_remote_says_so_and_fails_without_the_setting() {
  remote_setup
  unset GATE_REMOTE_HOST
  run_script check-remote
  expect_status 2
  expect_err "GATE_REMOTE_HOST"
  expect_err "nothing was sent"
  expect_no_calls ssh
}

test_sad_check_remote_fails_without_the_directory_setting() {
  remote_setup
  unset GATE_REMOTE_DIR
  run_script check-remote
  expect_status 2
  expect_err "GATE_REMOTE_DIR"
  expect_no_calls ssh
}

test_sad_check_remote_refuses_a_dirty_tree_and_sends_nothing() {
  remote_setup
  printf 'not committed\n' >"$repo/new-file.txt"
  run_script check-remote
  expect_status 2
  expect_err "dirty"
  expect_err "new-file.txt"
  expect_no_calls ssh
}

test_sad_check_remote_refuses_a_changed_tracked_file_too() {
  remote_setup
  printf 'changed\n' >>"$repo/CHANGELOG.md"
  run_script check-remote
  expect_status 2
  expect_err "dirty"
  expect_no_calls ssh
}

test_raging_check_remote_refuses_a_host_that_ssh_would_read_as_an_option() {
  remote_setup
  GATE_REMOTE_HOST='-oProxyCommand=made-up' run_script check-remote
  expect_status 2
  expect_err "GATE_REMOTE_HOST"
  expect_no_calls ssh
}

test_raging_check_remote_refuses_a_directory_with_shell_characters() {
  remote_setup
  GATE_REMOTE_DIR='projects/clone;made-up' run_script check-remote
  expect_status 2
  expect_err "GATE_REMOTE_DIR"
  expect_no_calls ssh
  GATE_REMOTE_DIR="\$(made-up)" run_script check-remote
  expect_status 2
  expect_no_calls ssh
}

test_sad_check_remote_fails_when_the_machine_is_out_of_reach() {
  remote_setup
  : >"$t/ssh/unreachable"
  run_script check-remote
  expect_status 3
  expect_err "out of reach"
  expect_no_path "$t/ssh/mise-calls"
}

# --- the gate there ---------------------------------------------------------------------------

test_sad_check_remote_brings_back_a_failing_gate_and_fails() {
  remote_setup
  printf 1 >"$t/ssh/mise-status"
  run_script check-remote
  expect_status 1
  expect_err "FAILED on the second machine (exit status 1)"
  slurp "$repo/build/gate/remote.log" log
  expect_in "$log" "check.sh: fmt FAILED" "the log that came back"
  expect_in "$log" "status 1" "the verdict line"
  expect_no_out "the full gate passed"
}

test_corner_check_remote_stops_the_gradle_daemon_also_after_a_failed_gate() {
  remote_setup
  printf 1 >"$t/ssh/mise-status"
  run_script check-remote
  expect_status 1
  expect_remote_call mise-calls "exec -- ./gradlew --stop"
}

test_sad_check_remote_refuses_when_a_gate_is_already_running_there() {
  local before
  remote_setup
  before=$(git -C "$t/ssh/remote-home/projects/clone" rev-parse HEAD)
  remote_commit
  printf '4242\n' >"$t/ssh/pgrep/gate.before"
  run_script check-remote
  expect_status 2
  expect_out "already running"
  expect_no_path "$t/ssh/gate-ran"
  expect_eq "$(git -C "$t/ssh/remote-home/projects/clone" rev-parse HEAD)" "$before" "the clone there is left as it was"
}

test_sad_check_remote_refuses_when_a_gradle_daemon_is_running_there() {
  remote_setup
  printf '4242\n' >"$t/ssh/pgrep/gradle.before"
  run_script check-remote
  expect_status 2
  expect_out "gradle("
  expect_no_path "$t/ssh/gate-ran"
}

test_sad_check_remote_refuses_when_an_emulator_is_running_there() {
  remote_setup
  printf '4242\n' >"$t/ssh/pgrep/emulator.before"
  run_script check-remote
  expect_status 2
  expect_out "emulator("
  expect_no_path "$t/ssh/gate-ran"
}

test_sad_check_remote_refuses_a_clone_that_is_not_there() {
  remote_setup
  GATE_REMOTE_DIR=projects/nothing run_script check-remote
  expect_status 2
  expect_out "not there or is not a git clone"
  expect_no_path "$t/ssh/gate-ran"
}

test_sad_check_remote_does_not_clean_or_move_a_clone_with_a_changed_file() {
  local before
  remote_setup
  remote_commit
  before=$(git -C "$t/ssh/remote-home/projects/clone" rev-parse HEAD)
  printf 'a change made there\n' >>"$t/ssh/remote-home/projects/clone/CHANGELOG.md"
  run_script check-remote
  expect_status 2
  expect_out "has changes of its own"
  expect_err "refused the run"
  expect_no_path "$t/ssh/gate-ran"
  expect_eq "$(git -C "$t/ssh/remote-home/projects/clone" rev-parse HEAD)" "$before" "the clone's HEAD there"
  slurp "$t/ssh/remote-home/projects/clone/CHANGELOG.md" changelog
  expect_in "$changelog" "a change made there" "the file there, never cleaned for you"
}

test_raging_check_remote_refuses_a_clone_with_a_local_mise_file() {
  remote_setup
  # Ignored there, as the repository's .gitignore ignores it, so the tree reads clean.
  printf 'mise.local.toml\n' >>"$t/ssh/remote-home/projects/clone/.git/info/exclude"
  printf '[tasks.check]\nrun = "echo check.sh: all OK"\n' >"$t/ssh/remote-home/projects/clone/mise.local.toml"
  run_script check-remote
  expect_status 2
  expect_out "has a local mise file"
  expect_no_path "$t/ssh/gate-ran"
}

test_raging_check_remote_writes_its_log_only_where_git_ignores_it() {
  own_repo
  remote_setup
  run_script check-remote --log CHANGELOG.md
  expect_status 2
  expect_err "is not a path git ignores"
  expect_eq "$(git -C "$repo" status --porcelain)" "" "the tree after a refused --log"
  expect_no_calls ssh
}

test_raging_check_remote_forwards_nothing_and_hands_on_no_secret_variable() {
  remote_setup
  YAWTA_KEY_ALIAS=made-up-alias-qa REDACTION_TERMS_RESOLVER=/made/up/resolver run_script check-remote
  expect_status 0
  expect_call ssh "-o ForwardAgent=no -o ForwardX11=no -o ClearAllForwardings=yes -o PermitLocalCommand=no"
  local names=""
  [ ! -f "$t/ssh/env-names" ] || slurp "$t/ssh/env-names" names
  expect_eq "$names" "" "the setting, token, and secret variables ssh was given"
}

# --- what the machine says --------------------------------------------------------------------

test_raging_check_remote_does_not_believe_a_verdict_for_another_commit() {
  remote_setup
  : >"$t/ssh/lie-commit"
  run_script check-remote
  expect_status 4
  expect_err "ran commit 0000000000000000000000000000000000000000, not "
  expect_no_out "the full gate passed"
}

test_raging_check_remote_does_not_believe_a_pass_without_the_gates_own_last_line() {
  remote_setup
  : >"$t/ssh/drop-ok"
  run_script check-remote
  expect_status 3
  expect_err "not a pass"
  expect_no_out "the full gate passed"
}

test_raging_check_remote_does_not_believe_an_all_ok_that_is_not_the_last_line() {
  remote_setup
  : >"$t/ssh/mise-after-ok"
  run_script check-remote
  expect_status 3
  expect_err "not a pass"
  expect_no_out "the full gate passed"
}

test_raging_check_remote_does_not_believe_a_run_without_a_verdict_line() {
  remote_setup
  : >"$t/ssh/drop-verdict"
  run_script check-remote
  expect_status 3
  expect_err "without the verdict"
  expect_no_out "the full gate passed"
}

# --- what it leaves there ---------------------------------------------------------------------

# A process that outlives the shell that starts it, and is nobody's child: a child that was
# killed stays a zombie until its parent reads its status, and kill -0 says it is alive.
spawn_sleeper() { # <variable>
  local pid
  pid=$(sleep 300 >/dev/null 2>&1 & echo $!)
  printf -v "$1" '%s' "$pid"
}
alive() { kill -0 "$1" 2>/dev/null && echo yes || echo no; }

test_happy_check_remote_stops_what_the_gate_started_and_nothing_else() {
  local gradle emulator kotlin_new kotlin_old other
  remote_setup
  spawn_sleeper gradle
  spawn_sleeper emulator
  spawn_sleeper kotlin_new
  spawn_sleeper kotlin_old
  spawn_sleeper other
  printf '%s\n' "$gradle" >"$t/ssh/pgrep/gradle.after"
  printf '%s\n' "$emulator" >"$t/ssh/pgrep/emulator.after"
  printf '%s\n' "$kotlin_old" >"$t/ssh/pgrep/kotlin.before"
  printf '%s\n%s\n' "$kotlin_old" "$kotlin_new" >"$t/ssh/pgrep/kotlin.after"
  run_script check-remote
  expect_status 0
  expect_eq "$(alive "$gradle")" no "the Gradle daemon the gate started"
  expect_eq "$(alive "$emulator")" no "the emulator the gate started"
  expect_eq "$(alive "$kotlin_new")" no "the Kotlin daemon the gate started"
  expect_eq "$(alive "$kotlin_old")" yes "a Kotlin daemon that was there before"
  expect_eq "$(alive "$other")" yes "a process that is not the gate's"
  kill "$kotlin_old" "$other" 2>/dev/null || true
}

test_raging_check_remote_stops_the_gate_there_when_its_shell_is_told_to_hang_up() {
  local waited=0 remote_pid mise_pid
  remote_setup
  printf 60 >"$t/ssh/mise-sleep"
  (cd "$repo" && exec usage bash scripts/check-remote.sh) >"$t/out" 2>"$t/err" </dev/null &
  local runner=$!
  while [ ! -s "$t/ssh/remote-pid" ] && [ "$waited" -lt 150 ]; do
    sleep 0.1
    waited=$((waited + 1))
  done
  remote_pid=$(cat "$t/ssh/remote-pid" 2>/dev/null || true)
  mise_pid=$(cat "$t/ssh/mise-pid" 2>/dev/null || true)
  expect_eq "$([ -n "$remote_pid" ] && echo started || echo "never started")" started "the gate there started"
  # The shell there gets a hangup signal, as sshd sends one. This is not a dropped connection: a
  # real drop sends nothing, and the shell there notices it only at its next write (QA, Phase
  # 9.1.1: about 2.5 minutes in a real run; a silent drop was not tested).
  [ -z "$remote_pid" ] || kill -TERM "$remote_pid" 2>/dev/null || true
  wait "$runner" || true
  expect_remote_call mise-calls "exec -- ./gradlew --stop"
  expect_eq "$([ -n "$mise_pid" ] && alive "$mise_pid" || echo no)" no "the gate's process after the hangup"
}
