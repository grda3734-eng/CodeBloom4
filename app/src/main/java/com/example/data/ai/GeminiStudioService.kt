package com.example.data.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class StoryboardSceneDraft(
    val orderIndex: Int,
    val durationSec: Int,
    val prompt: String,
    val cameraInstruction: String,
    val lightingInstruction: String,
    val sceneObjective: String,
    val sceneSummary: String,
    val subtitleText: String
)

data class ProjectContinuityContext(
    val characters: String = "",
    val clothing: String = "",
    val environment: String = "",
    val timeOfDay: String = "",
    val lighting: String = "",
    val visualStyle: String = "",
    val cameraStyle: String = ""
)

enum class StudioImageSize(val label: String) {
    SIZE_1K("1K"),
    SIZE_2K("2K"),
    SIZE_4K("4K")
}

enum class ImageGenerationProvider {
    GEMINI,
    AGNES
}

enum class GeminiTtsVoice(val voiceName: String) {
    KORE("Kore"),
    PUCK("Puck"),
    AOEDE("Aoede"),
    CHARON("Charon"),
    FENRIR("Fenrir")
}

sealed interface GeminiKeyValidationResult {
    data class Valid(val httpCode: Int, val detail: String) : GeminiKeyValidationResult
    data class Invalid(val httpCode: Int, val message: String) : GeminiKeyValidationResult
    data class NetworkError(val message: String) : GeminiKeyValidationResult
}

class MissingGeminiKeyException : IllegalStateException(
    "Google Gemini API key is not configured. Add your Gemini API key in Settings to use this AI feature."
)

/**
 * Pure backendless Gemini REST API client (`https://generativelanguage.googleapis.com/v1beta`).
 * Uses the user's own encrypted Gemini API key stored locally via Android Keystore — zero Firebase
 * server dependency, zero App Check failure risk, and works standalone in any APK.
 */
