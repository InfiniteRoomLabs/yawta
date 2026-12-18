# shellcheck shell=bash
# shellcheck disable=SC2154 # gate_dir, gate_head, and gate_payload_bytes are set by the header check-remote.sh sends before this file
# The part of `mise run check:remote` that runs on the second machine. scripts/check-remote.sh
# sends this file to `bash -s` over ssh (the login shell there may be another shell, so
# nothing else is ever sent as a command), after a header that sets the three variables
# below, followed by the line `remote_gate_main` and then the commit's git bundle as base64
# (exactly gate_payload_bytes bytes). Not a script of its own: no shebang, no mise task.
#
# What it does there, in order, and nothing else:
#   1. refuses when a gate, a Gradle daemon, or an emulator is running there (one heavy thing
#      at a time; it never stops what it did not start);
#   2. unpacks the bundle, checks that the commit that arrived is gate_head, and checks it out
#      detached in the clone gate_dir (a clone whose tree is dirty is refused, not cleaned);
#   3. runs `mise run check` at the lowest CPU priority (nice, and ionice where there is one),
#      as the first and last thing it runs for the gate: the whole gate, no --no-e2e (that flag
#      is refused where CI is set, and a run that carries it is never "all OK");
#   4. stops the Gradle daemon and every Kotlin daemon and emulator process that was not there
#      before, by process id, and removes its temporary files;
#   5. prints `remote-gate: commit <id> status <n>` as its last line (and exits with n).
# The gate holds no secret and needs no GitHub login: nothing is passed to it but this
# environment, and standard input is closed for it.
#
# Variables set by the header: gate_dir (the clone, relative to the login directory or
# absolute), gate_head (the commit id that was sent), gate_payload_bytes.

remote_gate_say() { printf 'remote-gate: %s\n' "$*"; }

# Exit statuses, as check-remote.sh reads them: 2 a refusal before anything ran, 4 the
# transfer or the checkout did not give the commit that was sent, the gate's own status
# otherwise.
remote_gate_refuse() {
  remote_gate_say "$*" >&2
  exit 2
}

# remote_gate_pids <pattern>: the process ids of this user's processes whose command line
# matches, one per line (pgrep never lists itself). Another user's processes are not ours to stop.
remote_gate_pids() {
  pgrep -u "$(id -u)" -f -- "$1" 2>/dev/null || true
}

# Command lines that mean "something heavy is running": a gate, a Gradle daemon or a wrapper
# start, an emulator.
# shellcheck disable=SC2034 # the four gate_pattern_* variables are read by name (${!pattern}) in remote_gate_busy and remote_gate_cleanup
gate_pattern_gate='scripts/check\.sh|mise run check'
gate_pattern_gradle='GradleDaemon|GradleWrapperMain'
gate_pattern_emulator='qemu-system|\.android-sdk/emulator'
gate_pattern_kotlin='KotlinCompileDaemon'

remote_gate_busy() {
  local what pattern pids busy=""
  for what in gate gradle emulator; do
    pattern=gate_pattern_$what
    pids=$(remote_gate_pids "${!pattern}")
    if [ -n "$pids" ]; then busy="$busy $what(${pids//$'\n'/,})"; fi
  done
  if [ -n "$busy" ]; then
    remote_gate_refuse "a gate, a Gradle daemon, or an emulator is already running there:$busy; one heavy thing at a time, and it stops only what it started"
  fi
}

# The scratch directory and the state the cleanup needs.
gate_root=""
gate_tmp=""
gate_job=""
gate_kotlin_before=""
gate_started=0

# remote_gate_stop_new <pattern> [<ids that were there before>]: stops, by process id, each
# process that matches and was not there before; waits a little, then insists.
remote_gate_stop_new() {
  local pid before=" ${2//$'\n'/ } " mine=()
  while IFS= read -r pid; do
    [ -n "$pid" ] || continue
    [[ "$before" == *" $pid "* ]] || mine+=("$pid")
  done < <(remote_gate_pids "$1")
  [ "${#mine[@]}" -gt 0 ] || return 0
  kill -TERM "${mine[@]}" 2>/dev/null || true
  local waited=0
  while [ "$waited" -lt 10 ]; do
    local alive=0
    for pid in "${mine[@]}"; do kill -0 "$pid" 2>/dev/null && alive=1; done
    [ "$alive" -eq 1 ] || return 0
    sleep 1
    waited=$((waited + 1))
  done
  kill -KILL "${mine[@]}" 2>/dev/null || true
}

