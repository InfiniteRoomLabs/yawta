#!/usr/bin/env -S usage bash
#USAGE arg "[step]" help="A single gate step (fmt, lint, banned, test, cover, build, e2e, arch), or 'all' (default: all)"
#USAGE flag "--no-e2e" help="Leave the e2e step (the emulator) out of a whole run. Such a run is NOT a full gate: its last line says so and its exit status is 3, never 0. Refused with a single step and where CI is set"

set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$repo_root"
step="${usage_step:-all}"
no_e2e="${usage_no_e2e:-false}"

# shellcheck source=lib/gate.sh
source scripts/lib/gate.sh

# The gate (spec section 10). Every step is also runnable alone:
# `mise run check -- <step>`. Gradle runs only through the committed wrapper.

# --warning-mode=fail and --dependency-verification strict on the command line
# outrank any gradle.properties, the one in the Gradle user home included, so
# no machine can relax them (a `lenient` verification mode there would turn a
# changed checksum into a log line). Only the `cover` step passes another
# warning mode (see run_cover); every Gradle call passes strict verification.
gradle() {
  ./gradlew --console=plain --warning-mode=fail --dependency-verification strict "$@" || {
    local status=$?
    forget_configuration
    return "$status"
  }
}

# A deprecation raised while Gradle configures the build fails only the run
# that stores the configuration cache entry: Gradle stores it anyway, and a
# rerun reuses it without configuring, so it passes. After any failed Gradle
# step the entries are dropped, so the next run configures (and fails) again.
forget_configuration() {
  rm -rf .gradle/configuration-cache || true
}

run_fmt() {
  echo "== fmt =="
  gradle ktlintCheck
}

# The shell linter: shellcheck over every file under scripts/ (the gate's own script, the
# release scripts, the sourced library, the script tests and their fakes), warnings as
# errors (any finding fails; the lowest severity is style). The shell is named
# (--shell=bash), since the `usage` shebang and the sourced files name none; -x follows
# `source` and --source-path=SCRIPTDIR finds the library from each script's own directory.
# An exclusion is a `# shellcheck disable=SCnnnn # reason` comment next to the line it
# is for, never a switch here. A planted violation turns this step red (TESTING.md).
run_shellcheck() {
  local files=() file
  while IFS= read -r file; do
    [ -f "$file" ] && files+=("$file")
  done < <(git ls-files --cached --others --exclude-standard -- scripts | sort -u)
  if [ "${#files[@]}" -eq 0 ]; then
    echo "lint: found no script under scripts/ to check; this step fails rather than passes on nothing"
    return 1
  fi
  # Nothing outside this line can relax it: SHELLCHECK_OPTS would be prepended to it, and
  # without --norc a .shellcheckrc in any directory above a script, the user's own one, or
  # the linter's keys in an .editorconfig (read since 0.12.0) would add exclusions.
  env -u SHELLCHECK_OPTS shellcheck --norc -x --shell=bash --source-path=SCRIPTDIR --severity=style "${files[@]}"
  # Every exclusion names its codes and says why; none switches off all of them.
  local bare
  bare=$(grep -nHE '#[[:space:]]*shellcheck[[:space:]]+disable=' "${files[@]}" |
    grep -vE '#[[:space:]]*shellcheck[[:space:]]+disable=SC[0-9]{4}(,SC[0-9]{4})*[[:space:]]+#[[:space:]]*[^[:space:]]' |
    grep -vE '^scripts/check\.sh:[0-9]+:# An exclusion is a ' || true)
  if [ -n "$bare" ]; then
    echo "$bare"
    echo "lint: a shellcheck exclusion without its codes and a '# reason' after them (TESTING.md)"
    return 1
  fi
  echo "lint: shellcheck 0 findings in ${#files[@]} scripts"
}

