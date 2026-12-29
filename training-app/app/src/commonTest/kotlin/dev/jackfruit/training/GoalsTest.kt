package dev.jackfruit.training

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.plus
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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
        assertEquals(listOf(Record(day(0), 10_000), Record(day(5), 22_000)), marks(Kind.WeekDistance, done))
        assertEquals(210, marks(Kind.WeekHours, done).last().value) // cycling counts towards hours
        assertEquals(12_000, marks(Kind.LongestRun, done).last().value)
    }

    private fun plan(spec: PlanSpec, id: Long = 1, start: LocalDate = monday) = Plan(id, 0, spec, start, buildWorkouts(spec))
    private fun spec(name: String) = standardPlans.first { it.name == name }

    @Test fun stepsAreTheWeeksThatGoFurther() {
        val course = course(listOf(plan(spec("5K to 10K"))), null, emptyList(), monday)!!
        val long = steps(Kind.LongestRun, course.sessions)
        assertEquals(long.map { it.value }.distinct().sorted(), long.map { it.value })
        assertEquals(Record(day(69), 10_000), long.last()) // the last Sunday
        assertTrue(long.none { it.date.monday() == day(21) }) // the fourth week is lighter
        assertEquals(emptyList(), steps(Kind.Fastest10K, course.sessions))
    }

    @Test fun stepsCountWhatWasDoneSinceThePlanBegan() {
        val plans = listOf(plan(spec("5K to 10K")))
        val before = activity(-20, km = 15.0)
        val first = steps(Kind.LongestRun, course(plans, null, emptyList(), monday)!!.sessions).first().value
        val done = listOf(before, activity(5, km = first * 0.96 / 1000)) // a little short is fine
        val bar = bars(course(plans, null, done, day(8)), done).first { it.kind == Kind.LongestRun }
        assertEquals(15_000, bar.best!!.value)
        assertEquals(day(5), bar.date(bar.steps[0]))
        assertEquals(bar.steps[1], bar.next)
    }

    @Test fun aTimeHasToBeUnderTheStep() {
        assertTrue(Kind.Fastest5K.meets(1499, 1500) && !Kind.Fastest5K.meets(1500, 1500))
        assertTrue(Kind.LongestRun.meets(9_500, 10_000) && !Kind.LongestRun.meets(9_499, 10_000))
        assertTrue(!Kind.Strength.meets(39, 40))
    }

    @Test fun strengthCountsSessionsAcrossMissedWeeks() {
        val running = plan(spec("5K to 10K"))
        val plans = listOf(running.with(draft(running, day(1), templates.first { it.name == "Strength for runners" }).copy(weekly = true)).first)
        val done = strength(-7, 1, 15)
        val bar = bars(course(plans, null, done, day(16)), done).first { it.kind == Kind.Strength }
        assertEquals(2, bar.best!!.value)
        assertEquals((1..running.spec.weeks).toList(), bar.steps.map { it.value })
        assertEquals(listOf(1, 2), bar.steps.filter(bar::done).map { it.value })
        // Without a plan there is nothing to count from.
        assertTrue(bars(null, done).none { it.kind == Kind.Strength })
    }

    @Test fun everyWeekHasOneMainThing() {
        val goal = RaceGoal(10_000, 3_600, day(80))
        val base = plan(spec("5K to 10K"))
        val trial = Template("Time trial", "", Sport.Run, listOf(Step(Phase.Work, Length.Metres(5_000))))
        val plans = listOf(base.with(draft(base, day(16), trial).copy(aim = Aim(5_000, 1_800))).first)
        val done = listOf(activity(16, km = 5.0, fastest = mapOf(5_000 to 1_790)))
        val weeks = weeks(course(plans, goal, done, day(17))!!)
        assertEquals((0 until base.spec.weeks).map { day(it * 7) } + day(77), weeks.map { it.monday })
        assertEquals(Kind.LongestRun, weeks[0].kind)
        assertEquals("5K in under 30:00" to day(16), describe(weeks[2]) to weeks[2].doneOn)
        assertTrue(weeks[3].lighter)
        // A very long run in the first week does not tick off the weeks to come.
        val early = weeks(course(plans, goal, listOf(activity(5, km = 30.0)), day(17))!!)
        assertEquals(listOf(day(5)), early.mapNotNull { it.doneOn })
        assertTrue(weeks.last().race && weeks.last().goal == Record(day(80), 3_600))
        // Sessions after the race are not on the way to it.
        assertEquals(5, weeks(course(plans, goal.copy(date = day(30)), done, day(17))!!).size)
    }

    @Test fun aCourseJoinsPlansThatFollowEachOther() {
        val now = plan(spec("5K to 10K"))
        val before = plan(spec("First 5K"), 2).let { it.copy(start = monday.plus(-7 * it.spec.weeks, DateTimeUnit.DAY)) }
        val old = now.copy(id = 3, start = day(-400))
        assertEquals(before.start, course(listOf(old, now, before), null, emptyList(), monday)!!.start)
        assertEquals(monday, course(listOf(old, now), null, emptyList(), day(-3))!!.start) // about to begin
        assertNull(course(listOf(old), null, emptyList(), monday))
        assertNull(course(emptyList(), RaceGoal(5_000, 1_500, day(9)), emptyList(), monday))
        // A race from before the plans is over.
        assertNull(course(listOf(now), RaceGoal(5_000, 1_500, day(-9)), emptyList(), monday)!!.race)
    }

    @Test fun plansForATimeAimForItOnTheLastDay() {
        assertEquals(listOf(Aim(5_000, 1_590)), plan(spec("Faster 5K")).workouts.mapNotNull { it.aim })
        val half = spec("Faster 5K").copy(raceMetres = 21_100, current = 7_800, target = 7_200)
        assertEquals(HALF_METRES, buildWorkouts(half).last().aim!!.metres)
    }

    @Test fun whatAnOlderBuildSavedIsKept() {
        val timed = plan(spec("Faster 5K")).let { p -> p.copy(workouts = p.workouts.map { it.copy(aim = null) }) }
        val running = plan(spec("5K to 10K"), 2)
        val day = running.date(running.workouts.first())
        val old = """{"plans": ${Json.encodeToString(listOf(timed, running))}, "goals": {
            "race": {"metres": 21098, "seconds": 7800, "date": "2027-06-06", "needs": [{"track": {"kind": "LongestRun"}, "value": 18000}]},
            "added": [{"track": {"kind": "Strength", "perWeek": 2}, "value": 6}], "showPlans": false,
            "milestones": [{"what": {"track": {"kind": "Fastest10K"}, "value": 3900}, "date": "$day"}, {"what": {"track": {"kind": "LongestRun"}, "value": 9000}, "date": "$day"}]}}"""
        val json = Json { ignoreUnknownKeys = true }
        val new = json.decodeFromString<Saved>(old).upgraded()
        assertEquals(RaceGoal(HALF_METRES, 7_800, LocalDate(2027, 6, 6)), new.goal)
        assertEquals(setOf(Aim(5_000, 1_590), Aim(10_000, 3_900)), new.plans.flatMap { p -> p.workouts.mapNotNull { it.aim } }.toSet())
        assertEquals(new, json.decodeFromString<Saved>(json.encodeToString(new)).upgraded())
    }

    @Test fun startingTargetsAreSensible() = races.forEach { metres ->
        assertTrue(startingTarget(metres, emptyList()) in raceRange(metres))
        val target = startingTarget(metres, listOf(ran(5_000, 1500)))
        assertEquals(0, target % raceStep(metres))
        assertTrue(target < equivalent(1500, 5_000, metres), "$metres: $target")
    }

    @Test fun onlyWhatImprovedMoves() {
        val before = listOf(activity(0, km = 21.0), activity(2, km = 9.0))
        val after = before + activity(7, km = 25.2, minutes = 130)
        val moved = moved(bars(null, before), bars(null, after)).associateBy { it.bar.kind }
        assertEquals(setOf(Kind.LongestRun, Kind.WeekHours), moved.keys) // the first week ran 30 km
        assertEquals(21_000, moved.getValue(Kind.LongestRun).before)
        assertEquals("4.2 km further", formatGain(Kind.LongestRun, 21_000, 25_200))
        // A step in the plan counts even when it is no best.
        val plans = listOf(plan(spec("5K to 10K")))
        val long = activity(-9, km = 30.0, minutes = 200)
        fun bars(all: List<Activity>) = bars(course(plans, null, all, day(8)), all)
        val step = moved(bars(listOf(long)), bars(listOf(long, activity(5, km = 6.0, minutes = 40)))).first { it.bar.kind == Kind.LongestRun }
        assertEquals(30_000, step.bar.best!!.value)
        assertTrue(step.steps.isNotEmpty())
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
        assertEquals(15_500, state.moved.first { it.bar.kind == Kind.LongestRun }.bar.best!!.value)
        assertEquals(Screen.Home, update(listOf(first), listOf(first, activity(7, km = 2.0, minutes = 9))).first.screen)
        assertEquals(Screen.Home, update(emptyList(), listOf(first)).first.screen)
    }

    @Test fun words() {
        assertEquals("Sub-3 marathon", goalTitle(RaceGoal(MARATHON_METRES, 10_800, monday)))
        assertEquals("Sub-3:30 marathon", goalTitle(RaceGoal(MARATHON_METRES, 12_600, monday)))
        assertEquals("Sub-25 5K", goalTitle(RaceGoal(5_000, 1500, monday)))
        assertEquals("Sub-1:26 half marathon", goalTitle(RaceGoal(HALF_METRES, 5160, monday)))
        assertEquals("Sub 1:26", formatStep(Kind.FastestHalf, 5160))
        assertEquals("Sub 1:10:00", formatStep(Kind.Fastest10K, 4200))
        assertEquals("24.9 km", formatBest(Kind.LongestRun, 24_990))
    }
}