# The cleanup: the gate's process group (when this shell gets HUP, INT, or TERM; a connection
# that drops is noticed only at this shell's next write, which can be minutes later), the Gradle daemon (through the wrapper, which is how it was started), the
# daemons and the emulator that were not there before, the scratch directory.
remote_gate_cleanup() {
  trap - EXIT HUP INT TERM
  if [ -n "$gate_job" ] && kill -0 "$gate_job" 2>/dev/null; then
    kill -TERM -- "-$gate_job" 2>/dev/null || kill -TERM "$gate_job" 2>/dev/null || true
    sleep 2
    kill -KILL -- "-$gate_job" 2>/dev/null || kill -KILL "$gate_job" 2>/dev/null || true
  fi
  if [ "$gate_started" -eq 1 ]; then
    (cd "$gate_root" 2>/dev/null && mise exec -- ./gradlew --stop >/dev/null 2>&1) || true
    remote_gate_stop_new "$gate_pattern_gradle"
    remote_gate_stop_new "$gate_pattern_kotlin" "$gate_kotlin_before"
    remote_gate_stop_new "$gate_pattern_emulator"
  fi
  if [ -n "$gate_tmp" ]; then rm -rf "$gate_tmp"; fi
}

remote_gate_main() {
  local status=0 got prefix=()
  export PATH="$HOME/.local/bin:$HOME/.local/share/mise/shims:$PATH"
  command -v git >/dev/null 2>&1 || remote_gate_refuse "git is not installed there"
  command -v mise >/dev/null 2>&1 || remote_gate_refuse "mise is not installed there (looked in PATH, ~/.local/bin, and mise's shims)"
  command -v pgrep >/dev/null 2>&1 || remote_gate_refuse "pgrep is not installed there, so it cannot tell whether a gate is already running"
  [ -d "$gate_dir/.git" ] || remote_gate_refuse "the clone directory is not there or is not a git clone"
  cd "$gate_dir" || remote_gate_refuse "cannot enter the clone directory"
  gate_root=$PWD
  remote_gate_busy
  # A clone whose tree is dirty is refused before anything moves it (a checkout would carry a
  # change along), and so is one with a local mise file: its [tasks] or [env] would replace or
  # change the gate the commit defines.
  [ -z "$(git status --porcelain)" ] || remote_gate_refuse "the clone there has changes of its own; it is never cleaned for you"
  if [ -n "$(git ls-files --others --ignored --exclude-standard -- '*mise*.toml' '.mise*' '.config/*mise*' 2>/dev/null)" ]; then
    remote_gate_refuse "the clone there has a local mise file, which could replace or change the gate; remove it there"
  fi
  gate_kotlin_before=$(remote_gate_pids "$gate_pattern_kotlin")

  trap remote_gate_cleanup EXIT
  trap 'exit 129' HUP
  trap 'exit 130' INT
  trap 'exit 143' TERM

  gate_tmp=$(mktemp -d) || remote_gate_refuse "cannot make a temporary directory"
  # Exactly the bytes that were announced; anything after them is not read.
  head -c "$gate_payload_bytes" | base64 -d >"$gate_tmp/head.bundle" || remote_gate_refuse "the commit did not arrive intact (base64)"
  git bundle verify "$gate_tmp/head.bundle" >/dev/null 2>&1 || remote_gate_refuse "the bundle that arrived is not a complete git bundle"
  git fetch --quiet --no-tags "$gate_tmp/head.bundle" HEAD || remote_gate_refuse "cannot fetch the commit out of the bundle"
  got=$(git rev-parse --verify 'FETCH_HEAD^{commit}') || remote_gate_refuse "the bundle holds no commit"
  if [ "$got" != "$gate_head" ]; then
    remote_gate_say "the commit that arrived is not the one that was sent (sent $gate_head, arrived $got)" >&2
    exit 4
  fi
  if ! git checkout --quiet --detach "$gate_head"; then
    remote_gate_say "cannot check the commit out in the clone (a changed file there?); it is never cleaned for you" >&2
    exit 4
  fi
  got=$(git rev-parse HEAD)
  if [ "$got" != "$gate_head" ] || [ -n "$(git status --porcelain)" ]; then
    remote_gate_say "the clone is not exactly commit $gate_head after the checkout (head $got, or a dirty tree); the gate would not describe the commit" >&2
    exit 4
  fi
  remote_gate_say "checked out $gate_head"

  prefix=(nice -n 19)
  if command -v ionice >/dev/null 2>&1; then prefix+=(ionice -c 3); fi
  gate_started=1
  # Its own process group (job control), standard input closed, and `wait` so that a signal
  # reaches the trap while the gate runs: bash runs a trap only after a foreground command.
  set -m
  "${prefix[@]}" mise run check </dev/null &
  gate_job=$!
  wait "$gate_job" || status=$?
  gate_job=""
  set +m
  remote_gate_cleanup
  remote_gate_say "commit $gate_head status $status"
  exit "$status"
}
