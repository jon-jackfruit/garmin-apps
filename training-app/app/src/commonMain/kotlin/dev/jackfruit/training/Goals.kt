package dev.jackfruit.training

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.minus
import kotlinx.serialization.Serializable
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

const val HALF_METRES = 21_098
const val MARATHON_METRES = 42_195

/**
 * Something that progress is measured in. The units depend on the kind: seconds for fastest times over [metres],
 * metres for distances, minutes for hours in a week and a count for strength sessions.
 */
enum class Kind(val label: String, val metres: Int = 0) {
    Fastest1K("Fastest 1 km", 1_000),
    Fastest5K("Fastest 5K", 5_000),
    Fastest10K("Fastest 10K", 10_000),
    FastestHalf("Fastest half marathon", HALF_METRES),
    FastestMarathon("Fastest marathon", MARATHON_METRES),
    LongestRun("Longest run"),
    WeekDistance("Running in a week"),
    WeekHours("Hours in a week"),
    Strength("Strength");

    /** True when a smaller number is better. */
    val timed get() = metres > 0
}

/** A race to finish in under [seconds] on [date]. It is the only goal that is saved: everything on the way to it comes from the plans. */
@Serializable
data class RaceGoal(val metres: Int, val seconds: Int, val date: LocalDate)

// --- Bests ---

/** The day that [value] was reached, or is planned for. */
data class Record(val date: LocalDate, val value: Int)

/**
 * Whether [value] is enough for [step]. A time has to be under it, not equal to it.
 * Distances and hours can be 5% short, as the length of a planned session is often an estimate.
 */
fun Kind.meets(value: Int, step: Int) = if (timed) value < step else if (this == Kind.Strength) value >= step else value * 20L >= step * 19L

private fun Kind.better(a: Int, b: Int) = if (timed) a < b else a > b

/** Every new best, oldest first. */
fun marks(kind: Kind, activities: List<Activity>): List<Record> {
    val sorted = activities.sortedBy { it.start }
    val runs = sorted.filter { sportOf(it) == Sport.Run }
    val all = when (kind) {
        Kind.LongestRun -> runs.mapNotNull { a -> a.metres?.let { Record(a.start.date, it.toInt()) } }
        Kind.WeekDistance -> weekTotals(runs) { it.metres ?: 0.0 }
        Kind.WeekHours -> weekTotals(sorted) { (it.seconds ?: 0.0) / 60 }
        Kind.Strength -> sorted.filter { sportOf(it) == Sport.Strength }.mapIndexed { i, a -> Record(a.start.date, i + 1) }
        else -> runs.mapNotNull { a -> a.fastest?.get(kind.metres)?.let { Record(a.start.date, it) } }
    }
    val bests = mutableListOf<Record>()
    all.forEach { if (it.value > 0 && (bests.isEmpty() || kind.better(it.value, bests.last().value))) bests += it }
    return bests
}

/** The total so far in the week, after each activity. */
private fun weekTotals(activities: List<Activity>, of: (Activity) -> Double) =
    activities.groupBy { it.start.date.monday() }.values.flatMap { week ->
        var total = 0.0
        week.map { total += of(it); Record(it.start.date, floor(total + 0.001).toInt()) }
    }

// --- What the plans lead to ---

/** The plans now running, up to the [race]. [sessions] is all that they hold, as if it was done, and [done] is what really was since [start]. */
class Course(val start: LocalDate, val sessions: List<Activity>, val done: List<Activity>, val race: RaceGoal?)

