package ir.zamansaz.pro.service

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import android.provider.Settings
import java.util.Calendar

data class AppUsageEntry(
    val appName: String,
    val packageName: String,
    val minutesToday: Int
)

data class DigitalWellbeingSnapshot(
    val hasPermission: Boolean,
    val unlocksToday: Int = 0,
    val totalScreenMinutes: Int = 0,
    val topApps: List<AppUsageEntry> = emptyList()
)

/**
 * Native Android Digital Wellbeing telemetry via UsageStatsManager.
 * Uses AppOpsManager.checkOpNoThrow (correct runtime check) and
 * KEYGUARD_HIDDEN events to count genuine screen unlocks since midnight.
 */
object DigitalWellbeingTracker {

    @Suppress("DEPRECATION")
    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun openUsageAccessSettings(context: Context) {
        val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun readTodaySnapshot(context: Context): DigitalWellbeingSnapshot {
        if (!hasUsageAccess(context)) {
            return DigitalWellbeingSnapshot(hasPermission = false)
        }
        return try {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val endTime = System.currentTimeMillis()
            val startTime = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

            // Count real phone unlocks via KEYGUARD_HIDDEN
            var unlocks = 0
            val events = usm.queryEvents(startTime, endTime)
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (event.eventType == UsageEvents.Event.KEYGUARD_HIDDEN) {
                    unlocks++
                }
            }

            // Aggregate foreground screen time per app
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startTime, endTime)
                ?: emptyList()
            val pm = context.packageManager
            val merged = LinkedHashMap<String, Long>()
            for (s in stats) {
                if (s.totalTimeInForeground > 60_000L && s.packageName != context.packageName) {
                    merged[s.packageName] = (merged[s.packageName] ?: 0L) + s.totalTimeInForeground
                }
            }

            val topApps = merged.entries
                .sortedByDescending { it.value }
                .take(5)
                .map { (pkg, ms) ->
                    val label = try {
                        val ai = pm.getApplicationInfo(pkg, 0)
                        pm.getApplicationLabel(ai).toString()
                    } catch (_: PackageManager.NameNotFoundException) {
                        pkg.substringAfterLast('.')
                    }
                    AppUsageEntry(
                        appName = label,
                        packageName = pkg,
                        minutesToday = (ms / 60_000L).toInt()
                    )
                }

            val totalMin = (merged.values.sum() / 60_000L).toInt()
            DigitalWellbeingSnapshot(
                hasPermission = true,
                unlocksToday = unlocks,
                totalScreenMinutes = totalMin,
                topApps = topApps
            )
        } catch (_: Exception) {
            DigitalWellbeingSnapshot(hasPermission = true)
        }
    }
}
