@file:OptIn(ExperimentalMaterial3Api::class)

package dev.jackfruit.training

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.jackfruit.training.res.*
import dev.jackfruit.training.res.Res
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.painterResource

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

/** A session being dragged to another day. Heights are measured within the week, so that they stay right while it scrolls. */
private class Dragging(private val drop: (Scheduled, LocalDate) -> Unit) {
    var item by mutableStateOf<Scheduled?>(null)
        private set
    private var from by mutableFloatStateOf(0f)
    var finger by mutableFloatStateOf(0f)
    val offset get() = finger - from

    var week: LayoutCoordinates? = null
    val days = mutableMapOf<LocalDate, LayoutCoordinates>()

    /** The day under the finger, if the session can go there. */
    val target by derivedStateOf {
        val y = finger
        val dragged = item ?: return@derivedStateOf null
        val tops = days.filterValues { it.isAttached }.mapValues { height(it.value, Offset.Zero) }
        val day = tops.filterValues { it <= y }.maxByOrNull { it.value } ?: tops.minByOrNull { it.value }
        day?.key?.takeIf { it >= dragged.plan.start }
    }

    private fun height(of: LayoutCoordinates, at: Offset) = week?.takeIf { it.isAttached }?.localPositionOf(of, at)?.y ?: 0f

    fun start(new: Scheduled, card: LayoutCoordinates, at: Offset) {
        from = height(card, at)
        finger = from
        item = new
    }

    fun move(card: LayoutCoordinates, at: Offset) { finger = height(card, at) }

    fun end() {
        val dragged = item
        val to = target
        item = null
        if (dragged != null && to != null) drop(dragged, to)
    }

    fun cancel() { item = null }
}

@Composable
private fun Week(state: AppState, modifier: Modifier) {
    val workouts = state.week(state.weekStart)
    val outcomes = state.outcomes(state.weekStart)
    val scroll = rememberScrollState()
    val dragging = remember(state.weekStart) { Dragging(state::move) }
    val edge = with(LocalDensity.current) { 72.dp.toPx() }
    // Scrolls while a session is held near the top or bottom.
    if (dragging.item != null) LaunchedEffect(dragging) {
        while (true) {
            withFrameNanos {}
            val y = dragging.finger - scroll.value
            val by = if (y < edge) -edge / 8 else if (y > scroll.viewportSize - edge) edge / 8 else 0f
            if (by != 0f) dragging.finger += scroll.scrollBy(by)
        }
    }
    Column(
        modifier.fillMaxSize().verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, bottom = 96.dp)
            .onGloballyPositioned { dragging.week = it },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val count = if (workouts.size == 1) "1 workout" else "${workouts.size} workouts"
        Text(
            if (workouts.isEmpty()) "Nothing planned" else "$count · about ${formatHours(workouts.sumOf { it.workout.minutes })}",
            Modifier.padding(bottom = 8.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        (0..6).map { state.weekStart.plus(it, DateTimeUnit.DAY) }.forEach { date ->
            val add = if (state.plansOn(date).isEmpty()) null else ({ state.open(Screen.AddSession(date)) })
            Day(date, date == state.today, workouts.filter { it.date == date }, outcomes, dragging, add) { state.open(Screen.Detail(it)) }
        }
    }
}

@Composable
private fun Day(
    date: LocalDate, isToday: Boolean, workouts: List<Scheduled>, outcomes: Map<Scheduled, Outcome>,
    dragging: Dragging, add: (() -> Unit)?, onOpen: (Scheduled) -> Unit,
) {
    val color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val lifted = dragging.item
    val here = lifted != null && lifted.date != date && dragging.target == date
    Row(
        // The day a session is dragged from is drawn last, so that the session passes over the other days.
        Modifier.zIndex(if (lifted?.date == date) 1f else 0f).fillMaxWidth()
            .onGloballyPositioned { dragging.days[date] = it }
            .background(if (here) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent, MaterialTheme.shapes.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(56.dp), horizontalAlignment = Alignment.Start) {
            Text(date.dayName(), style = MaterialTheme.typography.labelMedium, color = color)
            Text("${date.day}", style = MaterialTheme.typography.titleLarge, color = color)
        }
        if (workouts.isEmpty()) {
            Text("Rest", Modifier.weight(1f).padding(16.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                workouts.forEach { key(it.plan.id, it.workout.id) { WorkoutCard(it, outcomes[it], dragging) { onOpen(it) } } }
            }
        }
        if (add != null) IconButton(add) { AppIcon(Res.drawable.add, "Add a session on ${date.dayName()} ${date.short()}") }
    }
}

/** Tap to open. Hold, then drag to move it to another day. */
@Composable
private fun WorkoutCard(item: Scheduled, outcome: Outcome?, dragging: Dragging, onClick: () -> Unit) {
    val workout = item.workout
    val current by rememberUpdatedState(item)
    val haptics = LocalHapticFeedback.current
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val lifted = dragging.item?.let { it.plan.id == item.plan.id && it.workout.id == workout.id } == true
    Card(
        onClick,
        Modifier.zIndex(if (lifted) 1f else 0f).fillMaxWidth()
            .onGloballyPositioned { place[0] = it }
            .pointerInput(dragging) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { at ->
                        place[0]?.let { dragging.start(current, it, at) }
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onDragEnd = dragging::end,
                    onDragCancel = dragging::cancel,
                ) { change, _ ->
                    change.consume()
                    place[0]?.let { dragging.move(it, change.position) }
                }
            }
            // After the gesture, so that moving the card does not shift the finger's position on it.
            .graphicsLayer { translationY = if (lifted) dragging.offset else 0f },
        elevation = CardDefaults.cardElevation(defaultElevation = if (lifted) 8.dp else 0.dp),
    ) {
        Row(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            AppIcon(icon(workout.sport), workout.sport.label)
            Column(Modifier.weight(1f)) {
                Text(workout.name, style = MaterialTheme.typography.titleMedium)
                Text(summary(workout), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                outcome?.text?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            when (outcome?.went) {
                Went.Done -> Icon(painterResource(Res.drawable.check), "Done", tint = MaterialTheme.colorScheme.primary)
                Went.Partly -> Icon(painterResource(Res.drawable.half_done), null, tint = MaterialTheme.colorScheme.primary)
                Went.Missed -> Icon(painterResource(Res.drawable.remove), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                null -> {}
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
            workout.aim?.let { Text(describe(it), style = MaterialTheme.typography.titleMedium) }
            workout.note?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            workout.items.forEach { block ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    if (workout.sport == Sport.Strength) {
                        StrengthBlock(block, { _, step -> step.exercise?.let { { state.open(Screen.HowTo(it)) } } })
                    } else if (block is Repeat) {
                        Text(
                            "Repeat ${block.times} times", Modifier.padding(start = 16.dp, top = 16.dp),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        )
                        block.steps.forEach { StepRow(it, workout.sport) }
                    } else {
                        StepRow(block as Step, workout.sport)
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
