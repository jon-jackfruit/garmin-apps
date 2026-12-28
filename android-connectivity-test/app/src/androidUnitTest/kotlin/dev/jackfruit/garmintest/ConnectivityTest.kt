package dev.jackfruit.garmintest

import com.garmin.fit.FitDecoder
import com.garmin.fit.Schedule
import com.garmin.fit.WktStepDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ConnectivityTest {
    private val start = LocalDate.of(2026, 12, 28)

    @Test fun intervalsKeepDistancePaceAndRepeat() {
        val m = FitDecoder().decode(FitFiles.workoutFile(sampleWeek[1], start).bytes.inputStream())
        assertEquals("TEST 4x400m", m.workoutMesgs.single().wktName)
        assertEquals(5, m.workoutStepMesgs.size)
        val fast = m.workoutStepMesgs[1]
        assertEquals(400f, fast.durationDistance, 0.01f)
        assertEquals(1000f / pace(4, 45), fast.customTargetSpeedLow, 0.001f)
        assertEquals(1000f / pace(4, 15), fast.customTargetSpeedHigh, 0.001f)
        val repeat = m.workoutStepMesgs[3]
        assertEquals(WktStepDuration.REPEAT_UNTIL_STEPS_CMPLT, repeat.durationType)
        assertEquals(1L, repeat.durationStep)
        assertEquals(4L, repeat.targetValue)
    }

    @Test fun strengthUsesReps() {
        val m = FitDecoder().decode(FitFiles.workoutFile(sampleWeek[2], start).bytes.inputStream())
        assertEquals(9, m.workoutStepMesgs.size)
        assertEquals(10L, m.workoutStepMesgs[0].durationReps)
    }

    @Test fun everyScheduleEntryPointsAtAWorkoutFile() {
        val ids = sampleWeek.map {
            FitDecoder().decode(FitFiles.workoutFile(it, start).bytes.inputStream()).fileIdMesgs.single()
                .let { id -> Triple(id.manufacturer, id.serialNumber, id.timeCreated.timestamp) }
        }
        val entries = FitDecoder().decode(FitFiles.scheduleFile(sampleWeek, start).bytes.inputStream()).scheduleMesgs
        assertEquals(ids, entries.map { Triple(it.manufacturer, it.serialNumber, it.timeCreated.timestamp) })
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(entries.all { it.type == Schedule.WORKOUT })
    }

    @Test fun recognisesOwnFiles() {
        assertEquals("workout \"TEST Tempo\"  [from this app]",
            FitFiles.describePlan(FitFiles.workoutFile(sampleWeek[3], start).bytes.inputStream()))
        assertEquals("5 scheduled  [from this app]",
            FitFiles.describePlan(FitFiles.scheduleFile(sampleWeek, start).bytes.inputStream()))
    }

    @Test fun dumpsEveryMessage() {
        val lines = FitFiles.dump(FitFiles.scheduleFile(sampleWeek, start).bytes)
        assertEquals(7, lines.size)
        assertTrue(lines.last(), lines.last().startsWith("schedule: ") && "serial_number=165001" in lines.last())
    }

    @Test fun weekHasCreatorCapabilitiesAndExerciseNames() {
        val m = FitDecoder().decode(FitFiles.workoutFile(sampleWeek[2], start).bytes.inputStream())
        assertTrue(m.fileIdMesgs.single().timeCreated.date.toInstant() < start.atStartOfDay().toInstant(java.time.ZoneOffset.UTC))
        assertEquals(32L, m.workoutMesgs.single().capabilities)
        assertEquals(1, m.fileCreatorMesgs.size)
        assertEquals(3, m.exerciseTitleMesgs.size)
    }

    @Test fun calendarEntriesMatchTheirWorkouts() {
        val workouts = sampleWeek.map { FitFiles.readWorkout(FitFiles.workoutFile(it, start).bytes)!! }
        val entries = FitFiles.readSchedule(FitFiles.scheduleFile(sampleWeek, start).bytes)
        assertEquals(workouts.map { it.id }, entries.map { it.workout })
        assertEquals(sampleWeek.map { start.plusDays(it.day.toLong()) }, entries.map { it.date })
        assertEquals(null, FitFiles.readWorkout(FitFiles.scheduleFile(sampleWeek, start).bytes))
    }

    @Test fun formatTestsHaveDifferentNamesAndIds() {
        val all = FitFiles.formatTests(start.atTime(12, 0)).map { FitDecoder().decode(it.bytes.inputStream()) }
        assertEquals(listOf("FORMAT A", "FORMAT B", "FORMAT C", "FORMAT D"), all.map { it.workoutMesgs.single().wktName })
        assertEquals(4, all.map { it.fileIdMesgs.single().timeCreated.timestamp }.toSet().size)
    }

    @Test fun readsWatchCapabilities() {
        val xml = """<Device><MassStorageMode>
            <DataType><Name>FIT_TYPE_4</Name><File><Location><Path>Garmin/Activity</Path></Location><TransferDirection>OutputFromUnit</TransferDirection></File></DataType>
            <DataType><Name>FIT_TYPE_7</Name><File><Location><Path>Garmin/Sched</Path></Location><TransferDirection>OutputFromUnit</TransferDirection></File>
            <File><Location><Path>Garmin/NewFiles</Path></Location><TransferDirection>InputToUnit</TransferDirection></File></DataType>
            </MassStorageMode></Device>"""
        assertEquals(mapOf(7 to "Garmin/NewFiles"), acceptedFitTypes(xml))
    }

    @Test fun parsesGarminActivities() {
        val json = """[{"activityName":"Leeds Running","startTimeLocal":"2026-12-27 08:12:33","activityType":{"typeKey":"running"},
            "distance":5012.3,"duration":1510.2,"averageHR":148.0},{"activityName":"Strength","startTimeLocal":"2026-12-26 18:00:00"}]"""
        val lines = GarminPersonalApi.parseActivities(json)
        assertEquals("2026-12-27 08:12  Leeds Running (running)  5.01 km  25:10  148 bpm", lines[0])
        assertEquals("2026-12-26 18:00  Strength ()", lines[1])
    }

    @Test fun intervalsPayloadHasDatesAndFiles() {
        val p = IntervalsIcu.payload(sampleWeek, start)
        assertEquals(5, p.length())
        assertEquals("2027-01-03T00:00:00", p.getJSONObject(4).getString("start_date_local"))
        assertEquals("WeightTraining", p.getJSONObject(2).getString("type"))
        assertTrue(p.getJSONObject(0).getString("file_contents_base64").isNotEmpty())
    }
}
