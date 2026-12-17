# shellcheck shell=bash
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh and lib.sh, which source this file
# scripts/release-guard.sh (task release:guard): the release workflow's first check.
# The throwaway repository's tags and what each one has wrong are listed in run.sh.

# existing_releases <line...>: the file --releases reads (a line can carry \r).
existing_releases() {
  local line
  : >"$t/releases"
  for line in "$@"; do printf '%s\n' "$line" >>"$t/releases"; done
}
no_releases() { : >"$t/releases"; }

# guard_passes <tag> [args...]: the guard succeeds and prints the three lines.
guard_passes() {
  local tag=$1 commit
  shift
  run_script release-guard "$tag" --releases "$t/releases" "$@"
  commit=$(git -C "$repo" rev-parse "refs/tags/$tag^{commit}")
  expect_status 0
  expect_out "version_name=${tag#v}"
  expect_out "commit=$commit"
}

# guard_refuses <tag> <message part> [args...]: it fails with the reason and prints nothing a
# workflow step could append to its outputs.
guard_refuses() {
  local tag=$1 message=$2
  shift 2
  run_script release-guard "$tag" --releases "$t/releases" "$@"
  expect_status 1
  expect_err "release-guard: "
  expect_err "$message"
  expect_eq "$out" "" "stdout of a refused $tag"
}

test_happy_guard_prints_the_version_the_code_and_the_commit() {
  no_releases
  run_script release-guard v0.1.0 --releases "$t/releases"
  expect_status 0
  expect_eq "$out" "version_name=0.1.0"$'\n'"version_code=1000"$'\n'"commit=$(git -C "$repo" rev-parse 'refs/tags/v0.1.0^{commit}')" "the three lines for a workflow step's outputs"
  expect_err "release-guard: v0.1.0 is a release tag: version 0.1.0, version code 1000"
  expect_err "release-guard: v0.1.0 is greater than every existing release (0)"
  expect_err "release-guard: CHANGELOG.md has no entry under [Unreleased]"
}

test_happy_guard_takes_the_commit_an_annotated_tag_points_at() {
  no_releases
  run_script release-guard v0.3.0 --releases "$t/releases"
  expect_status 0
  expect_out "commit=$(git -C "$repo" rev-parse 'refs/tags/v0.3.0^{commit}')"
  expect_no_out "commit=$(git -C "$repo" rev-parse refs/tags/v0.3.0)"
}

test_happy_guard_asks_gh_for_the_existing_releases_when_given_no_file() {
  # The answer has carriage returns, as gh run by Windows jq prints it.
  gh_rule 'release list*' 0 'v0.0.9\r\nv0.0.10\r\n'
  run_script release-guard v0.1.0
  expect_status 0
  expect_err "greater than every existing release (2)"
  expect_call gh "release list --limit 1000 --json tagName --jq"
}

test_sad_guard_stops_when_gh_cannot_list_the_releases() {
  gh_rule 'release list*' 1 -
  run_script release-guard v0.1.0
  expect_status 1
  expect_err "cannot list the existing releases with gh"
  expect_eq "$out" "" "a failed read passes nothing on"
}

test_sad_guard_stops_when_the_releases_file_cannot_be_read() {
  run_script release-guard v0.1.0 --releases "$t/nothing"
  expect_status 1
  expect_err "release-guard: cannot read "
  expect_eq "$out" "" "stdout"
}

test_edge_guard_orders_versions_by_number_in_every_part() {
  # The new tag outranks the existing release in one part although it is lower in the next.
  existing_releases v0.999.999
  guard_passes v1.0.0
  existing_releases v0.1.999
  guard_passes v0.2.0
  existing_releases v0.0.9 v0.0.10 v0.0.999
  guard_passes v0.1.0
}

test_sad_guard_refuses_a_version_that_is_lower_by_number_though_higher_by_text() {
  existing_releases v0.0.10
  guard_refuses v0.0.9 "v0.0.9 is not greater than the existing release v0.0.10"
}

test_sad_guard_refuses_a_lower_minor_and_a_lower_major() {
  existing_releases v0.2.0 v1.0.0
  guard_refuses v0.1.999 "v0.1.999 is not greater than the existing release v0.2.0"
}

test_sad_guard_refuses_the_version_of_an_existing_release() {
  existing_releases v0.0.9 v0.1.0
  guard_refuses v0.1.0 "v0.1.0 is not greater than the existing release v0.1.0"
}

