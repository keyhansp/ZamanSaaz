package ir.zamansaz.pro.util

import ir.zamansaz.pro.data.model.Chronotype
import ir.zamansaz.pro.data.model.TaskEntity

/**
 * الگوریتم چیدمان هوشمند روزانه (الهام از Motion + مدل کرونوتایپ Peak-Trough-Recovery)
 */
object SmartScheduler {
    fun autoSchedule(
        tasks: List<TaskEntity>,
        chronotype: Chronotype,
        workHoursPerDay: Int
    ): List<TaskEntity> {
        val maxScheduledMinutes = (workHoursPerDay * 60 * 0.70).toInt()
        var usedMinutes = tasks.filter { !it.completed && it.scheduledStart.isNotBlank() }
            .sumOf { it.estMinutes }

        var peakCursorMin = chronotype.peakStartHour * 60
        var troughCursorMin = chronotype.troughStartHour * 60

        val prioritized = tasks.sortedWith(
            compareByDescending<TaskEntity> { it.isMIT }
                .thenBy { it.quadrant }
        )

        return prioritized.map { task ->
            if (task.completed || task.scheduledStart.isNotBlank()) return@map task
            if (usedMinutes + task.estMinutes > maxScheduledMinutes) return@map task

            val slotMin = if (task.category == "shallow") {
                val chosen = troughCursorMin
                troughCursorMin += task.estMinutes.coerceAtMost(90) + 15
                chosen
            } else {
                val chosen = peakCursorMin
                peakCursorMin += task.estMinutes.coerceAtMost(90) + 15
                chosen
            }

            if (slotMin < 23 * 60) {
                usedMinutes += task.estMinutes
                val h = (slotMin / 60).toString().padStart(2, '0')
                val m = (slotMin % 60).toString().padStart(2, '0')
                task.copy(scheduledStart = "$h:$m")
            } else {
                task
            }
        }
    }
}
