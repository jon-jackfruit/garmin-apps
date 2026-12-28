@file:OptIn(ExperimentalLayoutApi::class)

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.jackfruit.training.res.*
import dev.jackfruit.training.res.Res
import kotlinx.datetime.LocalDate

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

// --- Building a session ---

@Composable
fun BuildSessionScreen(state: AppState, date: LocalDate) {
    val p = state.profile
    val recipe = state.recipe ?: Recipe()
    fun fresh(r: Recipe) { state.recipe = r.copy(exercises = pick(r.focus, p)) }
    // Picks again if there is nothing yet, or if a change to the equipment rules something out.
    LaunchedEffect(p) { if (recipe.exercises.isEmpty() || recipe.exercises.any { setFor(it, recipe.focus, p) == null }) fresh(recipe) }
    val items = compose(recipe, p)
    SubScreen(
        state, "Build a session",
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(Modifier.navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    OutlinedButton({ fresh(recipe) }, Modifier.weight(1f)) { Text("Shuffle") }
                    Button(
                        {
                            val plans = state.plansOn(date)
                            (plans.firstOrNull { it.spec.sport == Sport.Strength } ?: plans.firstOrNull())
                                ?.let { state.edit(draft(it, date, template(recipe, p))) }
                        },
                        Modifier.weight(1f), enabled = items.isNotEmpty(),
                    ) { Text("Use this") }
                }
            }
        },
    ) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(16.dp)) {
            Section("Goal") { Segments(Focus.entries, recipe.focus, { it.label }) { fresh(recipe.copy(focus = it)) } }
            Muted(
                if (recipe.focus == Focus.Strength) "Heavier sets, mostly 5 to 8 reps, with longer rests."
                else "A circuit of lighter exercises for fitness, balance and stability, with short rests.",
            )
            Section("Length") { Segments(listOf(20, 30, 45, 60), recipe.minutes, { "$it min" }) { state.recipe = recipe.copy(minutes = it) } }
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
            items.filterIsInstance<Repeat>().forEach { block ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Text(
                        if (recipe.focus == Focus.Strength) "${block.times} sets" else "${block.times} rounds",
                        Modifier.padding(start = 16.dp, top = 12.dp),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    )
                    block.steps.filter { it.exercise != null }.forEach { step ->
                        val exercise = step.exercise!!
                        val next = swaps(exercise, recipe, p).firstOrNull()
                        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(
                                Modifier.weight(1f).clickable(onClickLabel = "How to do it") { state.open(Screen.HowTo(exercise)) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FigureView(exercise.figure, { 1f }, Modifier.size(56.dp))
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 12.dp)) {
                                    Text(exercise.label, style = MaterialTheme.typography.titleMedium)
                                    Muted(listOfNotNull(describe(step.length), step.kilos?.let { weightText(it, exercise) }, step.cue).joinToString(" · "))
                                }
                            }
                            TextButton(
                                { state.recipe = recipe.copy(exercises = recipe.exercises.map { if (it == exercise) next!! else it }) },
                                enabled = next != null,
                            ) { Text("Swap") }
                        }
                    }
                }
            }
        }
    }
}

private fun describe(p: Profile): String {
    val kit = p.kit.map { it.label.lowercase() } + listOfNotNull("dumbbells".takeIf { p.dumbbells.isNotEmpty() })
    return if (kit.isEmpty()) "Nothing added yet, so these need no equipment" else kit.joinToString(", ").replaceFirstChar { it.uppercase() }
}
