@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.jackfruit.training

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.jackfruit.training.res.*
import dev.jackfruit.training.res.Res

// --- Equipment and strength ---

@Composable
fun ProfileScreen(state: AppState) {
    val p = state.profile
    SubScreen(state, "Equipment and strength") { modifier ->
        Column(
            modifier.imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            Arrangement.spacedBy(24.dp),
        ) {
            Muted("Used to build strength sessions. Everything is optional and saves as you go.")
            Section("Equipment") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Kit.entries.forEach { FilterChip(it in p.kit, { state.update(p.copy(kit = p.kit.toggled(it))) }, { Text(it.label) }) }
                }
            }
            Section("Dumbbells") { Dumbbells(p) { state.update(p.copy(dumbbells = it)) } }
            Section("About you") {
                NumberField("Body weight", "kg", p.bodyWeight, 30.0..250.0) { state.update(state.profile.copy(bodyWeight = it)) }
            }
            Section("The most you can do in one go") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WholeField("Push-ups", null, p.pushUps, 0..200) { state.update(state.profile.copy(pushUps = it)) }
                    WholeField("Pull-ups", null, p.pullUps, 0..60) { state.update(state.profile.copy(pullUps = it)) }
                    WholeField("Side plank, weaker side", "seconds", p.sidePlank, 0..600) { state.update(state.profile.copy(sidePlank = it)) }
                }
            }
            Section("Recent best sets") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Muted("The weight of each dumbbell, and how many reps you managed. Sets of 3 to 15 work best.")
                    Lift.entries.forEach { lift ->
                        val best = p.lifts[lift] ?: Best()
                        fun set(new: Best) = state.update(state.profile.copy(lifts = state.profile.lifts + (lift to new)))
                        fun now() = state.profile.lifts[lift] ?: Best()
                        Column {
                            Text(lift.exercise.label, style = MaterialTheme.typography.bodyLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                NumberField("Weight", "kg", best.kilos, 0.5..200.0, Modifier.weight(1f)) { set(now().copy(kilos = it)) }
                                WholeField("Reps", null, best.reps, 1..100, Modifier.weight(1f)) { set(now().copy(reps = it)) }
                            }
                        }
                    }
                }
            }
            Section("Movements to avoid") {
                Muted("If you have an injury, ask a physio or doctor what suits you.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Avoid.entries.forEach { FilterChip(it in p.avoid, { state.update(p.copy(avoid = p.avoid.toggled(it))) }, { Text(it.label) }) }
                }
            }
        }
    }
}

private fun <T> Set<T>.toggled(item: T) = if (item in this) this - item else this + item

@Composable
private fun Muted(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Dumbbells(p: Profile, change: (List<Dumbbell>) -> Unit) {
    var text by remember { mutableStateOf("") }
    val kilos = parse(text)?.takeIf { it in 0.5..200.0 }
    fun add(pair: Boolean) {
        change((p.dumbbells + Dumbbell(kilos!!, pair)).distinct().sortedWith(compareBy({ it.kilos }, { it.pair })))
        text = ""
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        p.dumbbells.forEach { d ->
            val name = "${formatKilos(d.kilos)}, ${if (d.pair) "pair" else "single"}"
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                IconButton({ change(p.dumbbells - d) }) { AppIcon(Res.drawable.delete, "Remove $name") }
            }
        }
        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Dumbbell weight") }, suffix = { Text("kg") }, singleLine = true,
            supportingText = { Text("If yours are adjustable, add each weight you use.") },
            isError = text.isNotBlank() && kilos == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton({ add(true) }, Modifier.weight(1f), enabled = kilos != null) { Text("Add pair") }
            OutlinedButton({ add(false) }, Modifier.weight(1f), enabled = kilos != null) { Text("Add single") }
        }
    }
}

private fun parse(text: String) = text.trim().replace(',', '.').toDoubleOrNull()

