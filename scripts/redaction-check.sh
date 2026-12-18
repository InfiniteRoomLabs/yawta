#!/usr/bin/env -S usage bash
# Greps what you are about to commit or push against the agent-ops redaction term
# list (vault item names, internal hostnames, personal identifiers, ...).
#
#   (no flag)               the staged files and their names: what the next commit adds
#   --commits <range>       every commit of a range (main..my-branch): each message, every
#                           file version the range brings, and the file names. It sees what
#                           one commit added and a later one took out again, which a diff of
#                           the range's two ends does not. --range is the older name
#   --message-file <file>   one text file: the message a commit-msg hook is given
#   --pre-push <remote> --pushed-refs <file>
#                           what a push would publish: the commits the remote does not have
#                           yet, from the lines git gives a pre-push hook
#
# The git hooks under scripts/hooks run it at every commit and push once `mise run hooks`
# has pointed the clone at them. A finding says where and gives the term's number, never
# the term.
#
# Where a term list is configured it also refuses a commit whose author or committer address
# does not end in @users.noreply.github.com (a committer of noreply@github.com, GitHub's own
# merges, is accepted in a commit already made): an address is no term of the list, and a real
# one in a commit's own lines is published with the commit. It names the commit and never
# prints the address. In a push it reads only the commits the remote does not have yet.
#
# Optional for outside contributors: it needs `usage` on PATH (this script's interpreter,
# so `mise install` first), and when no resolver is configured it exits 0 with a notice
# instead of failing.
#
# Point REDACTION_TERMS_RESOLVER at the resolver script (for Infinite Room
# Labs operators: agent-ops/scripts/resolve-redaction-terms.py). Set it in a
# gitignored mise.local.toml [env] block -- never hardcode a path here, this
# file is public.
#USAGE flag "--commits <range>" help="Scan every commit of a range (base..head) instead of the staged files: the messages, every file version the range brings, and the file names, e.g. main..phase-1/foo"
#USAGE flag "--range <range>" help="The older name of --commits"
#USAGE flag "--message-file <file>" help="Scan one text file instead of the staged files: the commit message a commit-msg hook is given"
#USAGE flag "--pre-push <remote>" help="Scan what a push to this remote would publish; needs --pushed-refs"
#USAGE flag "--pushed-refs <file>" help="With --pre-push: a file holding the lines git gives a pre-push hook on its standard input"

set -euo pipefail
# The term list never reaches a trace: an inherited xtrace (SHELLOPTS=xtrace in the environment,
# or `bash -x`) would print every term, in the variable and in each grep.
set +x

fail() {
  echo "redaction-check: $*" >&2
  exit 2
}

[ -z "${usage_commits:-}" ] || [ -z "${usage_range:-}" ] || fail "--range is the older name of --commits; give one of them"
range="${usage_commits:-${usage_range:-}}"
message_file="${usage_message_file:-}"
remote="${usage_pre_push:-}"
pushed_refs="${usage_pushed_refs:-}"

given=0
for value in "$range" "$message_file" "$remote"; do
  [ -z "$value" ] || given=$((given + 1))
done
[ "$given" -le 1 ] || fail "give one of --commits, --message-file, and --pre-push"
if [ -n "$remote" ] && [ -z "$pushed_refs" ]; then fail "--pre-push needs --pushed-refs <file>"; fi
if [ -z "$remote" ] && [ -n "$pushed_refs" ]; then fail "--pushed-refs goes with --pre-push"; fi

# Validate what was named before scanning anything, and before the resolver is looked
# for: an unresolvable range (a typo, a shallow CI checkout) or a file that is not there
# must never read as "nothing to scan" and a green result.
if [ -n "$range" ] && ! git rev-list --count --end-of-options "$range" >/dev/null 2>&1; then
  fail "unusable range: $range"
fi
if [ -n "$message_file" ] && { [ ! -f "$message_file" ] || [ ! -r "$message_file" ]; }; then
  fail "cannot read the message file $message_file; not clean"
fi
if [ -n "$remote" ] && { [ ! -f "$pushed_refs" ] || [ ! -r "$pushed_refs" ]; }; then
  fail "cannot read the pushed refs file $pushed_refs; not clean"
fi

resolver="${REDACTION_TERMS_RESOLVER:-}"

# Unset is an outside contributor's clone: a notice, and a pass. Set is an operator's clone,
# where a list that cannot be had is never a pass: a moved resolver, one that fails, or one
# that prints no term would otherwise let every commit and push through with one line.
if [ -z "$resolver" ]; then
  echo "redaction-check: term list not configured (optional for outside contributors)"
  exit 0
