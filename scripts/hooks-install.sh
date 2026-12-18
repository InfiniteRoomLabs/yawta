#!/usr/bin/env -S usage bash
# Points this clone's git at the hooks under scripts/hooks (core.hooksPath in the
# repository's own configuration), so that every commit and push here runs the redaction
# check (scripts/hooks/redact-hook). Once per clone; its worktrees share the setting. It
# sets that one value and nothing else, and `--check` sets nothing.
#
# The hooks are a second line, not the only one: `--no-verify` skips them, a clone where
# this never ran has none, and they let everything through where no term list is
# configured. What they do not see at all: a pull request's title and text, a release's
# notes, and anything else that reaches GitHub without a commit.
#
# The hooks are files of the checked-out tree (and what they start, `mise run redact`, is
# too), so they change with the branch: a commit, a merge, or a push made on a branch runs
# that branch's hook code, as `mise run check` runs that branch's scripts. Never commit or
# push from a checkout of somebody else's branch that you have not read; look at an outside
# pull request in its diff, or in a clone where this was not run. (Copies under .git/hooks
# would not change that: the check they start is the tree's.)
#USAGE flag "--check" help="Change nothing: say whether this clone's git runs the hooks, and fail when it does not"

set -euo pipefail

fail() {
  echo "hooks: $*" >&2
  exit 1
}

check="${usage_check:-false}"
root=$(git rev-parse --show-toplevel 2>/dev/null) || fail "this is not inside a git repository"
cd "$root"

want=scripts/hooks
# git starts a hook only when the file is there and may be executed. A file added on
# Windows is committed without the executable bit unless `git update-index --chmod=+x`
# set it, and git on Linux then passes the hook by with one line of advice.
for name in pre-commit pre-merge-commit commit-msg pre-push redact-hook; do
  [ -f "$want/$name" ] || fail "$want/$name is missing"
  entry=$(git ls-files -s -- "$want/$name") || fail "cannot read git's entry for $want/$name"
  case "$entry" in
  100755\ *) ;;
  *) fail "$want/$name is not marked executable in git (git update-index --chmod=+x $want/$name)" ;;
  esac
done

have=$(git config --local --get core.hooksPath || true)
if [ "$check" = true ]; then
  if [ "$have" = "$want" ]; then
    echo "hooks: installed (core.hooksPath is $want)"
    exit 0
  fi
  echo "hooks: not installed (core.hooksPath is ${have:-not set}); \`mise run hooks\` installs them" >&2
  exit 1
fi

if [ "$have" != "$want" ]; then
  [ -z "$have" ] || echo "hooks: core.hooksPath was $have"
  git config --local core.hooksPath "$want" || fail "cannot set core.hooksPath"
fi
echo "hooks: installed; git runs $want at every commit and push in this clone"
echo "hooks: they are files of the branch that is checked out: never commit or push from somebody else's branch you have not read"

# What a clone's owner will want to know now, none of it a failure.
if [ -n "${REDACTION_TERMS_RESOLVER:-}" ] && [ -f "$REDACTION_TERMS_RESOLVER" ]; then
  echo "hooks: a term list is configured, so the hooks check against it"
else
  echo "hooks: no term list is configured here (REDACTION_TERMS_RESOLVER, see CLAUDE.md): the hooks run and let everything through"
fi
if [ -z "$(git config --local --get user.email || true)" ]; then
  echo "hooks: note: this clone has no user.email of its own, so a commit made here carries the machine's global name and address"
fi
git_dir=$(git rev-parse --git-common-dir)
for old in "$git_dir"/hooks/*; do
  [ -f "$old" ] || continue
  case "$old" in
  *.sample) ;;
  *) echo "hooks: note: ${old##*/} in the repository's own hooks directory no longer runs" ;;
  esac
done
