package dev.jackfruit.training

import kotlinx.serialization.Serializable

enum class Sport(val label: String) { Run("Running"), Ride("Cycling"), Strength("Strength") }

enum class Goal(val label: String) { Distance("Distance"), Time("Time"), Hours("Hours") }

/**
 * What a plan is built from. The units of [current] and [target] depend on [goal]:
 * Distance is the longest session in metres, Time is seconds over [raceMetres], Hours is minutes a week.
 * [days] are weekdays, with Monday as 1.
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

enum class Exercise(val label: String) {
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
}

@Serializable
sealed interface Item

@Serializable
data class Step(
    val phase: Phase,
    val length: Length,
    val target: Target? = null,
    val exercise: Exercise? = null,
) : Item

@Serializable
data class Repeat(val times: Int, val steps: List<Step>) : Item

/** [week] counts from 0 and [day] is a weekday, with Monday as 1. [id] is unique within its plan. */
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
)