run_lint() {
  echo "== lint =="
  run_shellcheck
  # --continue: report detekt and both Lint variants even when one fails.
  if ! gradle --continue detekt :app:lintDebug :app:lintRelease; then
    # Lint prints only a variant's first error to the console; the text
    # reports hold every one.
    for report in app/build/reports/lint-results-*.txt; do
      [ -f "$report" ] || continue
      echo "--- $report"
      cat "$report"
    done
    return 1
  fi
}

# Files the grep rules look at: tracked and new (not ignored) sources and
# resources, never the docs that describe the rules.
banned_files() {
  git ls-files --cached --others --exclude-standard -- \
    '*.kt' '*.kts' '*.java' '*.xml' '*.pro' '*.keep' '*.yml' '*.toml' |
    { grep -vE '^(docs|\.github)/' || true; } | sort -u
}

# banned_report <headline> <hits>: prints the hits and marks the step failed.
banned_report() {
  [ -n "$2" ] || return 0
  echo "banned: $1:"
  echo "$2"
  failed=1
}

run_banned() {
  echo "== banned =="
  local failed=0 files hits
  local issue_link='https://github\.com/InfiniteRoomLabs/yawta/issues/[0-9]+([^[:alnum:]]|$)'
  files=$(banned_files)

  # 1. Silenced tests and suppressions need a link to an issue of this
  #    repository on the same line. Any use-site target (@file:, @get:, ...),
  #    bracket form (@[...]), or qualified name (@kotlin.Suppress,
  #    @org.junit.Ignore) counts, and so does every assume*(...) call or
  #    AssumptionViolatedException. The androidx.test filters that skip a
  #    device test on some devices, mark it flaky, or let a project define its
  #    own skip (@SdkSuppress, @RequiresDevice, @FlakyTest, @CustomFilter)
  #    count too, and so does an import alias or a typealias of any of these
  #    annotations, which would hide its name from the @ form.
  local silencers='(Ignore|Disabled|Suppress|SdkSuppress|RequiresDevice|FlakyTest|CustomFilter)'
  hits=$(printf '%s\n' "$files" | while IFS= read -r f; do
    [ -f "$f" ] || continue
    grep -nHE "@([[:alnum:]_]+:)?(\\[[^]]*)?([[:alnum:]_]+\\.)*$silencers|assume[A-Z][[:alnum:]]*[[:space:]]*\\(|AssumptionViolatedException|import[[:space:]].*\\.${silencers}[[:space:]]+as[[:space:]]|typealias[[:space:]].*$silencers|noinspection|tools:ignore" "$f" |
      grep -vE "$issue_link" || true
  done)
  banned_report "silenced test or suppression without a link to an issue of this repository on the same line" "$hits"

  # 2. Every test method name starts with a taxonomy tag (TESTING.md), in
  #    every test source set (test, androidTest, and any variant's). A test
  #    is any function under an annotation named Test, qualified or not, on
  #    its own line or on the function's line.
  hits=$(printf '%s\n' "$files" | { grep -E '^app/src/[^/]*[tT]est[^/]*/.*\.kt$' || true; } |
    while IFS= read -r f; do
      [ -f "$f" ] || continue
      awk -v file="$f" '
        /^[[:space:]]*(\/\/|\/?\*)/ { next }
        /@([[:alnum:]_]+\.)*Test([[:space:](]|$)/ { pending = 1 }
        pending && /fun[[:space:]]/ {
          name = $0
          sub(/.*fun[[:space:]]+/, "", name)
          sub(/^`/, "", name)
          sub(/[`(].*/, "", name)
          if (name !~ /^(happy|sad|raging|edge|corner)_/) print file ":" FNR ": " name
          pending = 0
        }
      ' "$f"
    done)
  banned_report "test method names must start with happy_, sad_, raging_, edge_, or corner_" "$hits"

  # 3. No lint or detekt baseline and no suppress file, as a file or as build
  #    configuration: a baseline file, baseline settings in a build script, a
  #    lint.xml (Lint is configured in app/build.gradle.kts), or a ktlint rule
  #    disabled in an .editorconfig.
  hits=$({
    git ls-files --cached --others --exclude-standard |
      { grep -iE '(^|/)[^/]*baseline[^/]*\.xml$|(^|/)lint\.xml$' || true; }
    printf '%s\n' "$files" | { grep -E '\.kts$' || true; } | while IFS= read -r f; do
      [ -f "$f" ] && grep -nHE 'baseline[[:space:]]*(=|\()' "$f" || true
    done
    git ls-files --cached --others --exclude-standard -- '*.editorconfig' | while IFS= read -r f; do
      [ -f "$f" ] && grep -nHE '^[[:space:]]*ktlint_[[:alnum:]_-]+[[:space:]]*=[[:space:]]*disabled' "$f" || true
    done
  })
  banned_report "baseline or suppress files or configuration" "$hits"

  # 4. A detekt rule or rule set switched off in the detekt configuration
  #    (`active: false`, or YAML's `no` and `off`) needs a link to an issue
  #    of this repository on the same line. Block or flow style
  #    (`Rule: {active: false}`), a quoted key, and a space before the colon
  #    all count.
  hits=$(printf '%s\n' "$files" | { grep -E '^config/detekt/' || true; } | while IFS= read -r f; do
    [ -f "$f" ] || continue
    grep -nHiE '^[^#]*active["'\'']?[[:space:]]*:[[:space:]]*["'\'']?(false|no|off)["'\'']?([[:space:],}]|#|$)' "$f" |
      grep -vE "$issue_link" || true
  done)
  banned_report "detekt rule switched off without a link to an issue of this repository on the same line" "$hits"

  [ "$failed" -eq 0 ] || exit 1
  echo "banned: clean"
}

