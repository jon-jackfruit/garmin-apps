@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.jackfruit.training

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.jackfruit.training.res.*
import dev.jackfruit.training.res.Res
import kotlinx.datetime.LocalDate
import kotlin.math.roundToInt

@Composable
fun AddSessionScreen(state: AppState, date: LocalDate) {
    val plans = state.plansOn(date)
    var sport by remember { mutableStateOf(plans.firstOrNull()?.spec?.sport ?: Sport.Run) }
    SubScreen(state, "Add to ${date.dayName()} ${date.short()}") { modifier ->
        LazyColumn(modifier) {
            item { Segments(Sport.entries, sport, { it.label }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { sport = it } }
            if (sport == Sport.Strength) item {
                ListItem(
                    headlineContent = { Text("Build a session") },
                    supportingContent = { Text("Made for your goal, equipment and strength") },
                    leadingContent = { AppIcon(Res.drawable.add) },
                    trailingContent = { AppIcon(Res.drawable.chevron_right) },
                    modifier = Modifier.clickable {
                        (plans.firstOrNull { it.spec.sport == Sport.Strength } ?: plans.firstOrNull())
                            ?.let { state.edit(draft(it, date, blank(Sport.Strength)).rebuilt(Recipe(), state.profile, again = true)) }
                    },
                )
            }
            items(templates.filter { it.sport == sport } + blank(sport)) { t ->
                ListItem(
                    headlineContent = { Text(t.name) },
                    supportingContent = { Text(t.about) },
                    leadingContent = { AppIcon(icon(t.sport)) },
                    trailingContent = { AppIcon(Res.drawable.chevron_right) },
                    modifier = Modifier.clickable {
                        (plans.firstOrNull { it.spec.sport == t.sport } ?: plans.firstOrNull())?.let { state.edit(draft(it, date, t)) }
                    },
                )
            }
        }
    }
}

private fun newStep() = Step(Phase.Work, minutes(10), zone(2))
private fun newRepeat() = Repeat(4, listOf(Step(Phase.Work, minutes(3), zone(4)), Step(Phase.Rest, minutes(2), zone(1))))

/** Adds or changes a session of any sport. A strength session can also be built here, from a goal and a length. */
@Composable
fun EditSessionScreen(state: AppState) {
    val draft = state.draft ?: return
    val plan = state.plans.firstOrNull { it.id == draft.planId } ?: return
    val problem = problem(draft)
    val totals = totals(draft.items, draft.sport, plan.spec)
    var picking by remember { mutableStateOf(false) }
    fun set(new: Draft) { state.draft = new }

    SubScreen(
        state, if (draft.id != null) "Edit session" else if (draft.recipe != null) "Build a session" else "Add session",
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.navigationBarsPadding().imePadding().padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    val (metres, seconds) = totals
                    val length = "About ${formatHours((seconds / 60).roundToInt())}" +
                        if (metres > 0) " · ${formatKm(metres.toInt() / 500 * 500)}" else ""
                    Text(
                        problem ?: length, style = MaterialTheme.typography.bodyLarge,
                        color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                    Button(state::saveDraft, Modifier.fillMaxWidth(), enabled = problem == null) {
                        val count = dates(plan, draft).size
                        Text(if (draft.id != null) "Save" else if (count == 1) "Add to plan" else "Add $count sessions")
                    }
                }
            }
        },
    ) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(16.dp)) {
            // While building, the exercises matter more than the name.
            if (draft.recipe != null) BuildOptions(state, draft, draft.recipe) else Details(state, draft, plan, ::set) { picking = true }
            draft.note?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (draft.sport == Sport.Strength) StrengthItems(state, draft, ::set) else StepItems(draft, ::set)
            if (draft.sport == Sport.Run) AimPicker(draft.aim, totals.first.roundToInt(), state) { set(draft.copy(aim = it)) }
            if (draft.recipe != null) Details(state, draft, plan, ::set) { picking = true }
        }
    }

    if (picking) DateDialog(draft.date, plan, { picking = false }) { set(draft.copy(date = it)) }

    if (state.askDiscard) {
        AlertDialog(
            { state.askDiscard = false },
            title = { Text("Discard your changes?") },
            confirmButton = { TextButton(state::discardDraft) { Text("Discard") } },
            dismissButton = { TextButton({ state.askDiscard = false }) { Text("Keep editing") } },
        )
    }
}

/** The name, day and plan. */
@Composable
private fun Details(state: AppState, draft: Draft, plan: Plan, set: (Draft) -> Unit, pickDate: () -> Unit) {
    OutlinedTextField(draft.name, { set(draft.copy(name = it)) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
    OutlinedButton(pickDate, Modifier.fillMaxWidth()) {
        AppIcon(Res.drawable.calendar_month)
        Text("${draft.date.dayName()} ${draft.date.short()}", Modifier.padding(start = 8.dp))
    }
    if (draft.id != null) return
    val plans = state.plansOn(draft.date)
    if (plans.size > 1) Section("Plan") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            plans.forEach { FilterChip(it.id == draft.planId, { set(draft.copy(planId = it.id)) }, { Text(it.spec.name) }) }
        }
    }
    if (dates(plan, draft.copy(weekly = true)).size > 1) SwitchRow("Repeat every week", "Until the plan ends on ${plan.end.short()}", draft.weekly) { set(draft.copy(weekly = it)) }
}

