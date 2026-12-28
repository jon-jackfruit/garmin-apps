package dev.jackfruit.training

import com.garmin.fit.FitDecoder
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

    @Test fun savedDataSurvivesARoundTrip() {
        val saved = Saved(standardPlans.mapIndexed { i, s -> plan(s, i.toLong()) })
        assertEquals(saved, Json.decodeFromString<Saved>(Json.encodeToString(Saved.serializer(), saved)))
    }
}
