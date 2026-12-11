package com.example.data.agnes

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class AgnesVideoModel(
    val id: String,
    val displayName: String,
    val supportedResolutions: List<String>,
    val maxImages: Int,
    val maxAudios: Int,
    val maxVideos: Int,
    val supportsVideoRef: Boolean
) {
    FLASH(
        id = "agnes-video-2.5-flash",
        displayName = "Agnes 2.5 Flash",
        supportedResolutions = listOf("720P"),
        maxImages = 5,
        maxAudios = 3,
        maxVideos = 0,
        supportsVideoRef = false
    ),
    STANDARD(
        id = "agnes-video-2.5",
        displayName = "Agnes 2.5 Standard",
        supportedResolutions = listOf("720P", "1080P", "1K", "2K"),
        maxImages = 8,
        maxAudios = 3,
        maxVideos = 1,
        supportsVideoRef = true
    );

    companion object {
        fun fromId(id: String?): AgnesVideoModel =
            entries.firstOrNull { it.id == id } ?: FLASH
    }
}

enum class AgnesGenerationMode(val apiValue: String, val label: String) {
    TEXT("text", "Text to Video"),
    IMG2VIDEO("img2video", "Image to Video"),
    KEYFRAME("keyframe", "First & Last Frame"),
    REFERENCE("reference", "Multimodal Reference");

    companion object {
        fun fromApi(value: String?): AgnesGenerationMode =
            entries.firstOrNull { it.apiValue == value } ?: TEXT
    }
}

enum class AgnesAspectRatio(val apiValue: String) {
    RATIO_16_9("16:9"),
    RATIO_9_16("9:16"),
    RATIO_1_1("1:1"),
    RATIO_4_3("4:3"),
    RATIO_3_4("3:4"),
    RATIO_21_9("21:9");

    companion object {
        val supportedValues: List<String> = entries.map { it.apiValue }
    }
}

object AgnesCapabilities {
    val supportedDurations: List<Int> = listOf(4, 5, 6, 8, 10, 12)
    val supportedAspectRatios: List<String> = AgnesAspectRatio.supportedValues
    val supportedImageMimeTypes: Set<String> = setOf("image/jpeg", "image/jpg", "image/png", "image/webp")
    val supportedAudioMimeTypes: Set<String> = setOf("audio/mpeg", "audio/mp3", "audio/wav", "audio/x-wav", "audio/aac", "audio/mp4", "audio/ogg")
    val supportedVideoMimeTypes: Set<String> = setOf("video/mp4", "video/quicktime", "video/webm")
}

/**
 * Documented Agnes POST /v1/videos request payload.
 * Contains ONLY the 13 officially documented fields.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class AgnesVideoCreateRequest(
    val model: String,
    val prompt: String,
    val mode: String? = null,
    val seconds: Int? = null,
    val size: String? = null,
    @SerialName("aspect_ratio")
    val aspectRatio: String? = null,
    val seed: Long? = null,
    @SerialName("first_frame")
    val firstFrame: String? = null,
    @SerialName("last_frame")
    val lastFrame: String? = null,
    val images: List<String>? = null,
    val audios: List<String>? = null,
    val videos: List<String>? = null,
    val n: Int? = 1
) {
    companion object {
        val jsonFormatter: Json = Json {
            encodeDefaults = true
            explicitNulls = false
            ignoreUnknownKeys = true
        }
    }
}

@Serializable
data class AgnesVideoCreateResponse(
    @SerialName("video_id")
    val videoId: String? = null,
    val id: String? = null,
    val status: String? = null,
    val message: String? = null,
    val error: AgnesErrorDetail? = null
) {
    fun resolvedVideoId(): String? = videoId?.takeIf { it.isNotBlank() } ?: id?.takeIf { it.isNotBlank() }
}

@Serializable
data class AgnesVideoStatusResponse(
    @SerialName("video_id")
    val videoId: String? = null,
    val status: String? = null,
    val progress: Int? = null,
    val url: String? = null,
    @SerialName("video_url")
    val videoUrl: String? = null,
    val message: String? = null,
    val error: AgnesErrorDetail? = null
) {
    fun resolvedUrl(): String? = url?.takeIf { it.isNotBlank() } ?: videoUrl?.takeIf { it.isNotBlank() }
}

@Serializable
data class AgnesErrorDetail(
    val message: String? = null,
    val type: String? = null,
    val code: String? = null
)

sealed interface AgnesCreateResult {
    data class Success(val videoId: String, val initialStatus: String) : AgnesCreateResult
    data class Unauthorized(val message: String) : AgnesCreateResult
    data class RateLimited(val retryAfterSeconds: Long, val message: String) : AgnesCreateResult
    data class UnsupportedMedia(val message: String) : AgnesCreateResult
    data class TimeoutUncertain(val message: String) : AgnesCreateResult
    data class Error(val httpCode: Int, val message: String) : AgnesCreateResult
}

sealed interface AgnesPollResult {
    data class Status(
        val status: String,
        val progress: Int?,
        val url: String?,
        val errorMessage: String?
    ) : AgnesPollResult

    data class Unauthorized(val message: String) : AgnesPollResult
    data class RateLimited(val retryAfterSeconds: Long, val message: String) : AgnesPollResult
    data class Error(val httpCode: Int, val message: String) : AgnesPollResult
}

sealed interface AgnesKeyValidationResult {
    data class Valid(val httpCode: Int, val detail: String) : AgnesKeyValidationResult
    data class Invalid(val httpCode: Int, val message: String) : AgnesKeyValidationResult
    data class NetworkError(val message: String) : AgnesKeyValidationResult
}

@Serializable
data class AgnesImageCreateRequest(
    val model: String = AGNES_IMAGE_MODEL_ID,
    val prompt: String,
    val size: String = "1024x1024"
) {
    companion object {
        const val AGNES_IMAGE_MODEL_ID = "agnes-image-2.5-flash"

        fun mapAspectRatioAndSize(aspectRatio: String, targetTier: String): String {
            val highRes = targetTier.equals("2K", ignoreCase = true) || targetTier.equals("4K", ignoreCase = true)
            return when (aspectRatio) {
                "16:9" -> if (highRes) "1792x1024" else "1344x768"
                "9:16" -> if (highRes) "1024x1792" else "768x1344"
                "4:3" -> if (highRes) "1536x1152" else "1152x864"
                "3:4" -> if (highRes) "1152x1536" else "864x1152"
                else -> if (highRes) "1536x1536" else "1024x1024"
            }
        }
    }
}

@Serializable
data class AgnesImageDataItem(
    val url: String? = null,
    @SerialName("b64_json")
    val b64Json: String? = null
)

@Serializable
data class AgnesImageCreateResponse(
    val data: List<AgnesImageDataItem> = emptyList(),
    val message: String? = null,
    val error: AgnesErrorDetail? = null
)

sealed interface AgnesImageResult {
    data class Success(val imageBytes: ByteArray) : AgnesImageResult
    data class Unauthorized(val message: String) : AgnesImageResult
    data class RateLimited(val retryAfterSeconds: Long, val message: String) : AgnesImageResult
    data class Error(val httpCode: Int, val message: String) : AgnesImageResult
}

