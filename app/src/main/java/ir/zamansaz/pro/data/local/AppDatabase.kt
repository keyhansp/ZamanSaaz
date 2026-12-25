package ir.zamansaz.pro.data.local

import android.content.Context
import androidx.room.*
import ir.zamansaz.pro.data.model.*
import kotlinx.coroutines.flow.Flow

@Dao
interface PlannerDao {
    @Query("SELECT * FROM tasks ORDER BY completed ASC, isMIT DESC, id DESC")
    fun observeTasks(): Flow<List<TaskEntity>>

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

    // Full clean slate wipe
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
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun plannerDao(): PlannerDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "zamansaz_pro_v7_legends.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
