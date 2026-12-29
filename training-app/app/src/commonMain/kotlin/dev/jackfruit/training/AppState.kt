package dev.jackfruit.training

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.random.Random

sealed interface Screen {
    data object Home : Screen
    data object ChoosePlan : Screen
    data class Customise(val spec: PlanSpec) : Screen
    data class Detail(val item: Scheduled) : Screen
    data object Plans : Screen
    data class AddSession(val date: LocalDate) : Screen
    data object EditSession : Screen
    data object Exercises : Screen
    data object EditProfile : Screen
    data class BuildSession(val date: LocalDate) : Screen
    data class HowTo(val exercise: Exercise) : Screen
    data class Category(val track: Track) : Screen
    data class AddAchievement(val track: Track?) : Screen
    data class EditMilestone(val milestone: Milestone?) : Screen
    data object SetGoal : Screen
    data object WhatMoved : Screen
    data object Review : Screen
    data object ReadPrompt : Screen
    data class Preview(val plan: NewPlan) : Screen
}

enum class Tab { Calendar, Goals, Progress, History }

enum class WatchTask { Send, Fetch }

sealed interface TaskState {
    data object Idle : TaskState
    data class Running(val message: String) : TaskState
    data class Done(val message: String) : TaskState
    data class Failed(val message: String) : TaskState
}

fun LocalDate.monday() = minus(dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)

