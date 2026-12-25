package com.example.ui.screens.more

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CallMerge
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.SettingsBrightness
import androidx.compose.material.icons.outlined.VerifiedUser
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.tools.DiffLineKind
import com.example.core.tools.FileHashResult
import com.example.core.tools.FileOpResult
import com.example.core.tools.SplitApkEngine
import com.example.core.tools.SplitBundleInfo
import com.example.core.tools.SplitMergeResult
import com.example.core.tools.TextDiffResult
import com.example.core.tools.TextToolsEngine
import com.example.core.tools.formatCompactBytes
import com.example.ui.components.SafFileHelper
import com.example.ui.components.StudioBadge
import com.example.ui.components.StudioCard
import com.example.ui.components.studioTextFieldColors
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.VerifyScreen
import com.example.ui.state.HistoryViewModel
import com.example.ui.state.VerifyViewModel
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStudioColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class MoreSubScreen {
    HUB,
    VERIFY,
    HISTORY,
    SPLIT_APK,
    TEXT_TOOLS
}

@Composable
fun MoreHubScreen(
    verifyVm: VerifyViewModel,
    historyVm: HistoryViewModel,
    themeMode: AppThemeMode,
    onChangeThemeMode: (AppThemeMode) -> Unit,
    pendingSplitBundle: File?,
    onConsumePendingSplit: () -> Unit,
    pendingDiffFile: File?,
    onConsumePendingDiff: () -> Unit,
    openVerifyDirectly: Boolean = false,
    onConsumeOpenVerify: () -> Unit = {},
    onSendMergedApkToSign: (File, String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    var activeSub by rememberSaveable { mutableStateOf(MoreSubScreen.HUB) }

    LaunchedEffect(pendingSplitBundle) {
        if (pendingSplitBundle != null) {
            activeSub = MoreSubScreen.SPLIT_APK
        }
    }
    LaunchedEffect(pendingDiffFile) {
        if (pendingDiffFile != null) {
            activeSub = MoreSubScreen.TEXT_TOOLS
        }
    }
    LaunchedEffect(openVerifyDirectly) {
        if (openVerifyDirectly) {
            activeSub = MoreSubScreen.VERIFY
            onConsumeOpenVerify()
        }
    }

    if (activeSub != MoreSubScreen.HUB) {
        BackHandler { activeSub = MoreSubScreen.HUB }
    }

    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        if (activeSub != MoreSubScreen.HUB) {
            Surface(color = studio.toolbar, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { activeSub = MoreSubScreen.HUB }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali")
                    }
                    Text(
                        text = when (activeSub) {
                            MoreSubScreen.VERIFY -> "Verifikasi Signature APK"
                            MoreSubScreen.HISTORY -> "Riwayat Build & Operasi"
                            MoreSubScreen.SPLIT_APK -> "Split APK / APKS / XAPK Tools"
                            MoreSubScreen.TEXT_TOOLS -> "Text Diff, Hash & Formatter"
                            MoreSubScreen.HUB -> "Lainnya"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            HorizontalDivider(color = studio.border)
        }

        when (activeSub) {
            MoreSubScreen.HUB -> MoreMenuList(
                themeMode = themeMode,
                onChangeThemeMode = onChangeThemeMode,
                onOpen = { activeSub = it }
            )
            MoreSubScreen.VERIFY -> VerifyScreen(
                viewModel = verifyVm,
                onShowMessage = onShowMessage
            )
            MoreSubScreen.HISTORY -> HistoryScreen(
                viewModel = historyVm
            )
            MoreSubScreen.SPLIT_APK -> SplitApkToolScreen(
                initialBundle = pendingSplitBundle,
                onConsumeInitial = onConsumePendingSplit,
                onSendToSign = onSendMergedApkToSign,
                onShowMessage = onShowMessage
            )
            MoreSubScreen.TEXT_TOOLS -> TextUtilityScreen(
                initialFile = pendingDiffFile,
                onConsumeInitial = onConsumePendingDiff,
                onShowMessage = onShowMessage
            )
        }
    }
}

@Composable
private fun MoreMenuList(
    themeMode: AppThemeMode,
    onChangeThemeMode: (AppThemeMode) -> Unit,
    onOpen: (MoreSubScreen) -> Unit
) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Surface(color = studio.toolbar, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text("Lainnya & Utilitas", style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
                Text("Alat tambahan tanpa root & pengaturan tampilan netral", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
        HorizontalDivider(color = studio.border)

        MoreRow(
            icon = Icons.Outlined.CallMerge,
            title = "Split APK / APKS / XAPK Tools",
            subtitle = "Inspeksi bundle & gabung split jadi 1 APK siap-sign",
            testTag = "more_split_apk",
            onClick = { onOpen(MoreSubScreen.SPLIT_APK) }
        )
        HorizontalDivider(color = studio.border)
        MoreRow(
            icon = Icons.AutoMirrored.Outlined.CompareArrows,
            title = "Text Diff, Hash & Formatter",
            subtitle = "Bandingkan teks (LCS), MD5/SHA-1/SHA-256/CRC32, JSON/XML",
            testTag = "more_text_tools",
            onClick = { onOpen(MoreSubScreen.TEXT_TOOLS) }
        )
        HorizontalDivider(color = studio.border)
        MoreRow(
            icon = Icons.Outlined.VerifiedUser,
            title = "Verifikasi Signature APK",
            subtitle = "Cek skema V1, V2, V3, V4 (.idsig) & sertifikat apksig",
            testTag = "more_verify",
            onClick = { onOpen(MoreSubScreen.VERIFY) }
        )
        HorizontalDivider(color = studio.border)
        MoreRow(
            icon = Icons.Outlined.History,
            title = "Riwayat Build & Operasi",
            subtitle = "Daftar hasil signing, build, dan modifikasi",
            testTag = "more_history",
            onClick = { onOpen(MoreSubScreen.HISTORY) }
        )
        HorizontalDivider(color = studio.border)

        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "TEMA TAMPILAN (SIMPEL NON-NEON)",
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppThemeMode.entries.forEach { mode ->
                    val icon = when (mode) {
                        AppThemeMode.SYSTEM -> Icons.Outlined.SettingsBrightness
                        AppThemeMode.DARK -> Icons.Outlined.DarkMode
                        AppThemeMode.LIGHT -> Icons.Outlined.LightMode
                    }
                    FilterChip(
                        selected = themeMode == mode,
                        onClick = { onChangeThemeMode(mode) },
                        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = {
                            Text(
                                text = when (mode) {
                                    AppThemeMode.SYSTEM -> "Sistem"
                                    AppThemeMode.DARK -> "Gelap"
                                    AppThemeMode.LIGHT -> "Terang"
                                },
                                maxLines = 1
                            )
                        },
                        modifier = Modifier.weight(1f).testTag("theme_chip_${mode.name.lowercase()}")
                    )
                }
            }
        }
    }
}

@Composable
private fun MoreRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = cs.onSurfaceVariant)
    }
}

