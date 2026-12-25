package com.example.ui.screens.editor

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.ui.platform.LocalContext
import com.example.core.editor.ApkProToolsEngine
import com.example.ui.components.SafFileHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.editor.ArscStringEntry
import com.example.core.editor.CodeLanguage
import com.example.core.editor.DexClassSummary
import com.example.ui.components.StudioBadge
import com.example.ui.components.studioTextFieldColors
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStudioColors

@Composable
fun ArscEditorPanel(
    entries: List<ArscStringEntry>,
    onSaveChanges: (Map<Pair<String, String>, String>) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val studio = LocalStudioColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<ArscStringEntry?>(null) }
    var showBatchReplace by remember { mutableStateOf(false) }
    var statusNote by remember { mutableStateOf<String?>(null) }
    val pendingEdits = remember { mutableStateMapOf<Pair<String, String>, String>() }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = withContext(Dispatchers.Default) {
                        ApkProToolsEngine.exportArscStringsJson(entries)
                    }
                    withContext(Dispatchers.IO) {
                        SafFileHelper.writeBytesToUri(context, uri, json.toByteArray(Charsets.UTF_8))
                    }
                }.onSuccess { statusNote = "JSON string diekspor (${entries.size} entri)." }
                    .onFailure { statusNote = "Gagal ekspor JSON: ${it.message}" }
            }
        }
    }
    val importJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val raw = withContext(Dispatchers.IO) {
                        SafFileHelper.readBytesFromUri(context, uri, 8 * 1024 * 1024)
                    }
                    withContext(Dispatchers.Default) {
                        ApkProToolsEngine.importArscStringsJson(String(raw, Charsets.UTF_8))
                    }
                }.onSuccess { imported ->
                    val validKeys = entries.map { it.resourceIdHex to it.configQualifier }.toSet()
                    var count = 0
                    imported.forEach { (k, v) ->
                        if (k in validKeys) {
                            pendingEdits[k] = v
                            count++
                        }
                    }
                    statusNote = "$count string dimuat dari JSON. Tekan Simpan untuk menerapkan."
                }.onFailure { statusNote = "Gagal impor JSON: ${it.message}" }
            }
        }
    }

    val filtered = remember(entries, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) entries
        else entries.filter {
            it.entryName.lowercase().contains(q) ||
                it.value.lowercase().contains(q) ||
                it.configQualifier.lowercase().contains(q)
        }
    }

    Column(modifier = modifier.fillMaxSize().background(cs.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Cari string ARSC (${filtered.size})") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                colors = studioTextFieldColors(),
                modifier = Modifier
                    .weight(1f)
                    .testTag("arsc_search_input")
            )
            if (pendingEdits.isNotEmpty()) {
                Button(
                    onClick = {
                        onSaveChanges(pendingEdits.toMap())
                        pendingEdits.clear()
                    },
                    modifier = Modifier.testTag("arsc_apply_button")
                ) {
                    Text("Simpan (${pendingEdits.size})")
                }
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = false,
                onClick = { showBatchReplace = true },
                label = { Text("Ganti Massal") },
                leadingIcon = { Icon(Icons.Outlined.FindReplace, contentDescription = null, modifier = Modifier.size(16.dp)) }
            )
            FilterChip(
                selected = false,
                onClick = { exportJsonLauncher.launch("arsc_strings.json") },
                label = { Text("Ekspor JSON") },
                leadingIcon = { Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(16.dp)) }
            )
            FilterChip(
                selected = false,
                onClick = { importJsonLauncher.launch(arrayOf("application/json", "*/*")) },
                label = { Text("Impor JSON") },
                leadingIcon = { Icon(Icons.Outlined.Upload, contentDescription = null, modifier = Modifier.size(16.dp)) }
            )
        }
        statusNote?.let { note ->
            Text(
                text = note,
                style = MaterialTheme.typography.labelSmall,
                color = cs.primary,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )
        }
        if (showBatchReplace) {
            var findStr by remember { mutableStateOf("") }
            var replaceStr by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showBatchReplace = false },
                title = { Text("Ganti Massal String ARSC") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = findStr,
                            onValueChange = { findStr = it },
                            label = { Text("Cari teks") },
                            singleLine = true,
                            colors = studioTextFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = replaceStr,
                            onValueChange = { replaceStr = it },
                            label = { Text("Ganti menjadi") },
                            singleLine = true,
                            colors = studioTextFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        enabled = findStr.isNotEmpty(),
                        onClick = {
                            var changed = 0
                            entries.forEach { e ->
                                val key = e.resourceIdHex to e.configQualifier
                                val baseVal = pendingEdits[key] ?: e.value
                                if (baseVal.contains(findStr)) {
                                    pendingEdits[key] = baseVal.replace(findStr, replaceStr)
                                    changed++
                                }
                            }
                            statusNote = "$changed string diubah. Tekan Simpan untuk menerapkan ke ARSC."
                            showBatchReplace = false
                        }
                    ) { Text("Ganti Semua") }
                },
                dismissButton = { TextButton(onClick = { showBatchReplace = false }) { Text("Batal") } }
            )
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(filtered, key = { "${it.resourceIdHex}_${it.configQualifier}" }) { entry ->
                val key = entry.resourceIdHex to entry.configQualifier
                val currentValue = pendingEdits[key] ?: entry.value
                val isChanged = pendingEdits.containsKey(key)

                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (isChanged) studio.verifiedContainer.copy(alpha = 0.55f) else cs.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editing = entry }
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StudioBadge(
                                    label = entry.entryName,
                                    containerColor = cs.primaryContainer,
                                    contentColor = cs.onPrimaryContainer
                                )
                                StudioBadge(
                                    label = entry.configQualifier,
                                    containerColor = cs.surfaceContainerHigh,
                                    contentColor = cs.onSurfaceVariant
                                )
                            }
                            Text(
                                text = currentValue,
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { editing = entry }) {
                            Icon(Icons.Outlined.Edit, contentDescription = "Edit resource string", tint = cs.primary)
                        }
                    }
                }
            }
        }
    }

    editing?.let { target ->
        val key = target.resourceIdHex to target.configQualifier
        var draft by remember(target) { mutableStateOf(pendingEdits[key] ?: target.value) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit @string/${target.entryName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "${target.resourceIdHex} • ${target.configQualifier}",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        label = { Text("Nilai string") },
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    pendingEdits[key] = draft
                    editing = null
                }) { Text("Terapkan") }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) { Text("Batal") }
            }
        )
    }
}

