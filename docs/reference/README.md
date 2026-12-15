# Reference files

Inputs for the design spec in `docs/superpowers/specs/2026-12-04-yawta-design.md`. Everything here is synthetic: no real plan, schedule, or place.

| File | What it is |
|---|---|
| `plan.schema.json` | JSON Schema (2020-12) for plan file format v1. The semantic rules V-01 to V-09 in the spec apply on top of it. |
| `sample.plan.json` | A valid sample plan. The app bundles this exact file as its first-run plan. |
| `plan-viewer.html` | The single-page web reference the app replaces, rendered from `sample.plan.json`. Open it in a browser to see the intended look and behaviour: today card, week strip, set circles, check buttons, timers, notes. |

Notes:

- `plan-viewer.html` is a static rendering. If `sample.plan.json` changes, the page does not update itself; regenerate or hand-edit it in the same commit, or delete it once the app has replaced it.
- The page stores progress in the browser and keeps only the current week. The app keeps history. Where the page and the spec disagree, the spec wins.
- The page was rendered before tracked values were added to the plan format (`track` on items, F-20 and F-21 in the spec). It ignores them: no weight, speed, incline, or heart rate inputs and no log.
- `track` as the app reads it (spec F-20, F-21): a field's `start` (0 to 100000) shows until a value is entered or carried, and its `step` (above 0, up to 1000) is the size of one minus or plus press; a step below 0.01 presses as 0.01, since a value keeps two decimals. A field with `carry: false` shows only its own `start`, never an earlier day's value, and is written only by an edit. Changing a field's `key` in a new plan file with the same `id` keeps the old values in the progress store: the Plan screen does not show them (the field under its new key starts again from its `start`, and its "Last time" says no earlier session is logged), and the Log lists them by their old key, without a unit. A plan keeps at most 200 items and 4 fields each, which is also the most a day of progress keeps values for, and the most items a day keeps counts for.
- Real plans are private files that are imported on the device. Do not add one here.
- Line feeds and tabs (decision of 2026-12-14, the owner may reverse it): the free-text fields a plan author writes by hand allow a line feed (U+000A) and a tab (U+0009) in a string: an item's `cue`, the plan's and a day type's `summary`, and the `text` of a note paragraph, a list entry, a definition, or a footnote. The app shows a line feed as a line break. Every other control character is refused everywhere, and so are a line separator (U+2028) and a paragraph separator (U+2029), free text included, since the line feed is the one break a string may hold; names, labels, ids, units, `tagline`, `meta`, and `lead` stay on one line. `plan.schema.json` is unchanged: it never forbade these characters, and the app's validator is stricter than the schema only in the cases the design spec (section 5) lists.
