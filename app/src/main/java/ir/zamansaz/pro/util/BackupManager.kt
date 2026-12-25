package ir.zamansaz.pro.util

import android.content.Context
import ir.zamansaz.pro.data.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class BackupPayload(
    val projects: List<ProjectEntity> = emptyList(),
    val templates: List<TaskTemplateEntity> = emptyList(),
    val tasks: List<TaskEntity>,
    val habits: List<HabitEntity>,
    val woops: List<WoopGoalEntity>,
    val preMortems: List<PreMortemEntity>,
    val kptLogs: List<KptRetroEntity>,
    val shutdownLogs: List<ShutdownLogEntity>
)

data class LocalAutoBackupInfo(
    val fileName: String,
    val filePath: String,
    val sizeKb: Long
)

/**
 * Full-fidelity offline JSON Backup & Auto-Rotating 7-Day Local Vault for Zurvan v13.0.
 */
object BackupManager {

    private const val BACKUP_DIR_NAME = "ZurvanBackups"
    private const val MAX_AUTO_SNAPSHOTS = 7

    fun exportToJson(payload: BackupPayload): String {
        val root = JSONObject()
        root.put("app", "Zurvan")
        root.put("version", "13.0.0-FLOW")
        root.put("exportedAt", System.currentTimeMillis())

        val projArr = JSONArray()
        payload.projects.forEach { p ->
            projArr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("area", p.area)
                put("notes", p.notes)
                put("archived", p.archived)
            })
        }
        root.put("projects", projArr)

        val tplArr = JSONArray()
        payload.templates.forEach { tpl ->
            tplArr.put(JSONObject().apply {
                put("name", tpl.name)
                put("category", tpl.category)
                put("estMinutes", tpl.estMinutes)
                put("subtasksRaw", tpl.subtasksRaw)
                put("tags", tpl.tags)
            })
        }
        root.put("templates", tplArr)

        val tasksArr = JSONArray()
        payload.tasks.forEach { t ->
            tasksArr.put(JSONObject().apply {
                put("title", t.title)
                put("quadrant", t.quadrant)
                put("category", t.category)
                put("estMinutes", t.estMinutes)
                put("actualMinutes", t.actualMinutes)
                put("isMIT", t.isMIT)
                put("inProgress", t.inProgress)
                put("completed", t.completed)
                put("microStep", t.microStep)
                put("ifThen", t.ifThen)
                put("temptationBundle", t.temptationBundle)
                put("scheduledDateJalali", t.scheduledDateJalali)
                put("scheduledStart", t.scheduledStart)
                put("recurrenceRule", t.recurrenceRule)
                put("srStage", t.srStage)
                put("subtasksRaw", t.subtasksRaw)
                put("projectId", t.projectId ?: JSONObject.NULL)
                put("isInbox", t.isInbox)
                put("notes", t.notes)
                put("reminderEnabled", t.reminderEnabled)
                put("tags", t.tags)
                put("reminderLeadMinutes", t.reminderLeadMinutes)
                put("sortOrder", t.sortOrder)
            })
        }
        root.put("tasks", tasksArr)

        val habitsArr = JSONArray()
        payload.habits.forEach { h ->
            habitsArr.put(JSONObject().apply {
                put("title", h.title)
                put("anchor", h.anchor)
                put("completedToday", h.completedToday)
                put("daysDone", h.daysDone)
                put("weekHits", h.weekHits)
            })
        }
        root.put("habits", habitsArr)

        val woopsArr = JSONArray()
        payload.woops.forEach { w ->
            woopsArr.put(JSONObject().apply {
                put("wish", w.wish)
                put("intrinsicWhy", w.intrinsicWhy)
                put("outcome", w.outcome)
                put("obstacle", w.obstacle)
                put("plan", w.plan)
                put("sprintWeek", w.sprintWeek)
            })
        }
        root.put("woops", woopsArr)

        val pmArr = JSONArray()
        payload.preMortems.forEach { pm ->
            pmArr.put(JSONObject().apply {
                put("projectTitle", pm.projectTitle)
                put("failureCause", pm.failureCause)
                put("preventionPlan", pm.preventionPlan)
                put("riskLevel", pm.riskLevel)
            })
        }
        root.put("preMortems", pmArr)

        val kptArr = JSONArray()
        payload.kptLogs.forEach { k ->
            kptArr.put(JSONObject().apply {
                put("weekLabel", k.weekLabel)
                put("keepText", k.keepText)
                put("problemText", k.problemText)
                put("tryText", k.tryText)
            })
        }
        root.put("kptLogs", kptArr)

        val shutArr = JSONArray()
        payload.shutdownLogs.forEach { s ->
            shutArr.put(JSONObject().apply {
                put("dateLabel", s.dateLabel)
                put("rating", s.rating)
                put("win", s.win)
                put("selfForgivenessNote", s.selfForgivenessNote)
                put("lesson", s.lesson)
            })
        }
        root.put("shutdownLogs", shutArr)

        return root.toString(2)
    }

    fun importFromJson(rawJson: String): BackupPayload {
        val root = JSONObject(rawJson)

        val projects = mutableListOf<ProjectEntity>()
        val projArr = root.optJSONArray("projects") ?: JSONArray()
        for (i in 0 until projArr.length()) {
            val o = projArr.getJSONObject(i)
            projects.add(
                ProjectEntity(
                    id = o.optLong("id", 0L),
                    name = o.optString("name"),
                    area = o.optString("area", "WORK"),
                    notes = o.optString("notes", ""),
                    archived = o.optBoolean("archived", false)
                )
            )
        }

        val templates = mutableListOf<TaskTemplateEntity>()
        val tplArr = root.optJSONArray("templates") ?: JSONArray()
        for (i in 0 until tplArr.length()) {
            val o = tplArr.getJSONObject(i)
            templates.add(
                TaskTemplateEntity(
                    name = o.optString("name"),
                    category = o.optString("category", "deep"),
                    estMinutes = o.optInt("estMinutes", 45),
                    subtasksRaw = o.optString("subtasksRaw", ""),
                    tags = o.optString("tags", "")
                )
            )
        }

        val tasks = mutableListOf<TaskEntity>()
        val tasksArr = root.optJSONArray("tasks") ?: JSONArray()
        for (i in 0 until tasksArr.length()) {
            val o = tasksArr.getJSONObject(i)
            val pid = if (o.isNull("projectId")) null else o.optLong("projectId", 0L).takeIf { it > 0L }
            tasks.add(
                TaskEntity(
                    title = o.optString("title"),
                    quadrant = o.optString("quadrant", "q2"),
                    category = o.optString("category", "deep"),
                    estMinutes = o.optInt("estMinutes", 60),
                    actualMinutes = o.optInt("actualMinutes", 0),
                    isMIT = o.optBoolean("isMIT", false),
                    inProgress = o.optBoolean("inProgress", false),
                    completed = o.optBoolean("completed", false),
                    microStep = o.optString("microStep", ""),
                    ifThen = o.optString("ifThen", ""),
                    temptationBundle = o.optString("temptationBundle", ""),
                    scheduledDateJalali = o.optString("scheduledDateJalali", ""),
                    scheduledStart = o.optString("scheduledStart", ""),
                    recurrenceRule = o.optString("recurrenceRule", "NONE"),
                    srStage = o.optInt("srStage", 0),
                    subtasksRaw = o.optString("subtasksRaw", ""),
                    projectId = pid,
                    isInbox = o.optBoolean("isInbox", false),
                    notes = o.optString("notes", ""),
                    reminderEnabled = o.optBoolean("reminderEnabled", false),
                    tags = o.optString("tags", ""),
                    reminderLeadMinutes = o.optInt("reminderLeadMinutes", 0),
                    sortOrder = o.optInt("sortOrder", 0)
                )
            )
        }

        val habits = mutableListOf<HabitEntity>()
        val habitsArr = root.optJSONArray("habits") ?: JSONArray()
        for (i in 0 until habitsArr.length()) {
            val o = habitsArr.getJSONObject(i)
            habits.add(
                HabitEntity(
                    title = o.optString("title"),
                    anchor = o.optString("anchor", ""),
                    completedToday = o.optBoolean("completedToday", false),
                    daysDone = o.optInt("daysDone", 0),
                    weekHits = o.optInt("weekHits", 0)
                )
            )
        }

        val woops = mutableListOf<WoopGoalEntity>()
        val woopsArr = root.optJSONArray("woops") ?: JSONArray()
        for (i in 0 until woopsArr.length()) {
            val o = woopsArr.getJSONObject(i)
            woops.add(
                WoopGoalEntity(
                    wish = o.optString("wish"),
                    intrinsicWhy = o.optString("intrinsicWhy", ""),
                    outcome = o.optString("outcome", ""),
                    obstacle = o.optString("obstacle", ""),
                    plan = o.optString("plan", ""),
                    sprintWeek = o.optInt("sprintWeek", 1)
                )
            )
        }

        val preMortems = mutableListOf<PreMortemEntity>()
        val pmArr = root.optJSONArray("preMortems") ?: JSONArray()
        for (i in 0 until pmArr.length()) {
            val o = pmArr.getJSONObject(i)
            preMortems.add(
                PreMortemEntity(
                    projectTitle = o.optString("projectTitle"),
                    failureCause = o.optString("failureCause", ""),
                    preventionPlan = o.optString("preventionPlan", ""),
                    riskLevel = o.optInt("riskLevel", 2)
                )
            )
        }

        val kptLogs = mutableListOf<KptRetroEntity>()
        val kptArr = root.optJSONArray("kptLogs") ?: JSONArray()
        for (i in 0 until kptArr.length()) {
            val o = kptArr.getJSONObject(i)
            kptLogs.add(
                KptRetroEntity(
                    weekLabel = o.optString("weekLabel"),
                    keepText = o.optString("keepText", ""),
                    problemText = o.optString("problemText", ""),
                    tryText = o.optString("tryText", "")
                )
            )
        }

        val shutdownLogs = mutableListOf<ShutdownLogEntity>()
        val shutArr = root.optJSONArray("shutdownLogs") ?: JSONArray()
        for (i in 0 until shutArr.length()) {
            val o = shutArr.getJSONObject(i)
            shutdownLogs.add(
                ShutdownLogEntity(
                    dateLabel = o.optString("dateLabel"),
                    rating = o.optInt("rating", 4),
                    win = o.optString("win", ""),
                    selfForgivenessNote = o.optString("selfForgivenessNote", ""),
                    lesson = o.optString("lesson", "")
                )
            )
        }

        return BackupPayload(projects, templates, tasks, habits, woops, preMortems, kptLogs, shutdownLogs)
    }

    private fun backupDir(context: Context): File {
        val base = context.getExternalFilesDir(BACKUP_DIR_NAME) ?: File(context.filesDir, BACKUP_DIR_NAME)
        if (!base.exists()) base.mkdirs()
        return base
    }

    fun writeAutoSnapshot(context: Context, json: String): Boolean {
        return runCatching {
            val dir = backupDir(context)
            val todayKey = JalaliDate.today().key().replace("/", "-")
            val file = File(dir, "zurvan_auto_$todayKey.json")
            file.writeText(json, Charsets.UTF_8)

            // Keep only last 7 daily snapshots
            val allFiles = dir.listFiles { f -> f.isFile && f.name.startsWith("zurvan_auto_") && f.name.endsWith(".json") }
                ?.sortedByDescending { it.name }
                ?: emptyList()
            allFiles.drop(MAX_AUTO_SNAPSHOTS).forEach { runCatching { it.delete() } }
            true
        }.getOrDefault(false)
    }

    fun listAutoSnapshots(context: Context): List<LocalAutoBackupInfo> {
        val dir = backupDir(context)
        val files = dir.listFiles { f -> f.isFile && f.name.startsWith("zurvan_auto_") && f.name.endsWith(".json") }
            ?.sortedByDescending { it.name }
            ?: emptyList()
        return files.map { f ->
            LocalAutoBackupInfo(
                fileName = f.name.removePrefix("zurvan_auto_").removeSuffix(".json"),
                filePath = f.absolutePath,
                sizeKb = (f.length() / 1024L).coerceAtLeast(1L)
            )
        }
    }

    fun readAutoSnapshot(filePath: String): String? = runCatching {
        File(filePath).takeIf { it.exists() }?.readText(Charsets.UTF_8)
    }.getOrNull()
}
