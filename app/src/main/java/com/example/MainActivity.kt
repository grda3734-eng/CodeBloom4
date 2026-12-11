package com.example

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.data.agnes.AgnesApiClient
import com.example.data.agnes.AgnesGenerationMode
import com.example.data.ai.GeminiStudioService
import com.example.data.firebase.StudioFirestoreRepository
import com.example.data.local.StudioLocalDatabase
import com.example.i18n.AppLanguage
import com.example.i18n.StudioLocaleManager
import com.example.media.MediaAssetManager
import com.example.media.MediaKind
import com.example.media.VideoTimelineEngine
import com.example.security.SecureApiKeyManager
import com.example.security.configureAppCheck
import com.example.ui.screens.ApiKeySetupScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.GenerationHistoryScreen
import com.example.ui.screens.HomeDashboardScreen
import com.example.ui.screens.LongVideoStudioScreen
import com.example.ui.screens.MediaVaultScreen
import com.example.ui.screens.ProjectsScreen
import com.example.ui.screens.SettingsAndDiagnosticsScreen
import com.example.ui.screens.SingleGenerationScreen
import com.example.ui.screens.StoryboardEditorScreen
import com.example.ui.screens.TimelineEditorScreen
import com.example.ui.screens.VideoGalleryScreen
import com.example.ui.screens.mapAuthError
import com.example.ui.screens.signOutUser
import com.example.ui.theme.AgnesStudioTheme
import com.example.ui.viewmodel.StudioViewModel
import com.example.ui.viewmodel.UiState
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.auth.userProfileChangeRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.Serializable

private val Context.studioSettingsStore by preferencesDataStore(name = "agnes_ui_prefs")
private val PREF_DARK_THEME = booleanPreferencesKey("dark_theme")
private val PREF_APP_LANGUAGE = stringPreferencesKey("app_language")
private val PREF_PENDING_EMAIL_LINK = stringPreferencesKey("pending_email_link")
private val PREF_PENDING_DISPLAY_NAME = stringPreferencesKey("pending_display_name")

@Serializable object HomeRoute
@Serializable data class SingleCreateRoute(val initialModeName: String = AgnesGenerationMode.TEXT.name)
@Serializable object LongVideoRoute
@Serializable object MediaVaultRoute
@Serializable object ProjectsRoute
@Serializable data class StoryboardRoute(val projectId: String)
@Serializable data class TimelineRoute(val projectId: String)
@Serializable object GalleryRoute
@Serializable object HistoryRoute
@Serializable object SettingsRoute

private data class StudioNavTab(
    val route: Any,
    val labelRes: Int,
    val icon: ImageVector,
    val isRouteMatch: (androidx.navigation.NavDestination?) -> Boolean
)

class MainActivity : ComponentActivity() {
    private val incomingEmailLinkFlow = MutableStateFlow<String?>(null)

