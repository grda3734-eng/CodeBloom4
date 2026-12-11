package com.example.data.agnes

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

class AgnesApiClient(
    private val baseUrl: String = BASE_URL
) {
    private val json = AgnesVideoCreateRequest.jsonFormatter
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        // Intentionally NO HttpLoggingInterceptor with headers to prevent leaking Bearer tokens in logs
        .build()

    /**
     * Validates the user's personal Agnes API key using a non-billable GET probe.
     * Never creates a paid video generation job during validation.
     */
    suspend fun validateApiKey(apiKey: String): AgnesKeyValidationResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext AgnesKeyValidationResult.Invalid(400, "API key cannot be empty.")
        }

        // Probe /agnesapi with a harmless synthetic ID to test gateway Bearer authentication
        val probeUrl = "$baseUrl/agnesapi".toHttpUrl().newBuilder()
            .addQueryParameter("video_id", "auth_validation_probe")
            .addQueryParameter("model_name", AgnesVideoModel.FLASH.id)
            .build()

        val request = Request.Builder()
            .url(probeUrl)
            .get()
            .header("Authorization", "Bearer $cleanKey")
            .header("Accept", "application/json")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                val lower = bodyStr.lowercase()
                return@withContext when {
                    response.code == 401 || response.code == 403 ||
                        "invalid api key" in lower || "unauthorized" in lower || "invalid_api_key" in lower -> {
                        AgnesKeyValidationResult.Invalid(
                            response.code,
                            extractMessage(bodyStr) ?: "Authentication rejected (HTTP ${response.code})."
                        )
                    }
                    response.isSuccessful -> {
                        AgnesKeyValidationResult.Valid(response.code, "Authenticated with Agnes API gateway.")
                    }
                    // A 400/404 for unknown video_id after passing auth means the Bearer token passed gateway auth
                    response.code in listOf(400, 404, 422) -> {
                        AgnesKeyValidationResult.Valid(
                            response.code,
                            "API key authenticated (probe task check HTTP ${response.code})."
                        )
                    }
                    else -> {
                        AgnesKeyValidationResult.Invalid(
                            response.code,
                            extractMessage(bodyStr) ?: "Unexpected response HTTP ${response.code}"
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            AgnesKeyValidationResult.NetworkError(e.localizedMessage ?: "Network error contacting Agnes API.")
        }
    }

    /**
     * Submits a video generation task via POST /v1/videos.
     * Validates request against documented model capabilities before sending.
     * NEVER retries automatically on SocketTimeoutException to avoid duplicate paid jobs.
     */
    suspend fun createVideo(
        apiKey: String,
        requestPayload: AgnesVideoCreateRequest
    ): AgnesCreateResult = withContext(Dispatchers.IO) {
        validateRequestAgainstCatalog(requestPayload)?.let { validationError ->
            return@withContext AgnesCreateResult.UnsupportedMedia(validationError)
        }

        val jsonBody = json.encodeToString(requestPayload)
        val request = Request.Builder()
            .url("$baseUrl/v1/videos")
            .post(jsonBody.toRequestBody(jsonMediaType))
            .header("Authorization", "Bearer ${apiKey.trim()}")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                return@withContext when {
                    response.code == 401 || response.code == 403 -> {
                        AgnesCreateResult.Unauthorized(
                            extractMessage(bodyStr) ?: "Invalid or unauthorized Agnes API key (HTTP ${response.code})."
                        )
                    }
                    response.code == 429 -> {
                        val retryAfter = response.header("Retry-After")?.toLongOrNull() ?: 15L
                        AgnesCreateResult.RateLimited(
                            retryAfterSeconds = retryAfter,
                            message = extractMessage(bodyStr) ?: "Rate limit exceeded (HTTP 429)."
                        )
                    }
                    response.code == 415 || response.code == 422 || response.code == 400 -> {
                        AgnesCreateResult.UnsupportedMedia(
                            extractMessage(bodyStr) ?: "Request rejected (HTTP ${response.code})."
                        )
                    }
                    !response.isSuccessful -> {
                        AgnesCreateResult.Error(
                            httpCode = response.code,
                            message = extractMessage(bodyStr) ?: "Video creation failed (HTTP ${response.code})."
                        )
                    }
                    else -> {
                        val parsed = runCatching {
                            json.decodeFromString<AgnesVideoCreateResponse>(bodyStr)
                        }.getOrNull()
                        val videoId = parsed?.resolvedVideoId()
                        if (videoId.isNullOrBlank()) {
                            AgnesCreateResult.Error(
                                response.code,
                                parsed?.error?.message ?: parsed?.message ?: "Response missing video_id."
                            )
                        } else {
                            AgnesCreateResult.Success(
                                videoId = videoId,
                                initialStatus = parsed.status ?: "queued"
                            )
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            // CRITICAL: Do NOT repeat POST after a timeout because it may create duplicate paid jobs
            AgnesCreateResult.TimeoutUncertain(
                "POST /v1/videos timed out. Do not blindly retry; verify generation history before resubmitting."
            )
        } catch (e: IOException) {
            AgnesCreateResult.Error(-1, e.localizedMessage ?: "Network error submitting video job.")
        }
    }

    /**
     * Polls generation job via GET /agnesapi?video_id={VIDEO_ID}&model_name={MODEL_ID}.
     */
    suspend fun pollVideoStatus(
        apiKey: String,
        videoId: String,
        modelId: String
    ): AgnesPollResult = withContext(Dispatchers.IO) {
        val url = "$baseUrl/agnesapi".toHttpUrl().newBuilder()
            .addQueryParameter("video_id", videoId)
            .addQueryParameter("model_name", modelId)
            .build()

        val request = Request.Builder()
            .url(url)
            .get()
            .header("Authorization", "Bearer ${apiKey.trim()}")
            .header("Accept", "application/json")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                return@withContext when {
                    response.code == 401 || response.code == 403 -> {
                        AgnesPollResult.Unauthorized(
                            extractMessage(bodyStr) ?: "Unauthorized while polling status."
                        )
                    }
                    response.code == 429 -> {
                        val retryAfter = response.header("Retry-After")?.toLongOrNull() ?: 10L
                        AgnesPollResult.RateLimited(
                            retryAfterSeconds = retryAfter,
                            message = extractMessage(bodyStr) ?: "Rate limited while polling (HTTP 429)."
                        )
                    }
                    !response.isSuccessful -> {
                        AgnesPollResult.Error(
                            httpCode = response.code,
                            message = extractMessage(bodyStr) ?: "Status poll failed (HTTP ${response.code})."
                        )
                    }
                    else -> {
                        val parsed = json.decodeFromString<AgnesVideoStatusResponse>(bodyStr)
                        AgnesPollResult.Status(
                            status = (parsed.status ?: "queued").lowercase(),
                            progress = parsed.progress,
                            url = parsed.resolvedUrl(),
                            errorMessage = parsed.error?.message ?: parsed.message
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            AgnesPollResult.Error(-1, e.localizedMessage ?: "Network error polling video status.")
        }
    }

    /**
     * Polls until terminal state ("completed" or "failed") with sensible intervals and exponential backoff on 429.
     */
    suspend fun awaitCompletion(
        apiKey: String,
        videoId: String,
        modelId: String,
        maxAttempts: Int = 90,
        onProgress: suspend (status: String, progress: Int?) -> Unit = { _, _ -> }
    ): AgnesPollResult {
        var intervalMs = 5_000L
        var consecutiveErrors = 0

        repeat(maxAttempts) {
            when (val res = pollVideoStatus(apiKey, videoId, modelId)) {
                is AgnesPollResult.Status -> {
                    consecutiveErrors = 0
                    onProgress(res.status, res.progress)
                    if (res.status == "completed" || res.status == "failed") {
                        return res
                    }
                    intervalMs = 5_000L
                }
                is AgnesPollResult.RateLimited -> {
                    consecutiveErrors++
                    val waitMs = maxOf(res.retryAfterSeconds * 1000L, intervalMs * 2)
                        .coerceAtMost(60_000L)
                    intervalMs = waitMs
                }
                is AgnesPollResult.Unauthorized -> return res
                is AgnesPollResult.Error -> {
                    consecutiveErrors++
                    if (res.httpCode in listOf(400, 404) || consecutiveErrors >= 6) {
                        return res
                    }
                    intervalMs = (intervalMs * 2).coerceAtMost(30_000L)
                }
            }
            delay(intervalMs)
        }
        return AgnesPollResult.Error(-2, "Polling exceeded maximum wait window.")
    }

    suspend fun downloadVideoToFile(url: String, destinationFile: File): Result<File> =
        withContext(Dispatchers.IO) {
            try {
                destinationFile.parentFile?.mkdirs()
                val request = Request.Builder().url(url).get().build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(
                            IOException("Download failed with HTTP ${response.code}")
                        )
                    }
                    val body = response.body
                        ?: return@withContext Result.failure(IOException("Empty video response body"))
                    FileOutputStream(destinationFile).use { out ->
                        body.byteStream().use { input ->
                            input.copyTo(out)
                        }
                    }
                }
                if (!destinationFile.exists() || destinationFile.length() == 0L) {
                    Result.failure(IOException("Downloaded file is empty"))
                } else {
                    Result.success(destinationFile)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun validateRequestAgainstCatalog(req: AgnesVideoCreateRequest): String? {
        val model = AgnesVideoModel.entries.firstOrNull { it.id == req.model }
            ?: return "Unsupported model '${req.model}'. Allowed: agnes-video-2.5-flash, agnes-video-2.5."
        if (req.prompt.isBlank()) return "Prompt cannot be blank."
        req.seconds?.let { sec ->
            if (sec !in AgnesCapabilities.supportedDurations) {
                return "Duration $sec s is not in documented durations ${AgnesCapabilities.supportedDurations}."
            }
        }
        req.size?.let { res ->
            if (res !in model.supportedResolutions) {
                return "Resolution '$res' is unsupported for ${model.displayName}. Allowed: ${model.supportedResolutions}."
            }
        }
        req.aspectRatio?.let { ratio ->
            if (ratio !in AgnesCapabilities.supportedAspectRatios) {
                return "Aspect ratio '$ratio' is unsupported."
            }
        }
        val imgCount = req.images?.size ?: 0
        if (imgCount > model.maxImages) {
            return "${model.displayName} supports up to ${model.maxImages} reference images (got $imgCount)."
        }
        val audioCount = req.audios?.size ?: 0
        if (audioCount > model.maxAudios) {
            return "${model.displayName} supports up to ${model.maxAudios} reference audio files (got $audioCount)."
        }
        val videoCount = req.videos?.size ?: 0
        if (!model.supportsVideoRef && videoCount > 0) {
            return "${model.displayName} does not support reference video inputs."
        }
        if (videoCount > model.maxVideos) {
            return "${model.displayName} currently allows at most ${model.maxVideos} reference video (got $videoCount)."
        }
        return null
    }

    /**
     * Generates a reference image via documented POST /v1/images/generations (agnes-image-2.5-flash).
     * Supports both `b64_json` and `url` OpenAI-compatible response items.
     */
    suspend fun generateImage(
        apiKey: String,
        prompt: String,
        aspectRatio: String = "16:9",
        sizeTier: String = "1K"
    ): AgnesImageResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext AgnesImageResult.Unauthorized("Agnes API key is missing.")
        }
        val reqPayload = AgnesImageCreateRequest(
            model = AgnesImageCreateRequest.AGNES_IMAGE_MODEL_ID,
            prompt = prompt.trim(),
            size = AgnesImageCreateRequest.mapAspectRatioAndSize(aspectRatio, sizeTier)
        )
        val jsonBody = json.encodeToString(reqPayload)
        val request = Request.Builder()
            .url("$baseUrl/v1/images/generations")
            .post(jsonBody.toRequestBody(jsonMediaType))
            .header("Authorization", "Bearer $cleanKey")
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                return@withContext when {
                    response.code == 401 || response.code == 403 -> {
                        AgnesImageResult.Unauthorized(
                            extractMessage(bodyStr) ?: "Unauthorized Agnes API key for image generation (HTTP ${response.code})."
                        )
                    }
                    response.code == 429 -> {
                        val retryAfter = response.header("Retry-After")?.toLongOrNull() ?: 15L
                        AgnesImageResult.RateLimited(
                            retryAfterSeconds = retryAfter,
                            message = extractMessage(bodyStr) ?: "Rate limit exceeded (HTTP 429)."
                        )
                    }
                    !response.isSuccessful -> {
                        AgnesImageResult.Error(
                            httpCode = response.code,
                            message = extractMessage(bodyStr) ?: "Agnes image generation failed (HTTP ${response.code})."
                        )
                    }
                    else -> {
                        val parsed = runCatching {
                            json.decodeFromString<AgnesImageCreateResponse>(bodyStr)
                        }.getOrNull()
                        val item = parsed?.data?.firstOrNull()
                        when {
                            !item?.b64Json.isNullOrBlank() -> {
                                val bytes = decodeBase64Flexible(item!!.b64Json!!)
                                AgnesImageResult.Success(bytes)
                            }
                            !item?.url.isNullOrBlank() -> {
                                val imgReq = Request.Builder().url(item!!.url!!).get().build()
                                client.newCall(imgReq).execute().use { dlResp ->
                                    if (!dlResp.isSuccessful) {
                                        AgnesImageResult.Error(dlResp.code, "Failed to download generated image (HTTP ${dlResp.code}).")
                                    } else {
                                        val bytes = dlResp.body?.bytes()
                                        if (bytes == null || bytes.isEmpty()) {
                                            AgnesImageResult.Error(-1, "Downloaded image body was empty.")
                                        } else {
                                            AgnesImageResult.Success(bytes)
                                        }
                                    }
                                }
                            }
                            else -> AgnesImageResult.Error(
                                response.code,
                                parsed?.error?.message ?: parsed?.message ?: "Agnes image response contained neither url nor b64_json."
                            )
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            AgnesImageResult.Error(-1, e.localizedMessage ?: "Network error during Agnes image generation.")
        }
    }

    private fun decodeBase64Flexible(b64: String): ByteArray {
        val pure = b64.substringAfter("base64,", b64).trim()
        return try {
            android.util.Base64.decode(pure, android.util.Base64.DEFAULT)
        } catch (_: Throwable) {
            java.util.Base64.getMimeDecoder().decode(pure)
        }
    }

    private fun extractMessage(body: String): String? {
        if (body.isBlank()) return null
        val parsed = runCatching { json.decodeFromString<AgnesVideoCreateResponse>(body) }.getOrNull()
        return parsed?.error?.message ?: parsed?.message ?: body.take(220)
    }

    companion object {
        const val BASE_URL = "https://apihub.agnes-ai.com"
    }
}
