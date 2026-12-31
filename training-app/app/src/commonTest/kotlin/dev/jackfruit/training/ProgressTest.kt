package dev.jackfruit.training

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProgressTest {
    private val today = LocalDate(2026, 12, 30) // a Wednesday
    private fun activity(day: LocalDate, sport: String = "RUNNING", hours: Double = 1.0, km: Double = 10.0) = Activity(
        "$day$sport", "$day", LocalDateTime(day.year, day.month, day.day, 8, 0), sport, metres = km * 1000, seconds = hours * 3600,
    )
    private fun workout(id: Int, day: Int, sport: Sport = Sport.Run) = Workout(id, 0, day, "W$id", sport, emptyList(), 30, 5_000)
    private val plan = Plan(1, 0, standardPlans.first(), LocalDate(2026, 12, 28), listOf(workout(0, 1), workout(1, 3), workout(2, 5), workout(3, 5, Sport.Strength)))
    private val scheduled = plan.workouts.map { Scheduled(plan, it) }
    private fun bucket(done: List<Activity>, span: Span, metric: Metric, sport: Sport? = null) =
        buckets(done, scheduled, today, span, metric, sport).single { today in it.start..it.end }

    @Test fun aWeekAddsWhatIsDoneToWhatIsStillPlanned() {
        val b = bucket(listOf(activity(LocalDate(2026, 12, 28))), Span.Week, Metric.Hours)
        assertEquals(1.0, b.doneValue)
        assertEquals(1.5, b.plannedValue) // Monday's session is in the past
        assertEquals(2.5, b.total)
    }

    @Test fun todaysSessionIsNotCountedTwice() {
        val b = bucket(listOf(activity(today)), Span.Day, Metric.Sessions)
        assertEquals(1.0 to 0.0, b.doneValue to b.plannedValue)
        // Another sport does not stand in for it.
        assertEquals(1.0, bucket(listOf(activity(today, "CYCLING")), Span.Day, Metric.Sessions).plannedValue)
    }

    @Test fun sessionsAreDonePartlyDoneOrMissed() {
        val monday = LocalDate(2026, 12, 28)
        fun went(updated: LocalDate?, vararg done: Activity) = outcomes(scheduled, done.toList(), updated).mapKeys { it.key.workout.id }.mapValues { it.value.went }
        // Monday's session is 5 km or 30 min.
        assertEquals(mapOf(0 to Went.Done), went(monday, activity(monday, hours = 0.4, km = 4.0)))
        assertEquals(Outcome(Went.Partly, "Partly done, 2 km"), outcomes(scheduled, listOf(activity(monday, hours = 0.1, km = 2.0)), monday).values.single())
        assertEquals(mapOf(0 to Went.Missed), went(today, activity(monday, "CYCLING")))
        // Not missed until the watch has been read on a later day.
        assertEquals(emptyMap(), went(monday))
        assertEquals(emptyMap(), went(null))
        assertEquals(Went.Missed, went(null, activity(today))[0])
    }

    @Test fun oneActivityDoesNotCountForTwoSessions() {
        val two = listOf(workout(0, 1), workout(1, 1)).map { Scheduled(plan, it) }
        val day = LocalDate(2026, 12, 28)
        assertEquals(listOf(Went.Done, Went.Missed), outcomes(two, listOf(activity(day)), today).values.map { it.went })
    }

    @Test fun longestIsNotASum() {
        val b = bucket(listOf(activity(LocalDate(2026, 12, 28), hours = 2.0), activity(LocalDate(2026, 12, 29))), Span.Week, Metric.Longest)
        assertEquals(2.0, b.total)
    }

    @Test fun sportFilterAppliesToBoth() {
        val b = bucket(listOf(activity(LocalDate(2026, 12, 28))), Span.Week, Metric.Hours, Sport.Strength)
        assertEquals(0.0 to 0.5, b.doneValue to b.plannedValue)
    }

    @Test fun barsHaveNoGapsOrOverlaps() = Span.entries.forEach { span ->
        val all = buckets(listOf(activity(LocalDate(2026, 1, 31))), scheduled, today, span, Metric.Hours, null)
        all.zipWithNext().forEach { (a, b) -> assertEquals(a.end.toEpochDays() + 1, b.start.toEpochDays()) }
        assertEquals(1, all.sumOf { it.done.size })
        assertEquals(3, all.sumOf { it.planned.size })
    }

    @Test fun axisIsRound() {
        assertEquals(listOf(0.0, 1.0, 2.0, 3.0, 4.0), ticks(3.4, whole = false))
        assertEquals(listOf(0.0, 1.0, 2.0), ticks(2.0, whole = true))
        listOf(0.3, 1.0, 7.5, 42.0, 999.0, 12_345.0).forEach { top ->
            val t = ticks(top, whole = false)
            assertTrue(t.last() >= top && t.size in 3..6, "$top: $t")
        }
        assertEquals(listOf("0", "0.5", "0.25", "20"), listOf(0.0, 0.5, 0.25, 20.0).map(::formatTick))
    }

    @Test fun zoomingChangesSpanAndStopsAtTheEnds() {
        val view = ProgressView(today)
        assertEquals(Span.Week to Metric.Hours, view.span to view.metric)
        repeat(20) { view.zoom(1.2f) }
        assertEquals(Span.Day to WIDEST, view.span to view.width)
        repeat(40) { view.zoom(0.8f) }
        assertEquals(Span.Month to NARROWEST, view.span to view.width)
    }
}
