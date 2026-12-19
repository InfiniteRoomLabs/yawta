# Security

Report vulnerabilities privately through GitHub's "Report a vulnerability" form on this repository's Security tab (private vulnerability reporting), not in a public issue. You will get an acknowledgement within a few days.

Secrets never live in this repository's files. The release workflow reads the signing secrets from the repository's `release` environment on GitHub, which only a `v*` tag can deploy to; a signed build on the owner's machine is not set up yet, and when it is, it gets them per command with `fnox exec --` from a gitignored `fnox.toml` (`docs/release.md`). If you find a committed credential, report it the same way and treat it as compromised.
