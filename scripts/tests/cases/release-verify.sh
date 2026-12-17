# shellcheck shell=bash
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh and lib.sh, which source this file
# scripts/lib/release.sh: release_normalise_digest and release_check_certificate (the check
# the release build and `release:verify` share), and scripts/release-verify.sh (its task).
# apksigner is the fake java of scripts/tests/fakes: it prints what the test says.

# An APK to check: any file will do, the fake apksigner never reads it.
make_apk() { printf 'a made-up apk\n' >"${1:-$t/a.apk}"; }

certificate_passes() { # <expected digest>
  call release_check_certificate "$t/a.apk" "$1"
  expect_status 0
  expect_out "certificate SHA-256: $digest_lower"
  expect_out "release: the signing certificate matches the expected SHA-256"
}

certificate_refused() { # <expected digest> <message part>
  call release_check_certificate "$t/a.apk" "$1"
  expect_status 1
  expect_err "$2"
  expect_no_out "matches the expected"
}

# --- release_normalise_digest ----------------------------------------------------------

test_happy_normalise_digest_gives_lower_case_hex() {
  call release_normalise_digest "$digest_keytool"
  expect_eq "$out" "$digest_lower" "keytool's upper-case pairs with colons"
  call release_normalise_digest "$digest_lower"
  expect_eq "$out" "$digest_lower" "apksigner's lower-case hex"
}

test_edge_normalise_digest_drops_white_space_and_carriage_returns() {
  call release_normalise_digest $' 01 23\t45:AB \r\n'
  expect_eq "$out" "012345ab" "spaces, a tab, a colon, CR and LF are dropped"
}

# --- release_check_certificate ---------------------------------------------------------

test_happy_certificate_passes_for_the_expected_digest_in_every_form() {
  fake_sdk
  make_apk
  apksigner_ok "$digest_lower"
  certificate_passes "$digest_lower"
  certificate_passes "$digest_keytool"
  certificate_passes "${digest_lower^^}"
  certificate_passes " ${digest_lower:0:32} ${digest_lower:32}"$'\r\n'
}

test_happy_certificate_check_runs_apksigner_from_the_pinned_build_tools_with_warnings_as_errors() {
  fake_sdk
  make_apk
  apksigner_ok "$digest_lower"
  certificate_passes "$digest_lower"
  expect_call java "--enable-native-access=ALL-UNNAMED -jar"
  expect_call java "build-tools/$release_build_tools_version/lib/apksigner.jar verify --print-certs -v -Werr $t/a.apk"
  expect_out "Verifies"
  expect_out "Number of signers: 1"
}

test_happy_certificate_check_reads_the_digest_apksigner_prints_in_upper_case() {
  fake_sdk
  make_apk
  apksigner_ok "${digest_lower^^}"
  certificate_passes "$digest_lower"
}

test_raging_certificate_check_never_prints_the_certificates_names() {
  fake_sdk
  make_apk
  apksigner_ok "$digest_lower"
  certificate_passes "$digest_lower"
  expect_no_output "certificate DN"
  expect_no_output "Made Up"
  apksigner_ok "$digest_other"
  certificate_refused "$digest_lower" "the signing certificate is not the expected one"
  expect_no_output "certificate DN"
  expect_no_output "Made Up"
}

test_sad_certificate_check_refuses_a_wrong_digest_and_names_both() {
  fake_sdk
  make_apk
  apksigner_ok "$digest_other"
  certificate_refused "$digest_lower" "release: the signing certificate is not the expected one: expected $digest_lower, got $digest_other"
  expect_out "certificate SHA-256: $digest_other"
}

test_sad_certificate_check_refuses_a_digest_that_differs_in_one_digit() {
  fake_sdk
  make_apk
  apksigner_ok "${digest_lower:0:63}e"
  certificate_refused "$digest_lower" "is not the expected one"
}

test_raging_certificate_check_refuses_an_expected_value_that_is_not_a_sha256() {
  fake_sdk
  make_apk
  apksigner_ok "$digest_lower"
  local value
  for value in "" "not-a-digest" "${digest_lower:0:63}" "${digest_lower}0" "${digest_lower:0:63}g" ".*" "$digest_lower; id"; do
    certificate_refused "$value" "the expected certificate digest is not a SHA-256"
  done
  expect_no_calls java
}

test_sad_certificate_check_refuses_a_missing_apk() {
  fake_sdk
  apksigner_ok "$digest_lower"
  call release_check_certificate "$t/nothing.apk" "$digest_lower"
  expect_status 1
  expect_err "release: no APK at $t/nothing.apk"
  expect_no_calls java
}

test_sad_certificate_check_needs_android_home() {
  fake_sdk
  make_apk
  unset ANDROID_HOME
  call release_check_certificate "$t/a.apk" "$digest_lower"
  expect_status 1
  expect_err "ANDROID_HOME is not set"
  expect_no_calls java
}

test_sad_certificate_check_refuses_a_missing_apksigner() {
  fake_sdk
  make_apk
  rm "$t/sdk/build-tools/$release_build_tools_version/lib/apksigner.jar"
  call release_check_certificate "$t/a.apk" "$digest_lower"
  expect_status 1
  expect_err "release: no apksigner at "
  expect_err "run 'mise run sdk' first"
  expect_no_calls java
}

