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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.example.data.ai.GeminiTtsVoice
import com.example.data.ai.ImageGenerationProvider
import com.example.data.ai.StudioImageSize
import com.example.data.local.LocalMediaAssetEntity
import com.example.media.MediaKind
import com.example.ui.components.MissingApiKeyBanner
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioGlassCard
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.viewmodel.KeyConnectionUiState
import com.example.ui.viewmodel.UiState
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaVaultScreen(
    keyState: KeyConnectionUiState,
    assets: List<LocalMediaAssetEntity>,
    aiImageState: UiState<LocalMediaAssetEntity?>,
    aiTtsState: UiState<LocalMediaAssetEntity?>,
    onOpenSettings: () -> Unit,
    onPickMedia: (Uri, MediaKind) -> Unit,
    onAddExternalUrl: (String, MediaKind, String) -> Unit,
    onDeleteAsset: (String) -> Unit,
    onGenerateAiImage: (String, String, StudioImageSize, ImageGenerationProvider) -> Unit,
    onGenerateTtsVoiceover: (String, GeminiTtsVoice) -> Unit
) {
    var remoteUrl by remember { mutableStateOf("") }
    var remoteLabel by remember { mutableStateOf("") }
    var remoteKind by remember { mutableStateOf(MediaKind.IMAGE) }

    var aiImagePrompt by remember { mutableStateOf("") }
    var aiImageRatio by remember { mutableStateOf("16:9") }
    var aiImageSize by remember { mutableStateOf(StudioImageSize.SIZE_1K) }
    var imageProvider by remember(keyState.isGeminiConnected, keyState.isConnected) {
        mutableStateOf(
            if (!keyState.isGeminiConnected && keyState.isConnected) {
                ImageGenerationProvider.AGNES
            } else {
                ImageGenerationProvider.GEMINI
            }
        )
    }

    var ttsScript by remember { mutableStateOf("") }
    var ttsVoice by remember { mutableStateOf(GeminiTtsVoice.KORE) }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) onPickMedia(uri, MediaKind.IMAGE) }

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) onPickMedia(uri, MediaKind.VIDEO) }

    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onPickMedia(uri, MediaKind.AUDIO) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SectionHeader(
                title = stringResource(R.string.vault_title),
                subtitle = stringResource(R.string.vault_subtitle)
            )
        }

        // 1. Device Media Pickers (Android Photo Picker + SAF Document Picker)
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.import_media_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Uses zero-permission Android Photo Picker for images/videos and Document Picker for audio.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("vault_pick_image")
                    ) {
                        Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Image", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("vault_pick_video")
                    ) {
                        Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Video", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { audioPicker.launch(arrayOf("audio/*")) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("vault_pick_audio")
                    ) {
                        Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Audio", maxLines = 1)
                    }
                }
            }
        }

        // 2. AI Reference Image Studio (Supports both Gemini Image Key & Agnes Image 2.5 Flash Key)
        item {
            val imageKeyReady = when (imageProvider) {
                ImageGenerationProvider.GEMINI -> keyState.isGeminiConnected
                ImageGenerationProvider.AGNES -> keyState.isConnected
            }
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.nano_banana_title), style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.image_engine_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = imageProvider == ImageGenerationProvider.GEMINI,
                        onClick = { imageProvider = ImageGenerationProvider.GEMINI },
                        label = { Text("Gemini Image (Gemini Key)") }
                    )
                    FilterChip(
                        selected = imageProvider == ImageGenerationProvider.AGNES,
                        onClick = { imageProvider = ImageGenerationProvider.AGNES },
                        label = { Text("Agnes Image 2.5 (Agnes Key)") }
                    )
                }

                if (!imageKeyReady) {
                    Spacer(Modifier.height(8.dp))
                    MissingApiKeyBanner(
                        message = if (imageProvider == ImageGenerationProvider.GEMINI) {
                            stringResource(R.string.gemini_key_missing_banner)
                        } else {
                            stringResource(R.string.agnes_key_missing_banner)
                        },
                        actionLabel = stringResource(R.string.configure_key_btn),
                        onActionClick = onOpenSettings
                    )
                }

                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = aiImagePrompt,
                    onValueChange = { aiImagePrompt = it },
                    label = { Text(stringResource(R.string.prompt_hint)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("nano_banana_prompt_input")
                )
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.param_resolution), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudioImageSize.entries.forEach { size ->
                        FilterChip(
                            selected = aiImageSize == size,
                            onClick = { aiImageSize = size },
                            label = { Text(size.label) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.param_aspect_ratio), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AgnesCapabilities.supportedAspectRatios.filter { it != "21:9" }.forEach { ratio ->
                        FilterChip(
                            selected = aiImageRatio == ratio,
                            onClick = { aiImageRatio = ratio },
                            label = { Text(ratio) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                val isGeneratingImg = aiImageState is UiState.Loading
                StudioPrimaryButton(
                    text = if (isGeneratingImg) "Generating ${aiImageSize.label}..." else stringResource(R.string.generate_ref_image),
                    icon = Icons.Rounded.Image,
                    enabled = !isGeneratingImg && aiImagePrompt.isNotBlank(),
                    onClick = { onGenerateAiImage(aiImagePrompt, aiImageRatio, aiImageSize, imageProvider) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("generate_nano_banana_button")
                )
                if (aiImageState is UiState.Error) {
                    Spacer(Modifier.height(8.dp))
                    Text(aiImageState.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        // 3. Gemini TTS Voiceover Generator (Explicitly requires Gemini API key)
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.tts_title), style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.tts_requires_gemini_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!keyState.isGeminiConnected) {
                    Spacer(Modifier.height(8.dp))
                    MissingApiKeyBanner(
                        message = stringResource(R.string.gemini_key_missing_banner),
                        actionLabel = stringResource(R.string.configure_key_btn),
                        onActionClick = onOpenSettings
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.tts_voice_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GeminiTtsVoice.entries.forEach { voice ->
                        FilterChip(
                            selected = ttsVoice == voice,
                            onClick = { ttsVoice = voice },
                            label = { Text(voice.voiceName) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = ttsScript,
                    onValueChange = { ttsScript = it },
                    label = { Text(stringResource(R.string.tts_title)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tts_script_input")
                )
                Spacer(Modifier.height(10.dp))
                val isTtsLoading = aiTtsState is UiState.Loading
                StudioPrimaryButton(
                    text = if (isTtsLoading) "..." else stringResource(R.string.generate_voiceover),
                    icon = Icons.Rounded.GraphicEq,
                    enabled = !isTtsLoading && ttsScript.isNotBlank(),
                    onClick = { onGenerateTtsVoiceover(ttsScript, ttsVoice) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("generate_tts_button")
                )
                if (aiTtsState is UiState.Error) {
                    Spacer(Modifier.height(8.dp))
                    Text(aiTtsState.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        // 4. Accessible HTTPS URL Media Registration
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("Add Accessible HTTPS Media URL", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MediaKind.entries.forEach { kind ->
                        FilterChip(
                            selected = remoteKind == kind,
                            onClick = { remoteKind = kind },
                            label = { Text(kind.name) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = remoteLabel,
                    onValueChange = { remoteLabel = it },
                    label = { Text("Label (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = remoteUrl,
                    onValueChange = { remoteUrl = it },
                    label = { Text("https://... accessible to Agnes service") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        onAddExternalUrl(remoteUrl, remoteKind, remoteLabel)
                        remoteUrl = ""
                        remoteLabel = ""
                    },
                    enabled = remoteUrl.startsWith("https://") || remoteUrl.startsWith("http://"),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.AddLink, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Save Remote Media URL")
                }
            }
        }

        // 5. Vault Items List with full metadata
        item {
            SectionHeader(
                title = stringResource(R.string.saved_media_title, assets.size),
                subtitle = stringResource(R.string.vault_subtitle)
            )
        }

        if (assets.isEmpty()) {
            item {
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "No media assets in vault yet. Import from Photo Picker or generate assets above.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(assets, key = { it.id }) { asset ->
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (asset.kind == MediaKind.IMAGE.name) {
                            val imgModel = asset.localCachedPath?.let { File(it) } ?: asset.externalUrl ?: asset.uriString
                            AsyncImage(
                                model = imgModel,
                                contentDescription = asset.displayName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        } else {
                            Icon(
                                imageVector = if (asset.kind == MediaKind.VIDEO.name) Icons.Rounded.VideoLibrary else Icons.Rounded.AudioFile,
                                contentDescription = asset.kind,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = asset.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sizeKb = if (asset.sizeBytes > 0) "${asset.sizeBytes / 1024} KB" else "Remote URL"
                            val dims = if (asset.width != null && asset.height != null) "${asset.width}x${asset.height} • " else ""
                            val dur = if (asset.durationMs != null && asset.durationMs > 0) "${asset.durationMs / 1000.0}s • " else ""
                            Text(
                                text = "${asset.kind} • $dims$dur$sizeKb • ${asset.mimeType}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onDeleteAsset(asset.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove media asset")
                        }
                    }
                }
            }
        }
    }
}
