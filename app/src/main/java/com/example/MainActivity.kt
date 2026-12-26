package com.example

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.KeyForgeRepository
import com.example.ui.screens.KeystoreScreen
import com.example.ui.screens.SignScreen
import com.example.ui.screens.editor.EditorScreen
import com.example.ui.screens.files.FileManagerScreen
import com.example.ui.screens.more.MoreHubScreen
import com.example.ui.screens.more.MoreSubScreen
import com.example.ui.state.EditorViewModel
import com.example.ui.state.FileManagerViewModel
import com.example.ui.state.HistoryViewModel
import com.example.ui.state.KeystoreViewModel
import com.example.ui.state.SignViewModel
import com.example.ui.state.VerifyViewModel
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.KeyForgeTheme
import com.example.ui.theme.LocalStudioColors
import kotlinx.coroutines.launch
import java.io.File

enum class StudioDestination(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    FILES(R.string.nav_files, Icons.Filled.Folder, Icons.Outlined.Folder, "nav_files"),
    EDITOR(R.string.nav_editor, Icons.Filled.Code, Icons.Outlined.Code, "nav_editor"),
    SIGN(R.string.nav_sign, Icons.Filled.Draw, Icons.Outlined.Draw, "nav_sign"),
    KEYSTORE(R.string.nav_keystore, Icons.Filled.Key, Icons.Outlined.Key, "nav_keystore"),
    MORE(R.string.nav_more, Icons.Filled.MoreHoriz, Icons.Outlined.MoreHoriz, "nav_more")
}

class StudioViewModelFactory(
    private val repository: KeyForgeRepository,
    private val appContext: Context
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
            modelClass.isAssignableFrom(FileManagerViewModel::class.java) -> FileManagerViewModel(repository, appContext) as T
            modelClass.isAssignableFrom(EditorViewModel::class.java) -> EditorViewModel(repository) as T
            modelClass.isAssignableFrom(SignViewModel::class.java) -> SignViewModel(repository) as T
            modelClass.isAssignableFrom(KeystoreViewModel::class.java) -> KeystoreViewModel(repository) as T
            modelClass.isAssignableFrom(VerifyViewModel::class.java) -> VerifyViewModel(repository) as T
            modelClass.isAssignableFrom(HistoryViewModel::class.java) -> HistoryViewModel(repository) as T
            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repository = (application as KeyForgeApp).container.repository
        setContent {
            var themeMode by remember {
                val saved = repository.quickSignPrefs.loadThemeModeName()
                mutableStateOf(
                    AppThemeMode.entries.firstOrNull { it.name == saved } ?: AppThemeMode.SYSTEM
                )
            }
            KeyForgeTheme(themeMode = themeMode) {
                KeyForgeStudioRoot(
                    repository = repository,
                    themeMode = themeMode,
                    onChangeThemeMode = { next ->
                        themeMode = next
                        repository.quickSignPrefs.saveThemeModeName(next.name)
                    }
                )
            }
        }
    }
}

