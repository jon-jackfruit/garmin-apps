package dev.jackfruit.garmintest

import com.garmin.fit.*
import java.io.InputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class FitFile(val name: String, val bytes: ByteArray)

/** Ways of writing a workout file. Each adds something, to find out what the watch insists on. */
enum class Format(val about: String) {
    BASIC("only the fields in Garmin's FIT SDK example"),
    FULL("adds the creator record and capabilities flag"),
    PLAIN_STEPS("also leaves names off the steps"),

    /** Matches a workout the watch received from Garmin Connect, including naming Connect as the source. */
    LIKE_CONNECT("also names Garmin Connect as the source"),
}

/** What identifies a FIT file. A schedule entry points at its workout with these. */
data class FitIdentity(val manufacturer: Int?, val product: Int?, val serial: Long?, val created: Long?)

class FoundWorkout(val id: FitIdentity, val name: String)

class ScheduleEntry(val date: LocalDate, val workout: FitIdentity)

/** Writes and reads FIT files with Garmin's official FIT SDK. */
object FitFiles {
    private const val SERIAL = 165_001L
    private val fitEpoch = LocalDateTime.of(1989, 12, 31, 0, 0)

    private fun fitSeconds(t: LocalDateTime) = t.toEpochSecond(ZoneOffset.UTC) - fitEpoch.toEpochSecond(ZoneOffset.UTC)

    private fun maker(format: Format) =
        if (format == Format.LIKE_CONNECT) Manufacturer.GARMIN to GarminProduct.CONNECT else Manufacturer.DEVELOPMENT to 1

    /**
     * Fixed per workout and date, so that sending twice gives the same identity and the schedule can refer to it.
     * Set 30 days before the workout, because a file "created" in the future might be refused.
     */
    private fun createdAt(w: PlannedWorkout, start: LocalDate) =
        fitSeconds(start.plusDays(w.day - 30L).atStartOfDay()) + w.day

    /** The format the app sends. Every format was accepted, so this one names the app as a developer, not Garmin. */
    private val sent = Format.FULL

    /** The same short run written in every [Format]. */
    fun formatTests(now: LocalDateTime): List<FitFile> = Format.entries.mapIndexed { i, format ->
        val letter = 'A' + i
        val run = PlannedWorkout(0, "FORMAT $letter", PlanSport.RUN, sampleWeek[1].items)
        FitFile("GTFMT$letter.fit", workoutBytes(run, fitSeconds(now) - 60 * i, format))
    }

    fun workoutFile(w: PlannedWorkout, start: LocalDate): FitFile {
        val date = start.plusDays(w.day.toLong()).format(DateTimeFormatter.BASIC_ISO_DATE)
        return FitFile("GT$date.fit", workoutBytes(w, createdAt(w, start), sent))
    }

    private fun workoutBytes(w: PlannedWorkout, created: Long, format: Format): ByteArray {
        val steps = mutableListOf<WorkoutStepMesg>()
        fun add(step: Step) = steps.add(stepMesg(step, named = format < Format.PLAIN_STEPS).apply { messageIndex = steps.size })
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
            if (format >= Format.FULL) {
                messageIndex = 0
                capabilities = WorkoutCapabilities.TCX // the value Garmin Connect writes
            }
        }
        val creator = if (format >= Format.FULL) listOf(creator()) else emptyList()
        // Exercise names go in their own messages at the end, as Garmin Connect does.
        val exercises = w.items.flatMap { if (it is Repeat) it.steps else listOf(it as Step) }.mapNotNull { it.exercise }.distinct()
        val titles = exercises.mapIndexed { i, exercise ->
            val (category, name) = codes(exercise)
            ExerciseTitleMesg().apply { messageIndex = i; exerciseCategory = category; exerciseName = name; setWktStepName(0, exercise.label) }
        }
        return encode(listOf(fileId(File.WORKOUT, created, format)) + creator + header + steps + titles)
    }

    /** One file that puts every workout on its date in the watch's training calendar. */
    fun scheduleFile(plan: List<PlannedWorkout>, start: LocalDate): FitFile {
        val format = sent
        val entries = plan.map { w ->
            ScheduleMesg().apply {
                manufacturer = maker(format).first
                product = maker(format).second
                serialNumber = SERIAL
                timeCreated = DateTime(createdAt(w, start))
                type = Schedule.WORKOUT
                completed = Bool.FALSE
                scheduledTime = fitSeconds(start.plusDays(w.day.toLong()).atTime(12, 0))
            }
        }
        return FitFile("GTSCHED.fit", encode(listOf(fileId(File.SCHEDULES, fitSeconds(start.atStartOfDay()), format), creator()) + entries))
    }

    private fun creator() = FileCreatorMesg().apply { hardwareVersion = 0; softwareVersion = 1 }

    private fun fileId(kind: File, created: Long, format: Format) = FileIdMesg().apply {
        type = kind
        manufacturer = maker(format).first
        product = maker(format).second
        serialNumber = SERIAL
        timeCreated = DateTime(created)
    }

    private fun codes(exercise: Exercise): Pair<Int, Int> = when (exercise) {
        Exercise.GOBLET_SQUAT -> ExerciseCategory.SQUAT to SquatExerciseName.GOBLET_SQUAT
        Exercise.PUSH_UP -> ExerciseCategory.PUSH_UP to PushUpExerciseName.PUSH_UP
        Exercise.DUMBBELL_ROW -> ExerciseCategory.ROW to RowExerciseName.DUMBBELL_ROW
    }

    private fun stepMesg(s: Step, named: Boolean) = WorkoutStepMesg().apply {
        if (named) wktStepName = s.name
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
        s.exercise?.let {
            val (category, name) = codes(it)
            exerciseCategory = category
            exerciseName = name
        }
    }

    private fun encode(messages: List<Mesg>): ByteArray {
        val encoder = BufferEncoder(Fit.ProtocolVersion.V1_0)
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

    /** Null if the file is not a workout. */
    fun readWorkout(bytes: ByteArray): FoundWorkout? {
        val m = FitDecoder().decode(bytes.inputStream())
        val name = m.workoutMesgs.firstOrNull()?.wktName ?: return null
        val id = m.fileIdMesgs.firstOrNull() ?: return null
        return FoundWorkout(FitIdentity(id.manufacturer, id.product, id.serialNumber, id.timeCreated?.timestamp), name)
    }

    fun readSchedule(bytes: ByteArray): List<ScheduleEntry> =
        FitDecoder().decode(bytes.inputStream()).scheduleMesgs.mapNotNull { s ->
            val time = s.scheduledTime ?: return@mapNotNull null
            ScheduleEntry(
                fitEpoch.plusSeconds(time).toLocalDate(),
                FitIdentity(s.manufacturer, s.product, s.serialNumber, s.timeCreated?.timestamp),
            )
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