@Composable
fun DexStudioPanel(
    classes: List<DexClassSummary>,
    dexStrings: List<String>,
    selectedClassDescriptor: String?,
    smaliText: String,
    smaliError: String?,
    onOpenClass: (DexClassSummary) -> Unit,
    onCloseClass: () -> Unit,
    onSmaliChanged: (String) -> Unit,
    onAssembleSmali: () -> Unit,
    onReplaceDexStrings: (Map<String, String>) -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    var tab by remember { mutableStateOf("classes") }
    var search by remember { mutableStateOf("") }
    var editingDexString by remember { mutableStateOf<String?>(null) }
    val jumpHistory = remember { mutableStateListOf<String>() }
    var showJumpBar by remember { mutableStateOf(true) }

    val availableMap = remember(classes) { classes.associateBy { it.descriptor } }

    if (selectedClassDescriptor != null) {
        val jumpable = remember(smaliText, selectedClassDescriptor, availableMap) {
            com.example.core.editor.DexSmaliEngine.findJumpableClassDescriptors(
                smaliSource = smaliText,
                availableDescriptors = availableMap.keys,
                excludeDescriptor = selectedClassDescriptor
            )
        }
        Column(modifier = modifier.fillMaxSize()) {
            Surface(color = cs.surface, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        val prev = jumpHistory.removeLastOrNull()
                        val prevCls = prev?.let { availableMap[it] }
                        if (prevCls != null) {
                            onOpenClass(prevCls)
                        } else {
                            jumpHistory.clear()
                            onCloseClass()
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Kembali")
                    }
                    Text(
                        text = selectedClassDescriptor.removePrefix("L").removeSuffix(";").substringAfterLast('/'),
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (jumpable.isNotEmpty()) {
                        TextButton(onClick = { showJumpBar = !showJumpBar }) {
                            Text("Ref (${jumpable.size})")
                        }
                    }
                    Button(
                        onClick = onAssembleSmali,
                        modifier = Modifier.testTag("dex_assemble_button")
                    ) {
                        Text("Assemble")
                    }
                }
            }
            if (showJumpBar && jumpable.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(cs.surfaceContainerLow)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    jumpable.forEach { targetDesc ->
                        val shortName = targetDesc.removePrefix("L").removeSuffix(";").substringAfterLast('/')
                        FilterChip(
                            selected = false,
                            onClick = {
                                availableMap[targetDesc]?.let { nextCls ->
                                    jumpHistory.add(selectedClassDescriptor)
                                    onOpenClass(nextCls)
                                }
                            },
                            label = { Text(shortName, maxLines = 1) }
                        )
                    }
                }
            }
            CodeEditorPanel(
                initialText = smaliText,
                language = CodeLanguage.SMALI,
                onTextChanged = onSmaliChanged,
                errorBanner = smaliError,
                resetKey = selectedClassDescriptor,
                modifier = Modifier.weight(1f)
            )
        }
        return
    }

    Column(modifier = modifier.fillMaxSize().background(cs.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = tab == "classes",
                onClick = { tab = "classes" },
                label = { Text("Kelas (${classes.size})") },
                leadingIcon = { Icon(Icons.Outlined.Code, null, modifier = Modifier.size(16.dp)) }
            )
            FilterChip(
                selected = tab == "strings",
                onClick = { tab = "strings" },
                label = { Text("Translation / Strings (${dexStrings.size})") },
                leadingIcon = { Icon(Icons.Outlined.TextFields, null, modifier = Modifier.size(16.dp)) }
            )
        }

        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            label = { Text(if (tab == "classes") "Filter nama kelas…" else "Cari string DEX…") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            singleLine = true,
            colors = studioTextFieldColors(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
        )

        if (tab == "classes") {
            val filtered = remember(classes, search) {
                val q = search.trim().lowercase()
                if (q.isEmpty()) classes else classes.filter { it.displayName.lowercase().contains(q) }
            }
            if (filtered.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Tidak ada kelas cocok.", color = cs.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(filtered, key = { it.descriptor }) { cls ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = cs.surfaceContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenClass(cls) }
                        ) {
                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Code, null, tint = cs.primary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = cls.displayName.substringAfterLast('.'),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface
                                    )
                                    Text(
                                        text = cls.displayName,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                StudioBadge(
                                    label = "${cls.methodCount}m",
                                    containerColor = cs.surfaceContainerHigh,
                                    contentColor = cs.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        } else {
            val filteredStr = remember(dexStrings, search) {
                val q = search.trim().lowercase()
                if (q.isEmpty()) dexStrings else dexStrings.filter { it.lowercase().contains(q) }
            }
            LazyColumn(
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(filteredStr, key = { it }) { str ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = cs.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { editingDexString = str }
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = str,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { editingDexString = str }) {
                                Icon(Icons.Outlined.Edit, contentDescription = "Edit DEX string", tint = cs.primary)
                            }
                        }
                    }
                }
            }
        }
    }

    editingDexString?.let { original ->
        var newVal by remember(original) { mutableStateOf(original) }
        AlertDialog(
            onDismissRequest = { editingDexString = null },
            title = { Text("Edit String DEX") },
            text = {
                OutlinedTextField(
                    value = newVal,
                    onValueChange = { newVal = it },
                    label = { Text("String baru") },
                    colors = studioTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (newVal != original) {
                        onReplaceDexStrings(mapOf(original to newVal))
                    }
                    editingDexString = null
                }) { Text("Terapkan ke DEX") }
            },
            dismissButton = {
                TextButton(onClick = { editingDexString = null }) { Text("Batal") }
            }
        )
    }
}