@Composable
fun KeyForgeStudioRoot(
    repository: KeyForgeRepository,
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    onChangeThemeMode: (AppThemeMode) -> Unit = {}
) {
    val context = LocalContext.current
    val factory = remember(repository, context.applicationContext) {
        StudioViewModelFactory(repository, context.applicationContext)
    }
    val fileVm: FileManagerViewModel = viewModel(factory = factory)
    val editorVm: EditorViewModel = viewModel(factory = factory)
    val signVm: SignViewModel = viewModel(factory = factory)
    val keystoreVm: KeystoreViewModel = viewModel(factory = factory)
    val verifyVm: VerifyViewModel = viewModel(factory = factory)
    val historyVm: HistoryViewModel = viewModel(factory = factory)

    var currentTab by rememberSaveable { mutableStateOf(StudioDestination.FILES) }
    var pendingSplitBundle by remember { mutableStateOf<File?>(null) }
    var pendingDiffFile by remember { mutableStateOf<File?>(null) }
    var pendingOpenVerify by remember { mutableStateOf(false) }
    var pendingMoreSubScreen by remember { mutableStateOf<MoreSubScreen?>(null) }
    val fileUiState by fileVm.uiState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val showMessage: (String) -> Unit = { msg ->
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    androidx.compose.foundation.layout.Column {
                        HorizontalDivider(color = LocalStudioColors.current.border)
                        NavigationBar(
                            containerColor = LocalStudioColors.current.toolbar,
                            tonalElevation = 0.dp
                        ) {
                            StudioDestination.entries.forEach { dest ->
                                val selected = currentTab == dest
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentTab = dest },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(dest.labelRes), maxLines = 1) },
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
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
                    NavigationRail(
                        containerColor = LocalStudioColors.current.toolbar,
                        modifier = Modifier.windowInsetsPadding(WindowInsets(0, 0, 0, 0))
                    ) {
                        StudioDestination.entries.forEach { dest ->
                            val selected = currentTab == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes)
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    Crossfade(targetState = currentTab, label = "tab_crossfade") { dest ->
                        when (dest) {
                            StudioDestination.FILES -> FileManagerScreen(
                                viewModel = fileVm,
                                themeMode = themeMode,
                                onChangeThemeMode = onChangeThemeMode,
                                onOpenApkInEditor = { file, name ->
                                    editorVm.openLocalApkFile(file, name)
                                    currentTab = StudioDestination.EDITOR
                                },
                                onOpenFileInEditor = { file, name, forceBinary ->
                                    editorVm.openLocalStandaloneFile(file, name, forceBinary)
                                    currentTab = StudioDestination.EDITOR
                                },
                                onSendToSign = { file, name ->
                                    signVm.setApkFromRebuiltFile(file, name)
                                    currentTab = StudioDestination.SIGN
                                },
                                onSendToVerify = { file, _ ->
                                    verifyVm.pickAndVerifyApk(context, Uri.fromFile(file))
                                    pendingOpenVerify = true
                                    currentTab = StudioDestination.MORE
                                },
                                onSendToSplitMerger = { file ->
                                    pendingSplitBundle = file
                                    currentTab = StudioDestination.MORE
                                },
                                onSendToDiff = { file ->
                                    pendingDiffFile = file
                                    currentTab = StudioDestination.MORE
                                },
                                onOpenUtility = { sub ->
                                    pendingMoreSubScreen = sub
                                    currentTab = StudioDestination.MORE
                                },
                                onShowMessage = showMessage
                            )
                            StudioDestination.EDITOR -> EditorScreen(
                                viewModel = editorVm,
                                onForwardToSign = { rebuiltFile, name ->
                                    signVm.setApkFromRebuiltFile(rebuiltFile, name)
                                    currentTab = StudioDestination.SIGN
                                },
                                onQuickBuildAndSign = { rebuiltFile, name ->
                                    signVm.quickSignWithAutoKey(rebuiltFile, name)
                                    currentTab = StudioDestination.SIGN
                                },
                                onShowMessage = showMessage
                            )
                            StudioDestination.SIGN -> SignScreen(
                                viewModel = signVm,
                                onNavigateToKeystore = { currentTab = StudioDestination.KEYSTORE },
                                onShowMessage = showMessage
                            )
                            StudioDestination.KEYSTORE -> KeystoreScreen(
                                viewModel = keystoreVm,
                                onShowMessage = showMessage
                            )
                            StudioDestination.MORE -> MoreHubScreen(
                                verifyVm = verifyVm,
                                historyVm = historyVm,
                                themeMode = themeMode,
                                onChangeThemeMode = onChangeThemeMode,
                                pendingSplitBundle = pendingSplitBundle,
                                onConsumePendingSplit = { pendingSplitBundle = null },
                                pendingDiffFile = pendingDiffFile,
                                onConsumePendingDiff = { pendingDiffFile = null },
                                openVerifyDirectly = pendingOpenVerify,
                                onConsumeOpenVerify = { pendingOpenVerify = false },
                                pendingSubScreen = pendingMoreSubScreen,
                                onConsumePendingSubScreen = { pendingMoreSubScreen = null },
                                recycleBinEnabled = fileUiState.recycleBinEnabled,
                                quickSignPrefs = repository.quickSignPrefs,
                                activeLeftDir = (fileUiState.left.location as? com.example.ui.state.PaneLocation.LocalDir)?.let { File(it.path) } ?: context.filesDir,
                                activeRightDir = (fileUiState.right.location as? com.example.ui.state.PaneLocation.LocalDir)?.let { File(it.path) } ?: context.filesDir,
                                onOpenRemoteProfile = { profile ->
                                    fileVm.openRemoteProfile(profile)
                                    currentTab = StudioDestination.FILES
                                },
                                onBookmarksChanged = { fileVm.reloadPreferences() },
                                onOpenApkInEditor = { file ->
                                    editorVm.openLocalApkFile(file, file.name)
                                    currentTab = StudioDestination.EDITOR
                                },
                                onJumpToFolder = { dir ->
                                    fileVm.openFolderDirectly(dir.absolutePath)
                                    currentTab = StudioDestination.FILES
                                },
                                onSendMergedApkToSign = { file, name ->
                                    signVm.setApkFromRebuiltFile(file, name)
                                    currentTab = StudioDestination.SIGN
                                },
                                onShowMessage = showMessage
                            )
                        }
                    }
                }
            }
        }
    }
}
