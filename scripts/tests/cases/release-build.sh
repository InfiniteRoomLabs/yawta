# shellcheck shell=bash
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh and lib.sh, which source this file
# scripts/release-build.sh (task release:build): the signed build. Gradle is the fake
# ./gradlew of scripts/tests/fakes, apksigner the fake java, aapt2 the fake aapt2; nothing
# here signs anything or reads a key. What is not here: the removal retry of
# remove_keystore (it waits seconds for a locked file) and the INT and TERM traps.
# Every run below also fails the test when any made-up signing value shows in its output.

tag=v0.5.0 # names HEAD in the throwaway repository

# badging <code> <name>: what the fake aapt2 prints (after the three attributes aapt2 prints
# before them, and with one after them, as the real one does).
badging() {
  printf "package: name='com.example.made.up' versionCode='%s' versionName='%s' platformBuildVersionName='17'\n" "$1" "$2" >"$t/aapt/badging"
}

# build_ready: a repository of its own, the SDK fakes, the five inputs, and an APK that
# passes every check; $ks is where the keystore goes.
build_ready() {
  own_repo
  fake_sdk
  signing_env
  apksigner_ok "$digest_lower"
  badging 5000 0.5.0
  printf 0 >"$t/aapt/status"
  printf ok >"$t/gradle/mode"
  ks="$t/ks"
  export FAKE_KS_DIR="$ks"
  head_commit=$(git -C "$repo" rev-parse HEAD)
}

run_build() { run_script release-build "${1:-$tag}" --keystore-dir "$ks" "${@:2}"; }

# refused_before_gradle <message part>: the build stopped before Gradle started.
refused_before_gradle() {
  expect_status 1
  expect_err "release-build: $1"
  expect_no_calls gradle
  expect_no_path "$ks"
  expect_no_path "$repo/build/release"
}

# --- the success path ------------------------------------------------------------------