test_sad_certificate_check_refuses_an_apk_apksigner_does_not_verify() {
  fake_sdk
  make_apk
  apksigner_says 1 'DOES NOT VERIFY\nERROR: Missing META-INF/MANIFEST.MF\nSigner #1 certificate DN: CN=Made Up Name\n'
  call release_check_certificate "$t/a.apk" "$digest_lower"
  expect_status 1
  expect_err "DOES NOT VERIFY"
  expect_err "release: apksigner does not verify $t/a.apk"
  expect_no_err "certificate DN"
  expect_no_err "Made Up Name"
  expect_no_out "matches the expected"
}

test_sad_certificate_check_refuses_an_apk_with_no_signer() {
  fake_sdk
  make_apk
  apksigner_says 0 'Verifies\nNumber of signers: 0\n'
  certificate_refused "$digest_lower" "has 0 signers and 0 distinct signing certificates; a release has exactly one of each"
}

test_sad_certificate_check_refuses_two_signers() {
  fake_sdk
  make_apk
  apksigner_ok "$digest_lower" "$digest_other"
  certificate_refused "$digest_lower" "has 2 signers and 2 distinct signing certificates"
  # Two signers with the same certificate are still two signers.
  apksigner_ok "$digest_lower" "$digest_lower"
  certificate_refused "$digest_lower" "has 2 signers and 1 distinct signing certificates"
}

test_corner_certificate_check_refuses_one_signer_with_two_certificates() {
  fake_sdk
  make_apk
  apksigner_says 0 "Verifies\nNumber of signers: 1\nSigner #1 certificate SHA-256 digest: $digest_lower\nSigner #1 certificate SHA-256 digest: $digest_other\n"
  certificate_refused "$digest_lower" "has 1 signers and 2 distinct signing certificates"
}

test_edge_certificate_check_takes_one_certificate_printed_for_each_scheme() {
  fake_sdk
  make_apk
  apksigner_says 0 "Verifies\nNumber of signers: 1\nV2 Signer: certificate SHA-256 digest: $digest_lower\nSigner #1 certificate SHA-256 digest: $digest_lower\n"
  certificate_passes "$digest_lower"
}

test_edge_certificate_check_reads_apksigner_output_with_carriage_returns() {
  fake_sdk
  make_apk
  apksigner_says 0 "Verifies\r\nNumber of signers: 1\r\nSigner #1 certificate SHA-256 digest: $digest_lower\r\n"
  certificate_passes "$digest_lower"
  # The last line ends in a carriage return with no line feed: Git Bash's tools keep that one.
  apksigner_says 0 "Verifies\nSigner #1 certificate SHA-256 digest: $digest_lower\nNumber of signers: 1\r"
  certificate_passes "$digest_lower"
}

# --- the script: scripts/release-verify.sh (task release:verify) ----------------------------

test_happy_verify_script_passes_for_the_expected_digest() {
  fake_sdk
  make_apk
  apksigner_ok "$digest_lower"
  run_script release-verify "$t/a.apk" --expected "$digest_keytool"
  expect_status 0
  expect_out "release: the signing certificate matches the expected SHA-256"
  expect_call java "verify --print-certs -v -Werr"
}

test_happy_verify_script_takes_the_expected_digest_from_the_environment() {
  fake_sdk
  make_apk
  apksigner_ok "$digest_lower"
  export YAWTA_CERT_SHA256="$digest_keytool"
  run_script release-verify "$t/a.apk"
  expect_status 0
  expect_out "matches the expected SHA-256"
}

test_edge_verify_script_prefers_the_flag_to_the_environment() {
  fake_sdk
  make_apk
  apksigner_ok "$digest_lower"
  export YAWTA_CERT_SHA256="$digest_other"
  run_script release-verify "$t/a.apk" --expected "$digest_lower"
  expect_status 0
  run_script release-verify "$t/a.apk"
  expect_status 1
  expect_err "is not the expected one"
}

test_sad_verify_script_needs_an_expected_digest() {
  fake_sdk
  make_apk
  run_script release-verify "$t/a.apk"
  expect_status 1
  expect_err "release-verify: no expected digest: pass --expected or set YAWTA_CERT_SHA256"
  expect_no_calls java
  export YAWTA_CERT_SHA256=
  run_script release-verify "$t/a.apk"
  expect_status 1
  expect_err "no expected digest"
}

test_sad_verify_script_refuses_a_wrong_digest() {
  fake_sdk
  make_apk
  apksigner_ok "$digest_other"
  run_script release-verify "$t/a.apk" --expected "$digest_lower"
  expect_status 1
  expect_err "the signing certificate is not the expected one"
}

test_edge_verify_script_reads_a_relative_apk_path_from_where_it_was_started() {
  fake_sdk
  mkdir "$t/work" "$t/elsewhere"
  make_apk "$t/work/here.apk"
  apksigner_ok "$digest_lower"
  run_in "$t/work" release-verify here.apk --expected "$digest_lower"
  expect_status 0
  expect_call java "/work/here.apk"
  run_in "$t/elsewhere" release-verify here.apk --expected "$digest_lower"
  expect_status 1
  expect_err "release: no APK at "
}

test_edge_verify_script_reads_a_relative_apk_path_from_the_directory_mise_started_in() {
  fake_sdk
  mkdir "$t/work" "$t/elsewhere"
  make_apk "$t/work/here.apk"
  apksigner_ok "$digest_lower"
  export MISE_ORIGINAL_CWD="$t/work"
  run_in "$t/elsewhere" release-verify here.apk --expected "$digest_lower"
  expect_status 0
  expect_call java "/work/here.apk"
}
