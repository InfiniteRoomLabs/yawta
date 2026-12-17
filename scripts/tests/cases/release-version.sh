# shellcheck shell=bash
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh and lib.sh, which source this file
# scripts/lib/release.sh: release_version (the tag -> version name and code, spec K-12).
# Called in the test's own shell; the library is sourced by run.sh.

# release_accepts <tag> <name> <code>
release_accepts() {
  call release_version "$1"
  expect_status 0
  expect_eq "$release_version_name" "$2" "version name of $1"
  expect_eq "$release_version_code" "$3" "version code of $1"
}

# release_refuses <tag> <message part>
release_refuses() {
  release_version_name="" release_version_code=""
  call release_version "$1"
  expect_status 1
  expect_err "$2"
  expect_eq "$release_version_name$release_version_code" "" "nothing is set for the refused tag '$1'"
}

test_happy_release_version_gives_name_and_code() {
  release_accepts v0.1.0 0.1.0 1000
  release_accepts v1.2.3 1.2.3 1002003
  release_accepts v0.0.1 0.0.1 1
  release_accepts v1.0.0 1.0.0 1000000
}

test_edge_release_version_takes_the_largest_numbers_that_fit() {
  release_accepts v2100.0.0 2100.0.0 2100000000
  release_accepts v0.999.999 0.999.999 999999
  release_accepts v2099.999.999 2099.999.999 2099999999
}

test_edge_release_version_orders_by_number_not_by_text() {
  release_accepts v0.0.10 0.0.10 10
  release_accepts v0.10.0 0.10.0 10000
  note_assert
  if [ "$release_version_code" -le 9999 ]; then note_failure "0.10.0 must outrank 0.9.999"; fi
}

test_sad_release_version_refuses_a_tag_that_is_not_a_release_tag() {
  release_refuses v1.2 "is not a release tag"
  release_refuses 1.2.3 "is not a release tag"
  release_refuses v1.2.3-rc.1 "is not a release tag"
  release_refuses nightly "is not a release tag"
  release_refuses "" "is not a release tag"
  release_refuses v1.2.3.4 "is not a release tag"
}

test_sad_release_version_refuses_leading_zeros() {
  release_refuses v01.2.3 "is not a release tag"
  release_refuses v1.02.3 "is not a release tag"
  release_refuses v1.2.03 "is not a release tag"
}

test_sad_release_version_refuses_minor_and_patch_of_a_thousand_or_more() {
  release_refuses v1.1000.0 "is not a release tag"
  release_refuses v1.0.1000 "is not a release tag"
}

test_sad_release_version_refuses_a_major_of_five_digits() {
  release_refuses v10000.0.0 "is not a release tag"
}

test_sad_release_version_refuses_version_code_zero() {
  release_refuses v0.0.0 "gives the version code 0"
}

test_raging_release_version_refuses_a_code_above_what_android_accepts() {
  release_refuses v2100.0.1 "gives the version code 2100000001"
  release_refuses v2101.0.0 "gives the version code 2101000000"
  release_refuses v9999.999.999 "gives the version code 9999999999"
}

test_raging_release_version_refuses_a_tag_with_a_line_break_or_shell_text() {
  release_refuses $'v1.2.3\nv4.5.6' "is not a release tag"
  release_refuses 'v1.2.3; touch x' "is not a release tag"
  # shellcheck disable=SC2016 # hostile text that must reach the function as it is
  release_refuses 'v1.2.$(id)' "is not a release tag"
}
