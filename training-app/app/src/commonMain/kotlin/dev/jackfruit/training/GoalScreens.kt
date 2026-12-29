@file:OptIn(ExperimentalMaterial3Api::class)

package dev.jackfruit.training

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.jackfruit.training.res.*
import dev.jackfruit.training.res.Res
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import org.jetbrains.compose.resources.painterResource

private val colors @Composable get() = MaterialTheme.colorScheme
private val type @Composable get() = MaterialTheme.typography

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = type.bodyMedium, color = colors.onSurfaceVariant)

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 24.dp, bottom = 4.dp), style = type.titleSmall, color = colors.primary)

/** A name and its best on one line. */
@Composable
private fun TitleRow(name: String, value: String) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
    Text(name, Modifier.weight(1f).padding(end = 12.dp), style = type.bodyLarge)
    Text(value, style = type.titleLarge, fontWeight = FontWeight.Bold)
}

/** One part for each step in the plan, filled once it is done. The ones in [new] get another colour. */
@Composable
private fun StepsBar(bar: GoalBar, new: List<Record> = emptyList()) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
    bar.steps.forEach { step ->
        val color = if (step in new) colors.tertiary else if (bar.done(step)) colors.primary else colors.surfaceContainerHighest
        Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
    }
}

private fun bestText(bar: GoalBar) = bar.best?.let { formatBest(bar.kind, it.value) } ?: "None yet"

private fun daysLeft(days: Int) = when {
    days < 0 -> "now past"
    days == 0 -> "today"
    days == 1 -> "tomorrow"
    days < 14 -> "$days days to go"
    else -> "${days / 7} weeks to go"
}

// --- Goal page ---

@Composable
fun GoalsScreen(state: AppState, navigation: @Composable () -> Unit) {
    val goal = state.goal
    val course = state.course
    val (planned, others) = bars(course, state.activities).partition { it.steps.isNotEmpty() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Goals") },
                actions = { if (goal != null) TextButton(state::setGoal) { Text("Edit goal") } },
            )
        },
        bottomBar = navigation,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            if (goal == null) {
                Text("Pick a race and a time to aim for.", style = type.bodyLarge, color = colors.onSurfaceVariant)
                Button(state::setGoal, Modifier.padding(top = 12.dp)) { Text("Set a goal") }
            } else GoalHeader(state, goal)
            if (course == null) {
                Heading("Your plan")
                Text("Add a plan to see its steps here, week by week.", style = type.bodyLarge, color = colors.onSurfaceVariant)
                OutlinedButton({ state.open(Screen.ChoosePlan) }, Modifier.padding(top = 12.dp)) { Text("Choose a plan") }
            } else {
                val weeks = weeks(course)
                if (weeks.isNotEmpty()) {
                    Heading("Week by week")
                    WeeksView(state, weeks)
                }
            }
            if (planned.isNotEmpty()) Heading("Steps in your plan")
            planned.forEach { BarRow(state, it) }
            if (others.isNotEmpty()) Heading(if (planned.isEmpty()) "Bests" else "Other bests")
            others.forEach { bar ->
                Column(Modifier.padding(vertical = 10.dp)) {
                    TitleRow(bar.kind.label, bestText(bar))
                    bar.best?.let { Quiet(it.date.long()) }
                }
            }
        }
    }
}

@Composable
private fun GoalHeader(state: AppState, goal: RaceGoal) {
    Text(goalTitle(goal), style = type.headlineLarge)
    Text("${goal.date.long()}, ${daysLeft(state.today.daysUntil(goal.date))}", Modifier.padding(top = 4.dp), style = type.bodyLarge, color = colors.onSurfaceVariant)
    val best = marks(raceKind(goal.metres), state.activities).lastOrNull()?.value
    val guess = prediction(goal.metres, state.activities)
    when {
        best != null && best < goal.seconds -> Quiet("Done in ${formatClock(best)}", Modifier.padding(top = 4.dp))
        guess != null -> Quiet("Your bests point to about ${rounded(guess)}${if (goal.metres == MARATHON_METRES) " or slower" else ""}", Modifier.padding(top = 4.dp))
    }
}

