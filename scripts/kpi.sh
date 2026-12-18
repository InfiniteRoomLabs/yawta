#!/usr/bin/env -S usage bash
# The process in numbers: `mise run kpi` prints one table from the issue database, a row per
# phase, and a line for what waits on the owner. It reads through `bd sql --csv` (SELECT only),
# writes nothing (no file, no issue, no label), and prints no issue text: ids, labels, and
# numbers. Never run by the gate or CI: the database is on the owner's private network, so
# without a connection it says so and fails.
#
# What it counts is what CLAUDE.md ("Findings and red gate runs are issues") has the lead file:
#   phase     an issue labelled `phase:<n>` that is not the child of an issue with the same label
#             (Phase 10's epic is the phase, its children are its scope)
#   days      from the claim (`started_at`; the issue's creation when nobody claimed it, marked *)
#             to the close (to now while it is open; - for a phase nobody has started)
#   findings  issues labelled `finding` and `found:<phase>`, by `lane:<code-review|simplify|
#             security|qa>` and `sev:<blocking|advisory>`, shown as blocking+advisory; what
#             became of them: fixed (closed), declined (label `declined`), open (not closed)
#   red runs  issues labelled `gate-red` by `cause:<machine|flaky-test|ci-flake|defect>`, in the
#             phase of their `found:<phase>` label, or of a discovered-from dependency on a phase
#             issue; the rest are counted under (none)
#   the past  Phases 1 to 9.1 ran before findings were issues. Their counts are in the phase
#             issue's metadata, {"findings": {"code_review": {"blocking": n, "advisory": n},
#             "simplify": ..., "security": ..., "qa": ...}}, and are read from there when it has
#             them (fixed, declined, and open then show - unless issues exist too)
#   the owner `owner-action` and `owner-decision` issues that are `open`, with their age in days
#USAGE flag "--phase <phase>" help="Print only this phase's row (for example 9.1.1); the owner line stays"

set -euo pipefail

want_phase="${usage_phase:-}"

fail() {
  echo "kpi: $*" >&2
  exit 1
}

command -v bd >/dev/null 2>&1 || fail "bd is not installed or not on PATH; it reads the issue database through it"

# bd_select <header the answer starts with> <query>: the rows of a SELECT as CSV without the
# header and without carriage returns; fails, without bd's own message, when bd cannot answer. A
# query that is not a plain SELECT is refused here: this script never writes.
bd_select() {
  local header=$1 query=$2 answer first
  if [[ "$query" != SELECT\ * ]] || [[ "$query" == *\;* ]]; then
    fail "internal error: only one SELECT is ever sent to the database"
  fi
  # bd's own messages stay out of the output: a connection error can name the private issue
  # server (CLAUDE.md, beads), and a warning on its standard error is not part of the rows.
  if ! answer=$(bd sql --csv "$query" 2>/dev/null); then
    fail "bd cannot read the issue database; run \`bd sql 'SELECT 1'\` by hand to see why, and do not paste its message anywhere public"
  fi
  answer=$(printf '%s\n' "$answer" | tr -d '\r')
  first=${answer%%$'\n'*}
  if [ "$first" != "$header" ]; then
    fail "bd answered something else than the rows asked for (first line: ${first:0:80})"
  fi
  case "$answer" in
  *$'\n'*) printf '%s\n' "${answer#*$'\n'}" ;;
  esac
}

json_count() { # <lane> <severity>: a count out of the phase issue's metadata, 0 when it has none
  printf "IFNULL(CAST(JSON_UNQUOTE(JSON_EXTRACT(p.metadata, '\$.findings.%s.%s')) AS SIGNED), 0)" "$1" "$2"
}

