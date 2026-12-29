package dev.jackfruit.training

import com.garmin.fit.*
import kotlinx.datetime.toKotlinLocalDateTime
import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class FitFile(val name: String, val bytes: ByteArray)

/** Writes workouts and reads activities with Garmin's official FIT SDK. */
object FitFiles {
    private const val PRODUCT = 1
    const val PREFIX = "TRN"
    private val epoch = LocalDateTime.of(1989, 12, 31, 0, 0).toEpochSecond(ZoneOffset.UTC)

    /** The watch links a calendar entry to its workout by plan number and this time, so each must be unique. */
    private fun created(s: Scheduled) = s.plan.created - epoch - 10_000 + s.workout.id

    fun files(items: List<Scheduled>): List<FitFile> =
        items.mapIndexed { i, s -> FitFile("$PREFIX${i.toString().padStart(3, '0')}.fit", workout(s)) } +
            FitFile("${PREFIX}SCHED.fit", schedule(items))

    private fun workout(s: Scheduled): ByteArray {
        val w = s.workout
        val steps = mutableListOf<WorkoutStepMesg>()
        fun add(step: Step) = steps.add(message(step).apply { messageIndex = steps.size })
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
            messageIndex = 0
            wktName = w.name
            sport = when (w.sport) {
                dev.jackfruit.training.Sport.Run -> com.garmin.fit.Sport.RUNNING
                dev.jackfruit.training.Sport.Ride -> com.garmin.fit.Sport.CYCLING
                dev.jackfruit.training.Sport.Strength -> com.garmin.fit.Sport.TRAINING
            }
            subSport = if (w.sport == dev.jackfruit.training.Sport.Strength) SubSport.STRENGTH_TRAINING else SubSport.GENERIC
            capabilities = WorkoutCapabilities.TCX // the value Garmin Connect writes
            numValidSteps = steps.size
        }
        val titles = w.items.flatMap { if (it is Repeat) it.steps else listOf(it as Step) }.mapNotNull { it.exercise }.distinct()
            .mapIndexed { i, exercise ->
                val (category, name) = codes(exercise)
                ExerciseTitleMesg().apply {
                    messageIndex = i
                    exerciseCategory = category
                    exerciseName = name
                    setWktStepName(0, exercise.label)
                }
            }
        return encode(listOf(fileId(File.WORKOUT, s.plan.id, created(s)), creator(), header) + steps + titles)
    }

    private fun schedule(items: List<Scheduled>): ByteArray {
        val entries = items.map { s ->
            ScheduleMesg().apply {
                manufacturer = Manufacturer.DEVELOPMENT
                product = PRODUCT
                serialNumber = s.plan.id
                timeCreated = DateTime(created(s))
                type = Schedule.WORKOUT
                completed = Bool.FALSE
                scheduledTime = (s.date.toEpochDays() * 86_400) + 12 * 3600 - epoch
            }
        }
        return encode(listOf(fileId(File.SCHEDULES, items.first().plan.id, created(items.first())), creator()) + entries)
    }

    private fun fileId(kind: File, serial: Long, created: Long) = FileIdMesg().apply {
        type = kind
        manufacturer = Manufacturer.DEVELOPMENT
        product = PRODUCT
        serialNumber = serial
        timeCreated = DateTime(created)
    }

    private fun creator() = FileCreatorMesg().apply { hardwareVersion = 0; softwareVersion = 1 }

    private fun message(s: Step) = WorkoutStepMesg().apply {
        intensity = when (s.phase) {
            Phase.WarmUp -> Intensity.WARMUP
            Phase.Work -> Intensity.ACTIVE
            Phase.Rest -> Intensity.REST
            Phase.CoolDown -> Intensity.COOLDOWN
        }
        when (val length = s.length) {
            is Length.Seconds -> { durationType = WktStepDuration.TIME; durationTime = length.value.toFloat() }
            is Length.Metres -> { durationType = WktStepDuration.DISTANCE; durationDistance = length.value.toFloat() }
            is Length.Reps -> { durationType = WktStepDuration.REPS; durationReps = length.value.toLong() }
        }
        when (val target = s.target) {
            is Target.HeartRateZone -> { targetType = WktStepTarget.HEART_RATE; targetHrZone = target.zone.toLong() }
            is Target.Speed -> {
                targetType = WktStepTarget.SPEED
                targetValue = 0L // 0 means "use the custom range"
                customTargetSpeedLow = target.low / 1000f
                customTargetSpeedHigh = target.high / 1000f
            }
            null -> { targetType = WktStepTarget.OPEN; targetValue = 0L }
        }
        s.exercise?.let {
            val (category, name) = codes(it)
            exerciseCategory = category
            exerciseName = name
        }
        s.kilos?.let {
            exerciseWeight = it.toFloat()
            weightDisplayUnit = FitBaseUnit.KILOGRAM
        }
    }

    private fun codes(exercise: Exercise): Pair<Int, Int> = when (exercise) {
        Exercise.GobletSquat -> ExerciseCategory.SQUAT to SquatExerciseName.GOBLET_SQUAT
        Exercise.PushUp -> ExerciseCategory.PUSH_UP to PushUpExerciseName.PUSH_UP
        Exercise.DumbbellRow -> ExerciseCategory.ROW to RowExerciseName.DUMBBELL_ROW
        Exercise.RomanianDeadlift -> ExerciseCategory.DEADLIFT to DeadliftExerciseName.ROMANIAN_DEADLIFT
        Exercise.ShoulderPress -> ExerciseCategory.SHOULDER_PRESS to ShoulderPressExerciseName.DUMBBELL_SHOULDER_PRESS
        Exercise.Plank -> ExerciseCategory.PLANK to PlankExerciseName.PLANK
        Exercise.Lunge -> ExerciseCategory.LUNGE to LungeExerciseName.DUMBBELL_LUNGE
        Exercise.BenchPress -> ExerciseCategory.BENCH_PRESS to BenchPressExerciseName.DUMBBELL_BENCH_PRESS
        Exercise.HipRaise -> ExerciseCategory.HIP_RAISE to HipRaiseExerciseName.HIP_RAISE
        Exercise.BicepsCurl -> ExerciseCategory.CURL to CurlExerciseName.STANDING_DUMBBELL_BICEPS_CURL
        Exercise.CalfRaise -> ExerciseCategory.CALF_RAISE to CalfRaiseExerciseName.STANDING_CALF_RAISE
        Exercise.SplitSquat -> ExerciseCategory.LUNGE to LungeExerciseName.DUMBBELL_BULGARIAN_SPLIT_SQUAT
        Exercise.SingleLegDeadlift -> ExerciseCategory.DEADLIFT to DeadliftExerciseName.SINGLE_LEG_ROMANIAN_DEADLIFT_WITH_DUMBBELL
        Exercise.SingleLegCalfRaise -> ExerciseCategory.CALF_RAISE to CalfRaiseExerciseName.SINGLE_LEG_STANDING_CALF_RAISE
        Exercise.SingleLegHipRaise -> ExerciseCategory.HIP_RAISE to HipRaiseExerciseName.SINGLE_LEG_HIP_RAISE
        Exercise.StepUp -> ExerciseCategory.SQUAT to SquatExerciseName.DUMBBELL_STEP_UP
        Exercise.SidePlank -> ExerciseCategory.PLANK to PlankExerciseName.SIDE_PLANK
        Exercise.DeadBug -> ExerciseCategory.HIP_STABILITY to HipStabilityExerciseName.DEAD_BUG
        Exercise.StrapRow -> ExerciseCategory.ROW to RowExerciseName.SUSPENDED_INVERTED_ROW
        Exercise.StrapLegCurl -> ExerciseCategory.LEG_CURL to LegCurlExerciseName.LEG_CURL
        Exercise.Squat -> ExerciseCategory.SQUAT to SquatExerciseName.SQUAT
        Exercise.StrapSplitSquat -> ExerciseCategory.LUNGE to LungeExerciseName.BACK_FOOT_ELEVATED_DUMBBELL_SPLIT_SQUAT
        Exercise.PikePushUp -> ExerciseCategory.PUSH_UP to PushUpExerciseName.PIKE_PUSH_UP
        Exercise.StrapPushUp -> ExerciseCategory.PUSH_UP to PushUpExerciseName.SUSPENDED_PUSH_UP
        Exercise.PullUp -> ExerciseCategory.PULL_UP to PullUpExerciseName.PULL_UP
        Exercise.BirdDog -> ExerciseCategory.HIP_STABILITY to HipStabilityExerciseName.QUADRUPED_WITH_LEG_LIFT
        Exercise.StrapKneeTuck -> ExerciseCategory.CORE to CoreExerciseName.TRX_SUSPENDED_JACKKNIFE
    }

    private fun encode(messages: List<Mesg>): ByteArray {
        val encoder = BufferEncoder(Fit.ProtocolVersion.V1_0)
        messages.forEach(encoder::write)
        return encoder.close()
    }

    /** The distance covered at each moment of one session. */
    private fun points(records: List<RecordMesg>, session: SessionMesg): List<Moment> {
        val start = session.startTime?.timestamp ?: return emptyList()
        val end = session.totalElapsedTime?.let { start + it.toLong() + 1 } ?: Long.MAX_VALUE
        return records.mapNotNull { r ->
            val at = r.timestamp?.timestamp?.takeIf { it in start..end } ?: return@mapNotNull null
            r.distance?.let { Moment((at - start).toDouble(), it.toDouble()) }
        }
    }

    /** The laps that started during one session. */
    private fun laps(all: List<LapMesg>, session: SessionMesg): List<Lap> {
        val start = session.startTime?.timestamp ?: return emptyList()
        val end = session.totalElapsedTime?.let { start + it.toLong() + 1 } ?: Long.MAX_VALUE
        return all.filter { lap -> lap.startTime?.timestamp?.let { it in start..end } == true }.map {
            Lap(
                it.totalDistance?.toDouble(), it.totalTimerTime?.toDouble(), it.avgHeartRate?.toInt(),
                it.intensity?.takeIf { kind -> kind != Intensity.ACTIVE && kind != Intensity.INVALID }?.name?.lowercase(),
            )
        }
    }

    /** One entry per session, as a triathlon has several in one file. */
    fun activities(file: String, input: InputStream): List<Activity> {
        val m = FitDecoder().decode(input)
        val workout = m.workoutMesgs.firstNotNullOfOrNull { it.wktName }
        val sets = m.setMesgs.count { it.setType == SetType.ACTIVE }
        return m.sessionMesgs.mapIndexedNotNull { i, s ->
            val start = s.startTime?.date?.toInstant()?.atZone(ZoneId.systemDefault())?.toLocalDateTime() ?: return@mapIndexedNotNull null
            val detail = s.subSport?.takeIf { it != SubSport.GENERIC && it != SubSport.INVALID && s.sport == com.garmin.fit.Sport.TRAINING }?.name
            Activity(
                id = "$file#$i",
                file = file,
                start = start.withNano(0).toKotlinLocalDateTime(),
                sport = detail ?: s.sport?.name ?: "ACTIVITY",
                metres = s.totalDistance?.toDouble(),
                seconds = s.totalTimerTime?.toDouble(),
                averageHeartRate = s.avgHeartRate?.toInt(),
                maxHeartRate = s.maxHeartRate?.toInt(),
                ascent = s.totalAscent,
                calories = s.totalCalories,
                sets = sets,
                workout = workout,
                fastest = if (s.sport == com.garmin.fit.Sport.RUNNING) fastest(points(m.recordMesgs, s)) else null,
                laps = if (s.sport == com.garmin.fit.Sport.RUNNING) laps(m.lapMesgs, s) else null,
            )
        }
    }
}
