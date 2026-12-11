package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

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

enum class StudioImageSize(val label: String, val sdkSize: ImageSize) {
    SIZE_1K("1K", ImageSize.SIZE_1K),
    SIZE_2K("2K", ImageSize.SIZE_2K),
    SIZE_4K("4K", ImageSize.SIZE_4K)
}

class GeminiStudioService {

    private fun createTextModel(
        modelName: String,
        level: ThinkingLevel,
        systemInstruction: String? = null
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        systemInstruction = systemInstruction?.let { content { text(it) } }
    )

    private val primaryTextModel by lazy {
        createTextModel(
            modelName = "gemini-4-hydrogen",
            level = ThinkingLevel.LOW,
            systemInstruction = "You are an expert film director and AI cinematography prompt engineer. Write vivid, concrete, physically grounded visual scene descriptions."
        )
    }

    private val fallbackTextModel by lazy {
        createTextModel(
            modelName = "gemini-3.5-flash-lite",
            level = ThinkingLevel.MINIMAL,
            systemInstruction = "You are an expert film director and AI cinematography prompt engineer. Write vivid, concrete, physically grounded visual scene descriptions."
        )
    }

    private val storyboardSchema = Schema.obj(
        properties = mapOf(
            "scenes" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "prompt" to Schema.string("Detailed visual prompt for Agnes video generation"),
                        "cameraInstruction" to Schema.string("Camera position and movement e.g. Slow dolly push-in"),
                        "lightingInstruction" to Schema.string("Lighting setup e.g. Warm golden hour rim light"),
                        "sceneObjective" to Schema.string("What happens in this scene"),
                        "sceneSummary" to Schema.string("Short continuity summary of end state for next scene"),
                        "subtitleText" to Schema.string("Optional brief narration/subtitle line")
                    ),
                    optionalProperties = listOf("subtitleText")
                ),
                description = "Ordered list of scenes matching the requested count"
            )
        )
    )

    private fun storyboardConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = storyboardSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryStoryboardModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = storyboardConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackStoryboardModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = storyboardConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val ttsModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.1-flash-tts-preview",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.AUDIO)
            }
        )
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_REGEX.containsMatchIn(message)) return false
            return TRANSIENT_REGEX.containsMatchIn(message) ||
                TRANSIENT_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel = primaryTextModel,
        fallback: GenerativeModel = fallbackTextModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary model transient failure; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun enhancePrompt(
        rawPrompt: String,
        modeLabel: String,
        onStreamChunk: (String) -> Unit = {}
    ): kotlin.Result<String> {
        return try {
            val instruction = """
                Rewrite and elevate this user prompt for an AI video generator in '$modeLabel' mode.
                Keep it concise (under 90 words), richly visual, specifying subject action, camera motion, lighting, and atmosphere.
                Output ONLY the final prompt text with no quotes or preamble.
                User idea: $rawPrompt
            """.trimIndent()

            val full = runWithFallback { model ->
                val sb = StringBuilder()
                model.generateContentStream(instruction).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        sb.append(delta)
                        onStreamChunk(sb.toString())
                    }
                }
                sb.toString().trim()
            }
            if (full.isBlank()) {
                kotlin.Result.failure(IllegalStateException("Gemini returned an empty response."))
            } else {
                kotlin.Result.success(full)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "enhancePrompt failed", e)
            kotlin.Result.failure(e)
        }
    }

    suspend fun generateStoryboard(
        title: String,
        concept: String,
        sceneDurations: List<Int>,
        continuity: ProjectContinuityContext
    ): kotlin.Result<List<StoryboardSceneDraft>> {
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

            val jsonStr = runWithFallback(
                primary = primaryStoryboardModel,
                fallback = fallbackStoryboardModel
            ) { model ->
                val sb = StringBuilder()
                model.generateContentStream(promptText).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                sb.toString()
            }

            if (jsonStr.isBlank()) {
                return kotlin.Result.failure(IllegalStateException("Gemini returned empty storyboard JSON."))
            }

            val root = JSONObject(jsonStr)
            val arr = root.getJSONArray("scenes")
            val drafts = (0 until sceneDurations.size).map { idx ->
                val item = if (idx < arr.length()) arr.getJSONObject(idx) else JSONObject()
                StoryboardSceneDraft(
                    orderIndex = idx,
                    durationSec = sceneDurations[idx],
                    prompt = item.optString("prompt").ifBlank { "$concept — Part ${idx + 1}" },
                    cameraInstruction = item.optString("cameraInstruction").ifBlank { continuity.cameraStyle.ifBlank { "Smooth cinematic pan" } },
                    lightingInstruction = item.optString("lightingInstruction").ifBlank { continuity.lighting.ifBlank { "Balanced cinematic lighting" } },
                    sceneObjective = item.optString("sceneObjective").ifBlank { "Advance action into beat ${idx + 1}" },
                    sceneSummary = item.optString("sceneSummary").ifBlank { "Scene ${idx + 1} completed" },
                    subtitleText = item.optString("subtitleText")
                )
            }
            kotlin.Result.success(drafts)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "generateStoryboard failed", e)
            kotlin.Result.failure(e)
        }
    }

    suspend fun generateNextContinuationPrompt(
        continuity: ProjectContinuityContext,
        previousSummary: String,
        userNewInstruction: String
    ): kotlin.Result<String> {
        return try {
            val promptText = """
                Construct the next scene's video generation prompt so it flows directly from where the previous scene ended.
                Previous scene summary: $previousSummary
                New user direction: $userNewInstruction
                Characters: ${continuity.characters}
                Clothing: ${continuity.clothing}
                Environment: ${continuity.environment}
                Lighting & Time: ${continuity.timeOfDay} ${continuity.lighting}
                Visual style: ${continuity.visualStyle}
                Camera style: ${continuity.cameraStyle}
                Output ONLY the concise next-scene prompt (under 100 words).
            """.trimIndent()

            val text = runWithFallback { model ->
                val sb = StringBuilder()
                model.generateContentStream(promptText).collect { chunk ->
                    sb.append(chunk.text.orEmpty())
                }
                sb.toString().trim()
            }
            if (text.isBlank()) {
                kotlin.Result.failure(IllegalStateException("Empty continuation prompt"))
            } else {
                kotlin.Result.success(text)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "generateNextContinuationPrompt failed", e)
            kotlin.Result.failure(e)
        }
    }

    suspend fun chatWithDirector(
        history: List<Content>,
        userMessage: String,
        onStreamChunk: (String) -> Unit
    ): kotlin.Result<String> {
        return try {
            val reply = runWithFallback { model ->
                val chat = model.startChat(history = history)
                val sb = StringBuilder()
                chat.sendMessageStream(userMessage).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        sb.append(delta)
                        onStreamChunk(sb.toString())
                    }
                }
                sb.toString().trim()
            }
            if (reply.isBlank()) {
                kotlin.Result.failure(IllegalStateException("Director assistant returned an empty reply."))
            } else {
                kotlin.Result.success(reply)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "chatWithDirector failed", e)
            kotlin.Result.failure(e)
        }
    }

    suspend fun generateReferenceImage(
        prompt: String,
        aspectRatio: String,
        imageSize: StudioImageSize
    ): kotlin.Result<Bitmap> {
        return try {
            val sdkRatio = when (aspectRatio) {
                "9:16" -> AspectRatio.PORTRAIT_9x16
                "1:1" -> AspectRatio.SQUARE_1x1
                "4:3" -> AspectRatio.LANDSCAPE_4x3
                "3:4" -> AspectRatio.PORTRAIT_3x4
                else -> AspectRatio.LANDSCAPE_16x9
            }
            val config = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(sdkRatio)
                    .setImageSize(imageSize.sdkSize)
                    .build()
            }
            val imageModel = Firebase.ai.generativeModel(
                modelName = "gemini-nano-banana-2.1",
                generationConfig = config
            )
            val bitmap = withTimeout(60_000L) {
                val response = imageModel.generateContent(prompt)
                response.candidates.firstOrNull()
                    ?.content?.parts?.filterIsInstance<ImagePart>()
                    ?.firstOrNull()?.image
            }
            if (bitmap == null) {
                kotlin.Result.failure(IllegalStateException("No image was returned by Gemini."))
            } else {
                kotlin.Result.success(bitmap)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "generateReferenceImage failed", e)
            kotlin.Result.failure(e)
        }
    }

    suspend fun generateTtsAudioBytes(scriptText: String): kotlin.Result<Pair<ByteArray, String>> {
        return try {
            val response = withTimeout(45_000L) {
                ttsModel.generateContent("Read this narration clearly and expressively: $scriptText")
            }
            val audioPart = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<InlineDataPart>()
                ?.firstOrNull { it.mimeType.startsWith("audio/") }
            if (audioPart == null) {
                kotlin.Result.failure(IllegalStateException("No audio part returned by TTS model."))
            } else {
                kotlin.Result.success(audioPart.inlineData to audioPart.mimeType)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "generateTtsAudioBytes failed", e)
            kotlin.Result.failure(e)
        }
    }

    companion object {
        private const val TAG = "GeminiStudioService"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
        private val TRANSIENT_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_PHRASES = listOf(
            "unavailable", "overloaded", "high demand", "resource exhausted",
            "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
        )
    }
}
