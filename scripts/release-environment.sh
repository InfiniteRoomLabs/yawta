#!/usr/bin/env -S usage bash
# Restricts the `release` environment, which holds the signing secrets, to
# deployments from tags matching v* (spec sections 12.2 and 12.5): it turns on
# custom deployment policies, adds the tag policy `v*`, and deletes every other
# policy, through `gh api`. Protection rules the environment already has (a
# wait timer, required reviewers) are read first and sent back unchanged. A
# second run changes nothing.
#
# The owner creates the environment and its secrets; this script never reads
# or writes a secret. Needs a gh login with admin rights on the repository;
# --dry-run reads the current state, prints what would change, and changes
# nothing.
#USAGE flag "--dry-run" help="Print the current state and what would change; change nothing"
#USAGE flag "--repo <repo>" default="InfiniteRoomLabs/yawta" help="The repository, owner/name"

set -euo pipefail

repo="${usage_repo:-InfiniteRoomLabs/yawta}"
dry_run="${usage_dry_run:-false}"
environment=release
policy_name='v*'
policy_type=tag

fail() {
  echo "release-environment: $*" >&2
  exit 1
}

[[ "$repo" =~ ^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$ ]] || fail "'$repo' is not owner/name"
api="repos/$repo/environments/$environment"

# The environment's settings as a PUT body: the custom deployment policies
# switched on, and whatever wait timer and required reviewers it has now.
# shellcheck disable=SC2016 # $rules is a jq variable; gh evaluates this expression, not the shell
body_jq='(.protection_rules // []) as $rules
  | {deployment_branch_policy: {protected_branches: false, custom_branch_policies: true}}
  + ([$rules[] | select(.type == "wait_timer") | {wait_timer}] | first // {})
  + ([$rules[] | select(.type == "required_reviewers")
      | {prevent_self_review, reviewers: [.reviewers[] | {type, id: .reviewer.id}]}] | first // {})'

# "<id> <type> <name>" per deployment policy; none while custom policies are off.
# Returns non-zero when either read fails, and every caller stops then: a failed
# read must never pass for "no policy" (a policy would be added twice and
# another one left in place). It runs in a command substitution, where bash
# does not apply `set -e`, hence the explicit returns.
policies() {
  local custom
  custom=$(gh api "$api" --jq '.deployment_branch_policy.custom_branch_policies // false') || return 1
  if [ "$custom" = true ]; then
    gh api --paginate "$api/deployment-branch-policies" --jq '.branch_policies[] | "\(.id) \(.type) \(.name)"' | tr -d '\r' || return 1
  fi
}

state() {
  local environment_now list
  environment_now=$(gh api "$api" --jq '{name, deployment_branch_policy, protection_rules: [.protection_rules[]? | .type]}') ||
    fail "cannot read the environment '$environment'"
  echo "  environment: $environment_now"
  list=$(policies) || fail "cannot read the deployment policies of '$environment'"
  if [ -z "$list" ]; then
    echo "  deployment policies: none"
  else
    echo "  deployment policies (id type name):"
    while IFS= read -r line; do echo "    $line"; done <<<"$list"
  fi
}

echo "release-environment: repository $repo, environment $environment$([ "$dry_run" = true ] && echo ', dry run: nothing is changed')"
gh api "$api" --jq .name >/dev/null || fail "no environment '$environment' in $repo; the owner creates it (docs/release.md)"
echo "now:"
state

body=$(gh api "$api" --jq "$body_jq")
echo "PUT $api with $body"
[ "$dry_run" = true ] || gh api --method PUT "$api" --input - <<<"$body" >/dev/null

existing=$(policies) || fail "cannot read the deployment policies of '$environment'"
if grep -qxE "[0-9]+ $policy_type v\\*" <<<"$existing"; then
  echo "keep the $policy_type policy '$policy_name'"
else
  echo "add the $policy_type policy '$policy_name'"
  [ "$dry_run" = true ] || gh api --method POST "$api/deployment-branch-policies" \
    -f name="$policy_name" -f type="$policy_type" --jq '"  added: id \(.id), \(.type) \(.name)"'
fi
while read -r id type name; do
  [ -n "$id" ] || continue
  [ "$type $name" != "$policy_type $policy_name" ] || continue
  echo "delete the $type policy '$name' (id $id)"
  [ "$dry_run" = true ] || gh api --method DELETE "$api/deployment-branch-policies/$id"
done <<<"$existing"

if [ "$dry_run" != true ]; then
  echo "now:"
  state
fi
