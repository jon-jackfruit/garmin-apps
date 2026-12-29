@file:OptIn(ExperimentalMaterial3Api::class)

package dev.jackfruit.training

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jackfruit.training.res.*
import dev.jackfruit.training.res.Res
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

private val colors @Composable get() = MaterialTheme.colorScheme
private val type @Composable get() = MaterialTheme.typography

@Composable
private fun Quiet(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = type.bodyMedium, color = colors.onSurfaceVariant)

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 24.dp, bottom = 4.dp), style = type.titleSmall, color = colors.primary)

// --- Bars ---

/** A name and its best on one line. */
@Composable
private fun TitleRow(name: String, value: String) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
    Text(name, Modifier.weight(1f).padding(end = 12.dp), style = type.bodyLarge)
    Text(value, style = type.titleLarge, fontWeight = FontWeight.Bold)
}

/** The bar, split at its achievements. [before] shows the part that is new in another colour, and what is planned is paler. */
@Composable
private fun StepsBar(bar: GoalBar, height: Dp = 10.dp, before: Int? = bar.best) {
    val now = bar.fill()
    val planned = bar.plannedFill()
    val old = bar.fill(before)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
        bar.shown.indices.forEach { i ->
            Box(Modifier.weight(1f).height(height).clip(RoundedCornerShape(3.dp)).background(colors.surfaceContainerHighest)) {
                if (planned[i] > now[i]) Box(Modifier.fillMaxWidth(planned[i]).fillMaxHeight().background(colors.primary.copy(alpha = 0.35f)))
                if (now[i] > old[i]) Box(Modifier.fillMaxWidth(now[i]).fillMaxHeight().background(colors.tertiary))
                if (old[i] > 0) Box(Modifier.fillMaxWidth(minOf(old[i], now[i])).fillMaxHeight().background(colors.primary))
            }
        }
    }
}

/** What each part of the bar ends at, with the next one in bold. */
@Composable
private fun StepLabels(bar: GoalBar) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) {
    bar.shown.forEachIndexed { i, step ->
        val next = step == bar.next
        Text(
            formatMark(bar.track.kind, step, i == bar.shown.lastIndex), Modifier.weight(1f), textAlign = TextAlign.End, softWrap = false,
            style = type.bodySmall, fontWeight = if (next) FontWeight.Bold else null, color = if (next) colors.onSurface else colors.onSurfaceVariant,
        )
    }
}

private fun bestText(bar: GoalBar) = bar.best?.let { formatBest(bar.track.kind, it) } ?: "None yet"

// --- Goal page ---

@Composable
fun GoalsScreen(state: AppState, navigation: @Composable () -> Unit) {
    val race = state.goals.race
    val planned = state.planned
    val all = bars(state.goals, state.activities, if (state.goals.showPlans) planned else emptyList())
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Goals") },
                actions = { if (race != null) TextButton(state::setGoal) { Text("Edit goal") } },
            )
        },
        bottomBar = navigation,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            val timeline = timeline(state.goals, state.activities, state.plans, state.today)
            if (race == null) NoGoal(state, timeline) else GoalHeader(state, race, all, timeline)
            // Without sessions to come, there is nothing to switch on.
            if (planned.isNotEmpty()) Row(
                Modifier.fillMaxWidth().toggleable(state.goals.showPlans, role = Role.Switch) { state.update(state.goals.copy(showPlans = it)) }.padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Show where my plans lead", Modifier.weight(1f), style = type.bodyLarge)
                Switch(state.goals.showPlans, null)
            }
            val (needed, others) = all.partition { race == null || it.need != null }
            Group.entries.forEach { group ->
                val bars = needed.filter { it.track.kind.group == group }
                if (bars.isNotEmpty()) Heading(group.label)
                bars.forEach { BarRow(state, it) }
            }
            if (others.isNotEmpty()) Heading("Also tracking")
            others.forEach { BarRow(state, it) }
            TextButton({ state.open(Screen.AddAchievement(null)) }, Modifier.padding(top = 12.dp)) { Text("Add an achievement") }
        }
    }
}

