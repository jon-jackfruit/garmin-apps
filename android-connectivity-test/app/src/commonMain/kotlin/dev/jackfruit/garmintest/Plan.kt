package dev.jackfruit.garmintest

/** Minimal workout model. Paces are in seconds per km. */
enum class PlanSport { RUN, STRENGTH }

enum class Phase { WARMUP, WORK, REST, COOLDOWN }

enum class Exercise(val label: String) {
    GOBLET_SQUAT("Goblet squat"),
    PUSH_UP("Push-up"),
    DUMBBELL_ROW("Dumbbell row"),
}

sealed interface Length {
    data class Seconds(val value: Int) : Length
    data class Metres(val value: Int) : Length
    data class Reps(val value: Int) : Length
}

sealed interface PlanItem

data class Step(
    val name: String,
    val phase: Phase,
    val length: Length,
    val fastPace: Int? = null,
    val slowPace: Int? = null,
    val exercise: Exercise? = null,
) : PlanItem

data class Repeat(val times: Int, val steps: List<Step>) : PlanItem

/** [day] is the offset from the first day of the plan. */
data class PlannedWorkout(val day: Int, val name: String, val sport: PlanSport, val items: List<PlanItem>)

fun pace(min: Int, sec: Int = 0) = min * 60 + sec

/** Five short sessions over seven days, covering each kind of step we want to see on the watch. */
val sampleWeek: List<PlannedWorkout> = listOf(
    PlannedWorkout(
        0, "TEST Easy run", PlanSport.RUN,
        listOf(Step("Easy", Phase.WORK, Length.Seconds(20 * 60), pace(5, 45), pace(6, 45))),
    ),
    PlannedWorkout(
        1, "TEST 4x400m", PlanSport.RUN,
        listOf(
            Step("Warm up", Phase.WARMUP, Length.Seconds(5 * 60)),
            Repeat(
                4,
                listOf(
                    Step("Fast", Phase.WORK, Length.Metres(400), pace(4, 15), pace(4, 45)),
                    Step("Jog", Phase.REST, Length.Seconds(90)),
                ),
            ),
            Step("Cool down", Phase.COOLDOWN, Length.Seconds(5 * 60)),
        ),
    ),
    PlannedWorkout(
        2, "TEST Strength", PlanSport.STRENGTH,
        Exercise.entries.map {
            Repeat(
                3,
                listOf(
                    Step(it.label, Phase.WORK, Length.Reps(10), exercise = it),
                    Step("Rest", Phase.REST, Length.Seconds(60)),
                ),
            )
        },
    ),
    PlannedWorkout(
        4, "TEST Tempo", PlanSport.RUN,
        listOf(
            Step("Warm up", Phase.WARMUP, Length.Metres(1000)),
            Step("Tempo", Phase.WORK, Length.Metres(3000), pace(4, 50), pace(5, 10)),
            Step("Cool down", Phase.COOLDOWN, Length.Metres(1000)),
        ),
    ),
    PlannedWorkout(
        6, "TEST Long run", PlanSport.RUN,
        listOf(Step("Steady", Phase.WORK, Length.Metres(8000), pace(5, 45), pace(6, 45))),
    ),
)

/**
 * Reads the watch's own GarminDevice.xml, which lists the file types it accepts and where they go.
 * Returns FIT file type -> folder. Type 5 is a workout and type 7 is a schedule.
 */
fun acceptedFitTypes(deviceXml: String): Map<Int, String> {
    val result = linkedMapOf<Int, String>()
    val name = Regex("<Name>\\s*FIT_TYPE_(\\d+)\\s*</Name>")
    val path = Regex("<Path>\\s*(.*?)\\s*</Path>")
    val direction = Regex("<TransferDirection>\\s*(.*?)\\s*</TransferDirection>")
    for (block in deviceXml.split("<DataType>").drop(1)) {
        val type = name.find(block)?.groupValues?.get(1)?.toInt() ?: continue
        for (file in block.split("<File>").drop(1)) {
            val way = direction.find(file)?.groupValues?.get(1) ?: continue
            if (way == "InputToUnit" || way == "InputOutput") {
                result[type] = path.find(file)?.groupValues?.get(1) ?: "?"
            }
        }
    }
    return result
}

fun describeActivity(
    start: String, name: String, metres: Double?, seconds: Double?, heartRate: Int?,
): String = buildString {
    append(start).append("  ").append(name)
    if (metres != null && metres > 0) {
        val tens = (metres / 10).toInt()
        append("  ").append(tens / 100).append('.').append((tens % 100).toString().padStart(2, '0')).append(" km")
    }
    if (seconds != null) {
        val s = seconds.toInt()
        append("  ").append(s / 60).append(':').append((s % 60).toString().padStart(2, '0'))
    }
    if (heartRate != null && heartRate > 0) append("  ").append(heartRate).append(" bpm")
}
