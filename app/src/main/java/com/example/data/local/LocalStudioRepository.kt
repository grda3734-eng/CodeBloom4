package com.example.data.local

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class LocalStudioRepository(private val dao: StudioLocalDao) {

    constructor(context: Context) : this(StudioLocalDatabase.getInstance(context).studioLocalDao())

    fun observeConnectionSettings(userId: String = LOCAL_WORKSPACE_ID): Flow<AgnesConnectionDoc?> =
        dao.observeConnectionMeta(userId).map { it?.toModel() }

    suspend fun saveConnectionStatus(
        userId: String = LOCAL_WORKSPACE_ID,
        connected: Boolean,
        keyHint: String,
        preferredModel: String,
        validationStatus: String
    ): Result<Unit> = runCatchingSuspend {
        val now = System.currentTimeMillis()
        val existing = dao.getConnectionMeta(userId)
        dao.upsertConnectionMeta(
            LocalConnectionMetaEntity(
                userId = userId,
                connected = connected,
                keyHint = keyHint,
                preferredModel = preferredModel,
                validationStatus = validationStatus,
                lastValidatedAtMs = if (connected) now else existing?.lastValidatedAtMs,
                createdAtMs = existing?.createdAtMs ?: now,
                updatedAtMs = now
            )
        )
    }

    fun observeProjects(userId: String = LOCAL_WORKSPACE_ID): Flow<List<StudioProjectDoc>> =
        dao.observeProjects(userId).map { list -> list.map { it.toModel() } }

    fun observeScenes(projectId: String): Flow<List<ProjectSceneDoc>> =
        dao.observeScenes(projectId).map { list -> list.map { it.toModel() } }

    fun observeGenerations(userId: String = LOCAL_WORKSPACE_ID): Flow<List<GenerationRecordDoc>> =
        dao.observeGenerations(userId).map { list -> list.map { it.toModel() } }

    suspend fun createProjectWithScenes(
        project: StudioProjectDoc,
        scenes: List<ProjectSceneDoc>,
        userId: String = LOCAL_WORKSPACE_ID
    ): Result<String> = runCatchingSuspend {
        val now = System.currentTimeMillis()
        val projectId = project.id.ifBlank { UUID.randomUUID().toString() }
        val projectEntity = project.copy(
            id = projectId,
            userId = userId,
            createdAtMs = now,
            updatedAtMs = now
        ).toEntity()
        val sceneEntities = scenes.mapIndexed { idx, scene ->
            scene.copy(
                id = scene.id.ifBlank { "scene_${idx + 1}_${UUID.randomUUID().toString().take(8)}" },
                userId = userId,
                projectId = projectId,
                orderIndex = idx.toLong(),
                createdAtMs = now,
                updatedAtMs = now
            ).toEntity()
        }
        dao.insertProjectWithScenes(projectEntity, sceneEntities)
        projectId
    }

    suspend fun updateProject(
        projectId: String,
        transform: (LocalProjectEntity) -> LocalProjectEntity
    ): Result<Unit> = runCatchingSuspend {
        val existing = dao.getProjectById(projectId) ?: return@runCatchingSuspend
        dao.upsertProject(transform(existing).copy(updatedAtMs = System.currentTimeMillis()))
    }

    suspend fun updateScene(
        sceneId: String,
        transform: (LocalSceneEntity) -> LocalSceneEntity
    ): Result<Unit> = runCatchingSuspend {
        val existing = dao.getSceneById(sceneId) ?: return@runCatchingSuspend
        dao.upsertScene(transform(existing).copy(updatedAtMs = System.currentTimeMillis()))
    }

    suspend fun reorderScenes(
        sceneAId: String,
        orderA: Long,
        sceneBId: String,
        orderB: Long
    ): Result<Unit> = runCatchingSuspend {
        dao.swapSceneOrder(sceneAId, orderA, sceneBId, orderB, System.currentTimeMillis())
    }

    suspend fun deleteProject(projectId: String): Result<Unit> = runCatchingSuspend {
        dao.deleteProjectAndData(projectId)
    }

    suspend fun createGenerationRecord(
        record: GenerationRecordDoc,
        userId: String = LOCAL_WORKSPACE_ID
    ): Result<String> = runCatchingSuspend {
        val now = System.currentTimeMillis()
        val genId = record.id.ifBlank { UUID.randomUUID().toString() }
        dao.upsertGenerationRecord(
            record.copy(
                id = genId,
                userId = userId,
                createdAtMs = now,
                updatedAtMs = now
            ).toEntity()
        )
        genId
    }

    suspend fun updateGenerationRecord(
        generationId: String,
        transform: (LocalGenerationRecordEntity) -> LocalGenerationRecordEntity
    ): Result<Unit> = runCatchingSuspend {
        val existing = dao.getGenerationById(generationId) ?: return@runCatchingSuspend
        dao.upsertGenerationRecord(transform(existing).copy(updatedAtMs = System.currentTimeMillis()))
    }

    suspend fun getProjectAndScenes(projectId: String): Result<Pair<StudioProjectDoc, List<ProjectSceneDoc>>> =
        runCatchingSuspend {
            val project = dao.getProjectById(projectId)?.toModel()
                ?: error("Project not found in local database")
            val scenes = dao.getScenesForProject(projectId).map { it.toModel() }
            project to scenes
        }

    private suspend inline fun <T> runCatchingSuspend(crossinline block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

private fun LocalConnectionMetaEntity.toModel() = AgnesConnectionDoc(
    id = userId,
    userId = userId,
    connected = connected,
    keyHint = keyHint,
    preferredModel = preferredModel,
    validationStatus = validationStatus,
    lastValidatedAtMs = lastValidatedAtMs,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs
)

private fun StudioProjectDoc.toEntity() = LocalProjectEntity(
    id = id,
    userId = userId,
    title = title,
    projectType = projectType,
    model = model,
    aspectRatio = aspectRatio,
    resolution = resolution,
    targetDurationSec = targetDurationSec,
    sceneCount = sceneCount,
    completedScenes = completedScenes,
    status = status,
    continuityCharacters = continuityCharacters,
    continuityClothing = continuityClothing,
    continuityEnvironment = continuityEnvironment,
    continuityTimeOfDay = continuityTimeOfDay,
    continuityLighting = continuityLighting,
    continuityVisualStyle = continuityVisualStyle,
    continuityCameraStyle = continuityCameraStyle,
    exportedVideoUri = exportedVideoUri,
    lastError = lastError,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs
)

private fun LocalProjectEntity.toModel() = StudioProjectDoc(
    id = id,
    userId = userId,
    title = title,
    projectType = projectType,
    model = model,
    aspectRatio = aspectRatio,
    resolution = resolution,
    targetDurationSec = targetDurationSec,
    sceneCount = sceneCount,
    completedScenes = completedScenes,
    status = status,
    continuityCharacters = continuityCharacters,
    continuityClothing = continuityClothing,
    continuityEnvironment = continuityEnvironment,
    continuityTimeOfDay = continuityTimeOfDay,
    continuityLighting = continuityLighting,
    continuityVisualStyle = continuityVisualStyle,
    continuityCameraStyle = continuityCameraStyle,
    exportedVideoUri = exportedVideoUri,
    lastError = lastError,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs
)

private fun ProjectSceneDoc.toEntity() = LocalSceneEntity(
    id = id,
    userId = userId,
    projectId = projectId,
    orderIndex = orderIndex,
    durationSec = durationSec,
    mode = mode,
    prompt = prompt,
    cameraInstruction = cameraInstruction,
    lightingInstruction = lightingInstruction,
    sceneObjective = sceneObjective,
    sceneSummary = sceneSummary,
    status = status,
    agnesVideoId = agnesVideoId,
    resultUrl = resultUrl,
    localVideoPath = localVideoPath,
    firstFramePath = firstFramePath,
    lastFramePath = lastFramePath,
    sourceFrameSceneId = sourceFrameSceneId,
    progress = progress,
    trimStartMs = trimStartMs,
    trimEndMs = trimEndMs,
    subtitleText = subtitleText,
    errorMessage = errorMessage,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs
)

private fun LocalSceneEntity.toModel() = ProjectSceneDoc(
    id = id,
    userId = userId,
    projectId = projectId,
    orderIndex = orderIndex,
    durationSec = durationSec,
    mode = mode,
    prompt = prompt,
    cameraInstruction = cameraInstruction,
    lightingInstruction = lightingInstruction,
    sceneObjective = sceneObjective,
    sceneSummary = sceneSummary,
    status = status,
    agnesVideoId = agnesVideoId,
    resultUrl = resultUrl,
    localVideoPath = localVideoPath,
    firstFramePath = firstFramePath,
    lastFramePath = lastFramePath,
    sourceFrameSceneId = sourceFrameSceneId,
    progress = progress,
    trimStartMs = trimStartMs,
    trimEndMs = trimEndMs,
    subtitleText = subtitleText,
    errorMessage = errorMessage,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs
)

private fun GenerationRecordDoc.toEntity() = LocalGenerationRecordEntity(
    id = id,
    userId = userId,
    projectId = projectId,
    sceneId = sceneId,
    model = model,
    mode = mode,
    prompt = prompt,
    seconds = seconds,
    size = size,
    aspectRatio = aspectRatio,
    seed = seed,
    agnesVideoId = agnesVideoId,
    status = status,
    progress = progress,
    resultUrl = resultUrl,
    localFilePath = localFilePath,
    thumbnailPath = thumbnailPath,
    errorMessage = errorMessage,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs
)

private fun LocalGenerationRecordEntity.toModel() = GenerationRecordDoc(
    id = id,
    userId = userId,
    projectId = projectId,
    sceneId = sceneId,
    model = model,
    mode = mode,
    prompt = prompt,
    seconds = seconds,
    size = size,
    aspectRatio = aspectRatio,
    seed = seed,
    agnesVideoId = agnesVideoId,
    status = status,
    progress = progress,
    resultUrl = resultUrl,
    localFilePath = localFilePath,
    thumbnailPath = thumbnailPath,
    errorMessage = errorMessage,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs
)
