package dev.jackfruit.training

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** How much time one bar covers. */
enum class Span(val label: String) {
    Day("Days"), Week("Weeks"), Month("Months");

    fun start(date: LocalDate) = when (this) {
        Day -> date
        Week -> date.monday()
        Month -> LocalDate(date.year, date.month, 1)
    }

    fun plus(start: LocalDate, count: Int) = start.plus(count, when (this) {
        Day -> DateTimeUnit.DAY
        Week -> DateTimeUnit.WEEK
        Month -> DateTimeUnit.MONTH
    })
}

/** What the bars measure. [planned] is false for measures that only a finished activity has. */
enum class Metric(val label: String, val unit: String, val planned: Boolean = true) {
    Hours("Hours", "Hours"),
    Distance("Distance", "km"),
    Sessions("Sessions", "Sessions"),
    Longest("Longest session", "Hours"),
    Climb("Climb", "Metres", planned = false),
    Calories("Calories", "kcal", planned = false);

    fun of(a: Activity): Double = when (this) {
        Hours, Longest -> (a.seconds ?: 0.0) / 3600
        Distance -> (a.metres ?: 0.0) / 1000
        Sessions -> 1.0
        Climb -> (a.ascent ?: 0).toDouble()
        Calories -> (a.calories ?: 0).toDouble()
    }

    fun of(w: Workout): Double = when (this) {
        Hours, Longest -> w.minutes / 60.0
        Distance -> w.metres / 1000.0
        Sessions -> 1.0
        Climb, Calories -> 0.0
    }

    fun combine(values: List<Double>) = if (this == Longest) values.maxOrNull() ?: 0.0 else values.sum()

    fun format(value: Double) = when (this) {
        Hours, Longest -> formatHours((value * 60).roundToInt())
        Distance -> formatKm((value * 1000).roundToInt())
        Sessions -> "${value.roundToInt()}"
        Climb -> "${value.roundToInt()} m"
        Calories -> "${value.roundToInt()} kcal"
    }
}

/** One bar. [planned] holds only sessions still to come. */
class Bucket(val start: LocalDate, val end: LocalDate, val done: List<Activity>, val planned: List<Scheduled>, metric: Metric) {
    val doneValue = metric.combine(done.map(metric::of))
    val plannedValue = metric.combine(planned.map { metric.of(it.workout) })
    /** The height of the whole bar. */
    val total = metric.combine(listOf(doneValue, plannedValue))
}

fun sportOf(a: Activity): Sport? = when {
    "RUN" in a.sport -> Sport.Run
    "CYCL" in a.sport -> Sport.Ride
    "STRENGTH" in a.sport || a.sport == "TRAINING" -> Sport.Strength
    else -> null
}

enum class Went { Done, Partly, Missed }

/** How a planned session went. [text] says more, unless it was simply done. */
data class Outcome(val went: Went, val text: String? = null)

/**
 * What became of each session, from activities in the same sport on the same day. Sessions with nothing to say yet are left out.
 * A session counts as done from 80% of its distance or time, as planned lengths are often estimates. Strength counts at any length, as in the goals.
 * It is only missed if the watch was read on a later day. [updated] is when that last was, not known in data from older builds.
 */
fun outcomes(sessions: List<Scheduled>, activities: List<Activity>, updated: LocalDate?): Map<Scheduled, Outcome> {
    val read = updated ?: activities.maxOfOrNull { it.start.date }
    return buildMap {
        sessions.groupBy { it.date to it.workout.sport }.forEach { (on, planned) ->
            val (date, sport) = on
            val done = activities.filter { it.start.date == date && sportOf(it) == sport }.sortedByDescending { it.seconds ?: 0.0 }
            // With several of each, the longest goes with the longest.
            planned.sortedByDescending { it.workout.minutes }.forEachIndexed { i, session ->
                val mine = done.filterIndexed { j, _ -> j % planned.size == i }
                if (mine.isNotEmpty()) put(session, outcome(session.workout, mine))
                else if (read != null && date < read) put(session, Outcome(Went.Missed, "Missed"))
            }
        }
    }
}

private fun outcome(w: Workout, done: List<Activity>): Outcome {
    val metres = done.sumOf { it.metres ?: 0.0 }
    val minutes = done.sumOf { it.seconds ?: 0.0 } / 60
    val far = if (w.metres > 0) metres / w.metres else 0.0
    val long = if (w.minutes > 0) minutes / w.minutes else 0.0
    return when {
        w.sport == Sport.Strength || maxOf(far, long) >= 0.8 -> Outcome(Went.Done)
        far > long -> Outcome(Went.Partly, "Partly done, ${formatKm(metres.toInt() / 100 * 100)}")
        else -> Outcome(Went.Partly, "Partly done, ${formatHours(minutes.roundToInt())}")
    }
}

