package dev.jackfruit.training

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.math.roundToInt

// Everything an AI chat needs to review the training. It knows nothing about the app or the user, so the text has to stand alone.
// The reply is read in ReviewReply.kt, so change the two together.

const val REVIEW_WEEKS = 8
const val REPLY_FORMAT = "training-plan-v1"
const val EXAMPLE_NAME = "Example only"
private const val MOST_LAPS = 60

/** The Monday that the history in the prompt starts on. */
fun reviewStart(today: LocalDate): LocalDate = today.monday().minus(REVIEW_WEEKS * 7, DateTimeUnit.DAY)

private const val TASK = """You are an experienced endurance and strength coach. Please review my recent training against my goal and my current plan, talk it through with me, and then give me an updated plan.

You know nothing about me or my app beyond this message. It was written by a personal training app on my phone. The app holds my plan, sends each session to my Garmin watch, and reads finished activities back from it. When we have agreed a plan, I will copy your final reply into the app, and a program will read it. So the final reply has to follow the format in part 7 exactly.

# 1. How to go about it

Step 1: your first reply. Do not write a plan yet.
- Tell me in a few short points what stands out in my recent training: how much I do, how steady it is, how hard, how it compares with what was planned, and how it sits against my goal. Base this on the data below, and say so when the data is too thin to tell.
- Then ask me the questions that would most change the plan, 8 at most, in one numbered list. Cover what the data cannot show: injuries, pain or illness, how sessions have felt, why sessions were missed or changed, which days and how much time I have, holidays or races coming up, and whether the goal is still right. Skip anything already answered below.

Step 2: discuss. Wait for my answers. Ask a follow-up if something important is still unclear. Then describe the plan you suggest in plain words: the shape of the weeks, the main sessions, how the load builds, and what changes from the current plan and why. Suggest one to three milestones on the way to my goal, such as a time trial or a long run of a certain distance, each with a date. Check that what the app thinks my goal takes (the aims in part 2) fits the plan, and suggest changes if it does not. Ask whether I agree, and adjust it until I do.

Step 3: the final reply. Only when I have said that I agree, send the plan in the format in part 7.

What I want from the plan:
- Start from what I have actually been doing, not from what was planned.
- Build up gradually, with easier weeks, and ease off before a race. Keep most running and riding easy.
- If I report pain, illness or a worrying symptom, keep the plan cautious and tell me when to see a professional.
- Be honest if the goal looks out of reach by its date, and suggest what would be realistic. Only change the goal if I agree.
- Plan 4 to 12 weeks. If the goal is further away than that, plan the next block, and I will come back for another review.
"""

private const val FORMAT = """The final reply is one JSON code block. A sentence before it is fine, but put everything the app needs inside the block. Write it out in full: no "...", no comments and no placeholders.

The new plan replaces every session in the app from "startDate" on, in all sports. Earlier sessions stay. So include everything I should do from that date, also the sessions from the current plan that should stay as they are.

This example shows the shape. Its content means nothing.
"""

private const val EXAMPLE = """{
  "format": "training-plan-v1",
  "name": "Example only",
  "summary": "Two or three sentences on what the plan does and why.",
  "startDate": "2030-01-07",
  "goal": {"race": "10K", "time": "50:00", "date": "2030-04-07"},
  "aims": [
    {"what": "Fastest 5K", "time": "24:00"},
    {"what": "Longest run", "km": 14},
    {"what": "Running in a week", "km": 35},
    {"what": "Strength", "perWeek": 2, "weeks": 4}
  ],
  "milestones": [
    {"what": "Fastest 5K", "time": "25:30", "date": "2030-02-10"},
    {"what": "Longest run", "km": 12, "date": "2030-02-24"}
  ],
  "sessions": [
    {"id": "easy-40", "name": "Easy run 40 min", "sport": "Running", "note": "You should be able to talk.", "steps": [
      {"type": "work", "minutes": 40, "zone": 2}
    ]},
    {"id": "intervals-5x400", "name": "Intervals 5x400 m", "sport": "Running", "steps": [
      {"type": "warmup", "minutes": 10, "zone": 2},
      {"repeat": 5, "steps": [
        {"type": "work", "metres": 400, "paceFast": "4:35", "paceSlow": "4:50"},
        {"type": "rest", "seconds": 90}
      ]},
      {"type": "cooldown", "minutes": 5, "zone": 1}
    ]},
    {"id": "strength-a", "name": "Strength A", "sport": "Strength", "steps": [
      {"type": "warmup", "minutes": 5},
      {"repeat": 3, "steps": [
        {"type": "work", "exercise": "GobletSquat", "reps": 8, "kilos": 16, "cue": "Slow on the way down"},
        {"type": "rest", "seconds": 90}
      ]}
    ]}
  ],
  "calendar": [
    {"date": "2030-01-08", "day": "Tue", "session": "easy-40"},
    {"date": "2030-01-10", "day": "Thu", "session": "intervals-5x400"},
    {"date": "2030-01-11", "day": "Fri", "session": "strength-a"},
    {"date": "2030-01-15", "day": "Tue", "session": "easy-40"}
  ]
}"""

