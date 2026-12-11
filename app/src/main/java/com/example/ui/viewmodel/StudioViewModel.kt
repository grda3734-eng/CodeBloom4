package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.agnes.AgnesApiClient
import com.example.data.agnes.AgnesCreateResult
import com.example.data.agnes.AgnesGenerationMode
import com.example.data.agnes.AgnesKeyValidationResult
import com.example.data.agnes.AgnesPollResult
import com.example.data.agnes.AgnesVideoCreateRequest
import com.example.data.agnes.AgnesVideoModel
import com.example.data.ai.GeminiStudioService
import com.example.data.ai.ProjectContinuityContext
import com.example.data.ai.StoryboardSceneDraft
import com.example.data.ai.StudioImageSize
import com.example.data.firebase.AgnesConnectionDoc
import com.example.data.firebase.GenerationRecordDoc
import com.example.data.firebase.ProjectSceneDoc
import com.example.data.firebase.StudioFirestoreRepository
import com.example.data.firebase.StudioProjectDoc
import com.example.data.local.DurationPlanner
import com.example.data.local.LocalMediaAssetEntity
import com.example.data.local.OrchestrationCheckpointEntity
import com.example.data.local.StudioLocalDao
import com.example.media.ExportOutput
import com.example.media.MediaAssetManager
import com.example.media.MediaKind
import com.example.media.TimelineClipConfig
import com.example.media.VideoTimelineEngine
import com.example.security.SecureApiKeyManager
import com.example.worker.LongVideoOrchestratorWorker
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import com.google.firebase.firestore.FirebaseFirestoreException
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
    val firestoreDoc: AgnesConnectionDoc? = null,
    val isValidating: Boolean = false,
    val validationMessage: String? = null,
    val validationError: String? = null,
    val setupSkippedForSession: Boolean = false
) {
    val isConnected: Boolean
        get() = hasLocalEncryptedKey && (firestoreDoc?.connected == true || keyHint != null)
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
    private val firestoreRepo: StudioFirestoreRepository,
    private val localDao: StudioLocalDao,
    private val keyManager: SecureApiKeyManager,
    private val agnesClient: AgnesApiClient,
    private val geminiService: GeminiStudioService,
    private val mediaManager: MediaAssetManager,
    private val timelineEngine: VideoTimelineEngine,
    val currentUserId: String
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
        firestoreRepo.observeProjects(currentUserId)
            .map<List<StudioProjectDoc>, UiState<List<StudioProjectDoc>>> { UiState.Success(it) }
            .catch { error ->
                val fsErr = unwrapFirestoreError(error)
                if (fsErr == null && error is CancellationException) throw error
                emit(UiState.Error((fsErr ?: error).localizedMessage ?: "Failed to load projects"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val generationsState: StateFlow<UiState<List<GenerationRecordDoc>>> =
        firestoreRepo.observeGenerations(currentUserId)
            .map<List<GenerationRecordDoc>, UiState<List<GenerationRecordDoc>>> { UiState.Success(it) }
            .catch { error ->
                val fsErr = unwrapFirestoreError(error)
                if (fsErr == null && error is CancellationException) throw error
                emit(UiState.Error((fsErr ?: error).localizedMessage ?: "Failed to load generation history"))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val localMediaAssets: StateFlow<List<LocalMediaAssetEntity>> =
        localDao.observeAssets(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val checkpoints: StateFlow<List<OrchestrationCheckpointEntity>> =
        localDao.observeCheckpoints(currentUserId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    init {
        refreshKeyConnection()
        viewModelScope.launch {
            firestoreRepo.observeConnectionSettings(currentUserId)
                .catch { error ->
                    val fsErr = unwrapFirestoreError(error)
                    if (fsErr == null && error is CancellationException) throw error
                    Log.w(TAG, "Connection settings listener error", fsErr ?: error)
                }
                .collect { doc ->
                    _keyState.value = _keyState.value.copy(firestoreDoc = doc)
                }
        }
    }

    fun refreshKeyConnection() {
        viewModelScope.launch {
            val hasKey = keyManager.hasKey(currentUserId)
            val hint = keyManager.getKeyHint(currentUserId)
            _keyState.value = _keyState.value.copy(
                isChecking = false,
                hasLocalEncryptedKey = hasKey,
                keyHint = hint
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
        viewModelScope.launch {
            _keyState.value = _keyState.value.copy(
                isValidating = true,
                validationError = null,
                validationMessage = null
            )
            when (val result = agnesClient.validateApiKey(rawKey)) {
                is AgnesKeyValidationResult.Valid -> {
                    val hint = keyManager.saveKey(currentUserId, rawKey)
                    firestoreRepo.saveConnectionStatus(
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

    fun disconnectAndDeleteKey() {
        viewModelScope.launch {
            keyManager.deleteKey(currentUserId)
            firestoreRepo.saveConnectionStatus(
                connected = false,
                keyHint = "",
                preferredModel = AgnesVideoModel.FLASH.id,
                validationStatus = "DISCONNECTED"
            )
            _keyState.value = _keyState.value.copy(
                hasLocalEncryptedKey = false,
                keyHint = null,
                validationMessage = "Personal API key removed from Android Keystore.",
                validationError = null
            )
        }
    }

    fun observeScenes(projectId: String): Flow<UiState<List<ProjectSceneDoc>>> =
        firestoreRepo.observeScenes(currentUserId, projectId)
            .map<List<ProjectSceneDoc>, UiState<List<ProjectSceneDoc>>> { UiState.Success(it) }
            .catch { error ->
                val fsErr = unwrapFirestoreError(error)
                if (fsErr == null && error is CancellationException) throw error
                emit(UiState.Error((fsErr ?: error).localizedMessage ?: "Failed to load scenes"))
            }

    fun enhancePromptWithGemini(rawPrompt: String, mode: AgnesGenerationMode, onResult: (String) -> Unit) {
        if (rawPrompt.isBlank()) {
            _toastMessage.value = "Enter an initial idea first so Gemini can enhance it."
            return
        }
        viewModelScope.launch {
            _singleGenState.value = _singleGenState.value.copy(isEnhancingPrompt = true)
            val res = geminiService.enhancePrompt(rawPrompt, mode.label) { partial ->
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
            val apiKey = keyManager.getDecryptedKey(currentUserId)
            if (apiKey.isNullOrBlank()) {
                _singleGenState.value = SingleGenerationUiState(
                    errorMessage = "Please connect your personal Agnes API key in Settings first."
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

            val genId = firestoreRepo.createGenerationRecord(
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
                )
            ).getOrNull()

            _singleGenState.value = _singleGenState.value.copy(
                activeGenerationId = genId,
                statusLabel = "Submitting to Agnes ${model.displayName}...",
                progress = 10
            )

            when (val created = agnesClient.createVideo(apiKey, req)) {
                is AgnesCreateResult.Success -> {
                    if (genId != null) {
                        firestoreRepo.updateGenerationRecord(
                            genId,
                            mapOf("agnesVideoId" to created.videoId, "status" to "in_progress", "progress" to 15L)
                        )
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
                                firestoreRepo.updateGenerationRecord(
                                    genId,
                                    mapOf("status" to status, "progress" to pct.toLong())
                                )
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
                        firestoreRepo.updateGenerationRecord(
                            genId,
                            mapOf(
                                "status" to "completed",
                                "progress" to 100L,
                                "resultUrl" to url,
                                "localFilePath" to localPath,
                                "thumbnailPath" to inspection?.firstFramePath
                            )
                        )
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
            firestoreRepo.updateGenerationRecord(
                genId,
                mapOf("status" to "failed", "errorMessage" to message.take(480))
            )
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
                    userId = currentUserId,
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
                    userId = currentUserId,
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

    fun generateAiReferenceImage(prompt: String, aspectRatio: String, size: StudioImageSize) {
        if (prompt.isBlank()) return
        viewModelScope.launch {
            _aiImageState.value = UiState.Loading
            val res = geminiService.generateReferenceImage(prompt, aspectRatio, size)
            res.onSuccess { bmp ->
                val file = mediaManager.saveBitmapToStudioMedia(bmp, "nano_banana_${size.label}")
                val entity = LocalMediaAssetEntity(
                    id = "ai_img_${System.currentTimeMillis()}",
                    userId = currentUserId,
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

    fun generateAiVoiceover(scriptText: String) {
        if (scriptText.isBlank()) return
        viewModelScope.launch {
            _aiTtsState.value = UiState.Loading
            val res = geminiService.generateTtsAudioBytes(scriptText)
            res.onSuccess { (bytes, mime) ->
                val ext = if ("wav" in mime) "wav" else "mp3"
                val file = File(mediaManager.mediaRootDir(), "voiceover_${System.currentTimeMillis()}.$ext")
                FileOutputStream(file).use { it.write(bytes) }
                val entity = LocalMediaAssetEntity(
                    id = "ai_vo_${System.currentTimeMillis()}",
                    userId = currentUserId,
                    kind = MediaKind.AUDIO.name,
                    uriString = Uri.fromFile(file).toString(),
                    displayName = "Voiceover: ${scriptText.take(20)}",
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
                _toastMessage.value = "Voiceover saved to Media Vault"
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
            _storyboardDraft.value = UiState.Loading
            val durations = DurationPlanner.planSceneDurations(targetSeconds)
            val res = geminiService.generateStoryboard(title, concept, durations, continuity)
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

            firestoreRepo.createProjectWithScenes(project, scenes)
                .onSuccess { projectId ->
                    if (startImmediately) {
                        LongVideoOrchestratorWorker.enqueueProjectProduction(appContext, projectId, currentUserId)
                    }
                    onCreated(projectId)
                }
                .onFailure { err ->
                    _toastMessage.value = err.localizedMessage ?: "Failed to save project"
                }
        }
    }

    fun startOrResumeProject(projectId: String) {
        viewModelScope.launch {
            firestoreRepo.updateProjectFields(projectId, mapOf("status" to "RUNNING", "lastError" to null))
            LongVideoOrchestratorWorker.enqueueProjectProduction(appContext, projectId, currentUserId)
        }
    }

    fun pauseProject(projectId: String) {
        viewModelScope.launch {
            firestoreRepo.updateProjectFields(projectId, mapOf("status" to "PAUSED"))
            LongVideoOrchestratorWorker.cancelProjectProduction(appContext, projectId)
        }
    }

    fun cancelProject(projectId: String) {
        viewModelScope.launch {
            firestoreRepo.updateProjectFields(projectId, mapOf("status" to "CANCELLED"))
            LongVideoOrchestratorWorker.cancelProjectProduction(appContext, projectId)
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            LongVideoOrchestratorWorker.cancelProjectProduction(appContext, projectId)
            firestoreRepo.deleteProject(projectId)
        }
    }

    fun updateScenePrompt(projectId: String, sceneId: String, prompt: String, camera: String, lighting: String, subtitle: String) {
        viewModelScope.launch {
            firestoreRepo.updateSceneFields(
                projectId,
                sceneId,
                mapOf(
                    "prompt" to prompt.trim(),
                    "cameraInstruction" to camera.trim(),
                    "lightingInstruction" to lighting.trim(),
                    "subtitleText" to subtitle.trim().takeIf { it.isNotBlank() }
                )
            )
            _toastMessage.value = "Scene updated"
        }
    }

    fun regenerateScene(projectId: String, scene: ProjectSceneDoc, allScenes: List<ProjectSceneDoc>) {
        viewModelScope.launch {
            firestoreRepo.updateSceneFields(
                projectId,
                scene.id,
                mapOf(
                    "status" to "PENDING",
                    "agnesVideoId" to null,
                    "errorMessage" to null,
                    "progress" to 0L
                )
            )
            // Mark downstream scenes that depended on this scene's last frame as needing updated frame linkage
            val downstream = allScenes.filter { it.orderIndex > scene.orderIndex }
            downstream.forEach { ds ->
                if (ds.orderIndex == scene.orderIndex + 1) {
                    firestoreRepo.updateSceneFields(
                        projectId,
                        ds.id,
                        mapOf("sourceFrameSceneId" to scene.id)
                    )
                }
            }
            LongVideoOrchestratorWorker.enqueueProjectProduction(
                appContext,
                projectId,
                currentUserId,
                singleSceneId = scene.id
            )
        }
    }

    fun reorderScene(projectId: String, sceneA: ProjectSceneDoc, sceneB: ProjectSceneDoc) {
        viewModelScope.launch {
            firestoreRepo.updateSceneFields(projectId, sceneA.id, mapOf("orderIndex" to sceneB.orderIndex))
            firestoreRepo.updateSceneFields(projectId, sceneB.id, mapOf("orderIndex" to sceneA.orderIndex))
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
                firestoreRepo.updateProjectFields(
                    projectId,
                    mapOf("exportedVideoUri" to Uri.fromFile(output.mp4File).toString())
                )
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
        val currentHistory = _chatMessages.value
        val sdkHistory: List<Content> = currentHistory.map { msg ->
            content(if (msg.isUser) "user" else "model") { text(msg.text) }
        }
        _chatMessages.value = currentHistory + DirectorChatMessage(true, userMessage) + DirectorChatMessage(false, "")
        _isChatStreaming.value = true

        viewModelScope.launch {
            val res = geminiService.chatWithDirector(sdkHistory, userMessage) { partial ->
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
     * Runs real API verification checks (non-billable protocol/auth/validation checks + optional live job test).
     */
    fun runApiDiagnostics(includeLiveFlashGeneration: Boolean = false) {
        viewModelScope.launch {
            _isRunningDiagnostics.value = true
            val results = mutableListOf<DiagnosticTestResult>()

            // Test 1: Invalid API key rejection
            val invalidRes = agnesClient.validateApiKey("agnes_invalid_key_test_000")
            results.add(
                DiagnosticTestResult(
                    testName = "Invalid API Key Rejection",
                    passed = invalidRes is AgnesKeyValidationResult.Invalid,
                    details = invalidRes.toString()
                )
            )

            // Test 2: Saved Personal Key Authentication
            val savedKey = keyManager.getDecryptedKey(currentUserId)
            if (savedKey.isNullOrBlank()) {
                results.add(
                    DiagnosticTestResult(
                        testName = "Personal Key Authentication",
                        passed = false,
                        details = "No saved API key found in Android Keystore."
                    )
                )
            } else {
                val validRes = agnesClient.validateApiKey(savedKey)
                results.add(
                    DiagnosticTestResult(
                        testName = "Personal Key Authentication",
                        passed = validRes is AgnesKeyValidationResult.Valid,
                        details = validRes.toString()
                    )
                )

                // Test 3: Unsupported model/media validation (e.g., Flash with video ref / 2K resolution)
                val badReq = AgnesVideoCreateRequest(
                    model = AgnesVideoModel.FLASH.id,
                    prompt = "Diagnostic validation",
                    mode = AgnesGenerationMode.REFERENCE.apiValue,
                    seconds = 5,
                    size = "2K",
                    videos = listOf("https://example.com/clip.mp4")
                )
                val badRes = agnesClient.createVideo(savedKey, badReq)
                results.add(
                    DiagnosticTestResult(
                        testName = "Unsupported Capability Guard (Flash 2K + Video Ref)",
                        passed = badRes is AgnesCreateResult.UnsupportedMedia,
                        details = badRes.toString()
                    )
                )

                // Test 4: Optional Live Flash Text-to-Video submission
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
                    val createRes = agnesClient.createVideo(savedKey, liveReq)
                    if (createRes is AgnesCreateResult.Success) {
                        val pollRes = agnesClient.awaitCompletion(savedKey, createRes.videoId, AgnesVideoModel.FLASH.id, maxAttempts = 36)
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

            // Test 5: Duration Decomposition Planner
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

    private fun unwrapFirestoreError(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    companion object {
        private const val TAG = "StudioViewModel"
    }
}
