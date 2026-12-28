package dev.jackfruit.garmintest

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.Base64

private class Response(val code: Int, val body: String)

private suspend fun http(method: String, url: String, auth: String, json: String? = null): Response = withContext(Dispatchers.IO) {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.requestMethod = method
        c.connectTimeout = 20_000
        c.readTimeout = 30_000
        c.setRequestProperty("Authorization", auth)
        if (json != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(json.toByteArray()) }
        } else if (method == "POST") {
            c.doOutput = true
            c.setFixedLengthStreamingMode(0)
            c.outputStream.close()
        }
        val code = c.responseCode
        val stream = if (code < 400) c.inputStream else c.errorStream
        Response(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
    } finally {
        c.disconnect()
    }
}

private fun Response.orFail(what: String): String {
    if (code in 200..299) return body
    val hint = if (code == 401 || code == 403) " Check the key." else ""
    error("$what: HTTP $code.$hint ${body.take(200)}")
}

/** Garmin's official, read-only Personal API. */
object GarminPersonalApi {
    private const val BASE = "https://personal.connectapi.garmin.com"

    suspend fun fetchRecent(key: String, log: Log) {
        require(key.isNotBlank()) { "Paste your Garmin Personal API key first" }
        val token = http("POST", "$BASE/personalapitoken-service/personal-api/personal-api-key/token", "ApiKey $key")
            .orFail("Getting a token").trim().trim('"')
        log("✓ Token received")
        val body = http("GET", "$BASE/activitylist-service/activities/search/activities?start=0&limit=10", "Bearer $token")
            .orFail("Listing activities")
        val activities = parseActivities(body)
        activities.forEach { log("  $it") }
        log("✓ ${activities.size} activities")
    }

    fun parseActivities(body: String): List<String> {
        val list = JSONArray(body)
        return (0 until list.length()).map { i ->
            val a = list.getJSONObject(i)
            fun number(name: String) = a.optDouble(name).takeUnless { it.isNaN() }
            val type = a.optJSONObject("activityType")?.optString("typeKey").orEmpty()
            describeActivity(
                a.optString("startTimeLocal", "?").take(16), a.optString("activityName", type) + " ($type)",
                number("distance"), number("duration"), number("averageHR")?.toInt(),
            )
        }
    }
}

/** Intervals.icu can pass planned workouts to Garmin Connect as an approved Garmin partner. */
object IntervalsIcu {
    suspend fun sendWeek(key: String, log: Log) {
        require(key.isNotBlank()) { "Paste your Intervals.icu API key first" }
        val auth = "Basic " + Base64.getEncoder().encodeToString("API_KEY:$key".toByteArray())
        val body = http(
            "POST", "https://intervals.icu/api/v1/athlete/0/events/bulk?upsert=true", auth,
            payload(sampleWeek, LocalDate.now()).toString(),
        ).orFail("Sending the week")
        val events = JSONArray(body)
        for (i in 0 until events.length()) events.getJSONObject(i).let {
            log("  ${it.optString("start_date_local").take(10)}  ${it.optString("name")}")
        }
        log("✓ ${events.length()} workouts on your Intervals.icu calendar")
        log("Next: check they appear in the Garmin Connect calendar, then sync the watch.")
    }

    fun payload(plan: List<PlannedWorkout>, start: LocalDate) = JSONArray().apply {
        plan.forEach { w ->
            val file = FitFiles.workoutFile(w, start)
            put(
                JSONObject()
                    .put("category", "WORKOUT")
                    .put("start_date_local", "${start.plusDays(w.day.toLong())}T00:00:00")
                    .put("type", if (w.sport == PlanSport.RUN) "Run" else "WeightTraining")
                    .put("name", w.name)
                    .put("filename", file.name)
                    .put("file_contents_base64", Base64.getEncoder().encodeToString(file.bytes))
                    .put("external_id", "garmintest-${file.name.removeSuffix(".fit")}"),
            )
        }
    }
}
