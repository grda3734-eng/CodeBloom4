package com.example.data.firebase

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class StudioFirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun isSafeId(id: String): Boolean =
        id.length in 1..128 && id.matches(Regex("^[a-zA-Z0-9_\\-]+$"))

    fun observeConnectionSettings(userId: String): Flow<AgnesConnectionDoc?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Mismatched userId" }
        val docRef = db.collection("users").document(uid)
            .collection("settings").document(AGNES_SETTING_DOC_ID)
        emitAll(
            docRef.snapshots()
                .map { snap ->
                    snap.toObject(
                        AgnesConnectionDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val fsErr = unwrapFirestoreError(error)
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.GET, docRef.path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveConnectionStatus(
        connected: Boolean,
        keyHint: String,
        preferredModel: String,
        validationStatus: String
    ): Result<Unit> {
        var path = "users/unknown/settings/$AGNES_SETTING_DOC_ID"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("settings").document(AGNES_SETTING_DOC_ID)
            path = docRef.path
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "connected" to connected,
                    "keyHint" to keyHint.take(24),
                    "preferredModel" to preferredModel,
                    "validationStatus" to validationStatus,
                    "lastValidatedAt" to if (validationStatus == "VALIDATED") FieldValue.serverTimestamp() else null,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            } else {
                val updatePayload = mutableMapOf<String, Any>(
                    "connected" to connected,
                    "keyHint" to keyHint.take(24),
                    "preferredModel" to preferredModel,
                    "validationStatus" to validationStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (validationStatus == "VALIDATED") {
                    updatePayload["lastValidatedAt"] = FieldValue.serverTimestamp()
                }
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeProjects(userId: String): Flow<List<StudioProjectDoc>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Mismatched userId" }
        val colPath = "users/$uid/projects"
        emitAll(
            db.collection("users").document(uid).collection("projects")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        StudioProjectDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val fsErr = unwrapFirestoreError(error)
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, colPath)
                    }
                    throw error
                }
        )
    }

    fun observeScenes(userId: String, projectId: String): Flow<List<ProjectSceneDoc>> = flow {
        val uid = requireUserId()
        check(uid == userId && isSafeId(projectId)) { "Invalid project scope" }
        val colPath = "users/$uid/projects/$projectId/scenes"
        emitAll(
            db.collection("users").document(uid).collection("projects")
                .document(projectId).collection("scenes")
                .orderBy("orderIndex", Query.Direction.ASCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        ProjectSceneDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val fsErr = unwrapFirestoreError(error)
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, colPath)
                    }
                    throw error
                }
        )
    }

    fun observeGenerations(userId: String): Flow<List<GenerationRecordDoc>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Mismatched userId" }
        val colPath = "users/$uid/generations"
        emitAll(
            db.collection("users").document(uid).collection("generations")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snap ->
                    snap.toObjects(
                        GenerationRecordDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val fsErr = unwrapFirestoreError(error)
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, colPath)
                    }
                    throw error
                }
        )
    }

    suspend fun createProjectWithScenes(
        project: StudioProjectDoc,
        scenes: List<ProjectSceneDoc>
    ): Result<String> {
        var path = "users/unknown/projects"
        return try {
            val uid = requireUserId()
            val projectId = project.id.takeIf { isSafeId(it) } ?: "proj_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val projectRef = db.collection("users").document(uid).collection("projects").document(projectId)
            path = projectRef.path

            val safeTitle = project.title.trim().take(120).ifBlank { "Untitled Studio Project" }
            val projectPayload = mapOf(
                "userId" to uid,
                "title" to safeTitle,
                "projectType" to project.projectType,
                "model" to project.model,
                "aspectRatio" to project.aspectRatio,
                "resolution" to project.resolution,
                "targetDurationSec" to project.targetDurationSec.coerceIn(4L, 3600L),
                "sceneCount" to scenes.size.coerceIn(1, 100).toLong(),
                "completedScenes" to project.completedScenes.coerceIn(0L, 100L),
                "status" to project.status,
                "continuityCharacters" to project.continuityCharacters.take(1000),
                "continuityClothing" to project.continuityClothing.take(500),
                "continuityEnvironment" to project.continuityEnvironment.take(500),
                "continuityTimeOfDay" to project.continuityTimeOfDay.take(100),
                "continuityLighting" to project.continuityLighting.take(300),
                "continuityVisualStyle" to project.continuityVisualStyle.take(300),
                "continuityCameraStyle" to project.continuityCameraStyle.take(300),
                "exportedVideoUri" to project.exportedVideoUri?.take(1000),
                "lastError" to project.lastError?.take(500),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            projectRef.set(projectPayload).await()

            val batch = db.batch()
            scenes.forEachIndexed { idx, scene ->
                val sceneId = scene.id.takeIf { isSafeId(it) } ?: "scene_${idx}_${UUID.randomUUID().toString().replace("-", "").take(8)}"
                val sceneRef = projectRef.collection("scenes").document(sceneId)
                val scenePayload = mapOf(
                    "userId" to uid,
                    "projectId" to projectId,
                    "orderIndex" to idx.toLong(),
                    "durationSec" to scene.durationSec.coerceIn(4L, 12L),
                    "mode" to scene.mode,
                    "prompt" to scene.prompt.trim().take(4000).ifBlank { "Cinematic scene ${idx + 1}" },
                    "cameraInstruction" to scene.cameraInstruction.take(500),
                    "lightingInstruction" to scene.lightingInstruction.take(500),
                    "sceneObjective" to scene.sceneObjective.take(1000),
                    "sceneSummary" to scene.sceneSummary.take(1000),
                    "status" to scene.status,
                    "agnesVideoId" to scene.agnesVideoId?.take(200),
                    "resultUrl" to scene.resultUrl?.take(2000),
                    "localVideoPath" to scene.localVideoPath?.take(1000),
                    "firstFramePath" to scene.firstFramePath?.take(1000),
                    "lastFramePath" to scene.lastFramePath?.take(1000),
                    "sourceFrameSceneId" to scene.sourceFrameSceneId?.take(128),
                    "progress" to scene.progress.coerceIn(0L, 100L),
                    "trimStartMs" to scene.trimStartMs.coerceIn(0L, 60000L),
                    "trimEndMs" to scene.trimEndMs.coerceIn(0L, 60000L),
                    "subtitleText" to scene.subtitleText?.take(500),
                    "errorMessage" to scene.errorMessage?.take(500),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                batch.set(sceneRef, scenePayload)
            }
            batch.commit().await()
            Result.success(projectId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateProjectFields(
        projectId: String,
        fields: Map<String, Any?>
    ): Result<Unit> {
        var path = "users/unknown/projects/$projectId"
        return try {
            val uid = requireUserId()
            require(isSafeId(projectId)) { "Invalid projectId" }
            val docRef = db.collection("users").document(uid).collection("projects").document(projectId)
            path = docRef.path
            val safeFields = fields.filterValues { it != null }.toMutableMap()
            safeFields["updatedAt"] = FieldValue.serverTimestamp()
            docRef.update(safeFields).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateSceneFields(
        projectId: String,
        sceneId: String,
        fields: Map<String, Any?>
    ): Result<Unit> {
        var path = "users/unknown/projects/$projectId/scenes/$sceneId"
        return try {
            val uid = requireUserId()
            require(isSafeId(projectId) && isSafeId(sceneId)) { "Invalid scene reference" }
            val docRef = db.collection("users").document(uid).collection("projects")
                .document(projectId).collection("scenes").document(sceneId)
            path = docRef.path
            val safeFields = fields.filterValues { it != null }.toMutableMap()
            safeFields["updatedAt"] = FieldValue.serverTimestamp()
            docRef.update(safeFields).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteProject(projectId: String): Result<Unit> {
        var path = "users/unknown/projects/$projectId"
        return try {
            val uid = requireUserId()
            require(isSafeId(projectId)) { "Invalid projectId" }
            val projRef = db.collection("users").document(uid).collection("projects").document(projectId)
            path = projRef.path
            val scenesSnap = projRef.collection("scenes").get().await()
            val batch = db.batch()
            scenesSnap.documents.forEach { batch.delete(it.reference) }
            batch.delete(projRef)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun createGenerationRecord(record: GenerationRecordDoc): Result<String> {
        var path = "users/unknown/generations"
        return try {
            val uid = requireUserId()
            val genId = record.id.takeIf { isSafeId(it) } ?: "gen_${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val docRef = db.collection("users").document(uid).collection("generations").document(genId)
            path = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "projectId" to record.projectId?.takeIf { isSafeId(it) },
                "sceneId" to record.sceneId?.takeIf { isSafeId(it) },
                "model" to record.model.take(100),
                "mode" to record.mode,
                "prompt" to record.prompt.trim().take(4000).ifBlank { "Video generation" },
                "seconds" to record.seconds.coerceIn(4L, 12L),
                "size" to record.size.take(20),
                "aspectRatio" to record.aspectRatio,
                "seed" to record.seed,
                "agnesVideoId" to record.agnesVideoId?.take(200),
                "status" to record.status,
                "progress" to record.progress.coerceIn(0L, 100L),
                "resultUrl" to record.resultUrl?.take(2000),
                "localFilePath" to record.localFilePath?.take(1000),
                "thumbnailPath" to record.thumbnailPath?.take(1000),
                "errorMessage" to record.errorMessage?.take(500),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            Result.success(genId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateGenerationRecord(
        generationId: String,
        fields: Map<String, Any?>
    ): Result<Unit> {
        var path = "users/unknown/generations/$generationId"
        return try {
            val uid = requireUserId()
            require(isSafeId(generationId)) { "Invalid generationId" }
            val docRef = db.collection("users").document(uid).collection("generations").document(generationId)
            path = docRef.path
            val safeFields = fields.filterValues { it != null }.toMutableMap()
            safeFields["updatedAt"] = FieldValue.serverTimestamp()
            docRef.update(safeFields).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun getProjectAndScenes(projectId: String): Result<Pair<StudioProjectDoc, List<ProjectSceneDoc>>> {
        var path = "users/unknown/projects/$projectId"
        return try {
            val uid = requireUserId()
            require(isSafeId(projectId)) { "Invalid projectId" }
            val projRef = db.collection("users").document(uid).collection("projects").document(projectId)
            path = projRef.path
            val projSnap = projRef.get().await()
            val proj = projSnap.toObject(
                StudioProjectDoc::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: error("Project $projectId not found")
            val scenes = projRef.collection("scenes")
                .orderBy("orderIndex", Query.Direction.ASCENDING)
                .get()
                .await()
                .toObjects(
                    ProjectSceneDoc::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            Result.success(proj to scenes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    private fun unwrapFirestoreError(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    companion object {
        const val AGNES_SETTING_DOC_ID = "agnes_connection"
    }
}
