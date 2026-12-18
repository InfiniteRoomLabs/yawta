#!/usr/bin/env bash
# The script tests (spec section 10, TESTING.md): `bash scripts/tests/run.sh [filter]`,
# or as part of the gate (`mise run check -- test`). Plain bash, no test framework
# (bats does not install through mise on Windows).
#
# What it tests: scripts/release-guard.sh, release-build.sh, release-verify.sh,
# release-environment.sh, rulesets.sh, changelog-section.sh, redaction-check.sh (with a made-up
# term resolver), scripts/lib/e2e-device.sh (the e2e step's choice of device, against a fake adb), hooks-install.sh, mt-reboot.sh, mt-update.sh and mt-backup.sh (against a fake adb), check-remote.sh (against a fake ssh and a directory that
# stands for the second machine), kpi.sh (against a fake bd), scripts/lib/release.sh, and the
# gate's driver and result reader (scripts/lib/gate.sh, with stub steps),
# each started as a mise task starts it (`usage bash scripts/<name>.sh`), the git hooks under
# scripts/hooks, started by git in the throwaway repository, plus the
# places the Build Tools version is written in (cases/build-tools.sh).
#
# What keeps it away from GitHub, the real key, and this working repository:
#   - a fake `gh`, a fake `java` (for apksigner), a fake `aapt2`, a fake `ssh`, a fake `bd`,
#     and a fake ./gradlew (scripts/tests/fakes) come first on PATH and answer from canned files (a fake `adb` is the
#     one the emulator scripts find in ANDROID_HOME, a copy of the fake in the test's own SDK directory); a call
#     they do not expect fails the test;
#   - the scripts run on a throwaway git repository in a new directory under the
#     system's temporary directory (refused when that is inside this repository),
#     with a copy of scripts/ and tags of its own;
#   - every YAWTA_*, GH_*, GITHUB_*, GATE_*, FAKE_*, ANDROID_*, E2E_*, GIT_*, usage_*, USAGE_*, and REDACTION_*
#     variable (REDACTION_TERMS_RESOLVER names the real term list, GATE_REMOTE_HOST the second
#     machine), CI, BEADS_*, BD_*, MISE_ORIGINAL_CWD, BASH_ENV, ENV, CDPATH, XDG_CONFIG_HOME, and the proxy
#     variables are removed first and the tests set their own made-up values; git reads no
#     configuration of the machine;
#   - a guard that bash reads before each script's first line (BASH_ENV) stops the script
#     unless gh, java, ssh, and bd are the fakes in its own shell, and a probe proves the guard runs
#     before any test does;
#   - a real gh that is reached anyway finds no login, a host that does not resolve, and a
#     token that is not one; every run that may write names a made-up repository;
#   - before and after, the real repository's HEAD, branches, tags, stash, local configuration,
#     and `git status --porcelain` are
#     compared; a difference fails the run.
# Nothing here is a switch of a release script: the scripts have no test mode.
#
# It prints one line, `script tests: <n> ran, <n> passed, <n> failed`, and fails when
# a test failed, when none ran, or when a test made no assertion. The filter is part
# of a case file's or a test's name.
set -uo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$repo_root" || exit 2
show_times=0
if [ "${1:-}" = -t ]; then
  show_times=1
  shift
fi
filter="${1:-}"

for tool in usage git node base64 sha256sum realpath; do
  command -v "$tool" >/dev/null 2>&1 || {
    echo "script tests: $tool is not on PATH; run them as 'mise run check -- test' (or 'mise exec -- bash scripts/tests/run.sh')" >&2
    exit 2
  }
done

# --- a clean environment -------------------------------------------------------------
# No inherited signing input, token, git setting, usage argument, or shell start-up file
# reaches a script under test. usage keeps an inherited usage_* variable of a flag that was
# not given; bash reads the file BASH_ENV names before a script's first line; CDPATH turns
# the scripts' `cd scripts/..` into another directory; gh reads its login from
# XDG_CONFIG_HOME; a proxy sees every request.
while IFS= read -r name; do
  unset "$name"
