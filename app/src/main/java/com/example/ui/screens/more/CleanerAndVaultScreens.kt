package com.example.ui.screens.more

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.crypto.QuickSignPreferences
import com.example.core.tools.CategoryStat
import com.example.core.tools.FileOpResult
import com.example.core.tools.formatCompactBytes
import com.example.core.tools.FolderSyncEngine
import com.example.core.tools.FolderSyncItem
import com.example.core.tools.JunkItem
import com.example.core.tools.StorageCleanerEngine
import com.example.core.tools.SyncDiffStatus
import com.example.core.tools.VaultAndBackupEngine
import com.example.core.tools.VaultItem
import com.example.ui.theme.LocalStudioColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
private fun UtilityTopBar(
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit
) {
    val studio = LocalStudioColors.current
    Column(modifier = Modifier.fillMaxWidth().background(studio.toolbar)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("utility_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
            }
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        HorizontalDivider(color = studio.border)
    }
}

@Composable
fun StorageCleanerScreen(
    rootDirectory: File,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    BackHandler { onBack() }
    val scope = rememberCoroutineScope()
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    var activeTab by remember { mutableIntStateOf(0) }
    var pathText by remember { mutableStateOf(rootDirectory.absolutePath) }
    var busy by remember { mutableStateOf(false) }

    var stats by remember { mutableStateOf<List<CategoryStat>>(emptyList()) }
    var emptyFolders by remember { mutableStateOf<List<File>>(emptyList()) }
    var junkItems by remember { mutableStateOf<List<JunkItem>>(emptyList()) }

    fun scanAll() {
        val root = File(pathText)
        if (!root.isDirectory) {
            onMessage("Folder tidak valid.")
            return
        }
        busy = true
        scope.launch {
            val (cStats, eFolders, jItems) = withContext(Dispatchers.IO) {
                Triple(
                    StorageCleanerEngine.scanCategoryDashboard(root),
                    StorageCleanerEngine.findEmptyFolders(root),
                    StorageCleanerEngine.findJunkFiles(root)
                )
            }
            stats = cStats
            emptyFolders = eFolders
            junkItems = jItems
            busy = false
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        UtilityTopBar(
            title = "Dasbor & Pembersih Penyimpanan",
            subtitle = pathText,
            onBack = onBack
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = pathText,
                onValueChange = { pathText = it },
                label = { Text("Folder Pindai") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                enabled = !busy,
                onClick = { scanAll() },
                modifier = Modifier.heightIn(min = 48.dp).testTag("cleaner_scan_button")
            ) {
                if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Icons.Filled.Refresh, contentDescription = "Pindai")
            }
        }

        TabRow(selectedTabIndex = activeTab) {
            Tab(selected = activeTab == 0, onClick = { activeTab = 0 }, text = { Text("Kategori") })
            Tab(selected = activeTab == 1, onClick = { activeTab = 1 }, text = { Text("Kosong (${emptyFolders.size})") })
            Tab(selected = activeTab == 2, onClick = { activeTab = 2 }, text = { Text("Sampah (${junkItems.size})") })
        }

        when (activeTab) {
            0 -> {
                val totalBytes = stats.sumOf { it.totalBytes }.coerceAtLeast(1L)
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (stats.isEmpty()) {
                        item {
                            Text(
                                "Tekan tombol pindai untuk menganalisis penggunaan per kategori (Gambar, Video, Audio, Dokumen, APK, Arsip, Kode).",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    } else {
                        items(stats) { stat ->
                            val frac = (stat.totalBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                            Surface(
                                modifier = Modifier.fillMaxWidth().border(1.dp, studio.border, RoundedCornerShape(8.dp)),
                                color = cs.surfaceContainerLow,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            stat.category.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            "${stat.fileCount} file • ${formatCompactBytes(stat.totalBytes)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.onSurfaceVariant
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (emptyFolders.isNotEmpty()) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val deleted = withContext(Dispatchers.IO) {
                                        var count = 0
                                        for (f in emptyFolders) {
                                            if (f.exists() && f.isDirectory && f.delete()) count++
                                        }
                                        count
                                    }
                                    emptyFolders = emptyList()
                                    onMessage("$deleted folder kosong dihapus.")
                                }
                            },
                            modifier = Modifier.fillMaxWidth().padding(12.dp).heightIn(min = 48.dp)
                                .testTag("delete_empty_folders_button")
                        ) {
                            Icon(Icons.Filled.FolderOff, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Hapus Semua (${emptyFolders.size}) Folder Kosong")
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(emptyFolders, key = { it.absolutePath }) { folder ->
                            Surface(
                                modifier = Modifier.fillMaxWidth().border(1.dp, studio.border, RoundedCornerShape(6.dp)),
                                color = cs.surfaceContainerLow,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        folder.absolutePath,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                val totalJunk = junkItems.sumOf { it.sizeBytes }
                Column(modifier = Modifier.fillMaxSize()) {
                    if (junkItems.isNotEmpty()) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val deleted = withContext(Dispatchers.IO) {
                                        var count = 0
                                        for (item in junkItems) {
                                            if (item.file.exists() && item.file.delete()) count++
                                        }
                                        count
                                    }
                                    junkItems = emptyList()
                                    onMessage("$deleted file sementara/sampah dihapus.")
                                }
                            },
                            modifier = Modifier.fillMaxWidth().padding(12.dp).heightIn(min = 48.dp)
                                .testTag("delete_junk_files_button")
                        ) {
                            Icon(Icons.Filled.CleaningServices, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Bersihkan (${junkItems.size} file • ${formatCompactBytes(totalJunk)})")
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(junkItems, key = { it.file.absolutePath }) { item ->
                            Surface(
                                modifier = Modifier.fillMaxWidth().border(1.dp, studio.border, RoundedCornerShape(6.dp)),
                                color = cs.surfaceContainerLow,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth()) {
                                        Text(
                                            item.file.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            formatCompactBytes(item.sizeBytes),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        "${item.reason} • ${item.file.parent.orEmpty()}",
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
    }
}

@Composable
fun FolderSyncScreen(
    initialLeft: File,
    initialRight: File,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    BackHandler { onBack() }
    val scope = rememberCoroutineScope()
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    var leftPath by remember { mutableStateOf(initialLeft.absolutePath) }
    var rightPath by remember { mutableStateOf(initialRight.absolutePath) }
    var includeSame by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val items = remember { mutableStateListOf<FolderSyncItem>() }

    fun runCompare() {
        val leftDir = File(leftPath)
        val rightDir = File(rightPath)
        if (!leftDir.isDirectory || !rightDir.isDirectory) {
            onMessage("Pastikan kedua jalur adalah folder lokal yang valid.")
            return
        }
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                FolderSyncEngine.compareDirectories(leftDir, rightDir, includeSame = includeSame)
            }
            items.clear()
            items.addAll(result)
            busy = false
            onMessage("Ditemukan ${result.size} entri perbandingan.")
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        UtilityTopBar(
            title = "Banding & Sinkronisasi Folder",
            subtitle = "Bandingkan rekursif berdasarkan path relatif & ukuran",
            onBack = onBack
        )

        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = leftPath,
                onValueChange = { leftPath = it },
                label = { Text("Folder Kiri") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = rightPath,
                onValueChange = { rightPath = it },
                label = { Text("Folder Kanan") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Checkbox(checked = includeSame, onCheckedChange = { includeSame = it })
                Text("Tampilkan identik", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                Button(
                    enabled = !busy,
                    onClick = { runCompare() },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("folder_sync_compare_button")
                ) {
                    Icon(Icons.Filled.CompareArrows, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Bandingkan")
                }
            }
        }

        HorizontalDivider(color = studio.border)

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(items, key = { it.relativePath }) { item ->
                Surface(
                    modifier = Modifier.fillMaxWidth().border(1.dp, studio.border, RoundedCornerShape(8.dp)),
                    color = cs.surfaceContainerLow,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            item.relativePath,
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${item.status.label} • Kiri: ${formatCompactBytes(item.leftSize)} / Kanan: ${formatCompactBytes(item.rightSize)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            if (item.status == SyncDiffStatus.ONLY_LEFT || item.status == SyncDiffStatus.SIZE_DIFF) {
                                IconButton(onClick = {
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            FolderSyncEngine.copyDiffToRight(item, File(rightPath))
                                        }
                                        onMessage(if (res is FileOpResult.Success) res.message else (res as FileOpResult.Error).message)
                                        runCompare()
                                    }
                                }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Salin ke Kanan")
                                }
                            }
                            if (item.status == SyncDiffStatus.ONLY_RIGHT || item.status == SyncDiffStatus.SIZE_DIFF) {
                                IconButton(onClick = {
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            FolderSyncEngine.copyDiffToLeft(item, File(leftPath))
                                        }
                                        onMessage(if (res is FileOpResult.Success) res.message else (res as FileOpResult.Error).message)
                                        runCompare()
                                    }
                                }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Salin ke Kiri")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EncryptedVaultScreen(
    defaultDirectory: File,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    var items by remember { mutableStateOf(VaultAndBackupEngine.listItems(context)) }
    var fileToLockPath by remember { mutableStateOf("") }
    var lockPin by remember { mutableStateOf("") }
    var deleteOriginal by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var unlockTarget by remember { mutableStateOf<VaultItem?>(null) }
    var unlockPin by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        UtilityTopBar(
            title = "Brankas Terenkripsi (AES-256-GCM)",
            subtitle = "Didukung Android Keystore atau PIN PBKDF2-SHA256",
            onBack = onBack
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    fileToLockPath = ""
                    lockPin = ""
                    deleteOriginal = false
                    showAddDialog = true
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("vault_add_button")
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Enkripsi File ke Brankas")
            }
        }

        if (items.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Brankas kosong. Anda dapat mengenkripsi file penting dari sini atau dari menu tahan file di Tab File.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(items, key = { it.id }) { item ->
                    Surface(
                        modifier = Modifier.fillMaxWidth().border(1.dp, studio.border, RoundedCornerShape(8.dp)),
                        color = cs.surfaceContainerLow,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, tint = cs.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    item.originalName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${formatCompactBytes(item.originalSize)} • ${if (item.usesPin) "Dilindungi PIN" else "Android Keystore"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = {
                                if (item.usesPin) {
                                    unlockPin = ""
                                    unlockTarget = item
                                } else {
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            VaultAndBackupEngine.decryptFromVault(context, item, defaultDirectory)
                                        }
                                        res.onSuccess { out ->
                                            onMessage("Diekstrak ke: ${out.absolutePath}")
                                        }.onFailure { err ->
                                            onMessage("Gagal dekripsi: ${err.message}")
                                        }
                                    }
                                }
                            }) {
                                Icon(Icons.Filled.LockOpen, contentDescription = "Dekripsi & Keluarkan")
                            }
                            IconButton(onClick = {
                                VaultAndBackupEngine.deleteVaultItem(context, item)
                                items = VaultAndBackupEngine.listItems(context)
                                onMessage("${item.originalName} dihapus dari brankas.")
                            }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Hapus dari brankas")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Masukkan File ke Brankas") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = fileToLockPath,
                        onValueChange = { fileToLockPath = it },
                        label = { Text("Jalur Lengkap File") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = lockPin,
                        onValueChange = { lockPin = it },
                        label = { Text("PIN Opsional (kosong = Keystore)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = deleteOriginal, onCheckedChange = { deleteOriginal = it })
                        Text("Hapus file asli setelah dienkripsi", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = fileToLockPath.isNotBlank(),
                    onClick = {
                        val src = File(fileToLockPath.trim())
                        showAddDialog = false
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                VaultAndBackupEngine.encryptIntoVault(
                                    context = context,
                                    sourceFile = src,
                                    optionalPin = lockPin.ifBlank { null },
                                    deleteOriginal = deleteOriginal
                                )
                            }
                            res.onSuccess {
                                items = VaultAndBackupEngine.listItems(context)
                                onMessage("${it.originalName} dienkripsi ke brankas.")
                            }.onFailure {
                                onMessage("Gagal enkripsi: ${it.message}")
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Enkripsi")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Batal")
                }
            }
        )
    }

    unlockTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { unlockTarget = null },
            title = { Text("Masukkan PIN Brankas") },
            text = {
                OutlinedTextField(
                    value = unlockPin,
                    onValueChange = { unlockPin = it },
                    label = { Text("PIN untuk ${target.originalName}") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = unlockPin.isNotBlank(),
                    onClick = {
                        unlockTarget = null
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                VaultAndBackupEngine.decryptFromVault(context, target, defaultDirectory, unlockPin)
                            }
                            res.onSuccess { out ->
                                onMessage("Diekstrak ke: ${out.absolutePath}")
                            }.onFailure { err ->
                                onMessage("PIN salah atau gagal dekripsi: ${err.message}")
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Buka")
                }
            },
            dismissButton = {
                TextButton(onClick = { unlockTarget = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Batal")
                }
            }
        )
    }
}

@Composable
fun BookmarkBackupScreen(
    prefs: QuickSignPreferences,
    defaultBackupDir: File,
    onBookmarksChanged: () -> Unit,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    BackHandler { onBack() }
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    var bookmarks by remember { mutableStateOf(prefs.loadBookmarks()) }
    var newLabel by remember { mutableStateOf("") }
    var newPath by remember { mutableStateOf("") }
    var backupPath by remember {
        mutableStateOf(File(defaultBackupDir, "ae_manager_settings.json").absolutePath)
    }

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        UtilityTopBar(
            title = "Bookmark & Backup Pengaturan",
            subtitle = "Ekspor/impor JSON tanpa password demi keamanan",
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Backup / Restore JSON", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = backupPath,
                onValueChange = { backupPath = it },
                label = { Text("Jalur File Backup JSON") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        runCatching {
                            val payload = VaultAndBackupEngine.SettingsBackupPayload(
                                showHiddenFiles = prefs.loadShowHiddenFiles(),
                                viewMode = prefs.loadViewMode(),
                                bookmarks = prefs.loadBookmarks(),
                                openWithAssociations = prefs.loadOpenWithAssociations(),
                                recentFolders = prefs.loadRecentFolders()
                            )
                            val f = File(backupPath.trim())
                            f.parentFile?.mkdirs()
                            f.writeText(VaultAndBackupEngine.encodeBackupJson(payload), Charsets.UTF_8)
                            f.absolutePath
                        }.onSuccess {
                            onMessage("Backup disimpan: $it")
                        }.onFailure {
                            onMessage("Gagal ekspor backup: ${it.message}")
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("export_backup_button")
                ) {
                    Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ekspor")
                }
                OutlinedButton(
                    onClick = {
                        runCatching {
                            val f = File(backupPath.trim())
                            val json = f.readText(Charsets.UTF_8)
                            val payload = VaultAndBackupEngine.decodeBackupJson(json).getOrThrow()
                            prefs.saveShowHiddenFiles(payload.showHiddenFiles)
                            prefs.saveViewMode(payload.viewMode)
                            prefs.saveBookmarks(payload.bookmarks)
                            prefs.saveOpenWithAssociations(payload.openWithAssociations)
                            prefs.saveRecentFolders(payload.recentFolders)
                            bookmarks = prefs.loadBookmarks()
                            onBookmarksChanged()
                        }.onSuccess {
                            onMessage("Pengaturan & bookmark berhasil dipulihkan.")
                        }.onFailure {
                            onMessage("Gagal impor backup: ${it.message}")
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("import_backup_button")
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Impor")
                }
            }

            HorizontalDivider(color = studio.border)
            Text("Asosiasi Open With Tersimpan (${prefs.loadOpenWithAssociations().size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            val assocs = prefs.loadOpenWithAssociations()
            if (assocs.isEmpty()) {
                Text(
                    "Belum ada asosiasi default per ekstensi. Atur dari dialog \"Buka dengan…\" pada file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            } else {
                assocs.forEach { (ext, target) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().border(1.dp, studio.border, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(".$ext → $target", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            prefs.removeOpenWithAssociation(ext)
                            onBookmarksChanged()
                            onMessage("Asosiasi .$ext direset.")
                        }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Reset asosiasi .$ext")
                        }
                    }
                }
            }

            HorizontalDivider(color = studio.border)
            Text("Kelola Bookmark Folder", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = newLabel,
                onValueChange = { newLabel = it },
                label = { Text("Label Bookmark") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = newPath,
                onValueChange = { newPath = it },
                label = { Text("Jalur Folder") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                enabled = newPath.isNotBlank(),
                onClick = {
                    val label = newLabel.ifBlank { File(newPath.trim()).name.ifBlank { newPath.trim() } }
                    val updated = bookmarks + (label to newPath.trim())
                    prefs.saveBookmarks(updated)
                    bookmarks = updated
                    newLabel = ""
                    newPath = ""
                    onBookmarksChanged()
                    onMessage("Bookmark ditambahkan.")
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Tambah Bookmark")
            }

            bookmarks.forEachIndexed { idx, (label, path) ->
                Surface(
                    modifier = Modifier.fillMaxWidth().border(1.dp, studio.border, RoundedCornerShape(6.dp)),
                    color = cs.surfaceContainerLow,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Bookmark, contentDescription = null, tint = cs.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(path, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = {
                            val updated = bookmarks.toMutableList().apply { removeAt(idx) }
                            prefs.saveBookmarks(updated)
                            bookmarks = updated
                            onBookmarksChanged()
                        }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Hapus bookmark")
                        }
                    }
                }
            }
        }
    }
}
