package com.example.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.agnes.AgnesGenerationMode
import com.example.data.firebase.GenerationRecordDoc
import com.example.data.firebase.StudioProjectDoc
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioGlassCard
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.theme.CinemaAmber
import com.example.ui.theme.AnamorphicCyan
import com.example.ui.theme.StudioViolet
import com.example.ui.viewmodel.KeyConnectionUiState
import com.example.ui.viewmodel.UiState

@Composable
fun HomeDashboardScreen(
    keyState: KeyConnectionUiState,
    projectsState: UiState<List<StudioProjectDoc>>,
    generationsState: UiState<List<GenerationRecordDoc>>,
    onOpenSingleMode: (AgnesGenerationMode) -> Unit,
    onOpenLongVideoStudio: () -> Unit,
    onOpenMediaVault: () -> Unit,
    onOpenProject: (String) -> Unit,
    onOpenTimeline: (String) -> Unit,
    onOpenProjects: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val projects = (projectsState as? UiState.Success)?.data.orEmpty()
    val generations = (generationsState as? UiState.Success)?.data.orEmpty()
    val activeProject = projects.firstOrNull { it.status == "RUNNING" } ?: projects.firstOrNull()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // 1. Atmospheric Studio Hero Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(215.dp)
                    .clip(MaterialTheme.shapes.extraLarge)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_studio_hero),
                    contentDescription = "Agnes AI Video Studio",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.25f),
                                    MaterialTheme.colorScheme.background.copy(alpha = 0.92f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            status = if (keyState.isConnected) "Connected" else "Setup Key",
                            modifier = Modifier.testTag("home_connection_pill")
                        )
                        TextButton(onClick = onOpenSettings) {
                            Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(keyState.keyHint ?: "API Key")
                        }
                    }

                    Column {
                        Text(
                            text = "Agnes AI Cinema Suite",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Generate 4–12s scenes or orchestrate autonomous 5-minute productions with frame continuity.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            StudioPrimaryButton(
                                text = "New Long Video",
                                icon = Icons.Rounded.Movie,
                                onClick = onOpenLongVideoStudio,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("hero_long_video_button")
                            )
                            StudioPrimaryButton(
                                text = "Quick Clip",
                                icon = Icons.Rounded.AutoAwesome,
                                onClick = { onOpenSingleMode(AgnesGenerationMode.TEXT) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("hero_quick_clip_button")
                            )
                        }
                    }
                }
            }
        }

        // 2. Quick Launch Creation Modes (All 4 Official Agnes Modes + Media Vault)
        item {
            SectionHeader(
                title = "Creation Workflows",
                subtitle = "Official Agnes 2.5 Flash & Standard modes"
            )
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    WorkflowQuickCard(
                        title = "Text to Video",
                        subtitle = "Prompt & camera",
                        icon = Icons.Rounded.AutoAwesome,
                        accent = CinemaAmber,
                        tag = "card_text_to_video",
                        onClick = { onOpenSingleMode(AgnesGenerationMode.TEXT) }
                    )
                }
                item {
                    WorkflowQuickCard(
                        title = "Image to Video",
                        subtitle = "Animate first frame",
                        icon = Icons.Rounded.Image,
                        accent = AnamorphicCyan,
                        tag = "card_image_to_video",
                        onClick = { onOpenSingleMode(AgnesGenerationMode.IMG2VIDEO) }
                    )
                }
                item {
                    WorkflowQuickCard(
                        title = "Keyframe",
                        subtitle = "First & last frame",
                        icon = Icons.Rounded.Compare,
                        accent = StudioViolet,
                        tag = "card_keyframe",
                        onClick = { onOpenSingleMode(AgnesGenerationMode.KEYFRAME) }
                    )
                }
                item {
                    WorkflowQuickCard(
                        title = "Reference Media",
                        subtitle = "Images, audio, video",
                        icon = Icons.Rounded.Layers,
                        accent = CinemaAmber,
                        tag = "card_reference",
                        onClick = { onOpenSingleMode(AgnesGenerationMode.REFERENCE) }
                    )
                }
                item {
                    WorkflowQuickCard(
                        title = "Media & AI Art",
                        subtitle = "Vault, Nano Banana, TTS",
                        icon = Icons.Rounded.PermMedia,
                        accent = AnamorphicCyan,
                        tag = "card_media_vault",
                        onClick = onOpenMediaVault
                    )
                }
            }
        }

        // 3. Active Production Project Spotlight
        item {
            SectionHeader(
                title = "Production Pipeline",
                subtitle = "${projects.size} studio projects",
                trailing = {
                    TextButton(onClick = onOpenProjects) {
                        Text("All Projects")
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            )
            Spacer(Modifier.height(8.dp))

            if (activeProject == null) {
                StudioGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onOpenLongVideoStudio
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.img_empty_storyboard),
                            contentDescription = "Empty storyboard",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(78.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Launch Your First Long Video",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Auto-generate a multi-scene storyboard with Gemini, chain final frames automatically, and assemble in Media3.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                StudioGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onOpenProject(activeProject.id) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = activeProject.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(status = activeProject.status)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${activeProject.completedScenes}/${activeProject.sceneCount} scenes • ${activeProject.targetDurationSec}s • ${activeProject.model}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    val progress = if (activeProject.sceneCount > 0) {
                        activeProject.completedScenes.toFloat() / activeProject.sceneCount.toFloat()
                    } else 0f
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(onClick = { onOpenProject(activeProject.id) }) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Storyboard")
                        }
                        TextButton(onClick = { onOpenTimeline(activeProject.id) }) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Timeline Editor")
                        }
                    }
                }
            }
        }

        // 4. Studio Navigation Shortcuts (Gallery, History, Settings)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ShortcutTile(
                    title = "Gallery",
                    count = generations.count { it.status == "completed" }.toString(),
                    icon = Icons.Rounded.VideoLibrary,
                    onClick = onOpenGallery,
                    modifier = Modifier.weight(1f)
                )
                ShortcutTile(
                    title = "History",
                    count = generations.size.toString(),
                    icon = Icons.Rounded.History,
                    onClick = onOpenHistory,
                    modifier = Modifier.weight(1f)
                )
                ShortcutTile(
                    title = "Projects",
                    count = projects.size.toString(),
                    icon = Icons.Rounded.FolderCopy,
                    onClick = onOpenProjects,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 5. Recent Renders
        if (generations.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Recent Renders",
                    trailing = {
                        TextButton(onClick = onOpenHistory) { Text("View All") }
                    }
                )
            }
            items(generations.take(4), key = { it.id }) { rec ->
                StudioGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onOpenGallery
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = rec.prompt,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${rec.mode.uppercase()} • ${rec.seconds}s • ${rec.size} • ${rec.aspectRatio}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        StatusPill(status = rec.status)
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkflowQuickCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    tag: String,
    onClick: () -> Unit
) {
    StudioGlassCard(
        modifier = Modifier
            .width(156.dp)
            .testTag(tag),
        onClick = onClick
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(text = title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ShortcutTile(
    title: String,
    count: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    StudioGlassCard(
        modifier = modifier,
        onClick = onClick,
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
            Text(count, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}