class GeminiStudioService(
    private val baseUrl: String = DEFAULT_BASE_URL
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        // Intentionally NO HttpLoggingInterceptor so x-goog-api-key headers are never logged
        .build()

    /**
     * Validates a Gemini API key using the free, non-billable GET /v1beta/models endpoint.
     */
    suspend fun validateApiKey(apiKey: String): GeminiKeyValidationResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext GeminiKeyValidationResult.Invalid(400, "Gemini API key cannot be empty.")
        }

        val request = Request.Builder()
            .url("$baseUrl/v1beta/models?pageSize=5")
            .get()
            .header("x-goog-api-key", cleanKey)
            .header("Accept", "application/json")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                return@withContext when {
                    response.isSuccessful -> {
                        GeminiKeyValidationResult.Valid(
                            response.code,
                            "Authenticated with Google Gemini API (Text, Image & Audio TTS ready)."
                        )
                    }
                    response.code in listOf(400, 401, 403) -> {
                        GeminiKeyValidationResult.Invalid(
                            response.code,
                            extractGoogleErrorMessage(bodyStr) ?: "Gemini API key rejected (HTTP ${response.code})."
                        )
                    }
                    else -> {
                        GeminiKeyValidationResult.Invalid(
                            response.code,
                            extractGoogleErrorMessage(bodyStr) ?: "Unexpected Gemini response HTTP ${response.code}."
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            GeminiKeyValidationResult.NetworkError(e.localizedMessage ?: "Network error contacting Gemini API.")
        }
    }

    suspend fun enhancePrompt(
        apiKey: String?,
        rawPrompt: String,
        modeLabel: String,
        onStreamChunk: (String) -> Unit = {}
    ): Result<String> {
        val cleanKey = apiKey?.trim().orEmpty()
        if (cleanKey.isBlank()) return Result.failure(MissingGeminiKeyException())

        return try {
            val instruction = """
                Rewrite and elevate this user prompt for an AI video generator in '$modeLabel' mode.
                Keep it concise (under 90 words), richly visual, specifying subject action, camera motion, lighting, and atmosphere.
                Output ONLY the final prompt text with no quotes or preamble.
                User idea: $rawPrompt
            """.trimIndent()

            val payload = buildJsonObject {
                put(
                    "systemInstruction",
                    buildJsonObject {
                        put(
                            "parts",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put(
                                            "text",
                                            "You are an expert film director and AI cinematography prompt engineer. Write vivid, concrete, physically grounded visual scene descriptions."
                                        )
                                    }
                                )
                            }
                        )
                    }
                )
                put(
                    "contents",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("role", "user")
                                put(
                                    "parts",
                                    buildJsonArray {
                                        add(buildJsonObject { put("text", instruction) })
                                    }
                                )
                            }
                        )
                    }
                )
            }

            val responseJson = callWithFallback(
                apiKey = cleanKey,
                models = listOf(PRIMARY_TEXT_MODEL, FALLBACK_TEXT_MODEL),
                payload = payload,
                timeoutMs = 35_000L
            )
            val text = extractTextFromResponse(responseJson).trim()
            if (text.isBlank()) {
                Result.failure(IllegalStateException("Gemini returned an empty prompt response."))
            } else {
                onStreamChunk(text)
                Result.success(text)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("enhancePrompt failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateStoryboard(
        apiKey: String?,
        title: String,
        concept: String,
        sceneDurations: List<Int>,
        continuity: ProjectContinuityContext
    ): Result<List<StoryboardSceneDraft>> {
        val cleanKey = apiKey?.trim().orEmpty()
        if (cleanKey.isBlank()) return Result.failure(MissingGeminiKeyException())

        return try {
            val promptText = """
                Create a ${sceneDurations.size}-scene continuous video production storyboard for "$title".
                Story concept: $concept
                Scene durations (seconds): ${sceneDurations.joinToString(", ")}
                Established continuity bible:
                - Characters: ${continuity.characters.ifBlank { "Unspecified" }}
                - Clothing: ${continuity.clothing.ifBlank { "Unspecified" }}
                - Environment: ${continuity.environment.ifBlank { "Unspecified" }}
                - Time of Day: ${continuity.timeOfDay.ifBlank { "Unspecified" }}
                - Lighting: ${continuity.lighting.ifBlank { "Cinematic" }}
                - Visual Style: ${continuity.visualStyle.ifBlank { "Photorealistic cinema" }}
                - Camera Style: ${continuity.cameraStyle.ifBlank { "Smooth tracking" }}

                Rules:
                1. Produce exactly ${sceneDurations.size} scenes in the "scenes" array.
                2. Each scene must clearly advance the story after the previous scene ends, preserving visual continuity without repeating identical actions.
                3. Keep each prompt self-contained, vivid, and ready for a 4-12 second video generation call.
            """.trimIndent()

            val schemaJson = buildJsonObject {
                put("type", "OBJECT")
                put(
                    "properties",
                    buildJsonObject {
                        put(
                            "scenes",
                            buildJsonObject {
                                put("type", "ARRAY")
                                put(
                                    "items",
                                    buildJsonObject {
                                        put("type", "OBJECT")
                                        put(
                                            "properties",
                                            buildJsonObject {
                                                put("prompt", buildJsonObject { put("type", "STRING") })
                                                put("cameraInstruction", buildJsonObject { put("type", "STRING") })
                                                put("lightingInstruction", buildJsonObject { put("type", "STRING") })
                                                put("sceneObjective", buildJsonObject { put("type", "STRING") })
                                                put("sceneSummary", buildJsonObject { put("type", "STRING") })
                                                put("subtitleText", buildJsonObject { put("type", "STRING") })
                                            }
                                        )
                                        put(
                                            "required",
                                            buildJsonArray {
                                                add(kotlinx.serialization.json.JsonPrimitive("prompt"))
                                                add(kotlinx.serialization.json.JsonPrimitive("cameraInstruction"))
                                                add(kotlinx.serialization.json.JsonPrimitive("lightingInstruction"))
                                                add(kotlinx.serialization.json.JsonPrimitive("sceneObjective"))
                                                add(kotlinx.serialization.json.JsonPrimitive("sceneSummary"))
                                            }
                                        )
                                    }
                                )
                            }
                        )
                    }
                )
                put(
                    "required",
                    buildJsonArray {
                        add(kotlinx.serialization.json.JsonPrimitive("scenes"))
                    }
                )
            }

            val payload = buildJsonObject {
                put(
                    "contents",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("role", "user")
                                put(
                                    "parts",
                                    buildJsonArray {
                                        add(buildJsonObject { put("text", promptText) })
                                    }
                                )
                            }
                        )
                    }
                )
                put(
                    "generationConfig",
                    buildJsonObject {
                        put("responseMimeType", "application/json")
                        put("responseSchema", schemaJson)
                        put("maxOutputTokens", 8192)
                    }
                )
            }

            val responseJson = callWithFallback(
                apiKey = cleanKey,
                models = listOf(PRIMARY_TEXT_MODEL, FALLBACK_TEXT_MODEL),
                payload = payload,
                timeoutMs = 45_000L
            )
            val jsonStr = extractTextFromResponse(responseJson).trim()
            if (jsonStr.isBlank()) {
                return Result.failure(IllegalStateException("Gemini returned empty storyboard JSON."))
            }

            val root = jsonCodec.parseToJsonElement(jsonStr).jsonObject
            val arr = root["scenes"]?.jsonArray ?: buildJsonArray {}
            val drafts = (0 until sceneDurations.size).map { idx ->
                val item = if (idx < arr.size) arr[idx].jsonObject else buildJsonObject {}
                fun str(key: String) = item[key]?.jsonPrimitive?.contentOrNull.orEmpty()
                StoryboardSceneDraft(
                    orderIndex = idx,
                    durationSec = sceneDurations[idx],
                    prompt = str("prompt").ifBlank { "$concept — Part ${idx + 1}" },
                    cameraInstruction = str("cameraInstruction").ifBlank { continuity.cameraStyle.ifBlank { "Smooth cinematic pan" } },
                    lightingInstruction = str("lightingInstruction").ifBlank { continuity.lighting.ifBlank { "Balanced cinematic lighting" } },
                    sceneObjective = str("sceneObjective").ifBlank { "Advance action into beat ${idx + 1}" },
                    sceneSummary = str("sceneSummary").ifBlank { "Scene ${idx + 1} completed" },
                    subtitleText = str("subtitleText")
                )
            }
            Result.success(drafts)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("generateStoryboard failed", e)
            Result.failure(e)
        }
    }

    suspend fun chatWithDirector(
        apiKey: String?,
        history: List<Pair<Boolean, String>>,
        userMessage: String,
        onStreamChunk: (String) -> Unit
    ): Result<String> {
        val cleanKey = apiKey?.trim().orEmpty()
        if (cleanKey.isBlank()) return Result.failure(MissingGeminiKeyException())

        return try {
            val contents = buildJsonArray {
                history.forEach { (isUser, text) ->
                    if (text.isNotBlank()) {
                        add(
                            buildJsonObject {
                                put("role", if (isUser) "user" else "model")
                                put("parts", buildJsonArray { add(buildJsonObject { put("text", text) }) })
                            }
                        )
                    }
                }
                add(
                    buildJsonObject {
                        put("role", "user")
                        put("parts", buildJsonArray { add(buildJsonObject { put("text", userMessage) }) })
                    }
                )
            }

            val payload = buildJsonObject {
                put(
                    "systemInstruction",
                    buildJsonObject {
                        put(
                            "parts",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put(
                                            "text",
                                            "You are an expert film director assistant for Agnes AI Video Studio. Give concise, practical cinematography, framing, pacing, and visual continuity advice."
                                        )
                                    }
                                )
                            }
                        )
                    }
                )
                put("contents", contents)
            }

            val responseJson = callWithFallback(
                apiKey = cleanKey,
                models = listOf(PRIMARY_TEXT_MODEL, FALLBACK_TEXT_MODEL),
                payload = payload,
                timeoutMs = 35_000L
            )
            val reply = extractTextFromResponse(responseJson).trim()
            if (reply.isBlank()) {
                Result.failure(IllegalStateException("Director assistant returned an empty reply."))
            } else {
                onStreamChunk(reply)
                Result.success(reply)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("chatWithDirector failed", e)
            Result.failure(e)
        }
    }

    /**
     * Generates a reference image via Google Gemini Image API (`gemini-3.1-flash-image-preview` /
     * `gemini-2.5-flash-image`) using the user's personal Gemini API key.
     */
    suspend fun generateReferenceImageBytes(
        apiKey: String?,
        prompt: String,
        aspectRatio: String,
        imageSize: StudioImageSize
    ): Result<ByteArray> {
        val cleanKey = apiKey?.trim().orEmpty()
        if (cleanKey.isBlank()) return Result.failure(MissingGeminiKeyException())

        return try {
            val safeRatio = when (aspectRatio) {
                "1:1", "3:4", "4:3", "9:16", "16:9", "21:9" -> aspectRatio
                else -> "16:9"
            }

            val contentsArr = buildJsonArray {
                add(
                    buildJsonObject {
                        put("role", "user")
                        put("parts", buildJsonArray { add(buildJsonObject { put("text", prompt.trim()) }) })
                    }
                )
            }

            val payloadPrimary = buildJsonObject {
                put("contents", contentsArr)
                put(
                    "generationConfig",
                    buildJsonObject {
                        put(
                            "responseModalities",
                            buildJsonArray {
                                add(kotlinx.serialization.json.JsonPrimitive("TEXT"))
                                add(kotlinx.serialization.json.JsonPrimitive("IMAGE"))
                            }
                        )
                        put(
                            "imageConfig",
                            buildJsonObject {
                                put("aspectRatio", safeRatio)
                                put("imageSize", imageSize.label)
                            }
                        )
                    }
                )
            }

            // Fallback payload for gemini-2.5-flash-image (omits imageSize which only 3.x image models accept)
            val payloadFallback = buildJsonObject {
                put("contents", contentsArr)
                put(
                    "generationConfig",
                    buildJsonObject {
                        put(
                            "responseModalities",
                            buildJsonArray {
                                add(kotlinx.serialization.json.JsonPrimitive("TEXT"))
                                add(kotlinx.serialization.json.JsonPrimitive("IMAGE"))
                            }
                        )
                        put(
                            "imageConfig",
                            buildJsonObject {
                                put("aspectRatio", safeRatio)
                            }
                        )
                    }
                )
            }

            val responseJson = withTimeout(75_000L) {
                try {
                    executeGenerateContent(cleanKey, PRIMARY_IMAGE_MODEL, payloadPrimary)
                } catch (e: HttpGeminiException) {
                    if (e.code in listOf(400, 404, 429, 503)) {
                        logWarn("Primary image model $PRIMARY_IMAGE_MODEL returned ${e.code}; falling back to $FALLBACK_IMAGE_MODEL")
                        executeGenerateContent(cleanKey, FALLBACK_IMAGE_MODEL, payloadFallback)
                    } else {
                        throw e
                    }
                }
            }

            val inline = extractInlineDataPart(responseJson, mimePrefix = "image/")
                ?: return Result.failure(IllegalStateException("No image was returned by Gemini."))
            Result.success(inline.first)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("generateReferenceImageBytes failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateReferenceImage(
        apiKey: String?,
        prompt: String,
        aspectRatio: String,
        imageSize: StudioImageSize
    ): Result<Bitmap> {
        val bytesResult = generateReferenceImageBytes(apiKey, prompt, aspectRatio, imageSize)
        return bytesResult.mapCatching { bytes ->
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: throw IllegalStateException("Failed to decode generated image bytes.")
        }
    }

    /**
     * Generates expressive voiceover audio using Gemini TTS (`gemini-2.5-flash-preview-tts` /
     * `gemini-3.1-flash-tts-preview`) with the user's personal Gemini API key.
     * Automatically wraps raw linear PCM (`audio/L16` / `audio/pcm`) into a valid RIFF/WAVE file so
     * ExoPlayer and Media3 Transformer can play and mix it cleanly.
     */
    suspend fun generateTtsAudioBytes(
        apiKey: String?,
        scriptText: String,
        voice: GeminiTtsVoice = GeminiTtsVoice.KORE
    ): Result<Pair<ByteArray, String>> {
        val cleanKey = apiKey?.trim().orEmpty()
        if (cleanKey.isBlank()) return Result.failure(MissingGeminiKeyException())

        return try {
            val payload = buildJsonObject {
                put(
                    "contents",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("role", "user")
                                put(
                                    "parts",
                                    buildJsonArray {
                                        add(
                                            buildJsonObject {
                                                put("text", "Read this narration clearly and expressively: ${scriptText.trim()}")
                                            }
                                        )
                                    }
                                )
                            }
                        )
                    }
                )
                put(
                    "generationConfig",
                    buildJsonObject {
                        put(
                            "responseModalities",
                            buildJsonArray {
                                add(kotlinx.serialization.json.JsonPrimitive("AUDIO"))
                            }
                        )
                        put(
                            "speechConfig",
                            buildJsonObject {
                                put(
                                    "voiceConfig",
                                    buildJsonObject {
                                        put(
                                            "prebuiltVoiceConfig",
                                            buildJsonObject {
                                                put("voiceName", voice.voiceName)
                                            }
                                        )
                                    }
                                )
                            }
                        )
                    }
                )
            }

            val responseJson = callWithFallback(
                apiKey = cleanKey,
                models = listOf(PRIMARY_TTS_MODEL, FALLBACK_TTS_MODEL),
                payload = payload,
                timeoutMs = 55_000L
            )

            val inline = extractInlineDataPart(responseJson, mimePrefix = "audio/")
                ?: return Result.failure(IllegalStateException("No audio part returned by Gemini TTS model."))

            val wrapped = AudioWaveUtils.wrapPcm16ToWavIfNeeded(inline.first, inline.second)
            Result.success(wrapped)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("generateTtsAudioBytes failed", e)
            Result.failure(e)
        }
    }

    private suspend fun callWithFallback(
        apiKey: String,
        models: List<String>,
        payload: JsonObject,
        timeoutMs: Long
    ): JsonObject = withTimeout(timeoutMs) {
        var lastError: Exception? = null
        for ((index, model) in models.withIndex()) {
            try {
                return@withTimeout executeGenerateContent(apiKey, model, payload)
            } catch (e: HttpGeminiException) {
                lastError = e
                val isLast = index == models.lastIndex
                if (!e.isRetryableWithFallback || isLast) {
                    throw e
                }
                logWarn("Gemini model $model failed with HTTP ${e.code}, trying fallback model...")
            }
        }
        throw lastError ?: IllegalStateException("Gemini request failed.")
    }

    private suspend fun executeGenerateContent(
        apiKey: String,
        model: String,
        payload: JsonObject
    ): JsonObject = withContext(Dispatchers.IO) {
        val bodyJson = jsonCodec.encodeToString(payload)
        val request = Request.Builder()
            .url("$baseUrl/v1beta/models/$model:generateContent")
            .post(bodyJson.toRequestBody(jsonMediaType))
            .header("x-goog-api-key", apiKey)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .build()

        client.newCall(request).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = extractGoogleErrorMessage(bodyStr) ?: "Gemini HTTP ${response.code}"
                val retryable = response.code in listOf(404, 429, 500, 503, 504)
                throw HttpGeminiException(response.code, message, retryable)
            }
            jsonCodec.parseToJsonElement(bodyStr).jsonObject
        }
    }

    private fun extractTextFromResponse(root: JsonObject): String {
        val candidates = root["candidates"]?.jsonArray ?: return ""
        val first = candidates.firstOrNull()?.jsonObject ?: return ""
        val content = first["content"]?.jsonObject ?: return ""
        val parts = content["parts"]?.jsonArray ?: return ""
        val sb = StringBuilder()
        for (elem in parts) {
            val t = elem.jsonObject["text"]?.jsonPrimitive?.contentOrNull
            if (!t.isNullOrEmpty()) sb.append(t)
        }
        return sb.toString()
    }

    private fun extractInlineDataPart(root: JsonObject, mimePrefix: String): Pair<ByteArray, String>? {
        val candidates = root["candidates"]?.jsonArray ?: return null
        val first = candidates.firstOrNull()?.jsonObject ?: return null
        val content = first["content"]?.jsonObject ?: return null
        val parts = content["parts"]?.jsonArray ?: return null
        for (elem in parts) {
            val part = elem.jsonObject
            val inlineData = (part["inlineData"] ?: part["inline_data"])?.jsonObject ?: continue
            val mime = (inlineData["mimeType"] ?: inlineData["mime_type"])?.jsonPrimitive?.contentOrNull.orEmpty()
            val dataB64 = inlineData["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (mime.startsWith(mimePrefix, ignoreCase = true) && dataB64.isNotBlank()) {
                val decoded = decodeBase64Flexible(dataB64)
                return decoded to mime
            }
        }
        return null
    }

    private fun decodeBase64Flexible(b64: String): ByteArray {
        val pure = b64.substringAfter("base64,", b64).trim()
        return try {
            android.util.Base64.decode(pure, android.util.Base64.DEFAULT)
        } catch (_: Throwable) {
            java.util.Base64.getMimeDecoder().decode(pure)
        }
    }

    private fun extractGoogleErrorMessage(body: String): String? {
        if (body.isBlank()) return null
        return runCatching {
            jsonCodec.parseToJsonElement(body)
                .jsonObject["error"]
                ?.jsonObject?.get("message")
                ?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: body.take(220)
    }

    private fun logWarn(msg: String) {
        runCatching { Log.w(TAG, msg) }
    }

    private fun logError(msg: String, tr: Throwable) {
        runCatching { Log.e(TAG, msg, tr) }
    }

    class HttpGeminiException(
        val code: Int,
        override val message: String,
        val isRetryableWithFallback: Boolean
    ) : Exception(message)

    companion object {
        private const val TAG = "GeminiStudioService"
        const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com"
        const val PRIMARY_TEXT_MODEL = "gemini-2.5-flash"
        const val FALLBACK_TEXT_MODEL = "gemini-2.5-flash-lite"
        const val PRIMARY_IMAGE_MODEL = "gemini-3.1-flash-image-preview"
        const val FALLBACK_IMAGE_MODEL = "gemini-2.5-flash-image"
        const val PRIMARY_TTS_MODEL = "gemini-2.5-flash-preview-tts"
        const val FALLBACK_TTS_MODEL = "gemini-3.1-flash-tts-preview"
    }
}

