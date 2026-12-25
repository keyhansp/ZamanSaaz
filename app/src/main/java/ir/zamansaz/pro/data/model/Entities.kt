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
    WEEKDAYS("WEEKDAYS", "روزهای کاری (شنبه تا چهارشنبه)"),
    WEEKLY("WEEKLY", "هفتگی"),
    MONTHLY("MONTHLY", "ماهانه (روز ثابت شمسی)"),
    AFTER_3_DAYS("AFTER_3", "هر ۳ روز پس از انجام"),
    AFTER_7_DAYS("AFTER_7", "هر ۷ روز پس از انجام"),
    SPACED("SPACED", "مرور با فاصله (۱-۳-۷-۱۴-۳۰)")
}

enum class LifeArea(val code: String, val label: String, val emoji: String) {
    WORK("WORK", "کار و حرفه", "💼"),
    LEARNING("LEARNING", "یادگیری و مهارت", "📚"),
    PERSONAL("PERSONAL", "شخصی و زندگی", "🌿"),
    HEALTH("HEALTH", "سلامت و ورزش", "⚡"),
    FINANCE("FINANCE", "مالی و سرمایه‌گذاری", "💎")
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

fun parseTags(raw: String): List<String> =
    raw.split(" ", ",", "،")
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .map { if (it.startsWith("#")) it else "#$it" }
        .distinct()

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val area: String = "WORK",
    val notes: String = "",
    val archived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "task_templates")
data class TaskTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val category: String = "deep",
    val estMinutes: Int = 45,
    val subtasksRaw: String = "",
    val tags: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val quadrant: String = "q2",
    val category: String = "deep",
    val estMinutes: Int = 60,
    val actualMinutes: Int = 0,
    val isMIT: Boolean = false,
    val inProgress: Boolean = false,
    val completed: Boolean = false,
    val microStep: String = "",
    val ifThen: String = "",
    val temptationBundle: String = "",
    val scheduledDateJalali: String = "",
    val scheduledStart: String = "",
    val recurrenceRule: String = "NONE",
    val srStage: Int = 0,
    val subtasksRaw: String = "",
    val projectId: Long? = null,
    val isInbox: Boolean = false,
    val notes: String = "",
    val reminderEnabled: Boolean = false,
    val tags: String = "",                  // #بیرون #تلفنی #۵دقیقه‌ای
    val reminderLeadMinutes: Int = 0,       // 0=سر وقت، 15=۱۵ دقیقه قبل، 60=۱ ساعت قبل
    val sortOrder: Int = 0,                 // Manual reorder position
    val workStartedAtMs: Long = 0L,         // Active optional task stopwatch start timestamp
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "okr_goals")
data class OkrGoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val goalType: String = "LEARNING",
    val currentValue: Int = 0,
    val targetValue: Int = 10,
    val unit: String = "واحد"
)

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
