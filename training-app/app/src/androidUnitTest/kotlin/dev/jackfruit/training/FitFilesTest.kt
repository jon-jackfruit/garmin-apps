package dev.jackfruit.training

import com.garmin.fit.BufferEncoder
import com.garmin.fit.DateTime
import com.garmin.fit.File
import com.garmin.fit.FileIdMesg
import com.garmin.fit.Fit
import com.garmin.fit.FitDecoder
import com.garmin.fit.Intensity
import com.garmin.fit.LapMesg
import com.garmin.fit.RecordMesg
import com.garmin.fit.SessionMesg
import com.garmin.fit.WktStepTarget
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FitFilesTest {
    private val monday = LocalDate(2026, 12, 28)
    private fun plan(spec: PlanSpec, id: Long = 7) = Plan(id, 1_798_000_000, spec, monday, buildWorkouts(spec))
    private fun decode(f: FitFile) = FitDecoder().decode(f.bytes.inputStream())

    @Test fun everyStandardPlanMakesValidLinkedFiles() = standardPlans.forEach { spec ->
        val plan = plan(spec)
        val files = FitFiles.files(plan.workouts.map { Scheduled(plan, it) }).map(::decode)
        val ids = files.dropLast(1).map { it.fileIdMesgs.single().let { id -> id.serialNumber to id.timeCreated.timestamp } }
        assertEquals(plan.workouts.size, ids.toSet().size)
        assertEquals(ids, files.last().scheduleMesgs.map { it.serialNumber to it.timeCreated.timestamp })
        files.dropLast(1).zip(plan.workouts).forEach { (file, workout) ->
            val message = file.workoutMesgs.single()
            assertEquals(workout.name, message.wktName)
            assertEquals(message.numValidSteps, file.workoutStepMesgs.size)
            assertEquals(file.workoutStepMesgs.indices.toList(), file.workoutStepMesgs.map { it.messageIndex })
        }
    }

    @Test fun scheduleUsesTheRightDates() {
        val plan = plan(standardPlans.first())
        val entry = decode(FitFiles.files(listOf(Scheduled(plan, plan.workouts.first()))).last()).scheduleMesgs.single()
        // Tuesday 29 December 2026 at noon, counted from the FIT epoch.
        assertEquals(java.time.LocalDateTime.of(2026, 12, 29, 12, 0), java.time.LocalDateTime.of(1989, 12, 31, 0, 0).plusSeconds(entry.scheduledTime))
    }

    @Test fun targetsAreKept() {
        val timed = plan(standardPlans.first { it.name == "Faster 5K" })
        val steps = decode(FitFiles.files(listOf(Scheduled(timed, timed.workouts.first()))).first()).workoutStepMesgs
        assertEquals(WktStepTarget.HEART_RATE, steps[0].targetType)
        assertEquals(2L, steps[0].targetHrZone)
        assertEquals(WktStepTarget.SPEED, steps[1].targetType)
        assertTrue(steps[1].customTargetSpeedLow < steps[1].customTargetSpeedHigh)
        assertEquals(3.1f, steps[1].customTargetSpeedLow, 0.2f)
    }

    @Test fun everyReadyMadeSessionAndExerciseMakesAValidFile() {
        val plan = plan(standardPlans.first())
        val every = Template("All", "", Sport.Strength, Exercise.entries.map { sets(it, 2, 30) })
        (templates + every).forEach { t ->
            val (changed, workout) = plan.with(draft(plan, monday, t))
            val file = decode(FitFiles.files(listOf(Scheduled(changed, workout))).first())
            assertEquals(t.name, file.workoutMesgs.single().wktName)
            val used = t.items.flatMap { if (it is Repeat) it.steps else listOf(it as Step) }.mapNotNull { it.exercise }.distinct()
            assertEquals(used.map { it.label }, file.exerciseTitleMesgs.map { it.getWktStepName(0) })
        }
    }

    @Test fun plansSavedByTheFirstVersionStillLoad() {
        val old = Json.encodeToString(Saved.serializer(), Saved(listOf(plan(standardPlans.first()))))
        assertTrue("nextId" !in old && "note" !in old) // unset values are left out, as before these fields existed
        assertEquals(30, Json.decodeFromString<Saved>(old).plans.single().workouts.size)
    }

    @Test fun savedDataSurvivesARoundTrip() {
        val saved = Saved(standardPlans.mapIndexed { i, s -> plan(s, i.toLong()) })
        assertEquals(saved, Json.decodeFromString<Saved>(Json.encodeToString(Saved.serializer(), saved)))
    }

    @Test fun fastestTimesComeFromTheRun() {
        val start = DateTime(1_200_000_000L)
        val encoder = BufferEncoder(Fit.ProtocolVersion.V1_0)
        encoder.write(FileIdMesg().apply { type = File.ACTIVITY; timeCreated = start })
        // Six kilometres at 5:00 a kilometre.
        for (t in 0L..1800L step 5) encoder.write(RecordMesg().apply { timestamp = DateTime(start.timestamp + t); distance = t / 0.3f })
        for ((from, kind) in listOf(0L to Intensity.WARMUP, 600L to Intensity.ACTIVE)) encoder.write(LapMesg().apply {
            startTime = DateTime(start.timestamp + from); totalDistance = 2000f; totalTimerTime = 600f; avgHeartRate = 140; intensity = kind
        })
        encoder.write(SessionMesg().apply {
            startTime = start; timestamp = DateTime(start.timestamp + 1800); sport = com.garmin.fit.Sport.RUNNING
            totalElapsedTime = 1800f; totalTimerTime = 1800f; totalDistance = 6000f
        })
        val run = FitFiles.activities("run.fit", encoder.close().inputStream()).single()
        assertEquals(setOf(1_000, 5_000), run.fastest!!.keys)
        assertEquals(300.0, run.fastest!!.getValue(1_000).toDouble(), 1.0)
        assertEquals(1500.0, run.fastest!!.getValue(5_000).toDouble(), 1.0)
        assertEquals(listOf(Lap(2000.0, 600.0, 140, "warmup"), Lap(2000.0, 600.0, 140)), run.laps)
        assertTrue(!needsReading(run))
        val goals = Goals(RaceGoal(10_000, 3000, monday, suggestedNeeds(10_000, 3000)), listOf(Achievement(Track(Kind.LongestRun), 12_000)))
        val saved = Saved(activities = listOf(run), goals = goals)
        assertEquals(saved, Json.decodeFromString<Saved>(Json.encodeToString(Saved.serializer(), saved)))
    }

    @Test fun weightsReachTheFile() {
        val plan = plan(standardPlans.first())
        val step = Step(Phase.Work, Length.Reps(8), exercise = Exercise.GobletSquat, kilos = 12.5, cue = "Slowly")
        val (changed, workout) = plan.with(draft(plan, monday, Template("Weights", "", Sport.Strength, listOf(step))))
        val sent = decode(FitFiles.files(listOf(Scheduled(changed, workout))).first()).workoutStepMesgs.single()
        assertEquals(12.5f, sent.exerciseWeight, 0.01f)
        val saved = Saved(listOf(changed), profile = Profile(setOf(Kit.Straps), listOf(Dumbbell(12.5, true)), 75.0, lifts = mapOf(Lift.Row to Best(12.5, 8))))
        assertEquals(saved, Json.decodeFromString<Saved>(Json.encodeToString(Saved.serializer(), saved)))
    }
}