@Composable
private fun SwitchRow(title: String, about: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.toggleable(on, role = Role.Switch, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(about, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, null)
    }

/** The time to beat in a time trial or race. It becomes a step on the goal page. */
@Composable
private fun AimPicker(aim: Aim?, metres: Int, state: AppState, change: (Aim?) -> Unit) {
    // A little leeway, as the length can be an estimate.
    val distances = Kind.entries.filter { it.timed && it.metres <= metres * 1.02 }.map { it.metres }
    if (distances.isEmpty() && aim == null) return
    fun start(metres: Int) = Aim(metres, startingTarget(metres, state.activities))
    SwitchRow("Time to beat", "For a time trial or race. Shown in your goals.", aim != null) { on -> change(if (on) start(distances.last()) else null) }
    if (aim == null) return
    Chips((distances + aim.metres).distinct().sorted(), aim.metres, ::raceTitle) { if (it != aim.metres) change(start(it)) }
    Stepper("time to beat", "Under ${formatClock(aim.seconds)}", aim.seconds, raceRange(aim.metres).step(if (aim.metres < HALF_METRES) 5 else 60).toList()) { change(aim.copy(seconds = it)) }
}

/** The steps of a run or ride. Tapping one opens it. */
@Composable
private fun StepItems(draft: Draft, set: (Draft) -> Unit) {
    var open by remember { mutableStateOf<Pair<Int, Int?>?>(null) }
    /** Replaces one item, and keeps a name such as "Easy run 5 km" in step with it. */
    fun setItem(index: Int, new: Item) =
        set(draft.copy(items = draft.items.replaced(index, new), name = renamed(draft.name, draft.items[index], new)))
    Text("Tap a step to change it", style = MaterialTheme.typography.titleMedium)
    draft.items.forEachIndexed { i, item ->
        OutlinedCard(Modifier.fillMaxWidth()) {
            if (item is Repeat) {
                RepeatHeader("Repeat ${item.times} times", item) { setItem(i, item.copy(times = it)) }
                item.steps.forEachIndexed { j, step -> StepRow(step, draft.sport, Modifier.clickable { open = i to j }) }
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ setItem(i, item.copy(steps = item.steps + newStep())) }) { Text("Add step") }
                    Row(Modifier.weight(1f), Arrangement.End) {
                        Arrange(i, draft.items.size, "repeat", { set(draft.copy(items = draft.items.swapped(i, it))) }) {
                            set(draft.copy(items = draft.items.dropped(i)))
                        }
                    }
                }
            } else {
                StepRow(item as Step, draft.sport, Modifier.clickable { open = i to null })
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton({ set(draft.copy(items = draft.items + newStep())) }, Modifier.weight(1f)) { Text("Add step") }
        OutlinedButton({ set(draft.copy(items = draft.items + newRepeat())) }, Modifier.weight(1f)) { Text("Add repeat") }
    }

    val (at, inner) = open ?: return
    val item = draft.items.getOrNull(at)
    val inside = (item as? Repeat)?.steps
    val step = (if (inner != null) inside?.getOrNull(inner) else item as? Step) ?: return
    StepSheet(
        step, draft.sport, inner ?: at, inside?.size ?: draft.items.size, close = { open = null },
        change = { new -> setItem(at, if (inner != null) (item as Repeat).copy(steps = inside!!.replaced(inner, new)) else new) },
        move = { to ->
            if (inner != null) setItem(at, (item as Repeat).copy(steps = inside!!.swapped(inner, to))) else set(draft.copy(items = draft.items.swapped(at, to)))
            open = if (inner != null) at to to else to to null
        },
        remove = {
            open = null
            // A repeat with no steps left goes too.
            if (inner != null && inside!!.size > 1) setItem(at, (item as Repeat).copy(steps = inside.dropped(inner)))
            else set(draft.copy(items = draft.items.dropped(at)))
        },
    )
}

@Composable
fun RepeatHeader(text: String, item: Repeat, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text, Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        )
        IconButton({ onChange(item.times - 1) }, enabled = item.times > 2) { AppIcon(Res.drawable.remove, "Fewer repeats") }
        IconButton({ onChange(item.times + 1) }, enabled = item.times < 30) { AppIcon(Res.drawable.add, "More repeats") }
    }
}

/** Buttons to move something up or down a list, or remove it. */
@Composable
fun Arrange(index: Int, size: Int, what: String, move: (Int) -> Unit, remove: () -> Unit) {
    IconButton({ move(index - 1) }, enabled = index > 0) { AppIcon(Res.drawable.arrow_upward, "Move $what up") }
    IconButton({ move(index + 1) }, enabled = index < size - 1) { AppIcon(Res.drawable.arrow_downward, "Move $what down") }
    IconButton(remove) { AppIcon(Res.drawable.delete, "Remove $what") }
}