done < <(env | sed -n 's/^\(\(YAWTA_\|GH_\|GITHUB_\|GATE_\|FAKE_\|BEADS_\|BD_\|MISE_ORIGINAL_CWD\|ANDROID_\|E2E_\|GIT_\|usage_\|USAGE_\|USAGECLI_\|REDACTION_\)[A-Za-z0-9_]*\)=.*/\1/p')
unset TMPDIR BASH_ENV ENV CDPATH XDG_CONFIG_HOME SHELLCHECK_OPTS CI \
  HTTP_PROXY HTTPS_PROXY ALL_PROXY NO_PROXY http_proxy https_proxy all_proxy no_proxy
# `usage bash <script>` looks `bash` up in the Windows system directory first, which holds
# the WSL launcher, not Git Bash; name the bash that runs this file, on every system.
if command -v cygpath >/dev/null 2>&1; then USAGE_SHELL_BASH=$(cygpath -w "$BASH"); else USAGE_SHELL_BASH=$BASH; fi
export USAGE_SHELL_BASH

run_dir=$(mktemp -d)
# Compared in one spelling: under Git Bash /tmp is a mount, so a temporary directory inside
# the repository could read as /tmp/... and pass a comparison of the logical paths.
if command -v cygpath >/dev/null 2>&1; then
  run_real=$(cygpath -m "$run_dir") && root_real=$(cygpath -m "$repo_root")
else
  run_real=$(cd "$run_dir" && pwd -P) && root_real=$(cd "$repo_root" && pwd -P)
