package com.example.ui.screens.editor

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FindInPage
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.editor.ApkEntryItem
import com.example.core.editor.ApkEntryKind
import com.example.ui.components.FormatHelper
import com.example.ui.components.SectionHeader
import com.example.ui.components.StudioBadge
import com.example.ui.components.StudioCard
import com.example.ui.components.StudioHeroBanner
import com.example.ui.components.studioTextFieldColors
import com.example.ui.state.ActiveEditorContent
import com.example.ui.state.EditorViewModel
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStudioColors
import java.io.File

@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    onForwardToSign: (File, String) -> Unit,
    onQuickBuildAndSign: (File, String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val studio = LocalStudioColors.current

    var forceBinaryOnNextPick by remember { mutableStateOf(false) }
    var showAddEntryDialog by remember { mutableStateOf(false) }
    var showGlobalSearchDialog by remember { mutableStateOf(false) }
    var pendingNewEntryPath by remember { mutableStateOf("assets/custom.txt") }
    var pendingNewEntryUri by remember { mutableStateOf<Uri?>(null) }

    val openApkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.openApk(context, uri)
    }
    val compareApkLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.compareWorkspaceWithUri(context, uri)
    }
    val openStandaloneLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.openStandaloneFile(context, uri, forceBinaryMode = forceBinaryOnNextPick)
        forceBinaryOnNextPick = false
    }
    val saveStandaloneLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) viewModel.exportActiveDocumentToUri(context, uri)
    }
    val addEntryPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingNewEntryUri = uri
    }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let {
            onShowMessage(it)
            viewModel.clearFeedback()
        }
    }
    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let {
            onShowMessage(it)
            viewModel.clearFeedback()
        }
    }

    // Active file editor view (works for BOTH APK entries and standalone files!)
    val activeDoc = state.activeDocument
    if (activeDoc != null) {
        BackHandler { viewModel.closeActiveDocument() }

        Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
            Surface(color = cs.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { viewModel.closeActiveDocument() }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.content_desc_back)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = activeDoc.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (activeDoc.isDirty) {
                                StudioBadge(
                                    label = "Diubah",
                                    containerColor = studio.warningContainer,
                                    contentColor = studio.warningOnContainer
                                )
                            }
                        }
                        Text(
                            text = activeDoc.subtitle,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = {
                            if (activeDoc.apkEntryPath != null) {
                                viewModel.commitActiveDocumentToApk()
                            } else {
                                saveStandaloneLauncher.launch(activeDoc.title)
                            }
                        },
                        modifier = Modifier.testTag("editor_save_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Save,
                            contentDescription = stringResource(R.string.content_desc_save),
                            tint = if (activeDoc.isDirty) studio.verified else cs.primary
                        )
                    }
                }
            }

            if (state.isBusy) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(color = cs.primary)
                        Text(state.busyMessage, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    }
                }
            } else {
                when (val content = activeDoc.content) {
                    is ActiveEditorContent.Code -> CodeEditorPanel(
                        initialText = content.text,
                        language = content.language,
                        onTextChanged = viewModel::updateCodeText,
                        errorBanner = content.errorMessage,
                        resetKey = "${activeDoc.title}_${activeDoc.apkEntryPath ?: activeDoc.standaloneUri}",
                        modifier = Modifier.weight(1f)
                    )
                    is ActiveEditorContent.Binary -> SmartBinaryEditorPanel(
                        bytes = content.bytes,
                        fileName = activeDoc.title,
                        inspection = content.inspection,
                        onBytesUpdated = viewModel::updateBinaryBytes,
                        onMessage = onShowMessage,
                        modifier = Modifier.weight(1f)
                    )
                    is ActiveEditorContent.Arsc -> ArscEditorPanel(
                        entries = content.entries,
                        onSaveChanges = viewModel::saveArscEdits,
                        modifier = Modifier.weight(1f)
                    )
                    is ActiveEditorContent.Dex -> DexStudioPanel(
                        classes = content.classes,
                        dexStrings = content.strings,
                        selectedClassDescriptor = content.selectedClassDescriptor,
                        smaliText = content.smaliText,
                        smaliError = content.smaliError,
                        onOpenClass = viewModel::openDexClass,
                        onCloseClass = viewModel::closeDexClass,
                        onSmaliChanged = viewModel::updateSmaliText,
                        onAssembleSmali = viewModel::assembleCurrentSmali,
                        onReplaceDexStrings = viewModel::replaceDexStrings,
                        modifier = Modifier.weight(1f)
                    )
                    ActiveEditorContent.None -> Box(Modifier.fillMaxSize())
                }
            }
        }
        return
    }

    // APK Explorer view when an APK workspace is open
    if (state.apkWorkspaceFile != null) {
        val filteredEntries = remember(state.apkEntries, state.searchQuery, state.selectedKindFilter) {
            val q = state.searchQuery.trim().lowercase()
            state.apkEntries.filter { item ->
                val matchesKind = state.selectedKindFilter == null || item.kind == state.selectedKindFilter
                val matchesQ = q.isEmpty() || item.path.lowercase().contains(q)
                matchesKind && matchesQ
            }
        }

        Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
            Surface(color = cs.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.apkName ?: "APK Workspace",
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${state.apkEntries.size} file • ${state.modifiedPaths.size} diubah • ${state.deletedPaths.size} dihapus",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { showAddEntryDialog = true }) {
                        Icon(Icons.Outlined.Add, contentDescription = "Tambah atau ganti file di APK", tint = cs.primary)
                    }
                    IconButton(onClick = { viewModel.closeApkWorkspace() }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Tutup workspace APK")
                    }
                }
            }

            // MT-Pro Style Developer Tools Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cs.surface)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = false,
                    onClick = { showGlobalSearchDialog = true },
                    label = { Text("Cari Isi") },
                    leadingIcon = { Icon(Icons.Outlined.FindInPage, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("pro_global_search_chip")
                )
                FilterChip(
                    selected = false,
                    onClick = { viewModel.openCloneDialog() },
                    label = { Text("Clone APK") },
                    leadingIcon = { Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("pro_clone_apk_chip")
                )
                FilterChip(
                    selected = false,
                    onClick = { viewModel.openAbiOptimizerDialog() },
                    label = { Text("Optimasi ABI") },
                    leadingIcon = { Icon(Icons.Outlined.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("pro_abi_optimizer_chip")
                )
                FilterChip(
                    selected = false,
                    onClick = {
                        compareApkLauncher.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*"))
                    },
                    label = { Text("Bandingkan") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("pro_diff_apk_chip")
                )
            }

            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::updateSearch,
                placeholder = { Text("Cari AndroidManifest, .dex, .so, .bin…") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                colors = studioTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .testTag("apk_explorer_search")
            )

            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    ApkEntryKind.AXML,
                    ApkEntryKind.ARSC,
                    ApkEntryKind.DEX,
                    ApkEntryKind.SO_NATIVE,
                    ApkEntryKind.CODE,
                    ApkEntryKind.BINARY
                ).forEach { kind ->
                    FilterChip(
                        selected = state.selectedKindFilter == kind,
                        onClick = { viewModel.selectKindFilter(kind) },
                        label = { Text(kind.label) }
                    )
                }
            }

            if (state.isBusy) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator()
                        Text(state.busyMessage, color = cs.onSurfaceVariant)
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(filteredEntries, key = { it.path }) { entry ->
                        val isDeleted = entry.path in state.deletedPaths
                        ApkEntryRow(
                            item = entry,
                            isDeleted = isDeleted,
                            onClick = { if (!isDeleted) viewModel.openApkEntry(entry) },
                            onToggleDelete = { viewModel.toggleDeleteEntry(entry.path) }
                        )
                    }
                }
            }

            Surface(color = cs.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.rebuildApkAndForward(onForwardToSign) },
                        enabled = !state.isBusy,
                        modifier = Modifier.weight(1f).testTag("rebuild_and_sign_button")
                    ) {
                        Icon(Icons.Outlined.RocketLaunch, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Custom Sign", maxLines = 1)
                    }
                    Button(
                        onClick = { viewModel.rebuildApkAndForward(onQuickBuildAndSign) },
                        enabled = !state.isBusy,
                        modifier = Modifier.weight(1.3f).testTag("quick_build_sign_button")
                    ) {
                        Icon(Icons.Outlined.FlashOn, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Quick Build & Sign", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // Pro Tool Dialogs
        if (showGlobalSearchDialog) {
            GlobalApkSearchDialog(
                isSearching = state.isGlobalSearching,
                hits = state.globalSearchHits,
                onSearch = { q -> viewModel.runGlobalSearch(q) },
                onOpenHit = { hit ->
                    showGlobalSearchDialog = false
                    viewModel.clearGlobalSearch()
                    viewModel.openApkEntryByPath(hit.entryPath)
                },
                onDismiss = {
                    showGlobalSearchDialog = false
                    viewModel.clearGlobalSearch()
                }
            )
        }
        state.cloneManifestSummary?.let { summary ->
            ApkCloneDialog(
                summary = summary,
                onApplyClone = { pkg, name, vn, vc -> viewModel.applyApkClone(pkg, name, vn, vc) },
                onDismiss = { viewModel.dismissCloneDialog() }
            )
        }
        state.abiStatsList?.let { stats ->
            AbiOptimizerDialog(
                abis = stats,
                onApplyCleanup = { toRemove, stripMeta -> viewModel.applyAbiCleanup(toRemove, stripMeta) },
                onDismiss = { viewModel.dismissAbiOptimizerDialog() }
            )
        }
        state.diffReport?.let { report ->
            ApkDiffDialog(
                report = report,
                onDismiss = { viewModel.dismissDiffReport() }
            )
        }
    } else {
        // Quick Open Studio Home (APK mode + Standalone Tools!)
        LazyColumn(
            modifier = Modifier.fillMaxSize().background(cs.background),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                StudioHeroBanner(
                    title = "KeyForge Studio",
                    subtitle = "Edit APK, file biner, AXML, ARSC, Smali & tanda tangani V1–V4 di satu tempat.",
                    badge = "STANDALONE + APK MODE"
                )
            }

            item {
                StudioCard(
                    containerColor = cs.primaryContainer.copy(alpha = 0.25f),
                    borderColor = cs.primary.copy(alpha = 0.45f)
                ) {
                    Text("Buka Workspace APK Lengkap", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                    Text(
                        text = "Jelajahi isi APK, edit Manifest/AXML, tabel string ARSC, bytecode DEX/Smali, patch .so/bin, lalu Rebuild & Sign otomatis.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                    Button(
                        onClick = { openApkLauncher.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")) },
                        modifier = Modifier.fillMaxWidth().testTag("open_apk_workspace_button")
                    ) {
                        Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Pilih File APK")
                    }
                }
            }

            item {
                SectionHeader(
                    title = "Buka File Mandiri (Tanpa APK)",
                    subtitle = "Langsung edit file satuan dari penyimpanan perangkat Anda."
                )
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    StandaloneToolCard(
                        title = "Smart Bin / Hex",
                        subtitle = ".bin, .dat, .so ELF\nStrings & Decode",
                        icon = Icons.Outlined.Memory,
                        modifier = Modifier.weight(1f).testTag("open_standalone_bin"),
                        onClick = {
                            forceBinaryOnNextPick = true
                            openStandaloneLauncher.launch(arrayOf("*/*"))
                        }
                    )
                    StandaloneToolCard(
                        title = "Code & XML",
                        subtitle = "AXML, XML, JSON,\nPy, Lua, C++, Smali",
                        icon = Icons.Outlined.Code,
                        modifier = Modifier.weight(1f).testTag("open_standalone_code"),
                        onClick = {
                            forceBinaryOnNextPick = false
                            openStandaloneLauncher.launch(arrayOf("*/*"))
                        }
                    )
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    StandaloneToolCard(
                        title = "ARSC & DEX",
                        subtitle = "resources.arsc &\nclasses*.dex",
                        icon = Icons.Outlined.TableChart,
                        modifier = Modifier.weight(1f).testTag("open_standalone_dex"),
                        onClick = {
                            forceBinaryOnNextPick = false
                            openStandaloneLauncher.launch(arrayOf("*/*"))
                        }
                    )
                    StandaloneToolCard(
                        title = "Editor Kode Baru",
                        subtitle = "Uji ketik, kursor &\nauto-indent ':'",
                        icon = Icons.Outlined.Description,
                        modifier = Modifier.weight(1f).testTag("open_new_scratchpad"),
                        onClick = {
                            viewModel.openNewCodeScratchpad()
                        }
                    )
                }
            }
        }
    }

    if (showAddEntryDialog) {
        AlertDialog(
            onDismissRequest = {
                showAddEntryDialog = false
                pendingNewEntryUri = null
            },
            title = { Text("Tambah / Ganti File di APK") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = pendingNewEntryPath,
                        onValueChange = { pendingNewEntryPath = it },
                        label = { Text("Jalur dalam APK (mis. lib/arm64-v8a/libfoo.so)") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = { addEntryPicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (pendingNewEntryUri != null) "File dipilih ✓" else "Pilih File Sumber")
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = pendingNewEntryUri != null && pendingNewEntryPath.isNotBlank(),
                    onClick = {
                        pendingNewEntryUri?.let { uri ->
                            viewModel.addOrReplaceEntryFromUri(context, uri, pendingNewEntryPath)
                        }
                        showAddEntryDialog = false
                        pendingNewEntryUri = null
                    }
                ) { Text("Masukkan") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAddEntryDialog = false
                    pendingNewEntryUri = null
                }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun StandaloneToolCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = androidx.compose.foundation.BorderStroke(1.dp, LocalStudioColors.current.border)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ApkEntryRow(
    item: ApkEntryItem,
    isDeleted: Boolean,
    onClick: () -> Unit,
    onToggleDelete: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val studio = LocalStudioColors.current
    val icon = when (item.kind) {
        ApkEntryKind.AXML, ApkEntryKind.CODE -> Icons.Outlined.Code
        ApkEntryKind.ARSC -> Icons.Outlined.TableChart
        ApkEntryKind.DEX -> Icons.Outlined.Description
        ApkEntryKind.SO_NATIVE -> Icons.Outlined.Build
        ApkEntryKind.IMAGE -> Icons.Outlined.Image
        ApkEntryKind.ARCHIVE -> Icons.Outlined.Archive
        ApkEntryKind.BINARY -> Icons.Outlined.Memory
    }
    val badgeBg = when {
        isDeleted -> cs.errorContainer
        item.isModified -> studio.verifiedContainer
        item.kind == ApkEntryKind.SO_NATIVE -> studio.warningContainer
        else -> cs.surfaceContainerHigh
    }
    val badgeFg = when {
        isDeleted -> cs.onErrorContainer
        item.isModified -> studio.verifiedOnContainer
        item.kind == ApkEntryKind.SO_NATIVE -> studio.warningOnContainer
        else -> cs.onSurfaceVariant
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isDeleted) cs.errorContainer.copy(alpha = 0.25f) else cs.surfaceContainer,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = if (isDeleted) cs.error else cs.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = item.path.substringAfterLast('/'),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isDeleted) cs.onSurfaceVariant else cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.path} • ${FormatHelper.formatBytes(item.sizeBytes)}",
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            StudioBadge(
                label = if (isDeleted) "Hapus" else if (item.isModified) "Diubah" else item.kind.label,
                containerColor = badgeBg,
                contentColor = badgeFg
            )
            IconButton(onClick = onToggleDelete) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = if (isDeleted) "Batalkan hapus" else "Hapus entri",
                    tint = if (isDeleted) cs.primary else cs.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