test_happy_build_signs_checks_and_writes_the_release_files() {
  build_ready
  # The control of the leak check every run gets: it has the four secret values to look for.
  expect_eq "${#secret_values[@]}" 4 "values no output may hold"
  run_build
  expect_status 0
  expect_out "release-build: version 0.5.0, version code 5000, commit $head_commit"
  expect_err "release-build: removed the keystore directory"
  expect_eq "$(grep -c 'removed the keystore directory' <<<"$err")" 1 "the removal is reported once"
  expect_out "release-build: wrote build/release/yawta-0.5.0.apk and build/release/yawta-0.5.0.apk.sha256 (SHA-256 "
  expect_out "certificate SHA-256: $digest_lower"
  # The files: Gradle's APK, and a checksum file `sha256sum -c` reads.
  expect_eq "$(<"$repo/build/release/yawta-0.5.0.apk")" "a made-up apk" "the APK is Gradle's"
  expect_eq "$(<"$repo/build/release/yawta-0.5.0.apk.sha256")" "$(sha256sum <"$repo/build/release/yawta-0.5.0.apk" | cut -d ' ' -f 1)  yawta-0.5.0.apk" "the checksum file's line"
  (cd "$repo/build/release" && sha256sum -c yawta-0.5.0.apk.sha256 >/dev/null 2>&1)
  expect_eq "$?" 0 "sha256sum -c reads the checksum file"
  # What Gradle was asked for.
  # The whole command line, so an extra flag (a -Pyawta.signed=false after the true) or task shows.
  expect_eq "$(<"$t/gradle/calls")" "--no-daemon --no-configuration-cache --no-build-cache --console=plain --warning-mode=fail --dependency-verification strict -Pkotlin.compiler.execution.strategy=in-process -Pyawta.signed=true -Pyawta.versionName=0.5.0 -Pyawta.versionCode=5000 -Pyawta.commit=$head_commit :app:assembleRelease :app:checkReleaseManifestPermissions" "the one Gradle call"
  expect_call java "verify --print-certs -v -Werr"
  expect_call aapt "dump badging"
  expect_eq "$(<"$t/aapt/keystore-seen")$(<"$t/java/keystore-seen")" "gonegone" "the keystore is gone before aapt2 and apksigner start"
  # The keystore Gradle saw: decoded, in the directory asked for, gone afterwards, private on Linux.
  expect_eq "$(<"$t/gradle/keystore-content")" "$made_up_keystore_text" "the keystore file Gradle saw"
  keystore_seen=$(<"$t/gradle/keystore-path")
  keystore_seen=${keystore_seen//\\//}
  expect_eq "${keystore_seen##*/ks/}" "release.p12" "the keystore is release.p12 in the directory asked for"
  expect_no_path "$ks"
  if [ "$(uname -s)" = Linux ]; then
    expect_eq "$(<"$t/gradle/keystore-mode")" "700 600" "mode of the directory and the file (umask 077)"
  fi
  # The signing inputs reach Gradle alone: no base64 copy, no expected digest; apksigner and
  # aapt2 see none of the four secrets (the expected digest is public and stays exported).
  local seen
  seen=" $(sort -u "$t/gradle/env" | tr '\n' ' ')"
  expect_in "$seen" " YAWTA_KEYSTORE_FILE " "Gradle sees the keystore file"
  expect_in "$seen" " YAWTA_KEYSTORE_PASSWORD " "Gradle sees the store password"
  expect_in "$seen" " YAWTA_KEY_ALIAS " "Gradle sees the alias"
  expect_in "$seen" " YAWTA_KEY_PASSWORD " "Gradle sees the key password"
  expect_not_in "$seen" "YAWTA_KEYSTORE_B64" "Gradle sees no base64 copy of the keystore"
  expect_not_in "$seen" "YAWTA_CERT_SHA256" "Gradle sees no expected digest"
  seen=" $(sort -u "$t/java/env" "$t/aapt/env" | tr '\n' ' ')"
  expect_eq "$seen" " YAWTA_CERT_SHA256 " "the YAWTA_ variables apksigner and aapt2 see"
}

test_edge_build_decodes_a_keystore_text_wrapped_in_lines() {
  build_ready
  export YAWTA_KEYSTORE_B64=$'bWFkZS11\r\ncCBrZXlz \tdG9yZSBi\neXRlcw==\r\n'
  run_build
  expect_status 0
  expect_eq "$(<"$t/gradle/keystore-content")" "$made_up_keystore_text" "the keystore file Gradle saw"
}

test_edge_build_works_without_a_tag_into_new_directories() {
  build_ready
  ks="$t/deeper/than/one/ks"
  badging 9000 0.9.0
  run_build v0.9.0 --out "$t/new/out"
  expect_status 0
  expect_file "$t/new/out/yawta-0.9.0.apk"
  expect_file "$t/new/out/yawta-0.9.0.apk.sha256"
  expect_no_path "$repo/build/release"
  expect_no_path "$ks"
}

test_edge_build_replaces_older_release_files_and_leaves_no_temporary_directory() {
  build_ready
  mkdir -p "$repo/build/release"
  printf 'old apk\n' >"$repo/build/release/yawta-0.5.0.apk"
  printf 'old sum\n' >"$repo/build/release/yawta-0.5.0.apk.sha256"
  run_script release-build "$tag"
  expect_status 0
  expect_eq "$(<"$repo/build/release/yawta-0.5.0.apk")" "a made-up apk" "the older APK is replaced"
  expect_in "$(<"$repo/build/release/yawta-0.5.0.apk.sha256")" "yawta-0.5.0.apk" "the older checksum file is replaced"
  expect_not_in "$(<"$repo/build/release/yawta-0.5.0.apk.sha256")" "old sum" "the older checksum file is replaced"
  expect_eq "$(ls -A "$t/tmp")" "" "the temporary directory after a build with the default keystore directory"
  printf 1 >"$t/aapt/status"
  run_script release-build "$tag"
  expect_status 1
  expect_eq "$(ls -A "$t/tmp")" "" "the temporary directory after a failed build"
}

# --- the inputs -------------------------------------------------------------------------

test_sad_build_names_the_one_input_that_is_missing_or_blank() {
  build_ready
  local names=(YAWTA_KEYSTORE_B64 YAWTA_KEYSTORE_PASSWORD YAWTA_KEY_ALIAS YAWTA_KEY_PASSWORD YAWTA_CERT_SHA256)
  local forms=("unset" "" "   " $'\t' $'\r\n')
  local i
  for i in 0 1 2 3 4; do
    signing_env
    if [ "${forms[$i]}" = unset ]; then unset "${names[$i]}"; else export "${names[$i]}=${forms[$i]}"; fi
    run_build
    refused_before_gradle "empty or not set: ${names[$i]}; a release build needs all of"
  done
}

test_sad_build_names_the_inputs_that_are_missing_in_the_order_it_lists_them() {
  build_ready
  unset YAWTA_KEY_ALIAS YAWTA_CERT_SHA256
  run_build
  refused_before_gradle "empty or not set: YAWTA_KEY_ALIAS, YAWTA_CERT_SHA256; a release build needs all of"
  signing_env
  unset YAWTA_KEYSTORE_B64 YAWTA_KEYSTORE_PASSWORD YAWTA_KEY_ALIAS YAWTA_KEY_PASSWORD YAWTA_CERT_SHA256
  run_build
  refused_before_gradle "empty or not set: YAWTA_KEYSTORE_B64, YAWTA_KEYSTORE_PASSWORD, YAWTA_KEY_ALIAS, YAWTA_KEY_PASSWORD, YAWTA_CERT_SHA256; a release build needs all of"
}

# --- the tag and the tree ---------------------------------------------------------------

test_sad_build_refuses_what_is_not_a_release_tag() {
  build_ready
  run_build v1.2
  refused_before_gradle "not a release tag"
  expect_err "is not a release tag: v<major>.<minor>.<patch>"
}

test_sad_build_refuses_a_tree_with_a_changed_file() {
  build_ready
  printf 'changed\n' >>"$repo/.gitignore"
  run_build
  refused_before_gradle "the working tree is not clean; a release is built from a committed tree only"
}

test_sad_build_refuses_a_tree_with_a_new_file() {
  build_ready
  printf 'new\n' >"$repo/new-file.txt"
  run_build
  refused_before_gradle "the working tree is not clean"
}

test_sad_build_refuses_a_tag_that_names_another_commit_than_head() {
  build_ready
  local other
  other=$(git -C "$repo" rev-parse 'refs/tags/v0.1.0^{commit}')
  run_build v0.1.0
  refused_before_gradle "v0.1.0 names $other, but HEAD is $head_commit"
}

# --- the keystore -----------------------------------------------------------------------

test_sad_build_refuses_a_keystore_directory_that_exists_and_leaves_it_alone() {
  build_ready
  mkdir "$ks"
  printf 'keep me\n' >"$ks/sentinel"
  run_build
  expect_status 1
  expect_err "exists already; the keystore goes into a new directory"
  expect_no_calls gradle
  expect_eq "$(<"$ks/sentinel")" "keep me" "what was in the directory before"
}

test_sad_build_refuses_a_keystore_that_is_not_base64_and_removes_the_directory() {
  build_ready
  export YAWTA_KEYSTORE_B64='!!! not base64 !!!'
  secret_values+=("$YAWTA_KEYSTORE_B64")
  run_build
  expect_status 1
  expect_err "release-build: YAWTA_KEYSTORE_B64 is not valid base64"
  expect_err "release-build: removed the keystore directory"
  expect_no_calls gradle
  expect_no_path "$ks"
}

test_sad_build_refuses_a_keystore_that_decodes_to_nothing() {
  build_ready
  # A base64 that succeeds and writes nothing, ahead of the real one on PATH. It reads all
  # of its input first: a stub that leaves at once can be gone before `tr` writes, `tr` then
  # dies of SIGPIPE, and under pipefail the script takes its "not valid base64" branch
  # (seen once in CI; 60 of 400 bare pipelines on an idle Linux machine).
  mkdir "$t/stub"
  printf '#!/usr/bin/env bash\ncat >/dev/null\nexit 0\n' >"$t/stub/base64"
  chmod +x "$t/stub/base64"
  PATH="$t/stub:$PATH" run_build
  expect_status 1
  expect_err "release-build: YAWTA_KEYSTORE_B64 decodes to nothing"
  expect_err "release-build: removed the keystore directory"
  expect_no_calls gradle
  expect_no_path "$ks"
}

# --- Gradle and what it built -----------------------------------------------------------

test_sad_build_stops_when_gradle_fails_and_removes_the_keystore() {
  build_ready
  printf 'fail' >"$t/gradle/mode"
  run_build
  expect_status 1
  expect_err "release-build: the Gradle build failed"
  expect_err "release-build: removed the keystore directory"
  expect_no_path "$ks"
  expect_no_path "$repo/build/release"
  expect_no_calls aapt
}

test_sad_build_refuses_when_gradle_writes_no_apk_even_if_an_older_one_is_there() {
  build_ready
  printf 'no-apk' >"$t/gradle/mode"
  mkdir -p "$repo/app/build/outputs/apk/release"
  printf 'an older apk\n' >"$repo/app/build/outputs/apk/release/app-release.apk"
  run_build
  expect_status 1
  expect_err "release-build: Gradle wrote no signed APK at app/build/outputs/apk/release/app-release.apk"
  expect_no_path "$repo/build/release"
  expect_no_calls aapt
}

test_sad_build_refuses_an_apk_aapt2_cannot_read() {
  build_ready
  printf '1' >"$t/aapt/status"
  run_build
  expect_status 1
  expect_err "release-build: aapt2 cannot read app/build/outputs/apk/release/app-release.apk"
  expect_no_path "$repo/build/release"
}

test_sad_build_refuses_an_apk_with_another_version_code() {
  build_ready
  badging 5001 0.5.0
  run_build
  expect_status 1
  expect_err "release-build: the APK does not carry version 0.5.0 (5000)"
  expect_no_path "$repo/build/release"
  expect_no_calls java
}

test_sad_build_refuses_an_apk_with_another_version_name() {
  build_ready
  badging 5000 0.5.1
  run_build
  expect_status 1
  expect_err "the APK does not carry version 0.5.0 (5000)"
  expect_no_path "$repo/build/release"
}

test_raging_build_refuses_a_version_that_only_looks_like_the_tags() {
  build_ready
  badging 50000 10.5.0
  run_build
  expect_status 1
  expect_err "the APK does not carry version 0.5.0 (5000)"
}

test_sad_build_refuses_an_apk_signed_with_another_certificate() {
  build_ready
  apksigner_ok "$digest_other"
  run_build
  expect_status 1
  expect_err "release-build: the APK failed the signature check"
  expect_err "the signing certificate is not the expected one"
  expect_no_path "$repo/build/release"
  expect_no_path "$ks"
}

test_sad_build_refuses_an_apk_apksigner_does_not_verify() {
  build_ready
  apksigner_says 1 'DOES NOT VERIFY\n'
  run_build
  expect_status 1
  expect_err "release-build: the APK failed the signature check"
  expect_no_path "$repo/build/release"
}

test_sad_build_refuses_an_expected_digest_that_is_not_a_sha256_after_the_build() {
  build_ready
  export YAWTA_CERT_SHA256="not-a-digest"
  run_build
  expect_status 1
  expect_err "the expected certificate digest is not a SHA-256"
  expect_err "release-build: the APK failed the signature check"
  expect_no_path "$repo/build/release"
}

test_corner_build_takes_the_expected_digest_in_keytools_form_with_the_apksigner_form() {
  build_ready
  export YAWTA_CERT_SHA256="  ${digest_keytool}"$'\r'
  run_build
  expect_status 0
  expect_file "$repo/build/release/yawta-0.5.0.apk"
}

test_raging_build_refuses_a_tree_git_cannot_read() {
  build_ready
  printf 'changed\n' >>"$repo/CHANGELOG.md"
  printf 'not an index' >"$repo/.git/index"
  run_build
  refused_before_gradle "cannot read the state of the working tree"
}

test_raging_build_under_an_inherited_xtrace_prints_no_secret() {
  # SHELLOPTS=xtrace in the environment makes every bash start with `set -x`; without
  # `set +xv` at the top of the script, the trace holds the five inputs it reads. The
  # variable cannot be set in this shell (it is read-only), so usage is started through env.
  build_ready
  status=0
  # shellcheck disable=SC2034 # status is read by expect_status (lib.sh)
  (cd "$repo" && env SHELLOPTS=xtrace usage bash scripts/release-build.sh "$tag" --keystore-dir "$ks") >"$t/out" 2>"$t/err" </dev/null || status=$?
  slurp "$t/out" out
  slurp "$t/err" err
  expect_status 0
  # The control: the trace was on in the shell the script started in (the runner's guard is
  # read first), so a script that did not switch it off would have printed its inputs.
  expect_err "script_tests_guard=ran"
  local secret
  for secret in "${secret_values[@]}"; do
    expect_no_output "$secret"
  done
}