# The script tests (scripts/tests/run.sh): the release scripts against fakes of gh, Gradle,
# apksigner, and aapt2, on throwaway repositories. The step fails when a test fails, when
# none ran, and when the runner did not say that tests ran and passed (a runner replaced
# by an empty script would otherwise pass). The output goes to a file, then to the screen.
run_script_tests() {
  local log=build/gate/script-tests.log status=0
  mkdir -p build/gate
  bash scripts/tests/run.sh >"$log" 2>&1 || status=$?
  cat "$log"
  [ "$status" -eq 0 ] || return "$status"
  if ! grep -Eq '^script tests: [1-9][0-9]* ran, [0-9]+ passed, 0 failed' "$log"; then
    echo "test: the script tests did not report at least one test run and none failed; this step fails rather than passes on nothing"
    return 1
  fi
}

# The unit tests (:app:testDebugUnitTest) run with --rerun: the build cache would otherwise
# restore the result files of an earlier run with the same inputs, and the step would pass
# without running a test (Phase 6 QA saw `FROM-CACHE`); the cache key covers only the
# inputs Gradle knows of (the Lint gotcha in CLAUDE.md is one it did not). On top of that the
# old result files are deleted first, the Gradle log must show the task executing, and the
# result files are read afterwards (scripts/lib/gate.sh): a step that finds none, or no test
# in them, or a failed one, fails and names it.
unit_results=app/build/test-results/testDebugUnitTest

# unit_tests_read <gradle log>: what a run of the unit tests must show, wherever it was run.
unit_tests_read() {
  gate_unit_task_ran "$1" && gate_unit_results "$unit_results"
}

# `test` alone runs the script tests and the unit tests without coverage. In a whole gate
# (gate_full=1) the unit tests are not run here: they run once, with coverage, in the
# `cover` step that follows, which is the same task with the Kover agent attached, so a
# second run would only repeat it. A failing unit test still stops the gate there, before
# `build`, and is named.
run_test() {
  echo "== test =="
  run_script_tests
  if [ "${gate_full:-0}" = 1 ]; then
    echo "test: the unit tests run once in this gate, in the cover step, with coverage"
    return 0
  fi
  local log=build/gate/unit-tests.log status=0
  mkdir -p build/gate
  rm -rf "$unit_results"
  # Output to a file, not a pipe: a Gradle daemon started here would hold a pipe open.
  gradle :app:testDebugUnitTest --rerun >"$log" 2>&1 || status=$?
  cat "$log"
  if [ "$status" -ne 0 ]; then
    gate_unit_results "$unit_results" || true
    return "$status"
  fi
  unit_tests_read "$log"
}

