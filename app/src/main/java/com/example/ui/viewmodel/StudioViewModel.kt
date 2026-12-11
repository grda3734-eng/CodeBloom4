package com.example.ui.viewmodel

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.agnes.AgnesApiClient
import com.example.data.agnes.AgnesCreateResult
import com.example.data.agnes.AgnesGenerationMode
import com.example.data.agnes.AgnesImageResult
import com.example.data.agnes.AgnesKeyValidationResult
import com.example.data.agnes.AgnesPollResult
import com.example.data.agnes.AgnesVideoCreateRequest
import com.example.data.agnes.AgnesVideoModel
import com.example.data.ai.GeminiKeyValidationResult
import com.example.data.ai.GeminiStudioService
import com.example.data.ai.GeminiTtsVoice
import com.example.data.ai.ImageGenerationProvider
import com.example.data.ai.ProjectContinuityContext
import com.example.data.ai.StoryboardSceneDraft
import com.example.data.ai.StudioImageSize
import com.example.data.local.AgnesConnectionDoc
import com.example.data.local.DurationPlanner
import com.example.data.local.GenerationRecordDoc
import com.example.data.local.LOCAL_WORKSPACE_ID
import com.example.data.local.LocalMediaAssetEntity
import com.example.data.local.LocalStudioRepository
import com.example.data.local.OrchestrationCheckpointEntity
import com.example.data.local.ProjectSceneDoc
import com.example.data.local.StudioLocalDao
import com.example.data.local.StudioProjectDoc
import com.example.media.ExportOutput
import com.example.media.MediaAssetManager
import com.example.media.MediaKind
import com.example.media.TimelineClipConfig
import com.example.media.VideoTimelineEngine
import com.example.security.AiServiceKeySlot
import com.example.security.SecureApiKeyManager
import com.example.worker.LongVideoOrchestratorWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class KeyConnectionUiState(
    val isChecking: Boolean = true,
    val hasLocalEncryptedKey: Boolean = false,
    val keyHint: String? = null,
    val connectionDoc: AgnesConnectionDoc? = null,
    val isValidating: Boolean = false,
    val validationMessage: String? = null,
    val validationError: String? = null,
    val hasGeminiEncryptedKey: Boolean = false,
    val geminiKeyHint: String? = null,
    val isGeminiValidating: Boolean = false,
    val geminiValidationMessage: String? = null,
    val geminiValidationError: String? = null,
    val setupSkippedForSession: Boolean = false
) {
    val isConnected: Boolean
        get() = hasLocalEncryptedKey && (connectionDoc?.connected == true || keyHint != null)

    val isGeminiConnected: Boolean
        get() = hasGeminiEncryptedKey && geminiKeyHint != null

    val hasAnyKey: Boolean
        get() = hasLocalEncryptedKey || hasGeminiEncryptedKey
}

data class SingleGenerationUiState(
    val isSubmitting: Boolean = false,
    val activeGenerationId: String? = null,
    val activeVideoId: String? = null,
    val statusLabel: String? = null,
    val progress: Int = 0,
    val resultUrl: String? = null,
    val localVideoPath: String? = null,
    val errorMessage: String? = null,
    val isEnhancingPrompt: Boolean = false
)

data class DirectorChatMessage(
    val isUser: Boolean,
    val text: String
)

data class DiagnosticTestResult(
    val testName: String,
    val passed: Boolean,
    val details: String
)

