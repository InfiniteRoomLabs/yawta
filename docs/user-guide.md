# yawta: user guide

yawta is an Android app for a weekly workout plan that you write yourself as a file: it shows today's session, lets you tick off sets and enter weights, runs timers, and can remind you before a session. It works offline and collects nothing. This guide is for the person who uses the app; the code and the design are described in the [README](../README.md) and the [design spec](superpowers/specs/2026-12-04-yawta-design.md).

## Install

yawta needs Android 8.0 or newer. It is not on Google Play; each release is a signed APK on the [Releases page](https://github.com/InfiniteRoomLabs/yawta/releases).

1. Download `yawta-X.Y.Z.apk` and `yawta-X.Y.Z.apk.sha256` from the newest release.
2. Check the download: `sha256sum --check --strict yawta-X.Y.Z.apk.sha256` (in the folder that holds both files) must print `OK`. If it does not, delete both files and download again.
3. Open the APK on the phone, from the browser or a file manager. Android asks you to allow installing apps from that app (the wording differs between phones); allow it for that one app, and install.
4. Open yawta. It starts on a sample plan, with a banner that says so. Import your own plan in Settings (below).

## Update

A new release installs over the old one and keeps your plan, your progress, and your settings, because every release is signed with the same key. To update by hand, download the new APK, check it as above, and open it: Android offers to update the app. Android refuses to install an older version over a newer one.

To be told about releases, an app such as Obtainium can follow the Releases page: give it the repository's address, `https://github.com/InfiniteRoomLabs/yawta`. Each release carries exactly one APK. This has not been tried with Obtainium by the project, and Obtainium is not part of yawta.

## Write a plan file

A plan is one JSON file of at most 256 KB, written by you in any text editor. What the app reads is fixed by [`docs/reference/plan.schema.json`](reference/plan.schema.json) (the schema), [`docs/reference/sample.plan.json`](reference/sample.plan.json) (a complete example), and section 5 of the design spec (the rules a schema cannot say). Start from the sample and change it.

The parts of a plan:

- `schemaVersion` is `1`; `id` names the plan (lowercase letters, digits, and hyphens, at most 40 characters) and `name` is what the app shows.
- `week` gives each weekday a day type; `dayTypes` describes each day type (its label, a summary, the `blocks` it shows, and optionally a `session` with a `start` time and an optional `end` time; the start is what a reminder is set from); `blocks` holds the blocks, each with a title and its `items`.
- An item is `sets` (the app shows one circle for each set; you tap a circle when you finish a set) or `check` (one Mark done button). It can have a `dose`, a `cue`, a `restSeconds`, up to three `timers`, and up to four tracked fields in `track`: a number you enter on each day (a weight, a speed), with a `key` and a `label`, and optionally a unit, a start value, and a step for its minus and plus buttons.

A small plan that the app accepts (the app's own tests check that it does):

```json
{
  "schemaVersion": 1,
  "id": "my-plan",
  "name": "My Plan",
  "setsOption": {
    "label": "Sets per exercise",
    "choices": [
      { "value": 2, "label": "2" },
      { "value": 3, "label": "3" }
    ],
    "default": 3
  },
  "week": {
    "monday": "workout",
    "tuesday": "rest",
    "wednesday": "workout",
    "thursday": "rest",
    "friday": "workout",
    "saturday": "rest",
    "sunday": "rest"
  },
  "dayTypes": {
    "workout": {
      "label": "Workout",
      "summary": "A short session in the evening.",
      "blocks": ["main"],
      "session": { "start": "18:00", "end": "18:45" }
    },
    "rest": {
      "label": "Rest",
      "summary": "Rest day.",
      "blocks": []
    }
  },
  "blocks": {
    "main": {
      "title": "Main block",
      "showSetsOption": true,
      "items": [
        {
          "id": "squat",
          "name": "Squat",
          "dose": "10 reps",
          "kind": "sets",
          "track": [{ "key": "weight", "label": "Weight", "unit": "lbs", "start": 20, "step": 5 }]
        },
        { "id": "stretch", "name": "Stretch", "kind": "check" }
      ]
    }
  }
}
```

Import the file in the app:

- Settings, then Import plan, then choose the file in the system's file picker; or
- share the file to yawta from a file manager (its Share action).

The app checks the file first and shows the plan's name, its number of training days, and its number of items; the plan is replaced only when you confirm. A file with a mistake is not imported: the app says how many problems it found and shows the first one and where it is, and your current plan stays as it was. If the new file has the same `id` as the plan you have and another name, the confirmation says so, because the progress you saved is kept by plan `id` and will be shown for the new plan. Changing a plan's `id` starts its progress afresh; the old progress stays on the phone, unused, until you clear the app's data. Settings, then Restore sample plan, brings back the bundled sample.

Your real plan is yours: it is read from the file you choose and kept on the phone, and in Android's backup if that is on (below).

## What the app stores, and what it backs up

Everything is in the app's private storage on the phone, in these files, which no other app can read:

| File | Holds |
|---|---|
| `files/plan/active.json` | The plan you imported, exactly as it was checked. Absent while the sample is the plan. |
| `files/datastore/progress.json` | The sets you ticked and the numbers you entered, for each day and plan. |
| `files/datastore/settings.json` | Your settings: reminders, the lead time, the timer sound, your choice of sets for each plan, and a note of the last reminder shown. |
| `files/datastore/timer.json` | The timer that is running, if one is. |
| `files/plan/active.json.bad` | A plan file the app could not read at its start, set aside so that the sample shows instead. Absent unless that happened; the next import removes it. |
| `files/datastore/reset` | A note that a saved file could not be read and was reset, kept until the app has told you once. |

The app has no network permission: it cannot send anything anywhere, and it collects nothing about you. It asks Android for these permissions and no others: notifications (to show timer alerts and session reminders), exact alarms (so a timer and a reminder come on time), vibration (a timer that ends), and being told when the phone has restarted (to set the next reminder again). One more entry of the app's own libraries is in its manifest, a permission only the app itself can hold; it grants nothing and Android does not show it. There is no account and no export: the files above are the only copy the app keeps.

**Backup.** If Android's backup is on for your phone (on many phones: Settings, System, Backup), Android's own backup copies three of the files to your Google account, and a phone-to-phone transfer copies them too: the plan, the progress, and the settings. The timer is never copied: it belongs to the phone it ran on. Android uploads the copy to your Google Drive, protected by your Google account's credentials; on Android 9 and newer it is also end-to-end encrypted with the phone's PIN, pattern, or password, if the phone has a screen lock. yawta is not on Google Play, so setting up a new phone does not install it: install the APK there (above), and Android can restore the copy at that install; reminders start once you have opened the app on that phone. A restored file is checked like any other; a file the app cannot read is reset to its defaults and the app tells you once ("Saved data was unreadable and has been reset"). Whether the notification permission comes back with a restore is up to Android: after a restore, Settings, Notifications, says whether it is allowed.

**Removing it.** In the phone's own settings, Apps, then yawta, then Storage, then Clear data (the wording differs between phones), removes the plan, the progress, the settings, and the timer; uninstalling the app does the same. A backup that Android already made stays in your Google account until you delete it there.

## Reminders and timers

Session reminders are off until you turn them on in Settings; the app asks once, after the first plan you import that has sessions. Both reminders and timer alerts need the notification permission. Settings, then Notifications, says whether it is allowed and has the button that asks for it or opens the phone's settings for the app. A reminder comes at the session's start minus the time you choose; after a restart of the phone the app sets the next reminder again by itself, but after a force stop (Settings, Apps, yawta, Force stop) Android cancels the app's alarms and nothing comes until you open the app once. The [README](../README.md) has the details and the other known limits.

## Large text, screen readers, and the keyboard

The screens follow the phone's font size. At the largest size the week strip scrolls sideways and the labels of the bottom navigation shrink to stay on one line. Every button is at least 48 dp by 48 dp and has a name a screen reader can say.

While you type a number, the keyboard covers the navigation bar and the timer bar; the list ends above the keyboard and the number you are typing stays in view. A number the app refuses ("Enter a number from 0 to 100000.") shows under its input and scrolls into view, and a screen reader says it as it appears. If you turn the phone while you type, the same input has the focus again and the keyboard comes back, unless you had put the keyboard away with the Back button first.

These are checked by tests that read the names, states, and sizes a screen reader is given, and by device tests with the keyboard on the screen. TalkBack's speech itself was not heard on a device, so how it sounds is not shown.
