package com.example.ui.state

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.editor.AbiStats
import com.example.core.editor.ApkDiffReport
import com.example.core.editor.ApkEntryItem
import com.example.core.editor.ApkEntryKind
import com.example.core.editor.ApkGlobalSearchHit
import com.example.core.editor.ApkManifestSummary
import com.example.core.editor.ApkProToolsEngine
import com.example.core.editor.ApkWorkspaceEngine
import com.example.core.editor.ArscStringEntry
import com.example.core.editor.BinaryInspectionResult
import com.example.core.editor.BinaryIntelEngine
import com.example.core.editor.CodeLanguage
import com.example.core.editor.CodeTextEngine
import com.example.core.editor.DetectedBinaryFormat
import com.example.core.editor.DexClassSummary
import com.example.core.editor.DexSmaliEngine
import com.example.core.editor.SmaliAssembleResult
import com.example.data.KeyForgeRepository
import com.example.ui.components.SafFileHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed class ActiveEditorContent {
    data object None : ActiveEditorContent()

    data class Code(
        val text: String,
        val language: CodeLanguage,
        val isAxmlDecoded: Boolean = false,
        val errorMessage: String? = null
    ) : ActiveEditorContent()

    data class Binary(
        val bytes: ByteArray,
        val inspection: BinaryInspectionResult
    ) : ActiveEditorContent()

    data class Arsc(
        val arscBytes: ByteArray,
        val entries: List<ArscStringEntry>
    ) : ActiveEditorContent()

    data class Dex(
        val dexBytes: ByteArray,
        val classes: List<DexClassSummary>,
        val strings: List<String>,
        val selectedClassDescriptor: String? = null,
        val smaliText: String = "",
        val smaliError: String? = null
    ) : ActiveEditorContent()
}

data class ActiveDocument(
    val title: String,
    val subtitle: String,
    val apkEntryPath: String?, // null if opened as standalone file
    val standaloneUri: Uri?,
    val isDirty: Boolean = false,
    val content: ActiveEditorContent = ActiveEditorContent.None
)

data class EditorUiState(
    val isBusy: Boolean = false,
    val busyMessage: String = "",
    val apkName: String? = null,
    val apkWorkspaceFile: File? = null,
    val apkEntries: List<ApkEntryItem> = emptyList(),
    val modifiedPaths: Set<String> = emptySet(),
    val deletedPaths: Set<String> = emptySet(),
    val searchQuery: String = "",
    val selectedKindFilter: ApkEntryKind? = null,
    val activeDocument: ActiveDocument? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val isGlobalSearching: Boolean = false,
    val globalSearchHits: List<ApkGlobalSearchHit> = emptyList(),
    val cloneManifestSummary: ApkManifestSummary? = null,
    val abiStatsList: List<AbiStats>? = null,
    val diffReport: ApkDiffReport? = null
)

