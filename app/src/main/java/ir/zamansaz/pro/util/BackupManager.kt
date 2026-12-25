package ir.zamansaz.pro.util

import ir.zamansaz.pro.data.model.*
import org.json.JSONArray
import org.json.JSONObject

data class BackupPayload(
    val tasks: List<TaskEntity>,
    val habits: List<HabitEntity>,
    val woops: List<WoopGoalEntity>,
    val preMortems: List<PreMortemEntity>,
    val kptLogs: List<KptRetroEntity>,
    val shutdownLogs: List<ShutdownLogEntity>
)

/**
 * Zero-dependency offline JSON Backup & Restore engine for ZamanSaz Pro v7.0 LEGENDS.
 */
object BackupManager {

    fun exportToJson(payload: BackupPayload): String {
        val root = JSONObject()
        root.put("app", "ZamanSazPro")
        root.put("version", "7.0.0-LEGENDS")
        root.put("exportedAt", System.currentTimeMillis())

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
        val tasks = mutableListOf<TaskEntity>()
        val tasksArr = root.optJSONArray("tasks") ?: JSONArray()
        for (i in 0 until tasksArr.length()) {
            val o = tasksArr.getJSONObject(i)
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
                    srStage = o.optInt("srStage", 0)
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

        val shutdowns = mutableListOf<ShutdownLogEntity>()
        val shutArr = root.optJSONArray("shutdownLogs") ?: JSONArray()
        for (i in 0 until shutArr.length()) {
            val o = shutArr.getJSONObject(i)
            shutdowns.add(
                ShutdownLogEntity(
                    dateLabel = o.optString("dateLabel"),
                    rating = o.optInt("rating", 4),
                    win = o.optString("win", ""),
                    selfForgivenessNote = o.optString("selfForgivenessNote", ""),
                    lesson = o.optString("lesson", "")
                )
            )
        }

        return BackupPayload(tasks, habits, woops, preMortems, kptLogs, shutdowns)
    }
}
