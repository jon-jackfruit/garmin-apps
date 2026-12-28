package dev.jackfruit.training

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GeneratorTest {
    /** Every standard plan at every length, with every number of training days it allows. */
    private fun everyPlan() = standardPlans.flatMap { base ->
        planWeeks.flatMap { weeks ->
            (minDays(base.sport)..MAX_DAYS).map { base.copy(weeks = weeks, days = (1..7).toList().takeLast(it).toSet()) }
        }
    }.filter { problem(it) == null }

    @Test fun standardPlansAreValidAndNotTooSteep() = standardPlans.forEach {
        assertNull(problem(it), it.name)
        assertNull(caution(it), it.name)
    }

    @Test fun everyWeekHasOneSessionPerChosenDay() = everyPlan().forEach { spec ->
        val workouts = buildWorkouts(spec)
        assertEquals(spec.weeks * spec.days.size, workouts.size)
        workouts.groupBy { it.week }.values.forEach { week -> assertEquals(spec.days.sorted(), week.map { it.day }) }
        assertEquals(workouts.size, workouts.map { it.id }.toSet().size)
        assertTrue(workouts.all { it.minutes in 5..900 }, "$spec ${workouts.map { it.minutes }}")
    }

    @Test fun stepsAreAllPositive() = everyPlan().flatMap(::buildWorkouts).forEach { w ->
        val steps = w.items.flatMap { if (it is Repeat) it.steps else listOf(it as Step) }
        steps.forEach {
            val size = when (val l = it.length) { is Length.Metres -> l.value; is Length.Seconds -> l.value; is Length.Reps -> l.value }
            assertTrue(size > 0, "${w.name}: $it")
        }
        assertTrue(w.items.all { it !is Repeat || it.times >= 2 }, w.name)
    }

    @Test fun distancePlansEndOnTheTargetAndNeverPassItEarly() = everyPlan().filter { it.goal == Goal.Distance }.forEach { spec ->
        val workouts = buildWorkouts(spec)
        assertEquals(spec.target, workouts.last().metres)
        val longest = workouts.filter { it.name.startsWith("Long") }.map { it.metres }
        assertTrue(longest.all { it <= spec.target }, spec.name)
        assertTrue(abs(longest.first() - spec.current) <= 500, "$spec starts at ${longest.first()}")
    }

    @Test fun timePlansEndAtTheTargetSpeed() = everyPlan().filter { it.goal == Goal.Time }.forEach { spec ->
        val last = buildWorkouts(spec).last()
        val step = last.items.filterIsInstance<Step>().single { it.phase == Phase.Work }
        assertEquals(Length.Metres(spec.raceMetres), step.length)
        val speed = step.target as Target.Speed
        assertEquals(1000.0 * spec.raceMetres / spec.target, (speed.low + speed.high) / 2.0, 1.0)
    }

    @Test fun hoursPlansStartAndEndAtTheRightHours() = everyPlan().filter { it.goal == Goal.Hours }.forEach { spec ->
        val weeks = buildWorkouts(spec).groupBy { it.week }.mapValues { (_, w) -> w.sumOf { it.minutes } }
        val margin = if (spec.sport == Sport.Strength) 0.12 else 0.05
        assertEquals(spec.current.toDouble(), weeks.getValue(0).toDouble(), spec.current * margin + 3, "$spec")
        assertEquals(spec.target.toDouble(), weeks.getValue(spec.weeks - 1).toDouble(), spec.target * margin + 3, "$spec")
    }

    @Test fun impossiblePlansAreExplained() {
        val run = standardPlans.first { it.name == "5K to 10K" }
        assertNotNull(problem(run.copy(target = 4_000)))
        assertNotNull(problem(run.copy(days = setOf(1))))
        assertNotNull(problem(run.copy(days = (1..7).toSet())))
        assertNotNull(caution(run.copy(weeks = 4)))
    }
}
