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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.jackfruit.training.res.*
import dev.jackfruit.training.res.Res
import kotlin.math.roundToInt

private fun sportIcon(code: String) = when {
    "RUN" in code -> Res.drawable.directions_run
    "CYCL" in code -> Res.drawable.directions_bike
    "TRAIN" in code -> Res.drawable.fitness_center
    else -> Res.drawable.history
}

private fun time(a: Activity) = "${a.start.hour.toString().padStart(2, '0')}:${a.start.minute.toString().padStart(2, '0')}"

@Composable
fun HistoryScreen(state: AppState, navigation: @Composable () -> Unit, update: () -> Unit) {
    var open by remember { mutableStateOf<Activity?>(null) }
    val empty = state.activities.isEmpty()
    Scaffold(
        topBar = { TopAppBar({ Text("History") }) },
        bottomBar = navigation,
        floatingActionButton = {
            if (!empty) ExtendedFloatingActionButton({ Text("Update from watch") }, { AppIcon(Res.drawable.watch, "Update from watch") }, update)
        },
    ) { padding ->
        if (empty) {
            EmptyState(
                Res.drawable.history, "No activities yet", "Plug in your watch to bring in what you have done.",
                "Update from watch", Modifier.padding(padding), update,
            )
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
                state.activities.groupBy { it.start.date.monthTitle() }.forEach { (month, activities) ->
                    item(month) {
                        val minutes = (activities.sumOf { it.seconds ?: 0.0 } / 60).roundToInt()
                        Row(Modifier.fillMaxWidth().padding(16.dp, 16.dp, 16.dp, 4.dp), Arrangement.SpaceBetween) {
                            Text(month, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            Text(formatHours(minutes), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(activities, key = { it.id }) { a ->
                        ListItem(
                            headlineContent = { Text(a.workout ?: sportName(a.sport)) },
                            supportingContent = { Text(summary(a)) },
                            leadingContent = { AppIcon(sportIcon(a.sport), sportName(a.sport)) },
                            trailingContent = { Text("${a.start.date.dayName()} ${a.start.date.day}") },
                            modifier = Modifier.clickable { open = a },
                        )
                    }
                }
            }
        }
    }
    open?.let { ModalBottomSheet({ open = null }) { ActivityDetails(it) } }
}

@Composable
private fun ActivityDetails(a: Activity) {
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), Arrangement.spacedBy(12.dp)) {
        Text(a.workout ?: sportName(a.sport), style = MaterialTheme.typography.headlineSmall)
        Text(
            "${a.start.date.dayName()} ${a.start.date.short()} at ${time(a)}",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val distance = a.metres?.takeIf { it > 0 }
        val seconds = a.seconds?.takeIf { it > 0 }
        listOfNotNull(
            "Sport" to sportName(a.sport),
            distance?.let { "Distance" to "${(it / 10).roundToInt() / 100.0} km" },
            seconds?.let { "Time" to formatClock(it.roundToInt()) },
            if (distance == null || seconds == null) null
            else if ("RUN" in a.sport) "Pace" to "${formatClock((seconds / distance * 1000).roundToInt())} /km"
            else "Speed" to "${(distance / seconds * 36).roundToInt() / 10.0} km/h",
            a.averageHeartRate?.takeIf { it > 0 }?.let { "Average heart rate" to "$it bpm" },
            a.maxHeartRate?.takeIf { it > 0 }?.let { "Highest heart rate" to "$it bpm" },
            a.ascent?.takeIf { it > 0 }?.let { "Climb" to "$it m" },
            a.calories?.takeIf { it > 0 }?.let { "Calories" to "$it" },
            a.sets.takeIf { it > 0 }?.let { "Sets" to "$it" },
        ).forEach { (label, value) ->
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