phases=$(bd_select 'id,phase,status,basis,days,has_meta,cr_b,cr_a,si_b,si_a,se_b,se_a,qa_b,qa_a' "SELECT p.id, SUBSTRING(pl.label, 7) AS phase, p.status,
  IF(p.started_at IS NULL, 'created', 'claimed') AS basis,
  IF(p.started_at IS NULL AND p.closed_at IS NULL, '', ROUND(TIMESTAMPDIFF(HOUR, COALESCE(p.started_at, p.created_at), COALESCE(p.closed_at, NOW())) / 24, 1)) AS days,
  IF(JSON_EXTRACT(p.metadata, '\$.findings') IS NULL, 0, 1) AS has_meta,
  $(json_count code_review blocking) AS cr_b, $(json_count code_review advisory) AS cr_a,
  $(json_count simplify blocking) AS si_b, $(json_count simplify advisory) AS si_a,
  $(json_count security blocking) AS se_b, $(json_count security advisory) AS se_a,
  $(json_count qa blocking) AS qa_b, $(json_count qa advisory) AS qa_a
  FROM issues p JOIN labels pl ON pl.issue_id = p.id AND pl.label LIKE 'phase:%'
  WHERE NOT EXISTS (SELECT 1 FROM dependencies d JOIN labels pl2 ON pl2.issue_id = d.depends_on_issue_id AND pl2.label = pl.label
    WHERE d.issue_id = p.id AND d.type = 'parent-child')")

findings=$(bd_select 'id,phase,lane,sev,outcome' "SELECT f.id,
  (SELECT SUBSTRING(x.label, 7) FROM labels x WHERE x.issue_id = f.id AND x.label LIKE 'found:%' LIMIT 1) AS phase,
  (SELECT SUBSTRING(x.label, 6) FROM labels x WHERE x.issue_id = f.id AND x.label LIKE 'lane:%' LIMIT 1) AS lane,
  (SELECT SUBSTRING(x.label, 5) FROM labels x WHERE x.issue_id = f.id AND x.label LIKE 'sev:%' LIMIT 1) AS sev,
  CASE WHEN EXISTS (SELECT 1 FROM labels x WHERE x.issue_id = f.id AND x.label = 'declined') THEN 'declined'
       WHEN f.status = 'closed' THEN 'fixed' ELSE 'open' END AS outcome
  FROM issues f WHERE EXISTS (SELECT 1 FROM labels x WHERE x.issue_id = f.id AND x.label = 'finding')")

reds=$(bd_select 'id,phase,cause' "SELECT g.id,
  COALESCE((SELECT SUBSTRING(x.label, 7) FROM labels x WHERE x.issue_id = g.id AND x.label LIKE 'found:%' LIMIT 1),
           (SELECT SUBSTRING(pl.label, 7) FROM dependencies d JOIN labels pl ON pl.issue_id = d.depends_on_issue_id AND pl.label LIKE 'phase:%'
              WHERE d.issue_id = g.id AND d.type = 'discovered-from' LIMIT 1)) AS phase,
  (SELECT SUBSTRING(x.label, 7) FROM labels x WHERE x.issue_id = g.id AND x.label LIKE 'cause:%' LIMIT 1) AS cause
  FROM issues g WHERE EXISTS (SELECT 1 FROM labels x WHERE x.issue_id = g.id AND x.label = 'gate-red')")

owner=$(bd_select 'id,kind,age_days' "SELECT o.id,
  (SELECT x.label FROM labels x WHERE x.issue_id = o.id AND x.label IN ('owner-action', 'owner-decision') LIMIT 1) AS kind,
  DATEDIFF(NOW(), o.created_at) AS age_days
  FROM issues o WHERE o.status = 'open' AND EXISTS (SELECT 1 FROM labels x WHERE x.issue_id = o.id AND x.label IN ('owner-action', 'owner-decision'))")

# One stream for awk: the kind of row first. A phase with no issue of its own (a finding or a
# red run with a `found:` label nobody has a phase issue for) still gets its row.
rows=$({
  [ -z "$phases" ] || awk '{ print "P," $0 }' <<<"$phases"
  [ -z "$findings" ] || awk '{ print "F," $0 }' <<<"$findings"
  [ -z "$reds" ] || awk '{ print "R," $0 }' <<<"$reds"
  [ -z "$owner" ] || awk '{ print "O," $0 }' <<<"$owner"
})

table=$(awk -F, '
  function clean(v) { return (v == "<nil>" ? "" : v) }
  function lane_cell(ph, lane, mb, ma,   b, a) {
    if (meta[ph]) return mb "+" ma
    b = nf[ph SUBSEP lane SUBSEP "blocking"] + 0
    a = nf[ph SUBSEP lane SUBSEP "advisory"] + 0
    return b "+" a
  }
  function note(ph) { if (!(ph in known)) { known[ph] = 1; order[++n] = ph } }
  $1 == "P" {
    ph = $3; note(ph); status[ph] = $4; basis[ph] = $5; days[ph] = clean($6); meta[ph] = $7 + 0
    mb[ph, "code-review"] = $8;  ma[ph, "code-review"] = $9
    mb[ph, "simplify"] = $10;    ma[ph, "simplify"] = $11
    mb[ph, "security"] = $12;    ma[ph, "security"] = $13
    mb[ph, "qa"] = $14;          ma[ph, "qa"] = $15
    next
  }
  $1 == "F" {
    ph = clean($3); if (ph == "") ph = "(none)"
    lane = clean($4); if (lane == "") lane = "?"
    sev = clean($5); if (sev == "") sev = "?"
    note(ph); nf[ph SUBSEP lane SUBSEP sev]++; out[ph SUBSEP $6]++; issues_of[ph]++
    next
  }
  $1 == "R" {
    ph = clean($3); if (ph == "") ph = "(none)"
    cause = clean($4); if (cause == "") cause = "?"
    note(ph); red[ph SUBSEP cause]++
    next
  }
  $1 == "O" { kind = clean($3); cnt[kind]++; age = $4 + 0; total++; if (age > oldest_all) oldest_all = age; sum += age; next }
  END {
    for (i = 1; i <= n; i++) {
      ph = order[i]
      d = days[ph]; if (d == "") d = "-"; else if (basis[ph] == "created") d = d "*"
      lanes = ""
      split("code-review simplify security qa", ls, " ")
      for (j = 1; j <= 4; j++) lanes = lanes sprintf(" %7s", lane_cell(ph, ls[j], mb[ph, ls[j]], ma[ph, ls[j]]))
      if (meta[ph] && !issues_of[ph]) { f = "-"; dc = "-"; op = "-" } else { f = out[ph SUBSEP "fixed"] + 0; dc = out[ph SUBSEP "declined"] + 0; op = out[ph SUBSEP "open"] + 0 }
      printf "%s\t%-9s %-11s %7s%s %6s %6s %6s  %7d %6d %7d %6d\n", (ph == "(none)" ? "zzzz" : ph), ph, (ph in status ? status[ph] : "-"), d, lanes, f, dc, op, red[ph SUBSEP "machine"] + 0, red[ph SUBSEP "flaky-test"] + 0, red[ph SUBSEP "ci-flake"] + 0, red[ph SUBSEP "defect"] + 0
    }
    printf "OWNER\t%d\t%d\t%d\t%d\t%d\n", total + 0, cnt["owner-action"] + 0, cnt["owner-decision"] + 0, oldest_all + 0, (total ? int(sum / total + 0.5) : 0)
  }
' <<<"$rows")

if [ "$(grep -vc '^OWNER' <<<"$table" || true)" -eq 0 ]; then
  fail "the issue database answered, but holds no phase issue (a label phase:<n>) and nothing else to count"
fi

phase_rows=$({ grep -v '^OWNER' <<<"$table" || true; } | LC_ALL=C sort -t "$(printf '\t')" -k1,1V |
  awk -F '\t' -v want="$want_phase" 'want == "" || $1 == want' | cut -f2-)
if [ -n "$want_phase" ] && [ -z "$phase_rows" ]; then
  fail "no such phase: $want_phase (a phase is an issue labelled phase:<n>; run without --phase to see them)"
fi
printf '%-9s %-11s %7s %7s %7s %7s %7s %6s %6s %6s  %7s %6s %7s %6s\n' phase status days CR SIM SEC QA fixed decl open machine flaky ci-flake defect
printf '%s\n' "$phase_rows"
owner_line=$(grep '^OWNER' <<<"$table" | cut -f2-)
IFS=$'\t' read -r o_total o_action o_decision o_oldest o_mean <<<"$owner_line"
echo
echo "CR, SIM, SEC, QA: findings of the code-review, simplify, security, and qa lanes, as blocking+advisory."
echo "fixed, decl, open: what became of the findings that are issues (- where the counts come from the phase issue's metadata alone)."
echo "machine, flaky, ci-flake, defect: red gate runs by cause. days: claim to close (* from the issue's creation, nobody claimed it; - not started)."
echo "days of Phases 0 to 9.1: those issues were filed after the phases ran, so their days are the issue's creation to its close, not the phase's."
echo "waiting on the owner: ${o_total:-0} open (owner-action ${o_action:-0}, owner-decision ${o_decision:-0}); oldest ${o_oldest:-0} days, average ${o_mean:-0} days"