test_raging_guard_checks_every_existing_release_not_only_the_first_or_last() {
  existing_releases v0.0.9 v1.2.3 v0.0.10
  guard_refuses v0.1.0 "is not greater than the existing release v1.2.3"
}

test_edge_guard_reads_a_release_list_with_carriage_returns_and_blank_lines() {
  printf 'v0.0.9\r\n\r\nv0.0.10\r\n\n' >"$t/releases"
  guard_passes v0.1.0
  expect_err "greater than every existing release (2)"
}

test_raging_guard_refuses_when_an_existing_release_is_not_a_version() {
  existing_releases v0.0.9 nightly
  guard_refuses v0.1.0 "the existing release nightly is not tagged v<major>.<minor>.<patch>, so it cannot be ordered against v0.1.0"
  existing_releases v1.0 v0.0.9
  guard_refuses v0.1.0 "the existing release v1.0 is not tagged"
}

test_sad_guard_refuses_what_is_not_a_release_tag() {
  no_releases
  guard_refuses v1.0 "not a release tag"
  guard_refuses v0.0.0 "not a release tag"
  expect_no_calls gh
}

test_sad_guard_refuses_a_tag_the_repository_does_not_have() {
  no_releases
  guard_refuses v9.9.9 "no tag v9.9.9 in this repository"
}

test_sad_guard_refuses_a_commit_that_is_not_on_main() {
  no_releases
  guard_refuses v0.4.0 "is not on origin/main; a release is cut from main only (spec K-11)"
}

test_happy_guard_takes_the_ref_of_the_main_flag() {
  no_releases
  guard_passes v0.4.0 --main side
  guard_refuses v0.1.0 "is not on side" --main side
}

test_sad_guard_refuses_a_main_ref_that_does_not_exist() {
  no_releases
  guard_refuses v0.1.0 "no ref nosuchref to check the tagged commit against" --main nosuchref
}

# What each tag's changelog (as committed, not as it is in the working tree) has wrong.

test_sad_guard_reads_the_changelog_of_the_tagged_commit_not_the_working_tree() {
  no_releases
  # The tip of main has a section for 0.1.1; the commit tagged v0.1.1 does not.
  expect_in "$(<"$repo/CHANGELOG.md")" "## [0.1.1] - " "the working tree's changelog has the section"
  guard_refuses v0.1.1 "CHANGELOG.md in the commit of v0.1.1 has no usable [0.1.1] section"
  expect_err "has no section for [0.1.1]"
}

test_sad_guard_refuses_a_commit_without_a_changelog() {
  no_releases
  guard_refuses v0.1.9 "the commit of v0.1.9 has no CHANGELOG.md"
}

test_sad_guard_refuses_an_empty_or_a_doubled_section() {
  no_releases
  guard_refuses v0.1.2 "has no usable [0.1.2] section"
  expect_err "the [0.1.2] section of CHANGELOG.md at v0.1.2 is empty"
  guard_refuses v0.1.3 "has no usable [0.1.3] section"
  expect_err "has 2 sections for [0.1.3]"
}

test_sad_guard_refuses_an_entry_left_under_unreleased() {
  no_releases
  guard_refuses v0.1.4 "the [Unreleased] section of CHANGELOG.md at v0.1.4 is not empty"
}

test_sad_guard_refuses_two_unreleased_headings() {
  no_releases
  guard_refuses v0.1.7 "CHANGELOG.md at v0.1.7 has 2 [Unreleased] sections; it may have one"
}

test_edge_guard_reads_a_changelog_with_crlf_line_ends() {
  no_releases
  guard_passes v0.1.5
}

test_corner_guard_refuses_an_entry_under_unreleased_in_a_crlf_changelog() {
  no_releases
  guard_refuses v0.1.8 "the [Unreleased] section of CHANGELOG.md at v0.1.8 is not empty"
}

test_happy_guard_takes_a_releases_file_relative_to_the_repository_root() {
  own_repo
  printf 'v0.0.9\n' >"$repo/known.txt"
  run_in "$t" release-guard v0.1.0 --releases known.txt
  expect_status 0
  expect_err "greater than every existing release (1)"
}

test_edge_guard_passes_a_changelog_without_an_unreleased_heading() {
  no_releases
  guard_passes v0.1.10
}

test_edge_guard_passes_an_unreleased_heading_that_holds_only_a_subheading() {
  no_releases
  guard_passes v0.1.11
}
