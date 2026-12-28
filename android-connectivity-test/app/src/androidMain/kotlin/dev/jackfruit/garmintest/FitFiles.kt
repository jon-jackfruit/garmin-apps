package dev.jackfruit.garmintest

import com.garmin.fit.*
import java.io.InputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class FitFile(val name: String, val bytes: ByteArray)

/** Writes and reads FIT files with Garmin's official FIT SDK. */
object FitFiles {
    private const val PRODUCT = 1
    private const val SERIAL = 165_001L
    private val fitEpoch = LocalDateTime.of(1989, 12, 31, 0, 0)

    private fun fitSeconds(t: LocalDateTime) = t.toEpochSecond(ZoneOffset.UTC) - fitEpoch.toEpochSecond(ZoneOffset.UTC)

    /** Fixed per workout and date, so that sending twice gives the same identity and the schedule can refer to it. */
    private fun createdAt(w: PlannedWorkout, start: LocalDate) =
        fitSeconds(start.plusDays(w.day.toLong()).atStartOfDay()) + w.day

    fun workoutFile(w: PlannedWorkout, start: LocalDate): FitFile {
        val steps = mutableListOf<WorkoutStepMesg>()
        fun add(step: Step) = steps.add(stepMesg(step).apply { messageIndex = steps.size })
        for (item in w.items) when (item) {
            is Step -> add(item)
            is Repeat -> {
                val first = steps.size
                item.steps.forEach(::add)
                steps.add(WorkoutStepMesg().apply {
                    messageIndex = steps.size
                    durationType = WktStepDuration.REPEAT_UNTIL_STEPS_CMPLT
                    durationStep = first.toLong()
                    targetType = WktStepTarget.OPEN
                    targetValue = item.times.toLong()
                })
            }
        }
        val header = WorkoutMesg().apply {
            wktName = w.name
            sport = if (w.sport == PlanSport.RUN) Sport.RUNNING else Sport.TRAINING
            subSport = if (w.sport == PlanSport.RUN) SubSport.GENERIC else SubSport.STRENGTH_TRAINING
            numValidSteps = steps.size
        }
        val date = start.plusDays(w.day.toLong()).format(DateTimeFormatter.BASIC_ISO_DATE)
        return FitFile("GT$date.fit", encode(listOf(fileId(File.WORKOUT, createdAt(w, start)), header) + steps))
    }

    /** One file that puts every workout on its date in the watch's training calendar. */
    fun scheduleFile(plan: List<PlannedWorkout>, start: LocalDate): FitFile {
        val entries = plan.map { w ->
            ScheduleMesg().apply {
                manufacturer = Manufacturer.DEVELOPMENT
                product = PRODUCT
                serialNumber = SERIAL
                timeCreated = DateTime(createdAt(w, start))
                type = Schedule.WORKOUT
                completed = Bool.FALSE
                scheduledTime = fitSeconds(start.plusDays(w.day.toLong()).atTime(12, 0))
            }
        }
        return FitFile("GTSCHED.fit", encode(listOf(fileId(File.SCHEDULES, fitSeconds(start.atStartOfDay()))) + entries))
    }

    private fun fileId(kind: File, created: Long) = FileIdMesg().apply {
        type = kind
        manufacturer = Manufacturer.DEVELOPMENT
        product = PRODUCT
        serialNumber = SERIAL
        timeCreated = DateTime(created)
    }

    private fun stepMesg(s: Step) = WorkoutStepMesg().apply {
        wktStepName = s.name
        intensity = when (s.phase) {
            Phase.WARMUP -> Intensity.WARMUP
            Phase.WORK -> Intensity.ACTIVE
            Phase.REST -> Intensity.REST
            Phase.COOLDOWN -> Intensity.COOLDOWN
        }
        when (val length = s.length) {
            is Length.Seconds -> { durationType = WktStepDuration.TIME; durationTime = length.value.toFloat() }
            is Length.Metres -> { durationType = WktStepDuration.DISTANCE; durationDistance = length.value.toFloat() }
            is Length.Reps -> { durationType = WktStepDuration.REPS; durationReps = length.value.toLong() }
        }
        if (s.fastPace != null && s.slowPace != null) {
            targetType = WktStepTarget.SPEED
            targetValue = 0L // 0 means "use the custom range"
            customTargetSpeedLow = 1000f / s.slowPace
            customTargetSpeedHigh = 1000f / s.fastPace
        } else {
            targetType = WktStepTarget.OPEN
            targetValue = 0L
        }
        when (s.exercise) {
            Exercise.GOBLET_SQUAT -> { exerciseCategory = ExerciseCategory.SQUAT; exerciseName = SquatExerciseName.GOBLET_SQUAT }
            Exercise.PUSH_UP -> { exerciseCategory = ExerciseCategory.PUSH_UP; exerciseName = PushUpExerciseName.PUSH_UP }
            Exercise.DUMBBELL_ROW -> { exerciseCategory = ExerciseCategory.ROW; exerciseName = RowExerciseName.DUMBBELL_ROW }
            null -> Unit
        }
    }

    private fun encode(messages: List<Mesg>): ByteArray {
        val encoder = BufferEncoder(Fit.ProtocolVersion.V2_0)
        messages.forEach(encoder::write)
        return encoder.close()
    }

    /** Says what a workout or schedule file holds, and whether this app made it. */
    fun describePlan(input: InputStream): String {
        val m = FitDecoder().decode(input)
        val ours = m.fileIdMesgs.any { it.serialNumber == SERIAL } || m.scheduleMesgs.any { it.serialNumber == SERIAL }
        val what = m.workoutMesgs.firstNotNullOfOrNull { it.wktName }?.let { "workout \"$it\"" }
            ?: m.scheduleMesgs.size.takeIf { it > 0 }?.let { "$it scheduled" }
            ?: "nothing recognised"
        return what + if (ours) "  [from this app]" else ""
    }

    /** Every message and field, for comparing files. Serial numbers other than this app's are hidden. */
    fun dump(bytes: ByteArray): List<String> {
        val lines = mutableListOf<String>()
        val decode = Decode()
        val listener = MesgListener { mesg ->
            lines += mesg.name + ": " + mesg.fields.joinToString(", ") { f ->
                val hidden = f.name == "serial_number" && (f.value as? Number)?.toLong() != SERIAL
                "${f.name}=${if (hidden) "(hidden)" else f.value}"
            }
        }
        decode.read(bytes.inputStream(), listener)
        return lines
    }

    /** One line per session, including the planned workout's name if the activity was recorded from one. */
    fun summarise(input: InputStream): List<String> {
        val messages = FitDecoder().decode(input)
        val planned = messages.workoutMesgs.firstNotNullOfOrNull { it.wktName }
        val sets = messages.setMesgs.size
        return messages.sessionMesgs.map { s ->
            val start = s.startTime?.date?.let {
                it.toInstant().atZone(java.time.ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
            } ?: "?"
            describeActivity(
                start, s.sport?.name?.lowercase() ?: "activity",
                s.totalDistance?.toDouble(), s.totalTimerTime?.toDouble(), s.avgHeartRate?.toInt(),
            ) + (if (sets > 0) "  $sets sets" else "") + (planned?.let { "  [workout: $it]" } ?: "")
        }
    }
}
