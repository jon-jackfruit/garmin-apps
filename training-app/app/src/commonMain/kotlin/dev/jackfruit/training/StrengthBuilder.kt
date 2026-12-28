package dev.jackfruit.training

import kotlinx.serialization.Serializable
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.random.Random

/*
 * Puts together a strength session from the user's equipment and strength, with fixed rules.
 * Weights are starting suggestions. They come from the Epley formula, with two reps left in hand.
 */

enum class Kit(val label: String) { Bench("Bench or sturdy chair"), PullUpBar("Pull-up bar"), Straps("Suspension straps") }

@Serializable
data class Dumbbell(val kilos: Double, val pair: Boolean)

/** The lifts that suggested weights are worked out from. */
enum class Lift(val exercise: Exercise) {
    Squat(Exercise.GobletSquat), Hinge(Exercise.RomanianDeadlift), Row(Exercise.DumbbellRow), Press(Exercise.ShoulderPress),
}

/** The most [reps] managed with dumbbells of [kilos] each. */
@Serializable
data class Best(val kilos: Double? = null, val reps: Int? = null) {
    /** The most that could be lifted once. The estimate is poor above 15 reps, so more do not count. */
    val once get() = if (kilos != null && reps != null) kilos * (1 + reps.coerceAtMost(15) / 30.0) else null
}

enum class Avoid(val label: String) {
    Overhead("Arms overhead"), KneeBend("Deep knee bends"), Hinge("Bending forward with weight"),
    Hands("Weight on hands"), OneLeg("Balancing on one leg"),
}

/** Everything is optional. What is missing makes the suggestions lighter. */
@Serializable
data class Profile(
    val kit: Set<Kit> = emptySet(),
    val dumbbells: List<Dumbbell> = emptyList(),
    val bodyWeight: Double? = null,
    val pushUps: Int? = null,
    val pullUps: Int? = null,
    val sidePlank: Int? = null,
    val lifts: Map<Lift, Best> = emptyMap(),
    val avoid: Set<Avoid> = emptySet(),
)

enum class Focus(val label: String, val session: String) {
    Strength("Strength", "Full-body strength"), Conditioning("Conditioning", "Conditioning and stability"),
}

enum class Slot(val missing: String) {
    Squat("squat"), Pull("pulling"), Hinge("hip"), Push("pushing"), OneLeg("single-leg squat"), Core("core"), Extra("arm or calf"),
}

/** Weight as a [share] of the best in [lift], for each dumbbell. [body] is a light start as a share of body weight, if there is no best. */
class Load(val lift: Lift, val share: Double, val body: Double)

/**
 * [good] is how well it suits strength and then conditioning: 0 is not at all, 2 is best.
 * [pair] means that it takes two dumbbells, [load] on its own that it takes one.
 */
class Facts(
    val slot: Slot, val good: Pair<Int, Int>, val load: Load? = null, val pair: Boolean = false,
    val kit: Set<Kit> = emptySet(), val avoid: Set<Avoid> = emptySet(),
)

private val bench = setOf(Kit.Bench)
private val straps = setOf(Kit.Straps)

