package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.agnes.AgnesCapabilities
import com.example.data.agnes.AgnesGenerationMode
import com.example.data.agnes.AgnesVideoModel
import com.example.data.local.LocalMediaAssetEntity
import com.example.media.MediaKind
import com.example.ui.components.MissingApiKeyBanner
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioGlassCard
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioShimmerBar
import com.example.ui.components.StudioVideoPlayer
import com.example.ui.viewmodel.KeyConnectionUiState
import com.example.ui.viewmodel.SingleGenerationUiState
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SingleGenerationScreen(
    initialMode: AgnesGenerationMode,
    keyState: KeyConnectionUiState,
    singleGenState: SingleGenerationUiState,
    vaultAssets: List<LocalMediaAssetEntity>,
    onOpenSettings: () -> Unit,
    onPickMedia: (Uri, MediaKind) -> Unit,
    onEnhancePrompt: (String, AgnesGenerationMode, (String) -> Unit) -> Unit,
    onGenerate: (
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
    ) -> Unit,
    onSaveResultToGallery: (File, String) -> Unit
) {
    var selectedMode by remember(initialMode) { mutableStateOf(initialMode) }
    var selectedModel by remember { mutableStateOf(AgnesVideoModel.FLASH) }
    var prompt by remember { mutableStateOf("") }
    var selectedSeconds by remember { mutableIntStateOf(5) }
    var selectedResolution by remember { mutableStateOf("720P") }
    var selectedAspectRatio by remember { mutableStateOf("16:9") }
    var seedText by remember { mutableStateOf("") }

    var firstFramePathOrUrl by remember { mutableStateOf<String?>(null) }
    var lastFramePathOrUrl by remember { mutableStateOf<String?>(null) }
    val selectedRefImages = remember { mutableStateListOf<String>() }
    val selectedRefAudios = remember { mutableStateListOf<String>() }
    val selectedRefVideos = remember { mutableStateListOf<String>() }
    var externalVideoUrlInput by remember { mutableStateOf("") }

    LaunchedEffect(selectedModel) {
        if (selectedResolution !in selectedModel.supportedResolutions) {
            selectedResolution = selectedModel.supportedResolutions.first()
        }
        if (!selectedModel.supportsVideoRef) {
            selectedRefVideos.clear()
        }
        while (selectedRefImages.size > selectedModel.maxImages) {
            selectedRefImages.removeAt(selectedRefImages.lastIndex)
        }
        while (selectedRefAudios.size > selectedModel.maxAudios) {
            selectedRefAudios.removeAt(selectedRefAudios.lastIndex)
        }
    }

    val firstFramePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPickMedia(uri, MediaKind.IMAGE)
            firstFramePathOrUrl = uri.toString()
        }
    }

    val lastFramePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPickMedia(uri, MediaKind.IMAGE)
            lastFramePathOrUrl = uri.toString()
        }
    }

    val multiImagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 8)
    ) { uris ->
        uris.forEach { uri ->
            onPickMedia(uri, MediaKind.IMAGE)
            if (selectedRefImages.size < selectedModel.maxImages) {
                selectedRefImages.add(uri.toString())
            }
        }
    }

    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onPickMedia(uri, MediaKind.AUDIO)
            if (selectedRefAudios.size < selectedModel.maxAudios) {
                selectedRefAudios.add(uri.toString())
            }
        }
    }

    // Resolve newly cached vault paths automatically when user picked a content:// URI
    val imageVaultAssets = vaultAssets.filter { it.kind == MediaKind.IMAGE.name }
    val audioVaultAssets = vaultAssets.filter { it.kind == MediaKind.AUDIO.name }

    fun resolveCachedOrSelf(value: String): String {
        val match = vaultAssets.firstOrNull { it.uriString == value || it.localCachedPath == value }
        return match?.localCachedPath ?: match?.externalUrl ?: value
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SectionHeader(
                title = stringResource(R.string.app_name),
                subtitle = stringResource(R.string.home_workflows_subtitle)
            )
        }

        if (!keyState.isConnected) {
            item {
                MissingApiKeyBanner(
                    message = stringResource(R.string.agnes_key_missing_banner),
                    actionLabel = stringResource(R.string.configure_key_btn),
                    onActionClick = onOpenSettings
                )
            }
        }

        // 1. Mode Selector
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AgnesGenerationMode.entries) { mode ->
                    val modeLabel = when (mode) {
                        AgnesGenerationMode.TEXT -> stringResource(R.string.mode_text)
                        AgnesGenerationMode.IMG2VIDEO -> stringResource(R.string.mode_img2video)
                        AgnesGenerationMode.KEYFRAME -> stringResource(R.string.mode_keyframe)
                        AgnesGenerationMode.REFERENCE -> stringResource(R.string.mode_reference)
                    }
                    FilterChip(
                        selected = selectedMode == mode,
                        onClick = { selectedMode = mode },
                        label = { Text(modeLabel) },
                        modifier = Modifier.testTag("mode_chip_${mode.apiValue}")
                    )
                }
            }
        }

        // 2. Model Selector (Enforcing strict catalog capabilities)
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.select_model_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AgnesVideoModel.entries.forEach { model ->
                        val isSel = selectedModel == model
                        FilterChip(
                            selected = isSel,
                            onClick = { selectedModel = model },
                            label = { Text(model.displayName) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("model_chip_${model.id}")
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (selectedModel == AgnesVideoModel.FLASH) {
                        "720P only • Up to 5 images • Up to 3 audios • No video ref"
                    } else {
                        "720P / 1080P / 1K / 2K • Up to 8 images • Audio & 1 video ref"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 3. Prompt + Gemini Enhancement
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.director_prompt_title), style = MaterialTheme.typography.titleMedium)
                    TextButton(
                        onClick = {
                            onEnhancePrompt(prompt, selectedMode) { enhanced ->
                                prompt = enhanced
                            }
                        },
                        enabled = !singleGenState.isEnhancingPrompt
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(if (singleGenState.isEnhancingPrompt) R.string.enhancing else R.string.gemini_enhance))
                    }
                }
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text(stringResource(R.string.prompt_hint)) },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("single_prompt_input")
                )
            }
        }

        // 4. Mode-specific Media Inputs
        if (selectedMode == AgnesGenerationMode.IMG2VIDEO || selectedMode == AgnesGenerationMode.KEYFRAME) {
            item {
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (selectedMode == AgnesGenerationMode.KEYFRAME) "Keyframe Boundaries" else "Starting Frame (first_frame)",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = {
                                firstFramePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pick_first_frame_button")
                        ) {
                            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (firstFramePathOrUrl == null) "Pick First Frame" else "Replace First")
                        }
                        if (selectedMode == AgnesGenerationMode.KEYFRAME) {
                            OutlinedButton(
                                onClick = {
                                    lastFramePicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pick_last_frame_button")
                            ) {
                                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (lastFramePathOrUrl == null) "Pick Last Frame" else "Replace Last")
                            }
                        }
                    }

                    if (firstFramePathOrUrl != null || lastFramePathOrUrl != null) {
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            firstFramePathOrUrl?.let { src ->
                                val resolved = resolveCachedOrSelf(src)
                                AsyncImage(
                                    model = if (resolved.startsWith("http") || resolved.startsWith("content")) resolved else File(resolved),
                                    contentDescription = "First frame preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(92.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                            }
                            if (selectedMode == AgnesGenerationMode.KEYFRAME) {
                                lastFramePathOrUrl?.let { src ->
                                    val resolved = resolveCachedOrSelf(src)
                                    AsyncImage(
                                        model = if (resolved.startsWith("http") || resolved.startsWith("content")) resolved else File(resolved),
                                        contentDescription = "Last frame preview",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(92.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                    )
                                }
                            }
                        }
                    }

                    if (imageVaultAssets.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text("Or select from Studio Media Vault:", style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(imageVaultAssets.take(10), key = { it.id }) { asset ->
                                val path = asset.localCachedPath ?: asset.externalUrl ?: asset.uriString
                                AssistChip(
                                    onClick = {
                                        if (firstFramePathOrUrl == null || selectedMode == AgnesGenerationMode.IMG2VIDEO) {
                                            firstFramePathOrUrl = path
                                        } else {
                                            lastFramePathOrUrl = path
                                        }
                                    },
                                    label = { Text(asset.displayName.take(16), maxLines = 1) }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (selectedMode == AgnesGenerationMode.REFERENCE) {
            item {
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Multimodal Reference Inputs", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Audio & video references guide mood/motion and do not guarantee synchronized soundtrack or lip-sync.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                multiImagePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = selectedRefImages.size < selectedModel.maxImages,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Images (${selectedRefImages.size}/${selectedModel.maxImages})")
                        }
                        OutlinedButton(
                            onClick = { audioPicker.launch(arrayOf("audio/*")) },
                            enabled = selectedRefAudios.size < selectedModel.maxAudios,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Audio (${selectedRefAudios.size}/${selectedModel.maxAudios})")
                        }
                    }

                    if (selectedRefImages.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(selectedRefImages) { src ->
                                val resolved = resolveCachedOrSelf(src)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(
                                        model = if (resolved.startsWith("http") || resolved.startsWith("content")) resolved else File(resolved),
                                        contentDescription = "Reference image",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                    )
                                    IconButton(onClick = { selectedRefImages.remove(src) }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Remove image")
                                    }
                                }
                            }
                        }
                    }

                    if (selectedRefAudios.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        selectedRefAudios.forEach { aud ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Audio: ${aud.substringAfterLast('/')}",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { selectedRefAudios.remove(aud) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove audio")
                                }
                            }
                        }
                    }

                    if (selectedModel.supportsVideoRef) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Reference Video URL (Standard Model, limit 1)",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = externalVideoUrlInput,
                                onValueChange = { externalVideoUrlInput = it },
                                label = { Text("Accessible HTTPS MP4/MOV URL") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = {
                                    val url = externalVideoUrlInput.trim()
                                    if (url.startsWith("https://")) {
                                        selectedRefVideos.clear()
                                        selectedRefVideos.add(url)
                                        externalVideoUrlInput = ""
                                    }
                                }
                            ) {
                                Icon(Icons.Rounded.VideoFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Attach")
                            }
                        }
                        selectedRefVideos.forEach { vid ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(vid, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                IconButton(onClick = { selectedRefVideos.remove(vid) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove video")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Parameters: Duration, Resolution, Aspect Ratio, Seed
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.gen_params_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))

                Text(stringResource(R.string.param_duration), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AgnesCapabilities.supportedDurations.forEach { sec ->
                        FilterChip(
                            selected = selectedSeconds == sec,
                            onClick = { selectedSeconds = sec },
                            label = { Text("${sec}s") }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.param_resolution), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    selectedModel.supportedResolutions.forEach { res ->
                        FilterChip(
                            selected = selectedResolution == res,
                            onClick = { selectedResolution = res },
                            label = { Text(res) }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.param_aspect_ratio), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AgnesCapabilities.supportedAspectRatios.forEach { ratio ->
                        FilterChip(
                            selected = selectedAspectRatio == ratio,
                            onClick = { selectedAspectRatio = ratio },
                            label = { Text(ratio) }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = seedText,
                    onValueChange = { seedText = it.filter { ch -> ch.isDigit() } },
                    label = { Text(stringResource(R.string.param_seed)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 6. Generate Button & Live Status / Preview
        item {
            val isMediaMissing = when (selectedMode) {
                AgnesGenerationMode.IMG2VIDEO -> firstFramePathOrUrl.isNullOrBlank()
                AgnesGenerationMode.KEYFRAME -> firstFramePathOrUrl.isNullOrBlank() || lastFramePathOrUrl.isNullOrBlank()
                else -> false
            }

            StudioPrimaryButton(
                text = stringResource(if (singleGenState.isSubmitting) R.string.generating_agnes else R.string.generate_video),
                icon = Icons.Rounded.Movie,
                enabled = !singleGenState.isSubmitting && prompt.isNotBlank() && !isMediaMissing,
                onClick = {
                    onGenerate(
                        selectedModel,
                        selectedMode,
                        prompt,
                        selectedSeconds,
                        selectedResolution,
                        selectedAspectRatio,
                        seedText,
                        firstFramePathOrUrl?.let(::resolveCachedOrSelf),
                        lastFramePathOrUrl?.let(::resolveCachedOrSelf),
                        selectedRefImages.map(::resolveCachedOrSelf),
                        selectedRefAudios.map(::resolveCachedOrSelf),
                        selectedRefVideos.toList()
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("submit_single_video_button")
            )
        }

        if (singleGenState.isSubmitting || singleGenState.errorMessage != null || singleGenState.localVideoPath != null || singleGenState.resultUrl != null) {
            item {
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    singleGenState.statusLabel?.let { label ->
                        Text(label, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))
                    }
                    if (singleGenState.isSubmitting) {
                        LinearProgressIndicator(
                            progress = { (singleGenState.progress / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Spacer(Modifier.height(10.dp))
                        StudioShimmerBar(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(110.dp)
                        )
                    }
                    singleGenState.errorMessage?.let { err ->
                        Text(
                            text = err,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    val playable = singleGenState.localVideoPath ?: singleGenState.resultUrl
                    if (playable != null && !singleGenState.isSubmitting) {
                        StudioVideoPlayer(videoSource = playable)
                        singleGenState.localVideoPath?.let { path ->
                            Spacer(Modifier.height(10.dp))
                            StudioPrimaryButton(
                                text = stringResource(R.string.save_gallery),
                                onClick = { onSaveResultToGallery(File(path), "agnes_clip") },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}
