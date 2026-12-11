package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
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

@Entity(tableName = "local_connection_meta")
data class LocalConnectionMetaEntity(
    @PrimaryKey val userId: String,
    val connected: Boolean,
    val keyHint: String,
    val preferredModel: String,
    val validationStatus: String,
    val lastValidatedAtMs: Long?,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(
    tableName = "local_projects",
    indices = [Index(value = ["userId", "updatedAtMs"])]
)
data class LocalProjectEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val title: String,
    val projectType: String,
    val model: String,
    val aspectRatio: String,
    val resolution: String,
    val targetDurationSec: Long,
    val sceneCount: Long,
    val completedScenes: Long,
    val status: String,
    val continuityCharacters: String,
    val continuityClothing: String,
    val continuityEnvironment: String,
    val continuityTimeOfDay: String,
    val continuityLighting: String,
    val continuityVisualStyle: String,
    val continuityCameraStyle: String,
    val exportedVideoUri: String?,
    val lastError: String?,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(
    tableName = "local_scenes",
    foreignKeys = [
        ForeignKey(
            entity = LocalProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["projectId", "orderIndex"])]
)
data class LocalSceneEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val projectId: String,
    val orderIndex: Long,
    val durationSec: Long,
    val mode: String,
    val prompt: String,
    val cameraInstruction: String,
    val lightingInstruction: String,
    val sceneObjective: String,
    val sceneSummary: String,
    val status: String,
    val agnesVideoId: String?,
    val resultUrl: String?,
    val localVideoPath: String?,
    val firstFramePath: String?,
    val lastFramePath: String?,
    val sourceFrameSceneId: String?,
    val progress: Long,
    val trimStartMs: Long,
    val trimEndMs: Long,
    val subtitleText: String?,
    val errorMessage: String?,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(
    tableName = "local_generation_records",
    indices = [Index(value = ["userId", "createdAtMs"])]
)
data class LocalGenerationRecordEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val projectId: String?,
    val sceneId: String?,
    val model: String,
    val mode: String,
    val prompt: String,
    val seconds: Long,
    val size: String,
    val aspectRatio: String,
    val seed: Long?,
    val agnesVideoId: String?,
    val status: String,
    val progress: Long,
    val resultUrl: String?,
    val localFilePath: String?,
    val thumbnailPath: String?,
    val errorMessage: String?,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Dao
interface StudioLocalDao {
    // Media Vault
    @Query("SELECT * FROM local_media_assets WHERE userId = :userId ORDER BY createdAtMs DESC")
    fun observeAssets(userId: String): Flow<List<LocalMediaAssetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAsset(asset: LocalMediaAssetEntity)

    @Query("DELETE FROM local_media_assets WHERE id = :id")
    suspend fun deleteAsset(id: String)

    // Orchestration Checkpoints
    @Query("SELECT * FROM orchestration_checkpoints WHERE userId = :userId ORDER BY updatedAtMs DESC")
    fun observeCheckpoints(userId: String): Flow<List<OrchestrationCheckpointEntity>>

    @Query("SELECT * FROM orchestration_checkpoints WHERE projectId = :projectId LIMIT 1")
    suspend fun getCheckpoint(projectId: String): OrchestrationCheckpointEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheckpoint(checkpoint: OrchestrationCheckpointEntity)

    @Query("DELETE FROM orchestration_checkpoints WHERE projectId = :projectId")
    suspend fun deleteCheckpoint(projectId: String)

    // Connection Metadata
    @Query("SELECT * FROM local_connection_meta WHERE userId = :userId LIMIT 1")
    fun observeConnectionMeta(userId: String): Flow<LocalConnectionMetaEntity?>

    @Query("SELECT * FROM local_connection_meta WHERE userId = :userId LIMIT 1")
    suspend fun getConnectionMeta(userId: String): LocalConnectionMetaEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConnectionMeta(meta: LocalConnectionMetaEntity)

    // Projects
    @Query("SELECT * FROM local_projects WHERE userId = :userId ORDER BY updatedAtMs DESC")
    fun observeProjects(userId: String): Flow<List<LocalProjectEntity>>

    @Query("SELECT * FROM local_projects WHERE id = :projectId LIMIT 1")
    suspend fun getProjectById(projectId: String): LocalProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProject(project: LocalProjectEntity)

    @Query("DELETE FROM local_projects WHERE id = :projectId")
    suspend fun deleteProjectById(projectId: String)

    // Scenes
    @Query("SELECT * FROM local_scenes WHERE projectId = :projectId ORDER BY orderIndex ASC")
    fun observeScenes(projectId: String): Flow<List<LocalSceneEntity>>

    @Query("SELECT * FROM local_scenes WHERE projectId = :projectId ORDER BY orderIndex ASC")
    suspend fun getScenesForProject(projectId: String): List<LocalSceneEntity>

    @Query("SELECT * FROM local_scenes WHERE id = :sceneId LIMIT 1")
    suspend fun getSceneById(sceneId: String): LocalSceneEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertScene(scene: LocalSceneEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertScenes(scenes: List<LocalSceneEntity>)

    @Transaction
    suspend fun insertProjectWithScenes(project: LocalProjectEntity, scenes: List<LocalSceneEntity>) {
        upsertProject(project)
        upsertScenes(scenes)
    }

    @Transaction
    suspend fun deleteProjectAndData(projectId: String) {
        deleteCheckpoint(projectId)
        deleteProjectById(projectId)
    }

    @Transaction
    suspend fun swapSceneOrder(sceneAId: String, orderA: Long, sceneBId: String, orderB: Long, nowMs: Long) {
        val a = getSceneById(sceneAId)
        val b = getSceneById(sceneBId)
        if (a != null && b != null) {
            upsertScene(a.copy(orderIndex = orderB, updatedAtMs = nowMs))
            upsertScene(b.copy(orderIndex = orderA, updatedAtMs = nowMs))
        }
    }

    // Generation History Records
    @Query("SELECT * FROM local_generation_records WHERE userId = :userId ORDER BY createdAtMs DESC LIMIT 100")
    fun observeGenerations(userId: String): Flow<List<LocalGenerationRecordEntity>>

    @Query("SELECT * FROM local_generation_records WHERE id = :id LIMIT 1")
    suspend fun getGenerationById(id: String): LocalGenerationRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGenerationRecord(record: LocalGenerationRecordEntity)
}

@Database(
    entities = [
        LocalMediaAssetEntity::class,
        OrchestrationCheckpointEntity::class,
        LocalConnectionMetaEntity::class,
        LocalProjectEntity::class,
        LocalSceneEntity::class,
        LocalGenerationRecordEntity::class
    ],
    version = 2,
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
                )
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