/** A bar filled up to today, with a circle for each milestone and the race. The line under it is about the one that was tapped. */
@Composable
private fun TimelineView(state: AppState, timeline: Timeline) {
    var picked by remember(timeline.points.size) { mutableStateOf<Int?>(null) }
    val chosen = picked ?: timeline.next
    BoxWithConstraints(Modifier.fillMaxWidth().height(84.dp)) {
        // Room for half a label at each end.
        val edge = 24.dp
        val length = maxWidth - edge * 2
        val places = timeline.places(52.dp / length)
        val roomy = timeline.points.size * 44 <= length.value
        Box(Modifier.offset(edge, 20.dp).size(length, 8.dp).clip(CircleShape).background(colors.surfaceContainerHighest)) {
            Box(Modifier.fillMaxWidth(timeline.filled(state.today, places)).fillMaxHeight().background(colors.primary))
        }
        timeline.points.forEachIndexed { i, point ->
            val name = point.what?.let(::describe) ?: "Race day"
            Column(
                Modifier.offset(edge + length * places[i] - 24.dp).width(48.dp).clip(RoundedCornerShape(12.dp))
                    .selectable(i == chosen, role = Role.Tab) { picked = i }
                    .clearAndSetSemantics { contentDescription = name + if (point.done) ", done" else ""; selected = i == chosen },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.height(48.dp), Alignment.Center) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(if (point.done) colors.primary else colors.surface).border(3.dp, colors.primary, CircleShape),
                        Alignment.Center,
                    ) {
                        if (point.done) Icon(painterResource(Res.drawable.check), null, Modifier.size(18.dp), tint = colors.onPrimary)
                        else if (point.what == null) Icon(painterResource(Res.drawable.flag), null, Modifier.size(16.dp), tint = colors.primary)
                    }
                }
                if (roomy || i == chosen) {
                    val color = if (i == chosen) colors.onSurface else colors.onSurfaceVariant
                    val weight = if (i == chosen) FontWeight.Bold else null
                    Text(point.what?.let(::shortName) ?: "Race", style = type.labelMedium, softWrap = false, color = color, fontWeight = weight)
                    Text(point.date.short(), style = type.labelSmall, softWrap = false, color = color)
                }
            }
        }
    }
    val point = timeline.points[chosen]
    val track = point.what?.track ?: Track(raceKind(state.goals.race!!.metres))
    val value = point.what?.value ?: state.goals.race!!.seconds
    val days = state.today.daysUntil(point.date)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(onClickLabel = "See every step") { state.open(Screen.Category(track)) }.padding(top = 8.dp, bottom = 14.dp, end = 8.dp)) {
            Text(point.what?.let(::describe) ?: goalTitle(state.goals.race!!), style = type.bodyLarge, fontWeight = FontWeight.Medium)
            val reached = if (point.done) bar(track, state.goals, state.activities).date(value) else null
            Quiet(
                when {
                    reached != null -> "Done on ${reached.long()}"
                    days < 0 -> "Was due ${point.date.long()}, not reached yet"
                    days == 0 -> "Today"
                    days == 1 -> "Tomorrow"
                    else -> "${point.date.dayName()} ${point.date.long()}, " + if (days < 14) "$days days to go" else "${days / 7} weeks to go"
                },
            )
        }
        IconButton({ if (point.what == null) state.setGoal() else state.open(Screen.EditMilestone(point.milestone)) }) {
            AppIcon(Res.drawable.edit, if (point.what == null) "Edit the race" else "Edit this milestone")
        }
        IconButton({ state.open(Screen.EditMilestone(null)) }) { AppIcon(Res.drawable.add, "Add a milestone") }
    }
}

@Composable
private fun NoGoal(state: AppState, timeline: Timeline?) {
    timeline?.let { TimelineView(state, it) }
    Text("Pick a race and a time, and see what it takes to get there.", style = type.bodyLarge, color = colors.onSurfaceVariant)
    Button(state::setGoal, Modifier.padding(top = 12.dp)) { Text("Set a goal") }
    if (state.activities.isEmpty()) Quiet("The bars fill in once you have updated from your watch, under History.", Modifier.padding(top = 12.dp))
}