fi || {
  echo "script tests: cannot resolve the temporary directory or the repository" >&2
  exit 2
}
case "$run_real/" in
"$root_real"/*)
  echo "script tests: the temporary directory $run_dir is inside the repository; point the system's temporary directory elsewhere (TEMP and TMP on Windows; /tmp on Linux, since TMPDIR is removed above)" >&2
  exit 2
  ;;
esac
cleanup() { rm -rf "$run_dir"; }
trap cleanup EXIT
mkdir -p "$run_dir/bin" "$run_dir/home"
# The directory of the throwaway repository and the git setup for every git call.
export HOME="$run_dir/home"
export GIT_CONFIG_NOSYSTEM=1
# A git started inside the run directory never looks for a repository above it, so a
# throwaway copy that lost its .git could not make a script act on another repository.
GIT_CEILING_DIRECTORIES=$(dirname "$run_dir")
export GIT_CEILING_DIRECTORIES
export GIT_CONFIG_GLOBAL="$run_dir/gitconfig"
cat >"$GIT_CONFIG_GLOBAL" <<EOF
[user]
	name = Script Tests
	email = script-tests@example.invalid
[init]
	defaultBranch = main
[core]
	autocrlf = false
	hooksPath = $run_dir/no-hooks
[commit]
	gpgsign = false
[tag]
	gpgsign = false
EOF

# The fakes, first on PATH.
for fake in gh java aapt2 gradlew ssh bd pgrep; do
  cp "$repo_root/scripts/tests/fakes/$fake" "$run_dir/bin/$fake"
  chmod +x "$run_dir/bin/$fake"
done
export PATH="$run_dir/bin:$PATH"
[ "$(command -v gh)" = "$run_dir/bin/gh" ] && [ "$(command -v java)" = "$run_dir/bin/java" ] &&
  [ "$(command -v ssh)" = "$run_dir/bin/ssh" ] && [ "$(command -v bd)" = "$run_dir/bin/bd" ] || {
  echo "script tests: the fake gh, java, ssh, and bd are not first on PATH" >&2
  exit 2
}

# A real gh that is reached anyway cannot reach or log in to github.com: an empty
# configuration directory, a host that does not resolve, and a token that is not one.
mkdir -p "$run_dir/gh-config"
export GH_CONFIG_DIR="$run_dir/gh-config" GH_HOST=script-tests.invalid GH_TOKEN=script-tests-not-a-token GH_ENTERPRISE_TOKEN=script-tests-not-a-token

# The guard: every bash the tests start reads this file before its script's first line (a
# non-interactive bash reads BASH_ENV), and it stops the script unless gh, java, ssh, and bd
# are the fakes in that very shell (a real ssh would reach a real machine, a real bd the real
# issue database). The check above sees only this shell's PATH; a start-up file, a
# test, or a shell that usage starts elsewhere could change a script's.
guard="$run_dir/guard.sh"
cat >"$guard" <<EOF
script_tests_guard=ran
hash gh java ssh bd 2>/dev/null
if ! [ "\${BASH_CMDS[gh]:-}" -ef "$run_dir/bin/gh" ] || ! [ "\${BASH_CMDS[java]:-}" -ef "$run_dir/bin/java" ] ||
  ! [ "\${BASH_CMDS[ssh]:-}" -ef "$run_dir/bin/ssh" ] || ! [ "\${BASH_CMDS[bd]:-}" -ef "$run_dir/bin/bd" ]; then
  echo "script tests: gh, java, ssh, or bd is not the fake in the shell of \${BASH_SOURCE[1]:-\$0}; it is stopped before its first line" >&2
  : >>"$run_dir/guard-tripped"
  exit 97
fi
EOF
export BASH_ENV="$guard"

# One probe, started exactly as run_in starts a script under test, before any test: the
# guard ran in its shell, a usage flag arrived, and the fake gh answered. A usage or shell
# that loses the environment (a bash under WSL gets neither BASH_ENV nor PATH) stops the
# run here, before any script under test could reach a gh that is not the fake.
mkdir -p "$run_dir/probe/gh"
# shellcheck disable=SC2016 # the probe's lines are expanded by the probe's shell, not this one
printf '%s\n' '#!/usr/bin/env -S usage bash' '#USAGE flag "--probe <probe>"' \
  '[ "${usage_probe:-}" = ok ] && [ "${script_tests_guard:-}" = ran ] && gh probe' >"$run_dir/probe/probe.sh"
printf 'probe\t0\t-\n' >"$run_dir/probe/gh/rules"
(cd "$run_dir/probe" && FAKE_GH_DIR="$run_dir/probe/gh" usage bash probe.sh --probe ok) </dev/null >"$run_dir/probe/out" 2>&1
probe_status=$?
if [ "$probe_status" -ne 0 ] || ! grep -qx probe "$run_dir/probe/gh/calls" 2>/dev/null || [ -e "$run_dir/guard-tripped" ]; then
  echo "script tests: a script started through usage did not run guarded with the fake gh (status $probe_status): $(tr '\n' '|' <"$run_dir/probe/out")" >&2
  exit 2
fi

# shellcheck source=lib.sh
source scripts/tests/lib.sh
# shellcheck source=../lib/release.sh
source scripts/lib/release.sh

repo=/nonexistent/script-tests-repo # each test sets the throwaway repository; nothing outside a test may use it
# The real repository's HEAD, branches, tags, stash, local configuration, and status; fails
# when git does, so two failed reads never compare equal. (Remote refs are left out: a fetch
# in another shell may move them.)
real_state() {
  git -C "$repo_root" rev-parse HEAD && git -C "$repo_root" for-each-ref refs/heads refs/tags &&
    git -C "$repo_root" stash list && git -C "$repo_root" config --local --list && git -C "$repo_root" status --porcelain
}
state_before=$(real_state) || {
  echo "script tests: git cannot read the state of this repository, so the run could not see a test change it" >&2
  exit 2
}

# Every release script has a case file of its name and is copied into the throwaway
# repository, and no case file is missing: a new script without tests, or a deleted case
# file, stops the run instead of passing with fewer tests.
template_scripts="release-guard release-build release-verify release-environment rulesets changelog-section redaction-check hooks-install check-remote kpi mt-reboot mt-update mt-backup"
# The git hooks (scripts/hooks) go into the throwaway repository too, as executable files.
template_hooks="redact-hook pre-commit pre-merge-commit commit-msg pre-push"
for name in $template_scripts build-tools release-version gate e2e-device; do
  [ -f "scripts/tests/cases/$name.sh" ] || {
    echo "script tests: scripts/tests/cases/$name.sh is missing" >&2
    exit 2
  }
done
for script in scripts/release-*.sh; do
  name=${script##*/}
  name=${name%.sh}
  if [[ " $template_scripts " != *" $name "* ]] || [ ! -f "scripts/tests/cases/$name.sh" ]; then
    echo "script tests: $script has no case file scripts/tests/cases/$name.sh or is not in template_scripts of run.sh" >&2
    exit 2
  fi