/** Null without a plan. It starts with the plans now running, and those that led straight into them. */
fun course(plans: List<Plan>, goal: RaceGoal?, activities: List<Activity>, today: LocalDate): Course? {
    // A plan stays for a week after it ends.
    var start = plans.filter { it.workouts.isNotEmpty() && it.end >= today.minus(7, DateTimeUnit.DAY) }.minOfOrNull { it.start } ?: return null
    plans.sortedByDescending { it.end }.forEach { if (it.start < start && it.end >= start.minus(7, DateTimeUnit.DAY)) start = it.start }
    val race = goal?.takeIf { it.date >= start }
    val sessions = plans.flatMap { plan -> plan.workouts.map { Scheduled(plan, it) } }.filter { it.date >= start && (race == null || it.date <= race.date) }
    val raceDay = race?.let { planned(it.date, Sport.Run, null, null, Aim(it.metres, it.seconds)) }
    return Course(start, sessions.map { s -> s.workout.let { planned(s.date, it.sport, it.metres, it.minutes, it.aim) } } + listOfNotNull(raceDay), activities.filter { it.start.date >= start }, race)
}

private fun planned(date: LocalDate, sport: Sport, metres: Int?, minutes: Int?, aim: Aim?) = Activity(
    "planned", "", LocalDateTime(date, LocalTime(12, 0)),
    sport = when (sport) { Sport.Run -> "RUNNING"; Sport.Ride -> "CYCLING"; Sport.Strength -> "STRENGTH_TRAINING" },
    metres = metres?.toDouble(), seconds = minutes?.times(60.0), fastest = aim?.let { mapOf(it.metres to it.seconds) },
)

/** Each week of [sessions] that goes further than the ones before it, in round numbers. */
fun steps(kind: Kind, sessions: List<Activity>): List<Record> {
    val unit = when (kind) { Kind.LongestRun -> 500; Kind.WeekDistance -> 1_000; Kind.WeekHours -> 5; else -> 1 }
    return marks(kind, sessions).map { it.copy(value = it.value / unit * unit) }.filter { it.value > 0 }
        .groupBy { it.date.monday() }.values.map { it.last() }.distinctBy { it.value }
}

/** One line on the goal page. [best] is over all the history, but [steps] only count what was done since the plans began. */
class GoalBar(val kind: Kind, val best: Record?, private val since: List<Record>, val steps: List<Record>) {
    /** When [step] was reached, or null. */
    fun date(step: Record): LocalDate? = since.firstOrNull { kind.meets(it.value, step.value) }?.date
    fun done(step: Record) = date(step) != null
    val next = steps.firstOrNull { !done(it) }
}

private fun bar(kind: Kind, course: Course?, activities: List<Activity>): GoalBar {
    val since = course?.let { marks(kind, it.done) }.orEmpty()
    // Strength is a count, so it has no best from before.
    val best = if (kind == Kind.Strength) since else marks(kind, activities)
    return GoalBar(kind, best.lastOrNull(), since, course?.let { steps(kind, it.sessions) }.orEmpty())
}

/** Everything that has a best or a step. */
fun bars(course: Course?, activities: List<Activity>): List<GoalBar> =
    Kind.entries.map { bar(it, course, activities) }.filter { it.best != null || it.steps.isNotEmpty() }

/** A week of the plans, and the main thing to achieve in it. [doneOn] is when that was reached, counting only what was done that week. */
class Week(val monday: LocalDate, val kind: Kind, val goal: Record, val doneOn: LocalDate?, val lighter: Boolean = false, val race: Boolean = false)

/** Most important first, for when a week has more than one. */
private val importance = Kind.entries.filter { it.timed }.asReversed() + listOf(Kind.LongestRun, Kind.WeekDistance, Kind.WeekHours)

fun weeks(course: Course): List<Week> {
    val bars = importance.map { bar(it, course, course.done) }
    return course.sessions.groupBy { it.start.date.monday() }.entries.sortedBy { it.key }.mapNotNull { (monday, sessions) ->
        val done = course.done.filter { it.start.date.monday() == monday }
        fun doneOn(kind: Kind, goal: Record) = marks(kind, done).firstOrNull { kind.meets(it.value, goal.value) }?.date
        val race = course.race?.takeIf { it.date.monday() == monday }
        val bar = if (race != null) bars.first { it.kind == raceKind(race.metres) } else bars.firstOrNull { b -> b.steps.any { it.date.monday() == monday } }
        if (bar != null) {
            val goal = race?.let { Record(it.date, it.seconds) } ?: bar.steps.last { it.date.monday() == monday }
            Week(monday, bar.kind, goal, doneOn(bar.kind, goal), race = race != null)
        } else {
            // Nothing new, so the aim is only to do the week.
            val goal = steps(Kind.WeekHours, sessions).lastOrNull() ?: return@mapNotNull null
            Week(monday, Kind.WeekHours, goal, doneOn(Kind.WeekHours, goal), lighter = true)
        }
    }
}