@Composable
fun SplitApkToolScreen(
    initialBundle: File?,
    onConsumeInitial: () -> Unit,
    onSendToSign: (File, String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    var isBusy by remember { mutableStateOf(false) }
    var bundleInfo by remember { mutableStateOf<SplitBundleInfo?>(null) }
    val checkedMap = remember { mutableStateMapOf<String, Boolean>() }
    var mergeResult by remember { mutableStateOf<SplitMergeResult?>(null) }

    fun loadBundleFile(file: File) {
        scope.launch {
            isBusy = true
            mergeResult = null
            val info = withContext(Dispatchers.IO) { runCatching { SplitApkEngine.inspectBundle(file) } }
            isBusy = false
            info.onSuccess { b ->
                bundleInfo = b
                checkedMap.clear()
                b.parts.forEach { checkedMap[it.entryName] = true }
            }.onFailure { err ->
                onShowMessage("Gagal membaca bundle: ${err.message}")
            }
        }
    }

    LaunchedEffect(initialBundle) {
        if (initialBundle != null && initialBundle.exists()) {
            loadBundleFile(initialBundle)
            onConsumeInitial()
        }
    }

    val pickBundleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                isBusy = true
                val temp = withContext(Dispatchers.IO) {
                    val name = SafFileHelper.getDisplayName(context, uri)
                    val dest = File(context.cacheDir, "splits_in/${System.currentTimeMillis()}_$name").apply {
                        parentFile?.mkdirs()
                    }
                    SafFileHelper.copyUriToFile(context, uri, dest)
                    dest
                }
                isBusy = false
                loadBundleFile(temp)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        if (isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { pickBundleLauncher.launch(arrayOf("*/*")) },
                modifier = Modifier.fillMaxWidth().testTag("split_pick_bundle_button")
            ) {
                Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(bundleInfo?.bundleFile?.name?.let { "Ganti Bundle: $it" } ?: "Pilih .apks / .xapk / .zip")
            }

            mergeResult?.let { res ->
                StudioCard(borderColor = studio.verified) {
                    Text("Merge Selesai", style = MaterialTheme.typography.titleSmall, color = studio.verified)
                    Text(
                        text = "${res.outputApk.name} • ${res.mergedPartsCount} split • ${res.totalEntriesWritten} entri",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                    Button(
                        onClick = { onSendToSign(res.outputApk, res.outputApk.name) },
                        modifier = Modifier.fillMaxWidth().testTag("split_sign_merged_button")
                    ) {
                        Icon(Icons.Outlined.Draw, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sign APK Hasil Gabungan")
                    }
                }
            }
        }

        val info = bundleInfo
        if (info == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    "Pilih file .apks / .xapk / .zip yang berisi base.apk dan split config.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            HorizontalDivider(color = studio.border)
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                items(info.parts, key = { it.entryName }) { part ->
                    val checked = checkedMap[part.entryName] ?: true
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { checkedMap[part.entryName] = !checked }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = checked, onCheckedChange = { checkedMap[part.entryName] = it })
                        Column(modifier = Modifier.weight(1f)) {
                            Text(part.entryName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(formatCompactBytes(part.sizeBytes), fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                        StudioBadge(
                            label = part.kind.label,
                            containerColor = cs.surfaceContainerHigh,
                            contentColor = cs.onSurfaceVariant
                        )
                    }
                    HorizontalDivider(color = studio.border)
                }
            }
            val selectedNames = checkedMap.filterValues { it }.keys
            Surface(color = studio.toolbar, modifier = Modifier.fillMaxWidth()) {
                Button(
                    enabled = !isBusy && selectedNames.isNotEmpty(),
                    onClick = {
                        scope.launch {
                            isBusy = true
                            val outApk = File(context.cacheDir, "splits_out/${info.bundleFile.nameWithoutExtension}_merged.apk")
                            val res = withContext(Dispatchers.IO) {
                                SplitApkEngine.mergeSelectedSplits(info.bundleFile, selectedNames, outApk)
                            }
                            isBusy = false
                            when (res) {
                                is FileOpResult.Success -> {
                                    mergeResult = res.value
                                    onShowMessage(res.message)
                                }
                                is FileOpResult.Error -> onShowMessage(res.message)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(12.dp).testTag("split_merge_now_button")
                ) {
                    Text("Gabung ${selectedNames.size} Split ke 1 APK")
                }
            }
        }
    }
}

@Composable
fun TextUtilityScreen(
    initialFile: File?,
    onConsumeInitial: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    var activeTab by rememberSaveable { mutableStateOf("diff") }

    // Diff state
    var textA by remember { mutableStateOf("") }
    var textB by remember { mutableStateOf("") }
    var ignoreCase by remember { mutableStateOf(false) }
    var diffResult by remember { mutableStateOf<TextDiffResult?>(null) }

    // Hash state
    var hashInput by remember { mutableStateOf("") }
    var hashTargetName by remember { mutableStateOf<String?>(null) }
    var hashResult by remember { mutableStateOf<FileHashResult?>(null) }

    // Formatter state
    var fmtInput by remember { mutableStateOf("") }
    var fmtMessage by remember { mutableStateOf<String?>(null) }
    var fmtValid by remember { mutableStateOf(true) }

    LaunchedEffect(initialFile) {
        if (initialFile != null && initialFile.exists()) {
            hashTargetName = initialFile.name
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    val h = TextToolsEngine.computeFileHashes(initialFile)
                    val sample = if (initialFile.length() < 512 * 1024) {
                        runCatching { initialFile.readText(Charsets.UTF_8) }.getOrNull()
                    } else null
                    h to sample
                }
                hashResult = res.first
                res.second?.let { textA = it; fmtInput = it }
                activeTab = "hash"
                onConsumeInitial()
            }
        }
    }

    val loadDiffALauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            textA = withContext(Dispatchers.IO) { String(SafFileHelper.readBytesFromUri(context, uri, 2 * 1024 * 1024), Charsets.UTF_8) }
        }
    }
    val loadDiffBLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            textB = withContext(Dispatchers.IO) { String(SafFileHelper.readBytesFromUri(context, uri, 2 * 1024 * 1024), Charsets.UTF_8) }
        }
    }
    val hashFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val name = SafFileHelper.getDisplayName(context, uri)
            hashTargetName = name
            val result = withContext(Dispatchers.IO) {
                val bytes = SafFileHelper.readBytesFromUri(context, uri, 32 * 1024 * 1024)
                TextToolsEngine.computeByteHashes(bytes)
            }
            hashResult = result
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = activeTab == "diff",
                onClick = { activeTab = "diff" },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.CompareArrows, null, modifier = Modifier.size(16.dp)) },
                label = { Text("Diff") },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = activeTab == "hash",
                onClick = { activeTab = "hash" },
                leadingIcon = { Icon(Icons.Outlined.Fingerprint, null, modifier = Modifier.size(16.dp)) },
                label = { Text("Hash") },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = activeTab == "format",
                onClick = { activeTab = "format" },
                leadingIcon = { Icon(Icons.Outlined.DataObject, null, modifier = Modifier.size(16.dp)) },
                label = { Text("Format") },
                modifier = Modifier.weight(1f)
            )
        }
        HorizontalDivider(color = studio.border)

        when (activeTab) {
            "diff" -> LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { loadDiffALauncher.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) {
                            Text("Muat File A")
                        }
                        OutlinedButton(onClick = { loadDiffBLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) {
                            Text("Muat File B")
                        }
                    }
                }
                item {
                    OutlinedTextField(
                        value = textA,
                        onValueChange = { textA = it },
                        label = { Text("Teks / File A") },
                        minLines = 3,
                        maxLines = 6,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("diff_input_a")
                    )
                }
                item {
                    OutlinedTextField(
                        value = textB,
                        onValueChange = { textB = it },
                        label = { Text("Teks / File B") },
                        minLines = 3,
                        maxLines = 6,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("diff_input_b")
                    )
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = ignoreCase,
                            onClick = { ignoreCase = !ignoreCase },
                            label = { Text("Abaikan huruf besar") }
                        )
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = { diffResult = TextToolsEngine.computeLineDiff(textA, textB, ignoreCase) },
                            modifier = Modifier.testTag("diff_compare_button")
                        ) { Text("Bandingkan") }
                    }
                }
                diffResult?.let { diff ->
                    item {
                        Text(
                            text = "+${diff.addedCount} ditambah  •  -${diff.removedCount} dihapus  •  ${diff.equalCount} sama" +
                                if (diff.truncated) " (dibatasi 600 baris)" else "",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant
                        )
                    }
                    items(diff.lines) { line ->
                        val bg = when (line.kind) {
                            DiffLineKind.ADDED -> studio.verifiedContainer
                            DiffLineKind.REMOVED -> cs.errorContainer
                            DiffLineKind.EQUAL -> Color.Transparent
                        }
                        val prefix = when (line.kind) {
                            DiffLineKind.ADDED -> "+"
                            DiffLineKind.REMOVED -> "-"
                            DiffLineKind.EQUAL -> " "
                        }
                        val fg = when (line.kind) {
                            DiffLineKind.ADDED -> studio.verifiedOnContainer
                            DiffLineKind.REMOVED -> cs.onErrorContainer
                            DiffLineKind.EQUAL -> cs.onSurface
                        }
                        Text(
                            text = "$prefix ${line.text}",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.bodySmall,
                            color = fg,
                            modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            "hash" -> Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { hashFileLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth().testTag("hash_pick_file_button")
                ) {
                    Text(hashTargetName?.let { "File: $it (Ganti)" } ?: "Pilih File untuk Hitung Hash")
                }
                OutlinedTextField(
                    value = hashInput,
                    onValueChange = { hashInput = it },
                    label = { Text("Atau masukkan teks untuk di-hash") },
                    minLines = 2,
                    colors = studioTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        hashTargetName = "Teks input"
                        hashResult = TextToolsEngine.computeByteHashes(hashInput.toByteArray(Charsets.UTF_8))
                    },
                    modifier = Modifier.fillMaxWidth().testTag("hash_compute_text_button")
                ) { Text("Hitung Hash Teks") }

                hashResult?.let { h ->
                    StudioCard {
                        Text("Ukuran: ${formatCompactBytes(h.sizeBytes)} (${h.sizeBytes} B)", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                        HashCopyRow("CRC32", h.crc32) { clipboard.setText(AnnotatedString(h.crc32)); onShowMessage("CRC32 disalin") }
                        HashCopyRow("MD5", h.md5) { clipboard.setText(AnnotatedString(h.md5)); onShowMessage("MD5 disalin") }
                        HashCopyRow("SHA-1", h.sha1) { clipboard.setText(AnnotatedString(h.sha1)); onShowMessage("SHA-1 disalin") }
                        HashCopyRow("SHA-256", h.sha256) { clipboard.setText(AnnotatedString(h.sha256)); onShowMessage("SHA-256 disalin") }
                    }
                }
            }

            else -> Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = fmtInput,
                    onValueChange = { fmtInput = it },
                    label = { Text("Tempel JSON atau XML") },
                    minLines = 8,
                    colors = studioTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("formatter_input")
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = {
                            val r = TextToolsEngine.formatJson(fmtInput, minify = false)
                            fmtInput = r.output; fmtValid = r.isValid; fmtMessage = r.message
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("JSON Rapih") }
                    OutlinedButton(
                        onClick = {
                            val r = TextToolsEngine.formatJson(fmtInput, minify = true)
                            fmtInput = r.output; fmtValid = r.isValid; fmtMessage = r.message
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Minify") }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = {
                            val r = TextToolsEngine.formatXml(fmtInput, minify = false)
                            fmtInput = r.output; fmtValid = r.isValid; fmtMessage = r.message
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("XML Rapih") }
                    OutlinedButton(
                        onClick = {
                            val r = TextToolsEngine.formatXml(fmtInput, minify = true)
                            fmtInput = r.output; fmtValid = r.isValid; fmtMessage = r.message
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Minify") }
                }
                fmtMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (fmtValid) studio.verified else cs.error
                    )
                }
                OutlinedButton(
                    onClick = { clipboard.setText(AnnotatedString(fmtInput)); onShowMessage("Hasil disalin") },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Salin Hasil")
                }
            }
        }
    }
}

@Composable
private fun HashCopyRow(label: String, value: String, onCopy: () -> Unit) {
    Surface(
        color = LocalStudioColors.current.codeSurface,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, LocalStudioColors.current.border),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onCopy)
    ) {
        Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                Text(value, fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            }
            Icon(Icons.Outlined.ContentCopy, contentDescription = "Salin $label", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        }
    }
}