class AppState(
    private val storage: Storage,
    private val watch: Watch,
    private val scope: CoroutineScope,
    private val now: () -> Pair<LocalDate, Long>,
    val report: () -> String,
    private val log: (String) -> Unit,
) {
    private val saved = storage.load()
    val plans = mutableStateListOf<Plan>().apply { addAll(saved.plans) }
    val activities = mutableStateListOf<Activity>().apply { addAll(saved.activities) }

    var profile by mutableStateOf(saved.profile)
        private set

    fun update(new: Profile) {
        profile = new
        clearRecipe()
        save()
    }

    /** The strength session being put together. Kept here so that it survives turning the phone and visits to other screens. */
    var recipe by mutableStateOf<Recipe?>(null)

    /** Keeps the goal and length, but picks the exercises again next time. */
    fun clearRecipe() { recipe = recipe?.copy(exercises = emptyList()) }

    var goals by mutableStateOf(saved.goals)
        private set

    fun update(new: Goals) {
        goals = new
        save()
    }

    /** The sessions still to come, as if they were done. The ones after the goal's race do not help it. */
    val planned get() = asDone(scheduled(), activities, today, goals.race?.date, goals.milestones)

    /** The goal being set. Kept here so that it survives turning the phone. */
    var goalDraft by mutableStateOf<GoalDraft?>(null)

    /** Opens the goal to edit, or a new one. */
    fun setGoal() {
        goalDraft = goals.race?.let { draft(it) }
            ?: GoalDraft(HALF_METRES, startingTarget(HALF_METRES, activities), today.monday().plus(16 * 7 + 6, DateTimeUnit.DAY)) // a Sunday, as most races are
        open(Screen.SetGoal)
    }

    fun saveGoal() {
        update(goals.copy(race = goalDraft?.goal ?: return))
        back()
    }

    /** What changed in the last update from the watch. */
    var moved by mutableStateOf<List<Moved>>(emptyList())
        private set

    // --- Review with an AI chat ---

    fun reviewPrompt() = reviewPrompt(Saved(plans.toList(), activities.toList(), profile, goals), today)

    /** Why the last thing pasted could not be used. */
    var pasteProblem by mutableStateOf<Reply.Problem?>(null)
        private set
    var undo by mutableStateOf(saved.undo)
        private set

    fun paste(text: String) {
        val reply = readReply(text, today)
        pasteProblem = reply as? Reply.Problem
        pasteProblem?.let { log("✗ Pasted plan: ${it.message ?: it.text}") }
        if (reply is Reply.Ready) open(Screen.Preview(reply.plan))
    }

    /** [withGoals] also takes over the goal, what it needs and the milestones. */
    fun use(new: NewPlan, withGoals: Boolean) {
        undo = Undo(today, plans.toList(), goals)
        setPlans(withReview(plans, new, newId(), now().second, easyPace(activities, today)))
        if (withGoals) goals = goals.with(new)
        save()
        showWeek(new.sessions.first().date.monday())
    }

    fun undoReview() {
        val before = undo ?: return
        undo = null
        setPlans(before.plans)
        goals = before.goals
        save()
        showWeek(today.monday())
    }

    private fun setPlans(new: List<Plan>) {
        val list = new.toList()
        plans.clear()
        plans.addAll(list)
    }

    private fun newId() = Random.nextLong(1, Int.MAX_VALUE.toLong())

    private fun showWeek(monday: LocalDate) {
        stack.clear()
        stack.add(Screen.Home)
        tab = Tab.Calendar
        weekStart = monday
    }

    /** For bug reports: what the goal page has to go on. */
    fun goalReport(): String {
        fun dates(all: List<Activity>) = all.filter { sportOf(it) == Sport.Strength }.map { it.start.date }.sorted().joinToString().ifEmpty { "none" }
        val bar = bar(usualStrength, goals, activities, planned)
        return "Goal: ${goals.race?.let { "${goalTitle(it)} on ${it.date}" } ?: "none"} | Show plans: ${goals.showPlans}\n" +
            "Milestones: ${goals.milestones.joinToString { "${describe(it.what)} by ${it.date}" }.ifEmpty { "none" }}\n" +
            "Strength done: ${dates(activities)}\nStrength planned: ${dates(planned)}\n" +
            "Strength weeks: ${bar.best ?: 0} done, ${bar.plan.lastOrNull()?.value ?: 0} planned, ${bar.need ?: 0} needed"
    }

    val today get() = now().first
    var tab by mutableStateOf(Tab.Calendar)
    var weekStart by mutableStateOf(today.monday())
    val watchStatus = watch.status
    var task by mutableStateOf<TaskState>(TaskState.Idle)
        private set

    private val stack = mutableStateListOf<Screen>(Screen.Home)
    val screen get() = stack.last()
    val canGoBack get() = stack.size > 1
    fun open(screen: Screen) { stack.add(screen) }
    fun back() {
        if (screen == Screen.EditSession && draft != original) askDiscard = true else if (canGoBack) stack.removeAt(stack.lastIndex)
    }

    /** The session being added or edited. Kept here so that it survives turning the phone. */
    var draft by mutableStateOf<Draft?>(null)
    private var original: Draft? = null
    var askDiscard by mutableStateOf(false)

    val progress = ProgressView(today)

    /** Plans that cover [date], so that a session can be added to them. */
    fun plansOn(date: LocalDate) = plans.filter { date in it.start..it.end }

    fun edit(new: Draft) {
        draft = new
        original = new
        open(Screen.EditSession)
    }

    fun discardDraft() {
        askDiscard = false
        original = draft
        back()
    }

    fun saveDraft() {
        val done = draft ?: return
        val index = plans.indexOfFirst { it.id == done.planId }
        if (index < 0) return
        val (plan, workout) = plans[index].with(done)
        plans[index] = plan
        save()
        discardDraft()
        if (screen is Screen.Detail) {
            stack[stack.lastIndex] = Screen.Detail(Scheduled(plan, workout))
        } else {
            while (canGoBack) stack.removeAt(stack.lastIndex)
            weekStart = done.date.monday()
        }
    }

    fun remove(item: Scheduled, laterToo: Boolean = false) {
        val index = plans.indexOfFirst { it.id == item.plan.id }
        if (index >= 0) {
            val plan = plans[index]
            val later = if (laterToo) plan.repeatsAfter(item.workout) else emptyList()
            plans[index] = plan.without(item.workout, *later.toTypedArray())
        }
        save()
        back()
    }

    fun scheduled(): List<Scheduled> = plans.flatMap { plan -> plan.workouts.map { Scheduled(plan, it) } }

    fun week(monday: LocalDate): List<Scheduled> = between(monday, monday.plus(6, DateTimeUnit.DAY))

    fun upcoming(weeks: Int): List<Scheduled> = between(today, today.plus(weeks * 7 - 1, DateTimeUnit.DAY))

    private fun between(first: LocalDate, last: LocalDate) =
        scheduled().filter { it.date in first..last }.sortedBy { it.date }

    /** Plans start on a Monday: this week's if it has only just begun, otherwise next week's. */
    fun defaultStart(): LocalDate =
        if (today.dayOfWeek == DayOfWeek.MONDAY) today else today.monday().plus(7, DateTimeUnit.DAY)

    fun addPlan(spec: PlanSpec, start: LocalDate) {
        plans.add(Plan(newId(), now().second, spec, start, buildWorkouts(spec)))
        save()
        showWeek(start)
    }

    fun deletePlan(plan: Plan) {
        plans.remove(plan)
        save()
    }

    fun clearTask() { if (task !is TaskState.Running) task = TaskState.Idle }

    fun send(weeks: Int) = run("Send") { progress ->
        val workouts = upcoming(weeks)
        watch.send(workouts, progress)
        "Sent ${workouts.size} ${if (workouts.size == 1) "workout" else "workouts"}. Unplug your watch and wait about a minute. " +
            "They will appear in its training calendar."
    }

    fun fetch() = run("Fetch") { progress ->
        val known = activities.map { it.id }.toSet()
        val skip = activities.map { it.file }.toSet() - activities.filter(::needsReading).map { it.file }.toSet()
        val (again, new) = watch.fetch(skip, progress).partition { it.id in known }
        val reread = again.associateBy { it.id }
        val before = activities.map { reread[it.id] ?: it }
        val after = (before + new).sortedByDescending { it.start }
        activities.clear()
        activities.addAll(after)
        save()
        // Everything would be new the first time, so there is nothing to compare.
        moved = if (before.isEmpty()) emptyList() else moved(goals, before, after)
        if (moved.isNotEmpty() && screen == Screen.Home) open(Screen.WhatMoved)
        when (new.size) {
            0 -> "No new activities."
            1 -> "Added 1 activity."
            else -> "Added ${new.size} activities."
        } + when (again.size) {
            0 -> ""
            1 -> " Read more detail in 1 earlier run."
            else -> " Read more detail in ${again.size} earlier runs."
        }
    }

    private fun run(name: String, block: suspend ((String) -> Unit) -> String) {
        if (task is TaskState.Running) return
        log("▶ $name")
        val progress: (String) -> Unit = { log(it); task = TaskState.Running(it) }
        progress("Connecting to your watch…")
        scope.launch {
            task = try {
                TaskState.Done(block(progress)).also { log("✓ ${it.message}") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                log("✗ ${e.stackTraceToString().lines().take(12).joinToString("\n")}")
                TaskState.Failed(e.message ?: "Something went wrong.")
            }
        }
    }

    private fun save() = storage.save(Saved(plans.toList(), activities.toList(), profile, goals, undo))
}
