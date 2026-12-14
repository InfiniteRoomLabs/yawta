# MT-001 -- A release installs over the previous release on a real phone, and the app's data is intact

Added in 0.1.0 for Phase 3 (spec section 11, manual tests: an update must keep the signing key, the version code order, and the app's stored state; offline half: the release workflow's certificate check in `scripts/release-build.sh`, and `mise run release:verify`).

- **Runner:** human. Steps 1 to 3 are Bash on the development machine; steps 4 to 9 are manual, on the phone.
- **Placeholders:** `<current>` -- the release under test, as `x.y.z`; `<previous>` -- the release before it, as `x.y.z` (`gh release list` shows both). Both are public release versions, so they need no `MT_` variable and no entry in the redaction term list. The screens in steps 5 and 9 can show the owner's own plan and settings: nothing from them is written into this file, the `.results` file, a commit message, or a bug report.
- **Live budget:** 6 live actions (steps 4 to 9), all manual actions on the phone and none a tool call; no MCP server is involved, and none of them navigates a system under test (the page opened in step 6 is GitHub's). Steps 1 and 3 read GitHub, which is not under test either. No retries, no polling, no loops: a failed install is not repeated in the same run, and the run ends at the first failed Expect.
- **Automate when:** a job in the release workflow installs the previous release's APK on an emulator, writes state with an instrumented test, installs the new APK over it with `adb install -r`, and reads the state back. The phone's own package installer stays manual: never on CI, since no phone is attached there.
- **Preconditions:** at least two releases exist (before the second release a run is `BLOCKED` with `note="one release only"`); the phone has `<previous>` installed from its GitHub release (Settings shows version `<previous>`; a local build shows `0.0.0-dev` and is signed with another key, so it is `BLOCKED`); `gh auth status` succeeds; `mise run sdk` has run (step 3 uses its apksigner); `build/mt-001/` does not exist; Bash steps run from the repository root; steps 5 to 9 run back to back, with no other change to the app in between.

## Steps

### 1. Download the release files
Do (Bash): `gh release download v<current> --repo InfiniteRoomLabs/yawta --pattern 'yawta-*' --dir build/mt-001`
Expect: exit 0, and `build/mt-001/` holds exactly `yawta-<current>.apk` and `yawta-<current>.apk.sha256`; a release without both files -> FAIL; no network or no `gh` login -> BLOCKED.
Record: nothing

### 2. Check the APK against its checksum file
Do (Bash): `(cd build/mt-001 && sha256sum --check --strict yawta-<current>.apk.sha256)` (the parentheses keep the shell in the repository root for step 3)
Expect: exit 0 and exactly one line, `yawta-<current>.apk: OK`; anything else -> FAIL.
Record: `checksum=ok`

### 3. Check the signing certificate against the repository variable
Do (Bash): `mise run release:verify -- build/mt-001/yawta-<current>.apk --expected "$(gh variable get YAWTA_CERT_SHA256 --repo InfiniteRoomLabs/yawta)"`
Expect: exit 0, and the last line is `release: the signing certificate matches the expected SHA-256`; `release: the signing certificate is not the expected one`, `release: apksigner does not verify`, or a signer count other than one -> FAIL; `release: no apksigner` -> BLOCKED.
Record: `certificate=match`

### 4. Confirm the installed version (live 1)
Do (manual): On the phone, open Settings, then Apps, then yawta, and read the version at the bottom of the page.
Expect: the version is `<previous>`; any other version, or yawta not installed -> BLOCKED.
Record: `from=<previous>`

### 5. Look at the app's state before the update (live 2)
Do (manual): Open yawta and look at every screen this version has (today, the plan, the log, Settings); remember what they show, and write none of it down.
Expect: the app opens and shows its screens; a crash or an empty screen -> BLOCKED (the previous release is not what is under test).
Record: nothing

### 6. Download the new release on the phone (live 3)
Do (manual): On the phone's browser, open the GitHub release page for `v<current>` of InfiniteRoomLabs/yawta and download `yawta-<current>.apk`.
Expect: the download completes; no network -> BLOCKED.
Record: nothing

### 7. Install the new release over the old one (live 4)
Do (manual): Open the downloaded `yawta-<current>.apk` and tap Update (if the phone first asks to allow installs from the browser, allowing it is part of this step).
Expect: the installer reports that the app was installed; "App not installed", a message that the package conflicts with an existing package, or an offer to uninstall the old app first -> FAIL (another signing key, or a version code that is not higher).
Record: `install=ok`

### 8. Confirm the new version (live 5)
Do (manual): Open Settings, then Apps, then yawta, and read the version at the bottom of the page.
Expect: the version is `<current>`; anything else -> FAIL.
Record: `to=<current>`

### 9. Compare the app's state with step 5 (live 6)
Do (manual): Open yawta and look at the same screens as in step 5.
Expect: every screen shows what it showed in step 5 (the same plan, the same sets checked, the same log entries, the same settings), and the app does not crash; anything lost or changed -> FAIL.
Record: `data=intact`

After the run, delete `build/mt-001/`.

## Result

Append one line to `app/src/test/manual/MT-001-update-keeps-data.results`:
`ts= test=MT-001 repo=yawta result= version=<current> build= runner=human live= failed= checksum= certificate= from= install= to= data= [note=""]`
