package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.firebase.ProjectSceneDoc
import com.example.data.firebase.StudioProjectDoc
import com.example.data.local.LocalMediaAssetEntity
import com.example.media.ExportOutput
import com.example.media.MediaKind
import com.example.media.TimelineClipConfig
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioGlassCard
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioVideoPlayer
import com.example.ui.viewmodel.UiState
import java.io.File

@Composable
fun TimelineEditorScreen(
    project: StudioProjectDoc?,
    scenesState: UiState<List<ProjectSceneDoc>>,
    vaultAssets: List<LocalMediaAssetEntity>,
    exportProgress: Int?,
    exportResult: UiState<ExportOutput?>,
    onPickAudio: (Uri) -> Unit,
    onExportTimeline: (
        projectId: String,
        projectTitle: String,
        clips: List<TimelineClipConfig>,
        bgmUri: Uri?,
        voiceoverUri: Uri?
    ) -> Unit,
    onSaveToGallery: (File, String) -> Unit
) {
    val context = LocalContext.current
    val scenes = (scenesState as? UiState.Success)?.data.orEmpty()
    val clipConfigs = remember { mutableStateListOf<TimelineClipConfig>() }

    LaunchedEffect(scenes) {
        val ready = scenes
            .sortedBy { it.orderIndex }
            .filter { !it.localVideoPath.isNullOrBlank() && File(it.localVideoPath).exists() }
        clipConfigs.clear()
        ready.forEach { sc ->
            val durMs = if (sc.trimEndMs > 0) sc.trimEndMs else sc.durationSec * 1000L
            clipConfigs.add(
                TimelineClipConfig(
                    sceneId = sc.id,
                    title = "Scene ${sc.orderIndex + 1}",
                    videoFilePath = sc.localVideoPath!!,
                    durationMs = durMs,
                    trimStartMs = sc.trimStartMs.coerceIn(0L, (durMs - 500L).coerceAtLeast(0L)),
                    trimEndMs = durMs,
                    muteOriginalAudio = false,
                    subtitleText = sc.subtitleText.orEmpty()
                )
            )
        }
    }

    var selectedPreviewIndex by remember { mutableStateOf(0) }
    var bgmUri by remember { mutableStateOf<Uri?>(null) }
    var voiceoverUri by remember { mutableStateOf<Uri?>(null) }

    val bgmPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            onPickAudio(uri)
            bgmUri = uri
        }
    }
    val voPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            onPickAudio(uri)
            voiceoverUri = uri
        }
    }

    val audioAssets = vaultAssets.filter { it.kind == MediaKind.AUDIO.name }
    val exportedOutput = (exportResult as? UiState.Success)?.data

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SectionHeader(
                title = stringResource(R.string.timeline_title),
                subtitle = project?.title ?: stringResource(R.string.studio_tagline)
            )
        }

        // 1. Live Video Preview + Subtitle Overlay
        item {
            val previewClip = clipConfigs.getOrNull(selectedPreviewIndex)
            val previewSource = exportedOutput?.mp4File?.absolutePath ?: previewClip?.videoFilePath
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                if (previewSource != null) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        StudioVideoPlayer(videoSource = previewSource)
                        val sub = previewClip?.subtitleText.orEmpty()
                        if (sub.isNotBlank() && exportedOutput == null) {
                            Text(
                                text = sub,
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 44.dp, start = 16.dp, end = 16.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.Black.copy(alpha = 0.65f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (exportedOutput != null) {
                            "Previewing Exported Film: ${exportedOutput.mp4File.name}"
                        } else {
                            "Previewing ${previewClip?.title.orEmpty()} (${clipConfigs.size} clips on timeline)"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                } else {
                    Text(
                        text = "No completed local MP4 clips available in this project yet. Run scene generation first.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 2. Audio Mixing Tracks (Looped Background Music + Voiceover)
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.audio_tracks_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Combine scene audio with a looped background score and a Gemini TTS or recorded voiceover.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { bgmPicker.launch(arrayOf("audio/*")) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.add_music), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { voPicker.launch(arrayOf("audio/*")) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.add_voiceover), maxLines = 1)
                    }
                }
                if (bgmUri != null || voiceoverUri != null) {
                    Spacer(Modifier.height(8.dp))
                    bgmUri?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Music: ${it.lastPathSegment}", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            IconButton(onClick = { bgmUri = null }) { Icon(Icons.Rounded.Close, contentDescription = "Remove music") }
                        }
                    }
                    voiceoverUri?.let {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Voiceover: ${it.lastPathSegment}", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            IconButton(onClick = { voiceoverUri = null }) { Icon(Icons.Rounded.Close, contentDescription = "Remove voiceover") }
                        }
                    }
                }
                if (audioAssets.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Attach from Media Vault:", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(4.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(audioAssets, key = { it.id }) { asset ->
                            val targetUri = asset.localCachedPath?.let { Uri.fromFile(File(it)) } ?: Uri.parse(asset.uriString)
                            AssistChip(
                                onClick = {
                                    if (asset.displayName.startsWith("Voiceover")) voiceoverUri = targetUri else bgmUri = targetUri
                                },
                                label = { Text(asset.displayName.take(20), maxLines = 1) }
                            )
                        }
                    }
                }
            }
        }

        // 3. Per-Clip Trim, Mute, Subtitles, Reorder
        if (clipConfigs.isNotEmpty()) {
            item {
                Text("Timeline Clips (${clipConfigs.size})", style = MaterialTheme.typography.titleMedium)
            }
            itemsIndexed(clipConfigs, key = { _, c -> c.sceneId }) { index, clip ->
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${index + 1}. ${clip.title} (${(clip.trimEndMs - clip.trimStartMs) / 1000.0}s)",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Row {
                            IconButton(onClick = { selectedPreviewIndex = index }) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Preview clip")
                            }
                            IconButton(
                                enabled = index > 0,
                                onClick = {
                                    val moved = clipConfigs.removeAt(index)
                                    clipConfigs.add(index - 1, moved)
                                }
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move clip earlier")
                            }
                            IconButton(
                                enabled = index < clipConfigs.lastIndex,
                                onClick = {
                                    val moved = clipConfigs.removeAt(index)
                                    clipConfigs.add(index + 1, moved)
                                }
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move clip later")
                            }
                        }
                    }

                    val totalSec = (clip.durationMs / 1000f).coerceAtLeast(1f)
                    val startSec = (clip.trimStartMs / 1000f).coerceIn(0f, totalSec - 0.5f)
                    val endSec = (clip.trimEndMs / 1000f).coerceIn(startSec + 0.5f, totalSec)

                    Text(
                        text = "Trim: ${"%.1f".format(startSec)}s — ${"%.1f".format(endSec)}s",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    RangeSlider(
                        value = startSec..endSec,
                        onValueChange = { range ->
                            val newStart = (range.start * 1000L).toLong().coerceAtLeast(0L)
                            val newEnd = (range.endInclusive * 1000L).toLong().coerceAtLeast(newStart + 500L)
                            clipConfigs[index] = clip.copy(trimStartMs = newStart, trimEndMs = newEnd)
                        },
                        valueRange = 0f..totalSec
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Mute clip audio", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = clip.muteOriginalAudio,
                            onCheckedChange = { muted ->
                                clipConfigs[index] = clip.copy(muteOriginalAudio = muted)
                            }
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = clip.subtitleText,
                        onValueChange = { txt -> clipConfigs[index] = clip.copy(subtitleText = txt) },
                        label = { Text("Subtitle (.srt cue)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // 4. Export Actions & Output Card
        item {
            if (exportProgress != null) {
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Exporting MP4 with Media3 Transformer ($exportProgress%)...", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { (exportProgress / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                }
            }

            if (exportResult is UiState.Error) {
                Text(exportResult.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            StudioPrimaryButton(
                text = if (exportProgress != null) "Exporting MP4..." else stringResource(R.string.export_mp4),
                icon = Icons.Rounded.Movie,
                enabled = exportProgress == null && clipConfigs.isNotEmpty() && project != null,
                onClick = {
                    if (project != null) {
                        onExportTimeline(project.id, project.title, clipConfigs.toList(), bgmUri, voiceoverUri)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("export_timeline_mp4_button")
            )

            if (exportedOutput != null) {
                Spacer(Modifier.height(12.dp))
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Export Ready", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "MP4: ${exportedOutput.mp4File.name} (${exportedOutput.mp4File.length() / 1024} KB)" +
                            (exportedOutput.srtFile?.let { "\nSubtitles: ${it.name}" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                onSaveToGallery(exportedOutput.mp4File, project?.title ?: "AgnesFilm")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.save_gallery))
                        }
                        OutlinedButton(
                            onClick = {
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    exportedOutput.mp4File
                                )
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "video/mp4"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Share Agnes Film"))
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.action_share))
                        }
                    }
                }
            }
        }
    }
}
