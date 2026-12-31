# Training app (Android)

Makes running, cycling and strength plans, sends them to a Garmin watch over USB, and shows the activities on the watch. Built with Kotlin Multiplatform and Compose Multiplatform, with Android as the only target.

## Using it

1. **Choose a plan** and set where you are now, your target, the number of weeks and your training days.
2. **Change sessions:** the + beside a day adds one, from a ready-made list (including strength for runners) or from scratch, once or every week. Hold a session and drag it to move it to another day that week. Open it to edit or remove it, or to move it to another week.
3. **Build a strength session:** when adding a session, choose Strength > Build a session, then a goal and length. It uses what you enter under More > Equipment and strength. Tap an exercise to change it, its sets, weight or rest.
4. **Send to watch** copies the next 7 or 14 days. Unplug the watch and the workouts appear in its training calendar.
5. **Update from watch** adds new activities to the history. The calendar then shows which sessions were done, partly done or missed, going by activities in the same sport on the same day. If you did one on another day, drag it there.
6. **Exercises** (under More) shows how to do each one, with a moving figure. In a strength session, tap an exercise to see it.
7. **Goals** shows the race you are aiming for and the steps in your plan: each week that runs further, longer or more often fills a part of a bar once you have done it. A row of circles has the main thing to achieve in each week. Tap a step or a week to see its sessions. To change a step, change the plan. For a time trial, switch on **Time to beat** in the session.
8. **Progress** charts what you have done and what is still planned, by day, week or month. Pinch to zoom.
9. **Review with an AI chat** (under More) copies a prompt with your recent training, goal and plan. Paste it into any AI chat, answer its questions, then paste its final reply back into the app. You see what changes first, and can undo it.

The phone needs a USB hub between it and the watch, and the watch's USB Mode set to MTP. Tested with a Forerunner 165 Music.

## Plans

Each plan aims for a longer distance, a faster time or more hours a week. The load grows steadily, with a lighter week every fourth week and an easier week before a distance or time goal. The rules are in `Generator.kt`, and the ready-made sessions in `Sessions.kt`.

## Goals

The race is the only goal that is saved. `Goals.kt` works out the rest from the plans and the history:

- **Steps** are the weeks of the plan that go further than the ones before, for each measure. They only count what was done since the plans now running began, and distances and hours can be 5% short, as planned lengths are often estimates.
- **The main thing in a week** is the race, a time to beat, or a new longest run, most running or most hours, in that order. Otherwise it is an easier week. It only counts what was done in that week.
- **Times** come from `Workout.aim`, as a plan cannot show them any other way.

The time that bests point to uses Riegel's formula, which tends to be too hopeful for a marathon.

Fastest times are the quickest stretch anywhere in a run, pauses included. Runs saved before this was added are read again on the next update, if they are still on the watch.

`DemoActivity` is only in debug builds. CI opens it to see an update from the watch without one.

## Reviews with an AI chat

`ReviewPrompt.kt` writes the prompt and `ReviewReply.kt` reads the reply. The chat knows nothing about the app, so the prompt explains everything, including the reply format (JSON). Change the two files together: a test checks that the example in the prompt can be read.

A new plan replaces every session from its start date on. If a reply has mistakes, nothing changes, and the app gives a message to send back to the chat. A reply can also change the race goal, if the user leaves that switched on. The plans and goal from before the last review are kept so that it can be undone.

## Exercises

`ExerciseGuide.kt` has the descriptions and `Figures.kt` the figures. A figure is two poses: where the hips, hands and feet are at the start and finish. The rest is worked out, so there are no image files. The tests check that nobody's arms stretch or feet slip.

`StrengthBuilder.kt` picks exercises with fixed rules. To add one, give it a line in `Exercise`, `facts`, `guides`, `figure` and `codes` (in `FitFiles.kt`). Suggested weights leave about two reps in hand, worked out from recent best sets, or from body weight if there are none.

## Get the APK

Each push to `main` that changes this folder runs the **Training app APK** workflow. For a branch, start it by hand with **Run workflow**. Open the run in a browser while signed in to GitHub and download the `.apk` under **Artifacts**.

`debug.keystore` is a development key, committed so that new builds install over old ones and keep your data. Don't publish an app signed with it.

## Layout

- `commonMain`: plan generator, app state and screens
- `androidMain`: FIT files (Garmin's FIT SDK), USB, storage

**More > Copy report** copies a log for bug reports.