/** A bar that grew when new activities came in. [before] is the best until then, and [steps] are the ones just reached. */
class Moved(val bar: GoalBar, val before: Int?, val steps: List<Record>)

fun moved(before: List<GoalBar>, after: List<GoalBar>): List<Moved> = after.mapNotNull { bar ->
    val old = before.firstOrNull { it.kind == bar.kind }
    val steps = bar.steps.filter { bar.done(it) && old?.done(it) != true }
    if (steps.isEmpty() && bar.best?.value == old?.best?.value) null else Moved(bar, old?.best?.value, steps)
}

// --- Races ---

val races = listOf(5_000, 10_000, HALF_METRES, MARATHON_METRES)

fun raceKind(metres: Int) = Kind.entries.first { it.metres == metres }

fun raceStep(metres: Int) = when (metres) { MARATHON_METRES -> 300; HALF_METRES -> 60; 1_000 -> 5; else -> 30 }

/** About 2:30 to 10 minutes a kilometre. */
fun raceRange(metres: Int): IntRange {
    val step = raceStep(metres)
    return (metres * 0.15 / step).roundToInt() * step..(metres * 0.6 / step).roundToInt() * step
}

/**
 * Riegel's formula: the same effort over another distance. It suits recreational runners up to a half marathon.
 * Over a marathon about half of them are 10 minutes or more slower than it says (Vickers and Vertosick, 2016).
 */
fun equivalent(seconds: Int, from: Int, to: Int) = seconds * (to.toDouble() / from).pow(1.06)

/** The race time that the longest shorter race best points to, or null without one. */
fun prediction(metres: Int, activities: List<Activity>): Int? = Kind.entries
    .filter { it.metres in 5_000..<metres }.sortedByDescending { it.metres }
    .firstNotNullOfOrNull { kind -> marks(kind, activities).lastOrNull()?.let { equivalent(it.value, kind.metres, metres).roundToInt() } }

/** A target a little faster than now, or a common one when there is nothing to go on. */
fun startingTarget(metres: Int, activities: List<Activity>): Int {
    val now = marks(raceKind(metres), activities).lastOrNull()?.value ?: prediction(metres, activities)
    val step = raceStep(metres)
    val target = if (now != null) floor(now * 0.98 / step).toInt() * step
    else when (metres) { 1_000 -> 5; 5_000 -> 30; 10_000 -> 60; HALF_METRES -> 120; else -> 240 } * 60
    return target.coerceIn(raceRange(metres))
}

// --- Fastest times inside a run ---

/** Runs saved before fastest times or laps were read. They are read again if they are still on the watch. */
fun needsReading(a: Activity) = (a.fastest == null || a.laps == null) && sportOf(a) == Sport.Run && (a.metres ?: 0.0) >= 1_000

/** A point in a run: seconds since the start and metres so far. */
class Moment(val seconds: Double, val metres: Double)

/** The least time taken over each race distance, anywhere in the run. Pauses count. Skips places where the distance jumps faster than anyone runs. */
fun fastest(points: List<Moment>): Map<Int, Int> {
    val pieces = mutableListOf(mutableListOf<Moment>())
    points.forEach { p ->
        val last = pieces.last().lastOrNull()
        if (last != null && (p.seconds <= last.seconds || p.metres < last.metres)) return@forEach
        if (last != null && (p.metres - last.metres) / (p.seconds - last.seconds) > 12) pieces += mutableListOf<Moment>()
        pieces.last() += p
    }
    return Kind.entries.filter { it.timed }.mapNotNull { kind ->
        pieces.mapNotNull { fastest(it, kind.metres.toDouble()) }.minOrNull()?.let { kind.metres to it.toInt() }
    }.toMap()
}

