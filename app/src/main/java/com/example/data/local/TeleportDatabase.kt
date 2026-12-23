package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions ORDER BY created_at DESC")
    fun observeAll(): Flow<List<SessionEntity>>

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
}

@Dao
interface RoundDao {
    @Query("SELECT * FROM rounds WHERE session_id = :sessionId ORDER BY round_index ASC")
    fun observeBySession(sessionId: String): Flow<List<RoundEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(round: RoundEntity)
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

@Database(
    entities = [
        SessionEntity::class,
        RoiCalibrationEntity::class,
        FrameDetectionEntity::class,
        RoundEntity::class,
        SecolaiContractEntity::class,
        ConnectorDeliveryEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class TeleportDatabase : RoomDatabase() {
    abstract fun sessionDao(): SessionDao
    abstract fun roiDao(): RoiDao
    abstract fun frameDetectionDao(): FrameDetectionDao
    abstract fun roundDao(): RoundDao
    abstract fun contractDao(): ContractDao
    abstract fun deliveryDao(): DeliveryDao

    companion object {
        @Volatile
        private var instance: TeleportDatabase? = null

        fun getInstance(context: Context): TeleportDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    TeleportDatabase::class.java,
                    "teleport_telemetry.db",
                ).build().also { instance = it }
            }
    }
}