@Composable
private fun GoalHeader(state: AppState, race: RaceGoal, bars: List<GoalBar>, timeline: Timeline?) {
    Text(goalTitle(race), style = type.headlineLarge)
    val days = state.today.daysUntil(race.date)
    Text(
        race.date.long() + when {
            days < 0 -> ", now past"
            days == 0 -> ", today"
            days < 14 -> if (days == 1) ", tomorrow" else ", $days days to go"
            else -> ", ${days / 7} weeks to go"
        },
        Modifier.padding(top = 4.dp, bottom = 14.dp), style = type.bodyLarge, color = colors.onSurfaceVariant,
    )
    timeline?.let { TimelineView(state, it) }
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(12.dp)) {
        val needs = bars.filter { it.need != null }
        Text("${needs.count { it.inPlace }} of ${needs.size} in place", Modifier.weight(1f), style = type.bodyMedium, fontWeight = FontWeight.Medium)
        val best = marks(Track(raceKind(race.metres)), state.activities).lastOrNull()?.value
        val guess = prediction(race.metres, state.activities)
        when {
            best != null && best < race.seconds -> Text("Done in ${formatClock(best)}", style = type.bodyMedium, fontWeight = FontWeight.Medium)
            guess == null -> {}
            race.metres == MARATHON_METRES -> Quiet("Bests point to ${rounded(guess)} or slower")
            else -> Quiet("Bests point to about ${rounded(guess)}")
        }
    }
    HorizontalDivider()
}

/** To the nearest minute for longer races, as an estimate is no better than that. */
private fun rounded(seconds: Int) = if (seconds < 3600) formatClock(seconds) else formatClock((seconds + 30) / 60 * 60).removeSuffix(":00")

@Composable
private fun BarRow(state: AppState, bar: GoalBar) = Column(
    Modifier.fillMaxWidth().clickable(onClickLabel = "See every step") { state.open(Screen.Category(bar.track)) }.padding(vertical = 10.dp),
    Arrangement.spacedBy(5.dp),
) {
    TitleRow(bar.track.label, bestText(bar))
    StepsBar(bar)
    StepLabels(bar)
    if (bar.track.kind == Kind.Strength) Quiet(strengthThisWeek(bar.track, state.activities, state.today))
    planText(bar)?.let { Quiet(it) }
}

/** Such as "Plans reach 21 km by 14 March", or null if they lead no further than the best so far. */
private fun planText(bar: GoalBar) = bar.plan.lastOrNull()?.let {
    val best = formatBest(bar.track.kind, it.value)
    if (bar.track.kind.timed) "Plan aims for $best on ${it.date.long()}" else "Plans reach $best by ${it.date.long()}"
}

// --- One category ---

