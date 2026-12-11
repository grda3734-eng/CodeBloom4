package com.example

import androidx.compose.ui.unit.LayoutDirection
import com.example.data.agnes.AgnesApiClient
import com.example.data.agnes.AgnesCapabilities
import com.example.data.agnes.AgnesCreateResult
import com.example.data.agnes.AgnesGenerationMode
import com.example.data.agnes.AgnesImageResult
import com.example.data.agnes.AgnesKeyValidationResult
import com.example.data.agnes.AgnesPollResult
import com.example.data.agnes.AgnesVideoCreateRequest
import com.example.data.agnes.AgnesVideoModel
import com.example.data.ai.AudioWaveUtils
import com.example.data.ai.GeminiKeyValidationResult
import com.example.data.ai.GeminiStudioService
import com.example.data.ai.GeminiTtsVoice
import com.example.data.ai.StudioImageSize
import com.example.data.local.DurationPlanner
import com.example.data.local.LOCAL_WORKSPACE_ID
import com.example.i18n.AppLanguage
import com.example.i18n.StudioLocaleManager
import com.example.security.AiServiceKeySlot
import com.example.security.SecureApiKeyManager
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger

class ExampleUnitTest {

    private val client = AgnesApiClient()

    @Test
    fun `duration planner solves all presets with documented Agnes durations`() {
        val validSet = AgnesCapabilities.supportedDurations.toSet()
        listOf(15, 30, 60, 120, 300, 19, 27, 43, 75, 9).forEach { target ->
            val plan = DurationPlanner.planSceneDurations(target)
            assertEquals("Target $target sum mismatch", target, plan.sum())
            assertTrue("Target $target used undocumented chunk: $plan", plan.all { it in validSet })
        }
    }

    @Test
    fun `flash model rejects 2K resolution and video references`() {
        val badResReq = AgnesVideoCreateRequest(
            model = AgnesVideoModel.FLASH.id,
            prompt = "Test scene",
            mode = AgnesGenerationMode.TEXT.apiValue,
            seconds = 5,
            size = "2K",
            aspectRatio = "16:9"
        )
        assertNotNull(client.validateRequestAgainstCatalog(badResReq))

        val badVideoRefReq = AgnesVideoCreateRequest(
            model = AgnesVideoModel.FLASH.id,
            prompt = "Test ref",
            mode = AgnesGenerationMode.REFERENCE.apiValue,
            seconds = 5,
            size = "720P",
            videos = listOf("https://example.com/ref.mp4")
        )
        assertNotNull(client.validateRequestAgainstCatalog(badVideoRefReq))
    }

    @Test
    fun `standard model accepts 2K, 8 images, and 1 video reference`() {
        val okReq = AgnesVideoCreateRequest(
            model = AgnesVideoModel.STANDARD.id,
            prompt = "High-res cinematic shot",
            mode = AgnesGenerationMode.REFERENCE.apiValue,
            seconds = 10,
            size = "2K",
            aspectRatio = "21:9",
            images = List(8) { "https://example.com/img$it.jpg" },
            audios = List(3) { "https://example.com/aud$it.mp3" },
            videos = listOf("https://example.com/ref.mp4"),
            n = 1
        )
        assertNull(client.validateRequestAgainstCatalog(okReq))

        val tooManyVideos = okReq.copy(videos = listOf("https://a.mp4", "https://b.mp4"))
        assertNotNull(client.validateRequestAgainstCatalog(tooManyVideos))
    }

    @Test
    fun `request json serialization emits only documented Agnes fields`() {
        val documentedKeys = setOf(
            "model", "prompt", "mode", "seconds", "size", "aspect_ratio",
            "seed", "first_frame", "last_frame", "images", "audios", "videos", "n"
        )
        val req = AgnesVideoCreateRequest(
            model = AgnesVideoModel.STANDARD.id,
            prompt = "Sunrise over mountains",
            mode = AgnesGenerationMode.KEYFRAME.apiValue,
            seconds = 8,
            size = "1080P",
            aspectRatio = "16:9",
            seed = 42L,
            firstFrame = "data:image/jpeg;base64,AAA",
            lastFrame = "data:image/jpeg;base64,BBB",
            n = 1
        )
        val encoded = AgnesVideoCreateRequest.jsonFormatter.encodeToString(req)
        val obj = AgnesVideoCreateRequest.jsonFormatter.parseToJsonElement(encoded).jsonObject
        assertTrue(obj.keys.all { it in documentedKeys })
        assertEquals("\"keyframe\"", obj["mode"].toString())
        assertEquals("\"1080P\"", obj["size"].toString())
    }

