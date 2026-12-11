package com.example.data.firebase

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class AgnesConnectionDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val connected: Boolean = false,
    val keyHint: String = "",
    val preferredModel: String = "agnes-video-2.5-flash",
    val validationStatus: String = "DISCONNECTED",
    val lastValidatedAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StudioProjectDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val projectType: String = "LONG_VIDEO",
    val model: String = "agnes-video-2.5-flash",
    val aspectRatio: String = "16:9",
    val resolution: String = "720P",
    val targetDurationSec: Long = 30L,
    val sceneCount: Long = 3L,
    val completedScenes: Long = 0L,
    val status: String = "DRAFT",
    val continuityCharacters: String = "",
    val continuityClothing: String = "",
    val continuityEnvironment: String = "",
    val continuityTimeOfDay: String = "",
    val continuityLighting: String = "",
    val continuityVisualStyle: String = "",
    val continuityCameraStyle: String = "",
    val exportedVideoUri: String? = null,
    val lastError: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ProjectSceneDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val orderIndex: Long = 0L,
    val durationSec: Long = 5L,
    val mode: String = "text",
    val prompt: String = "",
    val cameraInstruction: String = "",
    val lightingInstruction: String = "",
    val sceneObjective: String = "",
    val sceneSummary: String = "",
    val status: String = "PENDING",
    val agnesVideoId: String? = null,
    val resultUrl: String? = null,
    val localVideoPath: String? = null,
    val firstFramePath: String? = null,
    val lastFramePath: String? = null,
    val sourceFrameSceneId: String? = null,
    val progress: Long = 0L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val subtitleText: String? = null,
    val errorMessage: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class GenerationRecordDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String? = null,
    val sceneId: String? = null,
    val model: String = "agnes-video-2.5-flash",
    val mode: String = "text",
    val prompt: String = "",
    val seconds: Long = 5L,
    val size: String = "720P",
    val aspectRatio: String = "16:9",
    val seed: Long? = null,
    val agnesVideoId: String? = null,
    val status: String = "queued",
    val progress: Long = 0L,
    val resultUrl: String? = null,
    val localFilePath: String? = null,
    val thumbnailPath: String? = null,
    val errorMessage: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
