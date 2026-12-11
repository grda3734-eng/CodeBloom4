package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "local_media_assets")
data class LocalMediaAssetEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val kind: String,
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val width: Int?,
    val height: Int?,
    val durationMs: Long?,
    val localCachedPath: String?,
    val externalUrl: String?,
    val createdAtMs: Long
)

@Entity(tableName = "orchestration_checkpoints")
data class OrchestrationCheckpointEntity(
    @PrimaryKey val projectId: String,
    val userId: String,
    val stateLabel: String,
    val activeSceneId: String?,
    val activeSceneIndex: Int,
    val totalScenes: Int,
    val workRequestId: String?,
    val lastMessage: String,
    val updatedAtMs: Long
)

@Dao
interface StudioLocalDao {
    @Query("SELECT * FROM local_media_assets WHERE userId = :userId ORDER BY createdAtMs DESC")
    fun observeAssets(userId: String): Flow<List<LocalMediaAssetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAsset(asset: LocalMediaAssetEntity)

    @Query("DELETE FROM local_media_assets WHERE id = :id")
    suspend fun deleteAsset(id: String)

    @Query("SELECT * FROM orchestration_checkpoints WHERE userId = :userId ORDER BY updatedAtMs DESC")
    fun observeCheckpoints(userId: String): Flow<List<OrchestrationCheckpointEntity>>

    @Query("SELECT * FROM orchestration_checkpoints WHERE projectId = :projectId LIMIT 1")
    suspend fun getCheckpoint(projectId: String): OrchestrationCheckpointEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheckpoint(checkpoint: OrchestrationCheckpointEntity)
}

@Database(
    entities = [LocalMediaAssetEntity::class, OrchestrationCheckpointEntity::class],
    version = 1,
    exportSchema = false
)
abstract class StudioLocalDatabase : RoomDatabase() {
    abstract fun studioLocalDao(): StudioLocalDao

    companion object {
        @Volatile
        private var instance: StudioLocalDatabase? = null

        fun getInstance(context: Context): StudioLocalDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    StudioLocalDatabase::class.java,
                    "agnes_studio_local.db"
                ).build().also { instance = it }
            }
        }
    }
}
