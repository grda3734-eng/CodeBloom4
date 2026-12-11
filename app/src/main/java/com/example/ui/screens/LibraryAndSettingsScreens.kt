package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.agnes.AgnesVideoModel
import com.example.data.local.GenerationRecordDoc
import com.example.data.local.StudioProjectDoc
import com.example.i18n.AppLanguage
import com.example.i18n.StudioLocaleManager
import com.example.ui.components.LanguagePickerSheet
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioGlassCard
import com.example.ui.components.StudioPrimaryButton
import com.example.ui.components.StudioVideoPlayer
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldReady
import com.example.ui.viewmodel.DiagnosticTestResult
import com.example.ui.viewmodel.KeyConnectionUiState
import com.example.ui.viewmodel.UiState
import java.io.File

@Composable
fun ProjectsScreen(
    projectsState: UiState<List<StudioProjectDoc>>,
    onOpenStoryboard: (String) -> Unit,
    onOpenTimeline: (String) -> Unit,
    onDeleteProject: (String) -> Unit,
    onNewLongVideo: () -> Unit
) {
    val projects = (projectsState as? UiState.Success)?.data.orEmpty()
    var pendingDeleteId by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = stringResource(R.string.projects_title),
                subtitle = stringResource(R.string.home_empty_project_desc),
                trailing = {
                    TextButton(onClick = onNewLongVideo) { Text("+ ${stringResource(R.string.nav_create)}") }
                }
            )
        }

        if (projectsState is UiState.Loading) {
            item { CircularProgressIndicator() }
        } else if (projectsState is UiState.Error) {
            item { Text(projectsState.message, color = MaterialTheme.colorScheme.error) }
        } else if (projects.isEmpty()) {
            item {
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("No projects yet. Create a long-video production to get started.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            items(projects, key = { it.id }) { proj ->
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(proj.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        StatusPill(status = proj.status)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${proj.completedScenes}/${proj.sceneCount} scenes • ${proj.targetDurationSec}s • ${proj.model} • ${proj.resolution}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onOpenStoryboard(proj.id) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.storyboard_btn), maxLines = 1)
                        }
                        OutlinedButton(onClick = { onOpenTimeline(proj.id) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.timeline_btn), maxLines = 1)
                        }
                        IconButton(onClick = { pendingDeleteId = proj.id }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                }
            }
        }
    }

    pendingDeleteId?.let { id ->
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text(stringResource(R.string.action_delete)) },
            text = { Text("This removes the project and all its scenes from local device storage.") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteProject(id)
                    pendingDeleteId = null
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

@Composable
fun VideoGalleryScreen(
    generationsState: UiState<List<GenerationRecordDoc>>,
    projectsState: UiState<List<StudioProjectDoc>>,
    onSaveToGallery: (File, String) -> Unit
) {
    val context = LocalContext.current
    val completedGens = ((generationsState as? UiState.Success)?.data.orEmpty())
        .filter { it.status == "completed" && (!it.localFilePath.isNullOrBlank() || !it.resultUrl.isNullOrBlank()) }
    val exportedProjects = ((projectsState as? UiState.Success)?.data.orEmpty())
        .filter { !it.exportedVideoUri.isNullOrBlank() }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SectionHeader(
                title = stringResource(R.string.gallery_title),
                subtitle = "${completedGens.size} clips • ${exportedProjects.size} exported films"
            )
        }

        if (exportedProjects.isNotEmpty()) {
            item { Text(stringResource(R.string.home_pipeline_title), style = MaterialTheme.typography.titleMedium) }
            items(exportedProjects, key = { "exp_${it.id}" }) { proj ->
                val rawUri = proj.exportedVideoUri.orEmpty()
                val file = if (rawUri.startsWith("file://")) File(rawUri.removePrefix("file://")) else File(rawUri)
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(proj.title, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    StudioVideoPlayer(videoSource = rawUri)
                    if (file.exists()) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onSaveToGallery(file, proj.title) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.save_gallery))
                            }
                            OutlinedButton(
                                onClick = {
                                    val shareUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "video/mp4"
                                        putExtra(Intent.EXTRA_STREAM, shareUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share Film"))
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

        if (completedGens.isEmpty() && exportedProjects.isEmpty()) {
            item {
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("No completed videos yet. Generate a single clip or run a long-video project.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            items(completedGens, key = { it.id }) { rec ->
                val playable = rec.localFilePath?.takeIf { File(it).exists() } ?: rec.resultUrl.orEmpty()
                val localFile = rec.localFilePath?.let { File(it) }?.takeIf { it.exists() }
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(rec.prompt, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${rec.model} • ${rec.mode.uppercase()} • ${rec.seconds}s • ${rec.size} • ${rec.aspectRatio}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    if (playable.isNotBlank()) {
                        StudioVideoPlayer(videoSource = playable)
                    }
                    if (localFile != null) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onSaveToGallery(localFile, "agnes_${rec.id}") },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.save_gallery))
                            }
                            OutlinedButton(
                                onClick = {
                                    val shareUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", localFile)
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "video/mp4"
                                        putExtra(Intent.EXTRA_STREAM, shareUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share Clip"))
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
}

@Composable
fun GenerationHistoryScreen(
    generationsState: UiState<List<GenerationRecordDoc>>
) {
    val records = (generationsState as? UiState.Success)?.data.orEmpty()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = stringResource(R.string.history_title),
                subtitle = "Agnes /v1/videos"
            )
        }
        if (generationsState is UiState.Loading) {
            item { CircularProgressIndicator() }
        } else if (generationsState is UiState.Error) {
            item { Text(generationsState.message, color = MaterialTheme.colorScheme.error) }
        } else if (records.isEmpty()) {
            item {
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text("No generation jobs recorded yet.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            items(records, key = { it.id }) { rec ->
                StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${rec.model} • ${rec.mode.uppercase()}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        StatusPill(status = rec.status)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(rec.prompt, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${rec.seconds}s • ${rec.size} • ${rec.aspectRatio}" +
                            (rec.agnesVideoId?.let { " • ID: $it" } ?: ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    rec.errorMessage?.let { err ->
                        Spacer(Modifier.height(4.dp))
                        Text(err, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsAndDiagnosticsScreen(
    keyState: KeyConnectionUiState,
    isDarkTheme: Boolean,
    selectedLanguage: AppLanguage,
    diagnostics: List<DiagnosticTestResult>,
    isRunningDiagnostics: Boolean,
    onToggleDarkTheme: (Boolean) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onValidateAndSaveKey: (String, AgnesVideoModel) -> Unit,
    onSaveKeyOfflineOnly: (String, AgnesVideoModel) -> Unit,
    onDeleteKey: () -> Unit,
    onValidateAndSaveGeminiKey: (String) -> Unit,
    onSaveGeminiKeyOfflineOnly: (String) -> Unit,
    onDeleteGeminiKey: () -> Unit,
    onRunDiagnostics: (Boolean) -> Unit
) {
    var newKeyInput by remember { mutableStateOf("") }
    var newGeminiKeyInput by remember { mutableStateOf("") }
    var includeLiveBillableCheck by remember { mutableStateOf(false) }
    var showLanguageSheet by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SectionHeader(
                title = stringResource(R.string.settings_title),
                subtitle = stringResource(R.string.studio_tagline)
            )
        }

        // 1. On-Device Encrypted Personal Agnes AI Key (Video + Agnes Image)
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.api_key_card_title), style = MaterialTheme.typography.titleMedium)
                    }
                    StatusPill(
                        status = if (keyState.isConnected) {
                            stringResource(R.string.connected_status)
                        } else {
                            stringResource(R.string.disconnected_status)
                        }
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (keyState.isConnected) {
                        "AES-256-GCM (${keyState.keyHint.orEmpty()}) • ${stringResource(R.string.agnes_key_services_desc)}"
                    } else {
                        stringResource(R.string.agnes_key_services_desc)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = newKeyInput,
                    onValueChange = { newKeyInput = it },
                    label = { Text(stringResource(R.string.api_key_input_label)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_api_key_input")
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudioPrimaryButton(
                        text = if (keyState.isValidating) stringResource(R.string.validating_gateway) else stringResource(R.string.validate_and_connect),
                        enabled = !keyState.isValidating && newKeyInput.isNotBlank(),
                        onClick = {
                            onValidateAndSaveKey(newKeyInput, AgnesVideoModel.FLASH)
                            newKeyInput = ""
                        },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = onDeleteKey,
                        enabled = keyState.hasLocalEncryptedKey,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                    ) {
                        Text(stringResource(R.string.action_delete))
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        onSaveKeyOfflineOnly(newKeyInput, AgnesVideoModel.FLASH)
                        newKeyInput = ""
                    },
                    enabled = !keyState.isValidating && newKeyInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.save_key_locally_btn))
                }
                keyState.validationMessage?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = EmeraldReady, style = MaterialTheme.typography.bodyMedium)
                }
                keyState.validationError?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        // 1B. On-Device Encrypted Personal Google Gemini API Key (Audio TTS, Image Studio, Storyboard, Director)
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.gemini_key_card_title), style = MaterialTheme.typography.titleMedium)
                    }
                    StatusPill(
                        status = if (keyState.isGeminiConnected) {
                            stringResource(R.string.connected_status)
                        } else {
                            stringResource(R.string.disconnected_status)
                        }
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (keyState.isGeminiConnected) {
                        "AES-256-GCM (${keyState.geminiKeyHint.orEmpty()}) • ${stringResource(R.string.gemini_key_services_desc)}"
                    } else {
                        stringResource(R.string.gemini_key_services_desc)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = newGeminiKeyInput,
                    onValueChange = { newGeminiKeyInput = it },
                    label = { Text(stringResource(R.string.gemini_key_input_label)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_gemini_api_key_input")
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudioPrimaryButton(
                        text = if (keyState.isGeminiValidating) stringResource(R.string.validating_gemini) else stringResource(R.string.validate_and_save_gemini),
                        enabled = !keyState.isGeminiValidating && newGeminiKeyInput.isNotBlank(),
                        onClick = {
                            onValidateAndSaveGeminiKey(newGeminiKeyInput)
                            newGeminiKeyInput = ""
                        },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = onDeleteGeminiKey,
                        enabled = keyState.hasGeminiEncryptedKey,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                    ) {
                        Text(stringResource(R.string.action_delete))
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        onSaveGeminiKeyOfflineOnly(newGeminiKeyInput)
                        newGeminiKeyInput = ""
                    },
                    enabled = !keyState.isGeminiValidating && newGeminiKeyInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.save_key_locally_btn))
                }
                keyState.geminiValidationMessage?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = EmeraldReady, style = MaterialTheme.typography.bodyMedium)
                }
                keyState.geminiValidationError?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        // 2. Theme & Global Multi-Language / Automatic RTL-LTR Preferences
        item {
            val isRtl = StudioLocaleManager.isRtl(selectedLanguage)
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(stringResource(R.string.dark_theme_title), style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(R.string.dark_theme_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Switch(
                        checked = isDarkTheme,
                        onCheckedChange = onToggleDarkTheme,
                        modifier = Modifier.testTag("theme_toggle_switch")
                    )
                }
                Spacer(Modifier.height(14.dp))
                Surface(
                    onClick = { showLanguageSheet = true },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_language_picker_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(stringResource(R.string.language_title), style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${selectedLanguage.nativeName} • ${if (isRtl) stringResource(R.string.layout_badge_rtl) else stringResource(R.string.layout_badge_ltr)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = stringResource(R.string.language_title),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 3. Live API Diagnostic Runner
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.BugReport, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.diagnostics_title), style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "https://apihub.agnes-ai.com • generativelanguage.googleapis.com",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = includeLiveBillableCheck,
                        onCheckedChange = { includeLiveBillableCheck = it }
                    )
                    Text(
                        text = "Include live 4s Flash generation job",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { onRunDiagnostics(includeLiveBillableCheck) },
                    enabled = !isRunningDiagnostics,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("run_diagnostics_button")
                ) {
                    if (isRunningDiagnostics) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.validating_gateway))
                    } else {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.run_diagnostics_btn))
                    }
                }
                if (diagnostics.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    diagnostics.forEach { res ->
                        Row(
                            modifier = Modifier.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = if (res.passed) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = if (res.passed) EmeraldReady else CoralAlert,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(res.testName, style = MaterialTheme.typography.labelLarge)
                                Text(res.details, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        // 4. Local Security Architecture Notice
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(stringResource(R.string.security_notice_title), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.security_notice_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showLanguageSheet) {
        LanguagePickerSheet(
            selectedLanguage = selectedLanguage,
            onSelectLanguage = onSelectLanguage,
            onDismiss = { showLanguageSheet = false }
        )
    }
}
