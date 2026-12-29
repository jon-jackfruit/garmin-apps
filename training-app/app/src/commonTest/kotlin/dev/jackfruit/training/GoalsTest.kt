package dev.jackfruit.training

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GoalsTest {
    private val monday = LocalDate(2027, 3, 1)
    private fun day(n: Int) = monday.plus(n, DateTimeUnit.DAY)
    private fun activity(n: Int, sport: String = "RUNNING", km: Double = 10.0, minutes: Int = 60, fastest: Map<Int, Int>? = emptyMap()) = day(n).let {
        Activity("$n$sport", "$n$sport", LocalDateTime(it.year, it.month, it.day, 8, 0), sport, km * 1000, minutes * 60.0, fastest = fastest)
    }
    private fun strength(vararg days: Int) = days.map { activity(it, "STRENGTH_TRAINING", 0.0, 45) }
    private fun ran(metres: Int, seconds: Int, n: Int = 0) = activity(n, km = metres / 1000.0, fastest = mapOf(metres to seconds))

    @Test fun weeklyTotalsAddUpWithinAWeekOnly() {
        val done = listOf(activity(0), activity(5, km = 12.0), activity(7, km = 5.0), activity(1, "CYCLING", 40.0, 90))
        assertEquals(listOf(Record(day(0), 10_000), Record(day(5), 22_000)), marks(Track(Kind.WeekDistance), done))
        assertEquals(210, marks(Track(Kind.WeekHours), done).last().value) // cycling counts towards hours
        assertEquals(12_000, marks(Track(Kind.LongestRun), done).last().value)
    }

    @Test fun strengthWeeksStartAgainAfterAGap() {
        val done = strength(0, 2, 7, 9, 10, 14, 21, 23) // two sessions, three, one, two
        assertEquals(listOf(Record(day(2), 1), Record(day(9), 2)), marks(usualStrength, done))
        assertEquals(1, weeksInARow(usualStrength, done, day(24)))
        assertEquals(1, weeksInARow(usualStrength, done, day(30)))  // there is still time this week
        assertEquals(0, weeksInARow(usualStrength, done, day(35)))
        assertEquals(4, marks(Track(Kind.Strength, 1), done).last().value)
    }

    @Test fun theTimelineFillsUpToToday() {
        fun milestone(km: Int, n: Int) = Milestone(Achievement(Track(Kind.LongestRun), km * 1000), day(n))
        val goals = Goals(RaceGoal(HALF_METRES, 7800, day(100), emptyList()), milestones = listOf(milestone(8, 40), milestone(12, 41)))
        val spec = standardPlans.first()
        val running = Plan(1, 0, spec, monday, buildWorkouts(spec))
        val before = running.copy(id = 2, start = day(-70))
        val old = running.copy(id = 3, start = day(-300))
        assertEquals(day(-70), timeline(goals, emptyList(), listOf(old, running, before), day(20))!!.start)
        val line = timeline(goals, listOf(activity(3, km = 9.0)), listOf(running), day(20))!!
        assertEquals(listOf(true, false, false), line.points.map { it.done })
        assertEquals(1, line.next)
        val places = line.places(0.15f)
        assertTrue(places.zipWithNext().all { (a, b) -> b - a > 0.149f } && places.last() == 1f, "$places")
        assertEquals(places[0] / 2, line.filled(day(20), places), 0.001f)
        assertEquals(places[1], line.filled(day(41), places), 0.001f)
        assertEquals(1f, line.filled(day(200), places))
        assertNull(timeline(Goals(), emptyList(), listOf(running), day(20)))
    }

    @Test fun milestonesCanBeAddedMovedAndRemoved() {
        val long = Milestone(Achievement(Track(Kind.LongestRun), 12_000), day(30))
        val trial = Milestone(Achievement(Track(Kind.Fastest10K), 3_900), day(40))
        val both = Goals().replacing(null, trial).replacing(null, long)
        assertEquals(listOf(long, trial), both.milestones)
        val moved = long.copy(date = day(50))
        assertEquals(listOf(trial, moved), both.replacing(long, moved).milestones)
        assertEquals(listOf(trial), both.replacing(long, null).milestones)
    }

    @Test fun aTimeHasToBeUnderTheStep() {
        val exactly = bar(Track(Kind.Fastest5K), Goals(), listOf(ran(5_000, 1500)))
        assertEquals(1500, exactly.next)
        assertEquals("1 s to go", formatGap(Kind.Fastest5K, 1500, 1500))
        assertEquals(1440, bar(Track(Kind.Fastest5K), Goals(), listOf(ran(5_000, 1499))).next)
    }

    @Test fun barsStopAtTheGoalAndStayFull() {
        val race = RaceGoal(MARATHON_METRES, 3 * 3600, day(200), suggestedNeeds(MARATHON_METRES, 3 * 3600))
        val goals = Goals(race)
        val tenK = bar(Track(Kind.Fastest10K), goals, listOf(ran(10_000, 41 * 60 + 35)))
        assertEquals(listOf(44, 42, 41, 40, 39).map { it * 60 }, tenK.shown)
        assertEquals(listOf(1f, 1f), tenK.fill().take(2))
        assertEquals(25 / 60f, tenK.fill()[2], 0.01f)
        assertEquals(listOf(0f, 0f), tenK.fill().takeLast(2))
        val strong = bar(usualStrength, goals, strength(0, 2, 7, 9, 14, 16, 21, 23, 28, 30, 35, 37))
        assertTrue(strong.inPlace)
        assertEquals(listOf(2, 4) to listOf(1f, 1f), strong.shown to strong.fill())
    }

    @Test fun longLaddersKeepTheNextFewAndTheGoal() {
        val goals = Goals(RaceGoal(10_000, 2400, day(90), listOf(Achievement(Track(Kind.Fastest5K), 1140))))
        val b = bar(Track(Kind.Fastest5K), goals, listOf(ran(5_000, 1790)))
        assertEquals(listOf(2100, 1800, 1650, 1500, 1140), b.shown)
        assertEquals(listOf(2400, 2100), bar(Track(Kind.Fastest5K), Goals(), emptyList()).shown)
    }

    @Test fun everyBarFillsInOrder() {
        val values = Kind.entries.associateWith { k -> k.ladder.flatMap { listOf(it - 1, it, it + 1) } }
        listOf(null, 150, 180, 210, 240, 300).forEach { target ->
            val goals = Goals(target?.let { RaceGoal(MARATHON_METRES, it * 60, day(9), suggestedNeeds(MARATHON_METRES, it * 60)) })
            values.forEach { (kind, all) ->
                val track = if (kind == Kind.Strength) usualStrength else Track(kind)
                all.forEach { v ->
                    val base = bar(track, goals, emptyList())
                    val b = GoalBar(track, listOf(Record(monday, v)), base.steps, base.need)
                    assertTrue(b.shown.size in 1..5 && b.shown.distinct().size == b.shown.size, "$kind $v $target: ${b.shown}")
                    assertEquals(b.fill().sortedDescending(), b.fill(), "$kind $v $target")
                    b.need?.let { assertEquals(it, b.shown.last()) }
                }
            }
        }
    }

    @Test fun needsForAThreeHourMarathon() {
        val needs = suggestedNeeds(MARATHON_METRES, 3 * 3600).associate { it.track.kind to it.value }
        assertEquals(19 * 60, needs[Kind.Fastest5K])
        assertEquals(39 * 60, needs[Kind.Fastest10K])
        assertEquals(86 * 60, needs[Kind.FastestHalf])
        assertEquals(32_000 to 80_000, needs[Kind.LongestRun] to needs[Kind.WeekDistance])
        assertEquals(4, needs[Kind.Strength])
    }

    @Test fun editingAGoalKeepsWhatWasChanged() {
        val start = GoalDraft(HALF_METRES, 6000, day(100))
        val hours = Track(Kind.WeekHours)
        val changed = start.copy(changed = mapOf(Track(Kind.LongestRun) to 21_000, hours to 360), off = setOf(usualStrength))
        assertEquals(changed.goal, draft(changed.goal).goal)
        assertEquals(changed.goal, draft(changed.goal).copy(seconds = 5400).copy(seconds = 6000).goal)
        assertTrue(changed.goal.needs.none { it.track == usualStrength })
        // A quicker target moves the suggestions but not what was picked by hand.
        val faster = draft(changed.goal).copy(seconds = 5400).goal.needs.associate { it.track to it.value }
        assertEquals(21_000, faster[Track(Kind.LongestRun)])
        assertTrue(faster.getValue(Track(Kind.Fastest10K)) < changed.goal.needs.first { it.track.kind == Kind.Fastest10K }.value)
    }

    @Test fun startingTargetsAreSensible() = races.forEach { metres ->
        assertTrue(startingTarget(metres, emptyList()) in raceRange(metres))
        val target = startingTarget(metres, listOf(ran(5_000, 1500)))
        assertEquals(0, target % raceStep(metres))
        assertTrue(target < equivalent(1500, 5_000, metres), "$metres: $target")
    }

    @Test fun addedAndRemovedSteps() {
        val track = Track(Kind.LongestRun)
        val goals = Goals().adding(Achievement(track, 12_000)).removing(Achievement(track, 15_000))
        assertEquals(listOf(10_000, 12_000, 20_000), bar(track, goals, emptyList()).steps.filter { it in 10_000..20_000 })
        assertTrue(15_000 in bar(track, goals.adding(Achievement(track, 15_000)), emptyList()).steps)
        assertTrue(12_000 !in bar(track, goals.removing(Achievement(track, 12_000)), emptyList()).steps)
    }

    @Test fun onlyWhatImprovedMoves() {
        val before = listOf(activity(0, km = 21.0), activity(2, km = 9.0))
        val moved = moved(Goals(), before, before + activity(7, km = 25.2, minutes = 130)).associateBy { it.bar.track.kind }
        assertEquals(setOf(Kind.LongestRun, Kind.WeekHours), moved.keys) // the first week ran 30 km
        assertEquals(21_000 to 25_000, moved.getValue(Kind.LongestRun).let { it.before to it.reached })
        assertEquals("4.2 km further", formatGain(Kind.LongestRun, 21_000, 25_200))
        assertNull(moved.getValue(Kind.WeekHours).reached)
    }

    @Test fun fastestStretchIsFoundInsideARun() {
        // 2 km at 6:00 a kilometre, 1 km at 4:00, then 3 km at 6:00, with a point every 7 seconds.
        fun metres(t: Double) = if (t < 720) t / 0.36 else if (t < 960) 2000 + (t - 720) / 0.24 else 3000 + (t - 960) / 0.36
        val points = (0..2040 step 7).map { Moment(it.toDouble(), metres(it.toDouble())) }
        val best = fastest(points)
        assertEquals(setOf(1_000, 5_000), best.keys)
        assertTrue(best.getValue(1_000) in 239..243, "$best")
        assertTrue(best.getValue(5_000) in 1678..1682, "$best")
    }

    @Test fun jumpsAndStopsDoNotMakeAFastTime() {
        val jump = listOf(Moment(0.0, 0.0), Moment(300.0, 900.0), Moment(301.0, 1900.0), Moment(601.0, 2850.0))
        assertEquals(emptyMap(), fastest(jump))
        val pause = listOf(Moment(0.0, 0.0), Moment(150.0, 500.0), Moment(450.0, 500.0), Moment(600.0, 1000.0))
        assertEquals(600, fastest(pause)[1_000])
        assertEquals(emptyMap(), fastest(emptyList()))
    }

    private class FakeWatch(val file: List<Activity>) : Watch {
        var skipped = emptySet<String>()
        override val status = flowOf(WatchStatus.Ready)
        override suspend fun send(workouts: List<Scheduled>, progress: (String) -> Unit) = Unit
        override suspend fun fetch(known: Set<String>, progress: (String) -> Unit): List<Activity> {
            skipped = known
            return file.filter { it.file !in known }
        }
    }

    private fun update(saved: List<Activity>, onWatch: List<Activity>): Pair<AppState, FakeWatch> {
        val storage = object : Storage {
            var data = Saved(activities = saved)
            override fun load() = data
            override fun save(data: Saved) { this.data = data }
        }
        val watch = FakeWatch(onWatch)
        val state = AppState(storage, watch, CoroutineScope(Dispatchers.Unconfined), { day(20) to 0L }, { "" }, {})
        state.fetch()
        assertEquals(state.activities.toList(), storage.data.activities)
        return state to watch
    }

    @Test fun oldRunsAreReadAgainForTheirFastestTimes() {
        val old = activity(0, fastest = null)
        val gone = activity(1, fastest = null) // no longer on the watch
        val ride = activity(2, "CYCLING", fastest = null)
        val read = old.copy(fastest = mapOf(5_000 to 1500))
        val (state, watch) = update(listOf(ride, gone, old), listOf(read, ride))
        assertEquals(setOf(ride.file), watch.skipped)
        assertEquals(listOf(ride, gone, read), state.activities.toList())
        // Nothing new was done, so there is nothing to show.
        assertEquals(Screen.Home, state.screen)
        assertEquals("No new activities. Read more detail in 1 earlier run.", (state.task as TaskState.Done).message)
    }

    @Test fun newBestsOpenWhatMoved() {
        val first = activity(0)
        val further = activity(7, km = 15.5)
        val (state, _) = update(listOf(first), listOf(first, further))
        assertEquals(Screen.WhatMoved, state.screen)
        assertEquals(15_000, state.moved.first { it.bar.track.kind == Kind.LongestRun }.reached)
        assertEquals(Screen.Home, update(listOf(first), listOf(first, activity(7, km = 2.0, minutes = 9))).first.screen)
        assertEquals(Screen.Home, update(emptyList(), listOf(first)).first.screen)
    }

    private fun planned(spec: PlanSpec, until: LocalDate? = null) =
        Plan(1, 0, spec, monday, buildWorkouts(spec)).let { plan -> asDone(plan.workouts.map { Scheduled(plan, it) }, emptyList(), monday, until) }

    @Test fun plansShowWhereTheyLead() {
        val spec = standardPlans.first { it.name == "5K to 10K" }
        val done = listOf(activity(-3, km = 5.0))
        val b = bar(Track(Kind.LongestRun), Goals(), done, planned(spec))
        assertEquals(Record(day(69), 10_000), b.plan.last()) // the last Sunday
        assertEquals(day(69), b.plannedDate(10_000))
        assertEquals(5_000, b.best)
        assertEquals(1f, b.plannedFill()[b.shown.indexOf(10_000)])
        // A race before the end of the plan only gets the sessions up to then.
        assertTrue(bar(Track(Kind.LongestRun), Goals(), done, planned(spec, day(30))).plan.last().value < 10_000)
        // Nothing to show once more than that has been run.
        assertTrue(bar(Track(Kind.LongestRun), Goals(), listOf(activity(-3, km = 12.0)), planned(spec)).plan.isEmpty())
    }

    @Test fun strengthAddedToARunningPlanCounts() {
        val start = LocalDate(2026, 12, 28)
        val today = LocalDate(2026, 12, 29)
        val spec = standardPlans.first { it.name == "More running" }.copy(target = 150, weeks = 4)
        val strength = templates.first { it.name == "Strength for runners" }
        val plan = listOf(today, LocalDate(2027, 1, 1)).fold(Plan(1, 0, spec, start, buildWorkouts(spec))) { p, date ->
            p.with(draft(p, date, strength).copy(weekly = true)).first
        }
        val goals = Goals(RaceGoal(HALF_METRES, 7200, LocalDate(2027, 4, 25), suggestedNeeds(HALF_METRES, 7200)))
        val sessions = plan.workouts.map { Scheduled(plan, it) }
        val doneToday = Activity("s", "s", LocalDateTime(2026, 12, 29, 12, 0), "STRENGTH_TRAINING", seconds = 2700.0)
        // The same whether or not today's session is done.
        listOf(emptyList(), listOf(doneToday)).forEach { done ->
            val b = bar(usualStrength, goals, done, asDone(sessions, done, today, goals.race!!.date))
            assertEquals(Record(LocalDate(2027, 1, 22), 4), b.plan.last())
            assertEquals(listOf(1f, 1f), b.plannedFill())
        }
        assertEquals("This week: 1 of 2 done", strengthThisWeek(usualStrength, listOf(doneToday), today))
    }

    @Test fun onlyATimedPlanAimsForATime() {
        val b = bar(Track(Kind.Fastest5K), Goals(), emptyList(), planned(standardPlans.first { it.name == "Faster 5K" }))
        assertEquals(listOf(26 * 60 + 30), b.plan.map { it.value })
        assertTrue(bar(Track(Kind.Fastest10K), Goals(), emptyList(), planned(standardPlans.first { it.name == "5K to 10K" })).plan.isEmpty())
    }

    @Test fun words() {
        assertEquals("Sub-3 marathon", goalTitle(RaceGoal(MARATHON_METRES, 10_800, monday, emptyList())))
        assertEquals("Sub-3:30 marathon", goalTitle(RaceGoal(MARATHON_METRES, 12_600, monday, emptyList())))
        assertEquals("Sub-25 5K", goalTitle(RaceGoal(5_000, 1500, monday, emptyList())))
        assertEquals("Sub-1:26 half marathon", goalTitle(RaceGoal(HALF_METRES, 5160, monday, emptyList())))
        assertEquals("Sub 1:26", formatStep(Kind.FastestHalf, 5160))
        assertEquals("Sub 1:10:00", formatStep(Kind.Fastest10K, 4200))
        assertEquals("24.9 km", formatBest(Kind.LongestRun, 24_990))
        assertEquals("0.1 km to go", formatGap(Kind.LongestRun, 24_990, 25_000))
        assertEquals(listOf("7", "7.5", "8 h"), listOf(formatMark(Kind.WeekHours, 420, false), formatMark(Kind.WeekHours, 450, false), formatMark(Kind.WeekHours, 480, true)))
    }
}
