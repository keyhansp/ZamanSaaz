package ir.zamansaz.pro.data.local

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import ir.zamansaz.pro.data.model.*
import kotlinx.coroutines.flow.Flow

@Dao
interface PlannerDao {
    @Query("SELECT * FROM projects WHERE archived = 0 ORDER BY id DESC")
    fun observeProjects(): Flow<List<ProjectEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProject(project: ProjectEntity): Long

    @Delete
    suspend fun deleteProject(project: ProjectEntity)

    @Query("SELECT * FROM task_templates ORDER BY id DESC")
    fun observeTemplates(): Flow<List<TaskTemplateEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTemplate(template: TaskTemplateEntity): Long

    @Delete
    suspend fun deleteTemplate(template: TaskTemplateEntity)

    @Query("SELECT * FROM tasks ORDER BY completed ASC, sortOrder ASC, isMIT DESC, id DESC")
    fun observeTasks(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE completed = 0 AND reminderEnabled = 1 AND scheduledStart != ''")
    suspend fun getActiveReminderTasks(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE completed = 0 AND isInbox = 0 AND (scheduledDateJalali = :todayKey OR scheduledDateJalali = '') ORDER BY sortOrder ASC, isMIT DESC, scheduledStart ASC LIMIT 6")
    suspend fun getTodayWidgetTasks(todayKey: String): List<TaskEntity>

    @Query("UPDATE tasks SET completed = 1, inProgress = 0 WHERE id = :taskId")
    suspend fun markTaskCompletedById(taskId: Long)

    @Query("UPDATE tasks SET actualMinutes = actualMinutes + :minutes WHERE id = :taskId")
    suspend fun addActualMinutes(taskId: Long, minutes: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: TaskEntity): Long

    @Update
    suspend fun updateTasks(tasks: List<TaskEntity>)

    @Delete
    suspend fun deleteTask(task: TaskEntity)

    @Query("SELECT * FROM okr_goals ORDER BY id DESC")
    fun observeOkrGoals(): Flow<List<OkrGoalEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOkrGoal(goal: OkrGoalEntity)

    @Delete
    suspend fun deleteOkrGoal(goal: OkrGoalEntity)

    @Query("SELECT * FROM avoid_items ORDER BY id DESC")
    fun observeAvoidItems(): Flow<List<AvoidItemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAvoidItem(item: AvoidItemEntity)

    @Delete
    suspend fun deleteAvoidItem(item: AvoidItemEntity)

    @Query("SELECT * FROM habits ORDER BY id ASC")
    fun observeHabits(): Flow<List<HabitEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHabit(habit: HabitEntity)

    @Delete
    suspend fun deleteHabit(habit: HabitEntity)

    @Query("SELECT * FROM woop_goals ORDER BY id DESC")
    fun observeWoops(): Flow<List<WoopGoalEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWoop(woop: WoopGoalEntity)

    @Delete
    suspend fun deleteWoop(woop: WoopGoalEntity)

    @Query("SELECT * FROM pre_mortems ORDER BY id DESC")
    fun observePreMortems(): Flow<List<PreMortemEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPreMortem(item: PreMortemEntity)

    @Delete
    suspend fun deletePreMortem(item: PreMortemEntity)

    @Query("SELECT * FROM kpt_retros ORDER BY id DESC LIMIT 12")
    fun observeKptRetros(): Flow<List<KptRetroEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertKptRetro(item: KptRetroEntity)

    @Query("SELECT * FROM energy_logs ORDER BY id DESC LIMIT 14")
    fun observeEnergyLogs(): Flow<List<EnergyLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEnergyLog(item: EnergyLogEntity)

    @Query("SELECT * FROM distractions ORDER BY id DESC")
    fun observeDistractions(): Flow<List<DistractionEntity>>

    @Insert
    suspend fun insertDistraction(item: DistractionEntity)

    @Delete
    suspend fun deleteDistraction(item: DistractionEntity)

    @Query("SELECT * FROM shutdown_logs ORDER BY id DESC LIMIT 28")
    fun observeShutdownLogs(): Flow<List<ShutdownLogEntity>>

    @Insert
    suspend fun insertShutdownLog(log: ShutdownLogEntity)

    @Query("DELETE FROM projects") suspend fun clearProjects()
    @Query("DELETE FROM task_templates") suspend fun clearTemplates()
    @Query("DELETE FROM tasks") suspend fun clearTasks()
    @Query("DELETE FROM okr_goals") suspend fun clearOkrGoals()
    @Query("DELETE FROM avoid_items") suspend fun clearAvoidItems()
    @Query("DELETE FROM habits") suspend fun clearHabits()
    @Query("DELETE FROM woop_goals") suspend fun clearWoops()
    @Query("DELETE FROM pre_mortems") suspend fun clearPreMortems()
    @Query("DELETE FROM kpt_retros") suspend fun clearKptRetros()
    @Query("DELETE FROM energy_logs") suspend fun clearEnergyLogs()
    @Query("DELETE FROM distractions") suspend fun clearDistractions()
    @Query("DELETE FROM shutdown_logs") suspend fun clearShutdownLogs()
}

@Database(
    entities = [
        ProjectEntity::class,
        TaskTemplateEntity::class,
        TaskEntity::class,
        OkrGoalEntity::class,
        AvoidItemEntity::class,
        HabitEntity::class,
        WoopGoalEntity::class,
        PreMortemEntity::class,
        KptRetroEntity::class,
        EnergyLogEntity::class,
        DistractionEntity::class,
        ShutdownLogEntity::class
    ],
    version = 10,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun plannerDao(): PlannerDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS projects (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        area TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        archived INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("ALTER TABLE tasks ADD COLUMN projectId INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE tasks ADD COLUMN isInbox INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN notes TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE tasks ADD COLUMN reminderEnabled INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN tags TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE tasks ADD COLUMN reminderLeadMinutes INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS task_templates (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        category TEXT NOT NULL,
                        estMinutes INTEGER NOT NULL,
                        subtasksRaw TEXT NOT NULL,
                        tags TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN workStartedAtMs INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "zamansaz_pro_v7_legends.db"
                )
                    .addMigrations(MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