private const val RULES = """The whole plan:
- "format" is always "training-plan-v1".
- "name" is a short name for the plan, and "summary" is optional.
- "startDate" is the first day the new plan covers, as YYYY-MM-DD. It is today or later.
- "goal" is only for a change to my race goal that I agreed to. Otherwise leave it out. "race" is one of "5K", "10K", "Half marathon" or "Marathon", "time" is the time to beat as "mm:ss" or "h:mm:ss", and "date" is the race day.
- "aims" is only for changes we agreed to what my race goal takes. Otherwise leave it out. It replaces all the aims in part 2, so list the ones that stay too, one for each thing at most, and only times for distances shorter than the race.
- "milestones" is for steps on the way that we agreed, each with a "date" to reach it by. It replaces the milestones in part 2 that are still to come, so list the ones that stay too. Leave it out if nothing changes. The app shows them on its goal page. It does not add a session for them, so put the time trial or long run itself in "sessions" and "calendar" as well, on the same date.

Each line in "aims" and "milestones" has a "what", with its value:
- "Fastest 1 km", "Fastest 5K", "Fastest 10K", "Fastest half marathon" or "Fastest marathon", with "time", the time to beat as "mm:ss" or "h:mm:ss".
- "Longest run" or "Running in a week", with "km".
- "Hours in a week", for all sports together, with "hours".
- "Strength", with "perWeek" for the sessions a week and "weeks" for how many weeks in a row.

"sessions" lists each different session once, however often it is used:
- "id" is a short code of your own, different for each session.
- "name" is what the watch shows, 40 characters at most.
- "sport" is "Running", "Cycling" or "Strength". The app has no other sports.
- "note" is optional advice for the whole session.
- "steps" has at least one step. The watch takes about 50 at most, counting each step inside a repeat once, plus one for the repeat.

Each step:
- "type" is "warmup", "work", "rest" or "cooldown".
- It has exactly one length: "minutes", "seconds", "metres" or "reps". "reps" is for strength only.
- It can have one target. For running and cycling, "zone" is a heart rate zone from 1 to 5. For running, "paceFast" and "paceSlow" together give a range in minutes and seconds per kilometre, such as "4:35" and "4:50". For cycling, "kmhLow" and "kmhHigh" together give a range in km/h.
- In a strength session, every "work" step has an "exercise", which is one of the codes in part 6. "kilos" is optional and is the weight of each dumbbell. The app has no other exercises.
- "cue" is an optional short tip for the step.

A repeat is written in the place of a step, as {"repeat": times, "steps": [...]}. A repeat cannot hold another repeat.

"calendar" has one line for each session on each day:
- "date" is YYYY-MM-DD, "day" is its weekday as Mon, Tue, Wed, Thu, Fri, Sat or Sun, and "session" is an "id" from "sessions".
- Two sessions on one day are two lines. Leave rest days out.
- Use no field names other than the ones above.

Before you send it, check that every calendar line uses an "id" that exists, that each date matches its weekday, and that the plan is the one I agreed to. If the app finds a mistake, I will paste its message here. Then send the whole corrected block again.

Now start with step 1.
"""

private fun LocalDate.full() = "${dayName()} ${long()} $year"
private fun bpm(value: Int?) = value?.takeIf { it > 0 }

