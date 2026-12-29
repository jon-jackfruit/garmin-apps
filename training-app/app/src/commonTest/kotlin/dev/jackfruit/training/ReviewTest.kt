package dev.jackfruit.training

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ReviewTest {
    private val monday = LocalDate(2026, 12, 28)
    private fun plan(name: String, id: Long = 1) = standardPlans.first { it.name == name }.let { Plan(id, 1_798_000_000, it, monday, buildWorkouts(it)) }
    private fun Plan.all() = workouts.map { Scheduled(this, it) }

    private fun reply(items: List<Scheduled>, start: LocalDate = monday, goal: String = ""): String {
        val (sessions, calendar) = asJson(items)
        return """{"format": "$REPLY_FORMAT", "name": "New", "startDate": "$start", $goal "sessions": [${sessions.joinToString()}], "calendar": [${calendar.joinToString()}]}"""
    }

    private fun ready(text: String, today: LocalDate = monday) = assertIs<Reply.Ready>(readReply(text, today).also { if (it is Reply.Problem) println(it.message ?: it.text) }).plan
    private fun problem(text: String) = assertIs<Reply.Problem>(readReply(text, monday))

    @Test fun everyPlanAndSessionSurvivesTheTrip() {
        val strength = plan("Start strength")
        val sessions = templates.fold(strength) { plan, t -> plan.with(draft(plan, monday, t)).first }
        val weights = Template("Weights", "", Sport.Strength, listOf(Step(Phase.Work, Length.Reps(8), exercise = Exercise.SplitSquat, kilos = 12.5, cue = "Say \"up\" {slowly}")), "A note")
        val plans = standardPlans.map { plan(it.name) } + sessions + strength.with(draft(strength, monday, weights)).first
        plans.forEach { plan ->
            val new = ready(reply(plan.all()))
            assertEquals(plan.all().map { it.date to it.workout.name }.toSet(), new.sessions.map { it.date to it.name }.toSet())
            // Speeds are written as a time per kilometre, so they can be out by a second.
            fun List<Item>.flat() = flatMap { if (it is Repeat) it.steps else listOf(it as Step) }
            val before = plan.all().sortedBy { it.date }.flatMap { it.workout.items.flat() }
            val after = new.sessions.flatMap { it.items.flat() }
            assertEquals(before.map { it.copy(target = null) }, after.map { it.copy(target = null) })
            before.zip(after).forEach { (a, b) ->
                val was = a.target
                if (was is Target.Speed) assertTrue(kotlin.math.abs(was.low - (b.target as Target.Speed).low) < 40) else assertEquals(was, b.target)
            }
        }
    }

    @Test fun theLastPlanInAConversationIsUsed() {
        val first = reply(plan("First 5K").all())
        val last = first.replace("\"New\"", "\"Newer\"")
        assertEquals("Newer", ready("Use {this}:\n```json\n$first\n```\nor rather\n```json\n${last.replace("]}", "],}")}\n```\nGood luck!").name)
        assertEquals("New", ready(first.replace('"', '”')).name)
    }

    @Test fun badRepliesSayWhatIsWrong() {
        val good = reply(plan("Faster 5K").all())
        assertTrue("prompt" in problem(reviewPrompt(Saved(), monday)).text)
        assertEquals(null, problem("Hello").message)
        assertTrue("cut off" in problem(good.dropLast(40)).text)
        val message = problem(
            good.replaceFirst("\"zone\":2", "\"zone\":9").replaceFirst("\"day\":\"Tue\"", "\"day\":\"Wed\"").replaceFirst("\"repeat\"", "\"times\""),
        ).message!!
        assertTrue("\"zone\" must be a number from 1 to 5" in message, message)
        assertTrue("is a Tue, not \"Wed\"" in message, message)
        assertTrue("unknown field \"times\"" in message, message)
        assertTrue("before the startDate" in problem(reply(plan("First 5K").all(), LocalDate(2027, 1, 20))).message!!)
    }

    @Test fun theExampleInThePromptIsValid() {
        val prompt = reviewPrompt(Saved(), monday)
        val example = prompt.substringAfter("```json\n").substringBefore("\n```").replace(EXAMPLE_NAME, "Real")
        val new = ready(example, LocalDate(2030, 1, 1))
        assertEquals(4, new.sessions.size)
        assertEquals(NewGoal(10_000, 3_000, LocalDate(2030, 4, 7)), new.goal)
    }

    @Test fun aNewPlanKeepsThePastAndReplacesTheRest() {
        val old = plan("First 5K")
        val later = plan("Ride further", 2).copy(start = LocalDate(2027, 2, 1))
        val start = LocalDate(2027, 1, 13)
        val new = ready(reply(plan("More running").all().filter { it.date >= start }, start))
        assertEquals(old.all().count { it.date >= start } + later.workouts.size, replaced(listOf(old, later), new).size)
        val (kept, added) = withReview(listOf(old, later), new, 3, 5)
        assertEquals(old.all().filter { it.date < start }.map { it.workout }, kept.workouts)
        assertTrue(kept.end < LocalDate(2027, 1, 18))
        assertEquals(new.sessions.map { it.date }, added.all().map { it.date })
        assertTrue(added.all().all { it.date >= start })
        assertEquals(added.workouts.size, added.workouts.map { it.id }.toSet().size)
    }

    @Test fun aPlanPastedLateLeavesOutTheDaysThatHaveGone() {
        val today = LocalDate(2027, 1, 6)
        val new = ready(reply(plan("First 5K").all()), today)
        assertEquals(today, new.start)
        assertTrue(new.late > 0 && new.sessions.all { it.date >= today })
        assertTrue("in the past" in assertIs<Reply.Problem>(readReply(reply(plan("First 5K").all()), LocalDate(2028, 1, 1))).message!!)
    }

    @Test fun aNewGoalKeepsNeedsSetByHand() {
        val mine = Achievement(Track(Kind.LongestRun), 40_000)
        val needs = suggestedNeeds(MARATHON_METRES, 12_600).filter { it.track != mine.track } + mine
        val goals = Goals(RaceGoal(MARATHON_METRES, 12_600, LocalDate(2027, 10, 10), needs))
        val text = """"goal": {"race": "Marathon", "time": "3:45:00", "date": "2027-10-10"},"""
        val goal = assertNotNull(ready(reply(plan("First 5K").all(), goal = text)).goal)
        assertTrue(goals.changesTo(goal))
        assertEquals(13_500, goals.with(goal).race!!.seconds)
        assertEquals(40_000, goals.with(goal).need(mine.track))
        assertTrue(!goals.with(goal).changesTo(goal))
    }

    @Test fun milestonesAndAimsReachTheGoalPage() {
        val race = RaceGoal(HALF_METRES, 7_800, LocalDate(2027, 3, 6), suggestedNeeds(HALF_METRES, 7_800))
        val old = Milestone(Achievement(Track(Kind.LongestRun), 8_000), LocalDate(2026, 12, 20))
        val goals = Goals(race, milestones = listOf(old))
        val trial = Template("10K time trial", "", Sport.Run, listOf(Step(Phase.Work, Length.Metres(10_000))))
        val (plan, _) = plan("First 5K").let { it.with(draft(it, LocalDate(2027, 2, 14), trial)) }
        val text = """"milestones": [{"what": "Fastest 10K", "time": "1:05:00", "date": "2027-02-14"}], "aims": [{"what": "Longest run", "km": 16}],"""
        val new = ready(reply(plan.all(), goal = text))
        val changed = goals.with(new)
        val sub65 = Achievement(Track(Kind.Fastest10K), 3_900)
        assertEquals(listOf(old, Milestone(sub65, LocalDate(2027, 2, 14))), changed.milestones)
        assertEquals(race.copy(needs = listOf(Achievement(Track(Kind.LongestRun), 16_000))), changed.race)
        assertEquals("10K in under 1:05:00", describe(sub65))
        // The time trial shows where the plan leads.
        val planned = asDone(new.toPlan(1, 0).all(), emptyList(), monday, race.date, changed.milestones)
        assertEquals(LocalDate(2027, 2, 14), bar(sub65.track, changed, emptyList(), planned).plannedDate(3_900))
        assertEquals(goals, goals.with(ready(reply(plan.all()))))
        assertTrue("must be one of" in problem(reply(plan.all(), goal = text.replace("Fastest 10K", "Pull-ups"))).message!!)
        assertTrue("needs \"km\"" in problem(reply(plan.all(), goal = text.replace("\"km\": 16", "\"weeks\": 16"))).message!!)
    }

    @Test fun distancesFollowMyOwnPace() {
        val run = Activity("a", "a", LocalDateTime(2026, 12, 20, 8, 0), "RUNNING", 10_000.0, 4_500.0)
        assertEquals(450, easyPace(listOf(run), monday))
        val spec = PlanSpec("Half", Sport.Run, Goal.Hours, 0, 0, 4, setOf(7), easyPace = 450)
        assertEquals(16_000.0, totals(listOf(Step(Phase.Work, minutes(120), zone(2))), Sport.Run, spec).first, 1.0)
    }

    @Test fun thePromptHoldsTheTraining() {
        val today = LocalDate(2027, 1, 14)
        val laps = listOf(Lap(1000.0, 330.0, 150), Lap(200.0, 90.0, 120, "rest"))
        val run = Activity("a", "a", LocalDateTime(2027, 1, 12, 8, 0), "RUNNING", 5_000.0, 1_700.0, 148, workout = "Easy run", fastest = mapOf(1_000 to 320), laps = laps)
        val old = run.copy(id = "b", start = LocalDateTime(today.minus(100, DateTimeUnit.DAY), run.start.time), workout = "Long ago")
        val goals = Goals(RaceGoal(10_000, 3_000, today.plus(60, DateTimeUnit.DAY), suggestedNeeds(10_000, 3_000)))
        val prompt = reviewPrompt(Saved(listOf(plan("5K to 10K")), listOf(run, old), Profile(bodyWeight = 72.5), goals), today)
        listOf(
            "Today is Thu 14 January 2027", "10K in under 50:00", "60 days from now", "2027-01-12 PLANNED Running: ",
            "2027-01-12 DONE Running (\"Easy run\"): 5.0 km, 28:20, 5:40 /km, average heart rate 148",
            "1) 1.0 km 5:30 5:30 /km HR 150; 2) rest 0.2 km 1:30", "Body weight: 72.5 kg", "\"date\":\"2027-01-14\"",
        ).forEach { assertTrue(it in prompt, "Missing: $it\n$prompt") }
        assertTrue("Long ago" !in prompt)
        // Room to spare for the clipboard and for a chat.
        assertTrue(prompt.length < 60_000, "${prompt.length}")
    }
}