fi
if [ ! -f "$resolver" ] || [ ! -r "$resolver" ]; then
  fail "REDACTION_TERMS_RESOLVER is set but names no readable file; not clean"
fi

terms_raw=$(cd "$(dirname "$resolver")" && uv run "$(basename "$resolver")") ||
  fail "the term resolver failed (its own message is above); not clean"

# A resolver on Windows (Python) ends its lines with CR LF; mapfile -t keeps the CR, and a
# term that ends in one never matches (every term but the last, unless a "==>" part cut it).
terms_raw=${terms_raw//$'\r'/}
mapfile -t terms <<<"$terms_raw"
# A blank line is no term; a line whose search part (before "==>") is empty is a broken one.
n_terms=0
for term in "${terms[@]}"; do
  [ -n "$term" ] || continue
  [ -n "${term%%==>*}" ] || fail "the term list has a line with an empty search part; not clean"
  n_terms=$((n_terms + 1))
done
[ "$n_terms" -gt 0 ] || fail "the term resolver printed no term; not clean"
# An optional positive control (mise.local.toml): fewer terms than expected is a list cut short.
if [ -n "${REDACTION_TERMS_MIN:-}" ]; then
  [[ "$REDACTION_TERMS_MIN" =~ ^[0-9]+$ ]] || fail "REDACTION_TERMS_MIN is not a number; not clean"
  [ "$n_terms" -ge "$REDACTION_TERMS_MIN" ] || fail "the term resolver printed $n_terms terms, fewer than REDACTION_TERMS_MIN; not clean"
fi

# A clone with a term list whose git does not run the hooks: the check then runs only when
# somebody remembers it.
hooks_dir="$(git rev-parse --path-format=absolute --git-common-dir 2>/dev/null || echo .git)/hooks"
if [ "$(git config --get core.hooksPath 2>/dev/null || true)" != "$hooks_dir" ] || [ ! -x "$hooks_dir/redact-hook" ]; then
  echo "redaction-check: note: git does not run the hooks of scripts/hooks in this clone; \`mise run hooks\` makes every commit and push run this check" >&2
fi

# Everything is written to files and grep reads those: grep's status 1 is "no hit",
# anything else (grep failed, or a file could not be written) is an error, never "clean".
# (A pipe into `grep -q` could end the writer with SIGPIPE under pipefail, and a hit would
# read as no hit; a here-string larger than the pipe buffer goes through a temporary file
# whose failed write reads as status 1.)
work=$(mktemp -d) || fail "cannot make a temporary file; not clean"
trap 'rm -rf "$work"' EXIT

# Short terms (< 8 chars) are ordinary-English-word collision risks; require
# word boundaries for those. Longer terms are specific enough that a
# fixed-string substring match is fine and catches more (a leak embedded
# mid-identifier).
short_term_threshold=8

# --- what is scanned -------------------------------------------------------------------
# A list of items: a kind (blob, message, tag, text), an id (an object id or a file), and
# the label a finding names. File and directory names are collected in one text item.
kinds=()
ids=()
labels=()
n_files=0
n_messages=0
identity_failed=0
: >"$work/names"

add_item() { # <kind> <id> <label>
  kinds+=("$1")
  ids+=("$2")
  labels+=("$3")
}

# The staged files, by the blob the index holds for each (so a partial commit and
# `git commit -a` are read as git will commit them). The list is NUL-separated: git quotes
# a name with a byte outside ASCII in its line-separated lists, and a quoted name names
# no file.
collect_staged() {
  local meta path mode sha
  git diff --cached --raw -z --no-abbrev --no-renames --diff-filter=d >"$work/list" ||
    fail "cannot list the staged files; not clean"
  while IFS= read -r -d '' meta; do
    IFS= read -r -d '' path || fail "cannot read the list of the staged files; not clean"
    # meta is ":<old mode> <new mode> <old id> <new id> <status>"
    read -r _ mode _ sha _ <<<"$meta"
    printf '%s\n' "$path" >>"$work/names"
    if [ "$mode" = 160000 ]; then continue; fi # a submodule's commit: no content of this repository
    add_item blob "$sha" "$path"
    n_files=$((n_files + 1))
  done <"$work/list"
}

# collect_commits <git rev-list arguments...>: the message of each of those commits, every
# blob they bring that the excluded side does not have, and every file and directory name.
collect_commits() {
  local sha type rest
  git rev-list "$@" >"$work/list" || fail "cannot list the commits; not clean"
  identity_of_commits "$@"
  while IFS= read -r sha; do
    add_item message "$sha" "the message of commit ${sha:0:10}"
    n_messages=$((n_messages + 1))
  done <"$work/list"
  git rev-list --objects "$@" | git cat-file --batch-check='%(objecttype) %(objectname) %(rest)' >"$work/list" ||
    fail "cannot list the files of the commits; not clean"
  while read -r type sha rest; do
    case "$type" in
    blob)
      add_item blob "$sha" "$rest"
      n_files=$((n_files + 1))
      ;;
    tree | commit | tag) ;;
    *) fail "an object of the commits cannot be read ($type $sha); not clean" ;;
    esac
    [ -z "$rest" ] || printf '%s\n' "$rest" >>"$work/names"
  done <"$work/list"
  # rev-list names each object once, under the first path it meets, and never an object the
  # excluded side already has: a rename, a new empty file, a moved directory, or a second file
  # with the same bytes brings a name and no new object. So every path each commit adds or
  # changes is read from its diff too (-t: directories as well; -m: a merge against each
  # parent; --no-renames: a rename is an added path).
  git log --format= --name-only -z --no-renames --diff-filter=d -t -m "$@" >"$work/paths" ||
    fail "cannot list the file names of the commits; not clean"
  tr '\0' '\n' <"$work/paths" >>"$work/names" || fail "cannot read the file names of the commits; not clean"
}

