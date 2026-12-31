#!/usr/bin/env bash
# Run by CI with an emulator attached. Walks through every screen and keeps a screenshot of each.
set -euo pipefail
app=dev.jackfruit.training
mkdir -p smoke
n=0
shot() { n=$((n + 1)); adb exec-out screencap -p > "smoke/$(printf %02d $n)-$1.png"; }
# Prints the middle of the first thing on screen whose text or description matches. Wildcards such as * work.
find_on_screen() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb pull /sdcard/ui.xml smoke/ui.xml >/dev/null
  python3 - "$1" <<'PY'
import re, sys
from fnmatch import fnmatchcase
import xml.etree.ElementTree as ET
for n in ET.parse("smoke/ui.xml").iter("node"):
    if any(fnmatchcase(n.get(k, ""), sys.argv[1]) for k in ("text", "content-desc")):
        a, b, c, d = map(int, re.findall(r"\d+", n.get("bounds")))
        print((a + c) // 2, (b + d) // 2)
        break
else:
    sys.exit(f"Not on screen: {sys.argv[1]}")
PY
}
tap() {
  local at; at=$(find_on_screen "$1")
  adb shell input tap $at
  sleep 3
}
saved() { adb shell run-as $app cat files/data.json | md5sum; }
# Holds the first thing and drags it onto the second.
drag() {
  local from to before; from=$(find_on_screen "$1"); to=$(find_on_screen "$2"); before=$(saved)
  adb shell input motionevent DOWN $from; sleep 1
  adb shell input motionevent MOVE ${from% *} $((${from#* } + 10))
  adb shell input motionevent MOVE $to; sleep 1; shot dragging
  adb shell input motionevent UP $to; sleep 2; shot dragged
  [ "$before" != "$(saved)" ] || { echo "Nothing moved: $1"; exit 1; }
}
# The emulator's own apps can hang while it boots, and their pop-up covers this one.
settle() {
  for _ in 1 2 3 4 5 6; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null
    adb shell cat /sdcard/ui.xml | grep -q "responding" || return 0
    tap "Wait"; sleep 10
  done
}
start() { adb shell am start -W -n $app/.MainActivity >/dev/null; sleep 6; settle; }

adb install -r "$(find apk -name '*.apk' | head -1)"
adb shell settings put global hide_error_dialogs 1 # the emulator's own apps can hang while it boots
adb logcat -c
trap 'adb logcat -d > smoke/logcat.txt; grep -A25 "FATAL EXCEPTION" smoke/logcat.txt || true' EXIT
start
shot empty
tap "Choose a plan"; shot choose
tap "Faster 5K"; shot customise
tap "Half"
adb shell input swipe 500 1500 500 500; sleep 2; shot customise-more
tap "Create plan"
tap "Previous week" || true
tap "Next week"; shot week
drag "Intervals*" "Rest"
tap "Next week"
tap "Intervals*"; shot workout

# Edit it, then leave the editor with a change to see the question about discarding.
tap "Edit session"; shot edit
tap "Warm up"; tap "More time"; shot edit-step
tap "Done"; tap "Save"
tap "Edit session"; tap "More repeats"; tap "Back"; shot discard
tap "Discard"
tap "Back"

# Add the strength session for runners to every remaining week.
tap "Add a session*"; tap "Strength"; shot add-session
tap "Strength for runners"; shot add-strength
tap "Repeat every week"; shot add-weekly
tap "Add [0-9]* sessions"
shot week-with-strength
tap "Strength for runners"; shot strength-workout
# One exercise: its sets and weight, then another in its place.
tap "Edit session"; shot strength-edit
tap "Goblet squat"; tap "More: Sets"; tap "More: Weight"; shot strength-exercise
tap "Change"; shot strength-pick; tap "Squat"; shot strength-changed
tap "Done"; tap "Back"; tap "Discard"
# CI turns animations off, so turn them on here to see that the figure moves.
adb shell settings put global animator_duration_scale 1
tap "Romanian deadlift"; shot how-to
for i in 1 2 3; do sleep 0.7; shot "how-to-moving-$i"; done
adb shell input swipe 500 1800 500 500; sleep 2; shot how-to-more
tap "Back"
adb shell settings put global animator_duration_scale 0
tap "Remove session"; shot remove; tap "Remove this and*"; shot week-removed

# Build a strength session: add equipment, look at both goals, then put it in the plan.
tap "Add a session*"; tap "Strength"; tap "Build a session"; shot build-empty
tap "Equipment and strength"; tap "Suspension straps"; tap "Bench or sturdy chair"
for kilos in 10 16; do tap "Dumbbell weight"; adb shell input text $kilos; tap "Add pair"; done
shot profile
adb shell input swipe 500 1300 500 300; sleep 2; shot profile-more
tap "Back"; shot build-strength
adb shell input swipe 500 1500 500 700 2000; sleep 2; shot build-more
tap "Swap"; shot build-swapped
adb shell input swipe 500 700 500 1700 2000; sleep 2
tap "Conditioning"; tap "45 min"; shot build-conditioning
tap "Strength"; tap "Add to plan"; tap "Full-body strength"; shot built
tap "Back"
tap "Send to watch"; shot send
adb shell input keyevent BACK; sleep 2
tap "More"; tap "Exercises"; shot exercises
# Slowly, as a quick swipe goes on scrolling for a distance that varies.
adb shell input swipe 500 1800 500 500 2000; sleep 2
tap "Strap row"; shot how-to-straps
tap "Back"; tap "Back"
tap "More"; tap "My plans"; shot plans
tap "Add a plan"; tap "Strength"; shot choose-strength
tap "More strength"; tap "Create plan"; shot week-two-plans
tap "History"; shot history-empty

# Fill in some history to see that screen with data, and to check that saved data loads.
adb shell am force-stop $app
adb shell run-as $app cat files/data.json > smoke/data.json
python3 - <<'PY'
import json
d = json.load(open("smoke/data.json"))
assert len(d["plans"]) == 2, d["plans"]
assert [x["kilos"] for x in d["profile"]["dumbbells"]] == [10, 16], d["profile"]
d["activities"] = [
    dict(id="a#0", file="a", start="2026-12-27T10:05:00", sport="RUNNING", metres=9160.0, seconds=4221.0, averageHeartRate=139, maxHeartRate=158, ascent=74, calories=640, fastest={"1000": 318, "5000": 1662}),
    dict(id="b#0", file="b", start="2026-12-14T15:52:00", sport="CYCLING", metres=6950.0, seconds=2242.0, averageHeartRate=98),
    dict(id="c#0", file="c", start="2026-12-05T14:18:00", sport="RUNNING", metres=5240.0, seconds=2048.0, averageHeartRate=147, workout="Base", fastest={"1000": 342, "5000": 1750}),
    dict(id="d#0", file="d", start="2026-11-30T18:00:00", sport="STRENGTH_TRAINING", seconds=2700.0, averageHeartRate=112, sets=15),
]
json.dump(d, open("smoke/data.json", "w"))
PY
adb push smoke/data.json /data/local/tmp/data.json >/dev/null
adb shell "run-as $app sh -c 'cat /data/local/tmp/data.json > files/data.json'"
start
tap "History"; shot history
tap "Base"; shot activity
adb shell input keyevent BACK; sleep 2
tap "Progress"; shot progress-weeks
tap "Distance"; tap "Months"; shot progress-months
tap "Days"; tap "Hours"; shot progress-days
tap "Weeks"

# Set a goal, then look at the steps and weeks that come from the plan.
tap "Goals"; shot goals-none
tap "Set a goal"; shot goal-new
tap "Half marathon"; tap "Marathon"; tap "Faster"; shot goal-marathon
tap "*2027"; shot goal-date; tap "Cancel"
tap "Set goal"; shot goal
tap "Week 2,*"; shot goal-week
adb shell input swipe 500 1800 500 600 2000; sleep 2; shot goal-more
tap "Longest run"; shot steps
tap "Next"; shot step-week
tap "Goals"; tap "Edit goal"; shot goal-edit; tap "Back"

# The prompt for an AI chat. Pasting it straight back should be refused, which also shows that copy and paste work.
tap "Calendar"; tap "More"; tap "Review with an AI chat"; shot review
tap "Read it"; shot review-prompt
tap "Back"; tap "Copy prompt"; tap "Paste the reply"
adb shell input swipe 500 1800 500 500; sleep 2; shot review-refused
tap "That is the prompt*"
tap "Back"; tap "Goals"
adb shell cmd uimode night yes; sleep 3
shot goal-dark
tap "Progress"
shot progress-dark
tap "Calendar"; tap "Next week"; shot week-dark
tap "More"; tap "Exercises"; tap "Goblet squat"; shot how-to-dark
adb shell pidof $app

# A pretend update from the watch, to see what moved.
adb root || true
sleep 5; adb wait-for-device
adb shell cmd uimode night no; sleep 2
adb shell am start -W -n $app/.DemoActivity
sleep 5
tap "Goals"; shot demo-goal
tap "History"; tap "Update from watch"; tap "Update"; shot demo-moved
tap "See your goals"; shot demo-goal-after
tap "Calendar"; shot demo-outcomes

# A reply from a chat, used and then undone. The demo starts with it on the clipboard.
tap "Calendar"; tap "More"; tap "Review with an AI chat"; tap "Paste the reply"; shot demo-new-plan
adb shell input swipe 500 1500 500 900 2000; sleep 2
tap "Tempo 3x10 min"; shot demo-new-plan-open
tap "Use this plan and goal"; shot demo-plan-used
tap "Goals"; shot demo-weeks
tap "Week 6,*"; tap "5K in under 19:30"; shot demo-trial-week
tap "5K time trial"; tap "Edit session"
adb shell input swipe 500 1500 500 500 2000; sleep 2; shot demo-aim
tap "Back"; tap "Back"
tap "More"; tap "My plans"; shot demo-plans; tap "Back"
tap "More"; tap "Review with an AI chat"
adb shell input swipe 500 1800 500 500; sleep 2
tap "Undo the update"; shot demo-undo; tap "Undo"; shot demo-undone
if adb logcat -d | grep -q "FATAL EXCEPTION"; then exit 1; fi
