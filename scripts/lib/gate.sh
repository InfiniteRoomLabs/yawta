# shellcheck shell=bash
# shellcheck disable=SC2034,SC2154 # gate_full is read by run_test in scripts/check.sh, and steps and run_step are the caller's (scripts/check.sh, or a test's stubs)
# The parts of the gate (scripts/check.sh) that decide what a run may call itself: the
# driver that runs the steps and ends a run, and the reader of the unit tests' result
# files. Sourced by scripts/check.sh and by the script tests (scripts/tests/cases/gate.sh),
# which run them without Gradle or a device. Not a script of its own: no shebang, no mise
# task. The caller defines `steps` (the step names, in order) and `run_step <name>`.

# The status of a run that left e2e out (--no-e2e) and passed every other step. It is never
# 0, so no caller, script, or CI job can take that run for a full gate.
gate_not_full_status=3

# gate_say_not_full <exit status>: the last line of a run that left e2e out, printed by the
# EXIT trap, so it is the last line whatever ended the run (a failed step, the dirty-tree
# check, or the end).
gate_say_not_full() {
  echo
  if [ "$1" -eq "$gate_not_full_status" ]; then
    echo "check.sh: NOT a full gate: e2e was left out by --no-e2e; every other step passed, and the exit status is $gate_not_full_status, never 0"
  else
    echo "check.sh: NOT a full gate: e2e was left out by --no-e2e, and the run FAILED (exit status $1)"
  fi
}

# gate_timed <step>: runs the step and says how long it took (SECONDS is bash's own clock),
# so a slow step shows in the log of any run, local, remote, or CI.
gate_timed() {
  local began=$SECONDS
  run_step "$1"
  echo "check.sh: step $1 took $((SECONDS - began)) s"
}

# gate_drive <step or all> <true|false for --no-e2e>: runs one step, or every step of
# `steps` in order, and then holds the tree to HEAD. A step that fails ends the run (the
# caller runs under `set -e`). With --no-e2e the e2e step is left out and the run never
# ends with status 0. Refused: --no-e2e with a single step (there is no gate to be partial
# of), and --no-e2e where a CI service says it is one (CI and GITHUB_ACTIONS are set by
# GitHub's runners and by most others), so a workflow that came to pass the flag would
# fail, not go green without the device tests.
gate_drive() {
  local step=$1 no_e2e=$2 s dirty
  gate_full=0
  if [ "$no_e2e" = true ]; then
    if [ "$step" != all ]; then
      echo "check.sh: --no-e2e leaves e2e out of the whole gate; it means nothing for the single step '$step'" >&2
      exit 2
    fi
    if [ -n "${CI:-}" ] || [ -n "${GITHUB_ACTIONS:-}" ]; then
      echo "check.sh: --no-e2e is refused where CI or GITHUB_ACTIONS is set: a CI run and a release run every step" >&2
      exit 2
    fi
    trap 'gate_say_not_full $?' EXIT
  fi
  if [ "$step" = all ]; then
    gate_full=1
    for s in "${steps[@]}"; do
      if [ "$s" = e2e ] && [ "$no_e2e" = true ]; then
        echo "== e2e =="
        echo "e2e: left out by --no-e2e; this run is NOT a full gate"
        continue
      fi
      gate_timed "$s"
    done
  else
    gate_timed "$step"
  fi

  # A green gate describes the working tree, so it must equal HEAD.
  dirty=$(git status --porcelain)
  if [ -n "$dirty" ]; then
    echo
    echo "!! gate ran on a DIRTY tree -- this result describes disk, not HEAD:"
    echo "$dirty"
    echo
    echo "check.sh: $step FAILED (dirty tree)"
    exit 1
  fi

  if [ "$no_e2e" = true ]; then
    exit "$gate_not_full_status"
  fi
  echo "check.sh: $step OK"
}

