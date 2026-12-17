# shellcheck shell=bash
# shellcheck disable=SC2154 # t, repo, template, run_dir, repo_root, out, err, status, and the made-up values come from scripts/tests/run.sh and lib.sh, which source this file
# scripts/release-environment.sh (task release:environment): restricts the `release`
# environment to v* tags through `gh api`. gh is the fake of scripts/tests/fakes; a write it
# is asked for is recorded, never made. The jq programs the script hands to gh are not run
# here (the fake does not run jq): the answers a test gives are what they would print.

# Every run names a made-up repository (--repo), so a gh other than the fake that ever
# answered could not change the real one; one dry run reads the default.
env_repo=example-owner/example-repo
env_api="repos/$env_repo/environments/release"
put_body='{"deployment_branch_policy":{"protected_branches":false,"custom_branch_policies":true},"wait_timer":5}'

# gh_knows_environment <custom policies: true|false> <policy lines> [repo]: an environment
# `release` whose custom policies are on or off, with these policies ("<id> <type> <name>").
gh_knows_environment() {
  local api="repos/${3:-$env_repo}/environments/release"
  gh_rule "api $api --jq .name" 0 'release\n'
  gh_rule "api $api --jq {name*" 0 '{"name":"release"}\n'
  gh_rule "api $api --jq .deployment_branch_policy.custom*" 0 "$1\\n"
  gh_rule "api $api --jq (.protection_rules*" 0 "$put_body\\n"
  gh_rule "api --paginate $api/deployment-branch-policies --jq*" 0 "$2"
  gh_rule "api --method PUT $api --input -" 0 -
  gh_rule "api --method POST $api/deployment-branch-policies*" 0 '  added: id 9, tag v*\n'
  gh_rule "api --method DELETE $api/deployment-branch-policies/*" 0 -
}

test_happy_dry_run_reports_the_state_and_changes_nothing() {
  gh_knows_environment false ""
  run_script release-environment --dry-run --repo "$env_repo"
  expect_status 0
  expect_out "release-environment: repository $env_repo, environment release, dry run: nothing is changed"
  expect_out "deployment policies: none"
  expect_out "PUT $env_api with $put_body"
  expect_out "add the tag policy 'v*'"
  expect_eq "$(grep -c '^now:' <<<"$out")" 1 "a dry run shows the state once"
  expect_no_writes
}

test_happy_dry_run_keeps_the_tag_policy_and_deletes_every_other() {
  gh_knows_environment true $'7 tag v*\n8 branch main\n9 tag release-*\n'
  run_script release-environment --dry-run --repo "$env_repo"
  expect_status 0
  expect_out "keep the tag policy 'v*'"
  expect_out "delete the branch policy 'main' (id 8)"
  expect_out "delete the tag policy 'release-*' (id 9)"
  expect_no_out "add the tag policy"
  expect_no_writes
}

test_happy_apply_sends_the_settings_adds_the_policy_and_deletes_the_others() {
  gh_knows_environment true $'8 branch main\n'
  run_script release-environment --repo "$env_repo"
  expect_status 0
  expect_call gh "api --method PUT $env_api --input -"
  expect_eq "$(cat "$t"/gh/stdin.*)" "$put_body" "the body of the PUT is the environment's settings with custom policies on"
  expect_call gh "api --method POST $env_api/deployment-branch-policies -f name=v* -f type=tag"
  expect_call gh "api --method DELETE $env_api/deployment-branch-policies/8"
  expect_eq "$(grep -c '^now:' <<<"$out")" 2 "the state is shown before and after"
}

test_happy_a_second_run_changes_nothing() {
  gh_knows_environment true $'7 tag v*\n'
  run_script release-environment --repo "$env_repo"
  expect_status 0
  expect_out "keep the tag policy 'v*'"
  expect_call gh "api --method PUT $env_api --input -"
  expect_no_call gh "--method POST"
  expect_no_call gh "--method DELETE"
}

test_edge_apply_with_custom_policies_off_never_lists_policies() {
  gh_knows_environment false ""
  run_script release-environment --dry-run --repo "$env_repo"
  expect_status 0
  expect_no_call gh "--paginate"
}

test_edge_carriage_returns_in_the_policy_lines_of_gh_are_dropped() {
  # Windows jq ends each line with CR: "7 tag v*" must still be the policy to keep.
  gh_knows_environment true $'7 tag v*\r\n8 branch main\r\n'
  run_script release-environment --repo "$env_repo"
  expect_status 0
  expect_out "keep the tag policy 'v*'"
  expect_no_out "delete the tag policy"
  expect_no_call gh "--method POST"
  expect_call gh "deployment-branch-policies/8"
  fake_calls gh
  expect_not_in "$calls" $'\r' "the calls of gh"
}

test_corner_a_branch_policy_named_v_star_is_not_the_tag_policy() {
  gh_knows_environment true $'3 branch v*\n'
  run_script release-environment --repo "$env_repo"
  expect_status 0
  expect_out "add the tag policy 'v*'"
  expect_out "delete the branch policy 'v*' (id 3)"
  expect_call gh "--method POST $env_api/deployment-branch-policies"
  expect_call gh "--method DELETE $env_api/deployment-branch-policies/3"
}

test_sad_a_missing_environment_is_refused() {
  gh_rule "api $env_api --jq .name" 1 -
  run_script release-environment --repo "$env_repo"
  expect_status 1
  expect_err "release-environment: no environment 'release' in $env_repo; the owner creates it (docs/release.md)"
  expect_no_writes
}

