# shellcheck shell=bash
# shellcheck disable=SC2034,SC2154 # gate_full is read by run_test in scripts/check.sh, gate_done and gate_no_e2e by the EXIT trap, and steps and run_step are the caller's (scripts/check.sh, or a test's stubs)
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
  if [ "$1" -eq "$gate_not_full_status" ] && [ "${gate_done:-0}" = 1 ]; then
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
# gate_end <exit status>: the EXIT trap of every run. A run ends with status 0 only when the
# driver reached its own last line (gate_done): an `exit 0` anywhere in a step would otherwise
# end the gate green with steps, the dirty-tree check, and the verdict line never run. The not-
# full status 3 stays the mark of a run without e2e that passed: a step that fails with 3 ends 1.
gate_end() {
  local status=$1
  trap - EXIT
  if [ "${gate_done:-0}" != 1 ]; then
    if [ "$status" -eq 0 ]; then
      echo "check.sh: a step ended the run early with status 0, before the gate's last line; not a pass"
      status=1
    elif [ "$status" -eq "$gate_not_full_status" ]; then
      status=1
    fi
  fi
  if [ "$gate_no_e2e" = true ]; then gate_say_not_full "$status"; fi
  exit "$status"
}

gate_drive() {
  local step=$1 no_e2e=$2 s dirty
  gate_full=0
  gate_done=0
  gate_no_e2e=$no_e2e
  if [ "$no_e2e" = true ]; then
    if [ "$step" != all ]; then
      echo "check.sh: --no-e2e leaves e2e out of the whole gate; it means nothing for the single step '$step'" >&2
      exit 2
    fi
    if [ -n "${CI:-}" ] || [ -n "${GITHUB_ACTIONS:-}" ]; then
      echo "check.sh: --no-e2e is refused where CI or GITHUB_ACTIONS is set: a CI run and a release run every step" >&2
      exit 2
    fi
  fi
  trap 'gate_end $?' EXIT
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

  gate_done=1
  if [ "$no_e2e" = true ]; then
    exit "$gate_not_full_status"
  fi
  echo "check.sh: $step OK"
}

# gate_unit_results <results directory> [<test sources directory>]: reads the TEST-*.xml files of
# the unit test task and fails when none is there, when they hold no test, when a test failed
# (printing each by its class and name, with its message), and when a test was skipped. With the
# sources, it also fails when a test of the sources is not in the results: a filter in the build
# file or an init script, a runner that finds no SDK for a test, or a run that ended early leaves
# a test out without a skip. A green Gradle task proves nothing when no test ran (TESTING.md), so
# this reads what the task wrote.
gate_unit_results() {
  local dir=$1 sources=${2:-} files line tests=0 skipped=0 failures=0 errors=0 missing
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
    gate_print_failures "unit tests" "${list[@]}"
    echo "unit tests: $tests ran in $files result files, $((failures + errors)) FAILED, $skipped skipped"
    return 1
  fi
  if [ "$tests" -eq 0 ]; then
    echo "unit tests: $files result files hold no test, so no unit test ran (this step fails rather than passes on nothing)"
    return 1
  fi
  if [ "$skipped" -gt 0 ]; then
    gate_print_skipped "${list[@]}"
    echo "unit tests: $tests ran in $files result files, $skipped SKIPPED (a skipped test did not run; this step fails rather than passes without it)"
    return 1
  fi
  if [ -n "$sources" ]; then
    missing=$(LC_ALL=C comm -23 <(gate_source_tests "$sources") \
      <(grep -ho '<testcase name="[^"]*" classname="[^"]*"' "${list[@]}" |
        sed -E 's/<testcase name="([^"]*)" classname="([^"]*)"/\2 \1/' | LC_ALL=C sort -u))
    if [ -n "$missing" ]; then
      echo "unit tests: these tests of $sources are not in the results (a filter, a runner that found no SDK for them, or a run that ended early):"
      printf '%s\n' "$missing" | head -n 20 | sed 's/^/  /'
      echo "unit tests: $tests ran in $files result files, but $(printf '%s\n' "$missing" | wc -l | tr -d ' ') tests of the sources did not run"
      return 1
    fi
  fi
  echo "unit tests: $tests ran in $files result files, 0 failed, $skipped skipped${sources:+, every test of $sources}"
}

# gate_print_skipped <result files...>: each skipped test by its class and name.
gate_print_skipped() {
  awk '
    /<testcase[[:space:]]/ {
      c = $0; sub(/.*classname="/, "", c); sub(/".*/, "", c)
      n = $0; sub(/.*<testcase name="/, "", n); sub(/".*/, "", n)
    }
    /<skipped/ { print "unit tests: SKIPPED " c "." n }
  ' "$@" 2>/dev/null || true
}

# gate_source_tests <directory>: "<package>.<class> <name>" for every function under an annotation
# named Test in the Kotlin files under the directory, one test class a file (the first class it
# declares), sorted. The reading is the e2e step's (scripts/check.sh, e2e_expected_tests).
gate_source_tests() {
  find "$1" -type f -name '*.kt' 2>/dev/null | LC_ALL=C sort | while IFS= read -r f; do
    awk '
      /^[[:space:]]*(\/\/|\/?\*)/ { next }
      /^package[[:space:]]/ { pkg = $2 }
      /^(public[[:space:]]+|internal[[:space:]]+|open[[:space:]]+)*class[[:space:]]/ && cls == "" {
        cls = $0
        sub(/.*class[[:space:]]+/, "", cls)
        sub(/[^[:alnum:]_].*/, "", cls)
      }
      /@([[:alnum:]_]+\.)*Test([[:space:](]|$)/ { pending = 1 }
      pending && /fun[[:space:]]/ {
        name = $0
        sub(/.*fun[[:space:]]+/, "", name)
        sub(/^`/, "", name)
        sub(/[`(].*/, "", name)
        print pkg "." cls " " name
        pending = 0
      }
    ' "$f"
  done | LC_ALL=C sort -u
}

# gate_print_failures <label> <result files...>: each failed test, its message, and the frames
# of this app's own code (the unit tests' and the e2e step's result files are of one format).
gate_print_failures() {
  local label=$1
  shift
  awk -v label="$label" '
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
      print label ": FAILED " test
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

# gate_unit_verdict <gradle status> <gradle log> <results directory> <test sources directory>: what a
# run of the unit tests must show, wherever it was run. A failed run keeps its status and names what
# failed; a run Gradle calls good must also show the task executing and result files with tests, no
# failure, no skip, and every test of the sources.
gate_unit_verdict() {
  if [ "$1" -ne 0 ]; then
    gate_unit_results "$3" "$4" || true
    return "$1"
  fi
  gate_unit_task_ran "$2" && gate_unit_results "$3" "$4"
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