done
for case_file in scripts/tests/cases/*; do
  [[ "$case_file" == *.sh ]] || {
    echo "script tests: $case_file is in scripts/tests/cases but is not a .sh case file, so no test of it would run" >&2
    exit 2
  }
done

# --- the throwaway repository --------------------------------------------------------
# Built once, with one `git fast-import` and no process per file or commit (process starts
# are slow on Windows), then copied for the tests that change it. History, oldest first,
# each commit after the base changing CHANGELOG.md (tags in brackets):
#   base: scripts, fake ./gradlew, rulesets, no changelog [v0.1.9]
#   side branch, not on main: a good 0.4.0 section [v0.4.0]
#   main: no section for 0.1.1 [v0.1.1]; an empty 0.1.2 [v0.1.2]; a doubled 0.1.3 [v0.1.3];
#   an entry under Unreleased [v0.1.4]; CRLF [v0.1.5]; a heading without a date [v0.1.6];
#   two Unreleased headings [v0.1.7]; CRLF and an entry under Unreleased [v0.1.8];
#   no Unreleased heading [v0.1.10]; an Unreleased heading with only a subheading [v0.1.11];
#   a good section for each of 13 versions [v0.0.9 ... v2100.0.0; v0.3.0 is annotated];
#   tip: also a section 0.1.1, which the tag v0.1.1 predates [v0.5.0]; origin/main is the tip.
template="$run_dir/template"
g() { git -C "$template" "$@"; }
stream="$run_dir/stream"
stream_time=1767225600
mark=0

# Text builders: each sets $REPLY (no command substitution, so no process).
sect() { # <version> <date> <body>: one changelog section
  printf -v REPLY '## [%s] - %s\n\n%s' "$1" "$2" "$3"
}
changelog() { # <unreleased entry, or empty> <sections>
  printf -v REPLY '# Changelog\n\n## [Unreleased]\n\n%s%s\n' "${1:+$1$'\n\n'}" "$2"
}
crlf() { REPLY=${REPLY//$'\n'/$'\r\n'}; }

st_file() { # <mode> <path> <content>: the content's exact bytes go into the stream
  local LC_ALL=C
  printf 'M %s inline %s\ndata %s\n%s\n' "$1" "$2" "${#3}" "$3" >>"$stream"
}
st_commit() { # <ref> <message> [from mark]: sets $mark to the new commit's mark
  local LC_ALL=C
  mark=$((mark + 1))
  stream_time=$((stream_time + 60))
  printf 'commit %s\nmark :%s\ncommitter Script Tests <script-tests@example.invalid> %s +0000\ndata %s\n%s\n' \
    "$1" "$mark" "$stream_time" "${#2}" "$2" >>"$stream"
  [ -z "${3:-}" ] || printf 'from :%s\n' "$3" >>"$stream"
}
st_changelog() { # <ref> <message> [from mark]: CHANGELOG.md is $REPLY
  st_commit "$1" "$2" "${3:-}"
  st_file 100644 CHANGELOG.md "$REPLY"
  printf '\n' >>"$stream"
}
st_tag() { # <tag>: a lightweight tag on the last commit
  printf 'reset refs/tags/%s\nfrom :%s\n\n' "$1" "$mark" >>"$stream"
}

build_template() {
  local good=$'### Added\n\n- something' name base content
  local versions=(0.0.9 0.0.10 0.0.999 0.1.0 0.1.999 0.2.0 0.3.0 0.10.0 0.999.999 1.0.0 1.2.3 2.0.0 2100.0.0) version body=""
  : >"$stream"
  st_commit refs/heads/main "base: no changelog"
  base=$mark
  for name in $template_scripts; do
    IFS= read -r -d '' content <"$repo_root/scripts/$name.sh" || true
    st_file 100644 "scripts/$name.sh" "$content"
  done
  for name in release gate remote-gate device e2e-device; do
    IFS= read -r -d '' content <"$repo_root/scripts/lib/$name.sh" || true
    st_file 100644 "scripts/lib/$name.sh" "$content"
  done
  for name in $template_hooks; do
    IFS= read -r -d '' content <"$repo_root/scripts/hooks/$name" || true
    st_file 100755 "scripts/hooks/$name" "$content"
  done
  # The synthetic plans the emulator scripts write into the app (mt-reboot.sh, mt-update.sh).
  for name in reminders.plan.json values.plan.json; do
    IFS= read -r -d '' content <"$repo_root/app/src/androidTest/assets/e2e/$name" || true
    st_file 100644 "app/src/androidTest/assets/e2e/$name" "$content"
  done
  IFS= read -r -d '' content <"$run_dir/bin/gradlew" || true
  st_file 100755 gradlew "$content"
  st_file 100644 .gitignore 'build/'
  st_file 100644 .github/rulesets/main.json '{"name":"main","target":"branch","enforcement":"active","bypass_actors":[],"conditions":{"ref_name":{"include":["~DEFAULT_BRANCH"],"exclude":[]}},"rules":[{"type":"deletion"},{"type":"non_fast_forward"},{"type":"required_linear_history"}]}'
  st_file 100644 .github/rulesets/tag-creation.json '{"name":"tag-creation","target":"tag","enforcement":"active","bypass_actors":[],"conditions":{"ref_name":{"include":["refs/tags/v*"],"exclude":[]}},"rules":[{"type":"creation"}]}'
  printf '\n' >>"$stream"
  st_tag v0.1.9

  sect 0.4.0 2026-01-04 "$good"
  changelog "" "$REPLY"
  st_changelog refs/heads/side "side: 0.4.0" "$base"
  st_tag v0.4.0

  sect 0.1.0 2026-01-01 "$good"
  changelog "" "$REPLY"
  st_changelog refs/heads/main "no section for 0.1.1" "$base"
  st_tag v0.1.1
  sect 0.1.2 2026-01-02 '### Added'
  changelog "" "$REPLY"
  st_changelog refs/heads/main "an empty section"
  st_tag v0.1.2
  sect 0.1.3 2026-01-03 "$good"
  changelog "" "$REPLY"$'\n\n'"$REPLY"
  st_changelog refs/heads/main "a doubled section"
  st_tag v0.1.3
  sect 0.1.4 2026-01-04 "$good"
  changelog "- left behind" "$REPLY"
  st_changelog refs/heads/main "an entry under Unreleased"
  st_tag v0.1.4
  sect 0.1.5 2026-01-05 "$good"
  changelog "" "$REPLY"
  crlf
  st_changelog refs/heads/main "CRLF"
  st_tag v0.1.5
  changelog "" "## [0.1.6]"$'\n\n'"$good"
  st_changelog refs/heads/main "a heading without a date"
  st_tag v0.1.6
  sect 0.1.7 2026-01-07 "$good"
  changelog "" "$REPLY"$'\n\n## [Unreleased]'
  st_changelog refs/heads/main "two Unreleased headings"
  st_tag v0.1.7
  sect 0.1.8 2026-01-08 "$good"
  changelog "- left behind" "$REPLY"
  crlf
  st_changelog refs/heads/main "CRLF and an entry under Unreleased"
  st_tag v0.1.8
  # No Unreleased heading at all, and an Unreleased heading holding only a subheading: both pass.
  sect 0.1.10 2026-01-10 "$good"
  printf -v REPLY '# Changelog\n\n%s\n' "$REPLY"
  st_changelog refs/heads/main "no Unreleased heading"
  st_tag v0.1.10
  sect 0.1.11 2026-01-11 "$good"
  printf -v REPLY '# Changelog\n\n## [Unreleased]\n\n### Added\n\n%s\n' "$REPLY"
  st_changelog refs/heads/main "Unreleased holds only a subheading"
  st_tag v0.1.11

  for version in "${versions[@]}"; do
    sect "$version" 2026-01-10 "$good"
    body+="$REPLY"$'\n\n'
  done
  changelog "" "$body"
  st_changelog refs/heads/main "every version"
  for version in "${versions[@]}"; do [ "$version" = 0.3.0 ] || st_tag "v$version"; done
  printf 'tag v0.3.0\nfrom :%s\ntagger Script Tests <script-tests@example.invalid> %s +0000\ndata 16\nan annotated tag\n' "$mark" "$stream_time" >>"$stream"

  sect 0.1.1 2026-01-11 "$good"
  changelog "" "$body$REPLY"
  st_changelog refs/heads/main "tip: 0.1.1 added after its tag"
  st_tag v0.5.0
  printf 'reset refs/remotes/origin/main\nfrom :%s\n\n' "$mark" >>"$stream"

  git init -q --template= "$template"
  g fast-import --quiet <"$stream"
  g reset -q --hard main
  g pack-refs --all
}

# --- running ---------------------------------------------------------------------------
build_template

started=$SECONDS
ran=0
passed=0
failed=0
# Tests are small and mostly wait for processes to start, which is slow on Windows, so a few
# run at a time. The shared repository is only read by them (a test that changes it uses
# its own copy), and each test has a directory of its own.
jobs_at_once=8

# The shared repository must come out of every test as it went in: after each case file, no
# file is newer than the stamp and the index, history, and tags are what they were.
stamp="$run_dir/stamp"
touch "$stamp"
refs_before=$(g for-each-ref)
reset_template() {
  git -C "$template" clean -fdxq
  git -C "$template" checkout -q -f main
  git -C "$template" reset -q --hard main
}

# run_test <function name> <number>: runs one test in a scratch directory of its own and
# leaves its failures, if any, in $run_dir/failures.<number> and its time in
# $run_dir/duration.<number>, and removes its directory (in the background job, so the
# removal is spread over the jobs and does not wait for the end).
run_test() {
  local fn=$1 t="$run_dir/t$2" fake code text
  mkdir -p "$t/gh" "$t/java" "$t/aapt" "$t/gradle" "$t/ssh" "$t/bd" "$t/adb" "$t/tmp"
  : >"$t/gh/rules"
  : >"$t/java/output"
  printf 0 >"$t/java/status"
  : >"$t/aapt/badging"
  printf 0 >"$t/aapt/status"
  : >"$t/failures"
  local began=${EPOCHREALTIME/./}
  (
    set +e
    repo=$template
    export FAKE_GH_DIR="$t/gh" FAKE_JAVA_DIR="$t/java" FAKE_AAPT_DIR="$t/aapt" FAKE_GRADLE_DIR="$t/gradle" FAKE_SSH_DIR="$t/ssh" FAKE_BD_DIR="$t/bd" FAKE_ADB_DIR="$t/adb"
    export TMPDIR="$t/tmp"
    secret_values=()
    "$fn"
  ) >"$t/test-output" 2>&1
  code=$?
  printf '%s %s\n' "$(((${EPOCHREALTIME/./} - began) / 1000))" "$fn" >"$run_dir/duration.$2"
  for fake in gh java aapt ssh bd adb; do
    if [ -e "$t/$fake/unexpected" ]; then
      echo "    the fake $fake got a call the test did not expect: $(tr '\n' '|' <"$t/$fake/unexpected")" >>"$t/failures"
    fi
  done
  if [ -e "$t/ssh/mise-unexpected" ]; then
    echo "    the fake remote mise got a call the test did not expect: $(tr '\n' '|' <"$t/ssh/mise-unexpected")" >>"$t/failures"
  fi
  if [ ! -s "$t/asserts" ]; then
    echo "    the test made no assertion" >>"$t/failures"
  fi
  if [ "$code" -ne 0 ]; then
    echo "    the test's shell ended with status $code: $(tail -n 5 "$t/test-output" | tr '\n' '|')" >>"$t/failures"
  fi
  if [ -s "$t/failures" ]; then
    IFS= read -r -d '' text <"$t/failures" || true
    printf '%s' "$text" >"$run_dir/failures.$2"
  fi
  rm -rf "$t"
  # The last step: a test without this file did not finish (its job was killed or never
  # started) and counts as failed, not as passed.
  : >"$run_dir/done.$2"
}

for case_file in scripts/tests/cases/*.sh; do
  case_name=$(basename "$case_file" .sh)
  # shellcheck source=/dev/null
  source "$case_file" || {
    echo "script tests: $case_file failed while it was read (status $?)" >&2
    exit 2
  }
  selected=()
  all_tests=$(compgen -A function test_)
  # Every test the file declares is defined: a file that stops early (a parse error, a
  # top-level return) or declares one name twice would otherwise drop tests without a red.
  declared=$(grep -c '^test_[A-Za-z0-9_]*()' "$case_file")
  defined=$(wc -w <<<"$all_tests")
  if [ "$declared" -eq 0 ] || [ "$declared" -ne "$defined" ]; then
    echo "FAILED: $case_file declares $declared tests and defines $defined; each test needs a name of its own and the whole file must load"
    failed=$((failed + 1))
  fi
  for fn in $all_tests; do
    if ! [[ "$fn" =~ ^test_(happy|sad|raging|edge|corner)_ ]]; then
      echo "FAILED $fn: a test's name is test_<happy|sad|raging|edge|corner>_<what> (TESTING.md)"
      failed=$((failed + 1))
    fi
    if [ -z "$filter" ] || [[ "$case_name" == *"$filter"* ]] || [[ "$fn" == *"$filter"* ]]; then
      selected+=("$fn")
    fi
  done
  first=$ran
  active=0
  for fn in ${selected[@]+"${selected[@]}"}; do
    if [ "$active" -ge "$jobs_at_once" ]; then
      wait -n || true
      active=$((active - 1))
    fi
    run_test "$fn" "$ran" &
    active=$((active + 1))
    ran=$((ran + 1))
  done
  wait
  active=0
  for fn in ${selected[@]+"${selected[@]}"}; do
    [ "$show_times" -eq 0 ] || cat "$run_dir/duration.$first" >>"$run_dir/durations" 2>/dev/null
    if [ ! -e "$run_dir/done.$first" ]; then
      failed=$((failed + 1))
      echo "FAILED $fn"
      echo "    the test did not finish: its job was killed or could not start"
    elif [ -s "$run_dir/failures.$first" ]; then
      failed=$((failed + 1))
      echo "FAILED $fn"
      cat "$run_dir/failures.$first"
    else
      passed=$((passed + 1))
    fi
    first=$((first + 1))
  done
  for fn in $all_tests; do unset -f "$fn"; done
  if [ "${#selected[@]}" -gt 0 ] && [ -n "$(find "$template" -path "$template/.git" -prune -o -newer "$stamp" -print -quit)" ]; then
    echo "FAILED: a test of $case_name changed files of the shared throwaway repository; a test that changes it uses own_repo"
    failed=$((failed + 1))
    reset_template
    touch "$stamp"
  fi
done
if [ -n "$(g status --porcelain)" ] || [ "$(g for-each-ref)" != "$refs_before" ] || [ "$(g rev-parse HEAD)" != "$(g rev-parse origin/main)" ]; then
  echo "FAILED: a test changed the index, history, or tags of the shared throwaway repository; a test that changes it uses own_repo"
  failed=$((failed + 1))
fi

if [ -e "$run_dir/guard-tripped" ]; then
  echo "FAILED: a script under test found a gh or java that is not the fake and was stopped (see 'script tests:' lines above)"
  failed=$((failed + 1))
fi

if ! state_after=$(real_state) || [ "$state_before" != "$state_after" ]; then
  echo "FAILED: the tests changed the real repository (its HEAD, branches, tags, stash, local configuration, or status differs from before the run), or git could not read it"
  failed=$((failed + 1))
fi

[ "$show_times" -eq 0 ] || sort -rn "$run_dir/durations" | head -n 25 | sed 's/^/  ms: /'
[ "$(uname -s)" = Linux ] || echo "script tests: on $(uname -s), not Linux: the keystore mode is not checked and the carriage-return strips are not shown to be needed (TESTING.md); CI runs those"
echo "script tests: $ran ran, $passed passed, $failed failed ($((SECONDS - started)) s)"
if [ "$ran" -eq 0 ]; then
  echo "script tests: none ran${filter:+ (filter "$filter")}; a gate that runs no test is a failed gate" >&2
  exit 1
fi
[ "$failed" -eq 0 ]
