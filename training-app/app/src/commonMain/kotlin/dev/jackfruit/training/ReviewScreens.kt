package dev.jackfruit.training

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate

private val colors @Composable get() = MaterialTheme.colorScheme
private val type @Composable get() = MaterialTheme.typography

@Composable
private fun Quiet(text: String) = Text(text, style = type.bodyMedium, color = colors.onSurfaceVariant)

@Composable
private fun CopyButton(label: String, modifier: Modifier = Modifier, text: () -> String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    Button({ clipboard.setText(AnnotatedString(text())); copied = true }, modifier) { Text(if (copied) "Copied" else label) }
}

@Composable
fun ReviewScreen(state: AppState) {
    val clipboard = LocalClipboardManager.current
    var undoing by remember { mutableStateOf(false) }
    SubScreen(state, "Review my plan") { modifier ->
        Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(28.dp)) {
            Text("An AI chat, such as Claude or ChatGPT, can look at your training, ask you some questions and update your plan.", style = type.bodyLarge)
            Section("1. Copy the prompt") {
                val done = state.activities.count { it.start.date >= reviewStart(state.today) }
                Quiet("It holds your last $REVIEW_WEEKS weeks ($done ${if (done == 1) "activity" else "activities"}), your goal, plan, equipment and body weight, if entered.")
                val latest = state.activities.maxOfOrNull { it.start.date }
                Quiet(if (latest == null) "There is no history yet. Update from your watch first, under History." else "Your latest activity here is from ${latest.dayName()} ${latest.short()}. If you have trained since, update from your watch first.")
                Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                    CopyButton("Copy prompt") { state.reviewPrompt() }
                    TextButton({ state.open(Screen.ReadPrompt) }) { Text("Read it") }
                }
            }
            Section("2. Talk it through") {
                Quiet("Paste the prompt into a new chat and answer its questions. When you are happy with the plan, tell it so. Then copy its final reply.")
            }
            Section("3. Paste the new plan") {
                Quiet("You will see what changes before anything is replaced.")
                OutlinedButton({ state.paste(clipboard.getText()?.text.orEmpty()) }, Modifier.padding(top = 8.dp)) { Text("Paste the reply") }
            }
            state.pasteProblem?.let { problem ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                        Text(problem.text, style = type.bodyLarge)
                        problem.message?.let { message ->
                            Quiet(message)
                            CopyButton("Copy message") { message }
                        }
                    }
                }
            }
            state.undo?.let { undo ->
                Section("Changed your mind?") {
                    Quiet("Your plan was last updated here on ${undo.date.short()}.")
                    OutlinedButton({ undoing = true }, Modifier.padding(top = 8.dp)) { Text("Undo the update") }
                }
            }
        }
    }
    if (undoing) AlertDialog(
        { undoing = false },
        title = { Text("Undo the update?") },
        text = { Text("Your plans and goal go back to how they were just before it. Changes you have made to them since then are lost. Your history stays.") },
        confirmButton = { TextButton({ undoing = false; state.undoReview() }) { Text("Undo") } },
        dismissButton = { TextButton({ undoing = false }) { Text("Cancel") } },
    )
}

@Composable
fun ReadPromptScreen(state: AppState) {
    // By line, as one long text would be slow to scroll.
    val prompt = remember { state.reviewPrompt() }
    val lines = remember { prompt.lines() }
    SubScreen(state, "The prompt", bottomBar = { BottomButton { CopyButton("Copy prompt", Modifier.fillMaxWidth()) { prompt } } }) { modifier ->
        LazyColumn(modifier, contentPadding = PaddingValues(16.dp)) {
            items(lines) { Text(it, style = type.bodyMedium) }
        }
    }
}

@Composable
private fun BottomButton(content: @Composable () -> Unit) =
    Surface(tonalElevation = 3.dp) { Column(Modifier.navigationBarsPadding().padding(16.dp)) { content() } }

