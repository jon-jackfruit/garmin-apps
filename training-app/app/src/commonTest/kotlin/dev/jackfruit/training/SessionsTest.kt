package dev.jackfruit.training

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SessionsTest {
    private val monday = LocalDate(2026, 12, 28)
    private val spec = standardPlans.first { it.name == "5K to 10K" }
    private val plan = Plan(1, 1_798_000_000, spec, monday, buildWorkouts(spec))
    private val runners = templates.first { it.name == "Strength for runners" }

    @Test fun strengthForRunnersTakesAbout45MinutesInARunningPlan() {
        val (_, w) = plan.with(draft(plan, monday, runners))
        assertTrue(w.minutes in 42..48, "${w.minutes}")
        assertEquals(0, w.metres)
        assertEquals(Sport.Strength, w.sport)
    }

    @Test fun addingLandsOnTheChosenDate() {
        val date = LocalDate(2027, 1, 6)
        val (changed, w) = plan.with(draft(plan, date, runners))
        assertEquals(date, changed.date(w))
        assertEquals(plan.workouts.size + 1, changed.workouts.size)
        assertEquals(changed.workouts.size, changed.workouts.map { it.id }.toSet().size)
    }

    @Test fun weeklyAddsOneToEachRemainingWeek() {
        val (changed, _) = plan.with(draft(plan, LocalDate(2027, 1, 6), runners).copy(weekly = true))
        assertEquals((1 until spec.weeks).toList(), changed.workouts.filter { it.name == runners.name }.map { it.week })
    }

    @Test fun aWeeklySessionCanBeRemovedFromLaterWeeksToo() {
        val (added, _) = plan.with(draft(plan, LocalDate(2027, 1, 6), runners).copy(weekly = true))
        val third = added.workouts.filter { it.name == runners.name }[2]
        val left = added.without(third, *added.repeatsAfter(third).toTypedArray())
        assertEquals(2, left.workouts.count { it.name == runners.name })
        assertEquals(plan.workouts, left.workouts.filter { it.name != runners.name })
    }

    @Test fun movingKeepsTheIdAndChangingDoesNot() {
        val item = Scheduled(plan, plan.workouts[3])
        val (_, moved) = plan.with(draft(item).copy(date = LocalDate(2027, 1, 8)))
        assertEquals(item.workout.id, moved.id)
        val (changed, edited) = plan.with(draft(item).copy(items = listOf(Step(Phase.Work, minutes(20), zone(2)))))
        assertNotEquals(item.workout.id, edited.id)
        assertEquals(20, edited.minutes)
        assertEquals(plan.workouts.size, changed.workouts.size)
    }

    @Test fun draggingToAnotherDayChangesOnlyTheDate() {
        val w = plan.workouts[3]
        val to = LocalDate(2027, 1, 10)
        val after = plan.moved(w, to)
        val moved = after.workouts.single { it.id == w.id }
        assertEquals(to, after.date(moved))
        assertEquals(w, moved.copy(week = w.week, day = w.day))
        assertEquals(plan.workouts - w, after.workouts - moved)
    }

    @Test fun idsAreNotReusedAfterRemoving() {
        val last = plan.workouts.last()
        val (_, w) = plan.without(last).with(draft(plan, monday, runners))
        assertTrue(w.id > last.id)
    }

    @Test fun namesFollowTheirSteps() {
        fun run(metres: Int) = Step(Phase.Work, Length.Metres(metres))
        fun tempo(times: Int, mins: Int) = Repeat(times, listOf(Step(Phase.Work, minutes(mins)), Step(Phase.Rest, minutes(2))))
        assertEquals("Easy run 7 km", renamed("Easy run 5 km", run(5_000), run(7_000)))
        assertEquals("Tempo 4x5 min", renamed("Tempo 3x5 min", tempo(3, 5), tempo(4, 5)))
        assertEquals("Tempo 3x6 min", renamed("Tempo 3x5 min", tempo(3, 5), tempo(3, 6)))
        assertEquals("Club night", renamed("Club night", run(5_000), run(7_000)))
    }

    @Test fun aTimeToBeatIsKeptAndDoesNotChangeTheWatchFile() {
        val item = Scheduled(plan, plan.workouts.last())
        val (changed, saved) = plan.with(draft(item).copy(aim = Aim(10_000, 3_600)))
        assertEquals(item.workout.id, saved.id)
        assertEquals(Aim(10_000, 3_600), draft(Scheduled(changed, saved)).aim)
    }

    @Test fun strengthExercisesAreEditedWithTheirRest() {
        val items = runners.items // a warm-up, then sets of one exercise each
        fun work(e: Exercise) = Step(Phase.Work, Length.Reps(8), exercise = e)
        val rest = Step(Phase.Rest, Length.Seconds(30))
        assertEquals(1, items[1].moves().size)
        assertEquals(items.size - 1, items.with(Spot(1), null).size)
        val added = items.with(Spot(items.size), Move(work(Exercise.Plank), rest))
        assertEquals(Repeat(3, listOf(work(Exercise.Plank), rest)), added.last())

        val circuit = listOf(Repeat(2, listOf(work(Exercise.Squat), rest, work(Exercise.PushUp), rest)))
        val more = circuit.with(Spot(0, 2), Move(work(Exercise.Plank), rest))
        assertEquals(listOf(Exercise.Squat, Exercise.PushUp, Exercise.Plank), more[0].moves().map { it.step.exercise })
        assertEquals(circuit, more.with(Spot(0, 2), null))
        assertEquals(emptyList(), circuit.with(Spot(0, 0), null).with(Spot(0, 0), null))
    }

    @Test fun buildingAgainKeepsTheNameThatWasTyped() {
        val built = draft(plan, monday, blank(Sport.Strength)).rebuilt(Recipe(), Profile(), again = true)
        assertEquals(Focus.Strength.session, built.name)
        assertTrue(built.items.size > 1)
        val circuit = built.recipe!!.copy(focus = Focus.Conditioning)
        assertEquals(Focus.Conditioning.session, built.rebuilt(circuit, Profile(), again = true).name)
        assertEquals("Gym", built.copy(name = "Gym").rebuilt(circuit, Profile(), again = true).name)
    }
}
