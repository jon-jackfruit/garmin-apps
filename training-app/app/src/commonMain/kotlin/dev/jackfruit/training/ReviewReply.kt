package dev.jackfruit.training

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.roundToInt

/** The plans and goal from before the last review, so that it can be undone. */
@Serializable
data class Undo(val date: LocalDate, val plans: List<Plan>, val goals: Goals)

data class NewGoal(val metres: Int, val seconds: Int, val date: LocalDate)

data class NewSession(val date: LocalDate, val name: String, val sport: Sport, val items: List<Item>, val note: String?)

/**
 * A plan from a chat. It covers everything from [start] on, which is never before today.
 * [goal], [aims] (what the goal needs) and [milestones] are null when they should stay as they are.
 * [late] counts sessions left out because their day has passed.
 */
data class NewPlan(
    val name: String, val summary: String?, val start: LocalDate, val goal: NewGoal?, val sessions: List<NewSession>, val late: Int = 0,
    val aims: List<Achievement>? = null, val milestones: List<Milestone>? = null,
)

sealed interface Reply {
    class Ready(val plan: NewPlan) : Reply

    /** [text] is for the user. [message] is for the chat to fix, if it can. */
    class Problem(val text: String, val message: String? = null) : Reply
}

private const val MOST_WEEKS = 26
private const val MOST_STEPS = 50

@OptIn(ExperimentalSerializationApi::class)
private val json = Json { allowTrailingComma = true }

/** Reads the plan in [text], which can have a whole conversation around it. */
fun readReply(text: String, today: LocalDate): Reply {
    // Some apps turn quotes into curly ones when copying.
    val found = blocks(text) ?: blocks(text.replace('“', '"').replace('”', '"'))
    if (found == null) {
        return if (REPLY_FORMAT in text) Reply.Problem(
            "The plan is cut off or damaged. Copy the whole block again, or send the chat this message.",
            "The training app could not read the plan, because the JSON is cut off or not valid. Please send the whole block again, complete, in one code block.",
        ) else Reply.Problem("There is no plan in what you copied. In the chat, wait for the final plan, copy that whole reply, then try again.")
    }
    if ((found["name"] as? JsonPrimitive)?.content == EXAMPLE_NAME) {
        return Reply.Problem("That is the prompt, not the plan. Paste it into an AI chat first, then come back with its final reply.")
    }
    val problems = mutableListOf<String>()
    val plan = Reader(problems, today).plan(found)
    return if (plan != null && problems.isEmpty()) Reply.Ready(plan) else {
        val shown = problems.distinct()
        val list = shown.take(20).joinToString("\n") { "- $it" } + if (shown.size > 20) "\n- and ${shown.size - 20} more like these" else ""
        Reply.Problem(
            "The plan has ${if (shown.size == 1) "a mistake" else "${shown.size} mistakes"}, so nothing was changed. Send the chat this message, then copy its new reply.",
            "The training app could not use the plan. Please fix the following, keep the rest as we agreed, and send the whole JSON block again:\n$list",
        )
    }
}

/** The last plan in the text, as earlier ones are usually older versions. */
private fun blocks(text: String): JsonObject? {
    var last: JsonObject? = null
    var at = text.indexOf('{')
    while (at >= 0) {
        val end = closing(text, at)
        val block = if (end < 0) null else try { json.parseToJsonElement(text.substring(at, end + 1)) as? JsonObject } catch (e: IllegalArgumentException) { null }
        if ((block?.get("format") as? JsonPrimitive)?.content == REPLY_FORMAT) last = block
        at = text.indexOf('{', if (block != null) end + 1 else at + 1)
    }
    return last
}

/** Where the bracket opened at [from] closes, or -1. */
private fun closing(text: String, from: Int): Int {
    var depth = 0
    var quoted = false
    var i = from
    while (i < text.length) {
        when (text[i]) {
            '\\' -> if (quoted) i++
            '"' -> quoted = !quoted
            '{' -> if (!quoted) depth++
            '}' -> if (!quoted && --depth == 0) return i
        }
        i++
    }
    return -1
}