# The deprecation messages Kover 0.9.11 prints on Gradle 9.9.3, exactly
# (Kover issues 836 and 842). The `cover` step fails on any other.
kover_deprecations=(
  "The Configuration.setVisible(boolean) method has been deprecated. This is scheduled to be removed in Gradle 11. Consult the upgrading guide for further information: https://docs.gradle.org/9.9.3/userguide/upgrading_version_9.html#deprecate-visible-property"
  "The Task.getAnt() method has been deprecated. This is scheduled to be removed in Gradle 10. Consult the upgrading guide for further information: https://docs.gradle.org/9.9.3/userguide/upgrading_version_9.html#deprecated_ant_builder"
  "(Run with --stacktrace to get the full stack trace of this deprecation warning.)"
)

# The unit tests run here once with the Kover agent attached (Kover adds its agent to every
# Test task, as an input of the task, so this is not the run of `check -- test`), and then
# the coverage is verified and reported from that run. --rerun and the deleted result files
# make it a run of the tests, never a restored one; the result files are read after.
run_cover() {
  echo "== cover =="
  local log=build/gate/cover.log status=0 unexpected
  mkdir -p build/gate
  rm -rf "$unit_results"
  # Kover is applied only with -Pyawta.coverage=true (app/build.gradle.kts),
  # and only this step relaxes the warning mode, to `all`, so that Kover's
  # two known deprecations print instead of failing; every other deprecation
  # still fails the step below. The output goes to a file, not a pipe: a
  # Gradle daemon started here would hold a pipe open and hang the gate.
  # --continue: check both floors and write the reports even when one fails.
  ./gradlew --console=plain --warning-mode=all --dependency-verification strict -Pyawta.coverage=true --continue \
    :app:testDebugUnitTest --rerun \
    :app:koverVerifyDebug :app:koverVerifyDomain \
    :app:koverLogDebug :app:koverLogDomain \
    :app:koverXmlReportDebug :app:koverHtmlReportDebug :app:koverHtmlReportDomain \
    >"$log" 2>&1 || status=$?
  cat "$log"
  unexpected=$(grep -iE 'deprecat|in Gradle [0-9]' "$log" | sed 's/^[[:space:]]*//' |
    grep -vxFf <(printf '%s\n' "${kover_deprecations[@]}") || true)
  if [ -n "$unexpected" ]; then
    echo "cover: deprecations other than Kover's two known ones (warnings are errors):"
    echo "$unexpected"
    status=1
  fi
  # A failed or empty test run is named (and fails) even when Gradle's own status was 0.
  if [ "$status" -ne 0 ]; then
    gate_unit_results "$unit_results" || true
  else
    unit_tests_read "$log" || status=1
  fi
  [ "$status" -eq 0 ] || forget_configuration
  return "$status"
}

run_build() {
  echo "== build =="
  gradle :app:assembleDebug :app:assembleRelease :app:checkManifestPermissions
}

# The SDK directory as a path this shell can run programs from (mise sets
# ANDROID_HOME to a Windows path on Windows).
sdk_dir() {
  if command -v cygpath >/dev/null 2>&1; then cygpath -u "$ANDROID_HOME"; else printf '%s\n' "$ANDROID_HOME"; fi
}

# Where both instrumented test tasks write their result files (TEST-*.xml).
# A connected device's file is named after the device, with spaces and
# parentheses, so these names are never word-split.
e2e_results=app/build/outputs/androidTest-results

