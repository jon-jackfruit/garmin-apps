package dev.jackfruit.training

import kotlinx.datetime.LocalDate
import kotlinx.datetime.number
import kotlin.math.abs
import kotlin.math.roundToInt

private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
private val fullMonths = listOf(
    "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December",
)
val dayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

fun LocalDate.dayName() = dayNames[dayOfWeek.ordinal]
fun LocalDate.short() = "$day ${months[month.number - 1]}"
fun LocalDate.long() = "$day ${fullMonths[month.number - 1]}"
fun LocalDate.monthShort() = months[month.number - 1]
fun LocalDate.monthTitle() = "${fullMonths[month.number - 1]} $year"

private fun two(n: Int) = n.toString().padStart(2, '0')

fun formatClock(seconds: Int): String {
    val h = seconds / 3600
    return if (h > 0) "$h:${two(seconds / 60 % 60)}:${two(seconds % 60)}" else "${seconds / 60}:${two(seconds % 60)}"
}

fun formatHours(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
}

fun formatValue(goal: Goal, value: Int) = when (goal) {
    Goal.Distance -> formatKm(value)
    Goal.Time -> formatClock(value)
    Goal.Hours -> formatHours(value)
}

/** Such as "+5 km", "1 min 30 s faster" or "+1 h 30 min a week". */
fun formatDelta(s: PlanSpec): String {
    val delta = abs(s.target - s.current)
    return when (s.goal) {
        Goal.Distance -> "+${formatKm(delta)}"
        Goal.Time -> listOfNotNull(
            (delta / 60).takeIf { it > 0 }?.let(::formatHours), (delta % 60).takeIf { it > 0 }?.let { "$it s" },
        ).joinToString(" ") + " faster"
        Goal.Hours -> "+${formatHours(delta)} a week"
    }
}

fun raceName(sport: Sport, metres: Int) = when {
    sport == Sport.Run && metres == 21_100 -> "Half"
    sport == Sport.Run && metres == 42_200 -> "Marathon"
    else -> formatKm(metres)
}

fun describe(length: Length) = when (length) {
    is Length.Seconds -> if (length.value % 60 == 0) "${length.value / 60} min" else if (length.value < 60) "${length.value} s" else formatClock(length.value)
    is Length.Metres -> if (length.value < 1_000) "${length.value} m" else formatKm(length.value)
    is Length.Reps -> "${length.value} reps"
}

fun formatKilos(kilos: Double) = "${if (kilos % 1 == 0.0) kilos.toInt() else (kilos * 10).roundToInt() / 10.0} kg"

/** Such as "16 kg" for one dumbbell or "2 x 10 kg" for two. */
fun weightText(kilos: Double, exercise: Exercise?) = (if (exercise?.facts?.pair == true) "2 x " else "") + formatKilos(kilos)

fun stepName(step: Step, sport: Sport) = step.exercise?.label ?: phaseName(step.phase, sport)

fun phaseName(phase: Phase, sport: Sport) = when (phase) {
    Phase.WarmUp -> "Warm up"
    Phase.Work -> when (sport) { Sport.Run -> "Run"; Sport.Ride -> "Ride"; Sport.Strength -> "Exercise" }
    Phase.Rest -> if (sport == Sport.Strength) "Rest" else "Recover"
    Phase.CoolDown -> "Cool down"
}

fun describe(target: Target, sport: Sport): String = when (target) {
    is Target.HeartRateZone -> "Heart rate zone ${target.zone}"
    is Target.Speed -> if (sport == Sport.Run) {
        "${formatClock(1_000_000 / target.high)}–${formatClock(1_000_000 / target.low)} /km"
    } else {
        "${(target.low * 0.0036).roundToInt()}–${(target.high * 0.0036).roundToInt()} km/h"
    }
}

fun summary(w: Workout) = buildString {
    append("About ").append(formatHours(w.minutes))
    if (w.metres > 0) append(" · ").append(formatKm(w.metres / 500 * 500))
}

/** A readable name for the sport codes used in activity files, such as STRENGTH_TRAINING. */
fun sportName(code: String) = code.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

fun summary(a: Activity) = listOfNotNull(
    a.metres?.takeIf { it > 0 }?.let { "${(it / 10).roundToInt() / 100}.${two((it / 10).roundToInt() % 100)} km" },
    a.seconds?.let { formatClock(it.roundToInt()) },
    a.averageHeartRate?.takeIf { it > 0 }?.let { "$it bpm" },
).joinToString(" · ")