    @Test
    fun `agnes api client authenticates, creates video, generates image, and polls status over HTTP`() = runBlocking {
        val postCalls = AtomicInteger(0)
        val pollCalls = AtomicInteger(0)
        var capturedAuthHeader = ""
        var capturedBody = ""
        val samplePngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        val samplePngB64 = Base64.getEncoder().encodeToString(samplePngBytes)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/videos") { exchange ->
            postCalls.incrementAndGet()
            capturedAuthHeader = exchange.requestHeaders.getFirst("Authorization").orEmpty()
            capturedBody = exchange.requestBody.bufferedReader().readText()
            val resp = """{"video_id":"vid_test_001","status":"queued"}"""
            exchange.sendResponseHeaders(200, resp.toByteArray().size.toLong())
            exchange.responseBody.use { it.write(resp.toByteArray()) }
        }
        server.createContext("/v1/images/generations") { exchange ->
            val auth = exchange.requestHeaders.getFirst("Authorization").orEmpty()
            val reqText = exchange.requestBody.bufferedReader().readText()
            if (auth != "Bearer secret_user_key") {
                val resp = """{"error":{"message":"Unauthorized"}}"""
                exchange.sendResponseHeaders(401, resp.toByteArray().size.toLong())
                exchange.responseBody.use { it.write(resp.toByteArray()) }
                return@createContext
            }
            val resp = if (reqText.contains("use_url")) {
                """{"data":[{"url":"http://127.0.0.1:${server.address.port}/cdn/img.png"}]}"""
            } else {
                """{"data":[{"b64_json":"$samplePngB64"}]}"""
            }
            exchange.sendResponseHeaders(200, resp.toByteArray().size.toLong())
            exchange.responseBody.use { it.write(resp.toByteArray()) }
        }
        server.createContext("/cdn/img.png") { exchange ->
            exchange.sendResponseHeaders(200, samplePngBytes.size.toLong())
            exchange.responseBody.use { it.write(samplePngBytes) }
        }
        server.createContext("/agnesapi") { exchange ->
            val auth = exchange.requestHeaders.getFirst("Authorization").orEmpty()
            val query = exchange.requestURI.rawQuery.orEmpty()
            if (auth != "Bearer secret_user_key") {
                val resp = """{"error":{"message":"Invalid API key"}}"""
                exchange.sendResponseHeaders(401, resp.toByteArray().size.toLong())
                exchange.responseBody.use { it.write(resp.toByteArray()) }
                return@createContext
            }
            if (query.contains("auth_validation_probe")) {
                val resp = """{"error":{"message":"Video not found"}}"""
                exchange.sendResponseHeaders(404, resp.toByteArray().size.toLong())
                exchange.responseBody.use { it.write(resp.toByteArray()) }
                return@createContext
            }
            val count = pollCalls.incrementAndGet()
            val resp = if (count == 1) {
                """{"video_id":"vid_test_001","status":"in_progress","progress":55}"""
            } else {
                """{"video_id":"vid_test_001","status":"completed","progress":100,"url":"https://cdn.agnes-ai.com/vid_test_001.mp4"}"""
            }
            exchange.sendResponseHeaders(200, resp.toByteArray().size.toLong())
            exchange.responseBody.use { it.write(resp.toByteArray()) }
        }
        server.start()

