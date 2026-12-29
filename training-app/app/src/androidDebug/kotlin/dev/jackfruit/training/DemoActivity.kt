package dev.jackfruit.training

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.lightColorScheme
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.flowOf
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

/** Made-up history and a pretend watch, so that CI can see an update from the watch. Nothing is saved. */
class DemoActivity : ComponentActivity() {
    private fun run(day: Int, km: Double, minutes: Int, vararg fastest: Pair<Int, Int>) = Activity(
        "$day", "$day", LocalDateTime(2027, 4, day, 9, 0), "RUNNING", km * 1000, minutes * 60.0, fastest = fastest.toMap(),
    )

    private val before = listOf(run(1, 21.0, 110, 5_000 to 1225, 10_000 to 2530), run(3, 31.0, 170))
    private val new = listOf(run(12, 10.0, 43, 5_000 to 1192, 10_000 to 2495), run(15, 24.0, 125), run(18, 24.3, 128))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val storage = object : Storage {
            override fun load() = Saved(
                activities = before,
                goals = Goals(RaceGoal(MARATHON_METRES, 10_800, LocalDate(2027, 10, 10), suggestedNeeds(MARATHON_METRES, 10_800))),
            )
            override fun save(data: Saved) = Unit
        }
        val watch = object : Watch {
            override val status = flowOf(WatchStatus.Ready)
            override suspend fun send(workouts: List<Scheduled>, progress: (String) -> Unit) = Unit
            override suspend fun fetch(known: Set<String>, progress: (String) -> Unit) = new
        }
        val state = AppState(storage, watch, lifecycleScope, { LocalDate(2027, 4, 18) to 0L }, { "" }, {})
        setContent {
            BackHandler(state.canGoBack) { state.back() }
            App(state, lightColorScheme()) {}
        }
    }
}
