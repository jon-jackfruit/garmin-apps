package dev.jackfruit.training

import kotlinx.serialization.Serializable

enum class Sport(val label: String) { Run("Running"), Ride("Cycling"), Strength("Strength") }

enum class Goal(val label: String) { Distance("Distance"), Time("Time"), Hours("Hours") }

/**
 * What a plan is built from. The units of [current] and [target] depend on [goal]:
 * Distance is the longest session in metres, Time is seconds over [raceMetres], Hours is minutes a week.
 * [days] are weekdays, with Monday as 1. [easyPace] is the usual easy run in seconds per kilometre, if known.
 */
@Serializable
data class PlanSpec(
    val name: String,
    val sport: Sport,
    val goal: Goal,
    val current: Int,
    val target: Int,
    val weeks: Int,
    val days: Set<Int>,
    val raceMetres: Int = 0,
    val easyPace: Int? = null,
)

enum class Phase { WarmUp, Work, Rest, CoolDown }

@Serializable
sealed interface Length {
    @Serializable data class Seconds(val value: Int) : Length
    @Serializable data class Metres(val value: Int) : Length
    @Serializable data class Reps(val value: Int) : Length
}

@Serializable
sealed interface Target {
    @Serializable data class HeartRateZone(val zone: Int) : Target

    /** In millimetres per second. */
    @Serializable data class Speed(val low: Int, val high: Int) : Target
}

/** [sides] is 2 when the reps are done once for each leg or side. */
enum class Exercise(val label: String, val sides: Int = 1) {
    GobletSquat("Goblet squat"),
    PushUp("Push-up"),
    DumbbellRow("Dumbbell row"),
    RomanianDeadlift("Romanian deadlift"),
    ShoulderPress("Dumbbell shoulder press"),
    Plank("Plank"),
    Lunge("Dumbbell lunge"),
    BenchPress("Dumbbell bench press"),
    HipRaise("Hip raise"),
    BicepsCurl("Biceps curl"),
    CalfRaise("Calf raise"),
    SplitSquat("Bulgarian split squat, each leg", 2),
    SingleLegDeadlift("Single-leg deadlift, each leg", 2),
    SingleLegCalfRaise("Single-leg calf raise, each leg", 2),
    SingleLegHipRaise("Single-leg hip raise, each leg", 2),
    StepUp("Dumbbell step-up, each leg", 2),
    SidePlank("Side plank, swap halfway"),
    DeadBug("Dead bug, each side", 2),
    StrapRow("Strap row"),
    StrapLegCurl("Strap hamstring curl"),
    Squat("Squat"),
    StrapSplitSquat("Strap split squat, each leg", 2),
    PikePushUp("Pike push-up"),
    StrapPushUp("Strap push-up"),
    PullUp("Pull-up"),
    BirdDog("Bird dog, each side", 2),
    StrapKneeTuck("Strap knee tuck"),
}

@Serializable
sealed interface Item

/** [kilos] is the weight of each dumbbell. [cue] is a short tip for doing this step. */
@Serializable
data class Step(
    val phase: Phase,
    val length: Length,
    val target: Target? = null,
    val exercise: Exercise? = null,
    val kilos: Double? = null,
    val cue: String? = null,
) : Item

@Serializable
data class Repeat(val times: Int, val steps: List<Step>) : Item

/** A time to beat over a race distance, for a time trial or a race. [metres] is one of the distances in [Kind]. */
@Serializable
data class Aim(val metres: Int, val seconds: Int)

/** [week] counts from 0 and [day] is a weekday, with Monday as 1. [id] is unique within its plan. [note] is advice shown in the app. */
@Serializable
data class Workout(
    val id: Int,
    val week: Int,
    val day: Int,
    val name: String,
    val sport: Sport,
    val items: List<Item>,
    val minutes: Int,
    val metres: Int,
    val note: String? = null,
    val aim: Aim? = null,
)
