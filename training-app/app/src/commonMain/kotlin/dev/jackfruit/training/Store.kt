package dev.jackfruit.training

import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.plus
import kotlinx.serialization.Serializable

/**
 * [id] and [created] identify the plan's workouts on the watch. [start] is a Monday.
 * [nextId] is the next unused workout id. Ids are never reused, so that the watch cannot mistake a new workout for an old one.
 */
@Serializable
data class Plan(val id: Long, val created: Long, val spec: PlanSpec, val start: LocalDate, val workouts: List<Workout>, val nextId: Int = 0) {
    val end get() = start.plus(spec.weeks * 7 - 1, DateTimeUnit.DAY)
    fun date(w: Workout) = start.plus(w.week * 7 + w.day - 1, DateTimeUnit.DAY)
}

data class Scheduled(val plan: Plan, val workout: Workout) {
    val date get() = plan.date(workout)
}

/** One finished activity, read from the watch. */
@Serializable
data class Activity(
    val id: String,
    val file: String,
    val start: LocalDateTime,
    val sport: String,
    val metres: Double? = null,
    val seconds: Double? = null,
    val averageHeartRate: Int? = null,
    val maxHeartRate: Int? = null,
    val ascent: Int? = null,
    val calories: Int? = null,
    val sets: Int = 0,
    val workout: String? = null,
    /** Seconds for the fastest stretch of each race distance, in metres. Null if it has not been read from the file. */
    val fastest: Map<Int, Int>? = null,
)

@Serializable
data class Saved(
    val plans: List<Plan> = emptyList(),
    val activities: List<Activity> = emptyList(),
    val profile: Profile = Profile(),
    val goals: Goals = Goals(),
)

interface Storage {
    fun load(): Saved
    fun save(data: Saved)
}

enum class WatchStatus { NotConnected, WrongMode, NeedsAccess, Ready }

interface Watch {
    val status: Flow<WatchStatus>

    /** Replaces the training calendar on the watch with [workouts]. */
    suspend fun send(workouts: List<Scheduled>, progress: (String) -> Unit)

    /** Activities on the watch whose files are not in [known]. */
    suspend fun fetch(known: Set<String>, progress: (String) -> Unit): List<Activity>
}
