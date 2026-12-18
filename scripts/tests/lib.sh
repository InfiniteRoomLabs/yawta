# shellcheck shell=bash
# shellcheck disable=SC2034 # the made-up values and digests below are used by the case files that source this one
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh, which sources this file
# Helpers of the script tests, sourced by scripts/tests/run.sh and the case files
# under scripts/tests/cases/. Not a script of its own: no shebang, no mise task.
#
# A test is a function named test_<tag>_<what>, where <tag> is happy, sad,
# raging, edge, or corner (TESTING.md). run.sh runs each one in a subshell of its
# own, so a test sets variables freely. In a test:
#   $repo   a throwaway git repository (a copy of scripts/, a fake ./gradlew, and
#           a CHANGELOG.md history tagged v0.1.0 and on; see run.sh) outside the
#           real repository. It is shared and must stay as it is: a test that
#           changes it asks for its own copy with `own_repo`.
#   $t      the test's own scratch directory; $TMPDIR is $t/tmp.
# Every script runs with the fakes of scripts/tests/fakes first on PATH, no
# YAWTA_* variable it did not get from the test, and a git that reads no
# configuration of the machine. A call a fake does not expect fails the test.

# --- assertions ---------------------------------------------------------------

# Each assertion counts itself; a test that makes none fails (run.sh).
note_assert() { echo . >>"$t/asserts"; }
note_failure() {
  # Never prints a value of the environment: only what the test passes in.
  printf '    %s\n' "$*" >>"$t/failures"
}

expect_eq() { # <actual> <expected> <what>
  note_assert
  [ "$1" = "$2" ] || note_failure "$3: expected '$2', got '$1'"
}

expect_status() { # <expected status>
  note_assert
  [ "$status" = "$1" ] || note_failure "exit status: expected $1, got $status; stderr: ${err:0:300}"
}

expect_in() { # <text> <needle> <what>
  note_assert
  [[ "$1" == *"$2"* ]] || note_failure "$3: expected to contain '$2', got: ${1:0:300}"
}

expect_not_in() { # <text> <needle> <what>
  note_assert
  [[ "$1" != *"$2"* ]] || note_failure "$3: expected not to contain '$2', got: ${1:0:300}"
}

expect_out() { expect_in "$out" "$1" "stdout"; }
# expect_raw_out <text>: stdout is exactly this, line ends and all (`$out` has none at its end).
expect_raw_out() {
  local raw
  IFS= read -r -d '' raw <"$t/out" || true
  expect_eq "$raw" "$1" "stdout, byte for byte"
}
expect_err() { expect_in "$err" "$1" "stderr"; }
expect_no_out() { expect_not_in "$out" "$1" "stdout"; }
expect_no_err() { expect_not_in "$err" "$1" "stderr"; }
expect_no_output() { expect_not_in "$out$err" "$1" "output"; }

expect_file() { # <path>
  note_assert
  [ -f "$1" ] || note_failure "expected a file at $1"
}

expect_no_path() { # <path>
  note_assert
  [ ! -e "$1" ] || note_failure "expected nothing at $1"
}

