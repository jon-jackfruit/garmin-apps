# Garmin connectivity test (Android)

A throwaway app that tests which connections can send a week of workouts to a Garmin watch and fetch recent activities back. Built with Kotlin Multiplatform and Compose Multiplatform, with Android as the only target.

| # | Option | Sends | Fetches | Needs |
|---|---|---|---|---|
| 1 | USB cable (MTP) | FIT workouts + schedule | Activity FIT files | A USB hub between phone and watch, watch USB Mode set to MTP |
| 2 | Intervals.icu | FIT workouts, by date | - | Intervals.icu account linked to Garmin, API key |
| 3 | Garmin Personal API | - | Activity list | Key from Garmin Connect on the web |
| 4 | Health Connect | - | Exercise sessions | Sharing turned on in Garmin Connect |
| 5 | Share sheet | FIT workouts | - | An app that accepts them |

## Get the APK

Every push that changes this folder runs the **Android connectivity test APK** workflow. Open the run in a browser while signed in to GitHub and download the `.apk` under **Artifacts**.

`debug.keystore` is a throwaway key, committed so that new builds install over old ones. Don't use it for a release.

## Report results

Each test writes to the on-screen log, which survives a restart. Add what you saw on the watch under **Notes**, then tap **Copy report**. The report has the log plus app, phone, Android and Garmin Connect versions, with API keys removed.

## Layout

- `commonMain`: workout model, sample week, UI
- `androidMain`: FIT files (Garmin's FIT SDK), USB, web APIs, Health Connect
- `androidUnitTest`: FIT contents, schedule links, parsing

API keys are stored in the app's private storage on the phone, unencrypted, and are left out of backups.