class EditorViewModel(
    private val repository: KeyForgeRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private val overrides = mutableMapOf<String, ByteArray>()

    fun clearFeedback() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun updateSearch(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun selectKindFilter(kind: ApkEntryKind?) {
        _uiState.update { it.copy(selectedKindFilter = if (it.selectedKindFilter == kind) null else kind) }
    }

    fun openApk(context: Context, uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Membuka arsip APK…", errorMessage = null) }
            try {
                val name = SafFileHelper.getDisplayName(context, uri)
                val dest = File(repository.workspaceCacheDir, "active_${System.currentTimeMillis()}_${repository.sanitizeFileName(name)}")
                withContext(Dispatchers.IO) {
                    SafFileHelper.copyUriToFile(context, uri, dest)
                }
                val entries = withContext(Dispatchers.IO) {
                    ApkWorkspaceEngine.listEntries(dest)
                }
                overrides.clear()
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        apkName = name,
                        apkWorkspaceFile = dest,
                        apkEntries = entries,
                        modifiedPaths = emptySet(),
                        deletedPaths = emptySet(),
                        activeDocument = null,
                        statusMessage = "APK dimuat: ${entries.size} entri ditemukan."
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isBusy = false, errorMessage = "Gagal membuka APK: ${e.message}")
                }
            }
        }
    }

    fun openLocalApkFile(file: File, displayName: String = file.name) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Membuka $displayName…", errorMessage = null) }
            try {
                val dest = File(repository.workspaceCacheDir, "active_${System.currentTimeMillis()}_${repository.sanitizeFileName(displayName)}")
                withContext(Dispatchers.IO) { file.copyTo(dest, overwrite = true) }
                val entries = withContext(Dispatchers.IO) { ApkWorkspaceEngine.listEntries(dest) }
                overrides.clear()
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        apkName = displayName,
                        apkWorkspaceFile = dest,
                        apkEntries = entries,
                        modifiedPaths = emptySet(),
                        deletedPaths = emptySet(),
                        activeDocument = null,
                        statusMessage = "APK dimuat: ${entries.size} entri ditemukan."
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = "Gagal membuka APK: ${e.message}") }
            }
        }
    }

    fun openLocalStandaloneFile(file: File, displayName: String = file.name, forceBinaryMode: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Membuka $displayName…", errorMessage = null) }
            try {
                if (file.length() > 24L * 1024L * 1024L) {
                    throw IllegalStateException("Ukuran file terlalu besar untuk dimuat langsung (>24 MB).")
                }
                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                val content = if (forceBinaryMode) {
                    withContext(Dispatchers.Default) {
                        ActiveEditorContent.Binary(bytes, BinaryIntelEngine.inspect(bytes, displayName))
                    }
                } else {
                    buildContentForBytes(bytes, displayName)
                }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        activeDocument = ActiveDocument(
                            title = displayName,
                            subtitle = file.absolutePath,
                            apkEntryPath = null,
                            standaloneUri = Uri.fromFile(file),
                            isDirty = false,
                            content = content
                        )
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = "Gagal membuka file: ${e.message}") }
            }
        }
    }

    fun closeApkWorkspace() {
        overrides.clear()
        _uiState.update {
            EditorUiState()
        }
    }

    fun openApkEntry(entry: ApkEntryItem) {
        val apkFile = _uiState.value.apkWorkspaceFile ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Membaca ${entry.path.substringAfterLast('/')}…", errorMessage = null) }
            try {
                val bytes = withContext(Dispatchers.IO) {
                    overrides[entry.path] ?: ApkWorkspaceEngine.readEntryBytes(apkFile, entry.path)
                }
                val content = buildContentForBytes(bytes, entry.path)
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        activeDocument = ActiveDocument(
                            title = entry.path.substringAfterLast('/'),
                            subtitle = entry.path,
                            apkEntryPath = entry.path,
                            standaloneUri = null,
                            isDirty = entry.path in overrides,
                            content = content
                        )
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = "Gagal membuka file: ${e.message}") }
            }
        }
    }

    fun openStandaloneFile(context: Context, uri: Uri, forceBinaryMode: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Memuat file mandiri…", errorMessage = null) }
            try {
                val name = SafFileHelper.getDisplayName(context, uri)
                val bytes = withContext(Dispatchers.IO) {
                    SafFileHelper.readBytesFromUri(context, uri, maxBytes = 24 * 1024 * 1024)
                }
                val content = if (forceBinaryMode) {
                    withContext(Dispatchers.Default) {
                        ActiveEditorContent.Binary(bytes, BinaryIntelEngine.inspect(bytes, name))
                    }
                } else {
                    buildContentForBytes(bytes, name)
                }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        activeDocument = ActiveDocument(
                            title = name,
                            subtitle = "File Mandiri • ${bytes.size} byte",
                            apkEntryPath = null,
                            standaloneUri = uri,
                            isDirty = false,
                            content = content
                        ),
                        statusMessage = "Mode mandiri aktif: $name"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = "Gagal membuka file mandiri: ${e.message}") }
            }
        }
    }

    fun openNewCodeScratchpad(fileName: String = "script.py", template: String = "def main():\n    print(\"KeyForge Studio\")\n") {
        val lang = CodeTextEngine.detectLanguage(fileName, template)
        _uiState.update {
            it.copy(
                activeDocument = ActiveDocument(
                    title = fileName,
                    subtitle = "Dokumen Baru • Mode Kode Mandiri",
                    apkEntryPath = null,
                    standaloneUri = null,
                    isDirty = true,
                    content = ActiveEditorContent.Code(text = template, language = lang)
                )
            )
        }
    }

    private suspend fun buildContentForBytes(bytes: ByteArray, fileName: String): ActiveEditorContent =
        withContext(Dispatchers.Default) {
            val detected = BinaryIntelEngine.detectFormat(bytes, fileName)
            val kind = ApkWorkspaceEngine.classifyEntry(fileName)
            when {
                detected == DetectedBinaryFormat.ARSC || kind == ApkEntryKind.ARSC -> {
                    val strings = ApkWorkspaceEngine.readArscStrings(bytes)
                    ActiveEditorContent.Arsc(bytes, strings)
                }
                detected == DetectedBinaryFormat.DEX || kind == ApkEntryKind.DEX -> {
                    val classes = DexSmaliEngine.listClasses(bytes)
                    val strings = DexSmaliEngine.listStrings(bytes)
                    ActiveEditorContent.Dex(bytes, classes, strings)
                }
                detected == DetectedBinaryFormat.AXML -> {
                    val arscBytes = overrides["resources.arsc"] ?: _uiState.value.apkWorkspaceFile?.let { apk ->
                        runCatching { ApkWorkspaceEngine.readEntryBytes(apk, "resources.arsc") }.getOrNull()
                    }
                    val xml = ApkWorkspaceEngine.decodeAxmlToXml(bytes, arscBytes)
                    ActiveEditorContent.Code(xml, CodeLanguage.XML, isAxmlDecoded = true)
                }
                kind == ApkEntryKind.CODE ||
                    detected == DetectedBinaryFormat.XML_TEXT ||
                    detected == DetectedBinaryFormat.JSON_TEXT ||
                    detected == DetectedBinaryFormat.PLAIN_TEXT -> {
                    val text = String(bytes, Charsets.UTF_8)
                    val lang = CodeTextEngine.detectLanguage(fileName, text)
                    ActiveEditorContent.Code(text, lang, isAxmlDecoded = false)
                }
                else -> {
                    ActiveEditorContent.Binary(bytes, BinaryIntelEngine.inspect(bytes, fileName))
                }
            }
        }

    fun closeActiveDocument() {
        _uiState.update { it.copy(activeDocument = null) }
    }

    fun updateCodeText(newText: String) {
        _uiState.update { state ->
            val doc = state.activeDocument ?: return@update state
            val code = doc.content as? ActiveEditorContent.Code ?: return@update state
            state.copy(
                activeDocument = doc.copy(
                    isDirty = true,
                    content = code.copy(text = newText, errorMessage = null)
                )
            )
        }
    }

    fun updateBinaryBytes(newBytes: ByteArray, note: String) {
        val doc = _uiState.value.activeDocument ?: return
        viewModelScope.launch {
            val inspection = withContext(Dispatchers.Default) {
                BinaryIntelEngine.inspect(newBytes, doc.title)
            }
            _uiState.update { state ->
                state.copy(
                    activeDocument = doc.copy(
                        isDirty = true,
                        content = ActiveEditorContent.Binary(newBytes, inspection)
                    ),
                    statusMessage = note
                )
            }
        }
    }

    fun saveArscEdits(updates: Map<Pair<String, String>, String>) {
        val doc = _uiState.value.activeDocument ?: return
        val arsc = doc.content as? ActiveEditorContent.Arsc ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Memperbarui tabel resources.arsc…") }
            try {
                val (updatedBytes, refreshed) = withContext(Dispatchers.Default) {
                    val b = ApkWorkspaceEngine.updateArscStrings(arsc.arscBytes, updates)
                    b to ApkWorkspaceEngine.readArscStrings(b)
                }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        activeDocument = doc.copy(
                            isDirty = true,
                            content = ActiveEditorContent.Arsc(updatedBytes, refreshed)
                        ),
                        statusMessage = "${updates.size} string ARSC diperbarui."
                    )
                }
                if (doc.apkEntryPath != null) {
                    overrides[doc.apkEntryPath] = updatedBytes
                    refreshModifiedState(doc.apkEntryPath)
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = "Gagal menyimpan ARSC: ${e.message}") }
            }
        }
    }

    fun openDexClass(cls: DexClassSummary) {
        val doc = _uiState.value.activeDocument ?: return
        val dex = doc.content as? ActiveEditorContent.Dex ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Disassembling ${cls.displayName.substringAfterLast('.')}…") }
            try {
                val smali = withContext(Dispatchers.Default) {
                    DexSmaliEngine.disassembleClass(dex.dexBytes, cls.descriptor)
                }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        activeDocument = doc.copy(
                            content = dex.copy(
                                selectedClassDescriptor = cls.descriptor,
                                smaliText = smali,
                                smaliError = null
                            )
                        )
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = "Gagal disassemble Smali: ${e.message}") }
            }
        }
    }

    fun closeDexClass() {
        _uiState.update { state ->
            val doc = state.activeDocument ?: return@update state
            val dex = doc.content as? ActiveEditorContent.Dex ?: return@update state
            state.copy(
                activeDocument = doc.copy(
                    content = dex.copy(selectedClassDescriptor = null, smaliText = "", smaliError = null)
                )
            )
        }
    }

    fun updateSmaliText(newText: String) {
        _uiState.update { state ->
            val doc = state.activeDocument ?: return@update state
            val dex = doc.content as? ActiveEditorContent.Dex ?: return@update state
            state.copy(
                activeDocument = doc.copy(content = dex.copy(smaliText = newText, smaliError = null))
            )
        }
    }

    fun assembleCurrentSmali() {
        val doc = _uiState.value.activeDocument ?: return
        val dex = doc.content as? ActiveEditorContent.Dex ?: return
        val desc = dex.selectedClassDescriptor ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Merakit ulang Smali ke DEX…") }
            val result = withContext(Dispatchers.Default) {
                DexSmaliEngine.assembleAndReplaceClass(dex.dexBytes, dex.smaliText, desc)
            }
            when (result) {
                is SmaliAssembleResult.Success -> {
                    val refreshedClasses = withContext(Dispatchers.Default) { DexSmaliEngine.listClasses(result.updatedDexBytes) }
                    val refreshedStrings = withContext(Dispatchers.Default) { DexSmaliEngine.listStrings(result.updatedDexBytes) }
                    if (doc.apkEntryPath != null) {
                        overrides[doc.apkEntryPath] = result.updatedDexBytes
                        refreshModifiedState(doc.apkEntryPath)
                    }
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            activeDocument = doc.copy(
                                isDirty = true,
                                content = dex.copy(
                                    dexBytes = result.updatedDexBytes,
                                    classes = refreshedClasses,
                                    strings = refreshedStrings,
                                    smaliError = null
                                )
                            ),
                            statusMessage = "Smali berhasil dirakit ke DEX."
                        )
                    }
                }
                is SmaliAssembleResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            activeDocument = doc.copy(content = dex.copy(smaliError = result.message)),
                            errorMessage = result.message
                        )
                    }
                }
            }
        }
    }

    fun replaceDexStrings(replacements: Map<String, String>) {
        val doc = _uiState.value.activeDocument ?: return
        val dex = doc.content as? ActiveEditorContent.Dex ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Memperbarui string pool DEX…") }
            try {
                val (updated, newStrings) = withContext(Dispatchers.Default) {
                    val b = DexSmaliEngine.replaceStrings(dex.dexBytes, replacements)
                    b to DexSmaliEngine.listStrings(b)
                }
                if (doc.apkEntryPath != null) {
                    overrides[doc.apkEntryPath] = updated
                    refreshModifiedState(doc.apkEntryPath)
                }
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        activeDocument = doc.copy(
                            isDirty = true,
                            content = dex.copy(dexBytes = updated, strings = newStrings)
                        ),
                        statusMessage = "String pool DEX diperbarui."
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = "Gagal memperbarui DEX: ${e.message}") }
            }
        }
    }

    /**
     * Commits active document edits into the APK workspace (when editing inside an APK)
     * or returns bytes ready to save/export via SAF (when editing a standalone file).
     */
    fun commitActiveDocumentToApk() {
        val doc = _uiState.value.activeDocument ?: return
        val entryPath = doc.apkEntryPath ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Menyimpan perubahan ke workspace…") }
            try {
                val bytes = serializeActiveDocumentBytes(doc)
                overrides[entryPath] = bytes
                refreshModifiedState(entryPath)
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        activeDocument = doc.copy(isDirty = false),
                        statusMessage = "Tersimpan ke workspace APK: ${doc.title}"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { state ->
                    val updatedDoc = if (doc.content is ActiveEditorContent.Code) {
                        doc.copy(content = doc.content.copy(errorMessage = e.message))
                    } else doc
                    state.copy(
                        isBusy = false,
                        activeDocument = updatedDoc,
                        errorMessage = "Gagal mengompilasi perubahan: ${e.message}"
                    )
                }
            }
        }
    }

    fun exportActiveDocumentToUri(context: Context, destUri: Uri) {
        val doc = _uiState.value.activeDocument ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Menyimpan file mandiri…") }
            try {
                val bytes = serializeActiveDocumentBytes(doc)
                withContext(Dispatchers.IO) {
                    SafFileHelper.writeBytesToUri(context, destUri, bytes)
                }
                repository.logOperation(
                    type = "STANDALONE_EDIT",
                    targetFileName = doc.title,
                    status = "SUCCESS",
                    message = "File mandiri disimpan (${bytes.size} byte)."
                )
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        activeDocument = doc.copy(isDirty = false),
                        statusMessage = "Berhasil disimpan: ${doc.title}"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isBusy = false, errorMessage = "Gagal menyimpan file: ${e.message}") }
            }
        }
    }

    private suspend fun serializeActiveDocumentBytes(doc: ActiveDocument): ByteArray =
        withContext(Dispatchers.Default) {
            when (val content = doc.content) {
                is ActiveEditorContent.Code -> {
                    if (content.isAxmlDecoded) {
                        val arscBytes = if (doc.apkEntryPath != null) {
                            overrides["resources.arsc"] ?: _uiState.value.apkWorkspaceFile?.let { apk ->
                                runCatching { ApkWorkspaceEngine.readEntryBytes(apk, "resources.arsc") }.getOrNull()
                            }
                        } else null
                        ApkWorkspaceEngine.encodeXmlToAxml(content.text, arscBytes)
                    } else {
                        content.text.toByteArray(Charsets.UTF_8)
                    }
                }
                is ActiveEditorContent.Binary -> content.bytes
                is ActiveEditorContent.Arsc -> content.arscBytes
                is ActiveEditorContent.Dex -> content.dexBytes
                ActiveEditorContent.None -> ByteArray(0)
            }
        }

    fun toggleDeleteEntry(entryPath: String) {
        _uiState.update { state ->
            val nextDeleted = state.deletedPaths.toMutableSet().apply {
                if (contains(entryPath)) remove(entryPath) else add(entryPath)
            }
            state.copy(deletedPaths = nextDeleted)
        }
    }

    fun addOrReplaceEntryFromUri(context: Context, uri: Uri, targetEntryPath: String) {
        viewModelScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { SafFileHelper.readBytesFromUri(context, uri) }
                val normalized = targetEntryPath.trim().trimStart('/').replace('\\', '/')
                require(normalized.isNotEmpty() && !normalized.contains("..")) { "Jalur entri tidak valid." }
                overrides[normalized] = bytes
                refreshModifiedState(normalized)
                _uiState.update { it.copy(statusMessage = "Ditambahkan/diganti: $normalized") }
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "Gagal menambah file: ${e.message}") }
            }
        }
    }

    fun rebuildApkAndForward(onReadyForSigning: (File, String) -> Unit) {
        val state = _uiState.value
        val source = state.apkWorkspaceFile ?: return
        val baseName = (state.apkName ?: "app.apk").removeSuffix(".apk")
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Membangun ulang APK & menyelaraskan 4K/16K…") }
            try {
                val outFile = File(repository.outputsCacheDir, "${repository.sanitizeFileName(baseName)}_rebuilt.apk")
                withContext(Dispatchers.IO) {
                    ApkWorkspaceEngine.rebuildApk(
                        sourceApk = source,
                        outputApk = outFile,
                        overrides = overrides.toMap(),
                        deletedPaths = state.deletedPaths,
                        alignSoPage16Kb = true
                    )
                }
                repository.logOperation(
                    type = "EDIT_REBUILD",
                    targetFileName = outFile.name,
                    status = "SUCCESS",
                    message = "Rebuild selesai (${overrides.size} diubah, ${state.deletedPaths.size} dihapus)."
                )
                _uiState.update { it.copy(isBusy = false, statusMessage = "APK berhasil di-rebuild dan siap ditandatangani.") }
                onReadyForSigning(outFile, outFile.name)
            } catch (e: Exception) {
                repository.logOperation(
                    type = "EDIT_REBUILD",
                    targetFileName = state.apkName ?: "app.apk",
                    status = "FAILED",
                    message = "Gagal rebuild: ${e.message}"
                )
                _uiState.update { it.copy(isBusy = false, errorMessage = "Gagal rebuild APK: ${e.message}") }
            }
        }
    }

    private fun refreshModifiedState(path: String) {
        val apkFile = _uiState.value.apkWorkspaceFile
        val nextMod = overrides.keys.toSet()
        _uiState.update { it.copy(modifiedPaths = nextMod) }
        if (apkFile != null) {
            viewModelScope.launch(Dispatchers.IO) {
                val refreshed = ApkWorkspaceEngine.listEntries(apkFile, nextMod)
                // Also include brand-new entries not yet inside source APK
                val existingPaths = refreshed.map { it.path }.toSet()
                val addedItems = overrides
                    .filterKeys { it !in existingPaths }
                    .map { (k, v) ->
                        ApkEntryItem(
                            path = k,
                            sizeBytes = v.size.toLong(),
                            compressedSizeBytes = v.size.toLong(),
                            isStored = false,
                            kind = ApkWorkspaceEngine.classifyEntry(k),
                            isModified = true
                        )
                    }
                _uiState.update { it.copy(apkEntries = addedItems + refreshed) }
            }
        }
    }

    // ---- MT-Pro Style Developer Tools ----

    fun openApkEntryByPath(entryPath: String) {
        val entry = _uiState.value.apkEntries.firstOrNull { it.path == entryPath }
            ?: overrides[entryPath]?.let { bytes ->
                ApkEntryItem(
                    path = entryPath,
                    sizeBytes = bytes.size.toLong(),
                    compressedSizeBytes = 0L,
                    isStored = false,
                    kind = ApkWorkspaceEngine.classifyEntry(entryPath),
                    isModified = true
                )
            }
        if (entry != null) openApkEntry(entry)
    }

    fun runGlobalSearch(query: String) {
        val apk = _uiState.value.apkWorkspaceFile ?: return
        val deleted = _uiState.value.deletedPaths
        viewModelScope.launch {
            _uiState.update { it.copy(isGlobalSearching = true, globalSearchHits = emptyList()) }
            val hits = runCatching {
                withContext(Dispatchers.IO) {
                    ApkProToolsEngine.searchInsideApk(apk, overrides.toMap(), deleted, query)
                }
            }.getOrElse { err ->
                _uiState.update { it.copy(isGlobalSearching = false, errorMessage = "Gagal mencari: ${err.message}") }
                return@launch
            }
            _uiState.update {
                it.copy(
                    isGlobalSearching = false,
                    globalSearchHits = hits,
                    statusMessage = if (hits.isEmpty()) "Tidak ada kecocokan untuk \"$query\"." else "${hits.size} kecocokan ditemukan."
                )
            }
        }
    }

    fun clearGlobalSearch() = _uiState.update { it.copy(globalSearchHits = emptyList(), isGlobalSearching = false) }

    fun openCloneDialog() {
        val apk = _uiState.value.apkWorkspaceFile ?: return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { ApkProToolsEngine.readManifestSummary(apk, overrides.toMap()) }
            }.onSuccess { summary ->
                _uiState.update { it.copy(cloneManifestSummary = summary) }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = "Gagal membaca Manifest untuk Clone: ${err.message}") }
            }
        }
    }

    fun dismissCloneDialog() = _uiState.update { it.copy(cloneManifestSummary = null) }

    fun applyApkClone(newPkg: String, newAppName: String?, newVerName: String?, newVerCode: Int?) {
        val apk = _uiState.value.apkWorkspaceFile ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Menerapkan Clone/Identitas APK…", cloneManifestSummary = null) }
            runCatching {
                withContext(Dispatchers.IO) {
                    ApkProToolsEngine.applyApkClone(apk, overrides.toMap(), newPkg, newAppName, newVerName, newVerCode)
                }
            }.onSuccess { updatedMap ->
                updatedMap.forEach { (k, v) -> overrides[k] = v }
                refreshModifiedState("AndroidManifest.xml")
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        statusMessage = "Clone siap ($newPkg). Tekan Quick Build & Sign untuk membangun!"
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false, errorMessage = "Gagal clone APK: ${err.message}") }
            }
        }
    }

    fun openAbiOptimizerDialog() {
        val apk = _uiState.value.apkWorkspaceFile ?: return
        val deleted = _uiState.value.deletedPaths
        viewModelScope.launch {
            val stats = withContext(Dispatchers.IO) {
                ApkProToolsEngine.listNativeAbis(apk, overrides.toMap(), deleted)
            }
            _uiState.update { it.copy(abiStatsList = stats) }
        }
    }

    fun dismissAbiOptimizerDialog() = _uiState.update { it.copy(abiStatsList = null) }

    fun applyAbiCleanup(abisToRemove: Set<String>, stripOldMetaInf: Boolean) {
        val entries = _uiState.value.apkEntries
        val nextDeleted = _uiState.value.deletedPaths.toMutableSet()
        var removedCount = 0
        for (entry in entries) {
            if (abisToRemove.any { abi -> entry.path.startsWith("lib/$abi/") }) {
                if (nextDeleted.add(entry.path)) removedCount++
            }
            if (stripOldMetaInf && entry.path.uppercase().startsWith("META-INF/")) {
                val upper = entry.path.uppercase()
                if (upper.endsWith(".RSA") || upper.endsWith(".DSA") || upper.endsWith(".EC") ||
                    upper.endsWith(".SF") || upper == "META-INF/MANIFEST.MF"
                ) {
                    if (nextDeleted.add(entry.path)) removedCount++
                }
            }
        }
        _uiState.update {
            it.copy(
                deletedPaths = nextDeleted,
                abiStatsList = null,
                statusMessage = "$removedCount file ditandai untuk dibersihkan saat rebuild."
            )
        }
    }

    fun compareWorkspaceWithUri(context: Context, otherApkUri: Uri) {
        val workspaceApk = _uiState.value.apkWorkspaceFile ?: return
        val workspaceName = _uiState.value.apkName ?: "Workspace"
        val deleted = _uiState.value.deletedPaths
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Membandingkan kedua APK…") }
            runCatching {
                val otherName = SafFileHelper.getDisplayName(context, otherApkUri)
                val otherTemp = File(repository.workspaceCacheDir, "cmp_${System.currentTimeMillis()}_${repository.sanitizeFileName(otherName)}")
                withContext(Dispatchers.IO) {
                    SafFileHelper.copyUriToFile(context, otherApkUri, otherTemp)
                    ApkProToolsEngine.compareApks(
                        baseApk = otherTemp,
                        baseName = otherName,
                        targetApk = workspaceApk,
                        targetName = workspaceName,
                        targetOverrides = overrides.toMap(),
                        targetDeleted = deleted
                    ).also { otherTemp.delete() }
                }
            }.onSuccess { report ->
                _uiState.update { it.copy(isBusy = false, diffReport = report) }
            }.onFailure { err ->
                _uiState.update { it.copy(isBusy = false, errorMessage = "Gagal membandingkan APK: ${err.message}") }
            }
        }
    }

    fun dismissDiffReport() = _uiState.update { it.copy(diffReport = null) }
}