/** Collects every problem rather than stopping at the first, so that the chat can fix them in one go. */
private class Reader(private val problems: MutableList<String>, private val today: LocalDate) {
    private inner class Fields(val where: String, private val o: JsonObject, vararg known: String) {
        init { (o.keys - known.toSet()).forEach { problem("$where has an unknown field \"$it\".") } }

        fun has(key: String) = o[key].let { it != null && it != JsonNull }
        fun text(key: String): String? = (o[key] as? JsonPrimitive)?.takeIf { it != JsonNull }?.content?.trim()?.ifEmpty { null }
        fun needText(key: String): String? = text(key) ?: null.also { problem("$where needs \"$key\".") }
        fun list(key: String): List<JsonElement> = (o[key] as? JsonArray)?.takeIf { it.isNotEmpty() } ?: emptyList<JsonElement>().also { problem("$where needs a list \"$key\" that is not empty.") }

        fun number(key: String, range: ClosedFloatingPointRange<Double>): Double? {
            if (!has(key)) return null
            val value = text(key)?.toDoubleOrNull()
            if (value == null || value !in range) problem("$where: \"$key\" must be a number from ${plain(range.start)} to ${plain(range.endInclusive)}.")
            return value?.takeIf { it in range }
        }

        fun whole(key: String, range: IntRange): Int? {
            val value = number(key, range.first.toDouble()..range.last.toDouble()) ?: return null
            if (value % 1 != 0.0) problem("$where: \"$key\" must be a whole number.")
            return value.toInt()
        }

        fun date(key: String): LocalDate? {
            val value = needText(key) ?: return null
            return try { LocalDate.parse(value) } catch (e: IllegalArgumentException) { problem("$where: \"$key\" must be a real date as YYYY-MM-DD, not \"$value\"."); null }
        }

        /** Seconds in a time such as "4:35" or "1:45:00". */
        fun clock(key: String): Int? {
            val value = needText(key) ?: return null
            val parts = value.split(':').map { it.toIntOrNull() }
            if (parts.size !in 2..3 || parts.any { it == null || it < 0 } || parts.drop(1).any { it!! > 59 }) {
                problem("$where: \"$key\" must be a time such as \"4:35\" or \"1:45:00\", not \"$value\".")
                return null
            }
            return parts.fold(0) { sum, part -> sum * 60 + part!! }
        }
    }

    private fun problem(text: String) { problems += text }
    private fun plain(n: Double) = if (n % 1 == 0.0) "${n.toInt()}" else "$n"

    fun plan(o: JsonObject): NewPlan? {
        val f = Fields("The plan", o, "format", "name", "summary", "startDate", "goal", "aims", "milestones", "sessions", "calendar")
        val name = f.needText("name")
        val start = f.date("startDate")
        val goal = if (f.has("goal")) (o["goal"] as? JsonObject)?.let(::goal) ?: null.also { if (o["goal"] !is JsonObject) problem("\"goal\" must be an object, or left out.") } else null

        val aims = if (f.has("aims")) f.list("aims").mapIndexedNotNull { i, line -> achievement(line, "Aim ${i + 1}")?.first } else null
        aims?.groupBy { it.track.kind }?.filter { it.value.size > 1 }?.keys?.forEach { problem("There is more than one aim for \"${it.label}\".") }
        if (goal != null) aims?.filter { it.track.kind.metres >= goal.metres }?.forEach { problem("The aim \"${it.track.kind.label}\" must be for a distance shorter than the race.") }
        val milestones = if (f.has("milestones")) f.list("milestones").mapIndexedNotNull { i, line ->
            achievement(line, "Milestone ${i + 1}", dated = true)?.let { (what, date) -> date?.let { Milestone(what, it) } }
        } else null

        val sessions = mutableMapOf<String, NewSession?>()
        f.list("sessions").forEachIndexed { i, element ->
            val (id, session) = session(element, i + 1) ?: return@forEachIndexed
            if (id in sessions) problem("Two sessions have the id \"$id\".")
            sessions[id] = session
        }
        val calendar = f.list("calendar").mapIndexedNotNull { i, element ->
            val line = Fields("Calendar line ${i + 1}", element as? JsonObject ?: return@mapIndexedNotNull null.also { problem("Calendar line ${i + 1} must be an object.") }, "date", "day", "session")
            val date = line.date("date")
            val day = line.needText("day")
            val id = line.needText("session")
            if (date != null && day != null && !day.startsWith(date.dayName(), ignoreCase = true)) problem("Calendar line ${i + 1}: $date is a ${date.dayName()}, not \"$day\".")
            if (id != null && id !in sessions) problem("Calendar line ${i + 1} uses the session \"$id\", which is not in \"sessions\".")
            if (date != null && start != null && date < start) problem("Calendar line ${i + 1}: $date is before the startDate, $start.")
            if (date != null && today.daysUntil(date) > MOST_WEEKS * 7) problem("Calendar line ${i + 1}: $date is more than $MOST_WEEKS weeks away.")
            sessions[id]?.let { s -> date?.let { s.copy(date = it) } }
        }
        if (problems.isNotEmpty() || name == null || start == null) return null
        // The conversation can take days, so some of the plan may be in the past by now.
        val (late, coming) = calendar.sortedBy { it.date }.partition { it.date < today }
        if (coming.isEmpty()) {
            problem("Every session is in the past. Today is $today.")
            return null
        }
        return NewPlan(name.take(60), f.text("summary"), maxOf(start, today), goal, coming, late.size, aims, milestones)
    }