# What a fake recorded: the calls file of $t/<fake>/, with backslashes read as slashes (a
# path the scripts made for Windows) so one needle fits both systems.
fake_calls() { # <fake>: sets $calls
  calls=""
  [ ! -f "$t/$1/calls" ] || slurp "$t/$1/calls" calls
  calls=${calls//\\//}
}
expect_call() { # <fake> <needle>
  local calls
  note_assert
  fake_calls "$1"
  [[ "$calls" == *"$2"* ]] || note_failure "expected a call of the fake $1 containing '$2'; calls: ${calls:0:300}"
}
expect_no_call() { # <fake> <needle>
  local calls
  note_assert
  fake_calls "$1"
  [[ "$calls" != *"$2"* ]] || note_failure "expected no call of the fake $1 containing '$2'"
}
expect_no_calls() { # <fake>: it was not called at all
  note_assert
  [ ! -s "$t/$1/calls" ] || note_failure "expected no call of the fake $1; calls: $(tr '\n' '|' <"$t/$1/calls" | cut -c1-300)"
}
# expect_no_writes: gh was asked for no write (PUT, POST, PATCH, DELETE), in either spelling.
expect_no_writes() {
  expect_no_call gh "--method"
  expect_no_call gh "-X "
}

# slurp <file> <variable>: the file's text in the variable without its trailing line ends, the
# way $(<file) gives it, but with no process (a command substitution forks, and forks are slow).
slurp() {
  local slurped=""
  IFS= read -r -d '' slurped <"$1" || true
  while [[ "$slurped" == *$'\n' ]]; do slurped=${slurped%$'\n'}; done
  printf -v "$2" '%s' "$slurped"
}

# --- running what is under test -------------------------------------------------

# The values of the made-up signing inputs of a test (never real ones);
# run_in fails the test when any of their values shows in the output.
secret_values=()

# run_in <directory> <script name> <args...>: runs scripts/<name>.sh of $repo the
# way a mise task does (`usage bash <script>`), from <directory>, and sets $status,
# $out, and $err. The script path is relative: a Windows path with backslashes
# would break the script's own `dirname "${BASH_SOURCE[0]}"`.
run_in() {
  local dir=$1 name=$2 rel secret
  shift 2
  status=0
  if [ "$dir" = "$repo" ]; then rel="scripts/$name.sh"; else rel=$(realpath --relative-to="$dir" "$repo/scripts/$name.sh"); fi
  (cd "$dir" && usage bash "$rel" "$@") >"$t/out" 2>"$t/err" </dev/null || status=$?
  slurp "$t/out" out
  slurp "$t/err" err
  for secret in ${secret_values[@]+"${secret_values[@]}"}; do
    expect_no_output "$secret"
  done
}
run_script() { run_in "$repo" "$@"; }

# call <command...>: runs a function or command here, in the test's own shell
# (so the variables a library function sets stay), and sets $status, $out, $err.
call() {
  status=0
  "$@" >"$t/out" 2>"$t/err" </dev/null || status=$?
  slurp "$t/out" out
  slurp "$t/err" err
}

# A private copy of the shared repository, for a test that changes its files, its
# index, or its tags. Sets $repo.
own_repo() {
  repo_copies=$((${repo_copies:-0} + 1))
  repo="$t/repo$repo_copies"
  cp -R "$template" "$repo"
}

# --- the fake gh ----------------------------------------------------------------

# gh_rule <glob> <status> <stdout text or "-">: answers calls whose arguments,
# joined by spaces, match the glob; the text is printed as it is (with printf %b,
# so \r and \n work). Rules are tried in the order they were added.
gh_rule() {
  local file=-
  if [ "$3" != - ]; then
    gh_outputs=$((${gh_outputs:-0} + 1))
    file="out.$gh_outputs"
    printf '%b' "$3" >"$t/gh/$file"
  fi
  printf '%s\t%s\t%s\n' "$1" "$2" "$file" >>"$t/gh/rules"
}

# --- the fake apksigner and aapt2 -----------------------------------------------

# fake_sdk: an Android SDK directory for ANDROID_HOME with the placeholder jar
# that release.sh looks for, and the fake aapt2 beside it.
fake_sdk() {
  local build_tools="$t/sdk/build-tools/$release_build_tools_version"
  mkdir -p "$build_tools/lib"
  printf 'not a jar\n' >"$build_tools/lib/apksigner.jar"
  cp "$run_dir/bin/aapt2" "$build_tools/aapt2"
  export ANDROID_HOME="$t/sdk"
}

# apksigner_says <status> <text>: what the fake apksigner prints (text goes
# through printf %b) and exits with.
apksigner_says() {
  printf '%b' "$2" >"$t/java/output"
  printf '%s' "$1" >"$t/java/status"
}

# apksigner_ok <digest...>: a verified APK with one signer per digest given, in the line
# shapes apksigner 37 -v prints for the release APK (v2 signing: "V2 Signer: ..." lines, no
# "Signer #1" form), with a public key digest that must not be taken for the certificate's.
apksigner_ok() {
  local text='Verifies\nVerified using v1 scheme (JAR signing): false\nVerified using v2 scheme (APK Signature Scheme v2): true\nVerified using v3 scheme (APK Signature Scheme v3): false\n'
  local digest
  text+="Number of signers: $#\n"
  for digest in "$@"; do
    text+="V2 Signer: certificate DN: CN=Made Up Name, O=Made Up\n"
    text+="V2 Signer: certificate SHA-256 digest: $digest\n"
    text+="V2 Signer: certificate SHA-1 digest: 0000\n"
    text+="V2 Signer: public key SHA-256 digest: $digest_pubkey\n"
  done
  apksigner_says 0 "$text"
}

# --- made-up signing inputs ------------------------------------------------------------

# base64 of the 22 bytes "made-up keystore bytes"; every value here is invented for the tests.
made_up_keystore_b64=bWFkZS11cCBrZXlzdG9yZSBieXRlcw==
made_up_keystore_text="made-up keystore bytes"
made_up_store_password=store-pass-made-up-first
made_up_key_alias=key-alias-made-up-second
made_up_key_password=key-pass-made-up-third

# signing_env: exports the five inputs of release-build.sh and registers the values that no
# output may hold (the three secrets, and the keystore's base64 text).
signing_env() {
  export YAWTA_KEYSTORE_B64="$made_up_keystore_b64"
  export YAWTA_KEYSTORE_PASSWORD="$made_up_store_password"
  export YAWTA_KEY_ALIAS="$made_up_key_alias"
  export YAWTA_KEY_PASSWORD="$made_up_key_password"
  export YAWTA_CERT_SHA256="$digest_keytool"
  secret_values=("$made_up_keystore_b64" "$made_up_store_password" "$made_up_key_alias" "$made_up_key_password")
}

# A digest of 64 hex digits: the lower-case form, then the form keytool prints.
digest_lower=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef
digest_keytool="01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF"
digest_other=ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff
digest_pubkey=eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee

# --- the made-up redaction terms (redaction-check.sh and the git hooks) ---------------------
# The resolver is made up: a file of the test's own (REDACTION_TERMS_RESOLVER) and a fake
# `uv` that runs it with bash, so the real term list is never read, and no term below is a
# real one. Terms are printed with CR LF line ends, as a Python resolver prints them on
# Windows (CLAUDE.md, Gotchas).

# The made-up list: terms 0, 1, 3, and 4 have no "==>" part; term 2 has one.
crlf_terms=$'qamadeupfirst91\r\nqamadeupmiddle91\r\nqamadeupother91==>a made-up label\r\nqamadeupafter91\r\nqamadeuplast91\r\n'
# What git writes for "no commit" in the lines it gives a pre-push hook.
zero_id=0000000000000000000000000000000000000000

# redact_setup <terms text>: a copy of the repository, a resolver that prints the text as it
# is, and a fake uv first on PATH for the next redact_run. The copy's own user.email is a
# made-up no-reply address (the runner's global one, script-tests@example.invalid, is what the
# identity guard refuses), so the commits a test makes pass it; a test of the guard changes it.
redact_setup() {
  own_repo
  git -C "$repo" config user.email made-up-person@users.noreply.github.com
  mkdir -p "$t/tools/bin"
  printf '%s' "$1" >"$t/tools/terms.txt"
  # shellcheck disable=SC2016 # the resolver's line is expanded by the resolver's shell
  printf '%s\n' 'cat terms.txt' >"$t/tools/resolver.sh"
  # shellcheck disable=SC2016 # the fake's lines are expanded by the fake's shell
  printf '%s\n' '#!/bin/sh' 'shift' 'exec bash "$@"' >"$t/tools/bin/uv"
  chmod +x "$t/tools/bin/uv"
}

# redact_stage <content> [file]: a file with this content (leak.txt unless named), staged.
redact_stage() {
  printf '%s\n' "$1" >"$repo/${2:-leak.txt}"
  git -C "$repo" add -- "${2:-leak.txt}"
}

# redact_commit <content> <message> [file]: the file with this content, committed with no
# hook, whatever the repository is set to.
redact_commit() {
  redact_stage "$1" "${3:-leak.txt}"
  git -C "$repo" -c core.hooksPath="$run_dir/no-hooks" commit -q -m "$2"
}

# redact_remote: a bare repository as the remote "origin" of the test's repository, holding
# its main branch as it is now (pushed with no hook), so the repository has the
# remote-tracking branch a push leaves.
redact_remote() {
  git init -q --bare --template= "$t/remote.git"
  git -C "$repo" remote add origin "$t/remote.git"
  git -C "$repo" -c core.hooksPath="$run_dir/no-hooks" push -q origin main
}

# redact_run <redaction-check arguments...>
redact_run() {
  REDACTION_TERMS_RESOLVER="$t/tools/resolver.sh" PATH="$t/tools/bin:$PATH" run_script redaction-check "$@"
}

# hooks_setup: redact_setup with the made-up list, a fake `mise` that starts the check the
# way the task `redact` does, and git pointed at the hooks of the test's repository.
hooks_setup() {
  redact_setup "$crlf_terms"
  # shellcheck disable=SC2016 # the fake's lines are expanded by the fake's shell
  printf '%s\n' '#!/bin/sh' \
    '[ "$1" = run ] && [ "$2" = redact ] || { echo "fake mise: a call the tests do not expect: $*" >&2; exit 64; }' \
    'shift 2' \
    '[ "${1:-}" != -- ] || shift' \
    'exec usage bash scripts/redaction-check.sh "$@"' >"$t/tools/bin/mise"
  chmod +x "$t/tools/bin/mise"
  git -C "$repo" config core.hooksPath scripts/hooks
}

# hooks_git <git arguments...>: git in the test's repository, started as by somebody who has
# the tools and the term list; sets $status, $out, and $err.
hooks_git() {
  REDACTION_TERMS_RESOLVER="$t/tools/resolver.sh" PATH="$t/tools/bin:$PATH" call git -C "$repo" "$@"
}

# --- the second machine (check-remote.sh) -----------------------------------------------------
# "The second machine" is a directory of the test (the fake ssh runs the script it is sent
# there, with the remote-* fakes first on its PATH): $t/ssh/remote-home is its login directory,
# holding a clone of the throwaway repository at projects/clone.

# remote_setup: a copy of the repository for the local side, the clone on the other, the
# fakes there, and the two settings. Every name is made up.
remote_setup() {
  local name
  own_repo
  mkdir -p "$t/ssh/remote-home/projects" "$t/ssh/remote-bin" "$t/ssh/pgrep"
  git clone -q "$template" "$t/ssh/remote-home/projects/clone"
  for name in mise pgrep; do
    cp "$repo_root/scripts/tests/fakes/remote-$name" "$t/ssh/remote-bin/$name"
  done
  for name in nice ionice; do
    cp "$repo_root/scripts/tests/fakes/remote-nice" "$t/ssh/remote-bin/$name"
  done
  export GATE_REMOTE_HOST=made-up-second-machine GATE_REMOTE_DIR=projects/clone
}

# remote_commit: a new commit in the local repository, so that its HEAD is not the clone's.
remote_commit() {
  printf 'a change\n' >"$repo/a-change.txt"
  git -C "$repo" add -- a-change.txt
  git -C "$repo" commit -q -m "a made-up change"
}

# remote_calls <file>: what the second machine's fake recorded in its file, sets $calls.
remote_calls() {
  calls=""
  [ ! -f "$t/ssh/$1" ] || slurp "$t/ssh/$1" calls
  calls=${calls//\\//}
}
expect_remote_call() { # <file> <needle>
  local calls
  note_assert
  remote_calls "$1"
  [[ "$calls" == *"$2"* ]] || note_failure "expected '$2' in the second machine's $1; it holds: ${calls:0:300}"
}

# --- the issue database (kpi.sh) --------------------------------------------------------------
# bd_answer <kind> <header> <rows...>: what the fake bd answers to the query of that kind.
bd_answer() {
  local kind=$1
  shift
  mkdir -p "$t/bd/answers"
  printf '%s\n' "$@" >"$t/bd/answers/$kind"
}

# The four answers of an empty database: no phase, no finding, no red run, nobody waiting.
bd_empty() {
  bd_answer phases 'id,phase,status,basis,days,has_meta,cr_b,cr_a,si_b,si_a,se_b,se_a,qa_b,qa_a'
  bd_answer findings 'id,phase,lane,sev,outcome'
  bd_answer reds 'id,phase,cause'
  bd_answer owner 'id,kind,age_days'
}

# --- the emulator scripts (mt-reboot.sh, mt-update.sh) ------------------------------------------
# The scripts find adb at $ANDROID_HOME/platform-tools/adb, the repository's own; a test makes that
# a copy of the fake (scripts/tests/fakes/adb, whose header says what it answers from).

# adb_setup <serial:state:qemu>...: the fake as the SDK's adb, and the devices it lists (the state
# adb prints, and what `getprop ro.kernel.qemu` answers: 1 for an emulator). A dummy APK is
# $t/app.apk. Exports ANDROID_HOME.
adb_setup() {
  local spec serial rest state
  mkdir -p "$t/sdk/platform-tools"
  cp "$repo_root/scripts/tests/fakes/adb" "$t/sdk/platform-tools/adb"
  chmod +x "$t/sdk/platform-tools/adb"
  export ANDROID_HOME="$t/sdk"
  printf 'List of devices attached\n' >"$t/adb/devices"
  for spec in "$@"; do
    serial=${spec%%:*}
    rest=${spec#*:}
    state=${rest%%:*}
    printf '%s\t%s\r\n' "$serial" "$state" >>"$t/adb/devices"
    printf '%s\r\n' "${rest#*:}" >"$t/adb/qemu.$serial"
  done
  printf 'not an apk\n' >"$t/app.apk"
}

# adb_flag <name> [text]: a file the fake reads (see its header).
adb_flag() { printf '%s' "${2:-}" >"$t/adb/$1"; }

# The fake's device clock starts here; mt-reboot.sh's reminder is due on the whole minute that is
# `--minutes` (default 6) minutes after the one after this (the first look at the clock).
adb_clock_start=1797589000
due_of() { # <minutes>: the time the script computes from the first look at the clock
  echo $((((adb_clock_start / 60) + 1 + $1) * 60))
}

# expect_device_untouched <serial>: what the emulator scripts must not do to a device they were not
# given: no call of the fake changes anything on it (install, uninstall, reboot, push, grant, start,
# run-as, su).
expect_device_untouched() {
  local verb
  for verb in install uninstall reboot push "shell pm grant" "shell am start" "shell run-as" "shell su"; do
    expect_no_call adb "-s $1 $verb"
  done
}
