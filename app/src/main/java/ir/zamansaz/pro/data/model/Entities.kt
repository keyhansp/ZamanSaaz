package ir.zamansaz.pro.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class Chronotype(
    val persianName: String,
    val peakStartHour: Int,
    val peakEndHour: Int,
    val troughStartHour: Int,
    val troughEndHour: Int
) {
    LARK("سحرخیز", 7, 11, 13, 16),
    THIRDBIRD("میانه", 9, 13, 14, 16),
    OWL("شب‌زنده‌دار", 16, 21, 11, 14)
}

enum class RecurrenceType(val code: String, val label: String) {
    NONE("NONE", "بدون تکرار"),
    DAILY("DAILY", "روزانه"),
    WEEKLY("WEEKLY", "هفتگی"),
    MONTHLY("MONTHLY", "ماهانه"),
    SPACED("SPACED", "مرور با فاصله (۱-۳-۷-۱۴-۳۰)")
}

data class SubtaskItem(val title: String, val done: Boolean)

fun parseSubtasks(raw: String): List<SubtaskItem> {
    if (raw.isBlank()) return emptyList()
    return raw.lines().filter { it.isNotBlank() }.map { line ->
        val idx = line.lastIndexOf('|')
        if (idx > 0) {
            SubtaskItem(line.substring(0, idx), line.substring(idx + 1) == "1")
        } else {
            SubtaskItem(line, false)
        }
    }
}

fun encodeSubtasks(items: List<SubtaskItem>): String =
    items.joinToString("\n") { "${it.title.replace("|", " ")}|${if (it.done) "1" else "0"}" }

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val quadrant: String = "q2",            // q1, q2, q3, q4
    val category: String = "deep",          // deep, learn, shallow, personal
    val estMinutes: Int = 60,
    val actualMinutes: Int = 0,
    val isMIT: Boolean = false,
    val inProgress: Boolean = false,        // Kanban WIP Limit (max 3)
    val completed: Boolean = false,
    val microStep: String = "",             // گام ۲ دقیقه‌ای ضداهمال‌کاری
    val ifThen: String = "",                // قصد اجرایی (Gollwitzer)
    val temptationBundle: String = "",      // پیوند وسوسه (Katy Milkman)
    val scheduledDateJalali: String = "",   // YYYY-MM-DD شمسی
    val scheduledStart: String = "",        // HH:mm
    val recurrenceRule: String = "NONE",    // NONE, DAILY, WEEKLY, MONTHLY, SPACED
    val srStage: Int = 0,                   // مرحله مرور با فاصله (Cepeda et al. 2006)
    val subtasksRaw: String = "",           // ریزگام‌های تیک‌خوردنی (Cognitive Offloading)
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "okr_goals")
data class OkrGoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val goalType: String = "LEARNING",      // LEARNING or PERFORMANCE
    val currentValue: Int = 0,
    val targetValue: Int = 10,
    val unit: String = "واحد"
)

/**
 * 5/25 Two-List Method ("Avoid-At-All-Cost" List):
 * Stores tempting but secondary goals (items 6..25) explicitly locked away
 * so they do not steal focus from the Top 5 priorities.
 */
@Entity(tableName = "avoid_items")
data class AvoidItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val reason: String = "تا پایان ۵ هدف اصلی ممنوع"
)

@Entity(tableName = "habits")
data class HabitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val anchor: String = "",
    val completedToday: Boolean = false,
    val daysDone: Int = 0,
    val weekHits: Int = 0
)

@Entity(tableName = "woop_goals")
data class WoopGoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val wish: String,
    val intrinsicWhy: String = "",
    val outcome: String,
    val obstacle: String,
    val plan: String,
    val sprintWeek: Int = 1
)

@Entity(tableName = "pre_mortems")
data class PreMortemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val projectTitle: String,
    val failureCause: String,
    val preventionPlan: String,
    val riskLevel: Int = 2
)

@Entity(tableName = "kpt_retros")
data class KptRetroEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val weekLabel: String,
    val keepText: String,
    val problemText: String,
    val tryText: String
)

@Entity(tableName = "energy_logs")
data class EnergyLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateKey: String,
    val energyLevel: Int,
    val moodLabel: String
)

@Entity(tableName = "distractions")
data class DistractionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "shutdown_logs")
data class ShutdownLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateLabel: String,
    val rating: Int,
    val win: String,
    val selfForgivenessNote: String = "",
    val lesson: String
)
