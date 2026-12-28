package dev.jackfruit.training

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlin.math.roundToInt

/** A ready-made session to add to a plan. */
class Template(val name: String, val about: String, val sport: Sport, val items: List<Item>, val note: String? = null)

private fun steady(mins: Int) = listOf(Step(Phase.Work, minutes(mins), zone(2)))
private fun reps(times: Int, work: Length, zone: Int, rest: Int) =
    Repeat(times, listOf(Step(Phase.Work, work, zone(zone)), Step(Phase.Rest, Length.Seconds(rest), zone(1))))

private const val RUNNER_NOTE =
    "Pick weights that leave you about two good reps in hand on each set. " +
        "Best on an easy day, or later on the day of a hard run. Avoid the day before a hard or long run."

val templates: List<Template> = listOf(
    Template("Easy run 30 min", "Steady in zone 2", Sport.Run, steady(30)),
    Template("Long run 75 min", "Steady in zone 2", Sport.Run, steady(75)),
    Template("Tempo 3x5 min", "Zone 4 with 2 min recoveries", Sport.Run, listOf(warmUp(10), reps(3, minutes(5), 4, 120), coolDown(5))),
    Template("Intervals 6x400 m", "Zone 4 with 90 s recoveries", Sport.Run, listOf(warmUp(10), reps(6, Length.Metres(400), 4, 90), coolDown(5))),
    Template("Easy ride 45 min", "Steady in zone 2", Sport.Ride, steady(45)),
    Template("Long ride 120 min", "Steady in zone 2", Sport.Ride, steady(120)),
    Template("Intervals 4x5 min", "Zone 4 with 3 min recoveries", Sport.Ride, listOf(warmUp(10), reps(4, minutes(5), 4, 180), coolDown(10))),
    Template(
        "Strength for runners", "Full body: legs, calves, hips, upper body and core", Sport.Strength,
        listOf(
            Step(Phase.WarmUp, minutes(5)),
            // The heavy two-leg lifts come first, while fresh.
            sets(Exercise.GobletSquat, 3, 90, Length.Reps(8)),
            sets(Exercise.RomanianDeadlift, 3, 90, Length.Reps(8)),
            // Running is done one leg at a time, and calves take the most load.
            sets(Exercise.SplitSquat, 3, 75, Length.Reps(8)),
            sets(Exercise.SingleLegCalfRaise, 3, 60, Length.Reps(12)),
            sets(Exercise.PushUp, 2, 60, Length.Reps(10)),
            sets(Exercise.DumbbellRow, 2, 60, Length.Reps(10)),
            sets(Exercise.SidePlank, 2, 30, Length.Seconds(60)),
            sets(Exercise.DeadBug, 2, 30, Length.Reps(10)),
        ),
        RUNNER_NOTE,
    ),
    Template(
        "Short strength for runners", "The essentials when time is tight", Sport.Strength,
        listOf(
            Step(Phase.WarmUp, minutes(3)),
            sets(Exercise.SplitSquat, 2, 60, Length.Reps(8)),
            sets(Exercise.RomanianDeadlift, 2, 60, Length.Reps(8)),
            sets(Exercise.SingleLegCalfRaise, 2, 45, Length.Reps(12)),
            sets(Exercise.PushUp, 2, 45, Length.Reps(10)),
            sets(Exercise.SidePlank, 2, 30, Length.Seconds(60)),
        ),
        RUNNER_NOTE,
    ),
    Template("Strength A", "General full body", Sport.Strength, listOf(Step(Phase.WarmUp, minutes(5))) + strengthA.map { sets(it, 3, 60) }),
    Template("Strength B", "General full body", Sport.Strength, listOf(Step(Phase.WarmUp, minutes(5))) + strengthB.map { sets(it, 3, 60) }),
)

fun blank(sport: Sport) = Template(
    "My ${sport.label.lowercase()} session", "Start from scratch", sport,
    listOf(if (sport == Sport.Strength) sets(Exercise.GobletSquat, 3, 60) else Step(Phase.Work, minutes(30))),
)

/** A session being added, or edited when [id] is set. [weekly] also adds it to each later week of the plan. */
data class Draft(
    val planId: Long,
    val id: Int?,
    val date: LocalDate,
    val name: String,
    val sport: Sport,
    val items: List<Item>,
    val note: String? = null,
    val weekly: Boolean = false,
)

fun draft(item: Scheduled) = item.workout.let { Draft(item.plan.id, it.id, item.date, it.name, it.sport, it.items, it.note) }
fun draft(plan: Plan, date: LocalDate, t: Template) = Draft(plan.id, null, date, t.name, t.sport, t.items, t.note)

/** Null when the session can be saved. Otherwise what to change. */
fun problem(d: Draft): String? = when {
    d.name.isBlank() -> "Give the session a name."
    d.items.isEmpty() -> "Add at least one step."
    else -> null
}

/** The dates a draft lands on. */
fun dates(plan: Plan, d: Draft): List<LocalDate> =
    if (d.id != null || !d.weekly) listOf(d.date)
    else generateSequence(d.date) { it.plus(7, DateTimeUnit.DAY) }.takeWhile { it == d.date || it <= plan.end }.toList()

/** The plan with [d] saved into it, and the saved workout. */
fun Plan.with(d: Draft): Pair<Plan, Workout> {
    val old = workouts.firstOrNull { it.id == d.id }
    val (metres, seconds) = totals(d.items, d.sport, spec)
    var next = unusedId()
    val saved = dates(this, d).map { date ->
        val days = start.daysUntil(date)
        val content = Workout(0, days.floorDiv(7), days.mod(7) + 1, d.name.trim(), d.sport, d.items, (seconds / 60).roundToInt(), metres.roundToInt(), d.note)
        // A move keeps its identity on the watch. Changed content gets a new one, so that the watch does not keep the old version.
        val same = old != null && old.name == content.name && old.items == content.items
        content.copy(id = if (same) old.id else next++)
    }
    val all = (workouts.filter { it !== old } + saved).sortedWith(compareBy({ it.week }, { it.day }))
    return copy(workouts = all, nextId = next) to saved.first()
}

fun Plan.without(vararg gone: Workout): Plan {
    val ids = gone.map { it.id }.toSet()
    return copy(workouts = workouts.filter { it.id !in ids }, nextId = unusedId())
}

/** The same session on the same weekday in later weeks. */
fun Plan.repeatsAfter(w: Workout) = workouts.filter { it.week > w.week && it.day == w.day && it.name == w.name && it.sport == w.sport }

private fun Plan.unusedId() = maxOf(nextId, (workouts.maxOfOrNull { it.id } ?: -1) + 1)

/** Keeps names such as "Easy run 5 km" and "Tempo 3x5 min" true after one item changes. Other names stay as they are. */
fun renamed(name: String, old: Item, new: Item): String {
    fun swap(name: String, before: String, from: Length, to: Length) =
        if (name.endsWith(before + describe(from))) name.removeSuffix(describe(from)) + describe(to) else name
    return when {
        old is Step && new is Step && old.phase == Phase.Work -> swap(name, " ", old.length, new.length)
        old is Repeat && new is Repeat -> {
            val from = old.steps.firstOrNull { it.phase == Phase.Work }
            val to = new.steps.firstOrNull { it.phase == Phase.Work }
            val sized = if (from != null && to != null) swap(name, " ${old.times}x", from.length, to.length) else name
            sized.replace(" ${old.times}x", " ${new.times}x")
        }
        else -> name
    }
}
