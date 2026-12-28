package dev.jackfruit.training

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StrengthBuilderTest {
    private val nothing = Profile()
    private val full = Profile(
        Kit.entries.toSet(), listOf(4.0, 8.0, 12.0, 16.0, 20.0).map { Dumbbell(it, true) }, 75.0, 25, 8, 60,
        mapOf(Lift.Squat to Best(20.0, 12), Lift.Hinge to Best(20.0, 12), Lift.Row to Best(16.0, 10), Lift.Press to Best(12.0, 8)),
    )
    private val profiles = listOf(nothing, full, full.copy(kit = setOf(Kit.Straps), dumbbells = emptyList()), full.copy(lifts = emptyMap())) +
        Avoid.entries.map { full.copy(avoid = setOf(it)) }

    private fun every(check: (Focus, Profile, Recipe, List<Item>) -> Unit) {
        for (focus in Focus.entries) for (p in profiles) for (minutes in listOf(20, 30, 45, 60)) for (seed in 0..9) {
            val r = Recipe(focus, minutes, pick(focus, p, Random(seed)))
            check(focus, p, r, compose(r, p))
        }
    }

    @Test fun onlyUsesWhatIsOwnedAndAllowed() = every { _, p, _, items ->
        items.filterIsInstance<Repeat>().flatMap { it.steps }.mapNotNull { s -> s.exercise?.let { s to it.facts } }.forEach { (step, f) ->
            assertTrue(p.kit.containsAll(f.kit) && f.avoid.none { it in p.avoid }, "${step.exercise}")
            if (f.load != null) assertTrue(p.dumbbells.any { it.kilos == step.kilos && (it.pair || !f.pair) }, "$step")
        }
    }

    @Test fun takesAboutTheTimeAskedFor() = every { focus, p, r, items ->
        val spec = standardPlans.first()
        val got = totals(items, Sport.Strength, spec).second / 60
        // Without equipment there may be too few exercises to fill an hour.
        val short = r.exercises.size < 7
        assertTrue(got <= r.minutes + 6 && (short || got >= r.minutes * 0.75), "$focus ${r.minutes} min took $got: ${r.exercises} $p")
    }

    @Test fun evenShortSessionsCoverMostOfTheBody() = every { focus, p, _, items ->
        val slots = items.filterIsInstance<Repeat>().flatMap { it.steps }.mapNotNull { it.exercise?.facts?.slot }.toSet()
        assertTrue(slots.size >= 3, "$focus $slots $p")
    }

    @Test fun neverRepeatsAnExercise() = every { _, _, r, _ -> assertEquals(r.exercises.size, r.exercises.toSet().size) }

    @Test fun repsMatchTheGoal() {
        fun reps(focus: Focus) = (setFor(Exercise.DumbbellRow, focus, full)!!.length as Length.Reps).value
        assertTrue(reps(Focus.Strength) in 5..8)
        assertTrue(reps(Focus.Conditioning) in 12..15)
        assertTrue(setFor(Exercise.DumbbellRow, Focus.Strength, full)!!.kilos!! > setFor(Exercise.DumbbellRow, Focus.Conditioning, full)!!.kilos!!)
    }

    @Test fun suggestedWeightsLeaveRepsInHand() {
        for (focus in Focus.entries) for (e in Exercise.entries) {
            val step = setFor(e, focus, full) ?: continue
            val load = e.facts.load ?: continue
            val once = full.lifts[load.lift]!!.once!! * load.share
            val most = 30 * (once / step.kilos!! - 1)
            assertTrue((step.length as Length.Reps).value <= most - 1.5, "$e $focus: ${step.length} at ${step.kilos}, most $most")
        }
    }

    @Test fun startsLightWithoutStrengthNumbers() =
        assertEquals(4.0, setFor(Exercise.GobletSquat, Focus.Strength, nothing.copy(dumbbells = full.dumbbells))!!.kilos)

    @Test fun lightDumbbellsLeadToSlowerReps() {
        val light = full.copy(dumbbells = listOf(Dumbbell(6.0, true)))
        assertTrue("lower" in setFor(Exercise.GobletSquat, Focus.Strength, light)!!.cue!!)
    }

    @Test fun oneDumbbellIsNotAPair() =
        assertEquals(null, setFor(Exercise.ShoulderPress, Focus.Strength, full.copy(dumbbells = listOf(Dumbbell(8.0, false)))))

    @Test fun hardMovesNeedTheStrengthForThem() {
        assertEquals(null, setFor(Exercise.PullUp, Focus.Strength, full.copy(pullUps = 1)))
        assertEquals(null, setFor(Exercise.StrapPushUp, Focus.Strength, full.copy(pushUps = 6)))
    }

    @Test fun swappingGoesThroughEveryChoiceAndBack() {
        var r = Recipe(Focus.Strength, 45, pick(Focus.Strength, full, Random(1)))
        val first = r.exercises[3]
        val seen = mutableListOf(first)
        while (true) {
            val next = swaps(seen.last(), r, full).first()
            r = r.copy(exercises = r.exercises.map { if (it == seen.last()) next else it })
            if (next == first) break
            seen += next
            assertTrue(seen.size < 10 && abs(r.exercises.size) == r.exercises.toSet().size)
        }
        assertTrue(seen.size >= 3)
    }

    @Test fun saysWhatIsMissing() {
        assertEquals(listOf(Slot.Pull), gaps(Focus.Conditioning, nothing).filter { it == Slot.Pull })
        assertEquals(emptyList(), gaps(Focus.Strength, full))
    }
}
