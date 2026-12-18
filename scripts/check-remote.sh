#!/usr/bin/env -S usage bash
# The full gate on a second machine, with one command: `mise run check:remote`.
#
# It sends exactly the committed HEAD (a git bundle, over ssh; a dirty tree is refused),
# runs `mise run check` there at the lowest priority, brings the output and the exit status
# back, and stops the Gradle daemon it started. The machine and the clone there come from
# two variables of the gitignored mise.local.toml, never from a tracked file:
#   GATE_REMOTE_HOST   what ssh is given (an alias of the ssh configuration, or user@host)
#   GATE_REMOTE_DIR    the clone on that machine (relative to its login directory, or absolute)
# Neither value is printed here: the run says "the second machine".
#
# It runs nothing there but the gate and what the gate needs; it holds no secret, needs no
# GitHub login there, and is not a GitHub runner. The part that runs there is
# scripts/lib/remote-gate.sh, sent as the script of `bash -s` (the login shell there may be
# another shell). The log of the run is build/gate/remote.log (--log names another).
#
# Exit status: 0 the gate passed there, on exactly this commit; 1 the gate ran there and
# failed; 2 not run (the setting is missing or malformed, the tree is dirty, or the machine
# there refused: a gate is already running); 3 the machine is out of reach, the connection
# broke, or the run gave no verdict; 4 the commit that arrived there was not this one.
#
# What the verdict is worth: the second machine's own word. A broken or hostile machine can
# print "all OK"; this checks that the run named this commit and printed the gate's own last
# line, and a pull request's `check` in CI is the independent second look. The gate of a
# merge is CI's (CLAUDE.md); this is the one to run before pushing.
#USAGE flag "--log <file>" default="build/gate/remote.log" help="Where the log of the run is written, relative to the repository root"

set -euo pipefail

fail() { # <status> <message>
  echo "check:remote: $2" >&2
  exit "$1"
}

host="${GATE_REMOTE_HOST:-}"
dir="${GATE_REMOTE_DIR:-}"
if [ -z "$host" ] || [ -z "$dir" ]; then
  fail 2 "the second machine is not configured: set GATE_REMOTE_HOST and GATE_REMOTE_DIR in the [env] block of the gitignored mise.local.toml (CLAUDE.md, Gotchas); nothing was sent"
fi
# Both go to ssh and to a shell there: letters, digits, and a few separators only, and a
# value that starts with a dash would be read by ssh as an option.
if ! [[ "$host" =~ ^[A-Za-z0-9_][A-Za-z0-9_.@:-]*$ ]]; then
  fail 2 "GATE_REMOTE_HOST has a character that is not allowed (letters, digits, and _ . @ : - only, not starting with a dash)"
fi
if ! [[ "$dir" =~ ^[A-Za-z0-9_/][A-Za-z0-9_./-]*$ ]]; then
  fail 2 "GATE_REMOTE_DIR has a character that is not allowed (letters, digits, and _ . / - only)"
fi

root=$(git rev-parse --show-toplevel 2>/dev/null) || fail 2 "this is not inside a git repository"
cd "$root"
dirty=$(git status --porcelain)
if [ -n "$dirty" ]; then
  echo "$dirty" >&2
  fail 2 "the working tree is dirty: only the committed HEAD is sent, so what is listed above would not be in the run; commit it or stash it (nothing was sent)"
fi
head=$(git rev-parse --verify 'HEAD^{commit}') || fail 2 "HEAD is not a commit"

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
git bundle create "$work/head.bundle" HEAD >/dev/null 2>&1 || fail 2 "cannot make a git bundle of HEAD"
base64 <"$work/head.bundle" | tr -d '\r\n' >"$work/payload"
bytes=$(wc -c <"$work/payload" | tr -d ' ')

log="${usage_log:-build/gate/remote.log}"
mkdir -p "$(dirname "$log")"
{
  printf 'gate_dir=%q\ngate_head=%q\ngate_payload_bytes=%q\n' "$dir" "$head" "$bytes"
  cat scripts/lib/remote-gate.sh
  printf 'remote_gate_main\n'
  cat "$work/payload"
} >"$work/stream"

echo "check:remote: sending commit $head (${bytes} bytes of bundle) to the second machine; the full gate runs there at low priority"
echo "check:remote: the log is $log"
# Not -t: no terminal, so nothing there waits for a prompt. BatchMode: no password prompt
# either. The keepalive ends a run on a dead connection instead of hanging.
set +e
ssh -T -o BatchMode=yes -o ConnectTimeout=15 -o ServerAliveInterval=30 -o ServerAliveCountMax=6 \
  "$host" bash -s <"$work/stream" 2>&1 | tee "$log"
# ssh is the first command of the pipeline; tee's status is not the run's.
status=${PIPESTATUS[0]}
set -e

verdict=$(grep -E '^remote-gate: commit [0-9a-f]{40} status [0-9]+$' "$log" | tail -n 1 || true)
if [ "$status" -eq 255 ]; then
  fail 3 "the second machine is out of reach, or the connection broke (ssh's own message is above); no verdict"
fi
if [ -z "$verdict" ]; then
  case "$status" in
  2) fail 2 "the second machine refused the run (its reason is above)" ;;
  4) fail 4 "the commit could not be put in place there as the one that was sent (see above)" ;;
  esac
  fail 3 "the run ended (ssh status $status) without the verdict line; the log may be cut: $log"
fi
verdict_commit=$(printf '%s\n' "$verdict" | cut -d' ' -f3)
verdict_status=${verdict##* }
if [ "$verdict_commit" != "$head" ]; then
  fail 4 "the second machine ran commit $verdict_commit, not $head"
fi
if [ "$verdict_status" -ne 0 ]; then
  echo "check:remote: the gate FAILED on the second machine (exit status $verdict_status) for commit $head; the log is $log" >&2
  exit 1
fi
# A passing gate ends with its own last line; a verdict of 0 without it is not believed.
if [ "$status" -ne 0 ] || [ "$(grep -c '^check\.sh: all OK$' "$log")" -lt 1 ]; then
  fail 3 "the machine reported status 0 but the gate's own last line, 'check.sh: all OK', is not in the log (ssh status $status); not a pass"
fi
echo "check:remote: the full gate passed on the second machine for commit $head"
