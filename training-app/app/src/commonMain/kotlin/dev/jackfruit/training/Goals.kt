package dev.jackfruit.training

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.serialization.Serializable
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

const val HALF_METRES = 21_098
const val MARATHON_METRES = 42_195

enum class Group(val label: String) { Speed("Speed"), Endurance("Endurance"), Strength("Strength") }

/**
 * Something that achievements are measured in. The units depend on the kind: metres for distances, minutes for hours in a week,
 * seconds for fastest times and weeks for regular strength. [ladder] is the usual achievements, easiest first.
 */
enum class Kind(val label: String, val group: Group, val ladder: List<Int>, val metres: Int = 0) {
    Fastest1K("Fastest 1 km", Group.Speed, clocks(480, 420, 390, 360, 330, 300, 285, 270, 255, 240, 225, 210, 195, 180), 1_000),
    Fastest5K("Fastest 5K", Group.Speed, clocks(2400, 2100, 1800, 1650, 1500, 1440, 1380, 1320, 1260, 1200, 1170, 1140, 1080, 1020, 960, 900), 5_000),
    Fastest10K("Fastest 10K", Group.Speed, sixties(80, 70, 65, 60, 55, 50, 48, 46, 44, 42, 41, 40, 39, 38, 37, 36, 35, 34, 32, 30), 10_000),
    FastestHalf("Fastest half marathon", Group.Speed, sixties(180, 165, 150, 135, 120, 115, 110, 105, 100, 95, 90, 85, 80, 75, 70), HALF_METRES),
    FastestMarathon("Fastest marathon", Group.Speed, sixties(360, 330, 300, 285, 270, 255, 240, 225, 210, 195, 180, 170, 160, 150), MARATHON_METRES),
    LongestRun("Longest run", Group.Endurance, listOf(3, 5, 8, 10, 15, 20, 25, 30, 35, 40, 50).map { it * 1_000 }),
    WeekDistance("Running in a week", Group.Endurance, listOf(10, 15, 20, 30, 40, 50, 60, 70, 80, 100, 120).map { it * 1_000 }),
    WeekHours("Hours in a week", Group.Endurance, sixties(2, 3, 4, 5, 6, 7, 8, 10, 12, 15)),
    Strength("Strength", Group.Strength, listOf(2, 4, 8, 12, 16, 20, 26, 52));

    /** True when a smaller number is better. */
    val timed get() = metres > 0
}

private fun clocks(vararg seconds: Int) = seconds.toList()
private fun sixties(vararg values: Int) = values.map { it * 60 }

/** A [kind], with the sessions a week for regular strength. */
@Serializable
data class Track(val kind: Kind, val perWeek: Int = 0) {
    val label get() = if (kind == Kind.Strength) "Strength, ${times(perWeek)} a week" else kind.label
}

private fun times(n: Int) = when (n) { 1 -> "once"; 2 -> "twice"; else -> "$n times" }

/** Made when asked for: [Kind] uses functions in this file, so nothing here may need it while the file loads. */
val usualStrength get() = Track(Kind.Strength, 2)

@Serializable
data class Achievement(val track: Track, val value: Int)

/** A race to finish in under [seconds] by [date]. [needs] is what it takes, at most one for each track. */
@Serializable
data class RaceGoal(val metres: Int, val seconds: Int, val date: LocalDate, val needs: List<Achievement>)

/** An achievement to reach by [date], on the way to the goal. */
@Serializable
data class Milestone(val what: Achievement, val date: LocalDate)

/** [added] and [removed] are the user's changes to the usual achievements. [showPlans] also marks where the plans lead. */
@Serializable
data class Goals(
    val race: RaceGoal? = null, val added: List<Achievement> = emptyList(), val removed: List<Achievement> = emptyList(),
    val showPlans: Boolean = true, val milestones: List<Milestone> = emptyList(),
) {
    fun need(track: Track) = race?.needs?.firstOrNull { it.track == track }?.value

    fun adding(a: Achievement) = copy(added = (added - a) + a, removed = removed - a)

    fun removing(a: Achievement) = copy(added = added - a, removed = (removed - a) + a, milestones = milestones.filter { it.what != a })

    /** Puts [new] in the place of [old]. Without [old] it is added, and without [new] the old one goes. */
    fun replacing(old: Milestone?, new: Milestone?) = copy(milestones = (milestones.filter { it != old } + listOfNotNull(new)).sortedBy { it.date })
}