    private fun goal(o: JsonObject): NewGoal? {
        val f = Fields("The goal", o, "race", "time", "date")
        val race = f.needText("race")
        val metres = races.firstOrNull { raceTitle(it).equals(race, ignoreCase = true) }
        if (race != null && metres == null) problem("The goal: \"race\" must be one of ${races.joinToString { "\"${raceTitle(it)}\"" }}.")
        val seconds = f.clock("time")
        val date = f.date("date")
        if (metres == null || seconds == null || date == null) return null
        if (seconds !in raceRange(metres)) problem("The goal: ${formatClock(seconds)} is not a likely time for a ${raceTitle(metres)}. Use \"mm:ss\" or \"h:mm:ss\".")
        if (date < today) problem("The goal: $date is in the past.")
        return NewGoal(metres, seconds, date)
    }

    private fun achievement(element: JsonElement, where: String, dated: Boolean = false): Pair<Achievement, LocalDate?>? {
        val o = element as? JsonObject ?: return null.also { problem("$where must be an object.") }
        val known = listOf("what", "time", "km", "hours", "perWeek", "weeks") + if (dated) listOf("date") else emptyList()
        val f = Fields(where, o, *known.toTypedArray())
        val date = if (dated) f.date("date") else null
        val what = f.needText("what") ?: return null
        val kind = Kind.entries.firstOrNull { it.label.equals(what, ignoreCase = true) || it.label.removePrefix("Fastest ").equals(what, ignoreCase = true) }
        if (kind == null) {
            problem("$where: \"what\" must be one of ${Kind.entries.joinToString { "\"${it.label}\"" }}, not \"$what\".")
            return null
        }
        fun need(key: String): Double? = if (f.has(key)) f.number(key, 0.0..1_000.0) else null.also { problem("$where needs \"$key\".") }
        val value = when {
            kind.timed -> f.clock("time")
            kind == Kind.WeekHours -> need("hours")?.let { (it * 60).roundToInt() }
            kind == Kind.Strength -> need("weeks")?.roundToInt()
            else -> need("km")?.let { (it * 1_000).roundToInt() }
        } ?: return null
        val perWeek = if (kind == Kind.Strength) need("perWeek")?.roundToInt() ?: return null else 0
        if (kind == Kind.Strength && perWeek !in 1..7) problem("$where: \"perWeek\" must be from 1 to 7.")
        val range = valueRange(kind)
        if (value !in range) problem("$where: the value for \"${kind.label}\" must be from ${formatBest(kind, range.first)} to ${formatBest(kind, range.last)}.")
        return Achievement(Track(kind, perWeek), value) to date
    }

    private fun session(element: JsonElement, number: Int): Pair<String, NewSession?>? {
        val o = element as? JsonObject ?: return null.also { problem("Session $number must be an object.") }
        val id = (o["id"] as? JsonPrimitive)?.content
        val f = Fields(if (id == null) "Session $number" else "Session \"$id\"", o, "id", "name", "sport", "note", "steps")
        f.needText("id")
        val name = f.needText("name")
        if (name != null && name.length > 60) problem("${f.where}: the name is too long. Use 40 characters at most.")
        val label = f.needText("sport")
        val sport = Sport.entries.firstOrNull { it.label.equals(label, ignoreCase = true) }
        if (label != null && sport == null) problem("${f.where}: \"sport\" must be ${Sport.entries.joinToString(" or ") { "\"${it.label}\"" }}.")
        if (id == null) return null
        val items = f.list("steps").mapIndexedNotNull { i, step -> if (sport == null) null else item(step, "${f.where}, step ${i + 1}", sport) }
        val steps = items.sumOf { if (it is Repeat) it.steps.size + 1 else 1 }
        if (steps > MOST_STEPS) problem("${f.where} has $steps steps, and the watch takes $MOST_STEPS at most.")
        return id to if (name == null || sport == null) null else NewSession(today, name, sport, items, f.text("note"))
    }

    private fun item(element: JsonElement, where: String, sport: Sport): Item? {
        val o = element as? JsonObject ?: return null.also { problem("$where must be an object.") }
        if ("repeat" !in o) return step(o, where, sport)
        val f = Fields(where, o, "repeat", "steps")
        val times = f.whole("repeat", 1..99)
        val steps = f.list("steps").mapIndexedNotNull { i, inner ->
            val at = "$where.${i + 1}"
            when {
                inner !is JsonObject -> null.also { problem("$at must be an object.") }
                "repeat" in inner -> null.also { problem("$at is a repeat inside a repeat, which is not possible.") }
                else -> step(inner, at, sport)
            }
        }
        return times?.let { Repeat(it, steps) }
    }

    private fun step(o: JsonObject, where: String, sport: Sport): Step? {
        val f = Fields(where, o, "type", "minutes", "seconds", "metres", "reps", "zone", "paceFast", "paceSlow", "kmhLow", "kmhHigh", "exercise", "kilos", "cue")
        val type = f.needText("type")
        val phase = Phase.entries.firstOrNull { it.name.equals(type, ignoreCase = true) }
        if (type != null && phase == null) problem("$where: \"type\" must be \"warmup\", \"work\", \"rest\" or \"cooldown\", not \"$type\".")

        val lengths = listOf("minutes", "seconds", "metres", "reps").filter(f::has)
        if (lengths.size != 1) problem("$where needs exactly one of \"minutes\", \"seconds\", \"metres\" and \"reps\".")
        val length = when (lengths.singleOrNull()) {
            "minutes" -> f.number("minutes", 0.1..600.0)?.let { Length.Seconds((it * 60).roundToInt()) }
            "seconds" -> f.whole("seconds", 5..36_000)?.let { Length.Seconds(it) }
            "metres" -> f.whole("metres", 10..300_000)?.let { Length.Metres(it) }
            "reps" -> f.whole("reps", 1..200)?.let { Length.Reps(it) }
            else -> null
        }
        if (f.has("reps") && sport != Sport.Strength) problem("$where: \"reps\" is for strength sessions only.")

        val pace = f.has("paceFast") || f.has("paceSlow")
        val kmh = f.has("kmhLow") || f.has("kmhHigh")
        if (listOf(f.has("zone"), pace, kmh).count { it } > 1) problem("$where has more than one target.")
        if (pace && sport != Sport.Run) problem("$where: pace is for running only.")
        if (kmh && sport != Sport.Ride) problem("$where: km/h is for cycling only.")
        val target = when {
            f.has("zone") -> f.whole("zone", 1..5)?.let { Target.HeartRateZone(it) }
            pace -> {
                val fast = f.clock("paceFast")
                val slow = f.clock("paceSlow")
                if (fast == null || slow == null) null
                else if (fast !in 120..900 || slow !in 120..900 || fast >= slow) null.also { problem("$where: \"paceFast\" must be a quicker time per kilometre than \"paceSlow\", both from \"2:00\" to \"15:00\".") }
                else Target.Speed(1_000_000 / slow, 1_000_000 / fast)
            }
            kmh -> {
                val low = f.number("kmhLow", 5.0..80.0)
                val high = f.number("kmhHigh", 5.0..80.0)
                if (low == null || high == null || low >= high) null.also { problem("$where needs both \"kmhLow\" and \"kmhHigh\", with the lower one first.") }
                else Target.Speed((low / 0.0036).roundToInt(), (high / 0.0036).roundToInt())
            }
            else -> null
        }

        val code = f.text("exercise")
        val exercise = Exercise.entries.firstOrNull { it.name.equals(code, ignoreCase = true) || it.label.equals(code, ignoreCase = true) }
        if (code != null && exercise == null) problem("$where: \"$code\" is not one of the exercise codes.")
        if (code != null && sport != Sport.Strength) problem("$where: exercises are for strength sessions only.")
        if (code == null && sport == Sport.Strength && phase == Phase.Work) problem("$where needs an \"exercise\".")
        val kilos = f.number("kilos", 0.5..200.0)
        if (kilos != null && code == null) problem("$where has \"kilos\" but no \"exercise\".")
        return if (phase == null || length == null) null else Step(phase, length, target, exercise, kilos, f.text("cue"))
    }
}

