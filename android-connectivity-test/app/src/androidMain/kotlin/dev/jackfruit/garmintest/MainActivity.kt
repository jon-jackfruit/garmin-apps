package dev.jackfruit.garmintest

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.health.connect.client.PermissionController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.MainScope
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    private var healthResult: CompletableDeferred<Set<String>>? = null
    private val healthPermissions =
        registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { healthResult?.complete(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val usb = GarminUsb(this, inFront = ::hasWindowFocus)
        val health = HealthConnect(this) { wanted ->
            CompletableDeferred<Set<String>>().also { healthResult = it; healthPermissions.launch(wanted) }.await()
        }
        val garminKey = keyField("Garmin Personal API key", "garmin")
        val intervalsKey = keyField("Intervals.icu API key", "intervals")

        val options = listOf(
            TestOption(
                "1. USB cable: send and fetch",
                "Copies FIT files straight to and from the watch. Start with Check connection. " +
                    "Sending may replace the training calendar on the watch until its next Garmin Connect sync.",
                listOf(
                    TestAction("Check connection", usb::check),
                    TestAction("Send week", usb::sendWeek),
                    TestAction("Send format test", usb::sendFormatTests),
                    TestAction("Check import", usb::checkImport),
                    TestAction("Fetch recent", usb::fetchRecent),
                ),
                status = usb.status(),
            ),
            TestOption(
                "2. Intervals.icu: send",
                "Wireless. Puts the week on your Intervals.icu calendar, which passes it to Garmin Connect. " +
                    "In Intervals.icu settings, connect Garmin, tick Upload planned workouts, and create a key under Developer Settings.",
                listOf(TestAction("Send week") { log -> IntervalsIcu.sendWeek(intervalsKey.load(), log) }),
                intervalsKey,
            ),
            TestOption(
                "3. Garmin Personal API: fetch",
                "Garmin's official read-only API for your own data. Create the key in Garmin Connect on the web, under Personal API Key.",
                listOf(TestAction("Fetch recent") { log -> GarminPersonalApi.fetchRecent(garminKey.load(), log) }),
                garminKey,
            ),
            TestOption(
                "4. Health Connect: fetch",
                "Reads activities the Garmin Connect app shares on this phone. No key needed.",
                listOf(TestAction("Fetch recent", health::fetchRecent)),
            ),
            TestOption(
                "5. Share FIT files: send",
                "Offers the week's files to other apps, such as Garmin Connect or a file manager. " +
                    "Garmin Connect may only accept courses here, so this one is a long shot.",
                listOf(TestAction("Share week", ::shareWeek)),
            ),
        )
        setContent { App(options.map { it.onMainLog() }, feedback(garminKey, intervalsKey)) }
    }

    /** Tests log from background threads. This moves each line to the UI thread. */
    private val ui = MainScope()
    private fun TestOption.onMainLog() = TestOption(
        title, about,
        actions.map { a -> TestAction(a.label) { log -> a.run { line -> ui.launch(Dispatchers.Main) { log(line) } } } },
        key, status,
    )

    private fun keyField(label: String, name: String): KeyField {
        val prefs = getSharedPreferences("keys", Context.MODE_PRIVATE)
        return KeyField(label, { prefs.getString(name, "").orEmpty() }, { value -> prefs.edit { putString(name, value) } })
    }

    private suspend fun shareWeek(log: Log) {
        val start = LocalDate.now()
        val folder = File(cacheDir, "share").apply { mkdirs() }
        val uris = sampleWeek.map { FitFiles.workoutFile(it, start) }.map { fit ->
            val file = File(folder, fit.name).apply { writeBytes(fit.bytes) }
            FileProvider.getUriForFile(this, "$packageName.files", file)
        }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("application/octet-stream")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(uris))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri("FIT", uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        startActivity(Intent.createChooser(intent, "Share FIT files"))
        log("Opened the share sheet with ${uris.size} files")
    }

    private fun feedback(vararg keys: KeyField): Feedback {
        val file = File(filesDir, "log.txt")
        val clock = DateTimeFormatter.ofPattern("HH:mm:ss")
        return Feedback(
            loadLog = { if (file.exists()) file.readText().split(LOG_SEPARATOR).filter { it.isNotEmpty() } else emptyList() },
            saveLog = { file.writeText(it.joinToString(LOG_SEPARATOR)) },
            timestamp = { LocalTime.now().format(clock) },
            report = { lines, notes ->
                val version = packageManager.getPackageInfo(packageName, 0).versionName
                val connect = runCatching { packageManager.getPackageInfo("com.garmin.android.apps.connectmobile", 0).versionName }
                    .getOrNull() ?: "not installed"
                val text = """
                    |Garmin Test report ${LocalDate.now()}
                    |App $version | ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})
                    |Garmin Connect app: $connect
                    |Notes: ${notes.ifBlank { "none" }}
                    |
                """.trimMargin() + "\n" + lines.joinToString("\n")
                // Keys are never logged on purpose. This catches one echoed back in a server error.
                keys.map { it.load() }.filter { it.isNotBlank() }.fold(text) { t, key -> t.replace(key, "[key removed]") }
            },
            copy = { text ->
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Garmin Test report", text))
                Toast.makeText(this, "Report copied", Toast.LENGTH_SHORT).show()
            },
            share = ::shareText,
        )
    }

    private fun shareText(text: String) =
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share report"))
}

private const val LOG_SEPARATOR = "\u001E"
