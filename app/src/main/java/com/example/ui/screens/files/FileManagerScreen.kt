package com.example.ui.screens.files

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SettingsBrightness
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.VerticalSplit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.tools.FileManagerEngine
import com.example.core.tools.FileSortMode
import com.example.core.tools.ManagedFileEntry
import com.example.core.tools.ManagedFileKind
import com.example.core.tools.formatCompactBytes
import com.example.core.tools.formatCompactDate
import com.example.ui.components.SafFileHelper
import com.example.ui.components.studioTextFieldColors
import com.example.ui.state.FileManagerViewModel
import com.example.ui.state.FilePaneState
import com.example.ui.state.PaneLocation
import com.example.ui.state.PaneSide
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStudioColors
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun FileManagerScreen(
    viewModel: FileManagerViewModel,
    themeMode: AppThemeMode,
    onChangeThemeMode: (AppThemeMode) -> Unit,
    onOpenApkInEditor: (File, String) -> Unit,
    onOpenFileInEditor: (File, String, Boolean) -> Unit,
    onSendToSign: (File, String) -> Unit,
    onSendToVerify: (File, String) -> Unit,
    onSendToSplitMerger: (File) -> Unit,
    onSendToDiff: (File) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSearchBar by remember { mutableStateOf(false) }
    var showCreateMenu by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }

    var contextEntry by remember { mutableStateOf<ManagedFileEntry?>(null) }
    var quickArchiveEntry by remember { mutableStateOf<ManagedFileEntry?>(null) }
    var dexOpenEntry by remember { mutableStateOf<ManagedFileEntry?>(null) }
    var toolsEntry by remember { mutableStateOf<ManagedFileEntry?>(null) }
    var renameEntry by remember { mutableStateOf<ManagedFileEntry?>(null) }
    var deleteConfirmList by remember { mutableStateOf<List<ManagedFileEntry>?>(null) }
    var compressList by remember { mutableStateOf<List<ManagedFileEntry>?>(null) }
    var splitTarget by remember { mutableStateOf<ManagedFileEntry?>(null) }
    var mergeList by remember { mutableStateOf<List<ManagedFileEntry>?>(null) }
    var encryptTarget by remember { mutableStateOf<ManagedFileEntry?>(null) }
    var decryptTarget by remember { mutableStateOf<ManagedFileEntry?>(null) }

    val safFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.openSafFolder(context, uri)
    }
    val importFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = SafFileHelper.getDisplayName(context, uri)
            viewModel.importFileToWorkspace(context, uri, name)
        }
    }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let { onShowMessage(it); viewModel.clearFeedback() }
    }
    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let { onShowMessage(it); viewModel.clearFeedback() }
    }

    if (drawerState.isOpen) {
        BackHandler { scope.launch { drawerState.close() } }
    } else if (state.activePane.canGoBack) {
        BackHandler { viewModel.goBack() }
    }

    val activeEntriesOrSingle: (ManagedFileEntry) -> List<ManagedFileEntry> = { entry ->
        val selected = state.activePane.entries.filter { it.key in state.activePane.selectedKeys }
        if (selected.isNotEmpty() && selected.any { it.key == entry.key }) selected else listOf(entry)
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = studio.dialogSurface,
                modifier = Modifier.width(280.dp)
            ) {
                Column(modifier = Modifier.fillMaxSize().padding(vertical = 12.dp)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = cs.onSurface,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                    Text(
                        text = "Dual-Pane & Arsip Utilitas",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    HorizontalDivider(color = studio.border, modifier = Modifier.padding(vertical = 10.dp))
                    Text(
                        text = "LOKASI CEPAT & BOOKMARK",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                    state.bookmarks.forEach { (label, path) ->
                        DrawerRow(
                            icon = Icons.Outlined.Bookmark,
                            label = label,
                            onClick = {
                                scope.launch { drawerState.close() }
                                viewModel.navigateTo(state.activeSide, PaneLocation.LocalDir(path))
                            }
                        )
                    }
                    DrawerRow(
                        icon = Icons.Outlined.FolderOpen,
                        label = "Buka Folder Perangkat (SAF)",
                        onClick = {
                            scope.launch { drawerState.close() }
                            safFolderLauncher.launch(null)
                        }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.Add,
                        label = "Impor File ke Panel Aktif",
                        onClick = {
                            scope.launch { drawerState.close() }
                            importFileLauncher.launch(arrayOf("*/*"))
                        }
                    )
                    HorizontalDivider(color = studio.border, modifier = Modifier.padding(vertical = 10.dp))
                    Text(
                        text = "TAMPILAN (NON-NEON)",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                    AppThemeMode.entries.forEach { mode ->
                        val icon = when (mode) {
                            AppThemeMode.SYSTEM -> Icons.Outlined.SettingsBrightness
                            AppThemeMode.DARK -> Icons.Outlined.DarkMode
                            AppThemeMode.LIGHT -> Icons.Outlined.LightMode
                        }
                        DrawerRow(
                            icon = icon,
                            label = mode.label + if (mode == themeMode) "  ✓" else "",
                            onClick = {
                                onChangeThemeMode(mode)
                                scope.launch { drawerState.close() }
                            }
                        )
                    }
                }
            }
        }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize().background(studio.paneInactive)) {
            val isTablet = maxWidth >= 600.dp
            val showDualPane = isTablet || state.dualPaneEnabledOnPhone
            val activePane = state.activePane

            Column(modifier = Modifier.fillMaxSize()) {
                // MT Manager flat top toolbar
                Surface(color = studio.toolbar, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { scope.launch { drawerState.open() } },
                            modifier = Modifier.testTag("fm_drawer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Menu,
                                contentDescription = stringResource(R.string.content_desc_menu),
                                tint = cs.onSurface
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { showSearchBar = !showSearchBar }
                                .padding(horizontal = 4.dp)
                        ) {
                            Text(
                                text = activePane.location.shortTitle(),
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Folders: ${activePane.folderCount}  Files: ${activePane.fileCount}  Disk: ${activePane.diskSummary.formatCompact()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!isTablet) {
                            IconButton(
                                onClick = { viewModel.toggleDualPaneOnPhone() },
                                modifier = Modifier.testTag("fm_toggle_dual_pane")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.VerticalSplit,
                                    contentDescription = "Toggle 1/2 panel",
                                    tint = if (showDualPane) cs.primary else cs.onSurfaceVariant
                                )
                            }
                        }
                        Box {
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier.testTag("fm_overflow_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.MoreVert,
                                    contentDescription = stringResource(R.string.content_desc_more_options),
                                    tint = cs.onSurface
                                )
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Cari / Filter") },
                                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                                    onClick = { showOverflowMenu = false; showSearchBar = !showSearchBar }
                                )
                                DropdownMenuItem(
                                    text = { Text("Impor File") },
                                    leadingIcon = { Icon(Icons.Outlined.Add, null) },
                                    onClick = { showOverflowMenu = false; importFileLauncher.launch(arrayOf("*/*")) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Buka Folder (SAF)") },
                                    leadingIcon = { Icon(Icons.Outlined.FolderOpen, null) },
                                    onClick = { showOverflowMenu = false; safFolderLauncher.launch(null) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Pilih Semua") },
                                    onClick = { showOverflowMenu = false; viewModel.selectAll(state.activeSide) }
                                )
                                FileSortMode.entries.forEach { mode ->
                                    DropdownMenuItem(
                                        text = { Text("Urutkan: ${mode.label}") },
                                        onClick = { showOverflowMenu = false; viewModel.setSortMode(mode) }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Ekspor Daftar (.txt)") },
                                    onClick = { showOverflowMenu = false; viewModel.exportCurrentList(false) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Ekspor Daftar (.csv)") },
                                    onClick = { showOverflowMenu = false; viewModel.exportCurrentList(true) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Segarkan") },
                                    onClick = { showOverflowMenu = false; viewModel.refreshBoth() }
                                )
                            }
                        }
                    }
                }

                if (showSearchBar) {
                    Surface(color = studio.paneActive, modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = activePane.searchQuery,
                            onValueChange = viewModel::setSearchQuery,
                            placeholder = { Text("Filter nama file di panel aktif…") },
                            singleLine = true,
                            colors = studioTextFieldColors(),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                if (state.isBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                HorizontalDivider(color = studio.border)

                // Pane area (1 or 2 panes side-by-side)
                val onTapEntry: (PaneSide, ManagedFileEntry) -> Unit = { side, entry ->
                    viewModel.setActiveSide(side)
                    when {
                        entry.isDirectory -> viewModel.openEntryFolderOrArchive(side, entry)
                        entry.kind == ManagedFileKind.DEX -> dexOpenEntry = entry
                        entry.kind == ManagedFileKind.ENCRYPTED -> decryptTarget = entry
                        FileManagerEngine.isArchiveFile(entry.name) && !entry.isInsideArchive -> quickArchiveEntry = entry
                        else -> viewModel.resolveEntryToLocalFile(entry) { file ->
                            onOpenFileInEditor(file, entry.name, entry.kind == ManagedFileKind.SO_LIB || entry.kind == ManagedFileKind.BINARY)
                        }
                    }
                }
                val onLongPressEntry: (PaneSide, ManagedFileEntry) -> Unit = { side, entry ->
                    viewModel.setActiveSide(side)
                    contextEntry = entry
                }

                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (!showDualPane) {
                        FilePaneList(
                            side = state.activeSide,
                            pane = activePane,
                            isActive = true,
                            onFocus = {},
                            onGoUp = { viewModel.goUp() },
                            onTap = onTapEntry,
                            onLongPress = onLongPressEntry,
                            onToggleCheck = viewModel::toggleSelect,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    } else {
                        FilePaneList(
                            side = PaneSide.LEFT,
                            pane = state.left,
                            isActive = state.activeSide == PaneSide.LEFT,
                            onFocus = { viewModel.setActiveSide(PaneSide.LEFT) },
                            onGoUp = { viewModel.setActiveSide(PaneSide.LEFT); viewModel.goUp() },
                            onTap = onTapEntry,
                            onLongPress = onLongPressEntry,
                            onToggleCheck = viewModel::toggleSelect,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                        VerticalDivider(thickness = 1.dp, color = studio.border)
                        FilePaneList(
                            side = PaneSide.RIGHT,
                            pane = state.right,
                            isActive = state.activeSide == PaneSide.RIGHT,
                            onFocus = { viewModel.setActiveSide(PaneSide.RIGHT) },
                            onGoUp = { viewModel.setActiveSide(PaneSide.RIGHT); viewModel.goUp() },
                            onTap = onTapEntry,
                            onLongPress = onLongPressEntry,
                            onToggleCheck = viewModel::toggleSelect,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                }

                HorizontalDivider(color = studio.border)

                // Exact MT Manager 5-icon bottom bar: <  >  +  ⇄  ↑
                Surface(color = studio.toolbar, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = viewModel::goBack,
                            enabled = activePane.canGoBack,
                            modifier = Modifier.weight(1f).testTag("fm_bar_back")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                                contentDescription = "Mundur",
                                tint = if (activePane.canGoBack) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.35f)
                            )
                        }
                        IconButton(
                            onClick = viewModel::goForward,
                            enabled = activePane.canGoForward,
                            modifier = Modifier.weight(1f).testTag("fm_bar_forward")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = "Maju",
                                tint = if (activePane.canGoForward) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.35f)
                            )
                        }
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            IconButton(
                                onClick = { showCreateMenu = true },
                                modifier = Modifier.fillMaxWidth().testTag("fm_bar_add")
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "Buat baru", tint = cs.onSurface)
                            }
                            DropdownMenu(expanded = showCreateMenu, onDismissRequest = { showCreateMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Folder Baru") },
                                    onClick = { showCreateMenu = false; showNewFolderDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("File Baru") },
                                    onClick = { showCreateMenu = false; showNewFileDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("Impor File dari Perangkat") },
                                    onClick = { showCreateMenu = false; importFileLauncher.launch(arrayOf("*/*")) }
                                )
                            }
                        }
                        IconButton(
                            onClick = viewModel::syncOppositeToActive,
                            modifier = Modifier.weight(1f).testTag("fm_bar_sync")
                        ) {
                            Icon(Icons.Outlined.SwapHoriz, contentDescription = "Sinkronkan panel", tint = cs.onSurface)
                        }
                        IconButton(
                            onClick = viewModel::goUp,
                            enabled = activePane.canGoUp,
                            modifier = Modifier.weight(1f).testTag("fm_bar_up")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ArrowUpward,
                                contentDescription = "Folder induk",
                                tint = if (activePane.canGoUp) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.35f)
                            )
                        }
                    }
                }
            }
        }
    }

    // ZArchiver-simple quick popup on short tap of archive/APK/APKS
    quickArchiveEntry?.let { entry ->
        val options = buildList {
            add(Triple("Lihat Isi", true) { viewModel.openEntryFolderOrArchive(state.activeSide, entry) })
            add(Triple("Ekstrak di Sini", true) { viewModel.extractArchive(entry, toOppositePane = false) })
            add(Triple("Ekstrak ke Panel Sebelah", true) { viewModel.extractArchive(entry, toOppositePane = true) })
            if (entry.kind == ManagedFileKind.APK) {
                add(Triple("Buka di APK Editor", true) { onOpenApkInEditor(File(entry.absolutePath), entry.name) })
                add(Triple("Sign APK", true) { onSendToSign(File(entry.absolutePath), entry.name) })
                add(Triple("Verifikasi Signature", true) { onSendToVerify(File(entry.absolutePath), entry.name) })
            }
            if (FileManagerEngine.isSplitBundle(entry.name)) {
                add(Triple("Gabung Split APK (.apks/.xapk)", true) { onSendToSplitMerger(File(entry.absolutePath)) })
            }
        }
        MtOptionListDialog(
            title = entry.name,
            options = options,
            onDismiss = { quickArchiveEntry = null }
        )
    }

    // MT Manager 2-column context menu (long-press)
    contextEntry?.let { entry ->
        val targets = activeEntriesOrSingle(entry)
        MtTwoColumnMenuDialog(
            title = entry.name,
            selectionCount = targets.size,
            entry = entry,
            onDismiss = { contextEntry = null },
            onCopyOpposite = { viewModel.copyOrMoveToOpposite(targets, move = false) },
            onMoveOpposite = { viewModel.copyOrMoveToOpposite(targets, move = true) },
            onDelete = { deleteConfirmList = targets },
            onRename = { renameEntry = entry },
            onTools = { toolsEntry = entry },
            onCompress = { compressList = targets },
            onProperties = { viewModel.showProperties(entry) },
            onShare = {
                viewModel.resolveEntryToLocalFile(entry) { file ->
                    SafFileHelper.shareFile(context, file, "*/*")
                }
            },
            onExtract = { viewModel.extractArchive(entry, toOppositePane = true) },
            onSign = {
                viewModel.resolveEntryToLocalFile(entry) { file ->
                    onSendToSign(file, entry.name)
                }
            },
            onOpenWith = {
                if (entry.kind == ManagedFileKind.DEX) {
                    dexOpenEntry = entry
                } else {
                    viewModel.resolveEntryToLocalFile(entry) { file ->
                        onOpenFileInEditor(file, entry.name, false)
                    }
                }
            },
            onAddBookmark = { viewModel.addBookmark(entry) }
        )
    }

    // MT Manager Tools dialog (all real & working)
    toolsEntry?.let { entry ->
        val selected = activeEntriesOrSingle(entry)
        MtOptionListDialog(
            title = "Tools",
            options = listOf(
                Triple("Split file", !entry.isDirectory) { splitTarget = entry },
                Triple("Merge files (${selected.size})", selected.size >= 2) { mergeList = selected },
                Triple("Encrypt file (AES-256)", !entry.isDirectory) { encryptTarget = entry },
                Triple("Decrypt file (.kfenc)", !entry.isDirectory) { decryptTarget = entry },
                Triple("Swap file names", selected.size == 2) { viewModel.swapSelectedNames(selected) },
                Triple("Export file list (.txt)", true) { viewModel.exportCurrentList(asCsv = false) },
                Triple("Export file list (.csv)", true) { viewModel.exportCurrentList(asCsv = true) },
                Triple("Hash & Compare (Diff)", !entry.isDirectory) {
                    viewModel.resolveEntryToLocalFile(entry) { file -> onSendToDiff(file) }
                }
            ),
            onDismiss = { toolsEntry = null }
        )
    }

    // MT Manager Open With... DEX dialog (all real & working)
    dexOpenEntry?.let { entry ->
        MtOptionListDialog(
            title = "Open with…",
            options = listOf(
                Triple("Dex Editor (Smali & Strings)", true) {
                    viewModel.resolveEntryToLocalFile(entry) { file ->
                        onOpenFileInEditor(file, entry.name, false)
                    }
                },
                Triple("Repair dex file", true) { viewModel.repairDexHeader(entry) },
                Triple("Dex property", true) { viewModel.inspectDex(entry) },
                Triple("Dex2Smali (Export ZIP)", true) { viewModel.exportDex2Smali(entry) },
                Triple("Translation mode (Strings)", true) {
                    viewModel.resolveEntryToLocalFile(entry) { file ->
                        onOpenFileInEditor(file, entry.name, false)
                    }
                },
                Triple("Hex Editor", true) {
                    viewModel.resolveEntryToLocalFile(entry) { file ->
                        onOpenFileInEditor(file, entry.name, true)
                    }
                }
            ),
            onDismiss = { dexOpenEntry = null }
        )
    }

    // Supporting dialogs
    if (showNewFolderDialog) {
        SimpleInputDialog(
            title = "Folder Baru",
            label = "Nama folder",
            confirmLabel = "Buat",
            onConfirm = viewModel::createFolder,
            onDismiss = { showNewFolderDialog = false }
        )
    }
    if (showNewFileDialog) {
        SimpleInputDialog(
            title = "File Baru",
            label = "Nama file (contoh: note.txt)",
            confirmLabel = "Buat",
            onConfirm = viewModel::createFile,
            onDismiss = { showNewFileDialog = false }
        )
    }
    renameEntry?.let { target ->
        SimpleInputDialog(
            title = "Rename",
            label = "Nama baru",
            initialValue = target.name,
            confirmLabel = "Simpan",
            onConfirm = { newName -> viewModel.renameEntry(target, newName) },
            onDismiss = { renameEntry = null }
        )
    }
    deleteConfirmList?.let { targets ->
        AlertDialog(
            onDismissRequest = { deleteConfirmList = null },
            containerColor = studio.dialogSurface,
            title = { Text("Hapus ${targets.size} item?") },
            text = { Text("Item yang dihapus tidak dapat dikembalikan.") },
            dismissButton = { TextButton(onClick = { deleteConfirmList = null }) { Text("Batal") } },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteEntries(targets)
                    deleteConfirmList = null
                }) { Text("Hapus", color = cs.error) }
            }
        )
    }
    compressList?.let { targets ->
        val defaultName = if (targets.size == 1) "${targets.first().name}.zip" else "archive.zip"
        SimpleInputDialog(
            title = "Compress ke ZIP",
            label = "Nama arsip ZIP",
            initialValue = defaultName,
            confirmLabel = "Kompres",
            onConfirm = { name -> viewModel.compressEntries(targets, name) },
            onDismiss = { compressList = null }
        )
    }
    splitTarget?.let { target ->
        SimpleInputDialog(
            title = "Split file",
            label = "Ukuran per bagian (MB)",
            initialValue = "5",
            confirmLabel = "Pecah",
            onConfirm = { mbText ->
                val mb = mbText.toIntOrNull()?.coerceAtLeast(1) ?: 5
                viewModel.splitFile(target, mb)
            },
            onDismiss = { splitTarget = null }
        )
    }
    mergeList?.let { targets ->
        val defaultOut = targets.first().name.substringBefore(".part")
        SimpleInputDialog(
            title = "Merge files (${targets.size})",
            label = "Nama file gabungan",
            initialValue = defaultOut,
            confirmLabel = "Gabung",
            onConfirm = { outName -> viewModel.mergeSelectedFiles(targets, outName) },
            onDismiss = { mergeList = null }
        )
    }
    encryptTarget?.let { target ->
        PasswordToolDialog(
            title = "Encrypt file",
            subtitle = "File '${target.name}' akan dienkripsi AES-256-GCM menjadi ${target.name}.kfenc.",
            confirmLabel = "Enkripsi",
            onConfirm = { pwd -> viewModel.encryptFile(target, pwd) },
            onDismiss = { encryptTarget = null }
        )
    }
    decryptTarget?.let { target ->
        PasswordToolDialog(
            title = "Decrypt file",
            subtitle = "Masukkan kata sandi untuk membuka '${target.name}'.",
            confirmLabel = "Dekripsi",
            onConfirm = { pwd -> viewModel.decryptFile(target, pwd) },
            onDismiss = { decryptTarget = null }
        )
    }
    state.propertiesInfo?.let { info ->
        FilePropertiesDialog(
            info = info,
            onCopyText = { text ->
                clipboard.setText(AnnotatedString(text))
                onShowMessage("Disalin ke papan klip.")
            },
            onSendToDiff = {
                viewModel.resolveEntryToLocalFile(info.entry) { file -> onSendToDiff(file) }
            },
            onDismiss = viewModel::dismissProperties
        )
    }
    state.dexPropertyInfo?.let { (name, prop) ->
        DexPropertyDialog(
            fileName = name,
            prop = prop,
            onRepair = {
                dexOpenEntry?.let(viewModel::repairDexHeader)
                    ?: state.activePane.entries.firstOrNull { it.name == name }?.let(viewModel::repairDexHeader)
            },
            onDismiss = viewModel::dismissDexProperty
        )
    }
}