// --- Using the plan ---

/** The sessions that [new] would replace. */
fun replaced(plans: List<Plan>, new: NewPlan): List<Scheduled> =
    plans.flatMap { plan -> plan.workouts.map { Scheduled(plan, it) } }.filter { it.date >= new.start }

/** Keeps what was before the new plan, and puts the new one after it. */
fun withReview(plans: List<Plan>, new: NewPlan, id: Long, created: Long, easyPace: Int? = null): List<Plan> {
    val kept = plans.mapNotNull { plan ->
        val gone = plan.workouts.filter { plan.date(it) >= new.start }
        val left = plan.without(*gone.toTypedArray())
        when {
            gone.isEmpty() -> plan
            left.workouts.isEmpty() -> null
            // It ends with its last session, so that nothing more is added to it.
            else -> left.copy(
                spec = plan.spec.copy(weeks = minOf(plan.spec.weeks, left.workouts.maxOf { it.week } + 1)),
                about = "Replaced from ${new.start.short()}",
            )
        }
    }
    return kept + new.toPlan(id, created, easyPace)
}

/** Seconds per kilometre over the runs of the last weeks, to estimate how far a run by time goes. Null without any. */
fun easyPace(activities: List<Activity>, today: LocalDate): Int? {
    val runs = activities.filter { sportOf(it) == Sport.Run && it.start.date >= reviewStart(today) && (it.metres ?: 0.0) >= 1_000 && it.seconds != null }
    return if (runs.isEmpty()) null else (runs.sumOf { it.seconds!! } / runs.sumOf { it.metres!! } * 1_000).roundToInt().coerceIn(210, 900)
}

