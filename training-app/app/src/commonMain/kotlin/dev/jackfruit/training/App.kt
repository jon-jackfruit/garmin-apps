@file:OptIn(ExperimentalMaterial3Api::class)

package dev.jackfruit.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jackfruit.training.res.*
import dev.jackfruit.training.res.Res
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

@Composable
fun App(state: AppState, colors: ColorScheme, copyReport: () -> Unit) {
    MaterialTheme(colors) {
        when (val screen = state.screen) {
            Screen.Home -> Home(state, copyReport)
            Screen.ChoosePlan -> ChoosePlanScreen(state)
            is Screen.Customise -> key(screen) { CustomiseScreen(state, screen.spec) }
            is Screen.Detail -> WorkoutScreen(state, screen.item)
            Screen.Plans -> PlansScreen(state)
            is Screen.AddSession -> AddSessionScreen(state, screen.date)
            Screen.EditSession -> EditSessionScreen(state)
            Screen.EditProfile -> ProfileScreen(state)
            is Screen.BuildSession -> BuildSessionScreen(state, screen.date)
            Screen.Exercises -> ExercisesScreen(state)
            is Screen.HowTo -> HowToScreen(state, screen.exercise)
            is Screen.Category -> CategoryScreen(state, screen.track)
            is Screen.AddAchievement -> AddAchievementScreen(state, screen.track)
            is Screen.EditMilestone -> MilestoneScreen(state, screen.milestone)
            Screen.SetGoal -> SetGoalScreen(state)
            Screen.WhatMoved -> WhatMovedScreen(state)
            Screen.Review -> ReviewScreen(state)
            Screen.ReadPrompt -> ReadPromptScreen(state)
            is Screen.Preview -> NewPlanScreen(state, screen.plan)
        }
    }
}

@Composable
private fun Home(state: AppState, copyReport: () -> Unit) {
    var sheet by remember { mutableStateOf<WatchTask?>(null) }
    val open = { task: WatchTask -> state.clearTask(); sheet = task }
    val navigation = @Composable {
        NavigationBar {
            NavigationBarItem(
                state.tab == Tab.Calendar, { state.tab = Tab.Calendar },
                { AppIcon(Res.drawable.calendar_month) }, label = { Text("Calendar") },
            )
            NavigationBarItem(
                state.tab == Tab.Goals, { state.tab = Tab.Goals },
                { AppIcon(Res.drawable.flag) }, label = { Text("Goals") },
            )
            NavigationBarItem(
                state.tab == Tab.Progress, { state.tab = Tab.Progress },
                { AppIcon(Res.drawable.bar_chart) }, label = { Text("Progress") },
            )
            NavigationBarItem(
                state.tab == Tab.History, { state.tab = Tab.History },
                { AppIcon(Res.drawable.history) }, label = { Text("History") },
            )
        }
    }
    when (state.tab) {
        Tab.Calendar -> CalendarScreen(state, navigation, copyReport) { open(WatchTask.Send) }
        Tab.Goals -> GoalsScreen(state, navigation)
        Tab.Progress -> ProgressScreen(state, navigation)
        Tab.History -> HistoryScreen(state, navigation) { open(WatchTask.Fetch) }
    }
    sheet?.let { WatchSheet(state, it, copyReport) { sheet = null } }
}

@Composable
fun AppIcon(resource: DrawableResource, description: String? = null, modifier: Modifier = Modifier) =
    Icon(painterResource(resource), description, modifier)

fun icon(sport: Sport) = when (sport) {
    Sport.Run -> Res.drawable.directions_run
    Sport.Ride -> Res.drawable.directions_bike
    Sport.Strength -> Res.drawable.fitness_center
}

/** A screen with a back arrow. */
@Composable
fun SubScreen(
    state: AppState,
    title: String,
    bottomBar: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (Modifier) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(state::back) { AppIcon(Res.drawable.arrow_back, "Back") } },
                actions = actions,
            )
        },
        bottomBar = bottomBar,
    ) { content(Modifier.fillMaxSize().padding(it)) }
}

@Composable
fun EmptyState(icon: DrawableResource, title: String, text: String, button: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(icon), null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(
            text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick, Modifier.padding(top = 12.dp)) { Text(button) }
    }
}
