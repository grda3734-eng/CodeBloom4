package com.example.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.R
import com.example.data.agnes.AgnesApiClient
import com.example.data.agnes.AgnesCreateResult
import com.example.data.agnes.AgnesGenerationMode
import com.example.data.agnes.AgnesPollResult
import com.example.data.agnes.AgnesVideoCreateRequest
import com.example.data.firebase.GenerationRecordDoc
import com.example.data.firebase.ProjectSceneDoc
import com.example.data.firebase.StudioFirestoreRepository
import com.example.data.firebase.StudioProjectDoc
import com.example.data.local.OrchestrationCheckpointEntity
import com.example.data.local.StudioLocalDatabase
import com.example.media.MediaAssetManager
import com.example.security.SecureApiKeyManager
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import java.io.File
import java.util.concurrent.TimeUnit

class LongVideoOrchestratorWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val db = FirebaseFirestore.getInstance(
        appContext.getString(R.string.firestore_database_id)
    )
    private val firestoreRepo = StudioFirestoreRepository(db)
    private val localDao = StudioLocalDatabase.getInstance(appContext).studioLocalDao()
    private val keyManager = SecureApiKeyManager(appContext)
    private val agnesClient = AgnesApiClient()
    private val mediaManager = MediaAssetManager(appContext)

    override suspend fun doWork(): Result {
        val projectId = inputData.getString(KEY_PROJECT_ID) ?: return Result.failure()
        val expectedUid = inputData.getString(KEY_USER_ID) ?: return Result.failure()
        val targetSceneId = inputData.getString(KEY_SINGLE_SCENE_ID)

        val currentUid = Firebase.auth.currentUser?.uid
        if (currentUid == null || currentUid != expectedUid) {
            updateCheckpoint(projectId, expectedUid, "AUTH_REQUIRED", null, 0, 1, "Google Sign-In required to resume.")
            return Result.failure()
        }

        val apiKey = keyManager.getDecryptedKey(currentUid)
        if (apiKey.isNullOrBlank()) {
            firestoreRepo.updateProjectFields(
                projectId,
                mapOf("status" to "FAILED", "lastError" to "Agnes API key not configured.")
            )
            return Result.failure()
        }

        val loaded = firestoreRepo.getProjectAndScenes(projectId).getOrElse { err ->
            updateCheckpoint(projectId, currentUid, "LOAD_FAILED", null, 0, 1, err.localizedMessage ?: "Load failed")
            return Result.retry()
        }

        val project = loaded.first
        val scenes = loaded.second.sortedBy { it.orderIndex }

        if (project.status == "PAUSED" || project.status == "CANCELLED") {
            return Result.success()
        }

        firestoreRepo.updateProjectFields(
            projectId,
            mapOf("status" to "RUNNING", "lastError" to null)
        )

        var previousLastFramePath: String? = null
        var previousSummary = ""
        var completedCount = 0

        for ((index, scene) in scenes.withIndex()) {
            if (isStopped) {
                firestoreRepo.updateProjectFields(projectId, mapOf("status" to "PAUSED"))
                return Result.success()
            }

            // Reload project status between scenes to honor Pause / Cancel
            val freshProject = firestoreRepo.getProjectAndScenes(projectId).getOrNull()?.first
            if (freshProject?.status == "PAUSED" || freshProject?.status == "CANCELLED") {
                updateCheckpoint(projectId, currentUid, freshProject.status, scene.id, index, scenes.size, "Paused by user")
                return Result.success()
            }

            if (targetSceneId != null && scene.id != targetSceneId) {
                if (scene.status == "COMPLETED" && !scene.lastFramePath.isNullOrBlank()) {
                    previousLastFramePath = scene.lastFramePath
                    previousSummary = scene.sceneSummary.ifBlank { scene.prompt }
                    completedCount++
                }
                continue
            }

            if (scene.status == "COMPLETED" && !scene.localVideoPath.isNullOrBlank() && File(scene.localVideoPath).exists()) {
                previousLastFramePath = scene.lastFramePath
                previousSummary = scene.sceneSummary.ifBlank { scene.prompt }
                completedCount++
                continue
            }

            updateCheckpoint(
                projectId,
                currentUid,
                "PROCESSING_SCENE",
                scene.id,
                index,
                scenes.size,
                "Producing scene ${index + 1}/${scenes.size}..."
            )
            setProgress(
                workDataOf(
                    KEY_PROGRESS_SCENE_INDEX to index,
                    KEY_PROGRESS_TOTAL_SCENES to scenes.size,
                    KEY_PROGRESS_STAGE to "Generating scene ${index + 1}"
                )
            )

            val sceneOutcome = processSingleScene(
                project = project,
                scene = scene,
                sceneIndex = index,
                totalScenes = scenes.size,
                apiKey = apiKey,
                inheritedFirstFramePath = previousLastFramePath,
                previousSummary = previousSummary
            )

            if (sceneOutcome.isFailure) {
                val msg = sceneOutcome.exceptionOrNull()?.localizedMessage ?: "Scene ${index + 1} failed"
                firestoreRepo.updateSceneFields(
                    projectId,
                    scene.id,
                    mapOf("status" to "FAILED", "errorMessage" to msg.take(480))
                )
                firestoreRepo.updateProjectFields(
                    projectId,
                    mapOf(
                        "status" to "FAILED",
                        "completedScenes" to completedCount.toLong(),
                        "lastError" to "Scene ${index + 1}: ${msg.take(400)}"
                    )
                )
                updateCheckpoint(projectId, currentUid, "FAILED", scene.id, index, scenes.size, msg)
                return Result.failure()
            }

            val updatedScene = sceneOutcome.getOrThrow()
            previousLastFramePath = updatedScene.lastFramePath
            previousSummary = updatedScene.sceneSummary.ifBlank { updatedScene.prompt }
            completedCount++

            firestoreRepo.updateProjectFields(
                projectId,
                mapOf("completedScenes" to completedCount.toLong())
            )
        }

        val allNowCompleted = firestoreRepo.getProjectAndScenes(projectId).getOrNull()?.second
            ?.count { it.status == "COMPLETED" } ?: completedCount

        firestoreRepo.updateProjectFields(
            projectId,
            mapOf(
                "completedScenes" to allNowCompleted.toLong(),
                "status" to if (allNowCompleted >= scenes.size) "COMPLETED" else "DRAFT",
                "lastError" to null
            )
        )
        updateCheckpoint(
            projectId,
            currentUid,
            if (allNowCompleted >= scenes.size) "COMPLETED" else "PARTIAL",
            null,
            allNowCompleted,
            scenes.size,
            "Production finished ($allNowCompleted/${scenes.size} scenes ready)."
        )
        return Result.success()
    }

    private suspend fun processSingleScene(
        project: StudioProjectDoc,
        scene: ProjectSceneDoc,
        sceneIndex: Int,
        totalScenes: Int,
        apiKey: String,
        inheritedFirstFramePath: String?,
        previousSummary: String
    ): kotlin.Result<ProjectSceneDoc> {
        return try {
            val effectiveFirstFramePath = scene.firstFramePath ?: inheritedFirstFramePath
            val effectiveMode = when {
                !effectiveFirstFramePath.isNullOrBlank() && !scene.lastFramePath.isNullOrBlank() ->
                    AgnesGenerationMode.KEYFRAME.apiValue
                !effectiveFirstFramePath.isNullOrBlank() ->
                    AgnesGenerationMode.IMG2VIDEO.apiValue
                else -> scene.mode
            }

            val enrichedPrompt = buildContinuityPrompt(project, scene, previousSummary)

            // Resume polling if an agnesVideoId was already returned before interruption!
            var videoId = scene.agnesVideoId?.takeIf {
                it.isNotBlank() && scene.status in listOf("QUEUED", "IN_PROGRESS", "DOWNLOADING", "VALIDATING")
            }

            if (videoId == null) {
                val firstFrameInput = effectiveFirstFramePath?.let { path ->
                    mediaManager.encodeImageToDataUri(path).getOrNull()
                }
                val lastFrameInput = if (effectiveMode == AgnesGenerationMode.KEYFRAME.apiValue) {
                    scene.lastFramePath?.let { path ->
                        mediaManager.encodeImageToDataUri(path).getOrNull()
                    }
                } else null

                val req = AgnesVideoCreateRequest(
                    model = project.model,
                    prompt = enrichedPrompt,
                    mode = effectiveMode,
                    seconds = scene.durationSec.toInt(),
                    size = project.resolution,
                    aspectRatio = project.aspectRatio,
                    firstFrame = firstFrameInput,
                    lastFrame = lastFrameInput,
                    n = 1
                )

                firestoreRepo.updateSceneFields(
                    project.id,
                    scene.id,
                    mapOf(
                        "status" to "QUEUED",
                        "mode" to effectiveMode,
                        "firstFramePath" to effectiveFirstFramePath,
                        "errorMessage" to null,
                        "progress" to 5L
                    )
                )

                when (val created = agnesClient.createVideo(apiKey, req)) {
                    is AgnesCreateResult.Success -> {
                        videoId = created.videoId
                        firestoreRepo.updateSceneFields(
                            project.id,
                            scene.id,
                            mapOf("agnesVideoId" to videoId, "status" to "IN_PROGRESS")
                        )
                        firestoreRepo.createGenerationRecord(
                            GenerationRecordDoc(
                                projectId = project.id,
                                sceneId = scene.id,
                                model = project.model,
                                mode = effectiveMode,
                                prompt = enrichedPrompt,
                                seconds = scene.durationSec,
                                size = project.resolution,
                                aspectRatio = project.aspectRatio,
                                agnesVideoId = videoId,
                                status = "queued",
                                progress = 5L
                            )
                        )
                    }
                    is AgnesCreateResult.Unauthorized -> return kotlin.Result.failure(IllegalStateException(created.message))
                    is AgnesCreateResult.RateLimited -> return kotlin.Result.failure(IllegalStateException(created.message))
                    is AgnesCreateResult.UnsupportedMedia -> return kotlin.Result.failure(IllegalArgumentException(created.message))
                    is AgnesCreateResult.TimeoutUncertain -> return kotlin.Result.failure(IllegalStateException(created.message))
                    is AgnesCreateResult.Error -> return kotlin.Result.failure(IllegalStateException(created.message))
                }
            }

            // Poll until completion
            val pollResult = agnesClient.awaitCompletion(
                apiKey = apiKey,
                videoId = videoId,
                modelId = project.model,
                onProgress = { status, progress ->
                    val mappedStatus = if (status == "in_progress") "IN_PROGRESS" else "QUEUED"
                    firestoreRepo.updateSceneFields(
                        project.id,
                        scene.id,
                        mapOf(
                            "status" to mappedStatus,
                            "progress" to (progress ?: 20).toLong().coerceIn(0L, 95L)
                        )
                    )
                }
            )

            val resultUrl = when (pollResult) {
                is AgnesPollResult.Status -> {
                    if (pollResult.status == "completed" && !pollResult.url.isNullOrBlank()) {
                        pollResult.url
                    } else {
                        return kotlin.Result.failure(
                            IllegalStateException(pollResult.errorMessage ?: "Generation ended with status '${pollResult.status}'")
                        )
                    }
                }
                is AgnesPollResult.Unauthorized -> return kotlin.Result.failure(IllegalStateException(pollResult.message))
                is AgnesPollResult.RateLimited -> return kotlin.Result.failure(IllegalStateException(pollResult.message))
                is AgnesPollResult.Error -> return kotlin.Result.failure(IllegalStateException(pollResult.message))
            }

            firestoreRepo.updateSceneFields(
                project.id,
                scene.id,
                mapOf("status" to "DOWNLOADING", "resultUrl" to resultUrl, "progress" to 92L)
            )
            updateCheckpoint(
                project.id,
                project.userId,
                "DOWNLOADING",
                scene.id,
                sceneIndex,
                totalScenes,
                "Downloading scene ${sceneIndex + 1} clip..."
            )

            val localClip = File(mediaManager.projectDir(project.id), "scenes/${scene.id}.mp4")
            agnesClient.downloadVideoToFile(resultUrl, localClip).getOrElse { err ->
                return kotlin.Result.failure(err)
            }

            firestoreRepo.updateSceneFields(
                project.id,
                scene.id,
                mapOf("status" to "VALIDATING", "progress" to 96L)
            )
            val inspection = mediaManager.inspectLocalVideoFile(localClip, project.id, scene.id)
            if (!inspection.isReadable) {
                return kotlin.Result.failure(
                    IllegalStateException(inspection.failureReason ?: "Downloaded video failed quality inspection")
                )
            }

            firestoreRepo.updateSceneFields(
                project.id,
                scene.id,
                mapOf(
                    "status" to "COMPLETED",
                    "localVideoPath" to localClip.absolutePath,
                    "firstFramePath" to (scene.firstFramePath ?: inspection.firstFramePath),
                    "lastFramePath" to inspection.lastFramePath,
                    "trimStartMs" to 0L,
                    "trimEndMs" to inspection.durationMs,
                    "progress" to 100L,
                    "errorMessage" to if (inspection.hasBlankFrameWarning) "Warning: detected near-black boundary frame" else null
                )
            )

            kotlin.Result.success(
                scene.copy(
                    status = "COMPLETED",
                    localVideoPath = localClip.absolutePath,
                    lastFramePath = inspection.lastFramePath,
                    trimEndMs = inspection.durationMs
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            kotlin.Result.failure(e)
        }
    }

    private fun buildContinuityPrompt(
        project: StudioProjectDoc,
        scene: ProjectSceneDoc,
        previousSummary: String
    ): String {
        val parts = mutableListOf<String>()
        if (project.continuityVisualStyle.isNotBlank()) parts.add("Visual style: ${project.continuityVisualStyle}")
        if (project.continuityCharacters.isNotBlank()) parts.add("Characters: ${project.continuityCharacters}")
        if (project.continuityClothing.isNotBlank()) parts.add("Clothing: ${project.continuityClothing}")
        if (project.continuityEnvironment.isNotBlank()) parts.add("Setting: ${project.continuityEnvironment}")
        if (project.continuityTimeOfDay.isNotBlank() || project.continuityLighting.isNotBlank()) {
            parts.add("Lighting/Time: ${project.continuityTimeOfDay} ${scene.lightingInstruction.ifBlank { project.continuityLighting }}".trim())
        }
        if (scene.cameraInstruction.isNotBlank()) parts.add("Camera: ${scene.cameraInstruction}")
        if (previousSummary.isNotBlank()) parts.add("Continuing seamlessly after: $previousSummary")
        parts.add(scene.prompt)
        return parts.joinToString(". ").take(3800)
    }

    private suspend fun updateCheckpoint(
        projectId: String,
        userId: String,
        state: String,
        sceneId: String?,
        sceneIndex: Int,
        totalScenes: Int,
        message: String
    ) {
        localDao.upsertCheckpoint(
            OrchestrationCheckpointEntity(
                projectId = projectId,
                userId = userId,
                stateLabel = state,
                activeSceneId = sceneId,
                activeSceneIndex = sceneIndex,
                totalScenes = totalScenes,
                workRequestId = id.toString(),
                lastMessage = message,
                updatedAtMs = System.currentTimeMillis()
            )
        )
    }

    companion object {
        const val KEY_PROJECT_ID = "project_id"
        const val KEY_USER_ID = "user_id"
        const val KEY_SINGLE_SCENE_ID = "single_scene_id"
        const val KEY_PROGRESS_SCENE_INDEX = "progress_scene_index"
        const val KEY_PROGRESS_TOTAL_SCENES = "progress_total_scenes"
        const val KEY_PROGRESS_STAGE = "progress_stage"

        fun enqueueProjectProduction(
            context: Context,
            projectId: String,
            userId: String,
            singleSceneId: String? = null
        ) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val data = workDataOf(
                KEY_PROJECT_ID to projectId,
                KEY_USER_ID to userId,
                KEY_SINGLE_SCENE_ID to singleSceneId
            )

            val request = OneTimeWorkRequestBuilder<LongVideoOrchestratorWorker>()
                .setConstraints(constraints)
                .setInputData(data)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .addTag("project_$projectId")
                .build()

            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(
                    "produce_$projectId",
                    ExistingWorkPolicy.REPLACE,
                    request
                )
        }

        fun cancelProjectProduction(context: Context, projectId: String) {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork("produce_$projectId")
        }
    }
}