# The identity guard (a term list is configured when this runs). A commit's author and
# committer addresses must end in @users.noreply.github.com; GitHub's own merge commits have
# noreply@github.com as committer. A finding names the commit and never prints the address.
noreply_suffix=@users.noreply.github.com
identity_refused() { # <what the commit is called>
  echo "redaction-check: identity: the author or committer address of $1 does not end in $noreply_suffix; set a no-reply address as this clone's user.email (git config --local user.email <id>+<login>$noreply_suffix)" >&2
  identity_failed=1
}

# identity_of_commits <git rev-list arguments...>: every commit of the arguments.
identity_of_commits() {
  local sha author committer ok
  git log --format='%H|%ae|%ce' "$@" >"$work/identities" || fail "cannot read the identities of the commits; not clean"
  while IFS='|' read -r sha author committer; do
    author=${author%$'\r'}
    committer=${committer%$'\r'}
    ok=1
    case "$author" in *"$noreply_suffix") ;; *) ok=0 ;; esac
    case "$committer" in *"$noreply_suffix" | noreply@github.com) ;; *) ok=0 ;; esac
    [ "$ok" = 1 ] || identity_refused "commit ${sha:0:10}"
  done <"$work/identities"
}

# identity_of_next_commit: the commit being made takes its identity from the environment and the
# configuration, as git var reads them. When git cannot name one, the commit itself fails.
identity_of_next_commit() {
  local author committer
  author=$(git var GIT_AUTHOR_IDENT 2>/dev/null) || return 0
  committer=$(git var GIT_COMMITTER_IDENT 2>/dev/null) || return 0
  author=${author#*<}
  author=${author%%>*}
  committer=${committer#*<}
  committer=${committer%%>*}
  case "$author" in *"$noreply_suffix") ;; *) author="" ;; esac
  case "$committer" in *"$noreply_suffix") ;; *) committer="" ;; esac
  [ -n "$author" ] && [ -n "$committer" ] || identity_refused "the commit being made"
}

# The lines git gives a pre-push hook: <local ref> <local id> <remote ref> <remote id>.
# What a ref publishes is every commit it reaches that no branch of that remote, as this
# clone last saw it, and not the remote's present commit, reaches already.
collect_pushed() {
  local local_ref local_sha remote_ref remote_sha type args zero='^0+$'
  : >"$work/refs"
  while read -r local_ref local_sha remote_ref remote_sha <&3 || [ -n "${local_ref:-}" ]; do
    remote_sha=${remote_sha%$'\r'}
    # A blank line, or a ref the push deletes: nothing is published.
    if [ -z "$local_sha" ] || [[ "$local_sha" =~ $zero ]]; then continue; fi
    # The name the remote will show (a branch or tag name is published too), and the local one.
    printf '%s\n%s\n' "$remote_ref" "$local_ref" >>"$work/refs"
    type=$(git cat-file -t "$local_sha" 2>/dev/null) || fail "cannot read what $local_ref points at; not clean"
    if [ "$type" = tag ]; then add_item tag "$local_sha" "the message of the tag $local_ref"; fi
    args=("$local_sha" --not "--remotes=$remote")
    if [ -n "$remote_sha" ] && ! [[ "$remote_sha" =~ $zero ]] && git cat-file -e "${remote_sha}^{commit}" 2>/dev/null; then
      args+=("$remote_sha")
    fi
    collect_commits "${args[@]}"
  done 3<"$pushed_refs"
}

