package dev.jackfruit.training

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Plans people commonly follow, as starting points to adjust. */
val standardPlans: List<PlanSpec> = listOf(
    PlanSpec("First 5K", Sport.Run, Goal.Distance, 2_500, 5_000, 10, setOf(2, 4, 7)),
    PlanSpec("5K to 10K", Sport.Run, Goal.Distance, 5_000, 10_000, 10, setOf(2, 4, 7)),
    PlanSpec("10K to half marathon", Sport.Run, Goal.Distance, 10_000, 21_100, 12, setOf(2, 4, 5, 7)),
    PlanSpec("Faster 5K", Sport.Run, Goal.Time, 28 * 60, 26 * 60 + 30, 8, setOf(2, 4, 5, 7), 5_000),
    PlanSpec("Faster 10K", Sport.Run, Goal.Time, 60 * 60, 57 * 60, 10, setOf(2, 4, 5, 7), 10_000),
    PlanSpec("More running", Sport.Run, Goal.Hours, 120, 210, 8, setOf(2, 4, 5, 7)),
    PlanSpec("Ride further", Sport.Ride, Goal.Distance, 30_000, 60_000, 10, setOf(2, 4, 7)),
    PlanSpec("100 km ride", Sport.Ride, Goal.Distance, 50_000, 100_000, 12, setOf(2, 4, 7)),
    PlanSpec("Faster 40 km", Sport.Ride, Goal.Time, 105 * 60, 99 * 60, 10, setOf(2, 4, 7), 40_000),
    PlanSpec("More cycling", Sport.Ride, Goal.Hours, 180, 330, 8, setOf(2, 4, 6, 7)),
    PlanSpec("Start strength", Sport.Strength, Goal.Hours, 60, 105, 8, setOf(1, 5)),
    PlanSpec("More strength", Sport.Strength, Goal.Hours, 120, 210, 8, setOf(1, 3, 5)),
)

val planWeeks = 4..20

fun minDays(sport: Sport) = if (sport == Sport.Strength) 1 else 2
const val MAX_DAYS = 6

fun raceDistances(sport: Sport) =
    if (sport == Sport.Run) listOf(5_000, 10_000, 21_100, 42_200) else listOf(20_000, 40_000, 100_000)

/** The values a plan can start or end at, for its sport and goal. */
fun valueRange(sport: Sport, goal: Goal, raceMetres: Int): IntRange = when (goal) {
    Goal.Distance -> if (sport == Sport.Run) 1_000..50_000 else 5_000..200_000
    Goal.Hours -> if (sport == Sport.Strength) 30..480 else 60..900
    Goal.Time -> (raceMetres * (if (sport == Sport.Run) 0.17 else 0.08)).toInt()..(raceMetres * (if (sport == Sport.Run) 0.6 else 0.3)).toInt()
}

fun valueStep(sport: Sport, goal: Goal, raceMetres: Int): Int = when (goal) {
    Goal.Distance -> if (sport == Sport.Run) 500 else 5_000
    Goal.Hours -> 15
    Goal.Time -> if (raceMetres <= 10_000) 15 else 60
}

/** Null when the plan can be built. Otherwise what to change. */
fun problem(s: PlanSpec): String? = when {
    s.goal == Goal.Time && s.target >= s.current -> "Set a target time faster than your current time."
    s.goal != Goal.Time && s.target <= s.current -> "Set a target higher than where you are now."
    s.days.size < minDays(s.sport) -> "Pick at least ${minDays(s.sport)} training ${if (minDays(s.sport) == 1) "day" else "days"}."
    s.days.size > MAX_DAYS -> "Keep at least one rest day."
    s.goal == Goal.Hours && s.current < 20 * s.days.size -> "That is under 20 minutes a session. Pick fewer days."
    s.goal == Goal.Hours && s.sport == Sport.Strength && s.target > 90 * s.days.size -> "That is over 90 minutes a session. Pick more days."
    else -> null
}

/** A plan that is allowed but climbs quickly. */
fun caution(s: PlanSpec): String? {
    if (problem(s) != null) return null
    if (s.goal == Goal.Time) {
        val gain = 100.0 * (s.current - s.target) / s.current
        return if (gain / s.weeks > 1.0) "That is a big jump in speed for ${s.weeks} weeks. More weeks would be more realistic." else null
    }
    val weekly = (100 * ((s.target.toDouble() / s.current).pow(1.0 / (s.weeks - 1)) - 1)).roundToInt()
    return if (weekly > 10) "This grows by about $weekly% a week. A common rule of thumb is 10%, so consider more weeks." else null
}

