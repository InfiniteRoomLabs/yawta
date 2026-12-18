# shellcheck shell=bash
# shellcheck disable=SC2034,SC2329 # gate_run sets status and steps for the assertions and defines the stub steps the driver calls
# shellcheck disable=SC2016,SC1003 # scripts/check.sh's text is matched literally: its $ and backslashes are not meant to expand
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh and lib.sh, which source this file
# The gate's driver and its reader of the unit tests' result files (scripts/lib/gate.sh), run
# with stub steps and made-up result files: no Gradle, no device. What the real steps do is
# the gate's own business (a planted failure turns each red, in the phase's QA report); what is
# tested here is what a run may call itself and what counts as "the unit tests ran".

# --- the driver -------------------------------------------------------------------------------

# gate_run <step or all> <true|false for --no-e2e> [NAME=value]: the driver in the test's
# throwaway repository with a stub for each step (it records "<step> full=<0|1>" in $t/steps and
# fails when $t/fail-step names it), under `set -e` as scripts/check.sh runs it. Sets
# $status, $out, $err. CI and GITHUB_ACTIONS are unset unless the third argument sets one.
gate_run() {
  # No `|| ...` on the subshell below: set -e is ignored in everything a command of an or-list
  # runs, which would make a failing stub step not stop the driver, as it does in check.sh.
  (
    cd "$repo" || exit 99
    unset CI GITHUB_ACTIONS
    [ -z "${3:-}" ] || export "${3?}"
    set -euo pipefail
    # shellcheck source=/dev/null
    source scripts/lib/gate.sh
    steps=(fmt lint banned test cover build e2e arch)
    run_step() {
      echo "== $1 =="
      echo "$1 full=$gate_full" >>"$t/steps"
      if [ -f "$t/fail-step" ] && [ "$(<"$t/fail-step")" = "$1" ]; then
        echo "$1: made-up failure"
        return 1
      fi
      if [ -f "$t/exit0-step" ] && [ "$(<"$t/exit0-step")" = "$1" ]; then
        echo "$1: a made-up step that ends the shell with status 0"
        exit 0
      fi
      if [ -f "$t/fail3-step" ] && [ "$(<"$t/fail3-step")" = "$1" ]; then
        echo "$1: a made-up failure with status 3"
        return 3
      fi
    }
    gate_drive "$1" "$2"
  ) >"$t/out" 2>"$t/err" </dev/null
  status=$?
  slurp "$t/out" out
  slurp "$t/err" err
  steps_ran=""
  [ ! -f "$t/steps" ] || slurp "$t/steps" steps_ran
}
last_line() { printf '%s' "${1##*$'\n'}"; }

test_happy_gate_runs_every_step_in_order_and_ends_all_ok() {
  gate_run all false
  expect_status 0
  expect_eq "${steps_ran//$'\n'/ }" "fmt full=1 lint full=1 banned full=1 test full=1 cover full=1 build full=1 e2e full=1 arch full=1" "the steps that ran, and that each knew it was in a whole gate"
  expect_eq "$(last_line "$out")" "check.sh: all OK" "the last line"
}

test_happy_gate_says_how_long_each_step_took() {
  local step
  gate_run all false
  expect_status 0
  for step in fmt lint banned test cover build e2e arch; do
    expect_in "$out" "check.sh: step $step took " "the line of $step"
  done
  # The time lines come before the verdict: the last line stays the verdict.
  expect_eq "$(last_line "$out")" "check.sh: all OK" "the last line"
}

test_happy_gate_runs_a_single_step_alone_and_knows_it_is_not_the_whole_gate() {
  gate_run test false
  expect_status 0
  expect_eq "$steps_ran" "test full=0" "the steps that ran"
  expect_eq "$(last_line "$out")" "check.sh: test OK" "the last line"
}

test_sad_gate_stops_at_the_first_failing_step() {
  printf banned >"$t/fail-step"
  gate_run all false
  expect_status 1
  expect_eq "${steps_ran//$'\n'/ }" "fmt full=1 lint full=1 banned full=1" "the steps that ran"
  expect_no_out "all OK"
}