@Composable
private fun DrawerRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FilePaneList(
    side: PaneSide,
    pane: FilePaneState,
    isActive: Boolean,
    onFocus: () -> Unit,
    onGoUp: () -> Unit,
    onTap: (PaneSide, ManagedFileEntry) -> Unit,
    onLongPress: (PaneSide, ManagedFileEntry) -> Unit,
    onToggleCheck: (PaneSide, ManagedFileEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    val paneBg = if (isActive) studio.paneActive else studio.paneInactive
    val multiSelectMode = pane.selectedKeys.isNotEmpty()

    Column(
        modifier = modifier
            .background(paneBg)
            .clickable(onClick = onFocus)
    ) {
        // Subtle active pane indicator line
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(if (isActive) cs.primary.copy(alpha = 0.7f) else Color.Transparent)
        )
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 2.dp)
        ) {
            if (pane.canGoUp) {
                item(key = "${side}_parent") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(onClick = onGoUp)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FlatFileIcon(ManagedFileKind.PARENT)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "..",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
            if (pane.entries.isEmpty()) {
                item(key = "${side}_empty") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Folder kosong",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(pane.entries, key = { it.key }) { entry ->
                    val checked = entry.key in pane.selectedKeys
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .background(if (checked) cs.primaryContainer.copy(alpha = 0.35f) else Color.Transparent)
                            .combinedClickable(
                                onClick = {
                                    if (multiSelectMode) onToggleCheck(side, entry) else onTap(side, entry)
                                },
                                onLongClick = { onLongPress(side, entry) }
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (multiSelectMode) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { onToggleCheck(side, entry) }
                            )
                        } else {
                            FlatFileIcon(entry.kind)
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    append(formatCompactDate(entry.lastModifiedMillis))
                                    if (!entry.isDirectory) {
                                        append("  ")
                                        append(formatCompactBytes(entry.sizeBytes))
                                    }
                                },
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = studio.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FlatFileIcon(kind: ManagedFileKind) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    val (icon, bgColor, fgColor) = when (kind) {
        ManagedFileKind.PARENT, ManagedFileKind.FOLDER -> Triple(
            Icons.Outlined.Folder,
            if (studio.isDark) Color(0xFF3A3A3A) else Color(0xFFE0E0E0),
            if (studio.isDark) Color(0xFFD0D0D0) else Color(0xFF4A4A4A)
        )
        ManagedFileKind.APK, ManagedFileKind.SPLIT_BUNDLE -> Triple(
            Icons.Outlined.Android,
            studio.verifiedContainer,
            studio.verifiedOnContainer
        )
        ManagedFileKind.ARCHIVE -> Triple(
            Icons.Outlined.Archive,
            studio.warningContainer,
            studio.warningOnContainer
        )
        ManagedFileKind.DEX -> Triple(
            Icons.Outlined.DataObject,
            cs.primaryContainer,
            cs.onPrimaryContainer
        )
        ManagedFileKind.SO_LIB, ManagedFileKind.BINARY -> Triple(
            Icons.Outlined.Memory,
            if (studio.isDark) Color(0xFF36323F) else Color(0xFFE5E0EC),
            studio.directive
        )
        ManagedFileKind.ENCRYPTED -> Triple(
            Icons.Outlined.Lock,
            cs.errorContainer,
            cs.onErrorContainer
        )
        ManagedFileKind.CODE -> Triple(
            Icons.Outlined.Code,
            if (studio.isDark) Color(0xFF2E363D) else Color(0xFFE2E8EE),
            cs.primary
        )
        ManagedFileKind.OTHER -> Triple(
            Icons.AutoMirrored.Outlined.InsertDriveFile,
            if (studio.isDark) Color(0xFF343434) else Color(0xFFE6E6E6),
            cs.onSurfaceVariant
        )
    }
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = bgColor,
        modifier = Modifier.size(30.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
