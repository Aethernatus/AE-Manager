package com.example.ui.screens.more

import android.os.Environment
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.tools.AppManagerEngine
import com.example.core.tools.DiskUsageReport
import com.example.core.tools.DuplicateGroup
import com.example.core.tools.DuplicateScanProgress
import com.example.core.tools.FileOpResult
import com.example.core.tools.InstalledAppInfo
import com.example.core.tools.RecycleBinEngine
import com.example.core.tools.RecursiveSearchEngine
import com.example.core.tools.SearchHit
import com.example.core.tools.SearchQuery
import com.example.core.tools.SearchTargetType
import com.example.core.tools.StorageAuditEngine
import com.example.core.tools.TrashItem
import com.example.core.tools.formatCompactBytes
import com.example.core.tools.formatCompactDate
import com.example.ui.components.StudioBadge
import com.example.ui.components.StudioCard
import com.example.ui.components.studioTextFieldColors
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStudioColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

private fun defaultScanRoot(fallback: File): File {
    val ext = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
    return if (ext != null && ext.exists() && ext.canRead()) ext else fallback
}

/**
 * Offline App Manager: lists installed user/system apps via PackageManager and exports
 * single `.apk` or split `.apks` bundles directly to backup folder, Editor, or Signer.
 */
@Composable
fun AppManagerScreen(
    onOpenApkInEditor: (File) -> Unit,
    onSendApkToSign: (File, String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    var includeSystem by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(true) }
    var apps by remember { mutableStateOf<List<InstalledAppInfo>>(emptyList()) }
    var busyPkg by remember { mutableStateOf<String?>(null) }

    val backupDir = remember {
        val downloads = runCatching {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        }.getOrNull()
        val candidate = if (downloads != null && downloads.exists() && downloads.canWrite()) {
            File(downloads, "AE Manager/Backups")
        } else {
            File(context.getExternalFilesDir(null) ?: context.filesDir, "backups")
        }
        candidate
    }

    LaunchedEffect(includeSystem) {
        isLoading = true
        apps = withContext(Dispatchers.IO) {
            AppManagerEngine.listInstalledApps(context, includeSystem = includeSystem)
        }
        isLoading = false
    }

    val filtered = remember(apps, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) apps
        else apps.filter { it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q) }
    }

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        if (isLoading || busyPkg != null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Cari nama atau package…") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp)) },
                colors = studioTextFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("app_mgr_search")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = !includeSystem,
                    onClick = { includeSystem = false },
                    label = { Text("Pengguna") }
                )
                FilterChip(
                    selected = includeSystem,
                    onClick = { includeSystem = true },
                    label = { Text("Termasuk Sistem") }
                )
                Spacer(Modifier.weight(1f))
                Text("${filtered.size} app", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }
            Text(
                text = "Folder backup: ${backupDir.absolutePath}",
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        HorizontalDivider(color = studio.border)

        if (!isLoading && filtered.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Tidak ada aplikasi ditemukan.", color = cs.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    StudioCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Outlined.Android, contentDescription = null, tint = cs.primary, modifier = Modifier.size(26.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = app.packageName,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "v${app.versionName} (${app.versionCode}) • ${formatCompactBytes(app.totalApkSizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                            if (app.isSplitBundle) {
                                StudioBadge(
                                    label = "Split ×${1 + app.splitSourceDirs.size}",
                                    containerColor = cs.surfaceContainerHigh,
                                    contentColor = cs.primary
                                )
                            } else if (app.isSystemApp) {
                                StudioBadge(
                                    label = "Sistem",
                                    containerColor = cs.surfaceContainerHigh,
                                    contentColor = cs.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                enabled = busyPkg == null,
                                onClick = {
                                    scope.launch {
                                        busyPkg = app.packageName
                                        val res = withContext(Dispatchers.IO) {
                                            AppManagerEngine.backupAppToFile(app, backupDir)
                                        }
                                        busyPkg = null
                                        when (res) {
                                            is FileOpResult.Success -> onShowMessage(res.message)
                                            is FileOpResult.Error -> onShowMessage(res.message)
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.Backup, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (app.isSplitBundle) "APKS" else "APK", maxLines = 1)
                            }
                            if (!app.isSplitBundle) {
                                OutlinedButton(
                                    enabled = busyPkg == null,
                                    onClick = {
                                        onOpenApkInEditor(File(app.sourceDir))
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.Edit, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Editor", maxLines = 1)
                                }
                                OutlinedButton(
                                    enabled = busyPkg == null,
                                    onClick = {
                                        onSendApkToSign(File(app.sourceDir), "${app.label}_${app.versionName}.apk")
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.Draw, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Sign", maxLines = 1)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(app.packageName))
                                        onShowMessage("Nama paket disalin")
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Salin Paket", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Offline Disk Usage Analyzer with folder drill-down and Top 25 largest files view.
 */
@Composable
fun DiskUsageScreen(
    onJumpToFolder: (File) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    var currentDir by remember { mutableStateOf(defaultScanRoot(context.filesDir)) }
    var pathInput by remember { mutableStateOf(currentDir.absolutePath) }
    var report by remember { mutableStateOf<DiskUsageReport?>(null) }
    var isScanning by remember { mutableStateOf(false) }
    var showLargestTab by remember { mutableStateOf(false) }
    val cancelFlag = remember { AtomicBoolean(false) }

    fun startScan(dir: File) {
        if (!dir.exists() || !dir.isDirectory) {
            onShowMessage("Folder tidak valid atau tidak bisa dibaca.")
            return
        }
        currentDir = dir
        pathInput = dir.absolutePath
        cancelFlag.set(false)
        isScanning = true
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                StorageAuditEngine.scanDiskUsage(dir, maxLargestFiles = 25, isCancelled = { cancelFlag.get() })
            }
            report = res
            isScanning = false
        }
    }

    DisposableEffect(Unit) { onDispose { cancelFlag.set(true) } }

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        if (isScanning) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = pathInput,
                    onValueChange = { pathInput = it },
                    label = { Text("Folder yang dipindai") },
                    singleLine = true,
                    colors = studioTextFieldColors(),
                    modifier = Modifier.weight(1f)
                )
                if (!isScanning) {
                    Button(onClick = { startScan(File(pathInput.trim())) }, modifier = Modifier.testTag("disk_scan_button")) {
                        Text("Pindai")
                    }
                } else {
                    OutlinedButton(onClick = { cancelFlag.set(true) }) {
                        Icon(Icons.Outlined.Stop, null, modifier = Modifier.size(16.dp))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !showLargestTab, onClick = { showLargestTab = false }, label = { Text("Per Folder/Item") })
                FilterChip(selected = showLargestTab, onClick = { showLargestTab = true }, label = { Text("File Terbesar") })
                Spacer(Modifier.weight(1f))
                currentDir.parentFile?.let { parent ->
                    TextButton(enabled = !isScanning, onClick = { startScan(parent) }) { Text("Naik ↑") }
                }
            }
            report?.let { rep ->
                Text(
                    text = "Total: ${formatCompactBytes(rep.totalBytes)} • ${rep.totalFiles} file • ${rep.totalFolders} folder",
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant
                )
            }
        }
        HorizontalDivider(color = studio.border)

        val rep = report
        if (rep == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Tekan \"Pindai\" untuk menganalisis pemakaian ruang penyimpanan.", color = cs.onSurfaceVariant, modifier = Modifier.padding(24.dp))
            }
        } else {
            val list = if (showLargestTab) rep.largestFiles else rep.children
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(list, key = { it.path }) { item ->
                    Surface(
                        color = cs.surfaceContainerLow,
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, studio.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val f = File(item.path)
                                if (item.isDirectory && !showLargestTab) {
                                    startScan(f)
                                } else {
                                    f.parentFile?.let(onJumpToFolder)
                                }
                            }
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (item.isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                                    contentDescription = null,
                                    tint = if (item.isDirectory) cs.primary else cs.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(item.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(formatCompactBytes(item.sizeBytes), fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelMedium, color = cs.onSurface)
                            }
                            LinearProgressIndicator(
                                progress = { item.fractionOfTotal },
                                modifier = Modifier.fillMaxWidth().height(5.dp)
                            )
                            Text(
                                text = if (showLargestTab) item.path else "${(item.fractionOfTotal * 100f).toInt()}% • ${item.fileCount} file",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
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

/**
 * 2-stage SHA-256 Duplicate File Finder with trash/delete integration.
 */
@Composable
fun DuplicateFinderScreen(
    recycleBinEnabled: Boolean,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    val trashEngine = remember { RecycleBinEngine(File(context.filesDir, "ae_recycle_bin")) }

    var pathInput by remember { mutableStateOf(defaultScanRoot(context.filesDir).absolutePath) }
    var includeHidden by remember { mutableStateOf(false) }
    var isScanning by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<DuplicateScanProgress?>(null) }
    var groups by remember { mutableStateOf<List<DuplicateGroup>>(emptyList()) }
    val selectedPaths = remember { mutableStateMapOf<String, Boolean>() }
    val cancelFlag = remember { AtomicBoolean(false) }

    fun scanNow() {
        val root = File(pathInput.trim())
        if (!root.exists() || !root.isDirectory) {
            onShowMessage("Folder tidak valid.")
            return
        }
        cancelFlag.set(false)
        isScanning = true
        selectedPaths.clear()
        groups = emptyList()
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                StorageAuditEngine.findDuplicates(
                    rootDir = root,
                    minSizeBytes = 1024L,
                    includeHidden = includeHidden,
                    isCancelled = { cancelFlag.get() },
                    onProgress = { p -> scope.launch(Dispatchers.Main) { progress = p } }
                )
            }
            groups = found
            isScanning = false
            progress = null
            onShowMessage(if (found.isEmpty()) "Tidak ada file duplikat ditemukan." else "${found.size} grup duplikat ditemukan.")
        }
    }

    DisposableEffect(Unit) { onDispose { cancelFlag.set(true) } }

    val selectedFiles = selectedPaths.filterValues { it }.keys.map { File(it) }

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        if (isScanning) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = pathInput,
                    onValueChange = { pathInput = it },
                    label = { Text("Folder pindai duplikat") },
                    singleLine = true,
                    colors = studioTextFieldColors(),
                    modifier = Modifier.weight(1f)
                )
                if (!isScanning) {
                    Button(onClick = ::scanNow, modifier = Modifier.testTag("dup_scan_button")) { Text("Pindai") }
                } else {
                    OutlinedButton(onClick = { cancelFlag.set(true) }) {
                        Icon(Icons.Outlined.Stop, null, modifier = Modifier.size(16.dp))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = includeHidden, onClick = { includeHidden = !includeHidden }, label = { Text("File tersembunyi") })
                if (groups.isNotEmpty()) {
                    TextButton(onClick = {
                        selectedPaths.clear()
                        groups.forEach { g ->
                            g.files.drop(1).forEach { selectedPaths[it.absolutePath] = true }
                        }
                    }) { Text("Pilih salinan") }
                }
            }
            progress?.let { p ->
                Text(
                    text = "${p.phase}: ${p.scannedFiles} dipindai • ${p.hashedFiles}/${p.candidateFiles} di-hash",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant
                )
            }
        }
        HorizontalDivider(color = studio.border)

        if (groups.isEmpty() && !isScanning) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Cari file identik (ukuran sama → SHA-256 sama). Minimal ukuran 1 KB.", color = cs.onSurfaceVariant, modifier = Modifier.padding(24.dp))
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(groups, key = { it.sha256 }) { grp ->
                    StudioCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "${grp.files.size} file identik • ${formatCompactBytes(grp.fileSizeBytes)} / file",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            StudioBadge(
                                label = "Hemat ${formatCompactBytes(grp.wastedBytes)}",
                                containerColor = cs.surfaceContainerHigh,
                                contentColor = cs.primary
                            )
                        }
                        Text(
                            text = "SHA-256: ${grp.sha256.take(20)}…",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant
                        )
                        grp.files.forEach { f ->
                            val checked = selectedPaths[f.absolutePath] == true
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { selectedPaths[f.absolutePath] = !checked },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = checked, onCheckedChange = { selectedPaths[f.absolutePath] = it })
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(f.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(f.parent ?: "", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
            if (selectedFiles.isNotEmpty()) {
                Surface(color = studio.toolbar, modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    if (recycleBinEnabled) {
                                        trashEngine.moveToTrash(selectedFiles)
                                    } else {
                                        var del = 0
                                        selectedFiles.forEach { if (it.delete()) del++ }
                                        FileOpResult.Success(del, "$del file duplikat dihapus.")
                                    }
                                }
                                when (res) {
                                    is FileOpResult.Success -> onShowMessage(res.message)
                                    is FileOpResult.Error -> onShowMessage(res.message)
                                }
                                selectedPaths.clear()
                                scanNow()
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(12.dp)
                    ) {
                        Icon(Icons.Outlined.Delete, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (recycleBinEnabled) "Pindahkan ${selectedFiles.size} ke Sampah" else "Hapus ${selectedFiles.size} File")
                    }
                }
            }
        }
    }
}

/**
 * Offline Recycle Bin screen supporting 1-tap restore, individual purge, and empty trash.
 */
@Composable
fun RecycleBinScreen(onShowMessage: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    val engine = remember { RecycleBinEngine(File(context.filesDir, "ae_recycle_bin")) }

    var items by remember { mutableStateOf<List<TrashItem>>(emptyList()) }
    var confirmEmpty by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            items = withContext(Dispatchers.IO) { engine.listTrash() }
        }
    }

    LaunchedEffect(Unit) { reload() }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            containerColor = studio.dialogSurface,
            title = { Text("Kosongkan Sampah?") },
            text = { Text("Semua ${items.size} item di Sampah akan dihapus permanen dan tidak bisa dikembalikan.") },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Batal") } },
            confirmButton = {
                Button(onClick = {
                    confirmEmpty = false
                    scope.launch {
                        val res = withContext(Dispatchers.IO) { engine.emptyTrash() }
                        onShowMessage(when (res) { is FileOpResult.Success -> res.message; is FileOpResult.Error -> res.message })
                        reload()
                    }
                }) { Text("Kosongkan") }
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        Surface(color = studio.toolbar, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val totalSize = items.sumOf { it.sizeBytes }
                Text(
                    text = "${items.size} item • ${formatCompactBytes(totalSize)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(enabled = items.isNotEmpty(), onClick = { confirmEmpty = true }) {
                    Icon(Icons.Outlined.DeleteForever, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Kosongkan")
                }
            }
        }
        HorizontalDivider(color = studio.border)

        if (items.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Sampah kosong.", color = cs.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(items, key = { it.id }) { item ->
                    StudioCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (item.isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.originalName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.originalPath, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${formatCompactBytes(item.sizeBytes)} • ${formatCompactDate(item.deletedAtMillis)}", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) { engine.restoreItem(item.id) }
                                    onShowMessage(when (res) { is FileOpResult.Success -> res.message; is FileOpResult.Error -> res.message })
                                    reload()
                                }
                            }) {
                                Icon(Icons.Outlined.RestoreFromTrash, contentDescription = "Pulihkan", tint = cs.primary)
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) { engine.deletePermanently(item.id) }
                                    onShowMessage(when (res) { is FileOpResult.Success -> res.message; is FileOpResult.Error -> res.message })
                                    reload()
                                }
                            }) {
                                Icon(Icons.Outlined.DeleteForever, contentDescription = "Hapus permanen", tint = cs.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Recursive File & Content Search screen (name, extension, Regex, hidden toggle, and text snippet hits).
 */
@Composable
fun RecursiveSearchScreen(
    onJumpToFolder: (File) -> Unit,
    onOpenInDiff: (File) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    var rootPath by remember { mutableStateOf(defaultScanRoot(context.filesDir).absolutePath) }
    var nameQuery by remember { mutableStateOf("") }
    var contentQuery by remember { mutableStateOf("") }
    var extText by remember { mutableStateOf("") }
    var useRegex by remember { mutableStateOf(false) }
    var includeHidden by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    val hits = remember { mutableStateListOf<SearchHit>() }
    val cancelFlag = remember { AtomicBoolean(false) }

    fun runSearch() {
        val root = File(rootPath.trim())
        if (!root.exists() || !root.isDirectory) {
            onShowMessage("Folder pencarian tidak valid.")
            return
        }
        hits.clear()
        cancelFlag.set(false)
        isSearching = true
        val exts = extText.split(',', ' ', ';').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val query = SearchQuery(
            namePattern = nameQuery,
            useRegex = useRegex,
            extensions = exts,
            contentQuery = contentQuery,
            targetType = if (contentQuery.isNotBlank()) SearchTargetType.FILES_ONLY else SearchTargetType.ALL,
            includeHidden = includeHidden
        )
        scope.launch {
            withContext(Dispatchers.IO) {
                RecursiveSearchEngine.search(
                    rootDir = root,
                    query = query,
                    isCancelled = { cancelFlag.get() },
                    onHit = { hit ->
                        scope.launch(Dispatchers.Main) { hits.add(hit) }
                    }
                )
            }
            isSearching = false
            if (hits.isEmpty()) onShowMessage("Tidak ada hasil yang cocok.")
        }
    }

    DisposableEffect(Unit) { onDispose { cancelFlag.set(true) } }

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        if (isSearching) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = rootPath,
                onValueChange = { rootPath = it },
                label = { Text("Folder awal") },
                singleLine = true,
                colors = studioTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = nameQuery,
                onValueChange = { nameQuery = it },
                label = { Text("Nama file / pola") },
                singleLine = true,
                colors = studioTextFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("search_name_input")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = contentQuery,
                    onValueChange = { contentQuery = it },
                    label = { Text("Cari isi teks (opsional)") },
                    singleLine = true,
                    colors = studioTextFieldColors(),
                    modifier = Modifier.weight(2f)
                )
                OutlinedTextField(
                    value = extText,
                    onValueChange = { extText = it },
                    label = { Text("Eks (xml,txt)") },
                    singleLine = true,
                    colors = studioTextFieldColors(),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = useRegex, onClick = { useRegex = !useRegex }, label = { Text("Regex") })
                FilterChip(selected = includeHidden, onClick = { includeHidden = !includeHidden }, label = { Text("Hidden") })
                Spacer(Modifier.weight(1f))
                if (!isSearching) {
                    Button(onClick = ::runSearch, modifier = Modifier.testTag("search_run_button")) {
                        Icon(Icons.Outlined.Search, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Cari")
                    }
                } else {
                    OutlinedButton(onClick = { cancelFlag.set(true) }) {
                        Icon(Icons.Outlined.Stop, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Stop")
                    }
                }
            }
        }
        HorizontalDivider(color = studio.border)
        Text(
            text = "${hits.size} hasil ditemukan (maks 500)",
            style = MaterialTheme.typography.labelSmall,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(hits, key = { "${it.file.absolutePath}:${it.matchedLineNumber ?: -1}" }) { hit ->
                StudioCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (hit.isDirectory) Icons.Outlined.Folder else Icons.Outlined.Description,
                            contentDescription = null,
                            tint = if (hit.isDirectory) cs.primary else cs.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(hit.file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(hit.file.parent ?: "", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (hit.matchedSnippet != null) {
                                Text(
                                    text = "L${hit.matchedLineNumber}: ${hit.matchedSnippet}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(onClick = {
                            val dir = if (hit.isDirectory) hit.file else hit.file.parentFile
                            dir?.let(onJumpToFolder)
                        }) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = "Buka folder")
                        }
                        if (!hit.isDirectory) {
                            IconButton(onClick = { onOpenInDiff(hit.file) }) {
                                Icon(Icons.Outlined.Description, contentDescription = "Buka di Hash/Diff")
                            }
                        }
                    }
                }
            }
        }
    }
}