test_sad_gate_fails_on_a_dirty_tree_even_when_every_step_passed() {
  own_repo
  printf 'not committed\n' >"$repo/stray.txt"
  gate_run all false
  expect_status 1
  expect_out "gate ran on a DIRTY tree"
  expect_out "stray.txt"
  expect_eq "$(last_line "$out")" "check.sh: all FAILED (dirty tree)" "the last line"
}

test_happy_gate_leaves_e2e_out_on_request_and_never_exits_zero() {
  gate_run all true
  expect_status 3
  expect_eq "${steps_ran//$'\n'/ }" "fmt full=1 lint full=1 banned full=1 test full=1 cover full=1 build full=1 arch full=1" "the steps that ran"
  expect_out "e2e: left out by --no-e2e"
  expect_in "$(last_line "$out")" "NOT a full gate" "the last line"
  expect_in "$(last_line "$out")" "never 0" "the last line"
  expect_no_out "all OK"
}

test_sad_gate_without_e2e_says_it_is_not_a_full_gate_when_a_step_fails_too() {
  printf cover >"$t/fail-step"
  gate_run all true
  expect_status 1
  expect_in "$(last_line "$out")" "NOT a full gate" "the last line"
  expect_in "$(last_line "$out")" "FAILED" "the last line"
  expect_eq "${steps_ran//$'\n'/ }" "fmt full=1 lint full=1 banned full=1 test full=1 cover full=1" "the steps that ran"
}

test_sad_gate_without_e2e_says_it_is_not_a_full_gate_on_a_dirty_tree_too() {
  own_repo
  printf 'not committed\n' >"$repo/stray.txt"
  gate_run all true
  expect_status 1
  expect_in "$(last_line "$out")" "NOT a full gate" "the last line"
}

test_raging_gate_never_ends_zero_when_a_step_exits_zero_early() {
  printf lint >"$t/exit0-step"
  gate_run all false
  expect_status 1
  expect_eq "${steps_ran//$'\n'/ }" "fmt full=1 lint full=1" "the steps that ran"
  expect_out "a step ended the run early with status 0"
  expect_no_out "all OK"
  rm -f "$t/steps"
  gate_run all true
  expect_status 1
  expect_in "$(last_line "$out")" "FAILED (exit status 1)" "the last line"
  expect_no_out "every other step passed"
}

test_raging_gate_without_e2e_keeps_status_three_for_a_pass() {
  # A step that fails with 3 must not read as the not-full pass, in text or in status.
  printf cover >"$t/fail3-step"
  gate_run all true
  expect_status 1
  expect_in "$(last_line "$out")" "FAILED (exit status 1)" "the last line"
  expect_no_out "every other step passed"
}

test_sad_gate_refuses_to_leave_e2e_out_of_a_single_step() {
  gate_run fmt true
  expect_status 2
  expect_err "--no-e2e"
  expect_err "single step"
  expect_eq "$steps_ran" "" "the steps that ran"
}

test_raging_gate_refuses_to_leave_e2e_out_where_ci_is_set() {
  gate_run all true CI=true
  expect_status 2
  expect_err "CI"
  expect_eq "$steps_ran" "" "the steps that ran"
  rm -f "$t/steps"
  gate_run all true GITHUB_ACTIONS=true
  expect_status 2
  expect_err "GITHUB_ACTIONS"
  expect_eq "$steps_ran" "" "the steps that ran"
}

test_raging_gate_in_ci_runs_e2e_like_any_other_step() {
  gate_run all false CI=true
  expect_status 0
  expect_in "$steps_ran" "e2e full=1" "the steps that ran"
}

