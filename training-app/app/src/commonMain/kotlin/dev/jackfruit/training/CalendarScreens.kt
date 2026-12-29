@file:OptIn(ExperimentalMaterial3Api::class)

package dev.jackfruit.training

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.jackfruit.training.res.*
import dev.jackfruit.training.res.Res
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

private fun weekTitle(monday: LocalDate, today: LocalDate) = when (monday) {
    today.monday() -> "This week"
    today.monday().plus(7, DateTimeUnit.DAY) -> "Next week"
    else -> "${monday.short()} – ${monday.plus(6, DateTimeUnit.DAY).short()}"
}

@Composable
fun CalendarScreen(state: AppState, navigation: @Composable () -> Unit, copyReport: () -> Unit, send: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val empty = state.plans.isEmpty()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (empty) "Training" else weekTitle(state.weekStart, state.today)) },
                actions = {
                    if (!empty) {
                        IconButton({ state.weekStart = state.weekStart.minus(7, DateTimeUnit.DAY) }) {
                            AppIcon(Res.drawable.chevron_left, "Previous week")
                        }
                        IconButton({ state.weekStart = state.weekStart.plus(7, DateTimeUnit.DAY) }) {
                            AppIcon(Res.drawable.chevron_right, "Next week")
                        }
                    }
                    IconButton({ menu = true }) { AppIcon(Res.drawable.more_vert, "More") }
                    DropdownMenu(menu, { menu = false }) {
                        if (!empty) DropdownMenuItem({ Text("My plans") }, { menu = false; state.open(Screen.Plans) })
                        DropdownMenuItem({ Text("Review with an AI chat") }, { menu = false; state.open(Screen.Review) })
                        DropdownMenuItem({ Text("Equipment and strength") }, { menu = false; state.open(Screen.EditProfile) })
                        DropdownMenuItem({ Text("Exercises") }, { menu = false; state.open(Screen.Exercises) })
                        DropdownMenuItem({ Text("Copy report") }, { menu = false; copyReport() })
                    }
                },
            )
        },
        bottomBar = navigation,
        floatingActionButton = {
            if (!empty) ExtendedFloatingActionButton({ Text("Send to watch") }, { AppIcon(Res.drawable.watch, "Send to watch") }, send)
        },
    ) { padding ->
        if (empty) {
            EmptyState(
                Res.drawable.calendar_month, "No plan yet", "Pick a standard plan and adjust it to suit you.",
                "Choose a plan", Modifier.padding(padding),
            ) { state.open(Screen.ChoosePlan) }
        } else {
            Week(state, Modifier.padding(padding))
        }
    }
}

@Composable
private fun Week(state: AppState, modifier: Modifier) {
    val workouts = state.week(state.weekStart)
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            val count = if (workouts.size == 1) "1 workout" else "${workouts.size} workouts"
            Text(
                if (workouts.isEmpty()) "Nothing planned" else "$count · about ${formatHours(workouts.sumOf { it.workout.minutes })}",
                Modifier.padding(bottom = 8.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items((0..6).map { state.weekStart.plus(it, DateTimeUnit.DAY) }) { date ->
            val add = if (state.plansOn(date).isEmpty()) null else ({ state.open(Screen.AddSession(date)) })
            Day(date, date == state.today, workouts.filter { it.date == date }, add) { state.open(Screen.Detail(it)) }
        }
    }
}

@Composable
private fun Day(date: LocalDate, isToday: Boolean, workouts: List<Scheduled>, add: (() -> Unit)?, onOpen: (Scheduled) -> Unit) {
    val color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.width(56.dp), horizontalAlignment = Alignment.Start) {
            Text(date.dayName(), style = MaterialTheme.typography.labelMedium, color = color)
            Text("${date.day}", style = MaterialTheme.typography.titleLarge, color = color)
        }
        if (workouts.isEmpty()) {
            Text("Rest", Modifier.weight(1f).padding(16.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                workouts.forEach { WorkoutCard(it.workout) { onOpen(it) } }
            }
        }
        if (add != null) IconButton(add) { AppIcon(Res.drawable.add, "Add a session on ${date.dayName()} ${date.short()}") }
    }
}