@Composable
fun NewPlanScreen(state: AppState, new: NewPlan) {
    val pace = remember { easyPace(state.activities, state.today) }
    val gone = remember { replaced(state.plans, new) }
    val plan = remember { new.toPlan(0, 0, pace) }
    val weeks = remember { weeklyMinutes(state.plans, plan, withReview(state.plans, new, 0, 0, pace)) }
    val avoid = remember { toAvoid(new, state.profile) }
    val goals = remember { state.goals.with(new) }
    val changesGoals = remember { goals != state.goals }
    var useGoals by rememberSaveable { mutableStateOf(true) }
    var open by remember { mutableStateOf<Int?>(null) }
    SubScreen(
        state, "The new plan",
        bottomBar = {
            BottomButton {
                Button({ state.use(new, changesGoals && useGoals) }, Modifier.fillMaxWidth()) { Text(if (changesGoals && useGoals) "Use this plan and goals" else "Use this plan") }
            }
        },
    ) { modifier ->
        LazyColumn(modifier, contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
                    Text(new.name, style = type.headlineSmall)
                    new.summary?.let { Text(it, style = type.bodyLarge) }
                    Quiet(
                        "From ${new.start.dayName()} ${new.start.short()}, ${sessions(new.sessions.size)} " +
                            if (gone.isEmpty()) "will be added. Nothing is replaced." else "will replace the ${gone.size} you have planned. Earlier ones stay.",
                    )
                    Quiet("Your watch keeps the old sessions until you next send.")
                    if (new.late > 0) Quiet("${sessions(new.late)} dated before today ${if (new.late == 1) "is" else "are"} left out.")
                    if (avoid.isNotEmpty()) Text(
                        "This uses movements you want to avoid: ${avoid.joinToString { it.label.substringBefore(',') }}.",
                        style = type.bodyLarge, color = colors.error,
                    )
                }
            }
            if (changesGoals) item {
                val race = goals.race
                val old = state.goals.race
                OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Row(Modifier.toggleable(useGoals, role = Role.Switch) { useGoals = it }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 12.dp), Arrangement.spacedBy(4.dp)) {
                            Text("Update my goals too", style = type.titleMedium)
                            if (race != null && state.goals.changesTo(new.goal)) {
                                Text(title(race.metres, race.seconds, race.date), style = type.bodyLarge)
                                Quiet(old?.let { "Now: ${title(it.metres, it.seconds, it.date)}" } ?: "You have no goal set now.")
                            }
                            if (goals.milestones != state.goals.milestones) {
                                Quiet("Milestones on the way")
                                goals.milestones.filter { it.date >= new.start }.forEach { Text("${describe(it.what)}, ${it.date.short()}", style = type.bodyLarge) }
                            }
                            if (race != null && race.needs != old?.needs) {
                                Quiet("What the goal needs")
                                race.needs.forEach { Text(describe(it), style = type.bodyLarge) }
                            }
                        }
                        Switch(useGoals, null)
                    }
                }
            }
            weeks.forEachIndexed { week, (monday, before, after) ->
                item {
                    Row(Modifier.fillMaxWidth().padding(16.dp, 20.dp, 16.dp, 4.dp), Arrangement.SpaceBetween) {
                        Text("Week of ${monday.short()}", style = type.titleSmall, color = colors.primary)
                        Text(formatHours(after) + if (gone.isEmpty()) "" else ", now ${formatHours(before)}", style = type.titleSmall, color = colors.onSurfaceVariant)
                    }
                }
                items(plan.workouts.filter { it.week == week }) { w ->
                    ListItem(
                        headlineContent = { Text(w.name) },
                        supportingContent = {
                            Column {
                                Text(summary(w))
                                if (open == w.id) Text(listOfNotNull(outline(w.items, w.sport), w.note).joinToString("\n"), Modifier.padding(top = 8.dp))
                            }
                        },
                        leadingContent = { AppIcon(icon(w.sport), w.sport.label) },
                        trailingContent = { Text(plan.date(w).let { "${it.dayName()} ${it.day}" }) },
                        modifier = Modifier.clickable(onClickLabel = "Show the steps") { open = if (open == w.id) null else w.id },
                    )
                }
            }
        }
    }
}

private fun sessions(n: Int) = if (n == 1) "1 session" else "$n sessions"
private fun title(metres: Int, seconds: Int, date: LocalDate) = "${goalTitle(RaceGoal(metres, seconds, date, emptyList()))}, ${date.short()} ${date.year}"
