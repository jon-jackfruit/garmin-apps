# Training app (Android)

Makes running, cycling and strength plans, sends them to a Garmin watch over USB, and shows the activities on the watch. Built with Kotlin Multiplatform and Compose Multiplatform, with Android as the only target.

## Using it

1. **Choose a plan** and set where you are now, your target, the number of weeks and your training days.
2. **Change sessions:** the + beside a day adds one, from a ready-made list (including strength for runners) or from scratch, once or every week. Open a session to edit, move or remove it.
3. **Send to watch** copies the next 7 or 14 days. Unplug the watch and the workouts appear in its training calendar.
4. **Update from watch** adds new activities to the history.
5. **Exercises** (under More) shows how to do each one, with a moving figure. In a strength session, tap an exercise to see it.
6. **Progress** charts what you have done and what is still planned, by day, week or month. Pinch to zoom.

The phone needs a USB hub between it and the watch, and the watch's USB Mode set to MTP. Tested with a Forerunner 165 Music.

## Plans

Each plan aims for a longer distance, a faster time or more hours a week. The load grows steadily, with a lighter week every fourth week and an easier week before a distance or time goal. The rules are in `Generator.kt`, and the ready-made sessions in `Sessions.kt`.

## Exercises

`ExerciseGuide.kt` has the descriptions and `Figures.kt` the figures. A figure is two poses: where the hips, hands and feet are at the start and finish. The rest is worked out, so there are no image files. The tests check that nobody's arms stretch or feet slip.

## Get the APK

Each push that changes this folder runs the **Training app APK** workflow. Open the run in a browser while signed in to GitHub and download the `.apk` under **Artifacts**.

`debug.keystore` is a development key, committed so that new builds install over old ones and keep your data. Don't publish an app signed with it.

## Layout

- `commonMain`: plan generator, app state and screens
- `androidMain`: FIT files (Garmin's FIT SDK), USB, storage

**More > Copy report** copies a log for bug reports.
