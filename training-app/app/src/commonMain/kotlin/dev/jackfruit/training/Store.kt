package dev.jackfruit.training

import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.plus
import kotlinx.serialization.Serializable

/**
 * [id] and [created] identify the plan's workouts on the watch. [start] is a Monday.
 * [about] describes a plan that was not made from its [spec] alone.
 * [nextId] is the next unused workout id. Ids are never reused, so that the watch cannot mistake a new workout for an old one.
 */
@Serializable
data class Plan(val id: Long, val created: Long, val spec: PlanSpec, val start: LocalDate, val workouts: List<Workout>, val nextId: Int = 0, val about: String? = null) {
    val end get() = start.plus(spec.weeks * 7 - 1, DateTimeUnit.DAY)
    fun date(w: Workout) = start.plus(w.week * 7 + w.day - 1, DateTimeUnit.DAY)
}

data class Scheduled(val plan: Plan, val workout: Workout) {
    val date get() = plan.date(workout)
}

/** Part of a run, as the watch split it. [kind] is what the step was for, such as "rest", when the watch knows. */
@Serializable
data class Lap(val metres: Double? = null, val seconds: Double? = null, val averageHeartRate: Int? = null, val kind: String? = null)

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
    /** Only for runs. Null if they have not been read from the file. */
    val laps: List<Lap>? = null,
)

@Serializable
data class Saved(
    val plans: List<Plan> = emptyList(),
    val activities: List<Activity> = emptyList(),
    val profile: Profile = Profile(),
    val goal: RaceGoal? = null,
    val undo: Undo? = null,
    /** The day of the last update from the watch. */
    val updated: LocalDate? = null,
    /** Only read, never written. See [upgraded]. */
    val goals: OldGoals? = null,
    val version: Int = 0,
)

const val SAVED_VERSION = 1

/** How goals were saved until build 33. Milestones with a time now belong to the session on that day, and the rest comes from the plans. */
@Serializable
data class OldGoals(val race: RaceGoal? = null, val milestones: List<OldMilestone> = emptyList())
@Serializable
data class OldMilestone(val what: OldAchievement, val date: LocalDate)
@Serializable
data class OldAchievement(val track: OldTrack, val value: Int)
@Serializable
data class OldTrack(val kind: String)

/** Moves what an older build saved to where it is kept now. */
fun Saved.upgraded(): Saved = if (version >= SAVED_VERSION) this else copy(
    plans = plans.withAims(goals), goal = goal ?: goals?.race, goals = null,
    undo = undo?.let { it.copy(plans = it.plans.withAims(it.goals), goal = it.goal ?: it.goals?.race, goals = null) },
    version = SAVED_VERSION,
)

private fun List<Plan>.withAims(goals: OldGoals?): List<Plan> {
    var plans = map { plan ->
        val s = plan.spec
        if (s.goal != Goal.Time || s.sport != Sport.Run) plan
        else plan.copy(workouts = plan.workouts.map { if (it.week == s.weeks - 1 && it.name.startsWith("Goal")) it.copy(aim = Aim(exactRace(s.raceMetres), s.target)) else it })
    }
    goals?.milestones?.forEach { m ->
        val metres = Kind.entries.firstOrNull { it.timed && it.name == m.what.track.kind }?.metres ?: return@forEach
        val run = plans.flatMap { p -> p.workouts.filter { p.date(it) == m.date && it.sport == Sport.Run }.map { Scheduled(p, it) } }.maxByOrNull { it.workout.metres } ?: return@forEach
        plans = plans.map { p -> if (p !== run.plan) p else p.copy(workouts = p.workouts.map { if (it === run.workout) it.copy(aim = Aim(metres, m.what.value)) else it }) }
    }
    return plans
}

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