/** To the nearest minute for longer races, as an estimate is no better than that. */
private fun rounded(seconds: Int) = if (seconds < 3600) formatClock(seconds) else formatClock((seconds + 30) / 60 * 60).removeSuffix(":00")

/** A circle for each week, and under them the main thing to achieve in the one that was tapped. */
@Composable
private fun WeeksView(state: AppState, weeks: List<Week>) {
    val now = weeks.indexOfLast { it.monday <= state.today }
    var picked by remember(weeks.size) { mutableStateOf<Int?>(null) }
    val chosen = picked ?: now.coerceAtLeast(0)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Long plans scroll, starting near this week.
        val cell = maxOf(maxWidth / weeks.size, 32.dp)
        val scroll = rememberScrollState(with(LocalDensity.current) { (cell * now - maxWidth / 2).roundToPx() }.coerceAtLeast(0))
        Row(Modifier.horizontalScroll(scroll)) {
            weeks.forEachIndexed { i, week ->
                val done = week.doneOn != null
                Column(
                    Modifier.width(cell).clip(RoundedCornerShape(12.dp)).background(if (i == chosen) colors.surfaceContainerHigh else Color.Transparent)
                        .selectable(i == chosen, role = Role.Tab) { picked = i }
                        .clearAndSetSemantics { contentDescription = "${if (week.race) "Race day" else "Week ${i + 1}"}, ${describe(week)}" + if (done) ", done" else ""; selected = i == chosen }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth().height(28.dp), Alignment.Center) {
                        Row(Modifier.fillMaxWidth().height(4.dp)) {
                            Box(Modifier.weight(1f).fillMaxHeight().background(if (i == 0) Color.Transparent else if (i <= now) colors.primary else colors.surfaceContainerHighest))
                            Box(Modifier.weight(1f).fillMaxHeight().background(if (i == weeks.lastIndex) Color.Transparent else if (i < now) colors.primary else colors.surfaceContainerHighest))
                        }
                        Box(
                            Modifier.size(24.dp).clip(CircleShape).background(if (done) colors.primary else colors.surface)
                                .border(3.dp, if (done || i >= now) colors.primary else colors.outline, CircleShape),
                            Alignment.Center,
                        ) {
                            if (done) Icon(painterResource(Res.drawable.check), null, Modifier.size(16.dp), tint = colors.onPrimary)
                            else if (week.race) Icon(painterResource(Res.drawable.flag), null, Modifier.size(14.dp), tint = colors.primary)
                        }
                    }
                    Text(
                        if (week.race) "Race" else "${i + 1}", softWrap = false, style = type.labelMedium, fontWeight = if (i == now) FontWeight.Bold else null,
                        color = if (i == now) colors.primary else colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
    val week = weeks[chosen]
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "See this week") { state.showWeek(week.monday) }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(describe(week), style = type.bodyLarge, fontWeight = FontWeight.Medium)
            Quiet(
                "${if (week.race) "Race day" else "Week ${chosen + 1}"} · " + when {
                    week.doneOn != null -> "Done on ${week.doneOn.long()}"
                    week.goal.date < state.today -> "Was planned for ${week.goal.date.long()}"
                    else -> "${week.goal.date.dayName()} ${week.goal.date.long()}"
                },
            )
        }
        AppIcon(Res.drawable.chevron_right)
    }
}

@Composable
private fun BarRow(state: AppState, bar: GoalBar) = Column(
    Modifier.fillMaxWidth().clickable(onClickLabel = "See every step") { state.open(Screen.Category(bar.kind)) }.padding(vertical = 10.dp),
    Arrangement.spacedBy(5.dp),
) {
    TitleRow(bar.kind.label, bestText(bar))
    StepsBar(bar)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        val next = bar.next
        val last = bar.steps.last()
        Quiet(if (next == null) "Every step done" else "Next: ${formatStep(bar.kind, next.value)}, ${next.date.short()}")
        if (next != last) Quiet(formatStep(bar.kind, last.value))
    }
}