/** A number that may be left empty. Only numbers in [range] are passed on. */
@Composable
private fun NumberField(
    label: String, unit: String?, value: Double?, range: ClosedFloatingPointRange<Double>, modifier: Modifier = Modifier.fillMaxWidth(),
    whole: Boolean = false, onChange: (Double?) -> Unit,
) {
    var text by remember { mutableStateOf(value?.let { formatKilos(it).removeSuffix(" kg") } ?: "") }
    fun read(t: String) = parse(t)?.takeIf { it in range && (!whole || it % 1 == 0.0) }
    OutlinedTextField(
        text, { text = it; onChange(read(it)) }, modifier, label = { Text(label) }, suffix = unit?.let { { Text(it) } }, singleLine = true,
        isError = text.isNotBlank() && read(text) == null,
        keyboardOptions = KeyboardOptions(keyboardType = if (whole) KeyboardType.Number else KeyboardType.Decimal),
    )
}

@Composable
private fun WholeField(label: String, unit: String?, value: Int?, range: IntRange, modifier: Modifier = Modifier.fillMaxWidth(), onChange: (Int?) -> Unit) =
    NumberField(label, unit, value?.toDouble(), range.first.toDouble()..range.last.toDouble(), modifier, whole = true) { onChange(it?.toInt()) }

// --- Showing a session ---

/**
 * One part of a strength session. An exercise and its sets take one row. A circuit has a row for each exercise, under [rounds].
 * [onClick] gets the place of a row in the part, and gives null when there is nothing to open.
 */
