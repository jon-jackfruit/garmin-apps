package dev.jackfruit.training

import android.app.Activity as AndroidActivity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import android.util.AtomicFile
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.datetime.toKotlinLocalDate
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

class MainViewModel(app: Application) : AndroidViewModel(app) {
    var activity: AndroidActivity? = null
    private val log = Log(File(app.filesDir, "log.txt"))

    val state = AppState(
        storage = JsonStorage(File(app.filesDir, "data.json"), log::add),
        watch = GarminUsb(app, inFront = { activity?.hasWindowFocus() == true }),
        scope = viewModelScope,
        now = { LocalDate.now().toKotlinLocalDate() to System.currentTimeMillis() / 1000 },
        report = ::report,
        log = log::add,
    )

    init {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            log.add("✗ Crash: ${e.stackTraceToString().lines().take(25).joinToString("\n")}")
            previous?.uncaughtException(thread, e)
        }
    }

    private fun report(): String {
        val app = getApplication<Application>()
        val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName
        val plans = state.plans.joinToString { "${it.spec.name} (${it.spec.weeks} weeks from ${it.start})" }
        return "Training app report ${LocalDate.now()}\n" +
            "App $version | ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE}\n" +
            "Plans: ${plans.ifEmpty { "none" }} | Activities: ${state.activities.size}\n${state.goalReport()}\n\n${log.text()}"
    }
}

/** Keeps the last few hundred lines, so that a problem can be reported after a restart. */
private class Log(private val file: File) {
    private val lines = ArrayDeque(if (file.exists()) file.readLines() else emptyList())

    @Synchronized fun add(line: String) {
        lines.addAll("${LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)} $line".lines())
        while (lines.size > 400) lines.removeFirst()
        file.writeText(lines.joinToString("\n"))
    }

    @Synchronized fun text() = lines.joinToString("\n")
}

class JsonStorage(private val file: File, private val log: (String) -> Unit) : Storage {
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): Saved {
        if (!file.exists()) return Saved()
        return try {
            json.decodeFromString<Saved>(AtomicFile(file).readFully().decodeToString())
        } catch (e: Exception) {
            // Keeps the unreadable file rather than overwriting it on the next save.
            file.copyTo(File(file.path + ".unreadable"), overwrite = true)
            log("✗ Could not read saved data: ${e.message}")
            Saved()
        }
    }

    override fun save(data: Saved) {
        val target = AtomicFile(file)
        val out = target.startWrite()
        try {
            out.write(json.encodeToString(Saved.serializer(), data).toByteArray())
            target.finishWrite(out)
        } catch (e: Exception) {
            target.failWrite(out)
            throw e
        }
    }
}

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        model.activity = this
        setContent {
            val dark = isSystemInDarkTheme()
            val colors = when {
                Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
                dark -> darkColorScheme()
                else -> lightColorScheme()
            }
            BackHandler(model.state.canGoBack) { model.state.back() }
            App(model.state, colors, ::copyReport)
        }
    }

    override fun onDestroy() {
        if (model.activity === this) model.activity = null
        super.onDestroy()
    }

    private fun copyReport() {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Report", model.state.report()))
        Toast.makeText(this, "Report copied", Toast.LENGTH_SHORT).show()
    }
}