fun reviewPrompt(data: Saved, today: LocalDate): String = buildString {
    val from = reviewStart(today)
    val scheduled = data.plans.flatMap { plan -> plan.workouts.map { Scheduled(plan, it) } }
    val upcoming = stillPlanned(scheduled, data.activities, today).sortedBy { it.date }

    append(TASK)
    appendLine("\n# 2. Today and my goal\n")
    appendLine("Today is ${today.full()} ($today). Weeks run from Monday to Sunday. Distances are in kilometres and weights in kilograms.")
    goal(data, today)
    appendLine("\n# 3. What I did, and what was planned\n")
    history(data.activities, scheduled, from, today)
    appendLine("\n# 4. My current plan from today on\n")
    currentPlan(upcoming)
    appendLine("\n# 5. Equipment and strength\n")
    equipment(data.profile)
    appendLine("\n# 6. Exercises the app knows\n")
    appendLine("Code: name (what it needs). For the ones marked \"each leg\" or \"each side\", reps are counted for each one, so 8 means 8 on the left and 8 on the right.")
    Exercise.entries.forEach { appendLine("- ${it.name}: ${exercise(it)}") }
    appendLine("\n# 7. The format of the final reply\n")
    append(FORMAT)
    appendLine("\n```json\n$EXAMPLE\n```\n")
    appendLine("To help with dates, these are the coming Mondays: ${(0..13).joinToString { today.monday().plus(it * 7, DateTimeUnit.DAY).toString() }}.\n")
    append(RULES)
}

private fun StringBuilder.goal(data: Saved, today: LocalDate) {
    val race = data.goals.race
    if (race == null) {
        appendLine("\nI have not set a race goal in the app. Ask me what I am training for.")
    } else {
        val days = today.daysUntil(race.date)
        appendLine("\nMy goal: ${raceTitle(race.metres)} in under ${formatClock(race.seconds)} on ${race.date.full()} (${race.date}), " +
            if (days < 0) "which has passed. Ask me what comes next." else "$days days from now.")
        prediction(race.metres, data.activities)?.let {
            appendLine("My best at a shorter distance points to about ${formatClock(it)} for this race, or slower (Riegel's formula, which is often too hopeful for a marathon).")
        }
    }
    if (data.goals.milestones.isNotEmpty()) {
        appendLine("\nMy milestones on the way:")
        data.goals.milestones.forEach { appendLine("- ${describe(it.what)}, by ${it.date}") }
    }
    val bars = bars(data.goals, data.activities).filter { it.best != null || it.need != null }
    if (bars.isEmpty()) return
    appendLine("\nMy bests in the app, over all the history it has. A fastest time is the quickest stretch anywhere in a run, not always a race.")
    if (race != null) appendLine("\"Aim\" is roughly what the app thinks the goal takes, by rules of thumb, partly changed by me.")
    bars.forEach { bar ->
        val kind = bar.track.kind
        val best = bar.marks.lastOrNull()?.let { "${formatBest(kind, it.value)}${if (kind == Kind.Strength) " in a row" else ""} (${it.date})" } ?: "none yet"
        appendLine("- ${bar.track.label}: $best" + (bar.need?.let { ". Aim: ${formatStep(kind, it).replaceFirstChar(Char::lowercase)}" } ?: ""))
    }
}

private fun StringBuilder.history(activities: List<Activity>, scheduled: List<Scheduled>, from: LocalDate, today: LocalDate) {
    val done = activities.filter { it.start.date in from..today }.sortedBy { it.start }
    val past = scheduled.filter { it.date >= from && it.date < today }.sortedBy { it.date }
    appendLine("This covers the last $REVIEW_WEEKS weeks and this week so far. How to read it:")
    appendLine("- DONE lines come from my watch. PLANNED lines are what the app had in the plan for that day. The app does not match them up, so compare them yourself.")
    appendLine("- An activity named after a session was started from that session on the watch.")
    appendLine("- Laps come from the watch: one for each step of a planned session, otherwise usually one a kilometre. Times leave out pauses.")
    appendLine("- For strength, only the time and number of sets are known, not the exercises or weights.")
    appendLine(
        if (past.isEmpty()) "- The app has no planned sessions for this time. That does not mean that I missed any."
        else "- The first planned session here is on ${past.first().date}. Before that, the app had nothing planned, so nothing was missed.",
    )
    appendLine("- Planned sessions that I deleted are not shown.")
    activities.maxByOrNull { it.start }?.let { appendLine("- The latest activity copied from the watch is on ${it.start.date}. Anything after that is not here yet.") }
    activities.minByOrNull { it.start }?.takeIf { it.start.date > from }?.let { appendLine("- The app has no activities from before ${it.start.date}, though I may have trained.") }
    if (activities.isEmpty()) appendLine("- No activities have been copied from the watch yet. Ask me about my training instead.")
    if (done.isEmpty() && past.isEmpty()) return

    generateSequence(from) { it.plus(7, DateTimeUnit.DAY) }.takeWhile { it <= today }.forEach { monday ->
        val days = monday..monday.plus(6, DateTimeUnit.DAY)
        val week = done.filter { it.start.date in days }
        val plan = past.filter { it.date in days }
        appendLine("\nWeek of $monday${if (today in days) " (this week, not finished)" else ""}")
        appendLine("Total done: " + week.groupBy { sportOf(it)?.label ?: sportName(it.sport) }.map { (sport, all) ->
            val metres = all.sumOf { it.metres ?: 0.0 }.roundToInt()
            "$sport ${all.size}x, ${formatHours((all.sumOf { it.seconds ?: 0.0 } / 60).roundToInt())}${if (metres > 0) ", ${formatKm(metres)}" else ""}"
        }.joinToString("; ").ifEmpty { "nothing" })
        if (plan.isNotEmpty()) {
            appendLine("Total planned" + (if (today in days) " before today" else "") + ": ${plan.size}x, about ${formatHours(plan.sumOf { it.workout.minutes })}")
        }
        (0..6).map { monday.plus(it, DateTimeUnit.DAY) }.forEach { date ->
            plan.filter { it.date == date }.forEach { appendLine("- ${date.dayName()} $date PLANNED ${it.workout.sport.label}: ${it.workout.name}. ${outline(it.workout.items, it.workout.sport)}") }
            week.filter { it.start.date == date }.forEach { appendLine("- ${date.dayName()} $date DONE ${activity(it)}") }
        }
    }
}