@Composable
fun CategoryScreen(state: AppState, track: Track) {
    val bar = bar(track, state.goals, state.activities, if (state.goals.showPlans) state.planned else emptyList())
    val kind = track.kind
    // A run of weeks starts again after a missed one, so what is left counts from now.
    val now = if (kind == Kind.Strength) weeksInARow(track, state.activities, state.today) else bar.best
    val done = bar.steps.filter { bar.done(it) }.takeLast(6)
    val ahead = bar.steps.filterNot { bar.done(it) }.let { all ->
        val need = bar.need?.let(all::indexOf) ?: -1
        // Everything up to the goal, and always anything the user added.
        all.filterIndexed { i, step -> i < 3 || i <= need || (state.goals.added + state.goals.milestones.map { it.what }).any { it.track == track && it.value == step } }
    }
    SubScreen(state, track.label) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text(bestText(bar), style = type.displayLarge, fontWeight = FontWeight.Bold)
            Text(
                bar.marks.lastOrNull()?.let { "Your best, ${it.date.long()}" } ?: "It fills in when you update from your watch.",
                style = type.bodyLarge, color = colors.onSurfaceVariant,
            )
            if (kind == Kind.Strength) Quiet(strengthThisWeek(track, state.activities, state.today), Modifier.padding(top = 4.dp))
            planText(bar)?.let { Quiet(it, Modifier.padding(top = 4.dp)) }
            if (kind == Kind.Strength && now != bar.best) Quiet(if (now == 0) "Not on a run of weeks at the moment" else "${formatBest(kind, now ?: 0)} in a row at the moment", Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(16.dp))
            ahead.asReversed().forEachIndexed { i, step ->
                LadderRow(first = i == 0, last = false, done = false) {
                    Column(Modifier.weight(1f)) {
                        Text(formatStep(kind, step), style = type.titleMedium, fontWeight = if (step == bar.need || step == bar.next) FontWeight.Bold else null)
                        val gap = now?.let { formatGap(kind, it, step) }
                        val planned = bar.plannedDate(step)?.let { "planned for ${it.short()}" }
                        val by = state.goals.milestones.firstOrNull { it.what == Achievement(track, step) }?.let { "aim for ${it.date.short()}" }
                        listOfNotNull(gap, by ?: planned).takeIf { it.isNotEmpty() }?.let { Quiet(it.joinToString(" · ").replaceFirstChar { c -> c.uppercase() }) }
                    }
                    val note = listOfNotNull("Next".takeIf { step == bar.next }, "Goal".takeIf { step == bar.need }).joinToString(" · ")
                    if (note.isNotEmpty()) Text(note, style = type.labelLarge, color = colors.primary)
                    if (step == bar.need) Spacer(Modifier.width(12.dp))
                    else IconButton({ state.update(state.goals.removing(Achievement(track, step))) }) { AppIcon(Res.drawable.delete, "Remove ${formatStep(kind, step)}") }
                }
            }
            Row(Modifier.height(36.dp), verticalAlignment = Alignment.CenterVertically) {
                Line(top = colors.surfaceContainerHighest, bottom = if (done.isEmpty()) Color.Transparent else colors.primary) {
                    Box(Modifier.size(18.dp, 4.dp).clip(CircleShape).background(colors.onSurface))
                }
                Text("You are here", Modifier.padding(start = 16.dp), style = type.labelLarge, color = colors.primary)
            }
            done.asReversed().forEachIndexed { i, step ->
                LadderRow(first = false, last = i == done.lastIndex, done = true) {
                    Column(Modifier.weight(1f)) {
                        Text(formatStep(kind, step), style = type.titleMedium)
                        bar.date(step)?.let { Quiet(it.long()) }
                    }
                    if (step == bar.need) Text("Goal", Modifier.padding(end = 12.dp), style = type.labelLarge, color = colors.primary)
                }
            }
            TextButton({ state.open(Screen.AddAchievement(track)) }, Modifier.padding(top = 8.dp)) { Text("Add a step") }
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
private fun LadderRow(first: Boolean, last: Boolean, done: Boolean, content: @Composable RowScope.() -> Unit) {
    val line = if (done) colors.primary else colors.surfaceContainerHighest
    Row(Modifier.fillMaxWidth().height(68.dp), verticalAlignment = Alignment.CenterVertically) {
        Line(if (first) Color.Transparent else line, if (last) Color.Transparent else line) {
            Box(Modifier.size(24.dp).clip(CircleShape).background(if (done) colors.primary else colors.surface).border(3.dp, colors.primary, CircleShape))
        }
        Spacer(Modifier.width(16.dp))
        content()
    }
}

// --- Adding an achievement ---

private class Choice(val label: String, val example: String, val icon: DrawableResource, val kinds: List<Kind>)

private val choices = listOf(
    Choice("One long run", "Such as 15 km in one go", Res.drawable.directions_run, listOf(Kind.LongestRun)),
    Choice("A fast time", "Such as 5 km in under 25 minutes", Res.drawable.flag, Kind.entries.filter { it.timed }),
    Choice("Running in a week", "Such as 30 km in a week", Res.drawable.bar_chart, listOf(Kind.WeekDistance)),
    Choice("Hours in a week", "Such as 5 hours, any sport", Res.drawable.calendar_month, listOf(Kind.WeekHours)),
    Choice("Regular strength", "Such as twice a week for 4 weeks", Res.drawable.fitness_center, listOf(Kind.Strength)),
)

@Composable
fun AddAchievementScreen(state: AppState, from: Track?) {
    fun start(track: Track): Int {
        val bar = bar(track, state.goals, state.activities)
        val step = valueStep(track.kind)
        val next = bar.next ?: bar.steps.last()
        // Just past the next one, as that is already on the list.
        return (if (track.kind.timed) next - step else next + step).coerceIn(valueRange(track.kind))
    }
    var track by remember { mutableStateOf(from ?: Track(Kind.LongestRun)) }
    var value by remember { mutableStateOf(start(track)) }
    fun choose(new: Track) { track = new; value = start(new) }
    val kind = track.kind
    val bar = bar(track, state.goals, state.activities)
    val problem = when {
        bar.done(value) -> "You have already done this."
        value in bar.steps -> "This is already on your list."
        else -> null
    }
    SubScreen(
        state, "Add an achievement",
        bottomBar = {
            BottomButton("Add ${formatStep(kind, value).replaceFirstChar { it.lowercase() }}${if (kind.timed) " for ${raceName(kind)}" else ""}", problem == null) {
                state.update(state.goals.adding(Achievement(track, value)))
                state.back()
            }
        },
    ) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Choices(kind, ::choose)
            Spacer(Modifier.height(16.dp))
            Amount(track, value, ::choose) { value = it }
            Quiet(problem ?: bar.best?.let { "Your best so far: ${formatBest(kind, it)}" } ?: "Nothing recorded yet", Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
private fun Choices(kind: Kind, choose: (Track) -> Unit) = choices.forEach { choice ->
    val on = kind in choice.kinds
    Row(
        Modifier.fillMaxWidth().selectable(on, role = Role.RadioButton) {
            if (!on) choose(if (choice.kinds.first() == Kind.Strength) usualStrength else Track(if (choice.kinds.size > 1) Kind.Fastest5K else choice.kinds.first()))
        }.padding(vertical = 12.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        AppIcon(choice.icon)
        Column(Modifier.weight(1f)) {
            Text(choice.label, style = type.titleMedium)
            Quiet(choice.example)
        }
        RadioButton(on, null)
    }
    HorizontalDivider()
}

@Composable
private fun Amount(track: Track, value: Int, choose: (Track) -> Unit, change: (Int) -> Unit) {
    val kind = track.kind
    if (kind.timed) {
        val all = Kind.entries.filter { it.timed }
        val i = all.indexOf(kind)
        Stepper("Distance", raceName(kind), i > 0, i < all.lastIndex) { choose(Track(all[i + it])) }
    }
    if (kind == Kind.Strength) Stepper("Sessions a week", "${track.perWeek}", track.perWeek > 1, track.perWeek < 6) { choose(Track(kind, track.perWeek + it)) }
    ValueStepper(if (kind.timed) "Under" else if (kind == Kind.Strength) "Weeks in a row" else kind.label, kind, value, change)
}

// --- Adding or editing a milestone ---

@Composable
fun MilestoneScreen(state: AppState, old: Milestone?) {
    fun start(track: Track) = bar(track, state.goals, state.activities).let { it.next ?: it.steps.last() }
    var track by remember { mutableStateOf(old?.what?.track ?: Track(Kind.LongestRun)) }
    var value by remember { mutableStateOf(old?.what?.value ?: start(track)) }
    // A Sunday about four weeks away, but not after the race.
    var date by remember {
        mutableStateOf(old?.date ?: state.today.monday().plus(4 * 7 + 6, DateTimeUnit.DAY).let { d -> state.goals.race?.date?.takeIf { it in state.today..d } ?: d })
    }
    var pickDate by remember { mutableStateOf(false) }
    fun choose(new: Track) { track = new; value = start(new) }
    fun save(new: Milestone?) {
        state.update(state.goals.replacing(old, new))
        state.back()
    }
    val new = Milestone(Achievement(track, value), date)
    val bar = bar(track, state.goals, state.activities)
    val problem = when {
        new.what != old?.what && bar.done(value) -> "You have already done this."
        state.goals.milestones.any { it != old && it.what == new.what } -> "This is already a milestone."
        else -> null
    }
    SubScreen(
        state, if (old == null) "Add a milestone" else "Edit milestone",
        bottomBar = { BottomButton(if (old == null) "Add milestone" else "Save milestone", problem == null && new != old) { save(new) } },
        actions = { if (old != null) IconButton({ save(null) }) { AppIcon(Res.drawable.delete, "Remove milestone") } },
    ) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            if (old == null) Choices(track.kind, ::choose)
            Spacer(Modifier.height(16.dp))
            Amount(track, value, ::choose) { value = it }
            Spacer(Modifier.height(8.dp))
            Field("Date", "${date.dayName()} ${date.short()} ${date.year}") { pickDate = true }
            Quiet(problem ?: bar.best?.let { "Your best so far: ${formatBest(track.kind, it)}" } ?: "Nothing recorded yet", Modifier.padding(top = 12.dp))
            Quiet("This does not change the sessions in your plan.", Modifier.padding(top = 4.dp))
        }
    }
    if (pickDate) PickDate(date, state.today, { pickDate = false }) { date = it; pickDate = false }
}

private fun raceName(kind: Kind) = when (kind) {
    Kind.Fastest1K -> "1 km"
    Kind.FastestHalf -> "a half"
    Kind.FastestMarathon -> "a marathon"
    else -> "${kind.metres / 1000}K"
}

@Composable
private fun ValueStepper(label: String, kind: Kind, value: Int, onChange: (Int) -> Unit) {
    val range = valueRange(kind)
    val text = when { kind.timed -> formatClock(value); kind == Kind.Strength -> "$value"; else -> formatBest(kind, value) }
    Stepper(label, text, value > range.first, value < range.last) { onChange((value + it * valueStep(kind)).coerceIn(range)) }
}

@Composable
private fun Stepper(label: String, value: String, less: Boolean, more: Boolean, move: (Int) -> Unit) =
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = type.bodyLarge)
        OutlinedIconButton({ move(-1) }, enabled = less) { AppIcon(Res.drawable.remove, "Less: $label") }
        Text(value, Modifier.width(112.dp), textAlign = TextAlign.Center, style = type.titleLarge)
        OutlinedIconButton({ move(1) }, enabled = more) { AppIcon(Res.drawable.add, "More: $label") }
    }

