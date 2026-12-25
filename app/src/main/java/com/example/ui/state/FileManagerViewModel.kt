package com.example.ui.state

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.editor.DexPropertyInfo
import com.example.core.editor.DexSmaliEngine
import com.example.core.tools.DiskSummary
import com.example.core.tools.FileHashResult
import com.example.core.tools.FileManagerEngine
import com.example.core.tools.FileOpResult
import com.example.core.tools.FileSortMode
import com.example.core.tools.ManagedFileEntry
import com.example.core.tools.ManagedFileKind
import com.example.core.tools.TextToolsEngine
import com.example.data.KeyForgeRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class PaneSide { LEFT, RIGHT }

sealed class PaneLocation {
    data class LocalDir(val path: String) : PaneLocation()
    data class ArchiveDir(val archivePath: String, val innerPath: String = "") : PaneLocation()
    data class SafDir(val treeUriString: String, val documentId: String?, val displayLabel: String) : PaneLocation()

    fun displayPath(): String = when (this) {
        is LocalDir -> path
        is ArchiveDir -> {
            val base = File(archivePath).name
            if (innerPath.isEmpty()) "$base/" else "$base/${innerPath.trimEnd('/')}/"
        }
        is SafDir -> displayLabel
    }

    fun shortTitle(): String {
        val full = displayPath()
        return if (full.length > 30) "…${full.takeLast(28)}" else full
    }
}

data class FilePaneState(
    val location: PaneLocation,
    val backStack: List<PaneLocation> = emptyList(),
    val forwardStack: List<PaneLocation> = emptyList(),
    val entries: List<ManagedFileEntry> = emptyList(),
    val selectedKeys: Set<String> = emptySet(),
    val sortMode: FileSortMode = FileSortMode.NAME,
    val sortAscending: Boolean = true,
    val searchQuery: String = "",
    val folderCount: Int = 0,
    val fileCount: Int = 0,
    val diskSummary: DiskSummary = DiskSummary(0L, 0L)
) {
    val canGoBack: Boolean get() = backStack.isNotEmpty()
    val canGoForward: Boolean get() = forwardStack.isNotEmpty()
    val canGoUp: Boolean
        get() = when (location) {
            is PaneLocation.LocalDir -> File(location.path).parentFile != null
            is PaneLocation.ArchiveDir -> true
            is PaneLocation.SafDir -> location.documentId != null
        }
}

data class FilePropertiesInfo(
    val entry: ManagedFileEntry,
    val hashes: FileHashResult? = null,
    val isComputingHash: Boolean = false
)

data class FileManagerUiState(
    val left: FilePaneState,
    val right: FilePaneState,
    val activeSide: PaneSide = PaneSide.LEFT,
    val dualPaneEnabledOnPhone: Boolean = true,
    val bookmarks: List<Pair<String, String>> = emptyList(),
    val isBusy: Boolean = false,
    val busyMessage: String = "",
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val propertiesInfo: FilePropertiesInfo? = null,
    val dexPropertyInfo: Pair<String, DexPropertyInfo>? = null
) {
    val activePane: FilePaneState get() = if (activeSide == PaneSide.LEFT) left else right
    val oppositePane: FilePaneState get() = if (activeSide == PaneSide.LEFT) right else left
}