private fun pace(sport: Sport?, metres: Double?, seconds: Double?): String? = when {
    metres == null || seconds == null || metres < 10 || seconds < 1 -> null
    sport == Sport.Run -> "${formatClock((seconds / metres * 1000).roundToInt())} /km"
    else -> "${(metres / seconds * 36).roundToInt() / 10.0} km/h"
}

private fun km(metres: Double) = "${(metres / 10).roundToInt() / 100.0} km"

private fun activity(a: Activity): String {
    val sport = sportOf(a)
    val fastest = a.fastest.orEmpty().entries.sortedBy { it.key }.joinToString { "${raceName(it.key)} ${formatClock(it.value)}" }
    val main = listOfNotNull(
        a.metres?.takeIf { it > 0 }?.let(::km),
        a.seconds?.let { formatClock(it.roundToInt()) },
        pace(sport, a.metres, a.seconds),
        bpm(a.averageHeartRate)?.let { "average heart rate $it" },
        bpm(a.maxHeartRate)?.let { "highest $it" },
        a.ascent?.takeIf { it > 0 }?.let { "climb $it m" },
        a.sets.takeIf { it > 0 }?.let { "$it sets" },
        fastest.takeIf { it.isNotEmpty() }?.let { "fastest stretches: $it" },
    ).joinToString()
    val laps = a.laps.orEmpty()
    val shown = laps.take(MOST_LAPS).mapIndexed { i, lap ->
        "${i + 1}) " + listOfNotNull(
            lap.kind, lap.metres?.takeIf { it > 0 }?.let(::km), lap.seconds?.let { formatClock(it.roundToInt()) },
            pace(sport, lap.metres, lap.seconds), bpm(lap.averageHeartRate)?.let { "HR $it" },
        ).joinToString(" ")
    }
    return "${sport?.label ?: sportName(a.sport)}${a.workout?.let { " (\"$it\")" } ?: ""}: $main" +
        // One lap only repeats the totals.
        if (laps.size < 2) "" else "\n  Laps: ${shown.joinToString("; ")}${if (laps.size > MOST_LAPS) "; and ${laps.size - MOST_LAPS} more" else ""}"
}

private fun raceName(metres: Int) = if (metres == 1_000) "1 km" else raceTitle(metres)

private fun StringBuilder.currentPlan(upcoming: List<Scheduled>) {
    if (upcoming.isEmpty()) {
        appendLine("Nothing is planned from today on.")
        return
    }
    val (sessions, calendar) = asJson(upcoming)
    appendLine("Plans running: ${upcoming.map { it.plan }.distinctBy { it.id }.joinToString { "\"${it.spec.name}\", until ${it.end}" }}.")
    appendLine("The sessions are written the way part 7 explains. Heart rate zones are the ones set on my watch. The app does not know their limits, so ask me if they matter.\n")
    appendLine("Sessions:")
    sessions.forEach { appendLine(it) }
    appendLine("\nCalendar:")
    calendar.forEach { appendLine(it) }
}