@Composable
fun StrengthBlock(
    item: Item, onClick: (Int, Step) -> (() -> Unit)?,
    rounds: @Composable (Repeat) -> Unit = {
        Text("${it.times} rounds", Modifier.padding(start = 16.dp, top = 16.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    },
    trailing: @Composable (Step) -> Unit = {},
) = Column {
    val moves = item.moves()
    val alone = item is Repeat && moves.size == 1
    if (item is Repeat && !alone) rounds(item)
    moves.forEachIndexed { i, move ->
        val step = move.step
        Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val open = onClick(i, step)
            Row(
                Modifier.weight(1f).then(if (open != null) Modifier.clickable(onClick = open) else Modifier).padding(horizontal = 16.dp, vertical = 12.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                step.exercise?.let { FigureView(it.figure, { 1f }, Modifier.size(56.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(stepName(step, Sport.Strength), style = MaterialTheme.typography.titleMedium)
                    Muted(
                        listOfNotNull(
                            if (alone) "${(item as Repeat).times} sets" else null, describe(step.length), step.kilos?.let { weightText(it, step.exercise) },
                            move.rest?.let { "${describe(it.length)} rest" },
                        ).joinToString(" · "),
                    )
                    step.cue?.let { Muted(it) }
                }
            }
            trailing(step)
        }
    }
}

// --- Building and editing a session ---

/** What a session is built from. Any change here builds it again. */
@Composable
fun BuildOptions(state: AppState, draft: Draft, recipe: Recipe) {
    val p = state.profile
    Section("Goal") { Segments(Focus.entries, recipe.focus, { it.label }) { state.draft = draft.rebuilt(recipe.copy(focus = it), p, again = true) } }
    Section("Length") { Segments(listOf(20, 30, 45, 60), recipe.minutes, { "$it min" }) { state.draft = draft.rebuilt(recipe.copy(minutes = it), p) } }
    Card({ state.open(Screen.EditProfile) }, Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Equipment and strength", style = MaterialTheme.typography.titleMedium)
                Muted(describe(p))
            }
            AppIcon(Res.drawable.chevron_right)
        }
    }
    val missing = gaps(recipe.focus, p).filter { it != Slot.Extra }
    if (missing.isNotEmpty()) Muted("No ${missing.joinToString(" or ") { it.missing }} exercise suits your settings.")
    OutlinedButton({ state.draft = draft.rebuilt(recipe, p, again = true) }, Modifier.fillMaxWidth()) { Text("Shuffle exercises") }
}

/** The exercises of a strength session. Tapping one opens everything about it in one place. */
@Composable
fun StrengthItems(state: AppState, draft: Draft, set: (Draft) -> Unit) {
    val p = state.profile
    val items = draft.items
    var open by remember { mutableStateOf<Spot?>(null) }
    var picking by remember { mutableStateOf<Spot?>(null) }
    fun move(spot: Spot) = items.getOrNull(spot.item)?.moves()?.getOrNull(spot.move)

    /** Puts another exercise at [spot]. A session being built remembers it, so that a new length keeps the choice. */
    fun choose(spot: Spot, exercise: Exercise) {
        val old = move(spot)
        val block = items.getOrNull(spot.item)
        val focus = draft.recipe?.focus ?: if (block != null && block.moves().size > 1) Focus.Conditioning else Focus.Strength
        val rest = if (old != null) old.rest else Step(Phase.Rest, Length.Seconds(if (block != null) 30 else 60))
        val before = old?.step?.exercise
        val recipe = draft.recipe?.let { r -> r.copy(exercises = if (before == null) r.exercises + exercise else r.exercises.map { if (it == before) exercise else it }) }
        set(draft.copy(items = items.with(spot, Move(startingSet(exercise, focus, p), rest)), recipe = recipe?.copy(exercises = recipe.exercises.distinct())))
    }

    Text("Tap an exercise to change it", style = MaterialTheme.typography.titleMedium)
    items.forEachIndexed { i, item ->
        OutlinedCard(Modifier.fillMaxWidth()) {
            StrengthBlock(
                item, { j, _ -> { open = Spot(i, j) } },
                rounds = { circuit -> RepeatHeader("${circuit.times} rounds", circuit) { set(draft.copy(items = items.replaced(i, circuit.copy(times = it)))) } },
                trailing = { step ->
                    val recipe = draft.recipe
                    val next = if (recipe != null && step.exercise != null) swaps(step.exercise, recipe, p).firstOrNull() else null
                    if (next != null) TextButton({ choose(Spot(i, item.moves().indexOfFirst { it.step === step }), next) }) { Text("Swap") }
                },
            )
            if (item is Repeat && item.moves().size > 1) Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ picking = Spot(i, item.moves().size) }) { Text("Add to circuit") }
                Row(Modifier.weight(1f), Arrangement.End) {
                    Arrange(i, items.size, "circuit", { set(draft.copy(items = items.swapped(i, it))) }) { set(draft.copy(items = items.dropped(i))) }
                }
            }
        }
    }
    OutlinedButton({ picking = Spot(items.size) }, Modifier.fillMaxWidth()) { Text("Add exercise") }
    if ((items.firstOrNull() as? Step)?.phase != Phase.WarmUp) {
        TextButton({ set(draft.copy(items = listOf(Step(Phase.WarmUp, minutes(5))) + items)) }) { Text("Add a warm-up") }
    }

    open?.let { spot ->
        val now = move(spot) ?: return@let
        val item = items[spot.item]
        val circuit = item is Repeat && item.moves().size > 1
        MoveSheet(
            now, (item as? Repeat)?.takeIf { !circuit }, p, if (circuit) spot.move else spot.item, if (circuit) item.moves().size else items.size,
            close = { open = null },
            change = { set(draft.copy(items = items.with(spot, it))) },
            sets = { set(draft.copy(items = items.replaced(spot.item, (item as Repeat).copy(times = it)))) },
            arrange = { to ->
                if (circuit) {
                    set(draft.copy(items = items.replaced(spot.item, (item as Repeat).copy(steps = item.moves().swapped(spot.move, to).flatMap { listOfNotNull(it.step, it.rest) }))))
                    open = spot.copy(move = to)
                } else {
                    set(draft.copy(items = items.swapped(spot.item, to)))
                    open = Spot(to)
                }
            },
            remove = {
                open = null
                set(draft.copy(items = items.with(spot, null), recipe = draft.recipe?.let { r -> r.copy(exercises = r.exercises.filter { it != now.step.exercise }) }))
            },
            swap = { open = null; picking = spot },
            howTo = { open = null; now.step.exercise?.let { state.open(Screen.HowTo(it)) } },
        )
    }
    picking?.let { spot ->
        ExercisePicker(move(spot)?.step?.exercise, p, { picking = null }) { exercise ->
            choose(spot, exercise)
            picking = null
            // Straight on to its sets and weight.
            open = spot
        }
    }
}

private val setSeconds = (5..60 step 5) + (70..180 step 10) + (240..1_800 step 60)