class FileManagerViewModel(
    private val repository: KeyForgeRepository,
    private val appContext: Context
) : ViewModel() {

    private val workspaceRoot: File = FileManagerEngine.getDefaultWorkspaceRoot(appContext)
    private val defaultRightDir: File = File(workspaceRoot, "Extracted").apply { mkdirs() }

    private val _uiState = MutableStateFlow(
        FileManagerUiState(
            left = FilePaneState(location = PaneLocation.LocalDir(workspaceRoot.absolutePath)),
            right = FilePaneState(location = PaneLocation.LocalDir(defaultRightDir.absolutePath)),
            dualPaneEnabledOnPhone = repository.quickSignPrefs.loadDualPaneEnabled(true),
            bookmarks = buildDefaultBookmarks() + repository.quickSignPrefs.loadBookmarks()
        )
    )
    val uiState: StateFlow<FileManagerUiState> = _uiState.asStateFlow()

    init {
        refreshPane(PaneSide.LEFT)
        refreshPane(PaneSide.RIGHT)
    }

    private fun buildDefaultBookmarks(): List<Pair<String, String>> = listOf(
        "Workspace" to workspaceRoot.absolutePath,
        "Projects" to File(workspaceRoot, "Projects").absolutePath,
        "Extracted" to defaultRightDir.absolutePath,
        "Signed" to File(workspaceRoot, "Signed").absolutePath,
        "Splits" to File(workspaceRoot, "Splits").absolutePath
    )

    fun clearFeedback() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun dismissProperties() {
        _uiState.update { it.copy(propertiesInfo = null) }
    }

    fun dismissDexProperty() {
        _uiState.update { it.copy(dexPropertyInfo = null) }
    }

    fun setActiveSide(side: PaneSide) {
        _uiState.update { it.copy(activeSide = side) }
    }

    fun toggleDualPaneOnPhone() {
        val next = !_uiState.value.dualPaneEnabledOnPhone
        repository.quickSignPrefs.saveDualPaneEnabled(next)
        _uiState.update { it.copy(dualPaneEnabledOnPhone = next) }
    }

    fun setSearchQuery(query: String) {
        val side = _uiState.value.activeSide
        updatePane(side) { it.copy(searchQuery = query) }
        refreshPane(side)
    }

    fun setSortMode(mode: FileSortMode) {
        val side = _uiState.value.activeSide
        val pane = _uiState.value.activePane
        val asc = if (pane.sortMode == mode) !pane.sortAscending else true
        updatePane(side) { it.copy(sortMode = mode, sortAscending = asc) }
        refreshPane(side)
    }

    fun toggleSelect(side: PaneSide, entry: ManagedFileEntry) {
        updatePane(side) { pane ->
            val next = pane.selectedKeys.toMutableSet()
            if (!next.add(entry.key)) next.remove(entry.key)
            pane.copy(selectedKeys = next)
        }
    }

    fun selectAll(side: PaneSide) {
        updatePane(side) { pane ->
            val allKeys = pane.entries.map { it.key }.toSet()
            pane.copy(selectedKeys = if (pane.selectedKeys.size == allKeys.size) emptySet() else allKeys)
        }
    }

    fun clearSelection(side: PaneSide) {
        updatePane(side) { it.copy(selectedKeys = emptySet()) }
    }

    fun navigateTo(side: PaneSide, destination: PaneLocation) {
        updatePane(side) { pane ->
            pane.copy(
                location = destination,
                backStack = (pane.backStack + pane.location).takeLast(30),
                forwardStack = emptyList(),
                selectedKeys = emptySet()
            )
        }
        _uiState.update { it.copy(activeSide = side) }
        refreshPane(side)
    }

    fun openSafFolder(context: Context, treeUri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        val label = treeUri.lastPathSegment?.substringAfter(':')?.ifBlank { "SAF Folder" } ?: "SAF Folder"
        navigateTo(
            _uiState.value.activeSide,
            PaneLocation.SafDir(treeUri.toString(), null, "SAF/$label")
        )
    }

    fun importFileToWorkspace(context: Context, uri: Uri, displayName: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Menyalin $displayName…") }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val destDir = currentLocalDir(_uiState.value.activePane) ?: workspaceRoot
                    val dest = File(destDir, FileManagerEngine.sanitizeName(displayName))
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { out -> input.copyTo(out, 32 * 1024) }
                    } ?: throw IllegalStateException("Gagal membaca file.")
                    dest
                }
            }
            _uiState.update {
                if (result.isSuccess) {
                    it.copy(isBusy = false, statusMessage = "Diimpor: ${result.getOrThrow().name}")
                } else {
                    it.copy(isBusy = false, errorMessage = "Gagal impor: ${result.exceptionOrNull()?.message}")
                }
            }
            refreshBoth()
        }
    }

    fun goBack() {
        val side = _uiState.value.activeSide
        val pane = _uiState.value.activePane
        val prev = pane.backStack.lastOrNull() ?: return
        updatePane(side) {
            it.copy(
                location = prev,
                backStack = it.backStack.dropLast(1),
                forwardStack = (it.forwardStack + it.location).takeLast(30),
                selectedKeys = emptySet()
            )
        }
        refreshPane(side)
    }

    fun goForward() {
        val side = _uiState.value.activeSide
        val pane = _uiState.value.activePane
        val next = pane.forwardStack.lastOrNull() ?: return
        updatePane(side) {
            it.copy(
                location = next,
                forwardStack = it.forwardStack.dropLast(1),
                backStack = (it.backStack + it.location).takeLast(30),
                selectedKeys = emptySet()
            )
        }
        refreshPane(side)
    }

    fun goUp() {
        val side = _uiState.value.activeSide
        val pane = _uiState.value.activePane
        when (val loc = pane.location) {
            is PaneLocation.LocalDir -> {
                val parent = File(loc.path).parentFile ?: return
                // Keep browsing safe inside app root & readable directories
                if (!parent.canRead()) {
                    _uiState.update { it.copy(statusMessage = "Sudah berada di folder teratas yang dapat diakses.") }
                    return
                }
                navigateTo(side, PaneLocation.LocalDir(parent.absolutePath))
            }
            is PaneLocation.ArchiveDir -> {
                val trimmed = loc.innerPath.trim('/')
                if (trimmed.isEmpty()) {
                    val parentDir = File(loc.archivePath).parentFile ?: workspaceRoot
                    navigateTo(side, PaneLocation.LocalDir(parentDir.absolutePath))
                } else {
                    val up = trimmed.substringBeforeLast('/', "")
                    val nextInner = if (up.isEmpty()) "" else "$up/"
                    navigateTo(side, PaneLocation.ArchiveDir(loc.archivePath, nextInner))
                }
            }
            is PaneLocation.SafDir -> {
                if (loc.documentId == null) return
                navigateTo(side, PaneLocation.SafDir(loc.treeUriString, null, loc.displayLabel))
            }
        }
    }

    fun syncOppositeToActive() {
        val active = _uiState.value.activePane.location
        val other = if (_uiState.value.activeSide == PaneSide.LEFT) PaneSide.RIGHT else PaneSide.LEFT
        navigateTo(other, active)
        _uiState.update { it.copy(statusMessage = "Panel seberang disinkronkan.") }
    }

    fun refreshBoth() {
        refreshPane(PaneSide.LEFT)
        refreshPane(PaneSide.RIGHT)
    }

    fun refreshPane(side: PaneSide) {
        val pane = if (side == PaneSide.LEFT) _uiState.value.left else _uiState.value.right
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    when (val loc = pane.location) {
                        is PaneLocation.LocalDir -> {
                            val dir = File(loc.path)
                            val list = FileManagerEngine.listLocalDirectory(
                                dir, pane.sortMode, pane.sortAscending, pane.searchQuery
                            )
                            list to FileManagerEngine.getDiskSummary(dir)
                        }
                        is PaneLocation.ArchiveDir -> {
                            val arch = File(loc.archivePath)
                            val list = FileManagerEngine.listArchiveEntries(
                                arch, loc.innerPath, pane.sortMode, pane.sortAscending, pane.searchQuery
                            )
                            list to FileManagerEngine.getDiskSummary(arch.parentFile ?: workspaceRoot)
                        }
                        is PaneLocation.SafDir -> {
                            val list = FileManagerEngine.listSafChildren(
                                appContext, Uri.parse(loc.treeUriString), loc.documentId,
                                pane.sortMode, pane.sortAscending, pane.searchQuery
                            )
                            list to FileManagerEngine.getDiskSummary(workspaceRoot)
                        }
                    }
                }
            }
            loaded.onSuccess { (list, disk) ->
                val folders = list.count { it.isDirectory }
                val files = list.count { !it.isDirectory }
                updatePane(side) {
                    it.copy(entries = list, folderCount = folders, fileCount = files, diskSummary = disk)
                }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = "Gagal memuat: ${err.message}") }
            }
        }
    }

    fun openEntryFolderOrArchive(side: PaneSide, entry: ManagedFileEntry) {
        when {
            entry.isInsideArchive && entry.isDirectory && entry.archiveFilePath != null -> {
                navigateTo(side, PaneLocation.ArchiveDir(entry.archiveFilePath, entry.absolutePath))
            }
            entry.safDocumentUri != null && entry.isDirectory -> {
                val loc = (if (side == PaneSide.LEFT) _uiState.value.left else _uiState.value.right).location
                if (loc is PaneLocation.SafDir) {
                    navigateTo(side, PaneLocation.SafDir(loc.treeUriString, entry.absolutePath, entry.name))
                }
            }
            entry.isDirectory -> {
                navigateTo(side, PaneLocation.LocalDir(entry.absolutePath))
            }
            FileManagerEngine.isArchiveFile(entry.name) && !entry.isInsideArchive && entry.safDocumentUri == null -> {
                navigateTo(side, PaneLocation.ArchiveDir(entry.absolutePath, ""))
            }
        }
    }

    fun resolveEntryToLocalFile(entry: ManagedFileEntry, onReady: (File) -> Unit) {
        if (!entry.isInsideArchive && entry.safDocumentUri == null) {
            onReady(File(entry.absolutePath))
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Menyiapkan ${entry.name}…") }
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val tempDir = File(repository.workspaceCacheDir, "fm_temp").apply { mkdirs() }
                    when {
                        entry.isInsideArchive && entry.archiveFilePath != null -> {
                            FileManagerEngine.extractArchiveEntryToFile(File(entry.archiveFilePath), entry.absolutePath, tempDir)
                        }
                        entry.safDocumentUri != null -> {
                            FileManagerEngine.copySafEntryToLocal(appContext, Uri.parse(entry.safDocumentUri), entry.name, tempDir)
                        }
                        else -> File(entry.absolutePath)
                    }
                }
            }
            _uiState.update { it.copy(isBusy = false) }
            res.onSuccess(onReady)
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
        }
    }

    fun addBookmark(entry: ManagedFileEntry) {
        val target = if (entry.isDirectory) entry.absolutePath else (File(entry.absolutePath).parent ?: return)
        if (entry.isInsideArchive || entry.safDocumentUri != null) {
            _uiState.update { it.copy(statusMessage = "Bookmark saat ini hanya mendukung folder lokal.") }
            return
        }
        val custom = repository.quickSignPrefs.loadBookmarks().toMutableList()
        if (custom.none { it.second == target }) {
            custom.add(entry.name to target)
            repository.quickSignPrefs.saveBookmarks(custom)
            _uiState.update {
                it.copy(
                    bookmarks = buildDefaultBookmarks() + custom,
                    statusMessage = "Bookmark ditambahkan: ${entry.name}"
                )
            }
        } else {
            _uiState.update { it.copy(statusMessage = "Bookmark sudah ada.") }
        }
    }

    fun createFolder(name: String) = runLocalOp("Membuat folder…") {
        val dir = currentLocalDir(_uiState.value.activePane)
            ?: return@runLocalOp FileOpResult.Error("Buka folder lokal terlebih dahulu.")
        FileManagerEngine.createFolder(dir, name)
    }

    fun createFile(name: String) = runLocalOp("Membuat file…") {
        val dir = currentLocalDir(_uiState.value.activePane)
            ?: return@runLocalOp FileOpResult.Error("Buka folder lokal terlebih dahulu.")
        FileManagerEngine.createEmptyFile(dir, name)
    }

    fun renameEntry(entry: ManagedFileEntry, newName: String) = runLocalOp("Mengganti nama…") {
        if (entry.isInsideArchive || entry.safDocumentUri != null) {
            return@runLocalOp FileOpResult.Error("Ganti nama langsung hanya tersedia untuk folder lokal.")
        }
        FileManagerEngine.renameFile(File(entry.absolutePath), newName)
    }

    fun deleteEntries(entries: List<ManagedFileEntry>) = runLocalOp("Menghapus…") {
        var deleted = 0
        for (e in entries) {
            if (e.isInsideArchive || e.safDocumentUri != null) continue
            val r = FileManagerEngine.deleteFileRecursive(File(e.absolutePath))
            if (r is FileOpResult.Success) deleted++
        }
        clearSelection(_uiState.value.activeSide)
        if (deleted > 0) FileOpResult.Success(deleted, "$deleted item dihapus.")
        else FileOpResult.Error("Tidak ada file lokal yang bisa dihapus.")
    }

    fun copyOrMoveToOpposite(entries: List<ManagedFileEntry>, move: Boolean) =
        runLocalOp(if (move) "Memindahkan ke panel seberang…" else "Menyalin ke panel seberang…") {
            val destDir = currentLocalDir(_uiState.value.oppositePane)
                ?: return@runLocalOp FileOpResult.Error("Panel tujuan harus berupa folder lokal.")
            var count = 0
            for (e in entries) {
                if (e.isInsideArchive && e.archiveFilePath != null) {
                    FileManagerEngine.extractArchiveEntryToFile(File(e.archiveFilePath), e.absolutePath, destDir)
                    count++
                } else if (e.safDocumentUri != null) {
                    FileManagerEngine.copySafEntryToLocal(appContext, Uri.parse(e.safDocumentUri), e.name, destDir)
                    count++
                } else {
                    val res = if (move) {
                        FileManagerEngine.moveFileOrDir(File(e.absolutePath), destDir)
                    } else {
                        FileManagerEngine.copyFileOrDir(File(e.absolutePath), destDir)
                    }
                    if (res is FileOpResult.Success) count++
                }
            }
            clearSelection(_uiState.value.activeSide)
            if (count > 0) {
                FileOpResult.Success(count, "$count item ${if (move) "dipindahkan" else "disalin"} ke ${destDir.name}.")
            } else {
                FileOpResult.Error("Tidak ada item yang diproses.")
            }
        }

    fun compressEntries(entries: List<ManagedFileEntry>, zipName: String) = runLocalOp("Mengompres ZIP…") {
        val dir = currentLocalDir(_uiState.value.activePane) ?: workspaceRoot
        val cleanName = if (zipName.endsWith(".zip", ignoreCase = true)) zipName else "$zipName.zip"
        val sources = entries.filter { !it.isInsideArchive && it.safDocumentUri == null }.map { File(it.absolutePath) }
        if (sources.isEmpty()) return@runLocalOp FileOpResult.Error("Pilih file lokal untuk dikompres.")
        FileManagerEngine.compressToZip(sources, File(dir, FileManagerEngine.sanitizeName(cleanName)))
    }

    fun extractArchive(entry: ManagedFileEntry, toOppositePane: Boolean) = runLocalOp("Mengekstrak arsip…") {
        val arch = File(entry.absolutePath)
        val baseDest = if (toOppositePane) {
            currentLocalDir(_uiState.value.oppositePane) ?: defaultRightDir
        } else {
            val parent = arch.parentFile ?: defaultRightDir
            File(parent, arch.nameWithoutExtension)
        }
        FileManagerEngine.extractZip(arch, baseDest)
    }

    fun splitFile(entry: ManagedFileEntry, chunkMb: Int) = runLocalOp("Memecah file…") {
        val chunkBytes = chunkMb.coerceAtLeast(1) * 1024L * 1024L
        FileManagerEngine.splitFile(File(entry.absolutePath), chunkBytes)
    }

    fun mergeSelectedFiles(entries: List<ManagedFileEntry>, outputName: String) = runLocalOp("Menggabung file…") {
        val dir = currentLocalDir(_uiState.value.activePane) ?: workspaceRoot
        val files = entries.filter { !it.isDirectory && !it.isInsideArchive && it.safDocumentUri == null }
            .map { File(it.absolutePath) }
        FileManagerEngine.mergePartFiles(files, File(dir, FileManagerEngine.sanitizeName(outputName)))
    }

    fun encryptFile(entry: ManagedFileEntry, password: String) = runLocalOp("Mengenkripsi AES-256-GCM…") {
        val src = File(entry.absolutePath)
        val dest = File(src.parentFile ?: workspaceRoot, "${src.name}.kfenc")
        FileManagerEngine.encryptFileAes(src, dest, password.toCharArray())
    }

    fun decryptFile(entry: ManagedFileEntry, password: String) = runLocalOp("Mendekripsi AES-256-GCM…") {
        val src = File(entry.absolutePath)
        val outName = if (src.name.endsWith(".kfenc")) src.name.removeSuffix(".kfenc") else "${src.name}.dec"
        val dest = File(src.parentFile ?: workspaceRoot, outName)
        FileManagerEngine.decryptFileAes(src, dest, password.toCharArray())
    }

    fun swapSelectedNames(entries: List<ManagedFileEntry>) = runLocalOp("Menukar nama file…") {
        val local = entries.filter { !it.isInsideArchive && it.safDocumentUri == null }
        if (local.size != 2) return@runLocalOp FileOpResult.Error("Pilih tepat 2 file lokal untuk menukar nama.")
        FileManagerEngine.swapFileNames(File(local[0].absolutePath), File(local[1].absolutePath))
    }

    fun exportCurrentList(asCsv: Boolean) = runLocalOp("Mengekspor daftar file…") {
        val pane = _uiState.value.activePane
        val dir = currentLocalDir(pane) ?: workspaceRoot
        val ext = if (asCsv) "csv" else "txt"
        val out = File(dir, "file_list_${System.currentTimeMillis()}.$ext")
        FileManagerEngine.exportFileList(pane.entries, out, asCsv)
    }

    fun showProperties(entry: ManagedFileEntry) {
        _uiState.update { it.copy(propertiesInfo = FilePropertiesInfo(entry, isComputingHash = !entry.isDirectory)) }
        if (entry.isDirectory) return
        viewModelScope.launch {
            val hashes = withContext(Dispatchers.IO) {
                runCatching {
                    when {
                        entry.isInsideArchive && entry.archiveFilePath != null -> {
                            val bytes = FileManagerEngine.readArchiveEntryBytes(File(entry.archiveFilePath), entry.absolutePath)
                            TextToolsEngine.computeByteHashes(bytes)
                        }
                        entry.safDocumentUri != null -> {
                            appContext.contentResolver.openInputStream(Uri.parse(entry.safDocumentUri))?.use {
                                TextToolsEngine.computeByteHashes(it.readBytes())
                            }
                        }
                        else -> TextToolsEngine.computeFileHashes(File(entry.absolutePath))
                    }
                }.getOrNull()
            }
            _uiState.update { state ->
                if (state.propertiesInfo?.entry?.key == entry.key) {
                    state.copy(propertiesInfo = state.propertiesInfo.copy(hashes = hashes, isComputingHash = false))
                } else state
            }
        }
    }

    fun inspectDex(entry: ManagedFileEntry) {
        resolveEntryToLocalFile(entry) { file ->
            viewModelScope.launch {
                val info = withContext(Dispatchers.IO) {
                    runCatching { DexSmaliEngine.inspectDexProperty(file.readBytes()) }
                }
                info.onSuccess { prop ->
                    _uiState.update { it.copy(dexPropertyInfo = entry.name to prop) }
                }.onFailure { err ->
                    _uiState.update { it.copy(errorMessage = "Gagal baca DEX: ${err.message}") }
                }
            }
        }
    }

    fun repairDexHeader(entry: ManagedFileEntry) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Memperbaiki header DEX…") }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (entry.isInsideArchive && entry.archiveFilePath != null) {
                        val bytes = FileManagerEngine.readArchiveEntryBytes(File(entry.archiveFilePath), entry.absolutePath)
                        val repaired = DexSmaliEngine.repairDexHeader(bytes)
                        val outDir = currentLocalDir(_uiState.value.oppositePane) ?: workspaceRoot
                        val outFile = File(outDir, "repaired_${entry.name}")
                        outFile.writeBytes(repaired)
                        outFile
                    } else {
                        val f = File(entry.absolutePath)
                        val repaired = DexSmaliEngine.repairDexHeader(f.readBytes())
                        f.writeBytes(repaired)
                        f
                    }
                }
            }
            _uiState.update {
                if (result.isSuccess) {
                    it.copy(isBusy = false, statusMessage = "Header DEX diperbaiki (checksum & SHA-1): ${result.getOrThrow().name}")
                } else {
                    it.copy(isBusy = false, errorMessage = "Gagal repair DEX: ${result.exceptionOrNull()?.message}")
                }
            }
            refreshBoth()
        }
    }

    fun exportDex2Smali(entry: ManagedFileEntry) {
        resolveEntryToLocalFile(entry) { dexFile ->
            viewModelScope.launch {
                _uiState.update { it.copy(isBusy = true, busyMessage = "Dex2Smali sedang mengekspor…") }
                val res = withContext(Dispatchers.IO) {
                    val destDir = currentLocalDir(_uiState.value.oppositePane) ?: defaultRightDir
                    val outZip = File(destDir, "${dexFile.nameWithoutExtension}_smali.zip")
                    DexSmaliEngine.exportDexToSmaliZip(dexFile.readBytes(), outZip)
                }
                _uiState.update {
                    when (res) {
                        is FileOpResult.Success -> it.copy(isBusy = false, statusMessage = res.message)
                        is FileOpResult.Error -> it.copy(isBusy = false, errorMessage = res.message)
                    }
                }
                refreshBoth()
            }
        }
    }

    private fun currentLocalDir(pane: FilePaneState): File? = when (val loc = pane.location) {
        is PaneLocation.LocalDir -> File(loc.path).takeIf { it.isDirectory }
        is PaneLocation.ArchiveDir -> File(loc.archivePath).parentFile
        is PaneLocation.SafDir -> null
    }

    private fun updatePane(side: PaneSide, transform: (FilePaneState) -> FilePaneState) {
        _uiState.update { state ->
            if (side == PaneSide.LEFT) state.copy(left = transform(state.left))
            else state.copy(right = transform(state.right))
        }
    }

    private fun runLocalOp(busyMsg: String, block: () -> FileOpResult<*>) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = busyMsg) }
            val result = withContext(Dispatchers.IO) { block() }
            _uiState.update {
                when (result) {
                    is FileOpResult.Success -> it.copy(isBusy = false, statusMessage = result.message)
                    is FileOpResult.Error -> it.copy(isBusy = false, errorMessage = result.message)
                }
            }
            refreshBoth()
        }
    }
}