        try {
            val localClient = AgnesApiClient(baseUrl = "http://127.0.0.1:${server.address.port}")

            val badKey = localClient.validateApiKey("wrong_key")
            assertTrue(badKey is AgnesKeyValidationResult.Invalid)

            val goodKey = localClient.validateApiKey("secret_user_key")
            assertTrue(goodKey is AgnesKeyValidationResult.Valid)

            val created = localClient.createVideo(
                apiKey = "secret_user_key",
                requestPayload = AgnesVideoCreateRequest(
                    model = AgnesVideoModel.FLASH.id,
                    prompt = "Slow ocean dawn",
                    mode = AgnesGenerationMode.TEXT.apiValue,
                    seconds = 5,
                    size = "720P",
                    aspectRatio = "16:9",
                    n = 1
                )
            )
            assertTrue(created is AgnesCreateResult.Success)
            assertEquals("vid_test_001", (created as AgnesCreateResult.Success).videoId)
            assertEquals("Bearer secret_user_key", capturedAuthHeader)
            assertEquals(1, postCalls.get())
            assertTrue(capturedBody.contains("\"model\":\"agnes-video-2.5-flash\""))

            val poll1 = localClient.pollVideoStatus("secret_user_key", "vid_test_001", AgnesVideoModel.FLASH.id)
            assertTrue(poll1 is AgnesPollResult.Status && poll1.status == "in_progress")

            val poll2 = localClient.pollVideoStatus("secret_user_key", "vid_test_001", AgnesVideoModel.FLASH.id)
            assertTrue(poll2 is AgnesPollResult.Status && poll2.status == "completed" && poll2.url == "https://cdn.agnes-ai.com/vid_test_001.mp4")

            val imgB64 = localClient.generateImage("secret_user_key", "Desert sunset", "16:9", "1K")
            assertTrue(imgB64 is AgnesImageResult.Success && imgB64.imageBytes.contentEquals(samplePngBytes))

            val imgUrl = localClient.generateImage("secret_user_key", "use_url ocean cliff", "16:9", "1K")
            assertTrue(imgUrl is AgnesImageResult.Success && imgUrl.imageBytes.contentEquals(samplePngBytes))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `gemini studio service validates key, enhances prompt, generates image, and wraps TTS PCM to WAV`() = runBlocking {
        var lastHeaderKey = ""
        val rawPcm = ByteArray(100) { it.toByte() }
        val rawPcmB64 = Base64.getEncoder().encodeToString(rawPcm)
        val fakeImageBytes = byteArrayOf(1, 2, 3, 4, 5)
        val fakeImageB64 = Base64.getEncoder().encodeToString(fakeImageBytes)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1beta/models") { exchange ->
            val keyHeader = exchange.requestHeaders.getFirst("x-goog-api-key").orEmpty()
            lastHeaderKey = keyHeader
            val path = exchange.requestURI.path
            if (keyHeader != "valid_gemini_key") {
                val err = """{"error":{"message":"API key not valid"}}"""
                exchange.sendResponseHeaders(403, err.toByteArray().size.toLong())
                exchange.responseBody.use { it.write(err.toByteArray()) }
                return@createContext
            }

            val resp = when {
                path == "/v1beta/models" -> """{"models":[{"name":"models/gemini-2.5-flash"}]}"""
                path.contains("${GeminiStudioService.PRIMARY_TEXT_MODEL}:generateContent") -> {
                    """{"candidates":[{"content":{"parts":[{"text":"Golden hour aerial tracking shot over misty pine peaks."}]}}]}"""
                }
                path.contains("${GeminiStudioService.PRIMARY_IMAGE_MODEL}:generateContent") -> {
                    """{"candidates":[{"content":{"parts":[{"inlineData":{"mimeType":"image/png","data":"$fakeImageB64"}}]}}]}"""
                }
                path.contains("${GeminiStudioService.PRIMARY_TTS_MODEL}:generateContent") -> {
                    """{"candidates":[{"content":{"parts":[{"inlineData":{"mimeType":"audio/L16;codec=pcm;rate=24000","data":"$rawPcmB64"}}]}}]}"""
                }
                else -> """{"error":{"message":"Unknown route $path"}}"""
            }
            val code = if (resp.contains("Unknown route")) 404 else 200
            exchange.sendResponseHeaders(code, resp.toByteArray().size.toLong())
            exchange.responseBody.use { it.write(resp.toByteArray()) }
        }
        server.start()

        try {
            val gemini = GeminiStudioService(baseUrl = "http://127.0.0.1:${server.address.port}")

            val invalid = gemini.validateApiKey("bad_gemini_key")
            assertTrue(invalid is GeminiKeyValidationResult.Invalid)
            assertEquals("bad_gemini_key", lastHeaderKey)

            val valid = gemini.validateApiKey("valid_gemini_key")
            assertTrue(valid is GeminiKeyValidationResult.Valid)
            assertEquals("valid_gemini_key", lastHeaderKey)

            val enhanced = gemini.enhancePrompt("valid_gemini_key", "mountain sunrise", "text")
            assertTrue(enhanced.isSuccess)
            assertTrue(enhanced.getOrThrow().contains("Golden hour"))

            val imageBytes = gemini.generateReferenceImageBytes(
                apiKey = "valid_gemini_key",
                prompt = "Cyberpunk skyline",
                aspectRatio = "16:9",
                imageSize = StudioImageSize.SIZE_1K
            )
            assertTrue(imageBytes.isSuccess)
            assertTrue(imageBytes.getOrThrow().contentEquals(fakeImageBytes))

            val tts = gemini.generateTtsAudioBytes("valid_gemini_key", "Welcome to Agnes Studio", GeminiTtsVoice.KORE)
            assertTrue(tts.isSuccess)
            val (wavBytes, mime) = tts.getOrThrow()
            assertEquals("audio/wav", mime)
            assertEquals(44 + rawPcm.size, wavBytes.size)
            assertEquals("RIFF", String(wavBytes, 0, 4, Charsets.US_ASCII))
            assertEquals("WAVE", String(wavBytes, 8, 4, Charsets.US_ASCII))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `audio wave utils preserves existing RIFF wav headers and wraps headerless PCM`() {
        val pcm = byteArrayOf(10, 20, 30, 40)
        val (wrapped, mime) = AudioWaveUtils.wrapPcm16ToWavIfNeeded(pcm, "audio/L16;codec=pcm;rate=16000;channels=2")
        assertEquals("audio/wav", mime)
        assertEquals(48, wrapped.size)
        assertEquals("RIFF", String(wrapped, 0, 4, Charsets.US_ASCII))

        val (passthrough, passMime) = AudioWaveUtils.wrapPcm16ToWavIfNeeded(wrapped, "audio/wav")
        assertEquals("audio/wav", passMime)
        assertEquals(48, passthrough.size)
    }

    @Test
    fun `global languages resolve tags and automatic RTL vs LTR direction accurately`() {
        assertEquals(AppLanguage.PERSIAN, AppLanguage.fromTag("fa"))
        assertEquals(AppLanguage.ARABIC, AppLanguage.fromTag("AR"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag("unknown"))

        assertTrue(StudioLocaleManager.isRtl(AppLanguage.PERSIAN))
        assertTrue(StudioLocaleManager.isRtl(AppLanguage.ARABIC))
        assertEquals(LayoutDirection.Rtl, StudioLocaleManager.layoutDirectionFor(AppLanguage.PERSIAN))
        assertEquals(LayoutDirection.Rtl, StudioLocaleManager.layoutDirectionFor(AppLanguage.ARABIC))

        val ltrLanguages = listOf(
            AppLanguage.ENGLISH,
            AppLanguage.SPANISH,
            AppLanguage.FRENCH,
            AppLanguage.GERMAN,
            AppLanguage.CHINESE,
            AppLanguage.JAPANESE
        )
        ltrLanguages.forEach { lang ->
            assertFalse("${lang.tag} should be LTR", StudioLocaleManager.isRtl(lang))
            assertEquals(LayoutDirection.Ltr, StudioLocaleManager.layoutDirectionFor(lang))
        }
    }

    @Test
    fun `local workspace constant, key slots, and api key hint masking work offline`() {
        assertEquals("local_studio", LOCAL_WORKSPACE_ID)
        assertNotEquals(AiServiceKeySlot.AGNES.idSuffix, AiServiceKeySlot.GEMINI.idSuffix)
        assertEquals("••••", SecureApiKeyManager.maskKeyHint("123456"))
        assertEquals("agn••••9xyz", SecureApiKeyManager.maskKeyHint("  agnes_key_123456789xyz  "))
    }
}
