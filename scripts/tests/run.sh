#!/usr/bin/env bash
# The script tests (spec section 10, TESTING.md): `bash scripts/tests/run.sh [filter]`,
# or as part of the gate (`mise run check -- test`). Plain bash, no test framework
# (bats does not install through mise on Windows).
#
# What it tests: scripts/release-guard.sh, release-build.sh, release-verify.sh,
# release-environment.sh, rulesets.sh, changelog-section.sh, and scripts/lib/release.sh,
# each started as a mise task starts it (`usage bash scripts/<name>.sh`), plus the
# places the Build Tools version is written in (cases/build-tools.sh).
#
# What keeps it away from GitHub, the real key, and this working repository:
#   - a fake `gh`, a fake `java` (for apksigner), a fake `aapt2`, and a fake ./gradlew
#     (scripts/tests/fakes) come first on PATH and answer from canned files; a call
#     they do not expect fails the test;
#   - the scripts run on a throwaway git repository in a new directory under the
#     system's temporary directory (refused when that is inside this repository),
#     with a copy of scripts/ and tags of its own;
#   - every YAWTA_*, GH_*, GITHUB_*, and GIT_* variable that can matter is removed
#     first and the tests set their own made-up values; git reads no configuration of
#     the machine;
#   - before and after, the real repository's HEAD and `git status --porcelain` are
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
# No inherited signing input, token, or git setting reaches a script under test.
while IFS= read -r name; do
  unset "$name"
done < <(env | sed -n 's/^\(\(YAWTA_\|GH_\|GITHUB_\|FAKE_\|MISE_ORIGINAL_CWD\|ANDROID_\|E2E_\|GIT_\)[A-Za-z0-9_]*\)=.*/\1/p')
unset TMPDIR
# `usage bash <script>` looks `bash` up in the Windows system directory first, which holds
# the WSL launcher, not Git Bash; name the bash that runs this file.
if command -v cygpath >/dev/null 2>&1; then USAGE_SHELL_BASH=$(cygpath -w "$BASH") && export USAGE_SHELL_BASH; fi

run_dir=$(mktemp -d)
case "$(cd "$run_dir" && pwd)/" in
"$repo_root"/*)
  echo "script tests: the temporary directory $run_dir is inside the repository; set TMPDIR elsewhere" >&2
  exit 2
  ;;
esac
cleanup() { rm -rf "$run_dir"; }
trap cleanup EXIT
mkdir -p "$run_dir/bin" "$run_dir/home"
# The directory of the throwaway repository and the git setup for every git call.
export HOME="$run_dir/home"
export GIT_CONFIG_NOSYSTEM=1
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
for fake in gh java aapt2 gradlew; do
  cp "$repo_root/scripts/tests/fakes/$fake" "$run_dir/bin/$fake"
  chmod +x "$run_dir/bin/$fake"
done
export PATH="$run_dir/bin:$PATH"
[ "$(command -v gh)" = "$run_dir/bin/gh" ] && [ "$(command -v java)" = "$run_dir/bin/java" ] || {
  echo "script tests: the fake gh and java are not first on PATH" >&2
  exit 2
}

# shellcheck source=lib.sh
source scripts/tests/lib.sh
# shellcheck source=../lib/release.sh
source scripts/lib/release.sh

repo=$repo_root # replaced by the throwaway repository before any test runs
real_repo=$repo_root
real_state() { printf '%s\n%s\n' "$(git -C "$real_repo" rev-parse HEAD)" "$(git -C "$real_repo" status --porcelain)"; }
state_before=$(real_state)

# --- the throwaway repository --------------------------------------------------------
# Built once, with one `git fast-import` and no process per file or commit (process starts
# are slow on Windows), then copied for the tests that change it. History, oldest first,
# each commit after the base changing CHANGELOG.md (tags in brackets):
#   base: scripts, fake ./gradlew, rulesets, no changelog [v0.1.9]
#   side branch, not on main: a good 0.4.0 section [v0.4.0]
#   main: no section for 0.1.1 [v0.1.1]; an empty 0.1.2 [v0.1.2]; a doubled 0.1.3 [v0.1.3];
#   an entry under Unreleased [v0.1.4]; CRLF [v0.1.5]; a heading without a date [v0.1.6];
#   two Unreleased headings [v0.1.7]; CRLF and an entry under Unreleased [v0.1.8];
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
  for name in release-guard release-build release-verify release-environment rulesets changelog-section; do
    IFS= read -r -d '' content <"$repo_root/scripts/$name.sh" || true
    st_file 100644 "scripts/$name.sh" "$content"
  done
  IFS= read -r -d '' content <"$repo_root/scripts/lib/release.sh" || true
  st_file 100644 scripts/lib/release.sh "$content"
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
  mkdir -p "$t/gh" "$t/java" "$t/aapt" "$t/gradle" "$t/tmp"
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
    export FAKE_GH_DIR="$t/gh" FAKE_JAVA_DIR="$t/java" FAKE_AAPT_DIR="$t/aapt" FAKE_GRADLE_DIR="$t/gradle"
    export TMPDIR="$t/tmp"
    secret_values=()
    "$fn"
  ) >"$t/test-output" 2>&1
  code=$?
  printf '%s %s\n' "$(((${EPOCHREALTIME/./} - began) / 1000))" "$fn" >"$run_dir/duration.$2"
  for fake in gh java aapt; do
    if [ -e "$t/$fake/unexpected" ]; then
      echo "    the fake $fake got a call the test did not expect: $(tr '\n' '|' <"$t/$fake/unexpected")" >>"$t/failures"
    fi
  done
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
}

for case_file in scripts/tests/cases/*.sh; do
  case_name=$(basename "$case_file" .sh)
  # shellcheck source=/dev/null
  source "$case_file"
  selected=()
  all_tests=$(compgen -A function test_)
  for fn in $all_tests; do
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
    [ "$show_times" -eq 0 ] || cat "$run_dir/duration.$first" >>"$run_dir/durations"
    if [ -s "$run_dir/failures.$first" ]; then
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

state_after=$(real_state)
if [ "$state_before" != "$state_after" ]; then
  echo "FAILED: the tests changed the real repository (HEAD or git status differs from before the run)"
  failed=$((failed + 1))
fi

[ "$show_times" -eq 0 ] || sort -rn "$run_dir/durations" | head -n 25 | sed 's/^/  ms: /'
echo "script tests: $ran ran, $passed passed, $failed failed ($((SECONDS - started)) s)"
if [ "$ran" -eq 0 ]; then
  echo "script tests: none ran${filter:+ (filter "$filter")}; a gate that runs no test is a failed gate" >&2
  exit 1
fi
[ "$failed" -eq 0 ]