# A green test task proves nothing when no test ran (a runner filter, an empty
# source set): every result file must report at least one test and no skip,
# and there must be one.
e2e_ran_a_test() {
  local all ran
  all=$(find "$e2e_results" -type f -name 'TEST-*.xml' 2>/dev/null || true)
  ran=$(grep -rlE --include='TEST-*.xml' '<testsuites [^>]*tests="[1-9][0-9]*"[^>]*skipped="0"' "$e2e_results" 2>/dev/null || true)
  if [ -z "$ran" ] || [ "$(printf '%s\n' "$all" | wc -l)" -ne "$(printf '%s\n' "$ran" | wc -l)" ]; then
    echo "e2e: no instrumented test ran, or one was skipped (every result file under $e2e_results must report a test and no skip); this step fails rather than skips (spec K-18)."
    return 1
  fi
  printf 'e2e: tests ran, none skipped: %s\n' "$ran"
}

# The instrumented tests in the sources, one "<package>.<class> <name>" per line: every function
# under an annotation named Test in app/src/androidTest (the same reading as the banned step's
# taxonomy rule), with the class of its file. Each file holds one test class.
e2e_expected_tests() {
  find app/src/androidTest -type f -name '*.kt' | sort | while IFS= read -r f; do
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
  done
}

# Every instrumented test in the sources ran and passed on every device: a result file holds it
# as one self-closing testcase (a failure, an error, or a skip has elements inside). A runner
# filter that removes some tests but not all, or a run that ends early, leaves a test out and
# fails this, as does a skipped or failed one. It matters most for E2E-03, two tests that the
# orchestrator runs as two instrumentation invocations with the app's process killed between
# them: the second means something only after the first, and each must have run. It fails by
# itself when there is no result file, and when a test is written in Java, which the reading of
# the sources above does not see.
e2e_every_test_ran() {
  local expected results java file cls name testcase missing=""
  java=$(grep -rlE --include='*.java' '@([[:alnum:]_]+\.)*Test([[:space:](]|$)' app/src/androidTest 2>/dev/null || true)
  if [ -n "$java" ]; then
    echo "e2e: device tests are Kotlin: this rule reads only Kotlin sources, so a test in Java could be left out unseen. Move the test to app/src/androidTest/kotlin:"
    printf '%s\n' "$java" | sed 's/^/  /'
    return 1
  fi
  expected=$(e2e_expected_tests)
  if [ -z "$expected" ]; then
    echo "e2e: found no test in app/src/androidTest"
    return 1
  fi
  results=$(find "$e2e_results" -type f -name 'TEST-*.xml' 2>/dev/null || true)
  if [ -z "$results" ]; then
    echo "e2e: no result file under $e2e_results, so no instrumented test ran (this step fails rather than skips)."
    return 1
  fi
  while IFS= read -r file; do
    [ -n "$file" ] || continue
    while read -r cls name; do
      # A here-string, not a pipe: `grep -q` leaving early could end the first
      # grep with SIGPIPE, and pipefail would then call a present test missing.
      testcase=$(grep -F "<testcase name=\"$name\" classname=\"$cls\"" "$file" || true)
      if ! grep -q '/>[[:space:]]*$' <<<"$testcase"; then
        missing="${missing}  ${file##*/}: $cls#$name"$'\n'
      fi
    done <<<"$expected"
  done <<<"$results"
  if [ -n "$missing" ]; then
    echo "e2e: these instrumented tests did not run and pass on every device (this step fails rather than skips):"
    printf '%s' "$missing"
    return 1
  fi
  echo "e2e: every instrumented test in app/src/androidTest ran and passed ($(printf '%s\n' "$expected" | wc -l | tr -d ' ') tests)"
}

# The test task prints only "There were failing tests"; the reason is in the
# result files. Prints each failed test, its failure message, and the stack
# frames in this app's own code (the line that failed).
e2e_print_failures() {
  find "$e2e_results" -type f -name 'TEST-*.xml' -exec awk '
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
      print "e2e: FAILED " test
      if ($0 ~ /<(failure|error)[^>]*\/>/) { show(attr("message")); next }
      body = 1
      line = $0
      sub(/.*<(failure|error)[^>]*>/, "", line)
      show(line)
      next
    }
    body { show($0) }
  ' {} + 2>/dev/null || true
}

