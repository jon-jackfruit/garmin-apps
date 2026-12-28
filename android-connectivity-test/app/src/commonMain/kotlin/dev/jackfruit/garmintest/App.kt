package dev.jackfruit.garmintest

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

typealias Log = (String) -> Unit

class TestAction(val label: String, val run: suspend (Log) -> Unit)

class KeyField(val label: String, val load: () -> String, val save: (String) -> Unit)

class TestOption(
    val title: String,
    val about: String,
    val actions: List<TestAction>,
    val key: KeyField? = null,
    val status: Flow<String>? = null,
)

/** What the phone provides for the log: storage that survives a restart, details for the report, and ways to send it. */
class Feedback(
    val loadLog: () -> List<String>,
    val saveLog: (List<String>) -> Unit,
    val timestamp: () -> String,
    val report: (lines: List<String>, notes: String) -> String,
    val copy: (String) -> Unit,
    val share: (String) -> Unit,
)

@Composable
fun App(options: List<TestOption>, feedback: Feedback) {
    MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        Surface(Modifier.fillMaxSize()) {
            val scope = rememberCoroutineScope()
            val lines = remember { mutableStateListOf<String>().apply { addAll(feedback.loadLog()) } }
            var notes by remember { mutableStateOf("") }
            val add: Log = { lines.add("${feedback.timestamp()} $it"); feedback.saveLog(lines.toList()) }
            var running by remember { mutableStateOf<String?>(null) }

            Column(Modifier.safeDrawingPadding().fillMaxSize()) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Garmin connection tests", style = MaterialTheme.typography.headlineSmall)
                    options.forEach { option ->
                        OptionCard(option, enabled = running == null) { action ->
                            running = action.label
                            add("▶ ${option.title}: ${action.label}")
                            scope.launch {
                                try {
                                    action.run(add)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Throwable) {
                                    add("✗ ${e.message ?: "Failed"}")
                                    add(e.stackTraceToString().lines().take(12).joinToString("\n"))
                                } finally {
                                    running = null
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        notes,
                        { notes = it },
                        Modifier.fillMaxWidth(),
                        label = { Text("Notes: what did you see on the watch?") },
                        minLines = 2,
                    )
                }
                HorizontalDivider()
                LogPanel(
                    lines, running,
                    canReport = lines.isNotEmpty() || notes.isNotBlank(),
                    clear = { lines.clear(); feedback.saveLog(emptyList()) },
                    copy = { feedback.copy(feedback.report(lines.toList(), notes)) },
                    share = { feedback.share(feedback.report(lines.toList(), notes)) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionCard(option: TestOption, enabled: Boolean, onRun: (TestAction) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(option.title, style = MaterialTheme.typography.titleMedium)
            Text(option.about, style = MaterialTheme.typography.bodyMedium)
            option.status?.let {
                val status by it.collectAsState("")
                Text(status, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            option.key?.let { field ->
                var value by remember { mutableStateOf(field.load()) }
                OutlinedTextField(
                    value,
                    { value = it.trim(); field.save(value) },
                    Modifier.fillMaxWidth(),
                    label = { Text(field.label) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                option.actions.forEach { action ->
                    Button({ onRun(action) }, enabled = enabled) { Text(action.label) }
                }
            }
        }
    }
}

@Composable
private fun LogPanel(
    lines: List<String>, running: String?, canReport: Boolean,
    clear: () -> Unit, copy: () -> Unit, share: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().height(260.dp).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                running?.let { "Running: $it" } ?: "Log",
                Modifier.padding(top = 12.dp).weight(1f),
                style = MaterialTheme.typography.titleSmall,
            )
            TextButton(clear, enabled = lines.isNotEmpty() && running == null) { Text("Clear") }
            TextButton(share, enabled = canReport) { Text("Share") }
            Button(copy, enabled = canReport) { Text("Copy report") }
        }
        val scroll = rememberScrollState()
        LaunchedEffect(lines.size) { withFrameNanos { }; scroll.scrollTo(scroll.maxValue) }
        SelectionContainer(Modifier.fillMaxSize().verticalScroll(scroll)) {
            Text(
                lines.joinToString("\n").ifEmpty { "Tap a test above. Results appear here." },
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}
