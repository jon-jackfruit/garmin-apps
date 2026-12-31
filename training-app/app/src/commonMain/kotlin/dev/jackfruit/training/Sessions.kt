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

/** A session being added, or edited when [id] is set. [weekly] also adds it to each later week of the plan. [recipe] is set while it is being built. */
data class Draft(
    val planId: Long,
    val id: Int?,
    val date: LocalDate,
    val name: String,
    val sport: Sport,
    val items: List<Item>,
    val note: String? = null,
    val weekly: Boolean = false,
    val aim: Aim? = null,
    val recipe: Recipe? = null,
)

fun draft(item: Scheduled) = item.workout.let { Draft(item.plan.id, it.id, item.date, it.name, it.sport, it.items, it.note, aim = it.aim) }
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
        val content = Workout(0, days.floorDiv(7), days.mod(7) + 1, d.name.trim(), d.sport, d.items, (seconds / 60).roundToInt(), metres.roundToInt(), d.note, d.aim)
        // A move keeps its identity on the watch. Changed content gets a new one, so that the watch does not keep the old version.
        val same = old != null && old.name == content.name && old.items == content.items
        content.copy(id = if (same) old.id else next++)
    }
    val all = (workouts.filter { it !== old } + saved).sortedWith(compareBy({ it.week }, { it.day }))
    return copy(workouts = all, nextId = next) to saved.first()
}

/** The plan with [w] on another day and nothing else about it changed. */
fun Plan.moved(w: Workout, to: LocalDate): Plan {
    val days = start.daysUntil(to)
    return copy(
        workouts = workouts.map { if (it.id == w.id) it.copy(week = days.floorDiv(7), day = days.mod(7) + 1) else it }
            .sortedWith(compareBy({ it.week }, { it.day })),
    )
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

/** Starts a session from [recipe], or builds it again after a change. With [again] the exercises are picked anew. */
fun Draft.rebuilt(recipe: Recipe, p: Profile, again: Boolean = false): Draft {
    val new = if (again) recipe.copy(exercises = pick(recipe.focus, p)) else recipe
    val t = template(new, p)
    // Keeps a name that was typed in.
    return copy(name = if (this.recipe == null || name == this.recipe.focus.session) t.name else name, items = t.items, note = t.note, recipe = new)
}

// --- Editing strength sessions ---

/** A step and the rest after it, which are shown, moved and removed together. */
data class Move(val step: Step, val rest: Step? = null)

/** Where a [Move] is: the item's place, and its place inside that item when it is a repeat. */
data class Spot(val item: Int, val move: Int = 0)

fun Item.moves(): List<Move> {
    if (this !is Repeat) return listOf(Move(this as Step))
    val found = mutableListOf<Move>()
    steps.forEach { step ->
        val last = found.lastOrNull()
        if (step.phase == Phase.Rest && last != null && last.step.exercise != null && last.rest == null) found[found.lastIndex] = last.copy(rest = step)
        else found += Move(step)
    }
    return found
}

/** Puts [new] at [spot], or takes out what is there when it is null. Past the end it is added, as three sets if it is not in a circuit. */
fun List<Item>.with(spot: Spot, new: Move?): List<Item> {
    val item = getOrNull(spot.item) ?: return if (new == null) this else this + Repeat(3, listOfNotNull(new.step, new.rest))
    if (item !is Repeat) return if (new == null) dropped(spot.item) else replaced(spot.item, new.step)
    val moves = item.moves()
    val changed = if (new == null) moves.dropped(spot.move) else if (spot.move < moves.size) moves.replaced(spot.move, new) else moves + new
    return if (changed.isEmpty()) dropped(spot.item) else replaced(spot.item, item.copy(steps = changed.flatMap { listOfNotNull(it.step, it.rest) }))
}

/** One set of [exercise], with reps and a weight to suit the person where that is known. */
fun startingSet(exercise: Exercise, focus: Focus, p: Profile): Step =
    setFor(exercise, focus, p) ?: Step(Phase.Work, Length.Reps(if (focus == Focus.Strength) 8 else 12), exercise = exercise)

fun <T> List<T>.replaced(index: Int, value: T) = toMutableList().also { it[index] = value }.toList()
fun <T> List<T>.dropped(index: Int) = filterIndexed { i, _ -> i != index }
fun <T> List<T>.swapped(a: Int, b: Int) = replaced(a, this[b]).replaced(b, this[a])
