package com.example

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
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.VerifiedUser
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.KeyForgeRepository
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.KeystoreScreen
import com.example.ui.screens.SignScreen
import com.example.ui.screens.VerifyScreen
import com.example.ui.screens.editor.EditorScreen
import com.example.ui.state.EditorViewModel
import com.example.ui.state.HistoryViewModel
import com.example.ui.state.KeystoreViewModel
import com.example.ui.state.SignViewModel
import com.example.ui.state.VerifyViewModel
import com.example.ui.theme.KeyForgeTheme
import kotlinx.coroutines.launch

enum class StudioDestination(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    EDITOR(R.string.nav_editor, Icons.Filled.Code, Icons.Outlined.Code, "nav_editor"),
    SIGN(R.string.nav_sign, Icons.Filled.Draw, Icons.Outlined.Draw, "nav_sign"),
    KEYSTORE(R.string.nav_keystore, Icons.Filled.Key, Icons.Outlined.Key, "nav_keystore"),
    VERIFY(R.string.nav_verify, Icons.Filled.VerifiedUser, Icons.Outlined.VerifiedUser, "nav_verify"),
    HISTORY(R.string.nav_history, Icons.Filled.History, Icons.Outlined.History, "nav_history")
}

class StudioViewModelFactory(private val repository: KeyForgeRepository) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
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
            KeyForgeTheme {
                KeyForgeStudioRoot(repository = repository)
            }
        }
    }
}

@Composable
fun KeyForgeStudioRoot(repository: KeyForgeRepository) {
    val factory = remember(repository) { StudioViewModelFactory(repository) }
    val editorVm: EditorViewModel = viewModel(factory = factory)
    val signVm: SignViewModel = viewModel(factory = factory)
    val keystoreVm: KeystoreViewModel = viewModel(factory = factory)
    val verifyVm: VerifyViewModel = viewModel(factory = factory)
    val historyVm: HistoryViewModel = viewModel(factory = factory)

    var currentTab by rememberSaveable { mutableStateOf(StudioDestination.EDITOR) }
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
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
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
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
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
                            StudioDestination.VERIFY -> VerifyScreen(
                                viewModel = verifyVm,
                                onShowMessage = showMessage
                            )
                            StudioDestination.HISTORY -> HistoryScreen(
                                viewModel = historyVm
                            )
                        }
                    }
                }
            }
        }
    }
}