/** Sessions from today on. Today's are left out once an activity in the same sport is done. */
fun stillPlanned(scheduled: List<Scheduled>, activities: List<Activity>, today: LocalDate): List<Scheduled> {
    val doneToday = activities.filter { it.start.date == today }.map(::sportOf).toMutableList()
    return scheduled.filter { it.date > today || it.date == today && !doneToday.remove(it.workout.sport) }
}

/** Every span from the first activity or plan to the last session, with empty ones at each end. */
fun buckets(activities: List<Activity>, scheduled: List<Scheduled>, today: LocalDate, span: Span, metric: Metric, sport: Sport?): List<Bucket> {
    val dates = activities.map { it.start.date } + scheduled.map { it.date } + today
    val padding = if (span == Span.Day) 14 else 6
    val first = span.plus(span.start(dates.min()), -padding)
    val last = span.plus(span.start(dates.max()), padding)
    val done = activities.filter { sport == null || sportOf(it) == sport }.groupBy { span.start(it.start.date) }
    val planned = stillPlanned(scheduled, activities, today).filter { sport == null || it.workout.sport == sport }.groupBy { span.start(it.date) }
    return generateSequence(first) { span.plus(it, 1) }.takeWhile { it <= last }.map { start ->
        Bucket(
            start, span.plus(start, 1).minus(1, DateTimeUnit.DAY),
            done[start].orEmpty().sortedBy { it.start }, planned[start].orEmpty().sortedBy { it.date }, metric,
        )
    }.toList()
}

/** Round axis values from 0 to at least [top]. */
fun ticks(top: Double, whole: Boolean): List<Double> {
    if (top <= 0) return listOf(0.0, 1.0)
    val rough = top / 4
    val power = 10.0.pow(floor(log10(rough)))
    val step = listOf(1.0, 2.0, 5.0, 10.0).map { it * power }.first { it >= rough * 0.999 }.let { if (whole) max(1.0, it) else it }
    return (0..ceil(top / step - 0.001).toInt()).map { it * step }
}

fun formatTick(value: Double): String {
    val hundredths = (value * 100).roundToInt()
    val digits = when { hundredths % 100 == 0 -> 0; hundredths % 10 == 0 -> 1; else -> 2 }
    val fraction = (hundredths % 100).toString().padStart(2, '0').take(digits)
    return "${hundredths / 100}" + if (digits > 0) ".$fraction" else ""
}

fun title(b: Bucket, span: Span, today: LocalDate): String = when (span) {
    Span.Day -> (if (b.start == today) "Today · " else "") + "${b.start.dayName()} ${b.start.short()} ${b.start.year}"
    Span.Week -> (if (today in b.start..b.end) "This week · " else "") + "${b.start.short()} – ${b.end.short()} ${b.end.year}"
    Span.Month -> b.start.monthTitle()
}

/** The two lines under a bar. Months and years show where they begin. */
fun axisLabel(start: LocalDate, span: Span): Pair<String, String> = when (span) {
    Span.Day -> "${start.day}" to if (start.day == 1) start.monthShort() else start.dayName()
    Span.Week -> "${start.day}" to start.monthShort()
    Span.Month -> start.monthShort() to if (start.month.number == 1) "${start.year}" else ""
}

/** How far in the chart can be stretched before it switches to a shorter or longer span. */
const val NARROWEST = 34f
const val WIDEST = 76f
const val USUAL_WIDTH = 42f

/** What the Progress screen shows. Kept while moving around the app. */
class ProgressView(today: LocalDate) {
    var span by mutableStateOf(Span.Week)
        private set
    var width by mutableStateOf(USUAL_WIDTH)
        private set
    var metric by mutableStateOf(Metric.Hours)
    var sport by mutableStateOf<Sport?>(null)
    var selected by mutableStateOf(today)

    fun show(new: Span) {
        span = new
        width = USUAL_WIDTH
    }

    /** Pinching out stretches the bars, then moves to a shorter span. Pinching in does the opposite. */
    fun zoom(factor: Float) {
        val wanted = width * factor
        val next = Span.entries.getOrNull(span.ordinal + if (wanted > WIDEST) -1 else if (wanted < NARROWEST) 1 else 0)
        if (next == null || next == span) width = wanted.coerceIn(NARROWEST, WIDEST) else show(next)
    }
}
