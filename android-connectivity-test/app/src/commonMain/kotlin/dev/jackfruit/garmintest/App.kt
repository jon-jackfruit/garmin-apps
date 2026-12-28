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
import kotlinx.coroutines.launch

typealias Log = (String) -> Unit

class TestAction(val label: String, val run: suspend (Log) -> Unit)

class KeyField(val label: String, val load: () -> String, val save: (String) -> Unit)

class TestOption(
    val title: String,
    val about: String,
    val actions: List<TestAction>,
    val key: KeyField? = null,
)

@Composable
fun App(options: List<TestOption>, shareLog: (String) -> Unit) {
    MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        Surface(Modifier.fillMaxSize()) {
            val scope = rememberCoroutineScope()
            val lines = remember { mutableStateListOf<String>() }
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
                            lines.add("▶ ${option.title}: ${action.label}")
                            scope.launch {
                                try {
                                    action.run { lines.add(it) }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Throwable) {
                                    lines.add("✗ ${e.message ?: e::class.simpleName}")
                                } finally {
                                    running = null
                                }
                            }
                        }
                    }
                }
                HorizontalDivider()
                LogPanel(lines, running, clear = { lines.clear() }) { shareLog(lines.joinToString("\n")) }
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
private fun LogPanel(lines: List<String>, running: String?, clear: () -> Unit, share: () -> Unit) {
    Column(Modifier.fillMaxWidth().height(260.dp).padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                running?.let { "Running: $it" } ?: "Log",
                Modifier.padding(top = 12.dp).weight(1f),
                style = MaterialTheme.typography.titleSmall,
            )
            TextButton(clear, enabled = lines.isNotEmpty() && running == null) { Text("Clear") }
            TextButton(share, enabled = lines.isNotEmpty()) { Text("Share log") }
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