/** Everything about one exercise. [block] is set when it has sets of its own, and not a place in a circuit. */
@Composable
private fun MoveSheet(
    move: Move, block: Repeat?, p: Profile, index: Int, size: Int, close: () -> Unit,
    change: (Move) -> Unit, sets: (Int) -> Unit, arrange: (Int) -> Unit, remove: () -> Unit, swap: () -> Unit, howTo: () -> Unit,
) {
    val step = move.step
    val exercise = step.exercise
    fun set(new: Step) = change(move.copy(step = new))
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp), Arrangement.spacedBy(12.dp)) {
            Text(stepName(step, Sport.Strength), style = MaterialTheme.typography.headlineSmall)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (exercise != null) {
                    TextButton(swap) { Text("Change") }
                    TextButton(howTo) { Text("How to") }
                }
                Row(Modifier.weight(1f), Arrangement.End) { Arrange(index, size, "exercise", arrange, remove) }
            }
            if (exercise != null) Segments(listOf(true, false), step.length is Length.Reps, { if (it) "Reps" else "Time" }) { reps ->
                if (reps != step.length is Length.Reps) set(step.copy(length = if (reps) Length.Reps(10) else Length.Seconds(40)))
            }
            if (block != null) PickRow("Sets", "${block.times}", block.times, (2..10).toList(), sets)
            when (val length = step.length) {
                is Length.Reps -> PickRow("Reps", "${length.value}", length.value, (1..50).toList()) { set(step.copy(length = Length.Reps(it))) }
                is Length.Seconds -> PickRow("Time", describe(length), length.value, setSeconds) { set(step.copy(length = Length.Seconds(it))) }
                is Length.Metres -> {}
            }
            if (exercise != null) {
                // The person's own dumbbells, or common weights when none are entered.
                val owned = p.dumbbells.filter { it.pair || !exercise.facts.pair }.map { it.kilos }.ifEmpty { ((2..30 step 2) + (35..60 step 5)).map { it.toDouble() } }
                PickRow("Weight", step.kilos?.let { weightText(it, exercise) } ?: "None", step.kilos ?: 0.0, listOf(0.0) + owned) { kilos -> set(step.copy(kilos = kilos.takeIf { it > 0 })) }
            }
            if (exercise != null && (block != null || move.rest != null)) {
                val rest = (move.rest?.length as? Length.Seconds)?.value ?: 0
                PickRow("Rest", if (rest == 0) "None" else describe(Length.Seconds(rest)), rest, (0..300 step 15).toList()) {
                    change(move.copy(rest = if (it == 0) null else Step(Phase.Rest, Length.Seconds(it))))
                }
            }
            Button(close, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Done") }
        }
    }
}

/** A name, and buttons for the next choice up or down. */
@Composable
private fun <T : Comparable<T>> PickRow(label: String, text: String, value: T, choices: List<T>, onChange: (T) -> Unit) {
    val less = choices.filter { it < value }.maxOrNull()
    val more = choices.filter { it > value }.minOrNull()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        FilledTonalIconButton({ less?.let(onChange) }, enabled = less != null) { AppIcon(Res.drawable.remove, "Less: $label") }
        Text(text, Modifier.width(112.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        FilledTonalIconButton({ more?.let(onChange) }, enabled = more != null) { AppIcon(Res.drawable.add, "More: $label") }
    }
}

/** Every exercise. Ones that work the same part as [now] come first, and ones that do not suit the person's settings last. */
@Composable
private fun ExercisePicker(now: Exercise?, p: Profile, close: () -> Unit, pick: (Exercise) -> Unit) {
    val (suited, others) = remember(p) { Exercise.entries.partition { e -> Focus.entries.any { setFor(e, it, p) != null } } }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            fun rows(all: List<Exercise>) = items(all) { e ->
                Row(Modifier.fillMaxWidth().clickable { pick(e) }.padding(vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    FigureView(e.figure, { 1f }, Modifier.size(56.dp))
                    Text(e.label, style = MaterialTheme.typography.bodyLarge)
                }
            }
            item { Text("Choose an exercise", Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.headlineSmall) }
            rows((suited - setOfNotNull(now)).sortedBy { now == null || it.facts.slot != now.facts.slot })
            if (others.isNotEmpty()) {
                item { Column(Modifier.padding(top = 16.dp)) { Muted("These need other equipment, or do not suit your settings") } }
                rows(others - setOfNotNull(now))
            }
        }
    }
}

private fun describe(p: Profile): String {
    val kit = p.kit.sorted().map { it.label.lowercase() } + listOfNotNull("dumbbells".takeIf { p.dumbbells.isNotEmpty() })
    return if (kit.isEmpty()) "Nothing added yet, so these need no equipment" else kit.joinToString(", ").replaceFirstChar { it.uppercase() }
}
