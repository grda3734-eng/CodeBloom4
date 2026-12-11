package com.example.ui.screens

import android.content.Intent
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.data.agnes.AgnesVideoModel
import com.example.data.firebase.GenerationRecordDoc
import com.example.data.firebase.StudioProjectDoc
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
                title = "Studio Projects",
                subtitle = "Long-video storyboards, scene checkpoints & timelines",
                trailing = {
                    TextButton(onClick = onNewLongVideo) { Text("+ New") }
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
                            Text("Storyboard", maxLines = 1)
                        }
                        OutlinedButton(onClick = { onOpenTimeline(proj.id) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Timeline", maxLines = 1)
                        }
                        IconButton(onClick = { pendingDeleteId = proj.id }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete project")
                        }
                    }
                }
            }
        }
    }

    pendingDeleteId?.let { id ->
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text("Delete Project?") },
            text = { Text("This removes the project and all its scenes from Firestore.") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteProject(id)
                    pendingDeleteId = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) { Text("Cancel") }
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
                title = "Generated Video Gallery",
                subtitle = "${completedGens.size} clips • ${exportedProjects.size} exported films"
            )
        }

        if (exportedProjects.isNotEmpty()) {
            item { Text("Exported Long Videos", style = MaterialTheme.typography.titleMedium) }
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
                                Text("Save Gallery")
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
                                Text("Share")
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
                                Text("Save Gallery")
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
                                Text("Share")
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
                title = "Generation History",
                subtitle = "Exact Agnes /v1/videos jobs & status audit trail"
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

@Composable
fun SettingsAndDiagnosticsScreen(
    userEmail: String?,
    keyState: KeyConnectionUiState,
    isDarkTheme: Boolean,
    isPersianRtl: Boolean,
    diagnostics: List<DiagnosticTestResult>,
    isRunningDiagnostics: Boolean,
    onToggleDarkTheme: (Boolean) -> Unit,
    onTogglePersianRtl: (Boolean) -> Unit,
    onValidateAndSaveKey: (String, AgnesVideoModel) -> Unit,
    onDeleteKey: () -> Unit,
    onRunDiagnostics: (Boolean) -> Unit,
    onSignOut: () -> Unit
) {
    var newKeyInput by remember { mutableStateOf("") }
    var includeLiveBillableCheck by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            SectionHeader(
                title = "Studio Settings & Diagnostics",
                subtitle = userEmail ?: "Signed-in Creator Workspace"
            )
        }

        // 1. Personal Agnes API Key Management
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Agnes AI API Key", style = MaterialTheme.typography.titleMedium)
                    }
                    StatusPill(status = if (keyState.isConnected) "Connected" else "Disconnected")
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (keyState.isConnected) {
                        "Active encrypted key (${keyState.keyHint.orEmpty()}) stored in Android Keystore AES-256-GCM."
                    } else {
                        "No active Agnes API key stored locally."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = newKeyInput,
                    onValueChange = { newKeyInput = it },
                    label = { Text("Enter or Replace Personal API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudioPrimaryButton(
                        text = if (keyState.isValidating) "Validating..." else "Validate & Save",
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
                        Text("Delete Key")
                    }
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

        // 2. Theme & Persian RTL Preferences
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Dark Cinema Theme", style = MaterialTheme.typography.titleMedium)
                            Text("Obsidian Void vs Light Studio", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Switch(
                        checked = isDarkTheme,
                        onCheckedChange = onToggleDarkTheme,
                        modifier = Modifier.testTag("theme_toggle_switch")
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Language, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Persian RTL Layout (فارسی)", style = MaterialTheme.typography.titleMedium)
                            Text("Switch between English LTR and Persian RTL", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Switch(
                        checked = isPersianRtl,
                        onCheckedChange = onTogglePersianRtl,
                        modifier = Modifier.testTag("rtl_toggle_switch")
                    )
                }
            }
        }

        // 3. Live API Diagnostic Runner
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.BugReport, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Live Agnes API Diagnostics", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Executes real HTTP checks against https://apihub.agnes-ai.com: invalid key rejection, personal key validation, capability guards, and duration planning.",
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
                        text = "Include live 4s Flash generation job (uses personal Agnes credits)",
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
                        Text("Running Live Verification...")
                    } else {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Run API Verification Suite")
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

        // 4. Security & Account Sign Out
        item {
            StudioGlassCard(modifier = Modifier.fillMaxWidth()) {
                Text("Security & Cloud Proxy Notice", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Personal keys are encrypted on-device with Android Keystore AES-256-GCM and never written to Firestore or APK resources. For enterprise server-side Cloud KMS/Secret Manager proxying, deploy the included Cloud Functions template in /firebase-functions/index.js on Firebase Blaze.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onSignOut,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Sign Out of Google Account")
                }
            }
        }
    }
}