test_raging_the_workflows_cannot_reach_the_flag() {
  local file body lines line
  for file in "$repo_root"/.github/workflows/*.yml; do
    slurp "$file" body
    expect_not_in "$body" "no-e2e" "${file##*/}"
    expect_not_in "$body" "no_e2e" "${file##*/}"
    # Every line that starts the gate starts it whole: `mise run check` and nothing after it.
    lines=$(grep -nE '^[[:space:]]*(-[[:space:]]+)?run:.*(mise run check|check\.sh)' "$file" || true)
    while IFS= read -r line; do
      [ -n "$line" ] || continue
      expect_in "$line" "- run: mise run check" "a gate line of ${file##*/}"
      [[ "$line" =~ run:\ mise\ run\ check$ ]] || note_failure "the gate line of ${file##*/} is not exactly 'mise run check': $line"
    done <<<"$lines"
  done
  # The one place that runs the gate in CI is there at all: a test of "no line starts it wrongly"
  # that finds no line would pass for a workflow without a gate.
  slurp "$repo_root/.github/workflows/ci.yml" body
  expect_in "$body" "- run: mise run check" "ci.yml"
}

# --- the unit tests' result files ---------------------------------------------------------------

# unit_xml <directory> <class> <tests> <skipped> <failures> <errors> [failing test name]: a result
# file as Gradle writes it, with the failure element when a failing test is named.
unit_xml() {
  local body='' dir=$1
  mkdir -p "$dir"
  if [ -n "${7:-}" ]; then
    body="  <testcase name=\"$7\" classname=\"$2\" time=\"0.1\">"$'\n'"    <failure message=\"expected:&lt;1&gt; but was:&lt;2&gt;\" type=\"java.lang.AssertionError\">java.lang.AssertionError: expected:&lt;1&gt; but was:&lt;2&gt;"$'\n'"	at com.infiniteroomlabs.yawta.SomeTest.$7(SomeTest.kt:12)"$'\n'"	at org.junit.Something.run(Something.java:1)"$'\n'"</failure>"$'\n'"  </testcase>"$'\n'
  fi
  printf '<?xml version="1.0" encoding="UTF-8"?>\n<testsuite name="%s" tests="%s" skipped="%s" failures="%s" errors="%s" timestamp="2026-12-17T22:38:37.251Z" hostname="made-up" time="1.0">\n  <properties/>\n%s</testsuite>\n' \
    "$2" "$3" "$4" "$5" "$6" "$body" >"$dir/TEST-$2.xml"
}

test_happy_unit_results_count_every_test_of_every_file() {
  # shellcheck source=/dev/null
  source "$repo/scripts/lib/gate.sh"
  unit_xml "$t/results" com.example.AlphaTest 4 0 0 0
  unit_xml "$t/results" com.example.BetaTest 3 0 0 0
  call gate_unit_results "$t/results"
  expect_status 0
  expect_out "7 ran in 2 result files, 0 failed, 0 skipped"
}

test_sad_unit_results_fail_when_there_is_no_result_file() {
  # shellcheck source=/dev/null
  source "$repo/scripts/lib/gate.sh"
  call gate_unit_results "$t/never-made"
  expect_status 1
  expect_out "no result file"
  mkdir -p "$t/empty"
  call gate_unit_results "$t/empty"
  expect_status 1
  expect_out "no result file"
}

test_sad_unit_results_fail_when_the_files_hold_no_test() {
  # shellcheck source=/dev/null
  source "$repo/scripts/lib/gate.sh"
  unit_xml "$t/results" com.example.AlphaTest 0 0 0 0
  call gate_unit_results "$t/results"
  expect_status 1
  expect_out "hold no test"
}

test_raging_unit_results_fail_for_a_file_that_is_not_a_result() {
  # shellcheck source=/dev/null
  source "$repo/scripts/lib/gate.sh"
  mkdir -p "$t/results"
  printf 'nothing to see here\n' >"$t/results/TEST-com.example.AlphaTest.xml"
  call gate_unit_results "$t/results"
  expect_status 1
  expect_out "hold no test"
}