# e2e_test <task>: one instrumented test task on an empty result directory.
# Fails when the task fails (after printing what failed), when no test ran, or
# when a test of the sources did not run and pass on every device.
e2e_test() {
  local status=0
  rm -rf "$e2e_results"
  gradle "$1" --rerun || status=$?
  if [ "$status" -ne 0 ]; then
    e2e_print_failures
    return "$status"
  fi
  e2e_ran_a_test && e2e_every_test_ran
}

# The application id (app/build.gradle.kts): debug and release share it.
e2e_app_id=com.infiniteroomlabs.yawta

# Instrumented tests (src/androidTest) on a device (spec section 10, K-18).
# A device adb lists is used only when E2E_DEVICE_SERIAL names its serial
# (a comma-separated list), or when it is an emulator (ro.kernel.qemu is 1)
# on which the app is not installed: the connected test task installs the
# debug build and removes the app, data included, when it ends, so it never
# touches a phone or an installed app unasked. Every other listed device is
# skipped with its reason. The chosen serials go to Gradle in ANDROID_SERIAL
# (the Android Gradle plugin splits it on commas and fails on a serial it does
# not find). With none chosen the Gradle managed device `api37`
# (testOptions.managedDevices in app/build.gradle.kts) runs the tests; Gradle
# boots it from the repository's SDK and shuts it down afterwards. With no
# usable device and no hardware virtualization the step fails and says what
# is missing; it never skips.
#
# Both test tasks get --rerun: Gradle would otherwise skip them as up-to-date
# whenever the APKs and the device definition are unchanged, but a device
# test's result also depends on the device, so every gate run runs them.
run_e2e() {
  echo "== e2e =="
  local sdk adb listing listed serial state accel serials="" why
  # The serials E2E_DEVICE_SERIAL names, without white space.
  local wanted="${E2E_DEVICE_SERIAL:-}"
  wanted="${wanted//[[:space:]]/}"
  [ -n "${ANDROID_HOME:-}" ] || {
    echo "e2e: ANDROID_HOME is not set; run the gate as 'mise run check'"
    return 1
  }
  sdk=$(sdk_dir)
  adb="$sdk/platform-tools/adb"
  # Every pinned SDK package, the emulator and the system image included, is
  # installed; if not, the SDK script names what is missing and how to get it.
  # Started through bash, without its flag, it never installs anything.
  bash scripts/android-sdk.sh
  # Only the repository's adb.
  if ! listing=$("$adb" devices); then
    echo "e2e: the repository's adb (.android-sdk/platform-tools) could not list devices; its own message is above."
    return 1
  fi
  # "<serial> <state>" per device ("no permissions (...)" is a state too);
  # Windows adb ends its lines with CR.
  listed=$(printf '%s\n' "$listing" | tr -d '\r' |
    awk 'NR > 1 && NF >= 2 { serial = $1; $1 = ""; sub(/^[[:space:]]+/, ""); print serial, $0 }')
  while read -r serial state; do
    [ -n "$serial" ] || continue
    if [ "$state" != device ]; then
      echo "e2e: not using $serial: adb reports it as '$state'."
    elif [[ ",$wanted," == *",$serial,"* ]]; then
      serials="${serials:+$serials,}$serial"
    elif [ "$("$adb" -s "$serial" shell getprop ro.kernel.qemu </dev/null | tr -d '\r' || true)" != 1 ]; then
      echo "e2e: not using $serial: it is not an emulator. Name it in E2E_DEVICE_SERIAL to run on it; the run installs the debug build and removes the app, data included, when it ends, and it sets verifier_verify_adb_installs to 0 there (the line printed before a run on a named device says more)."
    elif [ -n "$("$adb" -s "$serial" shell pm path "$e2e_app_id" </dev/null | tr -d '\r' || true)" ]; then
      echo "e2e: not using $serial: $e2e_app_id is installed there. Name it in E2E_DEVICE_SERIAL to run on it; the run replaces the app and removes it, data included, when it ends."
    else
      serials="${serials:+$serials,}$serial"
    fi
  done <<<"$listed"
  # A serial named in E2E_DEVICE_SERIAL that adb does not list as a usable
  # device fails the step: falling through to another device or the managed
  # one would run the tests somewhere the caller did not ask for.
  local named missing=""
  IFS=, read -r -a named <<<"$wanted"
  for serial in ${named[@]+"${named[@]}"}; do
    [ -n "$serial" ] || continue
    [[ ",$serials," == *",$serial,"* ]] || missing="${missing:+$missing, }$serial"
  done
  if [ -n "$missing" ]; then
    echo "e2e: E2E_DEVICE_SERIAL names $missing, which adb does not list as a usable device. adb lists: ${listed:-nothing}"
    echo "e2e: connect the device, or correct or unset E2E_DEVICE_SERIAL; this step fails rather than runs elsewhere."
    return 1
  fi
  if [ -n "$serials" ]; then
    # What the run does to such a device, observed in Phase 6 QA (spec section 11, callout of
    # 2026-12-15): the plugin installs the app, the test APK, and the orchestrator's two APKs and
    # removes all four at the end; the verifier setting it changes, it was not seen restoring.
    echo "e2e: on the device(s) $serials (passed to Gradle as ANDROID_SERIAL). The run installs the debug build, the test APK, and the test orchestrator's two APKs, and removes all four, the app's data included, when it ends; while it lasts, androidx.test.services holds storage, network, and package-query permissions there, and the Android Gradle plugin sets the global setting verifier_verify_adb_installs to 0, which it was not seen setting back."
    ANDROID_SERIAL="$serials" e2e_test :app:connectedDebugAndroidTest
    return
  fi
  if [ -n "$listed" ]; then why="adb lists no device the gate may use"; else why="adb lists no device"; fi
  if ! accel=$("$sdk/emulator/emulator" -accel-check 2>&1 | tr -d '\r'); then
    printf '%s\n' "$accel"
    echo "e2e: $why, and the emulator cannot run here: this machine offers it no hardware virtualization (KVM on Linux, the Windows Hypervisor Platform on Windows)."
    echo "e2e: start an emulator, name a device in E2E_DEVICE_SERIAL, or enable virtualization; this step fails rather than skips (spec K-18)."
    return 1
  fi
  echo "e2e: $why; Gradle starts the managed device api37 ($(printf '%s\n' "$accel" | grep -iE 'usable|installed' | head -n 1))"
  e2e_test :app:api37DebugAndroidTest
}