val Exercise.facts: Facts
    get() = when (this) {
        Exercise.GobletSquat -> Facts(Slot.Squat, 2 to 2, Load(Lift.Squat, 1.0, 0.15), avoid = setOf(Avoid.KneeBend))
        Exercise.Squat -> Facts(Slot.Squat, 1 to 2, avoid = setOf(Avoid.KneeBend))
        Exercise.SplitSquat -> Facts(Slot.OneLeg, 2 to 2, Load(Lift.Squat, 0.4, 0.06), true, bench, setOf(Avoid.KneeBend, Avoid.OneLeg))
        Exercise.Lunge -> Facts(Slot.OneLeg, 2 to 2, Load(Lift.Squat, 0.4, 0.06), true, avoid = setOf(Avoid.KneeBend))
        Exercise.StepUp -> Facts(Slot.OneLeg, 2 to 2, Load(Lift.Squat, 0.4, 0.06), true, bench, setOf(Avoid.KneeBend, Avoid.OneLeg))
        Exercise.StrapSplitSquat -> Facts(Slot.OneLeg, 1 to 2, kit = straps, avoid = setOf(Avoid.KneeBend, Avoid.OneLeg))
        Exercise.RomanianDeadlift -> Facts(Slot.Hinge, 2 to 1, Load(Lift.Hinge, 1.0, 0.1), true, avoid = setOf(Avoid.Hinge))
        Exercise.SingleLegDeadlift -> Facts(Slot.Hinge, 2 to 2, Load(Lift.Hinge, 0.5, 0.05), true, avoid = setOf(Avoid.Hinge, Avoid.OneLeg))
        Exercise.StrapLegCurl -> Facts(Slot.Hinge, 1 to 2, kit = straps)
        Exercise.SingleLegHipRaise -> Facts(Slot.Hinge, 1 to 2)
        Exercise.HipRaise -> Facts(Slot.Hinge, 0 to 1)
        Exercise.PushUp -> Facts(Slot.Push, 1 to 2, avoid = setOf(Avoid.Hands))
        Exercise.StrapPushUp -> Facts(Slot.Push, 2 to 2, kit = straps, avoid = setOf(Avoid.Hands))
        Exercise.PikePushUp -> Facts(Slot.Push, 1 to 1, avoid = setOf(Avoid.Hands, Avoid.Overhead))
        Exercise.BenchPress -> Facts(Slot.Push, 2 to 1, Load(Lift.Press, 1.2, 0.09), true, bench)
        Exercise.ShoulderPress -> Facts(Slot.Push, 2 to 1, Load(Lift.Press, 1.0, 0.07), true, avoid = setOf(Avoid.Overhead))
        Exercise.PullUp -> Facts(Slot.Pull, 2 to 0, kit = setOf(Kit.PullUpBar), avoid = setOf(Avoid.Overhead))
        Exercise.DumbbellRow -> Facts(Slot.Pull, 2 to 1, Load(Lift.Row, 1.0, 0.12), kit = bench, avoid = setOf(Avoid.Hinge))
        Exercise.StrapRow -> Facts(Slot.Pull, 1 to 2, kit = straps)
        Exercise.SidePlank -> Facts(Slot.Core, 2 to 2)
        Exercise.Plank -> Facts(Slot.Core, 1 to 2)
        Exercise.DeadBug -> Facts(Slot.Core, 2 to 2)
        Exercise.BirdDog -> Facts(Slot.Core, 1 to 2, avoid = setOf(Avoid.Hands))
        Exercise.StrapKneeTuck -> Facts(Slot.Core, 2 to 2, kit = straps, avoid = setOf(Avoid.Hands))
        Exercise.BicepsCurl -> Facts(Slot.Extra, 1 to 1, Load(Lift.Row, 0.5, 0.06), true)
        Exercise.CalfRaise -> Facts(Slot.Extra, 0 to 1)
        Exercise.SingleLegCalfRaise -> Facts(Slot.Extra, 2 to 2, avoid = setOf(Avoid.OneLeg))
    }

/** What the user is asking for, and the exercises picked so far. */
data class Recipe(val focus: Focus = Focus.Strength, val minutes: Int = 30, val exercises: List<Exercise> = emptyList())

private const val SLOW = "Too light to be hard, so take 3 seconds to lower"

private fun reps(focus: Focus) = if (focus == Focus.Strength) 5..8 else 12..15
private fun after(once: Double, kilos: Double) = floor(30 * (once / kilos - 1)).toInt() - 2

/** The most this person could lift once with each dumbbell, and whether that is only a guess from body weight. */
private fun once(load: Load, exercise: Exercise, p: Profile): Pair<Double, Boolean>? {
    p.lifts[load.lift]?.once?.let { return it * load.share to false }
    val body = p.bodyWeight ?: return null
    // Push-ups move about two thirds of body weight, and pull-ups nearly all of it.
    if (exercise == Exercise.BenchPress && p.pushUps != null) return body * 0.65 * (1 + p.pushUps.coerceAtMost(15) / 30.0) * 0.3 to false
    if (load.lift == Lift.Row && (p.pullUps ?: 0) > 0) return body * (1 + p.pullUps!!.coerceAtMost(15) / 30.0) * 0.35 * load.share to false
    return body * load.body * 1.4 to true
}

