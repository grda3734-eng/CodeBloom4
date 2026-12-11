package com.example.ui.screens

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
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.data.agnes.AgnesVideoModel
import com.example.data.ai.ProjectContinuityContext
import com.example.data.ai.StoryboardSceneDraft
import com.example.data.local.DurationPlanner
import com.example.data.local.OrchestrationCheckpointEntity
import com.example.data.local.ProjectSceneDoc
import com.example.data.local.StudioProjectDoc
import com.example.ui.components.MissingApiKeyBanner
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioGlassCard
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioVideoPlayer
import com.example.ui.viewmodel.DirectorChatMessage
import com.example.ui.viewmodel.KeyConnectionUiState
import com.example.ui.viewmodel.UiState
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LongVideoStudioScreen(
    keyState: KeyConnectionUiState,
    storyboardState: UiState<List<StoryboardSceneDraft>>,
    chatMessages: List<DirectorChatMessage>,
    isChatStreaming: Boolean,
    onOpenSettings: () -> Unit,
    onGenerateStoryboard: (String, String, Int, ProjectContinuityContext) -> Unit,
    onCreateProject: (
        title: String,
        model: AgnesVideoModel,
        aspectRatio: String,
        resolution: String,
        targetSeconds: Int,
        continuity: ProjectContinuityContext,
        draftScenes: List<StoryboardSceneDraft>,
        startImmediately: Boolean
    ) -> Unit,
    onSendDirectorChat: (String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var concept by remember { mutableStateOf("") }
    var selectedModel by remember { mutableStateOf(AgnesVideoModel.FLASH) }
    var selectedResolution by remember { mutableStateOf("720P") }
    var selectedRatio by remember { mutableStateOf("16:9") }

    val presets = listOf(15, 30, 60, 120, 300)
    var useCustomDuration by remember { mutableStateOf(false) }
    var targetSeconds by remember { mutableIntStateOf(30) }

    var characters by remember { mutableStateOf("") }
    var clothing by remember { mutableStateOf("") }
    var environment by remember { mutableStateOf("") }
    var timeOfDay by remember { mutableStateOf("Golden hour") }
    var lighting by remember { mutableStateOf("Warm cinematic rim lighting") }
    var visualStyle by remember { mutableStateOf("Photorealistic 35mm anamorphic") }
    var cameraStyle by remember { mutableStateOf("Smooth Steadicam tracking") }

    var showDirectorChat by remember { mutableStateOf(false) }
    var chatInput by remember { mutableStateOf("") }

    LaunchedEffect(selectedModel) {
        if (selectedResolution !in selectedModel.supportedResolutions) {
            selectedResolution = selectedModel.supportedResolutions.first()
        }
    }

    val plannedDurations = remember(targetSeconds) {
        DurationPlanner.planSceneDurations(targetSeconds)
    }
    val continuity = ProjectContinuityContext(
        characters = characters,
        clothing = clothing,
        environment = environment,
        timeOfDay = timeOfDay,
        lighting = lighting,
        visualStyle = visualStyle,
        cameraStyle = cameraStyle
    )
    val draftScenes = (storyboardState as? UiState.Success)?.data.orEmpty()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SectionHeader(
                title = stringResource(R.string.long_video_title),
                subtitle = stringResource(R.string.long_video_subtitle),
                trailing = {
                    OutlinedButton(
                        onClick = { showDirectorChat = true },
                        modifier = Modifier.testTag("open_director_chat_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.director_ai_button))
                    }
                }
            )
        }

        if (!keyState.isConnected || !keyState.isGeminiConnected) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!keyState.isConnected) {
                        MissingApiKeyBanner(
                            message = stringResource(R.string.agnes_key_missing_banner),
                            actionLabel = stringResource(R.string.configure_key_btn),
                            onActionClick = onOpenSettings
                        )
                    }
                    if (!keyState.isGeminiConnected) {
                        MissingApiKeyBanner(
                            message = stringResource(R.string.gemini_key_missing_banner),
                            actionLabel = stringResource(R.string.configure_key_btn),
                            onActionClick = onOpenSettings
                        )
                    }
                }
            }
        }

        // 1. Project Concept & Target Duration
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.blueprint_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.project_title_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("long_project_title_input")
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = concept,
                    onValueChange = { concept = it },
                    label = { Text(stringResource(R.string.story_concept_label)) },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("long_project_concept_input")
                )
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.target_duration_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { sec ->
                        FilterChip(
                            selected = !useCustomDuration && targetSeconds == sec,
                            onClick = {
                                useCustomDuration = false
                                targetSeconds = sec
                            },
                            label = { Text(if (sec >= 60) "${sec / 60}m (${sec}s)" else "${sec}s") },
                            modifier = Modifier.testTag("duration_chip_$sec")
                        )
                    }
                    FilterChip(
                        selected = useCustomDuration,
                        onClick = { useCustomDuration = true },
                        label = { Text("Custom (${targetSeconds}s)") }
                    )
                }
                if (useCustomDuration) {
                    Slider(
                        value = targetSeconds.toFloat(),
                        onValueChange = { targetSeconds = it.roundToInt().coerceIn(8, 360) },
                        valueRange = 8f..360f
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Scene Plan: ${plannedDurations.size} scenes (${plannedDurations.joinToString("s + ")}s = ${plannedDurations.sum()}s)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }

        // 2. Model, Resolution & Aspect Ratio
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.select_model_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AgnesVideoModel.entries.forEach { model ->
                        FilterChip(
                            selected = selectedModel == model,
                            onClick = { selectedModel = model },
                            label = { Text(model.displayName) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    selectedModel.supportedResolutions.forEach { res ->
                        FilterChip(
                            selected = selectedResolution == res,
                            onClick = { selectedResolution = res },
                            label = { Text(res) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AgnesCapabilities.supportedAspectRatios.forEach { ratio ->
                        FilterChip(
                            selected = selectedRatio == ratio,
                            onClick = { selectedRatio = ratio },
                            label = { Text(ratio) }
                        )
                    }
                }
            }
        }

        // 3. Visual Continuity Bible
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.continuity_bible_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.continuity_bible_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = characters,
                    onValueChange = { characters = it },
                    label = { Text("Main Characters & Appearance") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = clothing,
                    onValueChange = { clothing = it },
                    label = { Text("Wardrobe / Clothing Consistency") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = environment,
                    onValueChange = { environment = it },
                    label = { Text("Primary Environment / World") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = timeOfDay,
                        onValueChange = { timeOfDay = it },
                        label = { Text("Time of Day") },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lighting,
                        onValueChange = { lighting = it },
                        label = { Text("Lighting") },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = visualStyle,
                        onValueChange = { visualStyle = it },
                        label = { Text("Visual Style") },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cameraStyle,
                        onValueChange = { cameraStyle = it },
                        label = { Text("Camera Grammar") },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 4. Gemini Storyboard Preview Generator
        item {
            val isGenerating = storyboardState is UiState.Loading
            OutlinedButton(
                onClick = { onGenerateStoryboard(title.ifBlank { "Untitled Film" }, concept.ifBlank { "Atmospheric cinematic journey" }, targetSeconds, continuity) },
                enabled = !isGenerating,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("generate_storyboard_button")
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Planning ${plannedDurations.size} Scenes with Gemini...")
                } else {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.generate_storyboard_btn, plannedDurations.size))
                }
            }

            if (storyboardState is UiState.Error) {
                Spacer(Modifier.height(8.dp))
                Text(storyboardState.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        }

        if (draftScenes.isNotEmpty()) {
            item {
                Text("Planned Scene Beats (${draftScenes.size})", style = MaterialTheme.typography.titleMedium)
            }
            items(draftScenes, key = { it.orderIndex }) { beat ->
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Scene ${beat.orderIndex + 1} • ${beat.durationSec}s • ${if (beat.orderIndex == 0) "TEXT" else "IMG2VIDEO CHAIN"}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(beat.prompt, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Camera: ${beat.cameraInstruction} • Lighting: ${beat.lightingInstruction}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (beat.subtitleText.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Subtitle: \"${beat.subtitleText}\"",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }
        }

        // 5. Launch Actions
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioPrimaryButton(
                    text = stringResource(R.string.start_production),
                    icon = Icons.Rounded.Movie,
                    enabled = title.isNotBlank() || concept.isNotBlank() || draftScenes.isNotEmpty(),
                    onClick = {
                        onCreateProject(
                            title.ifBlank { concept.take(36).ifBlank { "Agnes Production" } },
                            selectedModel,
                            selectedRatio,
                            selectedResolution,
                            targetSeconds,
                            continuity,
                            draftScenes,
                            true
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("start_autonomous_production_button")
                )
                OutlinedButton(
                    onClick = {
                        onCreateProject(
                            title.ifBlank { concept.take(36).ifBlank { "Agnes Draft" } },
                            selectedModel,
                            selectedRatio,
                            selectedResolution,
                            targetSeconds,
                            continuity,
                            draftScenes,
                            false
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text(stringResource(R.string.save_draft_btn))
                }
            }
        }
    }

    if (showDirectorChat) {
        ModalBottomSheet(onDismissRequest = { showDirectorChat = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Gemini Film Director Assistant", style = MaterialTheme.typography.titleLarge)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(280.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (chatMessages.isEmpty()) {
                        item {
                            Text(
                                text = "Ask for scene transitions, camera choreography, pacing advice, or character continuity ideas.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(chatMessages) { msg ->
                        StudioGlassCard(
                            containerColor = if (msg.isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (msg.isUser) "You" else "Director AI",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(msg.text.ifBlank { "..." }, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = chatInput,
                        onValueChange = { chatInput = it },
                        label = { Text("Ask the Director...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        enabled = !isChatStreaming && chatInput.isNotBlank(),
                        onClick = {
                            onSendDirectorChat(chatInput)
                            chatInput = ""
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send message")
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
fun StoryboardEditorScreen(
    project: StudioProjectDoc?,
    scenesState: UiState<List<ProjectSceneDoc>>,
    checkpoint: OrchestrationCheckpointEntity?,
    onStartOrResume: (String) -> Unit,
    onPause: (String) -> Unit,
    onCancel: (String) -> Unit,
    onUpdateScene: (projectId: String, sceneId: String, prompt: String, camera: String, lighting: String, subtitle: String) -> Unit,
    onRegenerateScene: (String, ProjectSceneDoc, List<ProjectSceneDoc>) -> Unit,
    onReorderScene: (String, ProjectSceneDoc, ProjectSceneDoc) -> Unit,
    onOpenTimeline: (String) -> Unit
) {
    val scenes = (scenesState as? UiState.Success)?.data.orEmpty()
    var editingScene by remember { mutableStateOf<ProjectSceneDoc?>(null) }
    var previewVideoPath by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            if (project == null) {
                Text("Loading project...", style = MaterialTheme.typography.titleMedium)
            } else {
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = project.title,
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(status = project.status)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${project.completedScenes}/${project.sceneCount} scenes • ${project.targetDurationSec}s • ${project.model} • ${project.resolution} • ${project.aspectRatio}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (checkpoint != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Orchestrator: ${checkpoint.lastMessage}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    project.lastError?.let { err ->
                        Spacer(Modifier.height(6.dp))
                        Text(err, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(10.dp))
                    val pct = if (project.sceneCount > 0) project.completedScenes.toFloat() / project.sceneCount else 0f
                    LinearProgressIndicator(
                        progress = { pct.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (project.status == "RUNNING") {
                            OutlinedButton(onClick = { onPause(project.id) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.pause_btn))
                            }
                            OutlinedButton(onClick = { onCancel(project.id) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.action_cancel))
                            }
                        } else {
                            StudioPrimaryButton(
                                text = if (project.completedScenes > 0) stringResource(R.string.resume_btn) else stringResource(R.string.run_all_btn),
                                icon = Icons.Rounded.PlayArrow,
                                onClick = { onStartOrResume(project.id) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedButton(
                            onClick = { onOpenTimeline(project.id) },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("storyboard_open_timeline_button")
                        ) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.timeline_btn))
                        }
                    }
                }
            }
        }

        if (scenesState is UiState.Loading) {
            item { CircularProgressIndicator() }
        } else if (scenesState is UiState.Error) {
            item { Text(scenesState.message, color = MaterialTheme.colorScheme.error) }
        }

        items(scenes, key = { it.id }) { scene ->
            val idx = scenes.indexOfFirst { it.id == scene.id }
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Scene ${scene.orderIndex + 1} • ${scene.durationSec}s • ${scene.mode.uppercase()}",
                        style = MaterialTheme.typography.titleMedium
                    )
                    StatusPill(status = scene.status)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = scene.prompt,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
                if (scene.cameraInstruction.isNotBlank() || scene.lightingInstruction.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Cam: ${scene.cameraInstruction} • Light: ${scene.lightingInstruction}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                scene.errorMessage?.let { warn ->
                    Spacer(Modifier.height(4.dp))
                    Text(warn, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                }

                if (!scene.firstFramePath.isNullOrBlank() || !scene.lastFramePath.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        scene.firstFramePath?.let { fp ->
                            AsyncImage(
                                model = File(fp),
                                contentDescription = "First frame",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(72.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                        }
                        scene.lastFramePath?.let { lp ->
                            AsyncImage(
                                model = File(lp),
                                contentDescription = "Last frame",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(72.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row {
                        IconButton(onClick = { editingScene = scene }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit scene")
                        }
                        if (project != null) {
                            IconButton(
                                enabled = idx > 0,
                                onClick = { onReorderScene(project.id, scene, scenes[idx - 1]) }
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up")
                            }
                            IconButton(
                                enabled = idx in 0 until scenes.lastIndex,
                                onClick = { onReorderScene(project.id, scene, scenes[idx + 1]) }
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down")
                            }
                            IconButton(onClick = { onRegenerateScene(project.id, scene, scenes) }) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Regenerate scene")
                            }
                        }
                    }
                    val playable = scene.localVideoPath?.takeIf { File(it).exists() } ?: scene.resultUrl
                    if (playable != null) {
                        TextButton(onClick = { previewVideoPath = playable }) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.action_preview))
                        }
                    }
                }
            }
        }
    }

    editingScene?.let { sc ->
        if (project != null) {
            var p by remember(sc.id) { mutableStateOf(sc.prompt) }
            var cam by remember(sc.id) { mutableStateOf(sc.cameraInstruction) }
            var light by remember(sc.id) { mutableStateOf(sc.lightingInstruction) }
            var sub by remember(sc.id) { mutableStateOf(sc.subtitleText.orEmpty()) }

            AlertDialog(
                onDismissRequest = { editingScene = null },
                title = { Text("Edit Scene ${sc.orderIndex + 1}") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = p, onValueChange = { p = it }, label = { Text("Prompt") }, minLines = 3)
                        OutlinedTextField(value = cam, onValueChange = { cam = it }, label = { Text("Camera Instruction") })
                        OutlinedTextField(value = light, onValueChange = { light = it }, label = { Text("Lighting Instruction") })
                        OutlinedTextField(value = sub, onValueChange = { sub = it }, label = { Text("Subtitle Line") })
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        onUpdateScene(project.id, sc.id, p, cam, light, sub)
                        editingScene = null
                    }) { Text(stringResource(R.string.action_save)) }
                },
                dismissButton = {
                    TextButton(onClick = { editingScene = null }) { Text(stringResource(R.string.action_cancel)) }
                }
            )
        }
    }

    previewVideoPath?.let { path ->
        AlertDialog(
            onDismissRequest = { previewVideoPath = null },
            title = { Text(stringResource(R.string.action_preview)) },
            text = { StudioVideoPlayer(videoSource = path, autoPlay = true) },
            confirmButton = {
                TextButton(onClick = { previewVideoPath = null }) { Text(stringResource(R.string.action_close)) }
            }
        )
    }
}
