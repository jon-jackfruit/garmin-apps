package dev.jackfruit.training

import android.content.ClipData
import android.content.ClipboardManager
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

private const val REPLY = """Great, here is the plan we agreed:
```json
{
  "format": "training-plan-v1", "name": "Marathon base", "summary": "Two steady weeks with one tempo run each, then back to longer runs.",
  "startDate": "2027-04-19", "goal": {"race": "Marathon", "time": "3:10:00", "date": "2027-10-10"},
  "sessions": [
    {"id": "easy", "name": "Easy run 50 min", "sport": "Running", "note": "You should be able to talk.", "steps": [{"type": "work", "minutes": 50, "zone": 2}]},
    {"id": "tempo", "name": "Tempo 3x10 min", "sport": "Running", "steps": [
      {"type": "warmup", "minutes": 15, "zone": 2},
      {"repeat": 3, "steps": [{"type": "work", "minutes": 10, "paceFast": "4:15", "paceSlow": "4:25"}, {"type": "rest", "minutes": 2, "zone": 1}]},
      {"type": "cooldown", "minutes": 10, "zone": 1}]},
    {"id": "trial", "name": "5K time trial", "sport": "Running", "aim": {"distance": "5K", "time": "19:30"}, "steps": [
      {"type": "warmup", "minutes": 15, "zone": 2}, {"type": "work", "metres": 5000}, {"type": "cooldown", "minutes": 10, "zone": 1}]},
    {"id": "strength", "name": "Short strength", "sport": "Strength", "steps": [
      {"repeat": 3, "steps": [{"type": "work", "exercise": "SplitSquat", "reps": 8, "kilos": 12}, {"type": "rest", "seconds": 60}]}]}
  ],
  "calendar": [
    {"date": "2027-04-20", "day": "Tue", "session": "tempo"}, {"date": "2027-04-21", "day": "Wed", "session": "strength"},
    {"date": "2027-04-24", "day": "Sat", "session": "easy"}, {"date": "2027-04-27", "day": "Tue", "session": "tempo"},
    {"date": "2027-05-01", "day": "Sat", "session": "easy"}, {"date": "2027-05-04", "day": "Tue", "session": "trial"}
  ]
}
```
Good luck!"""

/** Made-up history and a pretend watch, so that CI can see an update from the watch. Nothing is saved. */
class DemoActivity : ComponentActivity() {
    private fun run(day: Int, km: Double, minutes: Int, vararg fastest: Pair<Int, Int>) = Activity(
        "$day", "$day", LocalDateTime(2027, 4, day, 9, 0), "RUNNING", km * 1000, minutes * 60.0, fastest = fastest.toMap(),
    )

    private val before = listOf(run(1, 21.0, 110, 5_000 to 1225, 10_000 to 2530), run(3, 31.0, 170))
    private val new = listOf(run(12, 10.0, 43, 5_000 to 1192, 10_000 to 2495), run(15, 24.0, 125), run(17, 3.0, 17), run(18, 24.3, 128))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val storage = object : Storage {
            override fun load() = Saved(
                plans = listOf(PlanSpec("Marathon build", Sport.Run, Goal.Time, 11_400, 10_800, 12, setOf(2, 4, 6, 7), raceMetres = 42_200).let { Plan(1, 0, it, LocalDate(2027, 3, 29), buildWorkouts(it)) }),
                activities = before,
                goal = RaceGoal(MARATHON_METRES, 10_800, LocalDate(2027, 6, 20)),
            )
            override fun save(data: Saved) = Unit
        }
        val watch = object : Watch {
            override val status = flowOf(WatchStatus.Ready)
            override suspend fun send(workouts: List<Scheduled>, progress: (String) -> Unit) = Unit
            override suspend fun fetch(known: Set<String>, progress: (String) -> Unit) = new
        }
        val state = AppState(storage, watch, lifecycleScope, { LocalDate(2027, 4, 18) to 0L }, { "" }, {})
        // As if a finished review had just been copied from a chat.
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Reply", REPLY))
        setContent {
            BackHandler(state.canGoBack) { state.back() }
            App(state, lightColorScheme()) {}
        }
    }
}
