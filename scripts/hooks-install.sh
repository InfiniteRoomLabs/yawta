#!/usr/bin/env -S usage bash
# Installs the git hooks of scripts/hooks into this clone: copies of the five files as they are
# in the committed HEAD, written into the git directory's own hooks directory (shared by every
# worktree), so that every commit and push here runs the redaction check
# (scripts/hooks/redact-hook). Once per clone, and again after scripts/hooks changes (`--check`
# says when). It writes those five files, points core.hooksPath at them, and `--check` changes nothing.
#
# Copies, not core.hooksPath=scripts/hooks: with the setting, git looks every hook up by name in
# the checked-out tree, so a branch that adds scripts/hooks/post-checkout (or reference-transaction,
# post-merge, ...) runs it on `git switch`, `gh pr checkout`, or `git fetch`, before anyone has
# read it. The copies are the reviewed HEAD's, and a branch cannot add a hook name to them.
#
# The hooks are a second line, not the only one: `--no-verify` skips them, a clone where this
# never ran has none, and they let everything through where no term list is configured. What
# the check does not read at all: the names in author and committer lines (their addresses are
# guarded where a term list is configured), a pull request's title and text and GitHub's merge
# commit message, release text edited on GitHub, issue comments, and text inside compressed,
# image, or encoded content. What still runs a checked-out branch's code: a commit and a push
# start `mise run redact`, so the branch's scripts/redaction-check.sh and mise.toml; any `mise`
# command; the IDE's Gradle sync. So never check out an outside branch in a working clone; read
# an outside pull request in its diff.
#USAGE flag "--check" help="Change nothing: say whether this clone's git runs HEAD's hooks, and fail when it does not"

set -euo pipefail

fail() {
  echo "hooks: $*" >&2
  exit 1
}

check="${usage_check:-false}"
root=$(git rev-parse --show-toplevel 2>/dev/null) || fail "this is not inside a git repository"
cd "$root"

src=scripts/hooks
names=(pre-commit pre-merge-commit commit-msg pre-push redact-hook)
# The git directory's own hooks directory, absolute (shared by every worktree). It is also written
# as this clone's core.hooksPath: with no local value, a core.hooksPath of the machine (the global
# or system configuration) would win, and git would never run the copies.
git_dir=$(git rev-parse --path-format=absolute --git-common-dir) || fail "cannot find the git directory"
dest="$git_dir/hooks"

# The identity guard of the redaction check (where a term list is configured) refuses a commit
# whose author or committer address does not end in @users.noreply.github.com. Say when this
# clone's own user.email is not one, so a commit made here would be refused; never print it.
report_identity() {
  case "$(git config --local --get user.email || true)" in
  *@users.noreply.github.com) ;;
  *) echo "hooks: note: this clone has no user.email of its own that ends in @users.noreply.github.com; where a term list is configured the redaction check refuses a commit made with another address (git config --local user.email <id>+<login>@users.noreply.github.com)" ;;
  esac
}

# The copies are HEAD's files, so a change to scripts/hooks that is not committed is refused.
[ -z "$(git status --porcelain -- "$src")" ] || fail "$src has changes that are not committed; the hooks are installed from HEAD"
# git starts a hook only when the file may be executed, and the copies take their mode from git:
# a file added on Windows is committed without the executable bit unless
# `git update-index --chmod=+x` set it.
for name in "${names[@]}"; do
  entry=$(git ls-tree HEAD -- "$src/$name") || fail "cannot read HEAD's entry for $src/$name"
  [ -n "$entry" ] || fail "$src/$name is missing in HEAD"
  case "$entry" in
  100755\ *) ;;
  *) fail "$src/$name is not marked executable in git (git update-index --chmod=+x $src/$name)" ;;
  esac
done

have=$(git config --local --get core.hooksPath || true)
if [ "$check" = true ]; then
  stale=""
  for name in "${names[@]}"; do
    if [ ! -x "$dest/$name" ] || ! git show "HEAD:$src/$name" | cmp -s - "$dest/$name"; then stale="$stale $name"; fi
  done
  if [ "$have" = "$dest" ] && [ -z "$stale" ]; then
    echo "hooks: installed (HEAD's $src, copied into the git directory)"
    report_identity
    exit 0
  fi
  [ "$have" = "$dest" ] || echo "hooks: core.hooksPath is ${have:-not set}, so git does not run the copies" >&2
  [ -z "$stale" ] || echo "hooks: missing or not HEAD's:$stale" >&2
  echo "hooks: not installed; \`mise run hooks\` installs them" >&2
  report_identity >&2
  exit 1
fi

mkdir -p "$dest" || fail "cannot make $dest"
for name in "${names[@]}"; do
  if [ -f "$dest/$name" ] && ! git show "HEAD:$src/$name" | cmp -s - "$dest/$name" &&
    ! grep -q 'redact-hook' "$dest/$name"; then
    mv "$dest/$name" "$dest/$name.before-hooks-install" || fail "cannot keep the old $name"
    echo "hooks: note: the old $name of the git directory is kept as $name.before-hooks-install and no longer runs"
  fi
  git show "HEAD:$src/$name" >"$dest/$name.tmp" || fail "cannot write $dest/$name"
  chmod 755 "$dest/$name.tmp" || fail "cannot make $dest/$name executable"
  mv -f "$dest/$name.tmp" "$dest/$name" || fail "cannot write $dest/$name"
done
if [ "$have" != "$dest" ]; then
  git config --local core.hooksPath "$dest" || fail "cannot set core.hooksPath"
  [ -z "$have" ] || echo "hooks: core.hooksPath was $have; it now names the git directory's hooks, so git runs the copies"
fi
echo "hooks: installed; git runs HEAD's $src (copied into the git directory) at every commit and push in this clone"
echo "hooks: run it again after $src changes; \`mise run hooks -- --check\` says when"
echo "hooks: what they start is the checked-out tree's: never commit or push from somebody else's branch you have not read"

# What a clone's owner will want to know now, none of it a failure.
if [ -n "${REDACTION_TERMS_RESOLVER:-}" ] && [ -f "$REDACTION_TERMS_RESOLVER" ]; then
  echo "hooks: a term list is configured, so the hooks check against it"
else
  echo "hooks: no term list is configured here (REDACTION_TERMS_RESOLVER, see CLAUDE.md): the hooks run and let everything through"
fi
report_identity