// --- Every step of one bar ---

@Composable
fun CategoryScreen(state: AppState, kind: Kind) {
    val bar = bars(state.course, state.activities).firstOrNull { it.kind == kind } ?: return
    SubScreen(state, kind.label) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(bestText(bar), style = type.displayLarge, fontWeight = FontWeight.Bold)
            Text(
                bar.best?.let { if (kind == Kind.Strength) "Since your plan began" else "Your best, ${it.date.long()}" } ?: "It fills in when you update from your watch.",
                style = type.bodyLarge, color = colors.onSurfaceVariant,
            )
            Heading("Steps in your plan")
            bar.steps.forEachIndexed { i, step ->
                val date = bar.date(step)
                Row(
                    Modifier.fillMaxWidth().height(68.dp).clickable(onClickLabel = "See this week") { state.showWeek(step.date.monday()) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val line = if (date != null) colors.primary else colors.surfaceContainerHighest
                    Line(if (i == 0) Color.Transparent else line, if (i == bar.steps.lastIndex) Color.Transparent else line) {
                        Box(Modifier.size(24.dp).clip(CircleShape).background(if (date != null) colors.primary else colors.surface).border(3.dp, colors.primary, CircleShape))
                    }
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(formatStep(kind, step.value), style = type.titleMedium, fontWeight = if (step == bar.next) FontWeight.Bold else null)
                        Quiet(if (date != null) "Done on ${date.long()}" else if (step.date < state.today) "Was planned for ${step.date.long()}" else "${step.date.dayName()} ${step.date.long()}")
                    }
                    if (step == bar.next) Text("Next", style = type.labelLarge, color = colors.primary)
                }
            }
            Quiet("Steps come from the sessions in your plan. Tap one to see its week.", Modifier.padding(top = 12.dp))
        }
    }
}

/** The upright bar beside the steps, with [mark] on it. */
@Composable
private fun Line(top: Color, bottom: Color, mark: @Composable () -> Unit) = Box(Modifier.width(24.dp).fillMaxHeight(), Alignment.Center) {
    Column(Modifier.fillMaxHeight().width(8.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth().background(top))
        Box(Modifier.weight(1f).fillMaxWidth().background(bottom))
    }
    mark()
}

@Composable
private fun BottomButton(text: String, enabled: Boolean = true, onClick: () -> Unit) = Surface {
    Button(onClick, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).height(56.dp), enabled = enabled) { Text(text, style = type.titleMedium) }
}

// --- Setting a goal ---