/** One set of [exercise], or null when it does not suit the person's equipment or strength. */
fun setFor(exercise: Exercise, focus: Focus, p: Profile): Step? {
    val f = exercise.facts
    if ((if (focus == Focus.Strength) f.good.first else f.good.second) == 0) return null
    if (!p.kit.containsAll(f.kit) || f.avoid.any { it in p.avoid }) return null
    val range = reps(focus)
    fun work(reps: Int, cue: String? = null, kilos: Double? = null) = Step(Phase.Work, Length.Reps(reps), exercise = exercise, kilos = kilos, cue = cue)

    f.load?.let { load ->
        val owned = p.dumbbells.filter { it.pair || !f.pair }.map { it.kilos }.distinct().sorted()
        if (owned.isEmpty()) return null
        val each = if (exercise == Exercise.DumbbellRow) "Each arm" else null
        fun cue(tip: String?) = listOfNotNull(each, tip).joinToString(". ").ifEmpty { null }
        val (once, guess) = once(load, exercise, p) ?: return work(range.last, cue("Start light, and add weight if it is easy"), owned.first())
        val kilos = owned.lastOrNull { after(once, it) >= range.first }
            // Slightly too heavy still works for a guess, as that is on the light side.
            ?: owned.first().takeIf { guess && it <= once * 1.2 } ?: return null
        val reps = after(once, kilos)
        return when {
            guess -> work(range.last, cue("Start light, and add weight if it is easy"), kilos)
            focus == Focus.Strength && reps > range.last + 2 -> work(reps.coerceAtMost(12), cue(SLOW), kilos)
            else -> work(reps.coerceIn(range), cue(null), kilos)
        }
    }

    val ups = p.pushUps
    return when (exercise) {
        Exercise.PushUp -> when {
            ups == null -> work(range.first, "Hands on a bench or knees down if it is too hard")
            ups < 8 -> work(range.first, "Hands on a bench or knees down")
            else -> work((ups * 0.7).roundToInt().coerceIn(range.first, 15), if (focus == Focus.Strength && ups > 15) SLOW else null)
        }
        Exercise.StrapPushUp, Exercise.PikePushUp ->
            if (ups == null || ups < (if (focus == Focus.Strength) 12 else 20)) null else work((ups * 0.4).roundToInt().coerceIn(range))
        Exercise.PullUp -> p.pullUps?.takeIf { it >= 3 }?.let { work((it * 0.75).toInt().coerceIn(2, 8)) }
        Exercise.StrapRow -> work(if (focus == Focus.Strength) 8 else 12, if (focus == Focus.Strength) "Lean back until 8 is hard" else null)
        Exercise.SidePlank -> {
            val side = ((p.sidePlank ?: 25) * 0.7 / 5).toInt().times(5).coerceIn(10, 45)
            Step(Phase.Work, Length.Seconds(side * 2), exercise = exercise, cue = "$side s each side")
        }
        Exercise.Plank -> Step(Phase.Work, Length.Seconds(((p.sidePlank ?: 25) / 5 * 5).coerceIn(20, 45)), exercise = exercise)
        Exercise.StrapKneeTuck -> if ((p.sidePlank ?: 0) < 30) null else work(if (focus == Focus.Strength) 8 else 12)
        Exercise.DeadBug, Exercise.BirdDog -> work(if (focus == Focus.Strength) 8 else 10)
        Exercise.SingleLegCalfRaise, Exercise.CalfRaise -> work(12)
        else -> work(if (focus == Focus.Strength) 8 else 12, if (focus == Focus.Strength) "Take 3 seconds to lower" else null)
    }
}

private fun score(e: Exercise, focus: Focus, p: Profile): Int {
    val base = if (focus == Focus.Strength) e.facts.good.first else e.facts.good.second
    return if (focus == Focus.Strength && setFor(e, focus, p)?.cue?.contains(SLOW) == true) base - 1 else base
}

private fun choices(slot: Slot, focus: Focus, p: Profile) = Exercise.entries.filter { it.facts.slot == slot && setFor(it, focus, p) != null }

/** The order to fill a session in. Legs and upper body take turns, so that one rests while the other works. */
private val order = listOf(Slot.Squat, Slot.Pull, Slot.Hinge, Slot.Push, Slot.Core, Slot.OneLeg, Slot.Extra, Slot.Core)