private fun fastest(points: List<Moment>, metres: Double): Double? {
    var best: Double? = null
    var first = 0
    for (last in points.indices) {
        val end = points[last]
        while (first + 1 < last && end.metres - points[first + 1].metres >= metres) first++
        if (end.metres - points[first].metres < metres) continue
        // The stretch starts somewhere between this point and the next.
        val a = points[first]
        val b = points[first + 1]
        val covered = b.metres - a.metres
        val start = if (covered <= 0) b.seconds else a.seconds + (b.seconds - a.seconds) * (end.metres - metres - a.metres) / covered
        val taken = end.seconds - start
        if (best == null || taken < best) best = taken
    }
    return best
}

// --- Words ---

private fun tenths(metres: Int) = formatKm(metres / 100 * 100)
private fun clock(seconds: Int) = if (seconds >= 3600 && seconds % 60 == 0) formatClock(seconds).removeSuffix(":00") else formatClock(seconds)

/** A best, such as "41:35", "24.3 km" or "6 sessions". */
fun formatBest(kind: Kind, value: Int) = when {
    kind.timed -> formatClock(value)
    kind == Kind.WeekHours -> formatHours(value)
    kind == Kind.Strength -> if (value == 1) "1 session" else "$value sessions"
    else -> tenths(value)
}

/** A step, such as "Sub 40:00" or "25 km". Only the long races leave out the seconds, as "1:10" for a 10K would look like minutes. */
fun formatStep(kind: Kind, value: Int) =
    if (kind.timed) "Sub ${if (kind.metres >= HALF_METRES) clock(value) else formatClock(value)}" else formatBest(kind, value)

/** A whole phrase, such as "10K in under 1:05:00". */
fun describe(kind: Kind, value: Int): String = when (kind) {
    Kind.LongestRun -> "${tenths(value)} in one run"
    Kind.WeekDistance -> "${tenths(value)} of running in a week"
    Kind.WeekHours -> "${formatHours(value)} of training in a week"
    Kind.Strength -> "$value strength sessions"
    else -> "${raceTitle(kind.metres)} in under ${formatClock(value)}"
}

/** Such as "Aim: 10K in under 1:05:00". */
fun describe(aim: Aim) = "Aim: ${describe(raceKind(aim.metres), aim.seconds)}"

fun describe(week: Week) = if (week.lighter) "An easier week, ${formatHours(week.goal.value)} of training" else describe(week.kind, week.goal.value)

fun formatGain(kind: Kind, before: Int?, now: Int): String = when {
    before == null -> "First one"
    kind.timed -> (before - now).let { if (it < 60) "$it s faster" else "${formatClock(it)} faster" }
    kind == Kind.WeekHours -> "${formatHours(now - before)} more"
    kind == Kind.Strength -> "${now - before} more"
    kind == Kind.LongestRun -> "${gain(now - before)} further"
    else -> "${gain(now - before)} more"
}

private fun gain(metres: Int) = if (metres < 100) "$metres m" else tenths(metres)

fun raceTitle(metres: Int) = when (metres) { 1_000 -> "1 km"; HALF_METRES -> "Half marathon"; MARATHON_METRES -> "Marathon"; else -> "${metres / 1000}K" }

/** Such as "Sub-3 marathon" or "Sub-25 5K". */
fun goalTitle(goal: RaceGoal): String {
    val time = when {
        goal.seconds % 3600 == 0 -> "${goal.seconds / 3600}"
        goal.seconds < 3600 && goal.seconds % 60 == 0 -> "${goal.seconds / 60}"
        else -> clock(goal.seconds)
    }
    return "Sub-$time ${raceTitle(goal.metres).let { if (goal.metres > 10_000) it.lowercase() else it }}"
}