test_sad_unit_results_name_the_failing_test_and_its_message() {
  # shellcheck source=/dev/null
  source "$repo/scripts/lib/gate.sh"
  unit_xml "$t/results" com.example.AlphaTest 4 0 0 0
  unit_xml "$t/results" com.example.BetaTest 3 0 1 0 sad_a_made_up_failure
  call gate_unit_results "$t/results"
  expect_status 1
  expect_out "unit tests: FAILED com.example.BetaTest.sad_a_made_up_failure"
  expect_out "expected:<1> but was:<2>"
  expect_out "SomeTest.kt:12"
  expect_no_out "org.junit.Something"
  expect_out "1 FAILED"
}

test_sad_unit_results_fail_on_an_error_too() {
  # shellcheck source=/dev/null
  source "$repo/scripts/lib/gate.sh"
  unit_xml "$t/results" com.example.BetaTest 3 0 0 1 sad_a_made_up_error
  call gate_unit_results "$t/results"
  expect_status 1
  expect_out "unit tests: FAILED com.example.BetaTest.sad_a_made_up_error"
}

test_sad_unit_results_fail_on_a_skipped_test_and_name_it() {
  # shellcheck source=/dev/null
  source "$repo/scripts/lib/gate.sh"
  mkdir -p "$t/results"
  printf '%s\n' '<?xml version="1.0" encoding="UTF-8"?>' \
    '<testsuite name="com.example.AlphaTest" tests="2" skipped="1" failures="0" errors="0" timestamp="2026-12-18T00:00:00Z" hostname="made-up" time="1.0">' \
    '  <testcase name="happy_runs" classname="com.example.AlphaTest" time="0.1"/>' \
    '  <testcase name="edge_a_made_up_skip" classname="com.example.AlphaTest" time="0.0">' \
    '    <skipped/>' '  </testcase>' '</testsuite>' >"$t/results/TEST-com.example.AlphaTest.xml"
  call gate_unit_results "$t/results"
  expect_status 1
  expect_out "unit tests: SKIPPED com.example.AlphaTest.edge_a_made_up_skip"
  expect_out "1 SKIPPED"
}

# unit_cases <directory> <class> <test names...>: a result file of passing tests, each its testcase.
unit_cases() {
  local dir=$1 cls=$2 name body=''
  shift 2
  mkdir -p "$dir"
  for name in "$@"; do body+="  <testcase name=\"$name\" classname=\"$cls\" time=\"0.1\"/>"$'\n'; done
  printf '<?xml version="1.0" encoding="UTF-8"?>\n<testsuite name="%s" tests="%s" skipped="0" failures="0" errors="0" timestamp="2026-12-18T00:00:00Z" hostname="made-up" time="1.0">\n%s</testsuite>\n' \
    "$cls" "$#" "$body" >"$dir/TEST-$cls.xml"
}