fun NewPlan.toPlan(id: Long, created: Long, easyPace: Int? = null): Plan {
    val monday = sessions.minOf { it.date }.monday()
    val weeks = monday.daysUntil(sessions.maxOf { it.date }) / 7 + 1
    // The totals are estimated the same way as in a plan for more hours.
    val sport = sessions.groupingBy { it.sport }.eachCount().maxBy { it.value }.key
    val spec = PlanSpec(name, sport, Goal.Hours, 0, 0, weeks, sessions.map { it.date.dayOfWeek.isoDayNumber }.toSet(), easyPace = easyPace)
    val workouts = sessions.sortedBy { it.date }.mapIndexed { i, s ->
        val (metres, seconds) = totals(s.items, s.sport, spec)
        Workout(i, monday.daysUntil(s.date) / 7, s.date.dayOfWeek.isoDayNumber, s.name, s.sport, s.items, (seconds / 60).roundToInt(), metres.roundToInt(), s.note)
    }
    return Plan(id, created, spec, monday, workouts, workouts.size, about = summary ?: "From a review")
}

/** Keeps the needs that the user set by hand, unless the distance changes. */
fun Goals.with(new: NewGoal): Goals {
    val old = race?.takeIf { it.metres == new.metres }
    val draft = if (old != null) draft(old).copy(seconds = new.seconds, date = new.date) else GoalDraft(new.metres, new.seconds, new.date)
    return copy(race = draft.goal)
}

fun Goals.changesTo(new: NewGoal?) = new != null && race?.let { NewGoal(it.metres, it.seconds, it.date) } != new

/** The goal, what it needs and the milestones from [new]. Milestones from before the new plan stay. */
fun Goals.with(new: NewPlan): Goals {
    val goals = if (new.goal != null && changesTo(new.goal)) with(new.goal) else this
    val aims = new.aims?.sortedWith(compareBy({ it.track.kind }, { it.track.perWeek }))
    val race = goals.race?.let { if (aims == null || aims.toSet() == it.needs.toSet()) it else it.copy(needs = aims) }
    val milestones = new.milestones?.let { coming -> (milestones.filter { it.date < new.start } + coming).distinct().sortedBy { it.date } }
    return goals.copy(race = race, milestones = milestones ?: goals.milestones)
}

/** Exercises in the plan that use a movement the user wants to avoid. */
fun toAvoid(new: NewPlan, profile: Profile): List<Exercise> = new.sessions
    .flatMap { s -> s.items.flatMap { if (it is Repeat) it.steps else listOf(it as Step) } }
    .mapNotNull { it.exercise }.distinct().filter { e -> e.facts.avoid.any { it in profile.avoid } }

/** Each week the new plan touches, with its minutes before and after. */
fun weeklyMinutes(plans: List<Plan>, new: Plan, after: List<Plan>): List<Triple<LocalDate, Int, Int>> {
    fun minutes(all: List<Plan>, monday: LocalDate) =
        all.sumOf { plan -> plan.workouts.filter { plan.date(it).monday() == monday }.sumOf { it.minutes } }
    return (0 until new.spec.weeks).map { new.start.plus(it * 7, DateTimeUnit.DAY) }.map { Triple(it, minutes(plans, it), minutes(after, it)) }
}
