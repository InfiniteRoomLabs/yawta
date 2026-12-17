# shellcheck shell=bash
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh and lib.sh, which source this file
# The Build Tools version is written in three places (CLAUDE.md, Gotchas): buildToolsVersion in
# app/build.gradle.kts, build_tools_version in scripts/android-sdk.sh (the only place that script
# writes it), and release_build_tools_version in scripts/lib/release.sh. No gate step read the
# last one before these tests; a bump that missed it failed only the release build, after the
# tag was pushed. These tests read the real files of this repository ($repo_root).

# first_match <file> <regex with one group>: the group of the first line that matches.
first_match() {
  local line
  while IFS= read -r line; do
    if [[ "$line" =~ $2 ]]; then
      printf '%s' "${BASH_REMATCH[1]}"
      return 0
    fi
  done <"$1"
  return 1
}

# versions_agree <a> <b> <c>: all three are the same version of the form 37.0.0.
versions_agree() {
  [[ "$1" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] && [ "$1" = "$2" ] && [ "$2" = "$3" ]
}

test_happy_build_tools_version_is_the_same_in_all_three_places() {
  local gradle sdk lib
  gradle=$(first_match "$repo_root/app/build.gradle.kts" '^[[:space:]]*buildToolsVersion[[:space:]]*=[[:space:]]*"([^"]+)"')
  sdk=$(first_match "$repo_root/scripts/android-sdk.sh" '^build_tools_version=([^[:space:]#]+)')
  lib=$(first_match "$repo_root/scripts/lib/release.sh" '^release_build_tools_version=([^[:space:]#]+)')
  expect_in "$gradle" "." "buildToolsVersion was found in app/build.gradle.kts"
  expect_in "$sdk" "." "build_tools_version was found in scripts/android-sdk.sh"
  expect_in "$lib" "." "release_build_tools_version was found in scripts/lib/release.sh"
  note_assert
  versions_agree "$gradle" "$sdk" "$lib" || note_failure "the Build Tools version differs: app/build.gradle.kts $gradle, scripts/android-sdk.sh $sdk, scripts/lib/release.sh $lib; bump all three together"
}

test_sad_build_tools_versions_that_differ_are_not_in_agreement() {
  # The check's own control: it must fail when a place is behind, or the value is no version.
  note_assert
  ! versions_agree 37.0.0 37.0.0 36.0.0 || note_failure "a third place behind must not agree"
  note_assert
  ! versions_agree 37.0.0 36.0.0 37.0.0 || note_failure "a second place behind must not agree"
  note_assert
  ! versions_agree 36.0.0 37.0.0 37.0.0 || note_failure "a first place behind must not agree"
  note_assert
  ! versions_agree "" "" "" || note_failure "three empty values must not agree"
  note_assert
  ! versions_agree 37 37 37 || note_failure "a value that is no version must not agree"
  note_assert
  versions_agree 37.0.0 37.0.0 37.0.0 || note_failure "three equal versions must agree"
}

test_edge_the_sdk_script_writes_the_build_tools_version_only_once() {
  # A literal version in a package or in the apksigner path would be a fourth place.
  local line number=0 literal=""
  while IFS= read -r line; do
    number=$((number + 1))
    [[ "$line" =~ ^[[:space:]]*# ]] && continue
    if [[ "$line" =~ build-tools/[0-9] ]]; then literal+=" line $number"; fi
  done <"$repo_root/scripts/android-sdk.sh"
  expect_eq "$literal" "" "a literal build-tools version in code of scripts/android-sdk.sh"
  # shellcheck disable=SC2016 # the text searched for holds a literal $build_tools_version, not this shell's
  expect_in "$(<"$repo_root/scripts/android-sdk.sh")" 'build-tools/$build_tools_version@$build_tools_version' "the package is built from the variable"
  # shellcheck disable=SC2016 # as above
  expect_in "$(<"$repo_root/scripts/android-sdk.sh")" 'apksigner_jar="build-tools/$build_tools_version/lib/apksigner.jar"' "the apksigner path is built from the variable"
}