/** Exercises for a session of any length, most important first. The best for the goal, with chance deciding between equals. */
fun pick(focus: Focus, p: Profile, random: Random = Random): List<Exercise> {
    val picked = mutableListOf<Exercise>()
    for (slot in order) {
        val open = choices(slot, focus, p) - picked.toSet()
        val best = open.maxOfOrNull { score(it, focus, p) } ?: continue
        picked += open.filter { score(it, focus, p) == best }.random(random)
    }
    return picked
}

/** Kinds of exercise that nothing suits, to explain a gap. */
fun gaps(focus: Focus, p: Profile): List<Slot> = Slot.entries.filter { choices(it, focus, p).isEmpty() }

/** The exercises that could take the place of [exercise], in a fixed order so that repeated swaps go through them all. */
fun swaps(exercise: Exercise, r: Recipe, p: Profile): List<Exercise> {
    val all = choices(exercise.facts.slot, r.focus, p)
    val at = all.indexOf(exercise)
    return (all.drop(at + 1) + all.take(at.coerceAtLeast(0))).filter { it !in r.exercises }
}

private fun seconds(step: Step) = when (val l = step.length) {
    is Length.Reps -> l.value * 4 * (step.exercise?.sides ?: 1)
    is Length.Seconds -> l.value
    is Length.Metres -> 0
}

private const val WARM_UP = 5
private const val BETWEEN = 30

/** The session itself: as many of the picked exercises as fit the time. Strength goes set by set, conditioning round by round. */
fun compose(r: Recipe, p: Profile): List<Item> {
    val steps = r.exercises.mapNotNull { setFor(it, r.focus, p) }
    if (steps.isEmpty()) return emptyList()
    val time = (r.minutes - WARM_UP) * 60
    val warmUp = Step(Phase.WarmUp, minutes(WARM_UP))
    if (r.focus == Focus.Conditioning) {
        fun round(n: Int) = steps.take(n).sumOf { seconds(it) + BETWEEN }
        val counts = steps.size downTo minOf(4, steps.size)
        val n = counts.firstOrNull { time / round(it) >= 3 } ?: counts.firstOrNull { time / round(it) >= 2 } ?: counts.last
        // Two rounds at least, as that is what makes it a circuit, and what the watch can repeat.
        val rounds = (time.toDouble() / round(n)).roundToInt().coerceIn(2, 5)
        return listOf(warmUp, Repeat(rounds, steps.take(n).flatMap { listOf(it, Step(Phase.Rest, Length.Seconds(BETWEEN))) }))
    }
    // Shorter rests in a short session leave room for the whole body.
    val long = if (r.minutes <= 20) 75 else 120
    fun rest(s: Step) = when (s.exercise!!.facts.slot) { Slot.Core, Slot.Extra -> 60; else -> long }
    fun cost(s: Step) = seconds(s) + rest(s)
    fun fits(sets: Int): Int {
        var left = time
        return steps.takeWhile { s -> left -= sets * cost(s); left >= -60 }.size
    }
    // Three sets each, or two when that leaves too few exercises for the whole body.
    val base = if (fits(3) >= minOf(4, steps.size)) 3 else 2
    val chosen = steps.take(fits(base).coerceAtLeast(1))
    val sets = IntArray(chosen.size) { base }
    var left = time - chosen.sumOf { base * cost(it) }
    // Time left over goes to more sets of the first exercises.
    for (round in base until 4) chosen.forEachIndexed { i, s -> if (sets[i] == round && cost(s) <= left) { sets[i]++; left -= cost(s) } }
    return listOf(warmUp) + chosen.mapIndexed { i, s -> i to s }.sortedBy { it.second.exercise!!.facts.slot == Slot.Core }
        .map { (i, s) -> Repeat(sets[i], listOf(s, Step(Phase.Rest, Length.Seconds(rest(s))))) }
}

fun template(r: Recipe, p: Profile) = Template(
    r.focus.session, "", Sport.Strength, compose(r, p),
    if (r.focus == Focus.Strength) "Weights are a starting point. Finish each set with about two good reps in hand."
    else "Go round the whole circuit, then start again. Slow down if your form slips.",
)