@Composable
private fun BottomButton(text: String, enabled: Boolean = true, onClick: () -> Unit) = Surface {
    Button(onClick, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).height(56.dp), enabled = enabled) { Text(text, style = type.titleMedium) }
}

// --- Setting a goal ---

@Composable
fun SetGoalScreen(state: AppState) {
    val d = state.goalDraft ?: return
    fun set(new: GoalDraft) { state.goalDraft = new }
    var pickRace by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    var addNeed by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf<Achievement?>(null) }
    var removing by remember { mutableStateOf(false) }
    SubScreen(
        state, if (d.editing) "Edit goal" else "Set a goal",
        bottomBar = { BottomButton(if (d.editing) "Save goal" else "Set goal", d.goal.needs.isNotEmpty(), state::saveGoal) },
        actions = { if (d.editing) IconButton({ removing = true }) { AppIcon(Res.drawable.delete, "Remove goal") } },
    ) { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) {
                    Field("Race", raceTitle(d.metres)) { pickRace = true }
                    DropdownMenu(pickRace, { pickRace = false }) {
                        races.forEach { metres ->
                            DropdownMenuItem({ Text(raceTitle(metres)) }, {
                                pickRace = false
                                // What was changed for one race means little for another.
                                if (metres != d.metres) set(GoalDraft(metres, startingTarget(metres, state.activities), d.date, d.editing))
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
            Text("What it needs", Modifier.padding(bottom = 4.dp), style = type.titleSmall, color = colors.primary)
            d.lines.forEach { need ->
                val on = need.track !in d.off
                val best = remember(need.track, state.activities.size) { marks(need.track, state.activities).lastOrNull()?.value }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).toggleable(on, role = Role.Checkbox) { set(d.copy(off = if (it) d.off - need.track else d.off + need.track)) }.padding(vertical = 10.dp),
                        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
                    ) {
                        Checkbox(on, null)
                        Column {
                            Text(need.track.label, style = type.bodyLarge)
                            Quiet(best?.let { "${formatBest(need.track.kind, it)} now" } ?: "Nothing recorded yet")
                        }
                    }
                    TextButton({ changing = need }, enabled = on) { Text(formatStep(need.track.kind, need.value), style = type.titleMedium, fontWeight = FontWeight.Bold) }
                }
                HorizontalDivider()
            }
            val others = (Kind.entries.filter { it != Kind.Strength && it.metres < d.metres }.map { Track(it) } + usualStrength).filter { t -> d.lines.none { it.track == t } }
            if (others.isNotEmpty()) Box {
                TextButton({ addNeed = true }) { Text("Add another") }
                DropdownMenu(addNeed, { addNeed = false }) {
                    others.forEach { track ->
                        DropdownMenuItem({ Text(track.label) }, {
                            addNeed = false
                            val bar = bar(track, state.goals, state.activities)
                            set(d.copy(changed = d.changed + (track to (bar.next ?: bar.steps.last())), off = d.off - track))
                        })
                    }
                }
            }
            Quiet("Race times are the least you're likely to need, estimated from your target. Distances are rules of thumb. Tap any number to change it.", Modifier.padding(top = 8.dp))
        }
    }
    changing?.let { need ->
        var value by remember(need) { mutableStateOf(need.value) }
        AlertDialog(
            { changing = null },
            title = { Text(need.track.label) },
            text = { ValueStepper(if (need.track.kind.timed) "Under" else "At least", need.track.kind, value) { value = it } },
            confirmButton = { TextButton({ set(d.copy(changed = d.changed + (need.track to value))); changing = null }) { Text("Change") } },
            dismissButton = { TextButton({ changing = null }) { Text("Cancel") } },
        )
    }
    if (pickDate) PickDate(d.date, state.today, { pickDate = false }) { set(d.copy(date = it)); pickDate = false }
    if (removing) AlertDialog(
        { removing = false },
        title = { Text("Remove this goal?") },
        text = { Text("Your bests and achievements stay.") },
        confirmButton = { TextButton({ removing = false; state.update(state.goals.copy(race = null)); state.back() }) { Text("Remove") } },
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
                Button({ state.back(); state.tab = Tab.Goals }, Modifier.fillMaxWidth().height(56.dp)) { Text(if (state.goals.race != null) "See the goal" else "See your bars", style = type.titleMedium) }
                TextButton(state::back, Modifier.fillMaxWidth()) { Text("Done") }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp)) {
            (state.task as? TaskState.Done)?.let { Text(it.message, style = type.bodyLarge, color = colors.onSurfaceVariant) }
            Text(if (moved.size == 1) "1 bar moved" else "${moved.size} bars moved", Modifier.padding(top = 4.dp, bottom = 16.dp), style = type.headlineLarge)
            moved.forEach { m ->
                val kind = m.bar.track.kind
                Column(Modifier.padding(vertical = 12.dp), Arrangement.spacedBy(6.dp)) {
                    TitleRow(m.bar.track.label, bestText(m.bar))
                    StepsBar(m.bar, 12.dp, m.before)
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Text(formatGain(kind, m.before, m.bar.best!!), style = type.bodyMedium, fontWeight = FontWeight.Medium, color = colors.tertiary)
                        val need = m.bar.need
                        Quiet(
                            when {
                                m.bar.inPlace -> "In place for your goal"
                                need != null -> "Goal: ${formatStep(kind, need).replaceFirstChar { it.lowercase() }}"
                                else -> m.bar.next?.let { "Next: ${formatStep(kind, it).replaceFirstChar { c -> c.lowercase() }}" } ?: ""
                            },
                        )
                    }
                }
            }
            val reached = moved.filter { it.reached != null }
            if (reached.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(top = 12.dp))
                Heading(if (reached.size == 1) "New achievement" else "New achievements")
                reached.forEach { m ->
                    Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
                        TitleRow(m.bar.track.label, formatStep(m.bar.track.kind, m.reached!!))
                        Box(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(3.dp)).background(colors.primary))
                    }
                }
            }
        }
    }
}