run_arch() {
  echo "== arch =="
  if ! ls docs/architecture/*.c4 >/dev/null 2>&1; then
    echo "arch: no .c4 sources in docs/architecture; the model is a deliverable"
    return 1
  fi
  local likec4="pnpm dlx --config.enable-global-virtual-store=false -y likec4@${LIKEC4_VERSION:-1.59.2}"
  # The workspace is docs/architecture, not the repository root: LikeC4 also
  # reads ignored directories, so a second copy of the model anywhere else
  # under the root (a clone under build/, a worktree) would load as a second
  # project and fail validation ("Specify exact project").
  $likec4 validate docs/architecture
  $likec4 format docs/architecture --check
  # --check regenerates in place and fails if anything changed; a current
  # model leaves the tree untouched, so the dirty-tree check stays meaningful.
  scripts/arch-gen.sh --check
  # Custom model rules (every service has a technology, no #deprecated element
  # has inbound relationships, ...) are a Vitest + LikeC4 API recipe in the
  # docs ("Enforce and validate your model"); add a run_arch_rules step here
  # when this project has a Node test runner.
}

steps=(fmt lint banned test cover build e2e arch)

run_step() {
  case "$1" in
  fmt) run_fmt ;;
  lint) run_lint ;;
  banned) run_banned ;;
  test) run_test ;;
  cover) run_cover ;;
  build) run_build ;;
  e2e) run_e2e ;;
  arch) run_arch ;;
  *)
    echo "check.sh: unknown step: $1" >&2
    exit 2
    ;;
  esac
}

gate_drive "$step" "$no_e2e"