private const val DAY_MILLIS = 86_400_000L

@Composable
private fun DateDialog(date: LocalDate, plan: Plan, close: () -> Unit, onPick: (LocalDate) -> Unit) {
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = date.toEpochDays() * DAY_MILLIS,
        selectableDates = remember(plan.start) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= plan.start.toEpochDays() * DAY_MILLIS
            }
        },
    )
    DatePickerDialog(
        close,
        confirmButton = {
            TextButton({
                picker.selectedDateMillis?.let { onPick(LocalDate.fromEpochDays((it / DAY_MILLIS).toInt())) }
                close()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    ) { DatePicker(picker) }
}

// --- One step ---

private val secondChoices = (5..60 step 5) + (75..300 step 15) + (330..600 step 30) + (660..3600 step 60) + (3900..36_000 step 300)
private val runMetres = (100..1_000 step 100) + (1_200..3_000 step 200) + (3_500..50_000 step 500) + listOf(21_100, 42_200)
private val rideMetres = (500..5_000 step 500) + (6_000..200_000 step 1_000)

@Composable
private fun StepSheet(
    step: Step, sport: Sport, index: Int, size: Int, close: () -> Unit,
    change: (Step) -> Unit, move: (Int) -> Unit, remove: () -> Unit,
) {
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp),
            Arrangement.spacedBy(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Edit step", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                Arrange(index, size, "step", move, remove)
            }
            Section("Type") {
                Chips(Phase.entries, step.phase, { phaseName(it, sport) }) { change(step.copy(phase = it)) }
            }
            Section("Length") {
                Segments(listOf(true, false), step.length is Length.Metres, { if (it) "Distance" else "Time" }) { far ->
                    if (far != step.length is Length.Metres) {
                        change(step.copy(length = if (far) Length.Metres(if (sport == Sport.Run) 1_000 else 5_000) else minutes(5)))
                    }
                }
            }
            when (val length = step.length) {
                is Length.Seconds -> Stepper("time", describe(length), length.value, secondChoices) { change(step.copy(length = Length.Seconds(it))) }
                is Length.Metres -> Stepper("distance", describe(length), length.value, if (sport == Sport.Run) runMetres else rideMetres) {
                    change(step.copy(length = Length.Metres(it)))
                }
                is Length.Reps -> {} // only in strength sessions
            }
            TargetPicker(step.target, sport) { change(step.copy(target = it)) }
            Button(close, Modifier.fillMaxWidth()) { Text("Done") }
        }
    }
}

@Composable
private fun TargetPicker(target: Target?, sport: Sport, change: (Target?) -> Unit) {
    val run = sport == Sport.Run
    val usual = speed(if (run) 1000.0 / 330 else 28 / 3.6)
    Section("Target") {
        Segments(
            listOf(0, 1, 2), when (target) { null -> 0; is Target.HeartRateZone -> 1; is Target.Speed -> 2 },
            { listOf("None", "Heart rate", if (run) "Pace" else "Speed")[it] },
        ) {
            when (it) {
                0 -> change(null)
                1 -> if (target !is Target.HeartRateZone) change(zone(2))
                else -> if (target !is Target.Speed) change(usual)
            }
        }
    }
    when (target) {
        null -> {}
        is Target.HeartRateZone -> Chips((1..5).toList(), target.zone, { "Zone $it" }) { change(zone(it)) }
        is Target.Speed -> {
            val middle = (target.low + target.high) / 2000.0
            if (run) {
                Stepper("pace", describe(target, sport), (1000 / middle / 5).roundToInt() * 5, (150..720 step 5).toList()) { change(speed(1000.0 / it)) }
            } else {
                Stepper("speed", describe(target, sport), (middle * 3.6).roundToInt(), (8..60).toList()) { change(speed(it / 3.6)) }
            }
        }
    }
}

@Composable
private fun <T> Chips(options: List<T>, selected: T?, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option -> FilterChip(option == selected, { onSelect(option) }, { Text(label(option)) }) }
    }
}

/** Buttons for the next value up or down, and a slider for bigger changes. */
@Composable
private fun Stepper(what: String, text: String, value: Int, choices: List<Int>, onChange: (Int) -> Unit) {
    val all = remember(value, choices) { (choices + value).distinct().sorted() }
    val at = all.indexOf(value)
    Column {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            FilledTonalIconButton({ onChange(all[at - 1]) }, enabled = at > 0) { AppIcon(Res.drawable.remove, "Less $what") }
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            FilledTonalIconButton({ onChange(all[at + 1]) }, enabled = at < all.lastIndex) { AppIcon(Res.drawable.add, "More $what") }
        }
        Slider(at.toFloat(), { onChange(all[it.roundToInt().coerceIn(all.indices)]) }, valueRange = 0f..all.lastIndex.toFloat())
    }
}