fun buildWorkouts(spec: PlanSpec): List<Workout> {
    require(problem(spec) == null) { problem(spec)!! }
    val days = spec.days.sorted()
    return (0 until spec.weeks).flatMap { week ->
        val sessions = when {
            spec.sport == Sport.Strength -> strengthWeek(spec, week, days.size)
            spec.goal == Goal.Distance -> distanceWeek(spec, week, days.size)
            spec.goal == Goal.Time -> timeWeek(spec, week, days.size)
            else -> hoursWeek(spec, week, days.size)
        }
        sessions.zip(days) { session, day -> session to (week to day) }
    }.mapIndexed { id, (session, at) ->
        val (metres, seconds) = totals(session.items, spec.sport, spec)
        Workout(id, at.first, at.second, session.name, spec.sport, session.items, (seconds / 60.0).roundToInt(), metres.roundToInt(), aim = session.aim)
    }
}

private class Session(val name: String, val items: List<Item>, val aim: Aim? = null)

/** Plans use round numbers for the long races. */
fun exactRace(metres: Int) = when (metres) { 21_100 -> HALF_METRES; 42_200 -> MARATHON_METRES; else -> metres }

// --- Building blocks ---

private fun Goal.isEvent() = this != Goal.Hours

/** Every fourth week is lighter, except near the end of the plan. */
private fun isRecovery(spec: PlanSpec, week: Int) = week % 4 == 3 && week < spec.weeks - (if (spec.goal.isEvent()) 2 else 1)

private fun between(from: Number, to: Number, fraction: Double) =
    from.toDouble() + (to.toDouble() - from.toDouble()) * fraction.coerceIn(0.0, 1.0)

private fun roundTo(value: Double, step: Int) = max(step, (value / step).roundToInt() * step)

private fun roundDistance(sport: Sport, metres: Double) = roundTo(metres, if (sport == Sport.Run) 500 else 1_000)

fun formatKm(metres: Int): String {
    val tenths = (metres / 100.0).roundToInt()
    return if (tenths % 10 == 0) "${tenths / 10} km" else "${tenths / 10}.${tenths % 10} km"
}

private fun Sport.word() = if (this == Sport.Run) "run" else "ride"

internal fun zone(n: Int) = Target.HeartRateZone(n)
internal fun minutes(n: Int) = Length.Seconds(n * 60)
internal fun warmUp(mins: Int) = Step(Phase.WarmUp, minutes(mins), zone(2))
internal fun coolDown(mins: Int) = Step(Phase.CoolDown, minutes(mins), zone(1))
internal fun speed(metresPerSecond: Double, margin: Double = 0.03) =
    Target.Speed((metresPerSecond * (1 - margin) * 1000).roundToInt(), (metresPerSecond * (1 + margin) * 1000).roundToInt())

private fun easy(sport: Sport, metres: Int) =
    Session("Easy ${sport.word()} ${formatKm(metres)}", listOf(Step(Phase.Work, Length.Metres(metres), zone(2))))

private fun long(sport: Sport, metres: Int) =
    Session("Long ${sport.word()} ${formatKm(metres)}", listOf(Step(Phase.Work, Length.Metres(metres), zone(2))))

private fun tempo(sport: Sport, reps: Int): Session {
    val mins = if (sport == Sport.Run) 5 else 8
    val block = Repeat(reps, listOf(Step(Phase.Work, minutes(mins), zone(4)), Step(Phase.Rest, minutes(2), zone(1))))
    return Session("Tempo ${reps}x$mins min", listOf(warmUp(10), block, coolDown(5)))
}

/**
 * Puts the hard sessions on days that are not next to each other in the list, and the long one last.
 * [hard] has one or two sessions, and with only a few days they take turns by week.
 */
private fun arrange(week: Int, days: Int, hard: List<Session>, easy: Session, last: Session): List<Session> = when {
    days == 2 -> listOf(if (hard.size > 1 || week % 2 == 0) hard[week % hard.size] else easy, last)
    days == 3 -> if (hard.size > 1) listOf(hard[0], hard[1], last) else listOf(hard[0], easy, last)
    hard.size == 1 -> listOf(easy, hard[0]) + List(days - 3) { easy } + last
    days == 4 -> listOf(hard[0], easy, hard[1], last)
    else -> listOf(easy, hard[0], easy, hard[1]) + List(days - 5) { easy } + last
}

// --- Go further ---