test_sad_an_environment_that_cannot_be_read_is_refused() {
  gh_rule "api $env_api --jq .name" 0 'release\n'
  gh_rule "api $env_api --jq {name*" 1 -
  run_script release-environment --repo "$env_repo"
  expect_status 1
  expect_err "release-environment: cannot read the environment 'release'"
  expect_no_writes
}

test_raging_a_failed_read_of_the_policy_setting_stops_before_any_write() {
  gh_rule "api $env_api --jq .name" 0 'release\n'
  gh_rule "api $env_api --jq {name*" 0 '{"name":"release"}\n'
  gh_rule "api $env_api --jq .deployment_branch_policy.custom*" 1 -
  run_script release-environment --repo "$env_repo"
  expect_status 1
  expect_err "release-environment: cannot read the deployment policies of 'release'"
  expect_no_writes
}

test_raging_a_failed_read_of_the_policy_list_stops_before_any_write() {
  gh_rule "api $env_api --jq .name" 0 'release\n'
  gh_rule "api $env_api --jq {name*" 0 '{"name":"release"}\n'
  gh_rule "api $env_api --jq .deployment_branch_policy.custom*" 0 'true\n'
  gh_rule "api --paginate $env_api/deployment-branch-policies --jq*" 1 -
  run_script release-environment --repo "$env_repo"
  expect_status 1
  expect_err "release-environment: cannot read the deployment policies of 'release'"
  expect_no_writes
}

test_raging_a_failed_second_read_of_the_policies_adds_and_deletes_nothing() {
  # The read after the PUT fails (the first one worked): a failed read must not pass for
  # "no policy", or v* would be added twice and another policy left in place.
  gh_rule "api $env_api --jq .name" 0 'release\n'
  gh_rule "api $env_api --jq {name*" 0 '{"name":"release"}\n'
  gh_rule "api $env_api --jq .deployment_branch_policy.custom*" 0 'true\n'
  gh_rule "api $env_api --jq (.protection_rules*" 0 "$put_body\\n"
  gh_rule "api --paginate $env_api/deployment-branch-policies --jq*" 1@2 $'8 branch main\n'
  gh_rule "api --method PUT $env_api --input -" 0 -
  run_script release-environment --repo "$env_repo"
  expect_status 1
  expect_err "release-environment: cannot read the deployment policies of 'release'"
  expect_no_call gh "--method POST"
  expect_no_call gh "--method DELETE"
}

test_raging_a_repository_that_is_not_owner_slash_name_is_refused() {
  local value
  # shellcheck disable=SC2016 # '$(id)/x' is hostile text that must reach the script as it is
  for value in "not-a-repo" "a/b;c" 'a/b c' "a/b/c" '$(id)/x'; do
    run_script release-environment --dry-run --repo "$value"
    expect_status 1
    expect_err "is not owner/name"
  done
  expect_no_calls gh
}

test_happy_the_repo_flag_names_the_repository_gh_is_asked_about() {
  gh_knows_environment false "" some-owner/some-repo
  run_script release-environment --dry-run --repo some-owner/some-repo
  expect_status 0
  expect_out "repository some-owner/some-repo, environment release"
  expect_call gh "repos/some-owner/some-repo/environments/release"
  expect_no_call gh "InfiniteRoomLabs"
}

test_happy_without_repo_a_dry_run_reads_the_default_repository() {
  gh_knows_environment false "" InfiniteRoomLabs/yawta
  run_script release-environment --dry-run
  expect_status 0
  expect_out "repository InfiniteRoomLabs/yawta, environment release"
  expect_call gh "api repos/InfiniteRoomLabs/yawta/environments/release --jq .name"
  expect_no_writes
}

test_raging_a_failed_read_of_the_settings_body_stops_before_any_write() {
  gh_rule "api $env_api --jq (.protection_rules*" 1 -
  gh_knows_environment true $'8 branch main\n'
  run_script release-environment --repo "$env_repo"
  expect_status 1
  expect_err "fake gh: failing on purpose"
  expect_no_writes
  expect_no_out "PUT "
}

test_raging_a_failed_put_of_the_settings_adds_and_deletes_nothing() {
  gh_rule "api --method PUT $env_api --input -" 1 -
  gh_knows_environment true $'8 branch main\n'
  run_script release-environment --repo "$env_repo"
  expect_status 1
  expect_err "fake gh: failing on purpose"
  expect_call gh "api --method PUT $env_api"
  expect_no_call gh "--method POST"
  expect_no_call gh "--method DELETE"
}

test_raging_a_failed_add_of_the_policy_deletes_nothing() {
  gh_rule "api --method POST $env_api/deployment-branch-policies*" 1 -
  gh_knows_environment true $'8 branch main\n'
  run_script release-environment --repo "$env_repo"
  expect_status 1
  expect_err "fake gh: failing on purpose"
  expect_call gh "api --method POST $env_api/deployment-branch-policies"
  expect_no_call gh "--method DELETE"
}

test_raging_a_failed_delete_of_a_policy_stops_before_the_final_state() {
  gh_rule "api --method DELETE $env_api/deployment-branch-policies/*" 1 -
  gh_knows_environment true $'8 branch main\n'
  run_script release-environment --repo "$env_repo"
  expect_status 1
  expect_err "fake gh: failing on purpose"
  expect_call gh "api --method DELETE $env_api/deployment-branch-policies/8"
  expect_eq "$(grep -c '^now:' <<<"$out")" 1 "the state is shown once, before the changes"
}