@Composable
private fun WorkoutCard(workout: Workout, onClick: () -> Unit) {
    Card(onClick, Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            AppIcon(icon(workout.sport), workout.sport.label)
            Column {
                Text(workout.name, style = MaterialTheme.typography.titleMedium)
                Text(summary(workout), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun WorkoutScreen(state: AppState, item: Scheduled) {
    val workout = item.workout
    var removing by remember { mutableStateOf(false) }
    SubScreen(
        state, workout.name,
        actions = {
            IconButton({ state.edit(draft(item)) }) { AppIcon(Res.drawable.edit, "Edit session") }
            IconButton({ removing = true }) { AppIcon(Res.drawable.delete, "Remove session") }
        },
    ) { modifier ->
        Column(
            modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "${item.date.dayName()} ${item.date.short()} · ${summary(workout)}\n${item.plan.spec.name}" +
                    if (workout.week < item.plan.spec.weeks) ", week ${workout.week + 1} of ${item.plan.spec.weeks}" else "",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            workout.note?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            workout.items.forEach { block ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    if (block is Repeat) {
                        Text(
                            "Repeat ${block.times} times", Modifier.padding(start = 16.dp, top = 16.dp),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        )
                        block.steps.forEach { HowToRow(state, it, workout.sport) }
                    } else {
                        HowToRow(state, block as Step, workout.sport)
                    }
                }
            }
        }
    }
    if (removing) {
        val later = item.plan.repeatsAfter(workout).size
        AlertDialog(
            { removing = false },
            title = { Text("Remove ${workout.name}?") },
            text = { Text("This takes it out of your plan. If it is already on your watch, it stays there until you next send.") },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton({ removing = false; state.remove(item) }) { Text("Remove") }
                    if (later > 0) TextButton({ removing = false; state.remove(item, laterToo = true) }) { Text("Remove this and $later later") }
                    TextButton({ removing = false }) { Text("Cancel") }
                }
            },
        )
    }
}

/** A step that opens its description when it is an exercise. */
@Composable
private fun HowToRow(state: AppState, step: Step, sport: Sport) {
    val exercise = step.exercise ?: return StepRow(step, sport)
    Row(
        Modifier.clickable(onClickLabel = "How to do it") { state.open(Screen.HowTo(exercise)) }.padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FigureView(exercise.figure, { 1f }, Modifier.size(56.dp))
        StepRow(step, sport, Modifier.weight(1f))
    }
}

@Composable
fun StepRow(step: Step, sport: Sport, modifier: Modifier = Modifier) {
    val name = stepName(step, sport)
    Row(modifier.fillMaxWidth().padding(16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            listOfNotNull(step.kilos?.let { weightText(it, step.exercise) }, step.cue).takeIf { it.isNotEmpty() }?.let {
                Text(it.joinToString("\n"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            step.target?.let {
                Text(describe(it, sport), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(describe(step.length), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun PlansScreen(state: AppState) {
    var deleting by remember { mutableStateOf<Plan?>(null) }
    SubScreen(state, "My plans") { modifier ->
        LazyColumn(modifier) {
            items(state.plans, key = { it.id }) { plan ->
                val spec = plan.spec
                ListItem(
                    headlineContent = { Text(spec.name) },
                    supportingContent = { Text("${plan.about ?: formatDelta(spec)} · ${spec.weeks} weeks\n${plan.start.short()} – ${plan.end.short()}") },
                    leadingContent = { AppIcon(icon(spec.sport), spec.sport.label) },
                    trailingContent = { IconButton({ deleting = plan }) { AppIcon(Res.drawable.delete, "Delete ${spec.name}") } },
                )
                HorizontalDivider()
            }
            item {
                ListItem(
                    headlineContent = { TextButton({ state.open(Screen.ChoosePlan) }) { AppIcon(Res.drawable.add); Text("Add a plan", Modifier.padding(start = 8.dp)) } },
                )
            }
        }
    }
    deleting?.let { plan ->
        AlertDialog(
            { deleting = null },
            title = { Text("Delete ${plan.spec.name}?") },
            text = { Text("This removes its workouts from the calendar in this app. Workouts already on your watch stay there until you next send.") },
            confirmButton = { TextButton({ state.deletePlan(plan); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } },
        )
    }
}