private fun distanceWeek(spec: PlanSpec, week: Int, days: Int): List<Session> {
    val sport = spec.sport
    val minimum = if (sport == Sport.Run) 1_500.0 else 5_000.0
    if (week == spec.weeks - 1) {
        val rest = easy(sport, roundDistance(sport, max(minimum, spec.target * 0.3)))
        val goal = Session("Goal: ${formatKm(spec.target)}", listOf(Step(Phase.Work, Length.Metres(spec.target), zone(2))))
        return List(days - 1) { rest } + goal
    }
    // Longer plans ease off for a week before the goal.
    val taper = spec.weeks >= 8
    val peakWeek = if (taper) spec.weeks - 3 else spec.weeks - 2
    val peak = max(spec.current.toDouble(), spec.target * 0.9)
    var longest = between(spec.current, peak, week.toDouble() / peakWeek)
    if (taper && week == spec.weeks - 2) longest = peak * 0.65 else if (isRecovery(spec, week)) longest *= 0.75
    val reps = between(2, 5, week.toDouble() / peakWeek).roundToInt().let { if (isRecovery(spec, week)) it - 1 else it }
    val easy = easy(sport, roundDistance(sport, max(minimum, longest * 0.55)))
    // New runners get easy sessions only.
    val beginner = sport == Sport.Run && spec.current < 4_000
    return arrange(
        week, days,
        hard = listOf(if (beginner) easy else tempo(sport, max(2, reps))),
        easy = easy,
        last = long(sport, roundDistance(sport, longest)),
    )
}

// --- Go faster ---

private fun timeWeek(spec: PlanSpec, week: Int, days: Int): List<Session> {
    val sport = spec.sport
    val run = sport == Sport.Run
    val race = spec.raceMetres
    val progress = week.toDouble() / (spec.weeks - 1)
    val raceSpeed = race / between(spec.current, spec.target, progress)
    val light = isRecovery(spec, week)

    fun intervals(share: Double): Session {
        val (length, label, rest) = when {
            !run -> Triple(minutes(5), "5 min", 180)
            race <= 5_000 -> Triple(Length.Metres(400), "400 m", 90)
            race <= 10_000 -> Triple(Length.Metres(800), "800 m", 120)
            else -> Triple(Length.Metres(1_000), "1 km", 120)
        }
        val most = if (!run) between(3, 6, progress) else if (race <= 5_000) between(6, 10, progress) else between(4, 7, progress)
        val reps = max(2, (most * share).roundToInt())
        val faster = if (race > 10_000 && run) 1.08 else 1.04
        val block = Repeat(reps, listOf(Step(Phase.Work, length, speed(raceSpeed * faster)), Step(Phase.Rest, Length.Seconds(rest), zone(1))))
        return Session("Intervals ${reps}x$label", listOf(warmUp(10), block, coolDown(5)))
    }

    if (week == spec.weeks - 1) {
        val rest = easy(sport, roundDistance(sport, min(race * 0.5, if (run) 6_000.0 else 25_000.0)))
        val goal = Session(
            "Goal: ${formatKm(race)}",
            listOf(warmUp(10), Step(Phase.Work, Length.Metres(race), speed(raceSpeed, 0.015)), coolDown(5)),
            if (run) Aim(exactRace(race), spec.target) else null,
        )
        return listOf(if (days > 2) intervals(0.5) else rest) + List(days - 2) { rest } + goal
    }

    val load = if (light) 0.75 else 1.0
    val (longFrom, longTo) = when {
        race <= 5_000 -> 1.2 to 1.8
        race <= 10_000 -> 1.0 to 1.5
        race <= 21_100 -> if (run) 0.6 to 0.85 else 1.25 to 1.75
        race <= 42_200 -> if (run) 0.45 to 0.75 else 1.0 to 1.5
        else -> 0.6 to 0.9
    }
    // Longest a week or two before the goal, then easing off.
    val easing = spec.weeks >= 8 && week == spec.weeks - 2
    val peakWeek = if (spec.weeks >= 8) spec.weeks - 3 else spec.weeks - 2
    val longest = race * between(longFrom, longTo, week.toDouble() / peakWeek) * (if (easing) 0.65 else load)
    val tempoMetres = min(race * between(0.4, 0.6, progress), if (run) 14_000.0 else 40_000.0) * load
    val steady = roundDistance(sport, tempoMetres)
    val tempo = Session(
        "Tempo ${formatKm(steady)}",
        listOf(warmUp(10), Step(Phase.Work, Length.Metres(steady), speed(raceSpeed * (if (race > 21_100 && run) 1.0 else 0.94))), coolDown(5)),
    )
    val easyMetres = min(longest * 0.55, if (run) 10_000.0 else 40_000.0)
    return arrange(
        week, days,
        hard = listOf(intervals(load), tempo),
        easy = easy(sport, roundDistance(sport, easyMetres)),
        last = long(sport, roundDistance(sport, longest)),
    )
}

// --- Train more hours ---

private fun weeklyMinutes(spec: PlanSpec, week: Int) =
    between(spec.current, spec.target, week.toDouble() / (spec.weeks - 1)) * (if (isRecovery(spec, week)) 0.75 else 1.0)

