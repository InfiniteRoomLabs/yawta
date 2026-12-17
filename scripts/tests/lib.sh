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
  local text=""
  IFS= read -r -d '' text <"$1" || true
  while [[ "$text" == *$'\n' ]]; do text=${text%$'\n'}; done
  printf -v "$2" '%s' "$text"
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