# gate_unit_results <results directory>: reads the TEST-*.xml files of the unit test task
# and fails when none is there, when they hold no test, and when a test failed (printing
# each by its class and name, with its message). A green Gradle task proves nothing when
# no test ran (TESTING.md), so this reads what the task wrote.
gate_unit_results() {
  local dir=$1 files line tests=0 skipped=0 failures=0 errors=0
  local -a list=()
  mapfile -t list < <(find "$dir" -type f -name 'TEST-*.xml' 2>/dev/null | sort)
  if [ "${#list[@]}" -eq 0 ]; then
    echo "unit tests: no result file under $dir, so no unit test ran (this step fails rather than passes on nothing)"
    return 1
  fi
  files=${#list[@]}
  while IFS= read -r line; do
    if [[ "$line" =~ [[:space:]]tests=\"([0-9]+)\" ]]; then tests=$((tests + BASH_REMATCH[1])); fi
    if [[ "$line" =~ [[:space:]]skipped=\"([0-9]+)\" ]]; then skipped=$((skipped + BASH_REMATCH[1])); fi
    if [[ "$line" =~ [[:space:]]failures=\"([0-9]+)\" ]]; then failures=$((failures + BASH_REMATCH[1])); fi
    if [[ "$line" =~ [[:space:]]errors=\"([0-9]+)\" ]]; then errors=$((errors + BASH_REMATCH[1])); fi
  done < <(grep -h -m1 '<testsuite ' "${list[@]}" || true)
  if [ "$((failures + errors))" -gt 0 ]; then
    gate_print_failures "${list[@]}"
    echo "unit tests: $tests ran in $files result files, $((failures + errors)) FAILED, $skipped skipped"
    return 1
  fi
  if [ "$tests" -eq 0 ]; then
    echo "unit tests: $files result files hold no test, so no unit test ran (this step fails rather than passes on nothing)"
    return 1
  fi
  echo "unit tests: $tests ran in $files result files, 0 failed, $skipped skipped"
}

# gate_print_failures <result files...>: each failed test, its message, and the frames of
# this app's own code.
gate_print_failures() {
  awk '
    function attr(name,   v) {
      v = $0
      if (!sub(".*[[:space:]]" name "=\"", "", v)) return ""
      sub(/".*/, "", v)
      return v
    }
    function show(s) {
      if (sub(/<\/(failure|error)>.*/, "", s)) body = 0
      if (s == "" || s ~ /^[[:space:]]+\.\.\. [0-9]+ more/) return
      if (s ~ /^[[:space:]]+at / && s !~ /^[[:space:]]+at com\.infiniteroomlabs\./) return
      sub(/^[[:space:]]+/, "  ", s)
      gsub(/&lt;/, "<", s); gsub(/&gt;/, ">", s); gsub(/&quot;/, "\"", s)
      gsub(/&apos;/, "\047", s); gsub(/&amp;/, "\\&", s)
      print "    " s
    }
    /<testcase[[:space:]]/ { test = attr("classname") "." attr("name") }
    /<(failure|error)[[:space:]>\/]/ {
      print "unit tests: FAILED " test
      if ($0 ~ /<(failure|error)[^>]*\/>/) { show(attr("message")); next }
      body = 1
      line = $0
      sub(/.*<(failure|error)[^>]*>/, "", line)
      show(line)
      next
    }
    body { show($0) }
  ' "$@" 2>/dev/null || true
}

# gate_unit_task_ran <gradle log>: the unit test task ran in that run. With --console=plain
# Gradle prints "> Task <path>" for a task it executed and "> Task <path> UP-TO-DATE",
# "FROM-CACHE", "SKIPPED", or "NO-SOURCE" for one it did not, so a run whose log has no
# executed line (or only the other kind) is not a run of the tests, whatever files lie on disk.
gate_unit_task_ran() {
  local log=$1 task=:app:testDebugUnitTest
  if grep -Eq "^> Task $task (UP-TO-DATE|FROM-CACHE|SKIPPED|NO-SOURCE)\$" "$log"; then
    echo "unit tests: Gradle did not run $task (it reports the task as up to date, cached, or skipped), so the result files are an earlier run's"
    return 1
  fi
  if ! grep -Eq "^> Task $task( FAILED)?\$" "$log"; then
    echo "unit tests: the Gradle log has no line for $task running, so no unit test ran in this step"
    return 1
  fi
}