private fun StringBuilder.equipment(p: Profile) {
    if (p == Profile()) {
        appendLine("I have not entered any. Ask me before you plan strength sessions with equipment.")
        return
    }
    fun line(name: String, value: String?) = appendLine("- $name: ${value?.ifEmpty { null } ?: "not entered"}")
    line("Equipment", p.kit.joinToString { it.label })
    line("Dumbbells", p.dumbbells.joinToString { if (it.pair) "a pair of ${formatKilos(it.kilos)}" else "one of ${formatKilos(it.kilos)}" })
    line("Body weight", p.bodyWeight?.let(::formatKilos))
    line("Most push-ups in one go", p.pushUps?.toString())
    line("Most pull-ups in one go", p.pullUps?.toString())
    line("Longest side plank, weaker side", p.sidePlank?.let { "$it seconds" })
    p.lifts.forEach { (lift, best) ->
        if (best.kilos != null && best.reps != null) line("Best set, ${lift.exercise.label.lowercase()}", "${weightText(best.kilos, lift.exercise)}, ${best.reps} reps")
    }
    line("Movements to avoid", p.avoid.joinToString { it.label.lowercase() }.ifEmpty { "none entered" })
}

private fun exercise(e: Exercise): String {
    val needs = e.facts.kit.map { it.label.lowercase() } + listOfNotNull(
        e.facts.load?.let { if (e.facts.pair) "two dumbbells" else "one dumbbell" },
    )
    return e.label + " (${needs.joinToString(" and ").ifEmpty { "nothing" }})"
}

/** All steps on one line, such as "Warm up 10 min, heart rate zone 2; 5 x [Run 400 m; Recover 90 s]". */
fun outline(items: List<Item>, sport: Sport): String = items.joinToString("; ") { item ->
    when (item) {
        is Step -> listOfNotNull(
            "${stepName(item, sport)} ${describe(item.length)}",
            item.kilos?.let { weightText(it, item.exercise) },
            item.target?.let { describe(it, sport).replaceFirstChar(Char::lowercase) },
        ).joinToString()
        is Repeat -> "${item.times} x [${outline(item.steps, sport)}]"
    }
}

// --- The current plan, in the format of the reply ---

/** One line of JSON for each different session, and one for each day it is on. */
fun asJson(items: List<Scheduled>): Pair<List<String>, List<String>> {
    val ids = mutableMapOf<List<Any?>, String>()
    val sessions = mutableListOf<String>()
    val calendar = items.map { s ->
        val w = s.workout
        val id = ids.getOrPut(listOf(w.name, w.sport, w.items, w.note)) {
            val base = w.name.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }.joinToString("").split('-').filter { it.isNotEmpty() }.joinToString("-").ifEmpty { "session" }
            val id = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base-v$it" }.first { it !in ids.values }
            sessions += buildJsonObject {
                put("id", id); put("name", w.name); put("sport", w.sport.label)
                w.note?.let { put("note", it) }
                putJsonArray("steps") {
                    w.items.forEach { item ->
                        when (item) {
                            is Step -> add(json(item, w.sport))
                            is Repeat -> addJsonObject {
                                put("repeat", item.times)
                                putJsonArray("steps") { item.steps.forEach { add(json(it, w.sport)) } }
                            }
                        }
                    }
                }
            }.toString()
            id
        }
        buildJsonObject { put("date", s.date.toString()); put("day", s.date.dayName()); put("session", id) }.toString()
    }
    return sessions to calendar
}

private fun json(step: Step, sport: Sport): JsonObject = buildJsonObject {
    put("type", step.phase.name.lowercase())
    step.exercise?.let { put("exercise", it.name) }
    when (val length = step.length) {
        is Length.Seconds -> if (length.value % 60 == 0) put("minutes", length.value / 60) else put("seconds", length.value)
        is Length.Metres -> put("metres", length.value)
        is Length.Reps -> put("reps", length.value)
    }
    step.target?.let { target(it, sport) }
    step.kilos?.let { put("kilos", it) }
    step.cue?.let { put("cue", it) }
}

private fun JsonObjectBuilder.target(target: Target, sport: Sport) = when (target) {
    is Target.HeartRateZone -> put("zone", target.zone)
    is Target.Speed -> if (sport == Sport.Run) {
        put("paceFast", formatClock(1_000_000 / target.high))
        put("paceSlow", formatClock(1_000_000 / target.low))
    } else {
        put("kmhLow", (target.low * 0.036).roundToInt() / 10.0)
        put("kmhHigh", (target.high * 0.036).roundToInt() / 10.0)
    }
}
