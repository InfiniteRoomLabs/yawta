# beads (`bd`) in this project

Work items live in beads, in database `yawta` on the IRL homelab Dolt service (tailnet only). Issue ids look like `yawta-a1b2`.

- Find work `bd ready`; read `bd show <id>`; start `bd update <id> --claim`; finish `bd close <id> --reason "..."`; new `bd create --title "..." --description "..." --type task|bug|feature -p 0-4`. Full reference: `bd prime --export`.
- **The issue database is private and this repository may be public.** Never add a Dolt remote or `sync.remote`, never run `bd dolt push`, never enable or commit a JSONL export.
- `bd` says access denied or cannot connect: the machine needs the tailnet and the password. Run `/initialize-project-in-irl-beads` (it repairs both) or see the `irl-beads` skill.
- Never `bd edit` (it opens an editor and hangs an agent); use `bd update <id> --title/--description/--notes`.
