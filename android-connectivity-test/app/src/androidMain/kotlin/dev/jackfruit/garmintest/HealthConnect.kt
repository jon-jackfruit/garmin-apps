package dev.jackfruit.garmintest

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Reads what the Garmin Connect app shares with Android's Health Connect. */
class HealthConnect(private val context: Context, private val askPermissions: suspend (Set<String>) -> Set<String>) {
    private val sessions = HealthPermission.getReadPermission(ExerciseSessionRecord::class)
    private val wanted = setOf(
        sessions,
        HealthPermission.getReadPermission(DistanceRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
    )

    suspend fun fetchRecent(log: Log) {
        check(HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE) {
            "Health Connect is not available. Install or update it from the Play Store."
        }
        val client = HealthConnectClient.getOrCreate(context)
        var granted = client.permissionController.getGrantedPermissions()
        if (!granted.containsAll(wanted)) granted = granted + askPermissions(wanted)
        check(sessions in granted) { "Permission to read exercise was not granted" }

        val now = Instant.now()
        val records = client.readRecords(
            ReadRecordsRequest(
                ExerciseSessionRecord::class,
                TimeRangeFilter.between(now.minus(Duration.ofDays(14)), now),
                ascendingOrder = false,
                pageSize = 10,
            ),
        ).records
        val metrics = buildSet {
            if (HealthPermission.getReadPermission(DistanceRecord::class) in granted) add(DistanceRecord.DISTANCE_TOTAL)
            if (HealthPermission.getReadPermission(HeartRateRecord::class) in granted) add(HeartRateRecord.BPM_AVG)
        }
        val format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())
        for (r in records) {
            val totals = if (metrics.isEmpty()) null else client.aggregate(
                AggregateRequest(metrics, TimeRangeFilter.between(r.startTime, r.endTime), setOf(r.metadata.dataOrigin)),
            )
            val line = describeActivity(
                format.format(r.startTime), r.title ?: "exercise type ${r.exerciseType}",
                totals?.get(DistanceRecord.DISTANCE_TOTAL)?.inMeters,
                Duration.between(r.startTime, r.endTime).seconds.toDouble(),
                totals?.get(HeartRateRecord.BPM_AVG)?.toInt(),
            )
            log("  $line  [${r.metadata.dataOrigin.packageName}]")
        }
        log("✓ ${records.size} sessions in the last 14 days")
        if (records.isEmpty()) log("If you expected some, turn on Health Connect sharing in the Garmin Connect app, then sync.")
    }
}
