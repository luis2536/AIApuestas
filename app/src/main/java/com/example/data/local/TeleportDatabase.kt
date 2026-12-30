package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions ORDER BY created_at DESC")
    fun observeAll(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions WHERE id = :sessionId LIMIT 1")
    suspend fun findById(sessionId: String): SessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(session: SessionEntity)

    @Query("UPDATE sessions SET current_bankroll = :bankroll, status = :status, updated_at = :updatedAt WHERE id = :sessionId")
    suspend fun updateBankrollAndStatus(sessionId: String, bankroll: Double, status: String, updatedAt: String)
}

@Dao
interface RoiDao {
    @Query("SELECT * FROM roi_calibrations WHERE profile_name = :profile ORDER BY roi_key ASC")
    fun observeByProfile(profile: String = "default"): Flow<List<RoiCalibrationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rois: List<RoiCalibrationEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(roi: RoiCalibrationEntity)
}

@Dao
interface FrameDetectionDao {
    @Query("SELECT * FROM frame_detections WHERE session_id = :sessionId ORDER BY captured_at DESC LIMIT 60")
    fun observeBySession(sessionId: String): Flow<List<FrameDetectionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(detection: FrameDetectionEntity)

    @Query("DELETE FROM frame_detections WHERE session_id = :sessionId")
    suspend fun clearBySession(sessionId: String)
}

@Dao
interface RoundDao {
    @Query("SELECT * FROM rounds WHERE session_id = :sessionId ORDER BY round_index ASC")
    fun observeBySession(sessionId: String): Flow<List<RoundEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(round: RoundEntity)

    @Query("DELETE FROM rounds WHERE session_id = :sessionId")
    suspend fun clearBySession(sessionId: String)
}

@Dao
interface ContractDao {
    @Query("SELECT * FROM secolai_johnson_contracts ORDER BY created_at DESC")
    fun observeAll(): Flow<List<SecolaiContractEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contract: SecolaiContractEntity)
}

@Dao
interface DeliveryDao {
    @Query("SELECT * FROM connector_deliveries ORDER BY created_at DESC LIMIT 50")
    fun observeRecent(): Flow<List<ConnectorDeliveryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(delivery: ConnectorDeliveryEntity)
}

@Dao
interface NeuroDao {
    @Query("SELECT * FROM neuro_memory WHERE id = 'primary' LIMIT 1")
    fun observePrimary(): Flow<NeuroMemoryEntity?>

    @Query("SELECT * FROM neuro_memory WHERE id = 'primary' LIMIT 1")
    suspend fun getPrimary(): NeuroMemoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: NeuroMemoryEntity)

    @Query("DELETE FROM neuro_memory")
    suspend fun clearAll()
}

@Dao
interface AgentSignalDao {
    @Query("SELECT * FROM agent_signals ORDER BY created_at DESC LIMIT 40")
    fun observeRecent(): Flow<List<AgentSignalEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(signal: AgentSignalEntity)

    @Query("DELETE FROM agent_signals WHERE session_id = :sessionId")
    suspend fun clearBySession(sessionId: String)

    @Query("DELETE FROM agent_signals")
    suspend fun clearAll()
}

@Database(
    entities = [
        SessionEntity::class,
        RoiCalibrationEntity::class,
        FrameDetectionEntity::class,
        RoundEntity::class,
        SecolaiContractEntity::class,
        ConnectorDeliveryEntity::class,
        NeuroMemoryEntity::class,
        AgentSignalEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
abstract class TeleportDatabase : RoomDatabase() {
    abstract fun sessionDao(): SessionDao
    abstract fun roiDao(): RoiDao
    abstract fun frameDetectionDao(): FrameDetectionDao
    abstract fun roundDao(): RoundDao
    abstract fun contractDao(): ContractDao
    abstract fun deliveryDao(): DeliveryDao
    abstract fun neuroDao(): NeuroDao
    abstract fun agentSignalDao(): AgentSignalDao

    companion object {
        @Volatile
        private var instance: TeleportDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS neuro_memory (
                        id TEXT NOT NULL PRIMARY KEY,
                        level INTEGER NOT NULL,
                        level_title TEXT NOT NULL,
                        experience_points INTEGER NOT NULL,
                        next_level_xp INTEGER NOT NULL,
                        samples_learned INTEGER NOT NULL,
                        rounds_learned INTEGER NOT NULL,
                        visual_accuracy_pct REAL NOT NULL,
                        ema_bad_ratio REAL NOT NULL,
                        ema_safe_ratio REAL NOT NULL,
                        beta_alpha_json TEXT NOT NULL,
                        beta_beta_json TEXT NOT NULL,
                        rng_uniformity_z REAL NOT NULL,
                        rng_fairness_label TEXT NOT NULL,
                        tilt_risk_score INTEGER NOT NULL,
                        dominant_intent TEXT NOT NULL,
                        calmness_label TEXT NOT NULL,
                        updated_at TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS agent_signals (
                        id TEXT NOT NULL PRIMARY KEY,
                        session_id TEXT,
                        title TEXT NOT NULL,
                        detail TEXT NOT NULL,
                        severity TEXT NOT NULL,
                        intent TEXT NOT NULL,
                        phase TEXT NOT NULL,
                        confidence REAL NOT NULL,
                        action_advice TEXT NOT NULL,
                        created_at TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
            }
        }

        fun getInstance(context: Context): TeleportDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    TeleportDatabase::class.java,
                    "teleport_telemetry.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
    }
}