# unit_source <directory> <package> <class> <test names...>: a Kotlin test class with those tests.
unit_source() {
  local dir=$1/${2//.//} pkg=$2 cls=$3 name
  shift 3
  mkdir -p "$dir"
  {
    printf 'package %s\n\nimport org.junit.Test\n\nclass %s {\n' "$pkg" "$cls"
    for name in "$@"; do printf '    @Test\n    fun %s() {\n    }\n\n' "$name"; done
    printf '    private class Helper\n}\n'
  } >"$dir/$cls.kt"
}

test_happy_unit_results_find_every_test_of_the_sources() {
  # shellcheck source=/dev/null
  source "$repo/scripts/lib/gate.sh"
  unit_source "$t/src" com.example AlphaTest happy_one sad_two
  unit_source "$t/src" com.example.other BetaTest edge_three
  unit_cases "$t/results" com.example.AlphaTest happy_one sad_two
  unit_cases "$t/results" com.example.other.BetaTest edge_three
  call gate_unit_results "$t/results" "$t/src"
  expect_status 0
  expect_out "3 ran in 2 result files, 0 failed, 0 skipped, every test of $t/src"
}

test_raging_unit_results_fail_when_a_test_of_the_sources_did_not_run() {
  # A filter that drops a class, or a runner that finds no SDK for one, leaves no result and
  # no skip: only the sources say the test exists.
  # shellcheck source=/dev/null
  source "$repo/scripts/lib/gate.sh"
  unit_source "$t/src" com.example AlphaTest happy_one sad_two
  unit_source "$t/src" com.example.other BetaTest edge_three
  unit_cases "$t/results" com.example.AlphaTest happy_one
  call gate_unit_results "$t/results" "$t/src"
  expect_status 1
  expect_out "  com.example.AlphaTest sad_two"
  expect_out "  com.example.other.BetaTest edge_three"
  expect_out "but 2 tests of the sources did not run"
}

# --- "Gradle ran the task" ----------------------------------------------------------------------

# gradle_log <lines...>: a console log of the plain kind Gradle prints.
gradle_log() {
  printf '%s\n' "$@" >"$t/gradle.log"
}

test_happy_unit_task_ran_when_the_log_shows_the_task_executing() {
  # shellcheck source=/dev/null
  source "$repo/scripts/lib/gate.sh"
  gradle_log "> Task :app:compileDebugKotlin" "> Task :app:testDebugUnitTest" "BUILD SUCCESSFUL"
  call gate_unit_task_ran "$t/gradle.log"
  expect_status 0
}

test_happy_unit_task_ran_even_when_it_failed() {
  # shellcheck source=/dev/null
  source "$repo/scripts/lib/gate.sh"
  gradle_log "> Task :app:testDebugUnitTest FAILED"
  call gate_unit_task_ran "$t/gradle.log"
  expect_status 0
}

test_sad_unit_task_did_not_run_when_gradle_says_up_to_date_cached_or_skipped() {
  local kind
  # shellcheck source=/dev/null
  source "$repo/scripts/lib/gate.sh"
  for kind in UP-TO-DATE FROM-CACHE SKIPPED NO-SOURCE; do
    gradle_log "> Task :app:testDebugUnitTest $kind"
    call gate_unit_task_ran "$t/gradle.log"
    expect_status 1
    expect_out "did not run"
  done
}

test_sad_unit_task_did_not_run_when_the_log_never_names_it() {
  # shellcheck source=/dev/null
  source "$repo/scripts/lib/gate.sh"
  gradle_log "> Task :app:compileDebugKotlin" "BUILD SUCCESSFUL"
  call gate_unit_task_ran "$t/gradle.log"
  expect_status 1
  expect_out "no line"
}

test_raging_unit_task_mentioned_in_another_line_is_not_a_run() {
  # shellcheck source=/dev/null
  source "$repo/scripts/lib/gate.sh"
  gradle_log "note: > Task :app:testDebugUnitTest is not a line of its own" "  > Task :app:testDebugUnitTest"
  call gate_unit_task_ran "$t/gradle.log"
  expect_status 1
}

# --- what scripts/check.sh does with them (read as text: its steps need Gradle and a device) -------

test_sad_the_steps_that_run_unit_tests_run_them_again_read_the_files_and_drop_the_old_ones() {
  local body count
  slurp "$repo_root/scripts/check.sh" body
  # `test` alone: the task, rerun, with coverage off; `cover`: the same task rerun under Kover.
  expect_in "$body" 'gradle :app:testDebugUnitTest --rerun >"$log" 2>&1' "the test step"
  expect_in "$body" ':app:testDebugUnitTest --rerun \' "the cover step's Gradle call"
  expect_in "$body" '-Pyawta.coverage=true --continue' "the cover step's Gradle call"
  # Both read the log and the result files after the run, and both delete the old result files first.
  count=$(grep -c 'gate_unit_verdict "\$status" "\$log"' "$repo_root/scripts/check.sh" || true)
  expect_eq "$count" 2 "the places that read the log and the result files after a run"
  count=$(grep -c 'rm -rf "\$unit_results"' "$repo_root/scripts/check.sh" || true)
  expect_eq "$count" 2 "the places that delete the old result files before a run"
  # In a whole gate the test step leaves the unit tests to cover, which runs them once.
  expect_in "$body" 'if [ "${gate_full:-0}" = 1 ]; then' "the test step"
}