object AudioWaveUtils {
    /**
     * Gemini TTS REST responses often return raw headerless linear 16-bit PCM (`audio/L16;codec=pcm;rate=24000`).
     * Wrapping it in a standard 44-byte RIFF/WAVE header makes it playable by ExoPlayer and mixable by Media3.
     */
    fun wrapPcm16ToWavIfNeeded(rawBytes: ByteArray, mimeType: String): Pair<ByteArray, String> {
        val lower = mimeType.lowercase()
        val alreadyRiff = rawBytes.size >= 4 &&
            rawBytes[0] == 'R'.code.toByte() &&
            rawBytes[1] == 'I'.code.toByte() &&
            rawBytes[2] == 'F'.code.toByte() &&
            rawBytes[3] == 'F'.code.toByte()
        if (alreadyRiff || ("wav" in lower && "l16" !in lower && "pcm" !in lower)) {
            return rawBytes to if ("wav" in lower || alreadyRiff) "audio/wav" else mimeType
        }
        if ("l16" !in lower && "pcm" !in lower) {
            return rawBytes to mimeType
        }

        val sampleRate = Regex("rate=(\\d+)").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 24_000
        val channels = Regex("channels=(\\d+)").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val dataSize = rawBytes.size
        val chunkSize = 36 + dataSize

        val out = ByteArrayOutputStream(44 + dataSize)
        fun writeIntLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 24) and 0xFF)
        }
        fun writeShortLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }

        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        writeIntLE(chunkSize)
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        writeIntLE(16) // PCM fmt chunk size
        writeShortLE(1) // PCM audio format = 1
        writeShortLE(channels)
        writeIntLE(sampleRate)
        writeIntLE(byteRate)
        writeShortLE(blockAlign)
        writeShortLE(bitsPerSample)
        out.write("data".toByteArray(Charsets.US_ASCII))
        writeIntLE(dataSize)
        out.write(rawBytes)
        return out.toByteArray() to "audio/wav"
    }
}