@Composable
fun SetGoalScreen(state: AppState) {
    val d = state.goalDraft ?: return
    val editing = state.goal != null
    fun set(new: RaceGoal) { state.goalDraft = new }
    var pickRace by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    SubScreen(
        state, if (editing) "Edit goal" else "Set a goal",
        bottomBar = { BottomButton(if (editing) "Save goal" else "Set goal", onClick = state::saveGoal) },
        actions = { if (editing) IconButton({ removing = true }) { AppIcon(Res.drawable.delete, "Remove goal") } },
    ) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) {
                    Field("Race", raceTitle(d.metres)) { pickRace = true }
                    DropdownMenu(pickRace, { pickRace = false }) {
                        races.forEach { metres ->
                            DropdownMenuItem({ Text(raceTitle(metres)) }, {
                                pickRace = false
                                if (metres != d.metres) set(RaceGoal(metres, startingTarget(metres, state.activities), d.date))
                            })
                        }
                    }
                }
                Box(Modifier.weight(1f)) { Field("Date", "${d.date.short()} ${d.date.year}") { pickDate = true } }
            }
            val step = raceStep(d.metres)
            val range = raceRange(d.metres)
            Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedIconButton({ set(d.copy(seconds = d.seconds - step)) }, enabled = d.seconds > range.first) { AppIcon(Res.drawable.remove, "Faster") }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Quiet("Finish in under")
                    Text(formatStep(raceKind(d.metres), d.seconds).removePrefix("Sub "), style = type.displayMedium, fontWeight = FontWeight.Bold)
                }
                OutlinedIconButton({ set(d.copy(seconds = d.seconds + step)) }, enabled = d.seconds < range.last) { AppIcon(Res.drawable.add, "Slower") }
            }
            prediction(d.metres, state.activities)?.let {
                Quiet("Your bests point to about ${rounded(it)}. That is an estimate from your shorter runs${if (d.metres == MARATHON_METRES) ", and often too hopeful for a marathon" else ""}.")
            }
            Quiet("The steps on the way come from your plan. Changing the goal does not change the plan.", Modifier.padding(top = 8.dp))
        }
    }
    if (pickDate) PickDate(d.date, state.today, { pickDate = false }) { set(d.copy(date = it)); pickDate = false }
    if (removing) AlertDialog(
        { removing = false },
        title = { Text("Remove this goal?") },
        text = { Text("Your plan and bests stay.") },
        confirmButton = { TextButton({ removing = false; state.update(null as RaceGoal?); state.back() }) { Text("Remove") } },
        dismissButton = { TextButton({ removing = false }) { Text("Cancel") } },
    )
}

@Composable
private fun Field(label: String, value: String, onClick: () -> Unit) = OutlinedCard(onClick, Modifier.fillMaxWidth()) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(label, style = type.bodySmall, color = colors.onSurfaceVariant)
        Text(value, style = type.bodyLarge)
    }
}

private const val DAY_MILLIS = 86_400_000L

@Composable
private fun PickDate(date: LocalDate, today: LocalDate, close: () -> Unit, pick: (LocalDate) -> Unit) {
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = date.toEpochDays() * DAY_MILLIS,
        yearRange = today.year..today.year + 5,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= today.toEpochDays() * DAY_MILLIS
        },
    )
    DatePickerDialog(
        close,
        confirmButton = { TextButton({ picker.selectedDateMillis?.let { pick(LocalDate.fromEpochDays(it / DAY_MILLIS)) } }, enabled = picker.selectedDateMillis != null) { Text("OK") } },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    ) { DatePicker(picker) }
}

// --- After an update from the watch ---

@Composable
fun WhatMovedScreen(state: AppState) {
    val moved = state.moved
    Scaffold(
        bottomBar = {
            Column(Modifier.navigationBarsPadding().padding(16.dp), Arrangement.spacedBy(4.dp)) {
                Button({ state.back(); state.tab = Tab.Goals }, Modifier.fillMaxWidth().height(56.dp)) { Text("See your goals", style = type.titleMedium) }
                TextButton(state::back, Modifier.fillMaxWidth()) { Text("Done") }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp)) {
            (state.task as? TaskState.Done)?.let { Text(it.message, style = type.bodyLarge, color = colors.onSurfaceVariant) }
            Text("Your progress", Modifier.padding(top = 4.dp, bottom = 16.dp), style = type.headlineLarge)
            moved.forEach { m ->
                val kind = m.bar.kind
                val best = m.bar.best?.value
                Column(Modifier.padding(vertical = 12.dp), Arrangement.spacedBy(6.dp)) {
                    TitleRow(kind.label, bestText(m.bar))
                    if (m.bar.steps.isNotEmpty()) StepsBar(m.bar, m.steps)
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        val gain = if (best != null && best != m.before) formatGain(kind, m.before, best) else "Step done: ${formatStep(kind, m.steps.last().value)}"
                        Text(gain, style = type.bodyMedium, fontWeight = FontWeight.Medium, color = colors.tertiary)
                        if (m.bar.steps.isNotEmpty()) Quiet(m.bar.next?.let { "Next: ${formatStep(kind, it.value)}" } ?: "Every step done")
                    }
                }
            }
        }
    }
}
