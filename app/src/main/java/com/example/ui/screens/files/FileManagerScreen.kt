package com.example.ui.screens.files

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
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
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.CompareArrows
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FilterNone
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SettingsBrightness
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SyncAlt
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VerticalSplit
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.FilterChip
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.installer.ApkInstallerEngine
import com.example.core.privileged.StorageAccessMode
import com.example.core.privileged.StoragePermissionHelper
import com.example.core.tools.ArchiveProEngine
import com.example.core.tools.ExternalForceType
import com.example.core.tools.FileManagerEngine
import com.example.core.tools.FileSortMode
import com.example.core.tools.InternalOpenHandler
import com.example.core.tools.ManagedFileEntry
import com.example.core.tools.ManagedFileKind
import com.example.core.tools.MediaCategory
import com.example.core.tools.MediaMetadataAndExifEngine
import com.example.core.tools.OpenWithEngine
import com.example.core.tools.TransferQueueManager
import com.example.core.tools.TransferStatus
import com.example.core.tools.VaultAndBackupEngine
import com.example.core.tools.formatCompactBytes
import com.example.core.tools.formatCompactDate
import com.example.ui.screens.more.MoreSubScreen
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
    onOpenUtility: (MoreSubScreen) -> Unit = {},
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
    var chmodTarget by remember { mutableStateOf<ManagedFileEntry?>(null) }
    var imageViewerFile by remember { mutableStateOf<File?>(null) }
    var fontViewerFile by remember { mutableStateOf<File?>(null) }
    var pdfViewerFile by remember { mutableStateOf<File?>(null) }
    var sqliteViewerFile by remember { mutableStateOf<File?>(null) }
    var shellScriptFile by remember { mutableStateOf<File?>(null) }
    var batchRenameFiles by remember { mutableStateOf<List<File>?>(null) }
    var mergeDexList by remember { mutableStateOf<List<ManagedFileEntry>?>(null) }
    var passwordExtractTarget by remember { mutableStateOf<Pair<ManagedFileEntry, Boolean>?>(null) }
    var openWithTarget by remember { mutableStateOf<Pair<ManagedFileEntry, File>?>(null) }
    var audioVideoFile by remember { mutableStateOf<File?>(null) }
    var exifTargetFile by remember { mutableStateOf<File?>(null) }
    var showPatternSelectDialog by remember { mutableStateOf(false) }
    var timestampTarget by remember { mutableStateOf<ManagedFileEntry?>(null) }
    var showCommandPalette by remember { mutableStateOf(false) }
    var showTransferQueue by remember { mutableStateOf(false) }
    var symlinkTarget by remember { mutableStateOf<ManagedFileEntry?>(null) }
    var showRemountDialog by remember { mutableStateOf(false) }
    var quickPreviewEntry by remember { mutableStateOf<ManagedFileEntry?>(null) }
    val transferJobs by TransferQueueManager.jobs.collectAsStateWithLifecycle()
    val lastRenameUndo by TransferQueueManager.lastRenameUndo.collectAsStateWithLifecycle()
    val activeTransferCount = transferJobs.count { it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED }

    val lifecycleOwner = LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val legacyStoragePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshPermissions()
        viewModel.refreshBoth()
    }

    val requestAllFilesAccess: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            StoragePermissionHelper.openAllFilesAccessSettings(context)
        } else {
            legacyStoragePermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }

    val requestInstallPermission: () -> Unit = {
        runCatching {
            context.startActivity(ApkInstallerEngine.createUnknownSourcesSettingsIntent(context))
        }
    }

    val safFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.openSafFolder(context, uri)
    }
    val importFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = SafFileHelper.getDisplayName(context, uri)
            viewModel.importFileToWorkspace(context, uri, name)
        }
    }

    LaunchedEffect(state.pendingPermissionIntent) {
        state.pendingPermissionIntent?.let { intent ->
            runCatching { context.startActivity(intent) }
            viewModel.consumePendingPermissionIntent()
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

    val dispatchInternalHandler: (ManagedFileEntry, File, InternalOpenHandler) -> Unit = { entry, file, handler ->
        when (handler) {
            InternalOpenHandler.TEXT_EDITOR -> onOpenFileInEditor(file, entry.name, false)
            InternalOpenHandler.HEX_VIEWER -> onOpenFileInEditor(file, entry.name, true)
            InternalOpenHandler.IMAGE_VIEWER -> imageViewerFile = file
            InternalOpenHandler.AUDIO_VIDEO -> audioVideoFile = file
            InternalOpenHandler.FONT_VIEWER -> fontViewerFile = file
            InternalOpenHandler.PDF_VIEWER -> pdfViewerFile = file
            InternalOpenHandler.SQLITE_VIEWER -> sqliteViewerFile = file
            InternalOpenHandler.SHELL_SCRIPT -> shellScriptFile = file
            InternalOpenHandler.ARCHIVE_BROWSER -> {
                if (ArchiveProEngine.isExtendedArchive(entry.name)) {
                    viewModel.navigateTo(state.activeSide, PaneLocation.ArchiveDir(file.absolutePath, ""))
                } else {
                    quickArchiveEntry = entry
                }
            }
            InternalOpenHandler.APK_INSPECTOR -> {
                if (entry.kind == ManagedFileKind.APK) onOpenApkInEditor(file, entry.name)
                else viewModel.installPackageEntry(entry)
            }
            InternalOpenHandler.EXIF_METADATA -> exifTargetFile = file
        }
    }

    val openWithResolvedEntry: (ManagedFileEntry) -> Unit = { entry ->
        viewModel.resolveEntryToLocalFile(entry) { file ->
            openWithTarget = entry to file
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = studio.dialogSurface,
                modifier = Modifier.width(280.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = cs.onSurface,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                    Text(
                        text = "AE Manager Power Suite",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    HorizontalDivider(color = studio.border, modifier = Modifier.padding(vertical = 8.dp))
                    Text(
                        text = "1. MODE AKSES & IZIN",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                    DrawerRow(
                        icon = Icons.Outlined.FolderOpen,
                        label = "Akses Semua File: ${if (state.hasAllFilesAccess) "Aktif" else "Aktifkan"}",
                        onClick = { scope.launch { drawerState.close() }; requestAllFilesAccess() }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.Android,
                        label = "Izin Install APK: ${if (state.canInstallPackages) "Aktif" else "Aktifkan"}",
                        onClick = { scope.launch { drawerState.close() }; requestInstallPermission() }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.Memory,
                        label = "Shizuku: ${state.shizukuStatus.label}",
                        onClick = {
                            scope.launch { drawerState.close() }
                            val extRoot = StoragePermissionHelper.getExternalStorageRootPath()
                            viewModel.openWithAccessMode("$extRoot/Android/data", StorageAccessMode.SHIZUKU)
                        }
                    )
                    val rootLabel = when (state.rootAvailable) {
                        true -> "Aktif (uid=0)"
                        false -> "Tidak Tersedia"
                        null -> "Cek & Buka /"
                    }
                    DrawerRow(
                        icon = Icons.Outlined.Lock,
                        label = "Root (su): $rootLabel",
                        onClick = {
                            scope.launch { drawerState.close() }
                            viewModel.openWithAccessMode("/", StorageAccessMode.ROOT)
                        }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.DeleteOutline,
                        label = "Recycle Bin: ${if (state.recycleBinEnabled) "Aktif" else "Mati"}",
                        onClick = { viewModel.toggleRecycleBinEnabled() }
                    )
                    HorizontalDivider(color = studio.border, modifier = Modifier.padding(vertical = 8.dp))
                    Text(
                        text = "2. KONEKSI JARINGAN & SERVER",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                    DrawerRow(
                        icon = Icons.Outlined.Cloud,
                        label = "FTP / FTPS / SFTP / SMB / WebDAV",
                        onClick = { scope.launch { drawerState.close() }; onOpenUtility(MoreSubScreen.CONNECTIONS) }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.Radar,
                        label = "Pemindai Jaringan LAN",
                        onClick = { scope.launch { drawerState.close() }; onOpenUtility(MoreSubScreen.LAN_SCANNER) }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.Wifi,
                        label = "Server Transfer Wi-Fi (HTTP)",
                        onClick = { scope.launch { drawerState.close() }; onOpenUtility(MoreSubScreen.HTTP_SERVER) }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.SyncAlt,
                        label = "Server FTP LAN (PASV)",
                        onClick = { scope.launch { drawerState.close() }; onOpenUtility(MoreSubScreen.FTP_SERVER) }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.Terminal,
                        label = "Terminal SSH",
                        onClick = { scope.launch { drawerState.close() }; onOpenUtility(MoreSubScreen.SSH_TERMINAL) }
                    )
                    HorizontalDivider(color = studio.border, modifier = Modifier.padding(vertical = 8.dp))
                    Text(
                        text = "3. ALAT POWER & KEBERSIHAN",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                    DrawerRow(
                        icon = Icons.Outlined.CleaningServices,
                        label = "Dasbor & Pembersih Disk",
                        onClick = { scope.launch { drawerState.close() }; onOpenUtility(MoreSubScreen.STORAGE_CLEANER) }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.CompareArrows,
                        label = "Banding & Sinkronisasi Folder",
                        onClick = { scope.launch { drawerState.close() }; onOpenUtility(MoreSubScreen.FOLDER_SYNC) }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.Lock,
                        label = "Brankas Terenkripsi (AES)",
                        onClick = { scope.launch { drawerState.close() }; onOpenUtility(MoreSubScreen.VAULT) }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.Android,
                        label = "App Manager (Backup APK/APKS)",
                        onClick = { scope.launch { drawerState.close() }; onOpenUtility(MoreSubScreen.APP_MANAGER) }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.Search,
                        label = "Pencarian Rekursif & Isi Teks",
                        onClick = { scope.launch { drawerState.close() }; onOpenUtility(MoreSubScreen.RECURSIVE_SEARCH) }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.PieChart,
                        label = "Analisis Ruang Disk",
                        onClick = { scope.launch { drawerState.close() }; onOpenUtility(MoreSubScreen.DISK_USAGE) }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.FilterNone,
                        label = "Cari File Duplikat",
                        onClick = { scope.launch { drawerState.close() }; onOpenUtility(MoreSubScreen.DUPLICATES) }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.DeleteOutline,
                        label = "Recycle Bin (Sampah)",
                        onClick = { scope.launch { drawerState.close() }; onOpenUtility(MoreSubScreen.RECYCLE_BIN) }
                    )
                    HorizontalDivider(color = studio.border, modifier = Modifier.padding(vertical = 8.dp))
                    Text(
                        text = "4. PENYIMPANAN & BOOKMARK",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                    state.bookmarks.forEach { (label, path) ->
                        DrawerRow(
                            icon = Icons.Outlined.Bookmark,
                            label = label,
                            onClick = {
                                scope.launch { drawerState.close() }
                                viewModel.openSmartPath(state.activeSide, path)
                            }
                        )
                    }
                    if (state.recentFolders.isNotEmpty()) {
                        Text(
                            text = "TERAKHIR DIBUKA",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                        state.recentFolders.take(5).forEach { rPath ->
                            DrawerRow(
                                icon = Icons.Outlined.History,
                                label = File(rPath).name.ifBlank { rPath },
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    viewModel.openSmartPath(state.activeSide, rPath)
                                }
                            )
                        }
                    }
                    DrawerRow(
                        icon = Icons.Outlined.FolderOpen,
                        label = "Buka Folder Perangkat (SAF)",
                        onClick = { scope.launch { drawerState.close() }; safFolderLauncher.launch(null) }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.Add,
                        label = "Impor File ke Panel Aktif",
                        onClick = { scope.launch { drawerState.close() }; importFileLauncher.launch(arrayOf("*/*")) }
                    )
                    HorizontalDivider(color = studio.border, modifier = Modifier.padding(vertical = 8.dp))
                    Text(
                        text = "5. TAMPILAN & BACKUP",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                    DrawerRow(
                        icon = if (state.showHiddenFiles) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                        label = if (state.showHiddenFiles) "Sembunyikan File Dotfile" else "Tampilkan File Tersembunyi",
                        onClick = { viewModel.toggleShowHiddenFiles() }
                    )
                    DrawerRow(
                        icon = if (state.viewMode == "GRID") Icons.Outlined.ViewList else Icons.Outlined.GridView,
                        label = if (state.viewMode == "GRID") "Tampilan Daftar (List)" else "Tampilan Grid",
                        onClick = { viewModel.toggleViewMode() }
                    )
                    DrawerRow(
                        icon = Icons.Outlined.Bookmark,
                        label = "Kelola Bookmark & Backup JSON",
                        onClick = { scope.launch { drawerState.close() }; onOpenUtility(MoreSubScreen.BOOKMARK_BACKUP) }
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
            val isWidePreview = maxWidth >= 840.dp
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
                        IconButton(
                            onClick = { showCommandPalette = true },
                            modifier = Modifier.testTag("fm_command_palette_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Terminal,
                                contentDescription = "Command Palette",
                                tint = cs.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { showTransferQueue = true },
                            modifier = Modifier.testTag("fm_transfer_queue_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SyncAlt,
                                contentDescription = "Antrian Transfer ($activeTransferCount aktif)",
                                tint = if (activeTransferCount > 0) cs.primary else cs.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { viewModel.toggleViewMode() },
                            modifier = Modifier.testTag("fm_toggle_view_mode")
                        ) {
                            Icon(
                                imageVector = if (state.viewMode == "GRID") Icons.Outlined.ViewList else Icons.Outlined.GridView,
                                contentDescription = "Ubah tampilan List/Grid",
                                tint = cs.onSurfaceVariant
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
                                    text = { Text("Command Palette") },
                                    leadingIcon = { Icon(Icons.Outlined.Terminal, null) },
                                    onClick = { showOverflowMenu = false; showCommandPalette = true }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (state.showHiddenFiles) "Sembunyikan Dotfile" else "Tampilkan File Tersembunyi") },
                                    onClick = { showOverflowMenu = false; viewModel.toggleShowHiddenFiles() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Pilih Berdasarkan Pola (*.*)") },
                                    onClick = { showOverflowMenu = false; showPatternSelectDialog = true }
                                )
                                DropdownMenuItem(
                                    text = { Text("Balikkan Pilihan (Invert)") },
                                    onClick = { showOverflowMenu = false; viewModel.invertSelection(state.activeSide) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Pilih Semua") },
                                    onClick = { showOverflowMenu = false; viewModel.selectAll(state.activeSide) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Toggle .nomedia (Sembunyikan Galeri)") },
                                    onClick = { showOverflowMenu = false; viewModel.toggleNoMedia() }
                                )
                                if (lastRenameUndo != null) {
                                    DropdownMenuItem(
                                        text = { Text("Undo Multi-Rename Terakhir") },
                                        onClick = { showOverflowMenu = false; viewModel.undoLastBatchRename() }
                                    )
                                }
                                if (activePane.location is PaneLocation.PrivilegedDir &&
                                    (activePane.location as PaneLocation.PrivilegedDir).mode == StorageAccessMode.ROOT
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Remount Partisi R/W (Root)") },
                                        onClick = { showOverflowMenu = false; showRemountDialog = true }
                                    )
                                }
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

                // Multi-Tab strip for active pane + Category filter chips
                val activeTabs = if (state.activeSide == PaneSide.LEFT) state.leftTabs else state.rightTabs
                val activeTabIdx = if (state.activeSide == PaneSide.LEFT) state.activeLeftTabIndex else state.activeRightTabIndex
                LazyRow(
                    modifier = Modifier.fillMaxWidth().background(studio.toolbar).padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    activeTabs.forEachIndexed { idx, tabLoc ->
                        item(key = "tab_${state.activeSide}_$idx") {
                            val selected = idx == activeTabIdx
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (selected) cs.primaryContainer else cs.surfaceContainer,
                                modifier = Modifier
                                    .heightIn(min = 36.dp)
                                    .clickable { viewModel.switchTab(state.activeSide, idx) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = tabLoc.shortTitle().take(18),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                    if (activeTabs.size > 1) {
                                        Spacer(Modifier.width(4.dp))
                                        Icon(
                                            Icons.Outlined.Close,
                                            contentDescription = "Tutup tab",
                                            modifier = Modifier
                                                .size(14.dp)
                                                .clickable { viewModel.closeTab(state.activeSide, idx) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item(key = "tab_add") {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = cs.surfaceContainer,
                            modifier = Modifier
                                .heightIn(min = 36.dp)
                                .clickable { viewModel.addTab(state.activeSide) }
                                .testTag("fm_add_tab_button")
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.Add, contentDescription = "Tab baru", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    items(MediaCategory.entries) { cat ->
                        FilterChip(
                            selected = state.activeCategoryFilter == cat,
                            onClick = { viewModel.setCategoryFilter(cat) },
                            label = { Text(cat.label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                            modifier = Modifier.heightIn(min = 36.dp)
                        )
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

                state.restrictedHintPath?.let { hintPath ->
                    Surface(color = studio.paneActive, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Folder dibatasi Android. Buka lewat:",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { viewModel.openWithAccessMode(hintPath, StorageAccessMode.SHIZUKU) }) {
                                Text("Shizuku")
                            }
                            TextButton(onClick = { viewModel.openWithAccessMode(hintPath, StorageAccessMode.ROOT) }) {
                                Text("Root")
                            }
                        }
                    }
                    HorizontalDivider(color = studio.border)
                }

                HorizontalDivider(color = studio.border)

                // Pane area (1 or 2 panes side-by-side)
                val onTapEntry: (PaneSide, ManagedFileEntry) -> Unit = { side, entry ->
                    viewModel.setActiveSide(side)
                    quickPreviewEntry = entry
                    val ext = entry.name.substringAfterLast('.', "").lowercase()
                    val savedAssoc = if (!entry.isDirectory) state.openWithAssociations[ext] else null
                    val parsedAssoc = savedAssoc?.let { OpenWithEngine.parseAssociation(it) }
                    when {
                        entry.isDirectory -> viewModel.openEntryFolderOrArchive(side, entry)
                        parsedAssoc != null -> {
                            viewModel.resolveEntryToLocalFile(entry) { file ->
                                if (parsedAssoc.first == "external") {
                                    val ft = ExternalForceType.entries.firstOrNull { it.id == parsedAssoc.second } ?: ExternalForceType.AUTO
                                    OpenWithEngine.openExternal(context, file, ft)
                                        .onFailure { onShowMessage("Gagal membuka aplikasi eksternal: ${it.message}") }
                                } else {
                                    val handler = InternalOpenHandler.entries.firstOrNull { it.id == parsedAssoc.second } ?: InternalOpenHandler.TEXT_EDITOR
                                    dispatchInternalHandler(entry, file, handler)
                                }
                            }
                        }
                        entry.kind == ManagedFileKind.DEX -> dexOpenEntry = entry
                        entry.kind == ManagedFileKind.ENCRYPTED -> decryptTarget = entry
                        (FileManagerEngine.isArchiveFile(entry.name) || ArchiveProEngine.isExtendedArchive(entry.name)) && !entry.isInsideArchive -> {
                            quickArchiveEntry = entry
                        }
                        ext in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp") -> {
                            viewModel.resolveEntryToLocalFile(entry) { imageViewerFile = it }
                        }
                        ext in setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "mp4", "mkv", "mov", "webm", "avi", "3gp") -> {
                            viewModel.resolveEntryToLocalFile(entry) { audioVideoFile = it }
                        }
                        ext in setOf("ttf", "otf") -> {
                            viewModel.resolveEntryToLocalFile(entry) { fontViewerFile = it }
                        }
                        ext == "pdf" -> {
                            viewModel.resolveEntryToLocalFile(entry) { pdfViewerFile = it }
                        }
                        ext in setOf("db", "sqlite", "sqlite3") -> {
                            viewModel.resolveEntryToLocalFile(entry) { sqliteViewerFile = it }
                        }
                        ext == "sh" -> {
                            viewModel.resolveEntryToLocalFile(entry) { shellScriptFile = it }
                        }
                        else -> viewModel.resolveEntryToLocalFile(entry) { file ->
                            onOpenFileInEditor(file, entry.name, entry.kind == ManagedFileKind.SO_LIB || entry.kind == ManagedFileKind.BINARY)
                        }
                    }
                }
                val onLongPressEntry: (PaneSide, ManagedFileEntry) -> Unit = { side, entry ->
                    viewModel.setActiveSide(side)
                    quickPreviewEntry = entry
                    contextEntry = entry
                }
                val isGridMode = state.viewMode == "GRID"
                val showQuickPreview = isWidePreview && quickPreviewEntry != null

                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (!showDualPane) {
                        FilePaneList(
                            side = state.activeSide,
                            pane = activePane,
                            isActive = true,
                            isGridMode = isGridMode,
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
                            isGridMode = isGridMode,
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
                            isGridMode = isGridMode,
                            onFocus = { viewModel.setActiveSide(PaneSide.RIGHT) },
                            onGoUp = { viewModel.setActiveSide(PaneSide.RIGHT); viewModel.goUp() },
                            onTap = onTapEntry,
                            onLongPress = onLongPressEntry,
                            onToggleCheck = viewModel::toggleSelect,
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                    if (showQuickPreview) {
                        val pe = quickPreviewEntry!!
                        VerticalDivider(thickness = 1.dp, color = studio.border)
                        Column(
                            modifier = Modifier
                                .width(240.dp)
                                .fillMaxHeight()
                                .background(studio.toolbar)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Pratinjau Cepat", style = MaterialTheme.typography.labelLarge, color = cs.primary)
                            HorizontalDivider(color = studio.border)
                            Text(pe.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(if (pe.isDirectory) "Folder" else formatCompactBytes(pe.sizeBytes), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            Text(formatCompactDate(pe.lastModifiedMillis), style = MaterialTheme.typography.labelSmall, color = studio.textMuted)
                            Text(pe.absolutePath, style = MaterialTheme.typography.labelSmall, fontFamily = JetBrainsMonoFontFamily, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            if (!pe.isDirectory) {
                                TextButton(onClick = { openWithResolvedEntry(pe) }) {
                                    Text("Buka dengan…")
                                }
                            }
                        }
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

    // ZArchiver-simple quick popup on short tap of archive/APK/APKS/XAPK/APKM
    quickArchiveEntry?.let { entry ->
        val options = buildList {
            if (ApkInstallerEngine.isInstallableFile(entry.name)) {
                add(Triple("Install (${entry.name.substringAfterLast('.').uppercase()})", true) {
                    viewModel.installPackageEntry(entry)
                })
            }
            if (entry.accessMode == StorageAccessMode.STANDARD) {
                val isSingle = ArchiveProEngine.isSingleCompressedFile(entry.name)
                if (!isSingle) {
                    add(Triple("Lihat Isi", true) { viewModel.openEntryFolderOrArchive(state.activeSide, entry) })
                }
                add(Triple("Ekstrak di Sini", true) {
                    val arch = File(entry.absolutePath)
                    if (ArchiveProEngine.isZipArchive(entry.name) && ArchiveProEngine.isPasswordProtectedZip(arch)) {
                        passwordExtractTarget = entry to false
                    } else {
                        viewModel.extractArchive(entry, toOppositePane = false)
                    }
                })
                add(Triple("Ekstrak ke Panel Sebelah", true) {
                    val arch = File(entry.absolutePath)
                    if (ArchiveProEngine.isZipArchive(entry.name) && ArchiveProEngine.isPasswordProtectedZip(arch)) {
                        passwordExtractTarget = entry to true
                    } else {
                        viewModel.extractArchive(entry, toOppositePane = true)
                    }
                })
                if (ArchiveProEngine.isZipArchive(entry.name)) {
                    add(Triple("Uji Integritas Arsip (Test)", true) { viewModel.testArchiveIntegrity(entry) })
                }
            }
            if (entry.kind == ManagedFileKind.APK) {
                add(Triple("Buka di APK Editor", true) {
                    viewModel.resolveEntryToLocalFile(entry) { file -> onOpenApkInEditor(file, entry.name) }
                })
                add(Triple("Sign APK", true) {
                    viewModel.resolveEntryToLocalFile(entry) { file -> onSendToSign(file, entry.name) }
                })
                add(Triple("Verifikasi Signature", true) {
                    viewModel.resolveEntryToLocalFile(entry) { file -> onSendToVerify(file, entry.name) }
                })
            }
            if (FileManagerEngine.isSplitBundle(entry.name)) {
                add(Triple("Gabung Split APK (.apks/.xapk)", true) {
                    viewModel.resolveEntryToLocalFile(entry) { file -> onSendToSplitMerger(file) }
                })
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
                openWithResolvedEntry(entry)
            },
            onAddBookmark = { viewModel.addBookmark(entry) }
        )
    }

    // MT Manager Tools dialog (all real & working)
    toolsEntry?.let { entry ->
        val selected = activeEntriesOrSingle(entry)
        val localFiles = selected.filter { !it.isInsideArchive && it.safDocumentUri == null && it.accessMode == StorageAccessMode.STANDARD }
        val selectedDexCount = localFiles.count { !it.isDirectory && it.kind == ManagedFileKind.DEX }
        val oppIsZip = state.oppositePane.location.let {
            it is PaneLocation.ArchiveDir && ArchiveProEngine.isZipArchive(it.archivePath)
        }
        MtOptionListDialog(
            title = "Tools",
            options = buildList {
                if (ApkInstallerEngine.isInstallableFile(entry.name)) {
                    add(Triple("Install APK / Split Bundle", true) { viewModel.installPackageEntry(entry) })
                }
                if (entry.accessMode == StorageAccessMode.ROOT) {
                    add(Triple("Ubah Izin (chmod)", true) { chmodTarget = entry })
                    add(Triple("Buat Symlink (Root)", true) { symlinkTarget = entry })
                }
                add(Triple("Salin Jalur (Copy Path)", true) {
                    clipboard.setText(AnnotatedString(entry.absolutePath))
                    onShowMessage("Jalur disalin.")
                })
                if (entry.isDirectory && entry.accessMode == StorageAccessMode.STANDARD && !entry.isInsideArchive) {
                    add(Triple("Hitung Ukuran Folder", true) { viewModel.calculateFolderSize(entry) })
                }
                if (!entry.isDirectory) {
                    add(Triple("Buka dengan… (Internal/Eksternal)", true) { openWithResolvedEntry(entry) })
                    add(Triple("Metadata & EXIF / Hapus GPS", true) {
                        viewModel.resolveEntryToLocalFile(entry) { exifTargetFile = it }
                    })
                    add(Triple("Simpan ke Brankas (AES-256)", entry.accessMode == StorageAccessMode.STANDARD && !entry.isInsideArchive) {
                        val src = File(entry.absolutePath)
                        VaultAndBackupEngine.encryptIntoVault(context, src, null, false)
                            .onSuccess { onShowMessage("${it.originalName} disimpan ke Brankas.") }
                            .onFailure { onShowMessage("Gagal enkripsi: ${it.message}") }
                    })
                }
                if (entry.accessMode == StorageAccessMode.STANDARD && !entry.isInsideArchive && entry.safDocumentUri == null) {
                    add(Triple("Ubah Waktu File (Touch)", true) { timestampTarget = entry })
                }
                add(Triple("Multi-Rename Massal (${localFiles.size})", localFiles.isNotEmpty()) {
                    batchRenameFiles = localFiles.map { File(it.absolutePath) }
                })
                if (lastRenameUndo != null) {
                    add(Triple("Undo Multi-Rename Terakhir", true) { viewModel.undoLastBatchRename() })
                }
                if (selectedDexCount >= 2) {
                    add(Triple("Merge DEX ($selectedDexCount file)", true) { mergeDexList = localFiles })
                }
                if (oppIsZip && localFiles.isNotEmpty()) {
                    add(Triple("Tambahkan ke ZIP (panel seberang)", true) { viewModel.addFilesToOppositeZip(localFiles) })
                }
                if (ArchiveProEngine.isZipArchive(entry.name) && !entry.isInsideArchive) {
                    add(Triple("Uji Integritas Arsip", true) { viewModel.testArchiveIntegrity(entry) })
                }
                if (entry.name.endsWith(".sh", ignoreCase = true) && !entry.isDirectory) {
                    add(Triple("Jalankan Skrip Shell (.sh)", true) {
                        viewModel.resolveEntryToLocalFile(entry) { shellScriptFile = it }
                    })
                }
                add(Triple("Split file", !entry.isDirectory && entry.accessMode == StorageAccessMode.STANDARD) { splitTarget = entry })
                add(Triple("Merge files (${selected.size})", selected.size >= 2 && entry.accessMode == StorageAccessMode.STANDARD) { mergeList = selected })
                add(Triple("Encrypt file (AES-256)", !entry.isDirectory && entry.accessMode == StorageAccessMode.STANDARD) { encryptTarget = entry })
                add(Triple("Decrypt file (.kfenc)", !entry.isDirectory && entry.accessMode == StorageAccessMode.STANDARD) { decryptTarget = entry })
                add(Triple("Swap file names", selected.size == 2 && entry.accessMode == StorageAccessMode.STANDARD) { viewModel.swapSelectedNames(selected) })
                add(Triple("Export file list (.txt)", true) { viewModel.exportCurrentList(asCsv = false) })
                add(Triple("Export file list (.csv)", true) { viewModel.exportCurrentList(asCsv = true) })
                add(Triple("Hash & Compare (Diff)", !entry.isDirectory) {
                    viewModel.resolveEntryToLocalFile(entry) { file -> onSendToDiff(file) }
                })
            },
            onDismiss = { toolsEntry = null }
        )
    }

    chmodTarget?.let { target ->
        SimpleInputDialog(
            title = "Ubah Izin (chmod)",
            label = "Mode oktal (contoh: 644 atau 755)",
            initialValue = if (target.isDirectory) "755" else "644",
            confirmLabel = "Terapkan",
            onDismiss = { chmodTarget = null },
            onConfirm = { mode ->
                chmodTarget = null
                viewModel.chmodEntry(target, mode)
            }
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
        val anyInsideZip = targets.any { it.isInsideArchive }
        val willUseTrash = state.recycleBinEnabled && !anyInsideZip && targets.all { it.accessMode == StorageAccessMode.STANDARD }
        AlertDialog(
            onDismissRequest = { deleteConfirmList = null },
            containerColor = studio.dialogSurface,
            title = { Text(if (willUseTrash) "Pindahkan ${targets.size} item ke Sampah?" else "Hapus permanen ${targets.size} item?") },
            text = {
                Text(
                    if (willUseTrash) "Item dapat dipulihkan dari Lainnya → Recycle Bin."
                    else "Item yang dihapus tidak dapat dikembalikan."
                )
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmList = null }) { Text("Batal") }
            },
            confirmButton = {
                if (willUseTrash) {
                    TextButton(onClick = {
                        viewModel.deleteEntries(targets, forcePermanent = true)
                        deleteConfirmList = null
                    }) { Text("Permanen", color = cs.error) }
                }
                TextButton(onClick = {
                    viewModel.deleteEntries(targets, forcePermanent = false)
                    deleteConfirmList = null
                }) { Text(if (willUseTrash) "Ke Sampah" else "Hapus", color = if (willUseTrash) cs.primary else cs.error) }
            }
        )
    }
    compressList?.let { targets ->
        val defaultBase = if (targets.size == 1) targets.first().name.substringBeforeLast('.') else "archive"
        ArchiveCreateDialog(
            defaultBaseName = defaultBase.ifBlank { "archive" },
            sourceCount = targets.size,
            onConfirm = { fileName, options ->
                viewModel.createArchiveAdvanced(targets, fileName, options)
            },
            onDismiss = { compressList = null }
        )
    }
    mergeDexList?.let { targets ->
        SimpleInputDialog(
            title = "Merge DEX (${targets.size} file)",
            label = "Nama output .dex",
            initialValue = "classes_merged.dex",
            confirmLabel = "Gabung",
            onConfirm = { name -> viewModel.mergeDexEntries(targets, name) },
            onDismiss = { mergeDexList = null }
        )
    }
    batchRenameFiles?.let { files ->
        BatchRenameDialog(
            files = files,
            onApply = viewModel::applyBatchRename,
            onDismiss = { batchRenameFiles = null }
        )
    }
    state.archivePasswordNeededFor?.let { entry ->
        ArchivePasswordDialog(
            archiveName = entry.name,
            purposeLabel = "Buka",
            onConfirm = { pwd -> viewModel.cacheAndOpenArchiveWithPassword(entry, pwd) },
            onDismiss = viewModel::dismissArchivePasswordPrompt
        )
    }
    passwordExtractTarget?.let { (entry, toOpposite) ->
        ArchivePasswordDialog(
            archiveName = entry.name,
            purposeLabel = "Ekstrak",
            onConfirm = { pwd -> viewModel.extractArchive(entry, toOppositePane = toOpposite, password = pwd) },
            onDismiss = { passwordExtractTarget = null }
        )
    }
    imageViewerFile?.let { f -> ImageViewerDialog(file = f, onDismiss = { imageViewerFile = null }) }
    fontViewerFile?.let { f -> FontViewerDialog(file = f, onDismiss = { fontViewerFile = null }) }
    pdfViewerFile?.let { f -> PdfViewerDialog(file = f, onDismiss = { pdfViewerFile = null }) }
    sqliteViewerFile?.let { f -> SqliteViewerDialog(file = f, onDismiss = { sqliteViewerFile = null }) }
    shellScriptFile?.let { f ->
        ShellScriptDialog(
            file = f,
            onShowMessage = onShowMessage,
            onDismiss = { shellScriptFile = null }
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
    openWithTarget?.let { (entry, file) ->
        val ext = OpenWithEngine.extensionKey(entry.name)
        OpenWithDialog(
            file = file,
            currentDefaultAssociation = state.openWithAssociations[ext],
            onDismiss = { openWithTarget = null },
            onOpenInternal = { handler, remember ->
                if (remember && ext.isNotEmpty()) {
                    viewModel.setOpenWithAssociation(ext, OpenWithEngine.encodeInternalAssociation(handler))
                }
                openWithTarget = null
                dispatchInternalHandler(entry, file, handler)
            },
            onOpenExternal = { forceType, remember ->
                if (remember && ext.isNotEmpty()) {
                    viewModel.setOpenWithAssociation(ext, OpenWithEngine.encodeExternalAssociation(forceType))
                }
                openWithTarget = null
                OpenWithEngine.openExternal(context, file, forceType)
                    .onFailure { onShowMessage("Tidak ada aplikasi eksternal cocok: ${it.message}") }
            },
            onShare = {
                openWithTarget = null
                OpenWithEngine.shareFile(context, file)
                    .onFailure { onShowMessage("Gagal membagikan: ${it.message}") }
            },
            onClearDefault = {
                if (ext.isNotEmpty()) viewModel.clearOpenWithAssociation(ext)
            }
        )
    }
    audioVideoFile?.let { f ->
        AudioVideoPreviewDialog(file = f, onDismiss = { audioVideoFile = null })
    }
    exifTargetFile?.let { f ->
        ExifMetadataDialog(
            file = f,
            onDismiss = { exifTargetFile = null },
            onMessage = onShowMessage
        )
    }
    if (showPatternSelectDialog) {
        PatternSelectDialog(
            onDismiss = { showPatternSelectDialog = false },
            onSelect = { pattern ->
                showPatternSelectDialog = false
                viewModel.selectByPattern(state.activeSide, pattern)
            }
        )
    }
    timestampTarget?.let { target ->
        SetTimestampDialog(
            currentMillis = target.lastModifiedMillis,
            onDismiss = { timestampTarget = null },
            onApply = { millis ->
                timestampTarget = null
                viewModel.setEntryTimestamp(target, millis)
            }
        )
    }
    symlinkTarget?.let { target ->
        SimpleInputDialog(
            title = "Buat Symlink (Root)",
            label = "Nama tautan baru menuju ${target.name}",
            initialValue = "${target.name}_link",
            confirmLabel = "Buat",
            onDismiss = { symlinkTarget = null },
            onConfirm = { linkName ->
                symlinkTarget = null
                viewModel.createRootSymlink(target.absolutePath, linkName)
            }
        )
    }
    if (showRemountDialog) {
        SimpleInputDialog(
            title = "Remount Partisi R/W (Root)",
            label = "Mount point (mis. /system atau /vendor)",
            initialValue = "/system",
            confirmLabel = "Remount",
            onDismiss = { showRemountDialog = false },
            onConfirm = { mp ->
                showRemountDialog = false
                viewModel.remountPartitionRw(mp.trim())
            }
        )
    }
    if (showTransferQueue) {
        TransferQueueDialog(onDismiss = { showTransferQueue = false })
    }
    if (showCommandPalette) {
        CommandPaletteDialog(
            actions = listOf(
                CommandAction("hidden", if (state.showHiddenFiles) "Sembunyikan Dotfile" else "Tampilkan File Tersembunyi", "Tampilan", "Ubah visibilitas file berawalan titik") { viewModel.toggleShowHiddenFiles() },
                CommandAction("grid", if (state.viewMode == "GRID") "Beralih ke Daftar" else "Beralih ke Grid", "Tampilan", "Ubah mode tata letak panel") { viewModel.toggleViewMode() },
                CommandAction("pattern", "Pilih Berdasarkan Pola", "Seleksi", "Wildcard *.apk, *.zip, dll.") { showPatternSelectDialog = true },
                CommandAction("invert", "Balikkan Pilihan", "Seleksi", "Invert file terpilih di panel aktif") { viewModel.invertSelection(state.activeSide) },
                CommandAction("nomedia", "Toggle .nomedia", "Folder", "Sembunyikan/tampilkan folder di galeri") { viewModel.toggleNoMedia() },
                CommandAction("queue", "Antrian Transfer & Log", "Transfer", "Pantau/batalkan transfer & lihat riwayat") { showTransferQueue = true },
                CommandAction("connections", "Koneksi Jaringan", "Jaringan", "FTP/FTPS/SFTP/SMB/WebDAV") { onOpenUtility(MoreSubScreen.CONNECTIONS) },
                CommandAction("lan", "Pemindai Jaringan LAN", "Jaringan", "Cari host SMB/FTP/SFTP di Wi-Fi") { onOpenUtility(MoreSubScreen.LAN_SCANNER) },
                CommandAction("http", "Server Wi-Fi HTTP", "Server", "Transfer lewat browser + PIN") { onOpenUtility(MoreSubScreen.HTTP_SERVER) },
                CommandAction("ftp", "Server FTP LAN", "Server", "Mode pasif (PASV) FileZilla") { onOpenUtility(MoreSubScreen.FTP_SERVER) },
                CommandAction("ssh", "Terminal SSH", "Jaringan", "Eksekusi perintah jarak jauh") { onOpenUtility(MoreSubScreen.SSH_TERMINAL) },
                CommandAction("cleaner", "Dasbor & Pembersih Disk", "Kebersihan", "Kategori, folder kosong & sampah") { onOpenUtility(MoreSubScreen.STORAGE_CLEANER) },
                CommandAction("sync", "Banding & Sinkronisasi Folder", "Utilitas", "Bandingkan 2 folder secara rekursif") { onOpenUtility(MoreSubScreen.FOLDER_SYNC) },
                CommandAction("vault", "Brankas Terenkripsi", "Keamanan", "AES-256-GCM Keystore / PIN") { onOpenUtility(MoreSubScreen.VAULT) },
                CommandAction("backup", "Bookmark & Backup JSON", "Pengaturan", "Ekspor/impor tanpa password") { onOpenUtility(MoreSubScreen.BOOKMARK_BACKUP) },
                CommandAction("apps", "App Manager", "APK", "Backup APK/APKS aplikasi terinstal") { onOpenUtility(MoreSubScreen.APP_MANAGER) },
                CommandAction("search", "Pencarian Rekursif", "Utilitas", "Cari nama, ekstensi & isi teks") { onOpenUtility(MoreSubScreen.RECURSIVE_SEARCH) },
                CommandAction("dupes", "Cari File Duplikat", "Kebersihan", "Deteksi ukuran + SHA-256") { onOpenUtility(MoreSubScreen.DUPLICATES) }
            ),
            onDismiss = { showCommandPalette = false }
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
    isGridMode: Boolean = false,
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
        if (isGridMode) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 96.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (pane.canGoUp) {
                    item(key = "${side}_parent_grid") {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = cs.surfaceContainerLow,
                            modifier = Modifier
                                .heightIn(min = 84.dp)
                                .clickable(onClick = onGoUp)
                        ) {
                            Column(
                                modifier = Modifier.padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                FlatFileIcon(ManagedFileKind.PARENT)
                                Spacer(Modifier.height(4.dp))
                                Text("..", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                gridItems(pane.entries, key = { it.key }) { entry ->
                    val checked = entry.key in pane.selectedKeys
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (checked) cs.primaryContainer.copy(alpha = 0.45f) else cs.surfaceContainerLow,
                        modifier = Modifier
                            .heightIn(min = 88.dp)
                            .combinedClickable(
                                onClick = {
                                    if (multiSelectMode) onToggleCheck(side, entry) else onTap(side, entry)
                                },
                                onLongClick = { onLongPress(side, entry) }
                            )
                    ) {
                        Column(
                            modifier = Modifier.padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            FlatFileIcon(entry.kind)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!entry.isDirectory) {
                                Text(
                                    text = formatCompactBytes(entry.sizeBytes),
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = studio.textMuted,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        } else {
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