// --- Bests ---

/** The first day that [value] was reached. */
data class Record(val date: LocalDate, val value: Int)

/** Whether [value] is enough for the achievement [step]. A time has to be under it, not equal to it. */
fun Kind.meets(value: Int, step: Int) = if (timed) value < step else value >= step

private fun Kind.better(a: Int, b: Int) = if (timed) a < b else a > b

/** Every new best, oldest first. */
fun marks(track: Track, activities: List<Activity>): List<Record> {
    val kind = track.kind
    val sorted = activities.sortedBy { it.start }
    val runs = sorted.filter { sportOf(it) == Sport.Run }
    val all = when (kind) {
        Kind.LongestRun -> runs.mapNotNull { a -> a.metres?.let { Record(a.start.date, it.toInt()) } }
        Kind.WeekDistance -> weekTotals(runs) { it.metres ?: 0.0 }
        Kind.WeekHours -> weekTotals(sorted) { (it.seconds ?: 0.0) / 60 }
        Kind.Strength -> streaks(track.perWeek, sorted).map { Record(it.date, it.weeks) }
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

private class Streak(val monday: LocalDate, val date: LocalDate, val weeks: Int)

/** Each week with enough strength sessions, and how many of those there have been in a row. */
private fun streaks(perWeek: Int, activities: List<Activity>): List<Streak> {
    val found = mutableListOf<Streak>()
    activities.filter { sportOf(it) == Sport.Strength }.groupBy { it.start.date.monday() }.forEach { (monday, sessions) ->
        if (sessions.size < perWeek) return@forEach
        val before = found.lastOrNull()?.takeIf { it.monday == monday.minus(7, DateTimeUnit.DAY) }?.weeks ?: 0
        found += Streak(monday, sessions[perWeek - 1].start.date, before + 1)
    }
    return found
}

/** Weeks in a row up to now. This week does not break the run while there is still time for it. */
fun weeksInARow(track: Track, activities: List<Activity>, today: LocalDate): Int =
    streaks(track.perWeek, activities.sortedBy { it.start }).lastOrNull()
        ?.takeIf { it.monday >= today.monday().minus(7, DateTimeUnit.DAY) }?.weeks ?: 0

/** Such as "This week: 1 of 2 done". A week only counts once it has enough sessions, so this shows the ones on the way. */
fun strengthThisWeek(track: Track, activities: List<Activity>, today: LocalDate): String {
    val done = activities.count { sportOf(it) == Sport.Strength && it.start.date.monday() == today.monday() }
    return "This week: ${minOf(done, track.perWeek)} of ${track.perWeek} done"
}

// --- Bars ---

/**
 * One line on the goal page. [steps] is easiest first. [need] is what the goal asks for, if it does.
 * [plan] is the bests to come if the planned sessions are done.
 */
class GoalBar(val track: Track, val marks: List<Record>, val steps: List<Int>, val need: Int?, val plan: List<Record> = emptyList()) {
    private val kind = track.kind
    val best = marks.lastOrNull()?.value
    fun done(step: Int, value: Int? = best) = value != null && kind.meets(value, step)
    val inPlace = need != null && done(need)

    /** The next achievement, or null when everything is done. */
    val next = steps.firstOrNull { !done(it) }
    fun date(step: Int): LocalDate? = marks.firstOrNull { kind.meets(it.value, step) }?.date

    /** A plan that aims for 25:00 is enough for "under 25:00". */
    private fun aim(value: Int) = if (kind.timed) value - 1 else value
    fun plannedDate(step: Int): LocalDate? = plan.firstOrNull { kind.meets(aim(it.value), step) }?.date
    fun plannedFill(): List<Float> = plan.lastOrNull()?.let { fill(aim(it.value)) } ?: fill()

    /** The achievements marked on the bar, which ends at what the goal needs. The ones left out are far behind or between the next few and the goal. */
    val shown: List<Int> = run {
        val upTo = if (need == null) steps else steps.filter { it == need || kind.easier(it, need) }
        val done = upTo.filter { done(it) }
        val ahead = upTo.filterNot { done(it) }
        when {
            ahead.isEmpty() || need == null -> done.takeLast(2) + ahead.take(2)
            ahead.size <= 3 -> done.takeLast(2) + ahead
            else -> done.takeLast(2) + ahead.take(2) + ahead.last()
        }
    }

    /** How full each part of the bar is, from 0 to 1, for [value]. */
    fun fill(value: Int? = best): List<Float> = shown.mapIndexed { i, step ->
        val from = shown.getOrNull(i - 1)
        when {
            value == null -> 0f
            done(step, value) -> 1f
            from != null && !done(from, value) -> 0f
            from != null -> ((value - from).toFloat() / (step - from)).coerceIn(0f, 1f)
            kind.timed -> (step.toFloat() / value).coerceIn(0f, 1f)
            else -> (value.toFloat() / step).coerceIn(0f, 1f)
        }
    }
}

private fun Kind.easier(a: Int, than: Int) = if (timed) a > than else a < than

fun bar(track: Track, goals: Goals, activities: List<Activity>, planned: List<Activity> = emptyList()): GoalBar {
    val mine = (goals.added + goals.milestones.map { it.what }).filter { it.track == track }.map { it.value }
    val hidden = goals.removed.filter { it.track == track }.map { it.value }
    val steps = (track.kind.ladder - hidden.toSet() + mine + listOfNotNull(goals.need(track))).distinct()
    val done = marks(track, activities)
    val plan = if (planned.isEmpty()) emptyList() else marks(track, activities + planned).filter { new -> done.isEmpty() || track.kind.better(new.value, done.last().value) }
    return GoalBar(track, done, if (track.kind.timed) steps.sortedDescending() else steps.sorted(), goals.need(track), plan)
}

/** What the goal needs, then anything else that has a best or an achievement added by hand. Without a goal, the usual ones always show. */
fun bars(goals: Goals, activities: List<Activity>, planned: List<Activity> = emptyList()): List<GoalBar> {
    val usual = Kind.entries.map { if (it == Kind.Strength) usualStrength else Track(it) }
    val needed = goals.race?.needs.orEmpty().map { it.track }
    val added = (goals.added + goals.milestones.map { it.what }).map { it.track }
    return (needed + usual + added).distinct().map { bar(it, goals, activities, planned) }
        .filter { it.need != null || it.best != null || it.track in added || goals.race == null && it.track.kind != Kind.FastestMarathon }
        .sortedWith(compareBy({ it.track.kind }, { it.track.perWeek }))
}

/**
 * The sessions still to come, up to [until], as if they were done.
 * Only two promise a time: a plan's last session its target, and a run on the day of one of the [milestones] that milestone.
 */
fun asDone(
    scheduled: List<Scheduled>, activities: List<Activity>, today: LocalDate, until: LocalDate?, milestones: List<Milestone> = emptyList(),
): List<Activity> =
    stillPlanned(scheduled, activities, today).filter { until == null || it.date <= until }.map { s ->
        val spec = s.plan.spec
        val race = when (spec.raceMetres) { 21_100 -> HALF_METRES; 42_200 -> MARATHON_METRES; else -> spec.raceMetres }
        val aims = spec.goal == Goal.Time && s.workout.week == spec.weeks - 1 && s.workout.name.startsWith("Goal")
        val timed = milestones.filter { it.date == s.date && it.what.track.kind.timed && s.workout.sport == Sport.Run && s.workout.metres >= it.what.track.kind.metres }
            .associate { it.what.track.kind.metres to it.what.value }
        Activity(
            "planned", "", LocalDateTime(s.date, LocalTime(23, 59)), // after anything already done that day
            sport = when (s.workout.sport) { Sport.Run -> "RUNNING"; Sport.Ride -> "CYCLING"; Sport.Strength -> "STRENGTH_TRAINING" },
            metres = s.workout.metres.toDouble(), seconds = s.workout.minutes * 60.0, fastest = (timed + if (aims) mapOf(race to spec.target) else emptyMap()).ifEmpty { null },
        )
    }

/** A bar that grew when new activities came in. [reached] is the hardest new achievement. */
class Moved(val bar: GoalBar, val before: Int?, val reached: Int?)

fun moved(goals: Goals, before: List<Activity>, after: List<Activity>): List<Moved> = bars(goals, after).mapNotNull { bar ->
    val old = marks(bar.track, before).lastOrNull()?.value
    if (bar.best == null || bar.best == old) null
    else Moved(bar, old, bar.steps.lastOrNull { bar.done(it) && !bar.done(it, old) })
}

// --- Timeline ---

/** A milestone, or the race when [what] is null. */
class Stop(val what: Achievement?, val date: LocalDate, val done: Boolean) {
    val milestone get() = what?.let { Milestone(it, date) }
}

/** The way to the goal, from the start of the training for it to the last of [points]. */
class Timeline(val start: LocalDate, val points: List<Stop>) {
    /** The first one still to do, or the last when all are done. */
    val next = points.indexOfFirst { !it.done }.let { if (it < 0) points.lastIndex else it }

    /** Where each point goes, from 0 to 1. They follow the dates, but stay [gap] apart so that they do not overlap. */
    fun places(gap: Float): List<Float> {
        val room = minOf(gap, 1f / points.size)
        val places = points.map { share(it.date) }.toMutableList()
        for (i in places.indices) places[i] = maxOf(places[i], (if (i == 0) 0f else places[i - 1]) + room)
        for (i in places.indices.reversed()) places[i] = minOf(places[i], if (i == places.lastIndex) 1f else places[i + 1] - room)
        return places
    }

    /** How far the bar is filled on [today]. It reaches a point on its date, even when that point was moved a little. */
    fun filled(today: LocalDate, places: List<Float>): Float {
        val dates = listOf(start) + points.map { it.date }
        val at = listOf(0f) + places
        val from = dates.indexOfLast { it <= today }
        if (from < 0) return 0f
        if (from == dates.lastIndex) return 1f
        return at[from] + (at[from + 1] - at[from]) * dates[from].daysUntil(today) / dates[from].daysUntil(dates[from + 1])
    }

    private fun share(date: LocalDate) = start.daysUntil(date).toFloat() / start.daysUntil(points.last().date)
}

/** Null without a goal or milestones. It starts with the plans now running, and those that led straight into them. */
fun timeline(goals: Goals, activities: List<Activity>, plans: List<Plan>, today: LocalDate): Timeline? {
    val milestones = goals.milestones.map { Stop(it.what, it.date, bar(it.what.track, goals, activities).done(it.what.value)) }
    val race = goals.race?.let { Stop(null, it.date, bar(Track(raceKind(it.metres)), goals, activities).done(it.seconds)) }
    val points = (milestones + listOfNotNull(race)).sortedBy { it.date }
    if (points.isEmpty()) return null
    var start = today
    plans.sortedByDescending { it.end }.forEach { if (it.start < start && it.end >= start.minus(7, DateTimeUnit.DAY)) start = it.start }
    return Timeline(minOf(start, points.first().date.minus(7, DateTimeUnit.DAY)), points)
}

/** A few letters for under a point, such as "10K" or "16 km". */
fun shortName(a: Achievement): String = when (a.track.kind) {
    Kind.LongestRun, Kind.WeekDistance -> tenths(a.value)
    Kind.WeekHours -> "${formatMark(Kind.WeekHours, a.value, false)} h"
    Kind.Strength -> "${a.value} wk"
    Kind.Fastest1K -> "1 km"
    Kind.FastestHalf -> "Half"
    Kind.FastestMarathon -> "Full"
    else -> raceTitle(a.track.kind.metres)
}

// --- What a race needs ---

val races = listOf(5_000, 10_000, HALF_METRES, MARATHON_METRES)

fun raceKind(metres: Int) = Kind.entries.first { it.metres == metres }

fun raceStep(metres: Int) = when (metres) { MARATHON_METRES -> 300; HALF_METRES -> 60; else -> 30 }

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

/** What [metres] in [seconds] usually takes. Times come from [equivalent]. Distances are rules of thumb. */
fun suggestedNeeds(metres: Int, seconds: Int): List<Achievement> {
    fun time(kind: Kind, step: Int) =
        Achievement(Track(kind), (equivalent(seconds, metres, kind.metres) / step).roundToInt() * step)
    /** The first distance whose time limit in minutes is not beaten by the target. */
    fun byTime(vararg limits: Pair<Int, Int>, otherwise: Int) = (limits.firstOrNull { seconds <= it.first * 60 }?.second ?: otherwise) * 1_000
    val times = when (metres) {
        5_000 -> listOf(time(Kind.Fastest1K, 5))
        10_000 -> listOf(time(Kind.Fastest5K, 30))
        HALF_METRES -> listOf(time(Kind.Fastest5K, 30), time(Kind.Fastest10K, 30))
        else -> listOf(time(Kind.Fastest5K, 30), time(Kind.Fastest10K, 30), time(Kind.FastestHalf, 60))
    }
    val longest = when (metres) { 5_000 -> 8; 10_000 -> 14; HALF_METRES -> 18; else -> 32 } * 1_000
    val week = when (metres) {
        5_000 -> byTime(20 to 40, 25 to 30, 30 to 20, otherwise = 15)
        10_000 -> byTime(40 to 50, 50 to 35, 60 to 25, otherwise = 20)
        HALF_METRES -> byTime(90 to 60, 105 to 45, 120 to 35, otherwise = 25)
        else -> byTime(180 to 80, 210 to 65, 240 to 50, otherwise = 40)
    }
    return times + Achievement(Track(Kind.LongestRun), longest) + Achievement(Track(Kind.WeekDistance), week) + Achievement(usualStrength, 4)
}

/** The race time that the longest shorter race best points to, or null without one. */
fun prediction(metres: Int, activities: List<Activity>): Int? = Kind.entries
    .filter { it.metres in 5_000..<metres }.sortedByDescending { it.metres }
    .firstNotNullOfOrNull { kind -> marks(Track(kind), activities).lastOrNull()?.let { equivalent(it.value, kind.metres, metres).roundToInt() } }

/** A target a little faster than now, or a common one when there is nothing to go on. */
fun startingTarget(metres: Int, activities: List<Activity>): Int {
    val now = marks(Track(raceKind(metres)), activities).lastOrNull()?.value ?: prediction(metres, activities)
    val step = raceStep(metres)
    val target = if (now != null) floor(now * 0.98 / step).toInt() * step
    else when (metres) { 5_000 -> 30; 10_000 -> 60; HALF_METRES -> 120; else -> 240 } * 60
    return target.coerceIn(raceRange(metres))
}

/** A goal being set. [changed] holds what the user picked instead of the suggestion, and any needs they added. */
data class GoalDraft(
    val metres: Int, val seconds: Int, val date: LocalDate, val editing: Boolean = false,
    val changed: Map<Track, Int> = emptyMap(), val off: Set<Track> = emptySet(),
) {
    val lines: List<Achievement> get() {
        val suggested = suggestedNeeds(metres, seconds)
        val extra = changed.filterKeys { track -> suggested.none { it.track == track } && track.kind.metres < metres }
        return (suggested.map { Achievement(it.track, changed[it.track] ?: it.value) } + extra.map { Achievement(it.key, it.value) })
            .sortedWith(compareBy({ it.track.kind }, { it.track.perWeek }))
    }
    val goal get() = RaceGoal(metres, seconds, date, lines.filter { it.track !in off })
}

fun draft(goal: RaceGoal): GoalDraft {
    val suggested = suggestedNeeds(goal.metres, goal.seconds)
    return GoalDraft(
        goal.metres, goal.seconds, goal.date, editing = true,
        changed = goal.needs.filter { it !in suggested }.associate { it.track to it.value },
        off = suggested.map { it.track }.filter { track -> goal.needs.none { it.track == track } }.toSet(),
    )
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
private fun weeks(n: Int) = if (n == 1) "1 week" else "$n weeks"
private fun clock(seconds: Int) = if (seconds >= 3600 && seconds % 60 == 0) formatClock(seconds).removeSuffix(":00") else formatClock(seconds)

/** Only the long races leave out the seconds, as "1:10" for a 10K would look like minutes. */
private fun clock(kind: Kind, seconds: Int) = if (kind.metres >= HALF_METRES) clock(seconds) else formatClock(seconds)

/** A best, such as "41:35", "24.3 km" or "6 weeks". */
fun formatBest(kind: Kind, value: Int) = when {
    kind.timed -> formatClock(value)
    kind == Kind.WeekHours -> formatHours(value)
    kind == Kind.Strength -> weeks(value)
    else -> tenths(value)
}

/** An achievement, such as "Sub 40:00" or "25 km". */
fun formatStep(kind: Kind, value: Int) = if (kind.timed) "Sub ${clock(kind, value)}" else formatBest(kind, value)

/** A whole phrase, such as "10K in under 1:05:00". */
fun describe(a: Achievement): String = when (a.track.kind) {
    Kind.LongestRun -> "${tenths(a.value)} in one run"
    Kind.WeekDistance -> "${tenths(a.value)} of running in a week"
    Kind.WeekHours -> "${formatHours(a.value)} of training in a week"
    Kind.Strength -> "Strength ${times(a.track.perWeek)} a week for ${weeks(a.value)}"
    else -> "${a.track.kind.label.removePrefix("Fastest ").replaceFirstChar { it.uppercase() }} in under ${formatClock(a.value)}"
}

/** The same under a bar, where only the last one has room for its unit. */
fun formatMark(kind: Kind, value: Int, last: Boolean) = when {
    kind.timed -> clock(kind, value)
    last -> formatBest(kind, value)
    kind == Kind.WeekHours -> if (value % 60 == 0) "${value / 60}" else "${(value / 6.0).roundToInt() / 10.0}"
    kind == Kind.Strength -> "$value"
    else -> tenths(value).removeSuffix(" km")
}

/** How far [value] is from [step], such as "35 s to go". */
fun formatGap(kind: Kind, value: Int, step: Int): String = when {
    // One second more, as the time has to be under the step.
    kind.timed -> (value - step + 1).let { if (it < 60) "$it s" else formatClock(it) }
    kind == Kind.WeekHours -> formatHours(step - value)
    kind == Kind.Strength -> weeks(step - value)
    else -> formatKm((step - value + 99) / 100 * 100)
} + " to go"

fun formatGain(kind: Kind, before: Int?, now: Int): String = when {
    before == null -> "First one"
    kind.timed -> (before - now).let { if (it < 60) "$it s faster" else "${formatClock(it)} faster" }
    kind == Kind.WeekHours -> "${formatHours(now - before)} more"
    kind == Kind.Strength -> "${weeks(now - before)} more"
    kind == Kind.LongestRun -> "${gain(now - before)} further"
    else -> "${gain(now - before)} more"
}

private fun gain(metres: Int) = if (metres < 100) "$metres m" else tenths(metres)

fun raceTitle(metres: Int) = when (metres) { HALF_METRES -> "Half marathon"; MARATHON_METRES -> "Marathon"; else -> "${metres / 1000}K" }

/** Such as "Sub-3 marathon" or "Sub-25 5K". */
fun goalTitle(goal: RaceGoal): String {
    val time = when {
        goal.seconds % 3600 == 0 -> "${goal.seconds / 3600}"
        goal.seconds < 3600 && goal.seconds % 60 == 0 -> "${goal.seconds / 60}"
        else -> clock(goal.seconds)
    }
    return "Sub-$time ${raceTitle(goal.metres).let { if (goal.metres > 10_000) it.lowercase() else it }}"
}

/** How much each tap changes an achievement. */
fun valueStep(kind: Kind) = when (kind) {
    Kind.Fastest1K, Kind.Fastest5K -> 5
    Kind.Fastest10K -> 15
    Kind.FastestHalf, Kind.FastestMarathon -> 60
    Kind.LongestRun -> 1_000
    Kind.WeekDistance -> 5_000
    Kind.WeekHours -> 30
    Kind.Strength -> 1
}

fun valueRange(kind: Kind) = when (kind) {
    Kind.LongestRun -> 1_000..100_000
    Kind.WeekDistance -> 5_000..250_000
    Kind.WeekHours -> 30..2_400
    Kind.Strength -> 2..104
    Kind.Fastest1K -> 150..600
    else -> raceRange(kind.metres)
}