    private fun extractEmailLinkIfValid(incomingIntent: Intent?) {
        val rawLink = incomingIntent?.data?.toString() ?: return
        if (runCatching { Firebase.auth.isSignInWithEmailLink(rawLink) }.getOrDefault(false)) {
            incomingEmailLinkFlow.value = rawLink
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractEmailLinkIfValid(intent)
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Must initialize App Check before any Firebase.ai calls
        configureAppCheck(this, intent)
        extractEmailLinkIfValid(intent)
        enableEdgeToEdge()

        setContent {
            val activityContext = this@MainActivity
            val scope = rememberCoroutineScope()
            val windowSizeClass = calculateWindowSizeClass(this)

            val isDarkTheme by remember(activityContext) {
                activityContext.studioSettingsStore.data.map { it[PREF_DARK_THEME] ?: true }
            }.collectAsStateWithLifecycle(initialValue = true)

            val appLanguageTag by remember(activityContext) {
                activityContext.studioSettingsStore.data.map { it[PREF_APP_LANGUAGE] ?: AppLanguage.SYSTEM.tag }
            }.collectAsStateWithLifecycle(initialValue = AppLanguage.SYSTEM.tag)

            val pendingEmail by remember(activityContext) {
                activityContext.studioSettingsStore.data.map { it[PREF_PENDING_EMAIL_LINK].orEmpty() }
            }.collectAsStateWithLifecycle(initialValue = "")

            val pendingDisplayName by remember(activityContext) {
                activityContext.studioSettingsStore.data.map { it[PREF_PENDING_DISPLAY_NAME].orEmpty() }
            }.collectAsStateWithLifecycle(initialValue = "")

            val incomingEmailLink by incomingEmailLinkFlow.collectAsStateWithLifecycle()
            var emailLinkAutoError by remember { mutableStateOf<String?>(null) }

            var currentUser by remember { mutableStateOf<FirebaseUser?>(Firebase.auth.currentUser) }
            DisposableEffect(Unit) {
                val listener = FirebaseAuth.AuthStateListener { auth ->
                    currentUser = auth.currentUser
                }
                Firebase.auth.addAuthStateListener(listener)
                onDispose { Firebase.auth.removeAuthStateListener(listener) }
            }

            // Complete deep-link Email Magic Link automatically if pendingEmail matches
            LaunchedEffect(incomingEmailLink, pendingEmail, pendingDisplayName) {
                val link = incomingEmailLink
                if (!link.isNullOrBlank() && pendingEmail.isNotBlank()) {
                    try {
                        val result = Firebase.auth.signInWithEmailLink(pendingEmail, link).await()
                        val cleanName = pendingDisplayName.trim()
                        if (cleanName.isNotBlank()) {
                            runCatching {
                                result.user?.updateProfile(userProfileChangeRequest { this.displayName = cleanName })?.await()
                                result.user?.reload()?.await()
                            }
                        }
                        activityContext.studioSettingsStore.edit {
                            it.remove(PREF_PENDING_EMAIL_LINK)
                            it.remove(PREF_PENDING_DISPLAY_NAME)
                        }
                        emailLinkAutoError = null
                        incomingEmailLinkFlow.value = null
                        currentUser = Firebase.auth.currentUser
                    } catch (e: Exception) {
                        emailLinkAutoError = mapAuthError(e, "Email Link")
                    }
                }
            }

            val selectedLanguage = remember(appLanguageTag) { AppLanguage.fromTag(appLanguageTag) }
            val (localizedContext, localizedConfig) = remember(activityContext, selectedLanguage) {
                StudioLocaleManager.createLocalizedContextWrapper(activityContext, selectedLanguage)
            }
            val layoutDir = remember(selectedLanguage) {
                StudioLocaleManager.layoutDirectionFor(selectedLanguage)
            }

            val onSelectLanguage: (AppLanguage) -> Unit = { lang ->
                StudioLocaleManager.syncPlatformPerAppLocale(activityContext, lang)
                scope.launch {
                    activityContext.studioSettingsStore.edit { it[PREF_APP_LANGUAGE] = lang.tag }
                }
            }

            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedConfig,
                LocalLayoutDirection provides layoutDir
            ) {
                AgnesStudioTheme(darkTheme = isDarkTheme) {
                    val user = currentUser
                    if (user == null) {
                        AuthScreen(
                            selectedLanguage = selectedLanguage,
                            pendingEmailFromStore = pendingEmail,
                            incomingDeepLink = incomingEmailLink,
                            externalAuthError = emailLinkAutoError,
                            onSelectLanguage = onSelectLanguage,
                            onSavePendingEmail = { email, name ->
                                scope.launch {
                                    activityContext.studioSettingsStore.edit {
                                        it[PREF_PENDING_EMAIL_LINK] = email
                                        if (name.isNotBlank()) {
                                            it[PREF_PENDING_DISPLAY_NAME] = name
                                        } else {
                                            it.remove(PREF_PENDING_DISPLAY_NAME)
                                        }
                                    }
                                }
                            },
                            onClearPendingEmail = {
                                incomingEmailLinkFlow.value = null
                                emailLinkAutoError = null
                                scope.launch {
                                    activityContext.studioSettingsStore.edit {
                                        it.remove(PREF_PENDING_EMAIL_LINK)
                                        it.remove(PREF_PENDING_DISPLAY_NAME)
                                    }
                                }
                            },
                            onAuthSuccess = {
                                currentUser = Firebase.auth.currentUser
                            }
                        )
                    } else {
                        val providers = user.providerData
                            .map { it.providerId }
                            .filter { it != "firebase" }
                        key(user.uid) {
                            AuthenticatedStudioShell(
                                uid = user.uid,
                                userDisplayName = user.displayName,
                                userEmail = user.email,
                                userProviders = providers,
                                windowWidthSizeClass = windowSizeClass.widthSizeClass,
                                isDarkTheme = isDarkTheme,
                                selectedLanguage = selectedLanguage,
                                onToggleDarkTheme = { enabled ->
                                    scope.launch {
                                        activityContext.studioSettingsStore.edit { it[PREF_DARK_THEME] = enabled }
                                    }
                                },
                                onSelectLanguage = onSelectLanguage
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedStudioShell(
    uid: String,
    userDisplayName: String?,
    userEmail: String?,
    userProviders: List<String>,
    windowWidthSizeClass: WindowWidthSizeClass,
    isDarkTheme: Boolean,
    selectedLanguage: AppLanguage,
    onToggleDarkTheme: (Boolean) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: StudioViewModel = viewModel(
        key = uid,
        factory = remember(uid, appContext) {
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return StudioViewModel(
                        appContext = appContext,
                        firestoreRepo = StudioFirestoreRepository(appContext),
                        localDao = StudioLocalDatabase.getInstance(appContext).studioLocalDao(),
                        keyManager = SecureApiKeyManager(appContext),
                        agnesClient = AgnesApiClient(),
                        geminiService = GeminiStudioService(),
                        mediaManager = MediaAssetManager(appContext),
                        timelineEngine = VideoTimelineEngine(appContext),
                        currentUserId = uid
                    ) as T
                }
            }
        }
    )

    val keyState by viewModel.keyState.collectAsStateWithLifecycle()
    val singleGenState by viewModel.singleGenState.collectAsStateWithLifecycle()
    val projectsState by viewModel.projectsState.collectAsStateWithLifecycle()
    val generationsState by viewModel.generationsState.collectAsStateWithLifecycle()
    val vaultAssets by viewModel.localMediaAssets.collectAsStateWithLifecycle()
    val checkpoints by viewModel.checkpoints.collectAsStateWithLifecycle()
    val storyboardDraft by viewModel.storyboardDraft.collectAsStateWithLifecycle()
    val aiImageState by viewModel.aiImageState.collectAsStateWithLifecycle()
    val aiTtsState by viewModel.aiTtsState.collectAsStateWithLifecycle()
    val exportProgress by viewModel.exportProgress.collectAsStateWithLifecycle()
    val exportResult by viewModel.exportResult.collectAsStateWithLifecycle()
    val chatMessages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val isChatStreaming by viewModel.isChatStreaming.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val isRunningDiagnostics by viewModel.isRunningDiagnostics.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(toastMessage) {
        toastMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    // First-launch API key onboarding gate until connected or explicitly skipped for local tools
    if (!keyState.isChecking && !keyState.hasLocalEncryptedKey && !keyState.setupSkippedForSession) {
        Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
            Box(modifier = Modifier.padding(padding)) {
                ApiKeySetupScreen(
                    keyState = keyState,
                    onValidateAndConnect = { keyStr, model -> viewModel.validateAndSaveApiKey(keyStr, model) },
                    onContinueToStudio = { viewModel.skipKeySetupForNow() },
                    onSkipForLocalTools = { viewModel.skipKeySetupForNow() }
                )
            }
        }
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination

    val tabs = remember {
        listOf(
            StudioNavTab(HomeRoute, R.string.nav_home, Icons.Rounded.Home) { d -> d?.hasRoute<HomeRoute>() == true },
            StudioNavTab(SingleCreateRoute(), R.string.nav_create, Icons.Rounded.AutoAwesome) { d -> d?.hasRoute<SingleCreateRoute>() == true },
            StudioNavTab(LongVideoRoute, R.string.nav_long_video, Icons.Rounded.Movie) { d -> d?.hasRoute<LongVideoRoute>() == true },
            StudioNavTab(MediaVaultRoute, R.string.nav_vault, Icons.Rounded.PermMedia) { d -> d?.hasRoute<MediaVaultRoute>() == true },
            StudioNavTab(SettingsRoute, R.string.nav_settings, Icons.Rounded.Settings) { d -> d?.hasRoute<SettingsRoute>() == true }
        )
    }

    val isTopLevel = tabs.any { it.isRouteMatch(currentDest) }
    val useNavRail = windowWidthSizeClass != WindowWidthSizeClass.Compact

    fun navigateTopTab(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (!isTopLevel) {
                CenterAlignedTopAppBar(
                    title = { Text(stringResource(R.string.app_name)) },
                    navigationIcon = {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            }
        },
        bottomBar = {
            if (!useNavRail) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    tabs.forEach { tab ->
                        val selected = tab.isRouteMatch(currentDest)
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigateTopTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                            label = { Text(stringResource(tab.labelRes), maxLines = 1) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (useNavRail) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                    tabs.forEach { tab ->
                        val selected = tab.isRouteMatch(currentDest)
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTopTab(tab.route) },
                            icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                            label = { Text(stringResource(tab.labelRes), maxLines = 1) }
                        )
                    }
                }
            }

            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                NavHost(
                    navController = navController,
                    startDestination = HomeRoute,
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 880.dp)
                ) {
                    composable<HomeRoute> {
                        HomeDashboardScreen(
                            keyState = keyState,
                            projectsState = projectsState,
                            generationsState = generationsState,
                            onOpenSingleMode = { mode ->
                                navController.navigate(SingleCreateRoute(mode.name))
                            },
                            onOpenLongVideoStudio = { navController.navigate(LongVideoRoute) },
                            onOpenMediaVault = { navController.navigate(MediaVaultRoute) },
                            onOpenProject = { pid -> navController.navigate(StoryboardRoute(pid)) },
                            onOpenTimeline = { pid -> navController.navigate(TimelineRoute(pid)) },
                            onOpenProjects = { navController.navigate(ProjectsRoute) },
                            onOpenGallery = { navController.navigate(GalleryRoute) },
                            onOpenHistory = { navController.navigate(HistoryRoute) },
                            onOpenSettings = { navigateTopTab(SettingsRoute) }
                        )
                    }

                    composable<SingleCreateRoute> { entry ->
                        val args = entry.toRoute<SingleCreateRoute>()
                        val initialMode = runCatching { AgnesGenerationMode.valueOf(args.initialModeName) }
                            .getOrDefault(AgnesGenerationMode.TEXT)

                        SingleGenerationScreen(
                            initialMode = initialMode,
                            singleGenState = singleGenState,
                            vaultAssets = vaultAssets,
                            onPickMedia = { uri, kind -> viewModel.importPickedMedia(uri, kind) },
                            onEnhancePrompt = { raw, mode, cb -> viewModel.enhancePromptWithGemini(raw, mode, cb) },
                            onGenerate = { model, mode, prompt, secs, res, ratio, seed, first, last, imgs, auds, vids ->
                                viewModel.submitSingleVideoGeneration(
                                    model, mode, prompt, secs, res, ratio, seed, first, last, imgs, auds, vids
                                )
                            },
                            onSaveResultToGallery = { file, title -> viewModel.saveExportToGallery(file, title) }
                        )
                    }

                    composable<LongVideoRoute> {
                        LongVideoStudioScreen(
                            storyboardState = storyboardDraft,
                            chatMessages = chatMessages,
                            isChatStreaming = isChatStreaming,
                            onGenerateStoryboard = { title, concept, sec, cont ->
                                viewModel.generateStoryboardPreview(title, concept, sec, cont)
                            },
                            onCreateProject = { title, model, ratio, res, sec, cont, drafts, startNow ->
                                viewModel.createAndLaunchLongProject(
                                    title, model, ratio, res, sec, cont, drafts, startNow
                                ) { createdId ->
                                    navController.navigate(StoryboardRoute(createdId))
                                }
                            },
                            onSendDirectorChat = { msg -> viewModel.sendDirectorChatMessage(msg) }
                        )
                    }

                    composable<MediaVaultRoute> {
                        MediaVaultScreen(
                            assets = vaultAssets,
                            aiImageState = aiImageState,
                            aiTtsState = aiTtsState,
                            onPickMedia = { uri, kind -> viewModel.importPickedMedia(uri, kind) },
                            onAddExternalUrl = { url, kind, label -> viewModel.addExternalUrlAsset(url, kind, label) },
                            onDeleteAsset = { id -> viewModel.deleteMediaAsset(id) },
                            onGenerateAiImage = { prompt, ratio, size -> viewModel.generateAiReferenceImage(prompt, ratio, size) },
                            onGenerateTtsVoiceover = { script -> viewModel.generateAiVoiceover(script) }
                        )
                    }

                    composable<ProjectsRoute> {
                        ProjectsScreen(
                            projectsState = projectsState,
                            onOpenStoryboard = { pid -> navController.navigate(StoryboardRoute(pid)) },
                            onOpenTimeline = { pid -> navController.navigate(TimelineRoute(pid)) },
                            onDeleteProject = { pid -> viewModel.deleteProject(pid) },
                            onNewLongVideo = { navController.navigate(LongVideoRoute) }
                        )
                    }

                    composable<StoryboardRoute> { entry ->
                        val args = entry.toRoute<StoryboardRoute>()
                        val project = ((projectsState as? UiState.Success)?.data.orEmpty())
                            .firstOrNull { it.id == args.projectId }
                        val scenesState by remember(args.projectId) {
                            viewModel.observeScenes(args.projectId)
                        }.collectAsStateWithLifecycle(initialValue = UiState.Loading)
                        val checkpoint = checkpoints.firstOrNull { it.projectId == args.projectId }

                        StoryboardEditorScreen(
                            project = project,
                            scenesState = scenesState,
                            checkpoint = checkpoint,
                            onStartOrResume = { pid -> viewModel.startOrResumeProject(pid) },
                            onPause = { pid -> viewModel.pauseProject(pid) },
                            onCancel = { pid -> viewModel.cancelProject(pid) },
                            onUpdateScene = { pid, sid, p, cam, light, sub ->
                                viewModel.updateScenePrompt(pid, sid, p, cam, light, sub)
                            },
                            onRegenerateScene = { pid, sc, all -> viewModel.regenerateScene(pid, sc, all) },
                            onReorderScene = { pid, a, b -> viewModel.reorderScene(pid, a, b) },
                            onOpenTimeline = { pid -> navController.navigate(TimelineRoute(pid)) }
                        )
                    }

                    composable<TimelineRoute> { entry ->
                        val args = entry.toRoute<TimelineRoute>()
                        val project = ((projectsState as? UiState.Success)?.data.orEmpty())
                            .firstOrNull { it.id == args.projectId }
                        val scenesState by remember(args.projectId) {
                            viewModel.observeScenes(args.projectId)
                        }.collectAsStateWithLifecycle(initialValue = UiState.Loading)

                        TimelineEditorScreen(
                            project = project,
                            scenesState = scenesState,
                            vaultAssets = vaultAssets,
                            exportProgress = exportProgress,
                            exportResult = exportResult,
                            onPickAudio = { uri -> viewModel.importPickedMedia(uri, MediaKind.AUDIO) },
                            onExportTimeline = { pid, pTitle, clips, bgm, vo ->
                                viewModel.exportProjectTimeline(pid, pTitle, clips, bgm, vo)
                            },
                            onSaveToGallery = { file, title -> viewModel.saveExportToGallery(file, title) }
                        )
                    }

                    composable<GalleryRoute> {
                        VideoGalleryScreen(
                            generationsState = generationsState,
                            projectsState = projectsState,
                            onSaveToGallery = { file, title -> viewModel.saveExportToGallery(file, title) }
                        )
                    }

                    composable<HistoryRoute> {
                        GenerationHistoryScreen(generationsState = generationsState)
                    }

                    composable<SettingsRoute> {
                        SettingsAndDiagnosticsScreen(
                            userDisplayName = userDisplayName,
                            userEmail = userEmail,
                            userProviders = userProviders,
                            keyState = keyState,
                            isDarkTheme = isDarkTheme,
                            selectedLanguage = selectedLanguage,
                            diagnostics = diagnostics,
                            isRunningDiagnostics = isRunningDiagnostics,
                            onToggleDarkTheme = onToggleDarkTheme,
                            onSelectLanguage = onSelectLanguage,
                            onValidateAndSaveKey = { keyStr, model -> viewModel.validateAndSaveApiKey(keyStr, model) },
                            onDeleteKey = { viewModel.disconnectAndDeleteKey() },
                            onRunDiagnostics = { includeLive -> viewModel.runApiDiagnostics(includeLive) },
                            onSignOut = {
                                signOutUser(credentialManager, scope)
                            }
                        )
                    }
                }
            }
        }
    }
}