private fun hoursWeek(spec: PlanSpec, week: Int, days: Int): List<Session> {
    val total = roundTo(weeklyMinutes(spec, week), 5)
    val longShare = if (days == 2) 0.6 else 1.5 / (days + 0.5)
    val short = max(10, ((total * (1 - longShare) / (days - 1)) / 5).toInt() * 5)
    val longest = total - short * (days - 1)
    val word = spec.sport.word()
    fun steady(name: String, mins: Int) = Session("$name $word $mins min", listOf(Step(Phase.Work, minutes(mins), zone(2))))
    // Four minutes hard and three easy, with the rest of the session as warm-up and cool-down.
    val reps = min(6, (short - 15) / 7)
    val hard = if (reps < 2) steady("Easy", short) else Session(
        "Hard ${word}s ${reps}x4 min".replace("runs", "run").replace("rides", "ride"),
        listOf(
            warmUp(10),
            Repeat(reps, listOf(Step(Phase.Work, minutes(4), zone(4)), Step(Phase.Rest, minutes(3), zone(1)))),
            coolDown(short - 10 - 7 * reps),
        ),
    )
    return arrange(week, days, listOf(hard), steady("Easy", short), steady("Long", longest))
}

internal val strengthA = listOf(
    Exercise.GobletSquat, Exercise.PushUp, Exercise.DumbbellRow, Exercise.HipRaise,
    Exercise.ShoulderPress, Exercise.Plank, Exercise.BicepsCurl, Exercise.CalfRaise,
)
internal val strengthB = listOf(
    Exercise.RomanianDeadlift, Exercise.BenchPress, Exercise.Lunge, Exercise.DumbbellRow,
    Exercise.Plank, Exercise.ShoulderPress, Exercise.CalfRaise, Exercise.BicepsCurl,
)

private const val SECONDS_PER_REP = 4
private const val SET_SECONDS = 40

/** An exercise and a rest, repeated. Without [length] each set lasts about 40 seconds. */
internal fun sets(exercise: Exercise, sets: Int, rest: Int, length: Length? = null): Repeat {
    val work = length ?: if (exercise == Exercise.Plank) Length.Seconds(SET_SECONDS) else Length.Reps(SET_SECONDS / SECONDS_PER_REP)
    return Repeat(sets, listOf(Step(Phase.Work, work, exercise = exercise), Step(Phase.Rest, Length.Seconds(rest))))
}

/** Full-body sessions that alternate between two sets of exercises. Rests are sized so that the time adds up. */
private fun strengthWeek(spec: PlanSpec, week: Int, days: Int): List<Session> {
    val each = weeklyMinutes(spec, week) / days
    val work = each * 60 - 5 * 60
    val count = (work / 480).roundToInt().coerceIn(3, 8)
    val sets = (work / count / 110).roundToInt().coerceIn(2, 5)
    val rest = roundTo(work / (count * sets) - SET_SECONDS, 5).coerceIn(30, 120)
    return List(days) { i ->
        val useA = (week * days + i) % 2 == 0
        val blocks = (if (useA) strengthA else strengthB).take(count).map { sets(it, sets, rest) }
        Session("Strength ${if (useA) "A" else "B"}", listOf(Step(Phase.WarmUp, minutes(5))) + blocks)
    }
}

// --- Totals ---

/** Metres and seconds. Whichever a step does not fix is estimated from its target or a typical easy speed. */
internal fun totals(items: List<Item>, sport: Sport, spec: PlanSpec): Pair<Double, Double> {
    val easySpeed = when {
        spec.goal == Goal.Time && spec.sport == sport -> spec.raceMetres / spec.current.toDouble() * 0.8
        sport == Sport.Run -> 1000.0 / (spec.easyPace ?: 390)
        else -> 22 / 3.6
    }
    var metres = 0.0
    var seconds = 0.0
    fun add(step: Step, times: Int) {
        val speed = when (val t = step.target) {
            is Target.Speed -> (t.low + t.high) / 2000.0
            is Target.HeartRateZone -> easySpeed * (if (t.zone >= 4) 1.15 else if (t.zone == 1) 0.85 else 1.0)
            null -> easySpeed
        }
        when (val l = step.length) {
            is Length.Metres -> { metres += times * l.value; seconds += times * l.value / speed }
            is Length.Seconds -> { seconds += times * l.value; metres += times * l.value * speed }
            is Length.Reps -> seconds += times * l.value * SECONDS_PER_REP * (step.exercise?.sides ?: 1)
        }
    }
    for (item in items) when (item) {
        is Step -> add(item, 1)
        is Repeat -> item.steps.forEach { add(it, item.times) }
    }
    return (if (sport == Sport.Strength) 0.0 else metres) to seconds
}