class StudioViewModel(
    private val appContext: Context,
    private val localRepo: LocalStudioRepository,
    private val localDao: StudioLocalDao,
    private val keyManager: SecureApiKeyManager,
    private val agnesClient: AgnesApiClient,
    private val geminiService: GeminiStudioService,
    private val mediaManager: MediaAssetManager,
    private val timelineEngine: VideoTimelineEngine,
    val workspaceId: String = LOCAL_WORKSPACE_ID
) : ViewModel() {

    private val _keyState = MutableStateFlow(KeyConnectionUiState())
    val keyState: StateFlow<KeyConnectionUiState> = _keyState.asStateFlow()

    private val _singleGenState = MutableStateFlow(SingleGenerationUiState())
    val singleGenState: StateFlow<SingleGenerationUiState> = _singleGenState.asStateFlow()

    private val _storyboardDraft = MutableStateFlow<UiState<List<StoryboardSceneDraft>>>(UiState.Success(emptyList()))
    val storyboardDraft: StateFlow<UiState<List<StoryboardSceneDraft>>> = _storyboardDraft.asStateFlow()

    private val _aiImageState = MutableStateFlow<UiState<LocalMediaAssetEntity?>>(UiState.Success(null))
    val aiImageState: StateFlow<UiState<LocalMediaAssetEntity?>> = _aiImageState.asStateFlow()

    private val _aiTtsState = MutableStateFlow<UiState<LocalMediaAssetEntity?>>(UiState.Success(null))
    val aiTtsState: StateFlow<UiState<LocalMediaAssetEntity?>> = _aiTtsState.asStateFlow()

    private val _exportProgress = MutableStateFlow<Int?>(null)
    val exportProgress: StateFlow<Int?> = _exportProgress.asStateFlow()

    private val _exportResult = MutableStateFlow<UiState<ExportOutput?>>(UiState.Success(null))
    val exportResult: StateFlow<UiState<ExportOutput?>> = _exportResult.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<DirectorChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<DirectorChatMessage>> = _chatMessages.asStateFlow()
    private val _isChatStreaming = MutableStateFlow(false)
    val isChatStreaming: StateFlow<Boolean> = _isChatStreaming.asStateFlow()

    private val _diagnostics = MutableStateFlow<List<DiagnosticTestResult>>(emptyList())
    val diagnostics: StateFlow<List<DiagnosticTestResult>> = _diagnostics.asStateFlow()
    private val _isRunningDiagnostics = MutableStateFlow(false)
    val isRunningDiagnostics: StateFlow<Boolean> = _isRunningDiagnostics.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    val projectsState: StateFlow<UiState<List<StudioProjectDoc>>> =
        localRepo.observeProjects(workspaceId)
            .map<List<StudioProjectDoc>, UiState<List<StudioProjectDoc>>> { UiState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                emit(UiState.Error(error.localizedMessage ?: "Failed to load local projects"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val generationsState: StateFlow<UiState<List<GenerationRecordDoc>>> =
        localRepo.observeGenerations(workspaceId)
            .map<List<GenerationRecordDoc>, UiState<List<GenerationRecordDoc>>> { UiState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                emit(UiState.Error(error.localizedMessage ?: "Failed to load local generation history"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val localMediaAssets: StateFlow<List<LocalMediaAssetEntity>> =
        localDao.observeAssets(workspaceId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val checkpoints: StateFlow<List<OrchestrationCheckpointEntity>> =
        localDao.observeCheckpoints(workspaceId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    init {
        refreshKeyConnection()
        viewModelScope.launch {
            localRepo.observeConnectionSettings(workspaceId)
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "Local connection settings error", error)
                }
                .collect { doc ->
                    _keyState.value = _keyState.value.copy(connectionDoc = doc)
                }
        }
    }

    fun refreshKeyConnection() {
        viewModelScope.launch {
            val hasAgnes = keyManager.hasKey(workspaceId, AiServiceKeySlot.AGNES)
            val agnesHint = keyManager.getKeyHint(workspaceId, AiServiceKeySlot.AGNES)
            val hasGemini = keyManager.hasKey(workspaceId, AiServiceKeySlot.GEMINI)
            val geminiHint = keyManager.getKeyHint(workspaceId, AiServiceKeySlot.GEMINI)
            _keyState.value = _keyState.value.copy(
                isChecking = false,
                hasLocalEncryptedKey = hasAgnes,
                keyHint = agnesHint,
                hasGeminiEncryptedKey = hasGemini,
                geminiKeyHint = geminiHint
            )
        }
    }

    fun skipKeySetupForNow() {
        _keyState.value = _keyState.value.copy(setupSkippedForSession = true)
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun validateAndSaveApiKey(rawKey: String, preferredModel: AgnesVideoModel = AgnesVideoModel.FLASH) {
        val clean = rawKey.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            _keyState.value = _keyState.value.copy(
                isValidating = true,
                validationError = null,
                validationMessage = null
            )
            when (val result = agnesClient.validateApiKey(clean)) {
                is AgnesKeyValidationResult.Valid -> {
                    val hint = keyManager.saveKey(workspaceId, clean, AiServiceKeySlot.AGNES)
                    localRepo.saveConnectionStatus(
                        userId = workspaceId,
                        connected = true,
                        keyHint = hint,
                        preferredModel = preferredModel.id,
                        validationStatus = "VALIDATED"
                    )
                    _keyState.value = _keyState.value.copy(
                        isChecking = false,
                        hasLocalEncryptedKey = true,
                        keyHint = hint,
                        isValidating = false,
                        validationMessage = result.detail,
                        validationError = null
                    )
                    _toastMessage.value = "Agnes AI key verified and encrypted ($hint)"
                }
                is AgnesKeyValidationResult.Invalid -> {
                    _keyState.value = _keyState.value.copy(
                        isValidating = false,
                        validationError = result.message
                    )
                }
                is AgnesKeyValidationResult.NetworkError -> {
                    _keyState.value = _keyState.value.copy(
                        isValidating = false,
                        validationError = result.message
                    )
                }
            }
        }
    }

    fun saveApiKeyLocallyOnly(rawKey: String, preferredModel: AgnesVideoModel = AgnesVideoModel.FLASH) {
        val clean = rawKey.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            val hint = keyManager.saveKey(workspaceId, clean, AiServiceKeySlot.AGNES)
            localRepo.saveConnectionStatus(
                userId = workspaceId,
                connected = true,
                keyHint = hint,
                preferredModel = preferredModel.id,
                validationStatus = "SAVED_LOCAL"
            )
            _keyState.value = _keyState.value.copy(
                isChecking = false,
                hasLocalEncryptedKey = true,
                keyHint = hint,
                isValidating = false,
                validationMessage = "Agnes AI key saved encrypted on-device ($hint).",
                validationError = null
            )
            _toastMessage.value = "Agnes AI key encrypted inside the app ($hint)"
        }
    }

    fun disconnectAndDeleteKey() {
        viewModelScope.launch {
            keyManager.deleteKey(workspaceId, AiServiceKeySlot.AGNES)
            localRepo.saveConnectionStatus(
                userId = workspaceId,
                connected = false,
                keyHint = "",
                preferredModel = AgnesVideoModel.FLASH.id,
                validationStatus = "DISCONNECTED"
            )
            _keyState.value = _keyState.value.copy(
                hasLocalEncryptedKey = false,
                keyHint = null,
                validationMessage = "Agnes AI key removed from Android Keystore.",
                validationError = null
            )
        }
    }

    fun validateAndSaveGeminiKey(rawKey: String) {
        val clean = rawKey.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            _keyState.value = _keyState.value.copy(
                isGeminiValidating = true,
                geminiValidationError = null,
                geminiValidationMessage = null
            )
            when (val result = geminiService.validateApiKey(clean)) {
                is GeminiKeyValidationResult.Valid -> {
                    val hint = keyManager.saveKey(workspaceId, clean, AiServiceKeySlot.GEMINI)
                    _keyState.value = _keyState.value.copy(
                        isChecking = false,
                        hasGeminiEncryptedKey = true,
                        geminiKeyHint = hint,
                        isGeminiValidating = false,
                        geminiValidationMessage = result.detail,
                        geminiValidationError = null
                    )
                    _toastMessage.value = "Gemini API key verified and encrypted ($hint)"
                }
                is GeminiKeyValidationResult.Invalid -> {
                    _keyState.value = _keyState.value.copy(
                        isGeminiValidating = false,
                        geminiValidationError = result.message
                    )
                }
                is GeminiKeyValidationResult.NetworkError -> {
                    _keyState.value = _keyState.value.copy(
                        isGeminiValidating = false,
                        geminiValidationError = result.message
                    )
                }
            }
        }
    }

    fun saveGeminiKeyLocallyOnly(rawKey: String) {
        val clean = rawKey.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            val hint = keyManager.saveKey(workspaceId, clean, AiServiceKeySlot.GEMINI)
            _keyState.value = _keyState.value.copy(
                isChecking = false,
                hasGeminiEncryptedKey = true,
                geminiKeyHint = hint,
                isGeminiValidating = false,
                geminiValidationMessage = "Gemini API key saved encrypted on-device ($hint).",
                geminiValidationError = null
            )
            _toastMessage.value = "Gemini API key encrypted inside the app ($hint)"
        }
    }

    fun deleteGeminiKey() {
        viewModelScope.launch {
            keyManager.deleteKey(workspaceId, AiServiceKeySlot.GEMINI)
            _keyState.value = _keyState.value.copy(
                hasGeminiEncryptedKey = false,
                geminiKeyHint = null,
                geminiValidationMessage = "Gemini API key removed from Android Keystore.",
                geminiValidationError = null
            )
        }
    }

    fun observeScenes(projectId: String): Flow<UiState<List<ProjectSceneDoc>>> =
        localRepo.observeScenes(projectId)
            .map<List<ProjectSceneDoc>, UiState<List<ProjectSceneDoc>>> { UiState.Success(it) }
            .catch { error ->
                if (error is CancellationException) throw error
                emit(UiState.Error(error.localizedMessage ?: "Failed to load scenes"))
            }

    fun enhancePromptWithGemini(rawPrompt: String, mode: AgnesGenerationMode, onResult: (String) -> Unit) {
        if (rawPrompt.isBlank()) {
            _toastMessage.value = "Enter an initial idea first so Gemini can enhance it."
            return
        }
        viewModelScope.launch {
            val geminiKey = keyManager.getDecryptedKey(workspaceId, AiServiceKeySlot.GEMINI)
            if (geminiKey.isNullOrBlank()) {
                _toastMessage.value = "Add your Google Gemini API key in Settings to use Prompt Enhance."
                return@launch
            }
            _singleGenState.value = _singleGenState.value.copy(isEnhancingPrompt = true)
            val res = geminiService.enhancePrompt(geminiKey, rawPrompt, mode.label) { partial ->
                onResult(partial)
            }
            _singleGenState.value = _singleGenState.value.copy(isEnhancingPrompt = false)
            res.onSuccess { onResult(it) }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Gemini enhancement failed" }
        }
    }

    fun submitSingleVideoGeneration(
        model: AgnesVideoModel,
        mode: AgnesGenerationMode,
        prompt: String,
        seconds: Int,
        resolution: String,
        aspectRatio: String,
        seedText: String,
        firstFrameInput: String?,
        lastFrameInput: String?,
        imageRefs: List<String>,
        audioRefs: List<String>,
        videoRefs: List<String>
    ) {
        viewModelScope.launch {
            val apiKey = keyManager.getDecryptedKey(workspaceId, AiServiceKeySlot.AGNES)
            if (apiKey.isNullOrBlank()) {
                _singleGenState.value = SingleGenerationUiState(
                    errorMessage = "Please save your personal Agnes API key in Settings first."
                )
                return@launch
            }

            _singleGenState.value = SingleGenerationUiState(
                isSubmitting = true,
                statusLabel = "Preparing media inputs...",
                progress = 5
            )

            val resolvedFirst = firstFrameInput?.let { resolveMediaInput(it, MediaKind.IMAGE) }
            val resolvedLast = lastFrameInput?.let { resolveMediaInput(it, MediaKind.IMAGE) }
            val resolvedImages = imageRefs.mapNotNull { resolveMediaInput(it, MediaKind.IMAGE) }.takeIf { it.isNotEmpty() }
            val resolvedAudios = audioRefs.mapNotNull { resolveMediaInput(it, MediaKind.AUDIO) }.takeIf { it.isNotEmpty() }
            val resolvedVideos = if (model.supportsVideoRef) {
                videoRefs.filter { it.startsWith("http://") || it.startsWith("https://") }.takeIf { it.isNotEmpty() }
            } else null

            val seedVal = seedText.trim().toLongOrNull()
            val req = AgnesVideoCreateRequest(
                model = model.id,
                prompt = prompt.trim(),
                mode = mode.apiValue,
                seconds = seconds,
                size = resolution,
                aspectRatio = aspectRatio,
                seed = seedVal,
                firstFrame = if (mode == AgnesGenerationMode.IMG2VIDEO || mode == AgnesGenerationMode.KEYFRAME) resolvedFirst else null,
                lastFrame = if (mode == AgnesGenerationMode.KEYFRAME) resolvedLast else null,
                images = if (mode == AgnesGenerationMode.REFERENCE) resolvedImages else null,
                audios = if (mode == AgnesGenerationMode.REFERENCE) resolvedAudios else null,
                videos = if (mode == AgnesGenerationMode.REFERENCE) resolvedVideos else null,
                n = 1
            )

            val genId = localRepo.createGenerationRecord(
                GenerationRecordDoc(
                    model = model.id,
                    mode = mode.apiValue,
                    prompt = prompt.trim(),
                    seconds = seconds.toLong(),
                    size = resolution,
                    aspectRatio = aspectRatio,
                    seed = seedVal,
                    status = "queued",
                    progress = 5L
                ),
                userId = workspaceId
            ).getOrNull()

            _singleGenState.value = _singleGenState.value.copy(
                activeGenerationId = genId,
                statusLabel = "Submitting to Agnes ${model.displayName}...",
                progress = 10
            )

            when (val created = agnesClient.createVideo(apiKey, req)) {
                is AgnesCreateResult.Success -> {
                    if (genId != null) {
                        localRepo.updateGenerationRecord(genId) {
                            it.copy(agnesVideoId = created.videoId, status = "in_progress", progress = 15L)
                        }
                    }
                    _singleGenState.value = _singleGenState.value.copy(
                        activeVideoId = created.videoId,
                        statusLabel = "Queued (${created.videoId.take(10)}...)",
                        progress = 15
                    )

                    val pollRes = agnesClient.awaitCompletion(
                        apiKey = apiKey,
                        videoId = created.videoId,
                        modelId = model.id,
                        onProgress = { status, progress ->
                            val pct = (progress ?: 30).coerceIn(10, 95)
                            _singleGenState.value = _singleGenState.value.copy(
                                statusLabel = "Agnes status: $status",
                                progress = pct
                            )
                            if (genId != null) {
                                localRepo.updateGenerationRecord(genId) {
                                    it.copy(status = status, progress = pct.toLong())
                                }
                            }
                        }
                    )

                    handleTerminalSinglePoll(genId, created.videoId, pollRes)
                }
                is AgnesCreateResult.Unauthorized -> failSingleGen(genId, created.message)
                is AgnesCreateResult.RateLimited -> failSingleGen(genId, created.message)
                is AgnesCreateResult.UnsupportedMedia -> failSingleGen(genId, created.message)
                is AgnesCreateResult.TimeoutUncertain -> failSingleGen(genId, created.message)
                is AgnesCreateResult.Error -> failSingleGen(genId, created.message)
            }
        }
    }

    private suspend fun handleTerminalSinglePoll(
        genId: String?,
        videoId: String,
        pollRes: AgnesPollResult
    ) {
        when (pollRes) {
            is AgnesPollResult.Status -> {
                val url = pollRes.url
                if (pollRes.status == "completed" && !url.isNullOrBlank()) {
                    _singleGenState.value = _singleGenState.value.copy(
                        statusLabel = "Downloading & validating clip...",
                        progress = 96
                    )
                    val outFile = File(mediaManager.mediaRootDir(), "agnes_${videoId}_${System.currentTimeMillis()}.mp4")
                    val dl = agnesClient.downloadVideoToFile(url, outFile)
                    val localPath = dl.getOrNull()?.absolutePath
                    val inspection = dl.getOrNull()?.let {
                        mediaManager.inspectLocalVideoFile(it, "gallery", videoId)
                    }

                    if (genId != null) {
                        localRepo.updateGenerationRecord(genId) {
                            it.copy(
                                status = "completed",
                                progress = 100L,
                                resultUrl = url,
                                localFilePath = localPath,
                                thumbnailPath = inspection?.firstFramePath
                            )
                        }
                    }
                    _singleGenState.value = SingleGenerationUiState(
                        isSubmitting = false,
                        activeGenerationId = genId,
                        activeVideoId = videoId,
                        statusLabel = "Completed",
                        progress = 100,
                        resultUrl = url,
                        localVideoPath = localPath
                    )
                } else {
                    failSingleGen(genId, pollRes.errorMessage ?: "Generation failed (${pollRes.status})")
                }
            }
            is AgnesPollResult.Unauthorized -> failSingleGen(genId, pollRes.message)
            is AgnesPollResult.RateLimited -> failSingleGen(genId, pollRes.message)
            is AgnesPollResult.Error -> failSingleGen(genId, pollRes.message)
        }
    }

    private suspend fun failSingleGen(genId: String?, message: String) {
        if (genId != null) {
            localRepo.updateGenerationRecord(genId) {
                it.copy(status = "failed", errorMessage = message.take(480))
            }
        }
        _singleGenState.value = SingleGenerationUiState(
            isSubmitting = false,
            activeGenerationId = genId,
            errorMessage = message
        )
    }

    private suspend fun resolveMediaInput(input: String, kind: MediaKind): String? {
        val trimmed = input.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("data:")) {
            return trimmed
        }
        return when (kind) {
            MediaKind.IMAGE -> mediaManager.encodeImageToDataUri(trimmed).getOrNull()
            MediaKind.AUDIO -> mediaManager.encodeAudioToDataUri(trimmed, "audio/mpeg").getOrNull()
            MediaKind.VIDEO -> null
        }
    }

    fun importPickedMedia(uri: Uri, kind: MediaKind) {
        viewModelScope.launch {
            val inspected = mediaManager.inspectAndCachePickedMedia(uri, kind)
            if (!inspected.isValid) {
                _toastMessage.value = inspected.validationNote ?: "Invalid media file"
            }
            localDao.upsertAsset(
                LocalMediaAssetEntity(
                    id = inspected.id,
                    userId = workspaceId,
                    kind = inspected.kind.name,
                    uriString = inspected.uriString,
                    displayName = inspected.displayName,
                    mimeType = inspected.mimeType,
                    sizeBytes = inspected.sizeBytes,
                    width = inspected.width,
                    height = inspected.height,
                    durationMs = inspected.durationMs,
                    localCachedPath = inspected.localCachedPath,
                    externalUrl = inspected.externalUrl,
                    createdAtMs = System.currentTimeMillis()
                )
            )
            _toastMessage.value = if (inspected.isValid) {
                "Added ${inspected.displayName} to Media Vault"
            } else {
                inspected.validationNote
            }
        }
    }

    fun addExternalUrlAsset(url: String, kind: MediaKind, label: String) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://") && !trimmed.startsWith("http://")) {
            _toastMessage.value = "Enter a valid HTTP/HTTPS media URL."
            return
        }
        viewModelScope.launch {
            localDao.upsertAsset(
                LocalMediaAssetEntity(
                    id = "url_${System.currentTimeMillis()}",
                    userId = workspaceId,
                    kind = kind.name,
                    uriString = trimmed,
                    displayName = label.ifBlank { trimmed.substringAfterLast('/').take(28).ifBlank { "Remote ${kind.name}" } },
                    mimeType = when (kind) {
                        MediaKind.IMAGE -> "image/jpeg"
                        MediaKind.AUDIO -> "audio/mpeg"
                        MediaKind.VIDEO -> "video/mp4"
                    },
                    sizeBytes = 0L,
                    width = null,
                    height = null,
                    durationMs = null,
                    localCachedPath = null,
                    externalUrl = trimmed,
                    createdAtMs = System.currentTimeMillis()
                )
            )
            _toastMessage.value = "Saved remote media URL"
        }
    }

    fun deleteMediaAsset(assetId: String) {
        viewModelScope.launch {
            localDao.deleteAsset(assetId)
        }
    }

    fun generateAiReferenceImage(
        prompt: String,
        aspectRatio: String,
        size: StudioImageSize,
        provider: ImageGenerationProvider = ImageGenerationProvider.GEMINI
    ) {
        if (prompt.isBlank()) return
        viewModelScope.launch {
            _aiImageState.value = UiState.Loading

            val bmpResult = when (provider) {
                ImageGenerationProvider.GEMINI -> {
                    val geminiKey = keyManager.getDecryptedKey(workspaceId, AiServiceKeySlot.GEMINI)
                    if (geminiKey.isNullOrBlank()) {
                        _aiImageState.value = UiState.Error(
                            "Google Gemini API key is required for Gemini Image Studio. Add it in Settings or switch to Agnes Image 2.5."
                        )
                        return@launch
                    }
                    geminiService.generateReferenceImage(geminiKey, prompt, aspectRatio, size)
                }
                ImageGenerationProvider.AGNES -> {
                    val agnesKey = keyManager.getDecryptedKey(workspaceId, AiServiceKeySlot.AGNES)
                    if (agnesKey.isNullOrBlank()) {
                        _aiImageState.value = UiState.Error(
                            "Agnes AI API key is required for Agnes Image 2.5 Flash. Add it in Settings."
                        )
                        return@launch
                    }
                    when (val res = agnesClient.generateImage(agnesKey, prompt, aspectRatio, size.label)) {
                        is AgnesImageResult.Success -> runCatching {
                            BitmapFactory.decodeByteArray(res.imageBytes, 0, res.imageBytes.size)
                                ?: throw IllegalStateException("Failed to decode Agnes image output.")
                        }
                        is AgnesImageResult.Unauthorized -> Result.failure(IllegalStateException(res.message))
                        is AgnesImageResult.RateLimited -> Result.failure(IllegalStateException(res.message))
                        is AgnesImageResult.Error -> Result.failure(IllegalStateException(res.message))
                    }
                }
            }

            bmpResult.onSuccess { bmp ->
                val prefix = if (provider == ImageGenerationProvider.AGNES) "agnes_img_${size.label}" else "gemini_img_${size.label}"
                val file = mediaManager.saveBitmapToStudioMedia(bmp, prefix)
                val entity = LocalMediaAssetEntity(
                    id = "ai_img_${System.currentTimeMillis()}",
                    userId = workspaceId,
                    kind = MediaKind.IMAGE.name,
                    uriString = Uri.fromFile(file).toString(),
                    displayName = "AI ${size.label}: ${prompt.take(22)}",
                    mimeType = "image/jpeg",
                    sizeBytes = file.length(),
                    width = bmp.width,
                    height = bmp.height,
                    durationMs = null,
                    localCachedPath = file.absolutePath,
                    externalUrl = null,
                    createdAtMs = System.currentTimeMillis()
                )
                localDao.upsertAsset(entity)
                _aiImageState.value = UiState.Success(entity)
                _toastMessage.value = "Generated ${size.label} reference image saved to Media Vault"
            }.onFailure { err ->
                _aiImageState.value = UiState.Error(err.localizedMessage ?: "Image generation failed")
            }
        }
    }

    fun generateAiVoiceover(scriptText: String, voice: GeminiTtsVoice = GeminiTtsVoice.KORE) {
        if (scriptText.isBlank()) return
        viewModelScope.launch {
            val geminiKey = keyManager.getDecryptedKey(workspaceId, AiServiceKeySlot.GEMINI)
            if (geminiKey.isNullOrBlank()) {
                _aiTtsState.value = UiState.Error(
                    "Google Gemini API key is required for AI Voiceover (TTS). Add your Gemini key in Settings."
                )
                return@launch
            }
            _aiTtsState.value = UiState.Loading
            val res = geminiService.generateTtsAudioBytes(geminiKey, scriptText, voice)
            res.onSuccess { (bytes, mime) ->
                val ext = when {
                    "wav" in mime.lowercase() -> "wav"
                    "ogg" in mime.lowercase() -> "ogg"
                    else -> "mp3"
                }
                val file = File(mediaManager.mediaRootDir(), "voiceover_${System.currentTimeMillis()}.$ext")
                FileOutputStream(file).use { it.write(bytes) }
                val entity = LocalMediaAssetEntity(
                    id = "ai_vo_${System.currentTimeMillis()}",
                    userId = workspaceId,
                    kind = MediaKind.AUDIO.name,
                    uriString = Uri.fromFile(file).toString(),
                    displayName = "Voiceover (${voice.voiceName}): ${scriptText.take(18)}",
                    mimeType = mime,
                    sizeBytes = file.length(),
                    width = null,
                    height = null,
                    durationMs = null,
                    localCachedPath = file.absolutePath,
                    externalUrl = null,
                    createdAtMs = System.currentTimeMillis()
                )
                localDao.upsertAsset(entity)
                _aiTtsState.value = UiState.Success(entity)
                _toastMessage.value = "Voiceover (${voice.voiceName}) saved to Media Vault"
            }.onFailure { err ->
                _aiTtsState.value = UiState.Error(err.localizedMessage ?: "TTS voiceover failed")
            }
        }
    }

    fun generateStoryboardPreview(
        title: String,
        concept: String,
        targetSeconds: Int,
        continuity: ProjectContinuityContext
    ) {
        viewModelScope.launch {
            val geminiKey = keyManager.getDecryptedKey(workspaceId, AiServiceKeySlot.GEMINI)
            if (geminiKey.isNullOrBlank()) {
                _storyboardDraft.value = UiState.Error(
                    "Google Gemini API key is required to auto-plan storyboards. Add it in Settings."
                )
                return@launch
            }
            _storyboardDraft.value = UiState.Loading
            val durations = DurationPlanner.planSceneDurations(targetSeconds)
            val res = geminiService.generateStoryboard(geminiKey, title, concept, durations, continuity)
            res.onSuccess { list ->
                _storyboardDraft.value = UiState.Success(list)
            }.onFailure { err ->
                _storyboardDraft.value = UiState.Error(err.localizedMessage ?: "Storyboard generation failed")
            }
        }
    }

    fun createAndLaunchLongProject(
        title: String,
        model: AgnesVideoModel,
        aspectRatio: String,
        resolution: String,
        targetSeconds: Int,
        continuity: ProjectContinuityContext,
        draftScenes: List<StoryboardSceneDraft>,
        startImmediately: Boolean,
        onCreated: (String) -> Unit
    ) {
        viewModelScope.launch {
            if (startImmediately && !keyManager.hasKey(workspaceId, AiServiceKeySlot.AGNES)) {
                _toastMessage.value = "Save your Agnes AI API key in Settings before starting video production."
                return@launch
            }
            val durations = if (draftScenes.isNotEmpty()) {
                draftScenes.map { it.durationSec }
            } else {
                DurationPlanner.planSceneDurations(targetSeconds)
            }
            val scenes = durations.mapIndexed { idx, dur ->
                val draft = draftScenes.getOrNull(idx)
                ProjectSceneDoc(
                    orderIndex = idx.toLong(),
                    durationSec = dur.toLong(),
                    mode = if (idx == 0) AgnesGenerationMode.TEXT.apiValue else AgnesGenerationMode.IMG2VIDEO.apiValue,
                    prompt = draft?.prompt ?: "$title — Scene ${idx + 1}",
                    cameraInstruction = draft?.cameraInstruction ?: continuity.cameraStyle,
                    lightingInstruction = draft?.lightingInstruction ?: continuity.lighting,
                    sceneObjective = draft?.sceneObjective ?: "",
                    sceneSummary = draft?.sceneSummary ?: "",
                    subtitleText = draft?.subtitleText?.takeIf { it.isNotBlank() },
                    status = "PENDING"
                )
            }

            val project = StudioProjectDoc(
                title = title.ifBlank { "Untitled Production" },
                projectType = "LONG_VIDEO",
                model = model.id,
                aspectRatio = aspectRatio,
                resolution = resolution,
                targetDurationSec = durations.sum().toLong(),
                sceneCount = scenes.size.toLong(),
                completedScenes = 0L,
                status = if (startImmediately) "RUNNING" else "DRAFT",
                continuityCharacters = continuity.characters,
                continuityClothing = continuity.clothing,
                continuityEnvironment = continuity.environment,
                continuityTimeOfDay = continuity.timeOfDay,
                continuityLighting = continuity.lighting,
                continuityVisualStyle = continuity.visualStyle,
                continuityCameraStyle = continuity.cameraStyle
            )

            localRepo.createProjectWithScenes(project, scenes, workspaceId)
                .onSuccess { projectId ->
                    if (startImmediately) {
                        LongVideoOrchestratorWorker.enqueueProjectProduction(appContext, projectId, workspaceId)
                    }
                    onCreated(projectId)
                }
                .onFailure { err ->
                    _toastMessage.value = err.localizedMessage ?: "Failed to save project locally"
                }
        }
    }

    fun startOrResumeProject(projectId: String) {
        viewModelScope.launch {
            localRepo.updateProject(projectId) {
                it.copy(status = "RUNNING", lastError = null)
            }
            LongVideoOrchestratorWorker.enqueueProjectProduction(appContext, projectId, workspaceId)
        }
    }

    fun pauseProject(projectId: String) {
        viewModelScope.launch {
            localRepo.updateProject(projectId) {
                it.copy(status = "PAUSED")
            }
            LongVideoOrchestratorWorker.cancelProjectProduction(appContext, projectId)
        }
    }

    fun cancelProject(projectId: String) {
        viewModelScope.launch {
            localRepo.updateProject(projectId) {
                it.copy(status = "CANCELLED")
            }
            LongVideoOrchestratorWorker.cancelProjectProduction(appContext, projectId)
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            LongVideoOrchestratorWorker.cancelProjectProduction(appContext, projectId)
            localRepo.deleteProject(projectId)
        }
    }

    fun updateScenePrompt(projectId: String, sceneId: String, prompt: String, camera: String, lighting: String, subtitle: String) {
        viewModelScope.launch {
            localRepo.updateScene(sceneId) {
                it.copy(
                    prompt = prompt.trim(),
                    cameraInstruction = camera.trim(),
                    lightingInstruction = lighting.trim(),
                    subtitleText = subtitle.trim().takeIf { s -> s.isNotBlank() }
                )
            }
            _toastMessage.value = "Scene updated"
        }
    }

    fun regenerateScene(projectId: String, scene: ProjectSceneDoc, allScenes: List<ProjectSceneDoc>) {
        viewModelScope.launch {
            localRepo.updateScene(scene.id) {
                it.copy(
                    status = "PENDING",
                    agnesVideoId = null,
                    errorMessage = null,
                    progress = 0L
                )
            }
            val downstream = allScenes.filter { it.orderIndex > scene.orderIndex }
            downstream.forEach { ds ->
                if (ds.orderIndex == scene.orderIndex + 1) {
                    localRepo.updateScene(ds.id) {
                        it.copy(sourceFrameSceneId = scene.id)
                    }
                }
            }
            LongVideoOrchestratorWorker.enqueueProjectProduction(
                appContext,
                projectId,
                workspaceId,
                singleSceneId = scene.id
            )
        }
    }

    fun reorderScene(projectId: String, sceneA: ProjectSceneDoc, sceneB: ProjectSceneDoc) {
        viewModelScope.launch {
            localRepo.reorderScenes(sceneA.id, sceneA.orderIndex, sceneB.id, sceneB.orderIndex)
        }
    }

    fun exportProjectTimeline(
        projectId: String,
        projectTitle: String,
        clips: List<TimelineClipConfig>,
        backgroundMusicUri: Uri?,
        voiceoverUri: Uri?
    ) {
        viewModelScope.launch {
            _exportProgress.value = 0
            _exportResult.value = UiState.Loading
            val outFile = File(mediaManager.projectDir(projectId), "exports/${projectId}_final.mp4")
            val res = timelineEngine.buildAndExportComposition(
                clips = clips,
                backgroundMusicUri = backgroundMusicUri,
                voiceoverUri = voiceoverUri,
                outputFile = outFile,
                onProgress = { pct -> _exportProgress.value = pct }
            )
            _exportProgress.value = null
            res.onSuccess { output ->
                val uriStr = Uri.fromFile(output.mp4File).toString()
                localRepo.updateProject(projectId) {
                    it.copy(exportedVideoUri = uriStr)
                }
                _exportResult.value = UiState.Success(output)
                _toastMessage.value = "MP4 exported successfully!"
            }.onFailure { err ->
                _exportResult.value = UiState.Error(err.localizedMessage ?: "Export failed")
            }
        }
    }

    fun saveExportToGallery(file: File, title: String) {
        viewModelScope.launch {
            timelineEngine.saveVideoToAndroidGallery(file, title)
                .onSuccess { uri ->
                    _toastMessage.value = "Saved to Android Gallery: $uri"
                }
                .onFailure { err ->
                    _toastMessage.value = "Gallery save failed: ${err.localizedMessage}"
                }
        }
    }

    fun sendDirectorChatMessage(userMessage: String) {
        if (userMessage.isBlank()) return
        viewModelScope.launch {
            val geminiKey = keyManager.getDecryptedKey(workspaceId, AiServiceKeySlot.GEMINI)
            if (geminiKey.isNullOrBlank()) {
                _toastMessage.value = "Add your Google Gemini API key in Settings to chat with Director AI."
                return@launch
            }
            val currentHistory = _chatMessages.value
            val pairHistory = currentHistory.map { it.isUser to it.text }
            _chatMessages.value = currentHistory + DirectorChatMessage(true, userMessage) + DirectorChatMessage(false, "")
            _isChatStreaming.value = true

            val res = geminiService.chatWithDirector(geminiKey, pairHistory, userMessage) { partial ->
                val list = _chatMessages.value.toMutableList()
                if (list.isNotEmpty()) {
                    list[list.lastIndex] = DirectorChatMessage(false, partial)
                    _chatMessages.value = list
                }
            }
            _isChatStreaming.value = false
            res.onFailure { err ->
                val list = _chatMessages.value.toMutableList()
                if (list.isNotEmpty()) {
                    list[list.lastIndex] = DirectorChatMessage(false, "Error: ${err.localizedMessage}")
                    _chatMessages.value = list
                }
            }
        }
    }

    /**
     * Runs verification checks across BOTH Agnes AI (Video & Image) and Google Gemini (Image, TTS Audio, Director).
     */
    fun runApiDiagnostics(includeLiveFlashGeneration: Boolean = false) {
        viewModelScope.launch {
            _isRunningDiagnostics.value = true
            val results = mutableListOf<DiagnosticTestResult>()

            // 1. Agnes Invalid Key Rejection
            val invalidAgnes = agnesClient.validateApiKey("agnes_invalid_key_test_000")
            results.add(
                DiagnosticTestResult(
                    testName = "Agnes Invalid Key Rejection",
                    passed = invalidAgnes is AgnesKeyValidationResult.Invalid,
                    details = invalidAgnes.toString()
                )
            )

            // 2. Saved Agnes Key Authentication
            val savedAgnesKey = keyManager.getDecryptedKey(workspaceId, AiServiceKeySlot.AGNES)
            if (savedAgnesKey.isNullOrBlank()) {
                results.add(
                    DiagnosticTestResult(
                        testName = "Agnes Video & Image Key",
                        passed = false,
                        details = "Not configured in Android Keystore."
                    )
                )
            } else {
                val validRes = agnesClient.validateApiKey(savedAgnesKey)
                results.add(
                    DiagnosticTestResult(
                        testName = "Agnes Video & Image Key",
                        passed = validRes is AgnesKeyValidationResult.Valid,
                        details = validRes.toString()
                    )
                )

                // 3. Unsupported model/media capability guard
                val badReq = AgnesVideoCreateRequest(
                    model = AgnesVideoModel.FLASH.id,
                    prompt = "Diagnostic validation",
                    mode = AgnesGenerationMode.REFERENCE.apiValue,
                    seconds = 5,
                    size = "2K",
                    videos = listOf("https://example.com/clip.mp4")
                )
                val badRes = agnesClient.createVideo(savedAgnesKey, badReq)
                results.add(
                    DiagnosticTestResult(
                        testName = "Unsupported Capability Guard (Flash 2K + Video Ref)",
                        passed = badRes is AgnesCreateResult.UnsupportedMedia,
                        details = badRes.toString()
                    )
                )

                // 4. Optional Live Flash Text-to-Video submission
                if (includeLiveFlashGeneration) {
                    val liveReq = AgnesVideoCreateRequest(
                        model = AgnesVideoModel.FLASH.id,
                        prompt = "Slow cinematic pan over calm ocean waves at sunrise, 4K film grain",
                        mode = AgnesGenerationMode.TEXT.apiValue,
                        seconds = 4,
                        size = "720P",
                        aspectRatio = "16:9",
                        n = 1
                    )
                    val createRes = agnesClient.createVideo(savedAgnesKey, liveReq)
                    if (createRes is AgnesCreateResult.Success) {
                        val pollRes = agnesClient.awaitCompletion(savedAgnesKey, createRes.videoId, AgnesVideoModel.FLASH.id, maxAttempts = 36)
                        results.add(
                            DiagnosticTestResult(
                                testName = "Live Text-to-Video (agnes-video-2.5-flash)",
                                passed = pollRes is AgnesPollResult.Status && pollRes.status == "completed",
                                details = "video_id=${createRes.videoId} -> $pollRes"
                            )
                        )
                    } else {
                        results.add(
                            DiagnosticTestResult(
                                testName = "Live Text-to-Video (agnes-video-2.5-flash)",
                                passed = false,
                                details = createRes.toString()
                            )
                        )
                    }
                }
            }

            // 5. Gemini Invalid Key Rejection & Saved Gemini Key Authentication (Image / TTS Audio / Director)
            val invalidGemini = geminiService.validateApiKey("AIzaInvalidTestKey000")
            results.add(
                DiagnosticTestResult(
                    testName = "Gemini Invalid Key Rejection",
                    passed = invalidGemini is GeminiKeyValidationResult.Invalid,
                    details = invalidGemini.toString()
                )
            )

            val savedGeminiKey = keyManager.getDecryptedKey(workspaceId, AiServiceKeySlot.GEMINI)
            if (savedGeminiKey.isNullOrBlank()) {
                results.add(
                    DiagnosticTestResult(
                        testName = "Gemini Audio (TTS), Image & Director Key",
                        passed = false,
                        details = "Not configured in Android Keystore."
                    )
                )
            } else {
                val validGemini = geminiService.validateApiKey(savedGeminiKey)
                results.add(
                    DiagnosticTestResult(
                        testName = "Gemini Audio (TTS), Image & Director Key",
                        passed = validGemini is GeminiKeyValidationResult.Valid,
                        details = validGemini.toString()
                    )
                )
            }

            // 6. Duration Decomposition Planner
            val plan300 = DurationPlanner.planSceneDurations(300)
            results.add(
                DiagnosticTestResult(
                    testName = "Long Video Duration Planner (300s)",
                    passed = plan300.sum() == 300 && plan300.all { it in listOf(4, 5, 6, 8, 10, 12) },
                    details = "300s -> ${plan300.size} scenes (${plan300.joinToString("+")})"
                )
            )

            _diagnostics.value = results
            _isRunningDiagnostics.value = false
        }
    }

    companion object {
        private const val TAG = "StudioViewModel"
    }
}
