@file:OptIn(ExperimentalMaterial3Api::class)

package dev.jackfruit.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.jackfruit.training.res.*
import dev.jackfruit.training.res.Res

/** Sends workouts or fetches activities, and says what to do with the watch at each point. */
@Composable
fun WatchSheet(state: AppState, action: WatchTask, copyReport: () -> Unit, close: () -> Unit) {
    var weeks by remember { mutableStateOf(1) }
    val status by state.watchStatus.collectAsState(WatchStatus.NotConnected)
    val task = state.task
    val sending = action == WatchTask.Send
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp), Arrangement.spacedBy(16.dp)) {
            Text(if (sending) "Send to watch" else "Update from watch", style = MaterialTheme.typography.headlineSmall)
            when (task) {
                is TaskState.Running -> {
                    Text(task.message, style = MaterialTheme.typography.bodyLarge)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                is TaskState.Done -> {
                    Text(task.message, style = MaterialTheme.typography.bodyLarge)
                    Button(close, Modifier.fillMaxWidth()) { Text("Done") }
                }
                else -> {
                    if (task is TaskState.Failed) {
                        Text(task.message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(Res.drawable.watch)
                        Text(
                            when (status) {
                                WatchStatus.NotConnected -> "Plug in your watch through the USB hub."
                                WatchStatus.WrongMode -> "If your watch asks to use MTP, say yes."
                                WatchStatus.NeedsAccess -> "Tap OK when Android asks for access."
                                WatchStatus.Ready -> "Your watch is ready."
                            },
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    val count = if (sending) state.upcoming(weeks).size else 0
                    if (sending) {
                        Segments(listOf(1, 2), weeks, { if (it == 1) "Next 7 days" else "Next 14 days" }) { weeks = it }
                        Text(
                            if (count == 0) "You have no workouts in this time."
                            else "${if (count == 1) "1 workout" else "$count workouts"} will replace the training calendar on your watch.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(
                        { if (sending) state.send(weeks) else state.fetch() },
                        Modifier.fillMaxWidth(), enabled = !sending || count > 0,
                    ) { Text(if (task is TaskState.Failed) "Try again" else if (sending) "Send" else "Update") }
                    if (task is TaskState.Failed) TextButton(copyReport, Modifier.fillMaxWidth()) { Text("Copy report") }
                }
            }
        }
    }
}