# emit <kind> <id>: the item's text on standard output. A failure is an error, never
# "nothing to scan". A commit's and a tag's own lines (author, committer, tagger) are left
# out: the names in them are the committer's choice and not this check's subject.
emit() {
  case "$1" in
  blob) git cat-file blob "$2" ;;
  message) git log -1 --no-show-signature --format=%B "$2" ;;
  tag) git cat-file tag "$2" | sed '1,/^$/d' ;;
  text) cat -- "$2" ;;
  *) return 2 ;;
  esac
}

if [ -n "$range" ]; then
  what="the commits of $range"
  collect_commits --end-of-options "$range"
  summary="commits: $n_messages, file versions: $n_files"
elif [ -n "$message_file" ]; then
  what="the commit message"
  add_item text "$message_file" "the commit message"
  summary="the commit message"
elif [ -n "$remote" ]; then
  what="the push"
  collect_pushed
  summary="commits to publish: $n_messages, file versions: $n_files"
else
  what="the staged files"
  collect_staged
  identity_of_next_commit
  summary="staged files: $n_files"
fi
if [ -s "$work/names" ]; then add_item text "$work/names" "a file or directory name"; fi
if [ -s "$work/refs" ]; then add_item text "$work/refs" "a branch or tag name the push publishes"; fi

# --- the scan --------------------------------------------------------------------------
# First everything in one file, a line end after each part, so a clean run costs one grep
# per term however many files there are (a grep per term and file took most of a second
# per file on Windows). Only when a term is in there is each item read on its own, to say
# where.

# has_term <term number> <file> <what the file is, for the error>: status 0 when the file
# holds the term, 1 when it does not. Any other status of grep stops the run.
has_term() {
  local term="${terms[$1]}" search escaped rc=0
  search="${term%%==>*}"
  [ -n "$search" ] || return 1
  # -a: a file with bytes that are not text (an image, a font, a keystore) is read like any
  # other; without it grep may pass over lines it takes for binary.
  if [ "${#search}" -lt "$short_term_threshold" ]; then
    escaped=$(printf '%s' "$search" | sed 's/[][\.^$*+?(){}|\\]/\\&/g')
    grep -aqiE "\\b${escaped}\\b" "$2" || rc=$?
  else
    grep -aqiF -- "$search" "$2" || rc=$?
  fi
  case "$rc" in
  0 | 1) return "$rc" ;;
  *) fail "grep failed (status $rc) on $3; not clean" ;;
  esac
}

: >"$work/all"
: >"$work/blobs"
: >"$work/commits"
for i in "${!kinds[@]}"; do
  case "${kinds[$i]}" in
  blob) printf '%s\n' "${ids[$i]}" >>"$work/blobs" ;;
  message) printf '%s\n' "${ids[$i]}" >>"$work/commits" ;;
  *)
    emit "${kinds[$i]}" "${ids[$i]}" >>"$work/all" || fail "cannot read ${labels[$i]}; not clean"
    printf '\n' >>"$work/all"
    ;;
  esac
done
# With nothing on its standard input `git log --stdin` would show HEAD, and `git cat-file`
# would print nothing: both run only when there is something to read.
if [ -s "$work/commits" ]; then
  git log --no-walk=unsorted --no-show-signature --format=%B --stdin <"$work/commits" >>"$work/all" ||
    fail "cannot read the commit messages; not clean"
fi
if [ -s "$work/blobs" ]; then
  # Each file's bytes after a line that holds only "--", instead of git's line with the
  # object's id and size.
  git cat-file --batch='--' <"$work/blobs" >>"$work/all" || fail "cannot read the files; not clean"
fi

hits=()
for i in "${!terms[@]}"; do
  if has_term "$i" "$work/all" "$what"; then hits+=("$i"); fi
done

if [ "${#hits[@]}" -eq 0 ]; then
  if [ "$identity_failed" -ne 0 ]; then
    echo "redaction-check: not clean: the identity of a commit is refused (above)" >&2
    exit 1
  fi
  echo "redaction-check: clean ($summary)"
  exit 0
fi

located=()
for j in "${!kinds[@]}"; do
  emit "${kinds[$j]}" "${ids[$j]}" >"$work/one" || fail "cannot read ${labels[$j]}; not clean"
  for i in "${hits[@]}"; do
    if has_term "$i" "$work/one" "${labels[$j]}"; then
      echo "redaction-check: possible leak in ${labels[$j]} (term #$i)" >&2
      located[i]=1
    fi
  done
done
# A term that the whole held and no single item did would be a defect of this script; it
# is still reported, and the run still fails.
for i in "${hits[@]}"; do
  [ -n "${located[$i]:-}" ] || echo "redaction-check: possible leak in $what (term #$i)" >&2
done
exit 1
