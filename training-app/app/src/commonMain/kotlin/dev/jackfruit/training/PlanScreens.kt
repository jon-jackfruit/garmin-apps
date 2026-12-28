@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.jackfruit.training

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.jackfruit.training.res.*
import dev.jackfruit.training.res.Res
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import kotlin.math.roundToInt

@Composable
fun <T> Segments(options: List<T>, selected: T, label: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { i, option ->
            SegmentedButton(
                option == selected, { onSelect(option) }, SegmentedButtonDefaults.itemShape(i, options.size), icon = {},
            ) { Text(label(option), maxLines = 1) }
        }
    }
}

@Composable
fun ChoosePlanScreen(state: AppState) {
    var sport by remember { mutableStateOf(Sport.Run) }
    SubScreen(state, "Choose a plan") { modifier ->
        LazyColumn(modifier) {
            item { Segments(Sport.entries, sport, { it.label }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { sport = it } }
            items(standardPlans.filter { it.sport == sport }) { spec ->
                ListItem(
                    headlineContent = { Text(spec.name) },
                    supportingContent = { Text("${formatDelta(spec)} · ${spec.weeks} weeks · ${spec.days.size} days a week") },
                    leadingContent = { AppIcon(icon(spec.sport)) },
                    trailingContent = { AppIcon(Res.drawable.chevron_right) },
                    modifier = Modifier.clickable { state.open(Screen.Customise(spec)) },
                )
            }
        }
    }
}

@Composable
fun CustomiseScreen(state: AppState, initial: PlanSpec) {
    var spec by remember { mutableStateOf(initial) }
    val nextMonday = state.today.monday().plus(7, DateTimeUnit.DAY)
    var start by remember { mutableStateOf(state.defaultStart()) }
    val problem = problem(spec)

    SubScreen(
        state, spec.name,
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    Text(
                        problem ?: caution(spec) ?: "${formatDelta(spec)} over ${spec.weeks} weeks",
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                    Button({ state.addPlan(spec, start) }, Modifier.fillMaxWidth(), enabled = problem == null) { Text("Create plan") }
                }
            }
        },
    ) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(24.dp)) {
            if (spec.goal == Goal.Time) {
                Section("Distance") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        raceDistances(spec.sport).forEach { metres ->
                            FilterChip(spec.raceMetres == metres, { spec = spec.withRace(metres) }, { Text(raceName(spec.sport, metres)) })
                        }
                    }
                }
            }
            val (now, goal) = when (spec.goal) {
                Goal.Distance -> "Longest ${if (spec.sport == Sport.Run) "run" else "ride"} now" to "Target distance"
                Goal.Time -> "Time now" to "Target time"
                Goal.Hours -> "Weekly training now" to "Target weekly training"
            }
            ValuePicker(now, spec, spec.current) { spec = spec.copy(current = it) }
            ValuePicker(goal, spec, spec.target) { spec = spec.copy(target = it) }
            NumberPicker("Plan length", "${spec.weeks} weeks", spec.weeks, planWeeks, 1) { spec = spec.copy(weeks = it) }
            Section("Training days") {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    dayNames.forEachIndexed { i, name ->
                        val day = i + 1
                        FilterChip(day in spec.days, { spec = spec.copy(days = if (day in spec.days) spec.days - day else spec.days + day) }, { Text(name.take(2)) })
                    }
                }
            }
            Section("Start") {
                val first = state.today.monday().takeIf { it == state.today }
                Segments(listOfNotNull(first, nextMonday), start, { if (it == first) "Today" else "Mon ${it.short()}" }) { start = it }
            }
        }
    }
}

/** Keeps the same pace when the distance changes, so that the times stay sensible. */
private fun PlanSpec.withRace(metres: Int): PlanSpec {
    val step = valueStep(sport, goal, metres)
    fun scaled(seconds: Int) = (seconds.toDouble() * metres / raceMetres / step).roundToInt() * step
    val now = scaled(current)
    val name = if (metres == raceMetres) name else "Faster ${if (sport == Sport.Run && metres <= 10_000) "${metres / 1000}K" else raceName(sport, metres).lowercase()}"
    return copy(raceMetres = metres, current = now, target = minOf(scaled(target), now - step), name = name)
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun ValuePicker(title: String, spec: PlanSpec, value: Int, onChange: (Int) -> Unit) = NumberPicker(
    title, formatValue(spec.goal, value), value,
    valueRange(spec.sport, spec.goal, spec.raceMetres), valueStep(spec.sport, spec.goal, spec.raceMetres), onChange,
)

/** A slider to get close, with buttons for single steps. */
@Composable
private fun NumberPicker(title: String, label: String, value: Int, range: IntRange, step: Int, onChange: (Int) -> Unit) {
    fun set(v: Int) = onChange(v.coerceIn(range))
    Section(title) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            FilledTonalIconButton({ set(value - step) }, enabled = value > range.first) { AppIcon(Res.drawable.remove, "Less: $title") }
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            FilledTonalIconButton({ set(value + step) }, enabled = value < range.last) { AppIcon(Res.drawable.add, "More: $title") }
        }
        Slider(
            value.toFloat(), { set((it / step).roundToInt() * step) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
        )
    }
}
