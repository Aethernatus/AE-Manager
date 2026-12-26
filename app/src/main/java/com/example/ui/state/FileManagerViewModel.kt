package com.example.ui.state

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.editor.DexPropertyInfo
import com.example.core.editor.DexSmaliEngine
import com.example.core.installer.ApkInstallerEngine
import com.example.core.installer.InstallStartResult
import com.example.core.privileged.RootShellEngine
import com.example.core.privileged.ShizukuManager
import com.example.core.privileged.ShizukuStatus
import com.example.core.privileged.StorageAccessMode
import com.example.core.privileged.StoragePermissionHelper
import com.example.core.tools.ArchiveCreateOptions
import com.example.core.tools.ArchiveProEngine
import com.example.core.tools.BatchRenameEngine
import com.example.core.tools.DiskSummary
import com.example.core.tools.ExtendedArchiveEngine
import com.example.core.tools.FileHashResult
import com.example.core.tools.FileManagerEngine
import com.example.core.tools.FileOpResult
import com.example.core.tools.FileSortMode
import com.example.core.tools.ManagedFileEntry
import com.example.core.tools.ManagedFileKind
import com.example.core.tools.MediaCategory
import com.example.core.tools.RecycleBinEngine
import com.example.core.tools.RenameUndoEntry
import com.example.core.tools.RenamePreviewItem
import com.example.core.tools.StorageCleanerEngine
import com.example.core.tools.TextToolsEngine
import com.example.core.tools.TransferQueueManager
import com.example.core.tools.formatCompactBytes
import com.example.core.network.RemoteFileEngine
import com.example.core.network.RemoteProfile
import com.example.core.network.RemoteProfileStore
import com.example.core.network.RemoteProtocol
import com.example.data.KeyForgeRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

enum class PaneSide { LEFT, RIGHT }

sealed class PaneLocation {
    data class LocalDir(val path: String) : PaneLocation()
    data class ArchiveDir(val archivePath: String, val innerPath: String = "") : PaneLocation()
    data class SafDir(val treeUriString: String, val documentId: String?, val displayLabel: String) : PaneLocation()
    data class PrivilegedDir(val path: String, val mode: StorageAccessMode) : PaneLocation()
    data class RemoteDir(
        val profileId: String,
        val profileLabel: String,
        val protocol: RemoteProtocol,
        val remotePath: String = "/"
    ) : PaneLocation()

    fun displayPath(): String = when (this) {
        is LocalDir -> path
        is ArchiveDir -> {
            val base = File(archivePath).name
            if (innerPath.isEmpty()) "$base/" else "$base/${innerPath.trimEnd('/')}/"
        }
        is SafDir -> displayLabel
        is PrivilegedDir -> "[${mode.label.uppercase(Locale.ROOT)}] $path"
        is RemoteDir -> "[${protocol.name}] $profileLabel:$remotePath"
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
            is PaneLocation.PrivilegedDir -> StoragePermissionHelper.getParentPath(location.path) != null
            is PaneLocation.RemoteDir -> location.remotePath.trimEnd('/').isNotEmpty() && location.remotePath != "/"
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
    val dexPropertyInfo: Pair<String, DexPropertyInfo>? = null,
    val hasAllFilesAccess: Boolean = false,
    val canInstallPackages: Boolean = false,
    val shizukuStatus: ShizukuStatus = ShizukuStatus.NOT_RUNNING,
    val rootAvailable: Boolean? = null,
    val restrictedHintPath: String? = null,
    val pendingPermissionIntent: Intent? = null,
    val recycleBinEnabled: Boolean = true,
    val archivePasswordNeededFor: ManagedFileEntry? = null,
    val showHiddenFiles: Boolean = false,
    val viewMode: String = "LIST",
    val activeCategoryFilter: MediaCategory = MediaCategory.ALL,
    val recentFolders: List<String> = emptyList(),
    val openWithAssociations: Map<String, String> = emptyMap(),
    val leftTabs: List<PaneLocation> = emptyList(),
    val activeLeftTabIndex: Int = 0,
    val rightTabs: List<PaneLocation> = emptyList(),
    val activeRightTabIndex: Int = 0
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
    private val recycleBinEngine = RecycleBinEngine(File(appContext.filesDir, "ae_recycle_bin"))
    private val remoteStore = RemoteProfileStore(appContext)
    private val archivePasswords = HashMap<String, CharArray>()

    private val _uiState = MutableStateFlow(
        FileManagerUiState(
            left = FilePaneState(location = PaneLocation.LocalDir(workspaceRoot.absolutePath)),
            right = FilePaneState(location = PaneLocation.LocalDir(defaultRightDir.absolutePath)),
            dualPaneEnabledOnPhone = repository.quickSignPrefs.loadDualPaneEnabled(true),
            bookmarks = buildDefaultBookmarks() + repository.quickSignPrefs.loadBookmarks(),
            hasAllFilesAccess = StoragePermissionHelper.hasAllFilesAccess(appContext),
            canInstallPackages = ApkInstallerEngine.canRequestPackageInstalls(appContext),
            recycleBinEnabled = repository.quickSignPrefs.loadRecycleBinEnabled(true),
            showHiddenFiles = repository.quickSignPrefs.loadShowHiddenFiles(false),
            viewMode = repository.quickSignPrefs.loadViewMode("LIST"),
            recentFolders = repository.quickSignPrefs.loadRecentFolders(),
            openWithAssociations = repository.quickSignPrefs.loadOpenWithAssociations(),
            leftTabs = listOf(PaneLocation.LocalDir(workspaceRoot.absolutePath)),
            rightTabs = listOf(PaneLocation.LocalDir(defaultRightDir.absolutePath))
        )
    )
    val uiState: StateFlow<FileManagerUiState> = _uiState.asStateFlow()

    init {
        ShizukuManager.init(appContext)
        viewModelScope.launch {
            ShizukuManager.status.collect { st ->
                val prev = _uiState.value.shizukuStatus
                _uiState.update { it.copy(shizukuStatus = st) }
                if (st == ShizukuStatus.READY && prev != ShizukuStatus.READY) {
                    if (_uiState.value.left.location.let { it is PaneLocation.PrivilegedDir && it.mode == StorageAccessMode.SHIZUKU }) {
                        refreshPane(PaneSide.LEFT)
                    }
                    if (_uiState.value.right.location.let { it is PaneLocation.PrivilegedDir && it.mode == StorageAccessMode.SHIZUKU }) {
                        refreshPane(PaneSide.RIGHT)
                    }
                }
            }
        }
        viewModelScope.launch {
            ApkInstallerEngine.events.collect { event ->
                _uiState.update {
                    if (event.success) it.copy(statusMessage = event.message)
                    else it.copy(errorMessage = event.message)
                }
            }
        }
        refreshPermissions()
        refreshPane(PaneSide.LEFT)
        refreshPane(PaneSide.RIGHT)
    }

    private fun buildDefaultBookmarks(): List<Pair<String, String>> {
        val extRoot = StoragePermissionHelper.getExternalStorageRootPath()
        return listOf(
            "Internal Storage" to extRoot,
            "Download" to "$extRoot/Download",
            "Android/data" to "$extRoot/Android/data",
            "Android/obb" to "$extRoot/Android/obb",
            "Workspace" to workspaceRoot.absolutePath,
            "Extracted" to defaultRightDir.absolutePath,
            "Signed" to File(workspaceRoot, "Signed").absolutePath,
            "Splits" to File(workspaceRoot, "Splits").absolutePath
        )
    }

    fun consumePendingPermissionIntent() {
        _uiState.update { it.copy(pendingPermissionIntent = null) }
    }

    fun dismissRestrictedHint() {
        _uiState.update { it.copy(restrictedHintPath = null) }
    }

    fun refreshPermissions() {
        val shizuku = ShizukuManager.refreshStatus()
        _uiState.update {
            it.copy(
                hasAllFilesAccess = StoragePermissionHelper.hasAllFilesAccess(appContext),
                canInstallPackages = ApkInstallerEngine.canRequestPackageInstalls(appContext),
                shizukuStatus = shizuku
            )
        }
    }

    fun requestShizukuAccess() {
        val res = ShizukuManager.requestPermissionOrConnect()
        _uiState.update {
            when (res) {
                is FileOpResult.Success -> it.copy(statusMessage = res.message, shizukuStatus = ShizukuManager.status.value)
                is FileOpResult.Error -> it.copy(errorMessage = res.message, shizukuStatus = ShizukuManager.status.value)
            }
        }
    }

    fun checkRootAccess(onGranted: (() -> Unit)? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Memeriksa akses Root (su)…") }
            val res = withContext(Dispatchers.IO) { RootShellEngine.checkRootAccess() }
            _uiState.update {
                when (res) {
                    is FileOpResult.Success -> it.copy(isBusy = false, rootAvailable = true, statusMessage = res.message)
                    is FileOpResult.Error -> it.copy(isBusy = false, rootAvailable = false, errorMessage = res.message)
                }
            }
            if (res is FileOpResult.Success) onGranted?.invoke()
        }
    }

    fun openSmartPath(side: PaneSide, path: String) {
        val norm = path.replace('\\', '/')
        if (StoragePermissionHelper.isSystemRootPath(norm)) {
            openWithAccessMode(path, StorageAccessMode.ROOT, side)
            return
        }
        val canDirectRead = File(norm).let { it.exists() && it.canRead() && !StoragePermissionHelper.isRestrictedAndroidDataPath(norm) }
        if (StoragePermissionHelper.isRestrictedAndroidDataPath(norm)) {
            when {
                _uiState.value.shizukuStatus == ShizukuStatus.READY -> {
                    openWithAccessMode(norm, StorageAccessMode.SHIZUKU, side)
                    return
                }
                _uiState.value.rootAvailable == true -> {
                    openWithAccessMode(norm, StorageAccessMode.ROOT, side)
                    return
                }
                else -> {
                    _uiState.update { it.copy(restrictedHintPath = norm) }
                    navigateTo(side, PaneLocation.LocalDir(norm))
                    return
                }
            }
        }
        if (!canDirectRead && !StoragePermissionHelper.hasAllFilesAccess(appContext)) {
            _uiState.update {
                it.copy(
                    statusMessage = "Aktifkan 'Akses Semua File' untuk membuka penyimpanan perangkat."
                )
            }
        }
        navigateTo(side, PaneLocation.LocalDir(norm))
    }

    fun openWithAccessMode(path: String, mode: StorageAccessMode, side: PaneSide = _uiState.value.activeSide) {
        when (mode) {
            StorageAccessMode.STANDARD -> {
                _uiState.update { it.copy(restrictedHintPath = null) }
                navigateTo(side, PaneLocation.LocalDir(path))
            }
            StorageAccessMode.SHIZUKU -> {
                val status = ShizukuManager.refreshStatus()
                if (status != ShizukuStatus.READY) {
                    val res = ShizukuManager.requestPermissionOrConnect()
                    if (res is FileOpResult.Error) {
                        _uiState.update { it.copy(errorMessage = res.message, shizukuStatus = ShizukuManager.status.value) }
                        return
                    }
                    _uiState.update { it.copy(statusMessage = "Menghubungkan ke Shizuku…", restrictedHintPath = null) }
                } else {
                    _uiState.update { it.copy(restrictedHintPath = null) }
                }
                navigateTo(side, PaneLocation.PrivilegedDir(path, StorageAccessMode.SHIZUKU))
            }
            StorageAccessMode.ROOT -> {
                if (_uiState.value.rootAvailable == true) {
                    _uiState.update { it.copy(restrictedHintPath = null) }
                    navigateTo(side, PaneLocation.PrivilegedDir(path, StorageAccessMode.ROOT))
                } else {
                    checkRootAccess {
                        _uiState.update { it.copy(restrictedHintPath = null) }
                        navigateTo(side, PaneLocation.PrivilegedDir(path, StorageAccessMode.ROOT))
                    }
                }
            }
        }
    }

    fun installPackageEntry(entry: ManagedFileEntry) {
        resolveEntryToLocalFile(entry) { localFile ->
            viewModelScope.launch {
                _uiState.update { it.copy(isBusy = true, busyMessage = "Menyiapkan installer ${entry.name}…") }
                val res = withContext(Dispatchers.IO) {
                    ApkInstallerEngine.installPackageFile(appContext, localFile)
                }
                _uiState.update { state ->
                    when (res) {
                        is InstallStartResult.Started -> state.copy(
                            isBusy = false,
                            statusMessage = "Membuka dialog install (${res.partCount} paket): ${res.label}"
                        )
                        is InstallStartResult.PermissionNeeded -> state.copy(
                            isBusy = false,
                            pendingPermissionIntent = res.settingsIntent,
                            statusMessage = "Aktifkan izin 'Install aplikasi tidak dikenal' terlebih dahulu."
                        )
                        is InstallStartResult.Error -> state.copy(
                            isBusy = false,
                            errorMessage = res.message
                        )
                    }
                }
            }
        }
    }

    fun chmodEntry(entry: ManagedFileEntry, octalMode: String) = runLocalOp("Mengubah izin (chmod)…") {
        if (entry.accessMode != StorageAccessMode.ROOT) {
            return@runLocalOp FileOpResult.Error("chmod hanya tersedia di mode Root.")
        }
        RootShellEngine.chmod(entry.absolutePath, octalMode)
    }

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

    fun toggleRecycleBinEnabled() {
        val next = !_uiState.value.recycleBinEnabled
        repository.quickSignPrefs.saveRecycleBinEnabled(next)
        _uiState.update {
            it.copy(
                recycleBinEnabled = next,
                statusMessage = if (next) "Recycle Bin (Sampah) diaktifkan." else "Recycle Bin dimatikan — hapus bersifat permanen."
            )
        }
    }

    fun dismissArchivePasswordPrompt() {
        _uiState.update { it.copy(archivePasswordNeededFor = null) }
    }

    fun cacheAndOpenArchiveWithPassword(entry: ManagedFileEntry, password: CharArray) {
        archivePasswords[entry.absolutePath] = password.copyOf()
        _uiState.update { it.copy(archivePasswordNeededFor = null) }
        navigateTo(_uiState.value.activeSide, PaneLocation.ArchiveDir(entry.absolutePath, ""))
    }

    fun openFolderDirectly(path: String) {
        val side = _uiState.value.activeSide
        openSmartPath(side, path)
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
        _uiState.update { state ->
            val updatedRecent = if (destination is PaneLocation.LocalDir) {
                repository.quickSignPrefs.pushRecentFolder(destination.path)
                repository.quickSignPrefs.loadRecentFolders()
            } else state.recentFolders
            if (side == PaneSide.LEFT) {
                val tabs = state.leftTabs.toMutableList()
                val idx = state.activeLeftTabIndex.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
                if (tabs.isEmpty()) tabs.add(destination) else tabs[idx] = destination
                state.copy(activeSide = side, leftTabs = tabs, activeLeftTabIndex = idx, recentFolders = updatedRecent)
            } else {
                val tabs = state.rightTabs.toMutableList()
                val idx = state.activeRightTabIndex.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
                if (tabs.isEmpty()) tabs.add(destination) else tabs[idx] = destination
                state.copy(activeSide = side, rightTabs = tabs, activeRightTabIndex = idx, recentFolders = updatedRecent)
            }
        }
        refreshPane(side)
    }

    fun openRemoteProfile(profile: RemoteProfile, side: PaneSide = _uiState.value.activeSide) {
        navigateTo(
            side,
            PaneLocation.RemoteDir(
                profileId = profile.id,
                profileLabel = profile.label,
                protocol = profile.protocol,
                remotePath = profile.basePath.ifBlank { "/" }
            )
        )
    }

    fun addTab(side: PaneSide) {
        val currentLoc = if (side == PaneSide.LEFT) _uiState.value.left.location else _uiState.value.right.location
        _uiState.update { state ->
            if (side == PaneSide.LEFT) {
                val tabs = (state.leftTabs + currentLoc).take(6)
                state.copy(leftTabs = tabs, activeLeftTabIndex = tabs.lastIndex, activeSide = side)
            } else {
                val tabs = (state.rightTabs + currentLoc).take(6)
                state.copy(rightTabs = tabs, activeRightTabIndex = tabs.lastIndex, activeSide = side)
            }
        }
    }

    fun switchTab(side: PaneSide, index: Int) {
        val tabs = if (side == PaneSide.LEFT) _uiState.value.leftTabs else _uiState.value.rightTabs
        val target = tabs.getOrNull(index) ?: return
        _uiState.update { state ->
            if (side == PaneSide.LEFT) state.copy(activeLeftTabIndex = index, activeSide = side)
            else state.copy(activeRightTabIndex = index, activeSide = side)
        }
        updatePane(side) { it.copy(location = target, selectedKeys = emptySet()) }
        refreshPane(side)
    }

    fun closeTab(side: PaneSide, index: Int) {
        val tabs = (if (side == PaneSide.LEFT) _uiState.value.leftTabs else _uiState.value.rightTabs).toMutableList()
        if (tabs.size <= 1 || index !in tabs.indices) return
        tabs.removeAt(index)
        val newIdx = index.coerceAtMost(tabs.lastIndex)
        _uiState.update { state ->
            if (side == PaneSide.LEFT) state.copy(leftTabs = tabs, activeLeftTabIndex = newIdx)
            else state.copy(rightTabs = tabs, activeRightTabIndex = newIdx)
        }
        updatePane(side) { it.copy(location = tabs[newIdx], selectedKeys = emptySet()) }
        refreshPane(side)
    }

    fun toggleShowHiddenFiles() {
        val next = !_uiState.value.showHiddenFiles
        repository.quickSignPrefs.saveShowHiddenFiles(next)
        _uiState.update {
            it.copy(
                showHiddenFiles = next,
                statusMessage = if (next) "File tersembunyi ditampilkan." else "File tersembunyi disembunyikan."
            )
        }
        refreshBoth()
    }

    fun toggleViewMode() {
        val next = if (_uiState.value.viewMode == "GRID") "LIST" else "GRID"
        repository.quickSignPrefs.saveViewMode(next)
        _uiState.update { it.copy(viewMode = next) }
    }

    fun setCategoryFilter(category: MediaCategory) {
        _uiState.update { it.copy(activeCategoryFilter = category) }
        refreshBoth()
    }

    fun reloadPreferences() {
        _uiState.update {
            it.copy(
                bookmarks = buildDefaultBookmarks() + repository.quickSignPrefs.loadBookmarks(),
                showHiddenFiles = repository.quickSignPrefs.loadShowHiddenFiles(false),
                viewMode = repository.quickSignPrefs.loadViewMode("LIST"),
                recentFolders = repository.quickSignPrefs.loadRecentFolders(),
                openWithAssociations = repository.quickSignPrefs.loadOpenWithAssociations()
            )
        }
        refreshBoth()
    }

    fun setOpenWithAssociation(ext: String, target: String) {
        repository.quickSignPrefs.setOpenWithAssociation(ext, target)
        _uiState.update {
            it.copy(
                openWithAssociations = repository.quickSignPrefs.loadOpenWithAssociations(),
                statusMessage = "Asosiasi default .$ext disimpan."
            )
        }
    }

    fun clearOpenWithAssociation(ext: String) {
        repository.quickSignPrefs.removeOpenWithAssociation(ext)
        _uiState.update {
            it.copy(
                openWithAssociations = repository.quickSignPrefs.loadOpenWithAssociations(),
                statusMessage = "Asosiasi default .$ext direset."
            )
        }
    }

    fun selectByPattern(side: PaneSide, wildcardPattern: String) {
        val regexStr = "^" + wildcardPattern.trim()
            .replace(".", "\\.")
            .replace("*", ".*")
            .replace("?", ".") + "$"
        val regex = runCatching { Regex(regexStr, RegexOption.IGNORE_CASE) }.getOrNull() ?: return
        updatePane(side) { pane ->
            val matched = pane.entries.filter { regex.matches(it.name) }.map { it.key }.toSet()
            pane.copy(selectedKeys = matched)
        }
    }

    fun invertSelection(side: PaneSide) {
        updatePane(side) { pane ->
            val all = pane.entries.map { it.key }.toSet()
            pane.copy(selectedKeys = all - pane.selectedKeys)
        }
    }

    fun toggleNoMedia() = runLocalOp("Memperbarui .nomedia…") {
        val dir = currentLocalDir(_uiState.value.activePane)
            ?: return@runLocalOp FileOpResult.Error("Hanya berlaku di folder lokal.")
        val nomedia = File(dir, ".nomedia")
        if (nomedia.exists()) {
            if (nomedia.delete()) FileOpResult.Success(Unit, ".nomedia dihapus — media akan tampil di galeri.")
            else FileOpResult.Error("Gagal menghapus .nomedia.")
        } else {
            runCatching { nomedia.createNewFile() }.fold(
                onSuccess = { FileOpResult.Success(Unit, ".nomedia dibuat — folder disembunyikan dari galeri.") },
                onFailure = { FileOpResult.Error("Gagal membuat .nomedia: ${it.message}") }
            )
        }
    }

    fun setEntryTimestamp(entry: ManagedFileEntry, millis: Long) = runLocalOp("Mengubah waktu file…") {
        if (entry.accessMode != StorageAccessMode.STANDARD || entry.isInsideArchive || entry.safDocumentUri != null) {
            return@runLocalOp FileOpResult.Error("Ubah waktu hanya berlaku untuk file lokal standar.")
        }
        val f = File(entry.absolutePath)
        if (f.setLastModified(millis)) FileOpResult.Success(Unit, "Waktu ${entry.name} diperbarui.")
        else FileOpResult.Error("Sistem menolak perubahan waktu file.")
    }

    fun calculateFolderSize(entry: ManagedFileEntry) {
        if (!entry.isDirectory || entry.accessMode != StorageAccessMode.STANDARD || entry.isInsideArchive) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Menghitung ukuran ${entry.name}…") }
            val result = withContext(Dispatchers.IO) {
                var total = 0L
                var count = 0
                val root = File(entry.absolutePath)
                root.walkTopDown().forEach { f ->
                    if (f.isFile) {
                        total += f.length().coerceAtLeast(0L)
                        count++
                    }
                }
                total to count
            }
            _uiState.update {
                it.copy(
                    isBusy = false,
                    statusMessage = "${entry.name}: ${formatCompactBytes(result.first)} (${result.second} file)"
                )
            }
        }
    }

    fun undoLastBatchRename() = runLocalOp("Membatalkan Multi-Rename…") {
        TransferQueueManager.undoLastRename().fold(
            onSuccess = { n -> FileOpResult.Success(n, "$n file dikembalikan ke nama awal.") },
            onFailure = { e -> FileOpResult.Error(e.message ?: "Gagal undo Multi-Rename.") }
        )
    }

    fun createRootSymlink(targetPath: String, linkName: String) = runLocalOp("Membuat symlink (Root)…") {
        val loc = _uiState.value.activePane.location
        if (loc !is PaneLocation.PrivilegedDir || loc.mode != StorageAccessMode.ROOT) {
            return@runLocalOp FileOpResult.Error("Symlink memerlukan panel Root aktif.")
        }
        val linkPath = "${loc.path.trimEnd('/')}/$linkName"
        RootShellEngine.createSymlink(targetPath, linkPath)
    }

    fun remountPartitionRw(mountPoint: String) = runLocalOp("Remount R/W $mountPoint…") {
        RootShellEngine.remountRw(mountPoint)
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
            is PaneLocation.PrivilegedDir -> {
                val parent = StoragePermissionHelper.getParentPath(loc.path) ?: return
                navigateTo(side, PaneLocation.PrivilegedDir(parent, loc.mode))
            }
            is PaneLocation.RemoteDir -> {
                val trimmed = loc.remotePath.trimEnd('/')
                if (trimmed.isEmpty() || trimmed == "/") return
                val parent = trimmed.substringBeforeLast('/').ifEmpty { "/" }
                navigateTo(side, loc.copy(remotePath = parent))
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
        val stateSnap = _uiState.value
        val pane = if (side == PaneSide.LEFT) stateSnap.left else stateSnap.right
        val showHidden = stateSnap.showHiddenFiles
        val catFilter = stateSnap.activeCategoryFilter
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    when (val loc = pane.location) {
                        is PaneLocation.LocalDir -> {
                            val dir = File(loc.path)
                            val list = FileManagerEngine.listLocalDirectory(
                                dir, pane.sortMode, pane.sortAscending, pane.searchQuery, showHidden = showHidden
                            )
                            val filtered = if (catFilter == MediaCategory.ALL) list else list.filter {
                                it.isDirectory || StorageCleanerEngine.categorize(it.name) == catFilter
                            }
                            filtered to FileManagerEngine.getDiskSummary(dir)
                        }
                        is PaneLocation.ArchiveDir -> {
                            val arch = File(loc.archivePath)
                            val pwd = archivePasswords[arch.absolutePath]?.copyOf()
                            val list = if (ExtendedArchiveEngine.isSevenZOrRar(arch.name)) {
                                ExtendedArchiveEngine.listEntries(arch, loc.innerPath, pwd, pane.sortMode, pane.sortAscending, pane.searchQuery)
                            } else if (ArchiveProEngine.isTarFamily(arch.name) || pwd != null || ArchiveProEngine.isZipArchive(arch.name)) {
                                runCatching {
                                    ArchiveProEngine.listArchiveEntries(arch, loc.innerPath, pwd, pane.sortMode, pane.sortAscending, pane.searchQuery)
                                }.getOrElse {
                                    FileManagerEngine.listArchiveEntries(arch, loc.innerPath, pane.sortMode, pane.sortAscending, pane.searchQuery)
                                }
                            } else {
                                FileManagerEngine.listArchiveEntries(arch, loc.innerPath, pane.sortMode, pane.sortAscending, pane.searchQuery)
                            }
                            list to FileManagerEngine.getDiskSummary(arch.parentFile ?: workspaceRoot)
                        }
                        is PaneLocation.SafDir -> {
                            val list = FileManagerEngine.listSafChildren(
                                appContext, Uri.parse(loc.treeUriString), loc.documentId,
                                pane.sortMode, pane.sortAscending, pane.searchQuery
                            )
                            list to FileManagerEngine.getDiskSummary(workspaceRoot)
                        }
                        is PaneLocation.PrivilegedDir -> {
                            val rawRes = when (loc.mode) {
                                StorageAccessMode.SHIZUKU -> ShizukuManager.listDirectory(loc.path)
                                StorageAccessMode.ROOT -> RootShellEngine.listDirectory(loc.path)
                                StorageAccessMode.STANDARD -> FileOpResult.Success(
                                    FileManagerEngine.listLocalDirectory(File(loc.path), pane.sortMode, pane.sortAscending, pane.searchQuery, showHidden = showHidden),
                                    ""
                                )
                            }
                            when (rawRes) {
                                is FileOpResult.Success -> {
                                    val filter = pane.searchQuery.trim().lowercase(Locale.ROOT)
                                    val filtered = rawRes.value.filter {
                                        (showHidden || !it.name.startsWith(".")) &&
                                            (filter.isEmpty() || it.name.lowercase(Locale.ROOT).contains(filter))
                                    }
                                    val sorted = FileManagerEngine.sortEntries(filtered, pane.sortMode, pane.sortAscending)
                                    sorted to FileManagerEngine.getDiskSummary(workspaceRoot)
                                }
                                is FileOpResult.Error -> throw IllegalStateException(rawRes.message)
                            }
                        }
                        is PaneLocation.RemoteDir -> {
                            val profile = remoteStore.getProfileById(loc.profileId)
                                ?: throw IllegalStateException("Profil server tidak ditemukan.")
                            val pwd = remoteStore.decryptProfilePassword(profile)
                            when (val r = RemoteFileEngine.listDirectory(profile, pwd, loc.remotePath)) {
                                is FileOpResult.Success -> {
                                    val filter = pane.searchQuery.trim().lowercase(Locale.ROOT)
                                    val filtered = r.value.filter {
                                        (showHidden || !it.name.startsWith(".")) &&
                                            (filter.isEmpty() || it.name.lowercase(Locale.ROOT).contains(filter))
                                    }
                                    FileManagerEngine.sortEntries(filtered, pane.sortMode, pane.sortAscending) to
                                        DiskSummary(0L, 0L)
                                }
                                is FileOpResult.Error -> throw IllegalStateException(r.message)
                            }
                        }
                    }
                }
            }
            loaded.onSuccess { (list, disk) ->
                val folders = list.count { it.isDirectory }
                val files = list.count { !it.isDirectory }
                val loc = pane.location
                val restricted = loc is PaneLocation.LocalDir &&
                    StoragePermissionHelper.isRestrictedAndroidDataPath(loc.path) &&
                    list.isEmpty()
                updatePane(side) {
                    it.copy(entries = list, folderCount = folders, fileCount = files, diskSummary = disk)
                }
                if (restricted && side == _uiState.value.activeSide) {
                    _uiState.update { it.copy(restrictedHintPath = loc.path) }
                } else if (loc is PaneLocation.PrivilegedDir && side == _uiState.value.activeSide) {
                    _uiState.update { it.copy(restrictedHintPath = null) }
                }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = "Gagal memuat: ${err.message}") }
            }
        }
    }

    fun openEntryFolderOrArchive(side: PaneSide, entry: ManagedFileEntry) {
        val currentLoc = (if (side == PaneSide.LEFT) _uiState.value.left else _uiState.value.right).location
        when {
            currentLoc is PaneLocation.RemoteDir && entry.isDirectory -> {
                navigateTo(side, currentLoc.copy(remotePath = entry.absolutePath))
            }
            entry.isInsideArchive && entry.isDirectory && entry.archiveFilePath != null -> {
                navigateTo(side, PaneLocation.ArchiveDir(entry.archiveFilePath, entry.absolutePath))
            }
            entry.safDocumentUri != null && entry.isDirectory -> {
                if (currentLoc is PaneLocation.SafDir) {
                    navigateTo(side, PaneLocation.SafDir(currentLoc.treeUriString, entry.absolutePath, entry.name))
                }
            }
            entry.accessMode != StorageAccessMode.STANDARD && entry.isDirectory -> {
                navigateTo(side, PaneLocation.PrivilegedDir(entry.absolutePath, entry.accessMode))
            }
            entry.isDirectory -> {
                openSmartPath(side, entry.absolutePath)
            }
            ArchiveProEngine.isExtendedArchive(entry.name) && !ArchiveProEngine.isSingleCompressedFile(entry.name) &&
                !entry.isInsideArchive && entry.safDocumentUri == null && entry.accessMode == StorageAccessMode.STANDARD -> {
                val archFile = File(entry.absolutePath)
                if (ArchiveProEngine.isZipArchive(entry.name) &&
                    ArchiveProEngine.isPasswordProtectedZip(archFile) &&
                    archivePasswords[archFile.absolutePath] == null
                ) {
                    _uiState.update { it.copy(archivePasswordNeededFor = entry) }
                } else {
                    navigateTo(side, PaneLocation.ArchiveDir(entry.absolutePath, ""))
                }
            }
        }
    }

    fun resolveEntryToLocalFile(entry: ManagedFileEntry, onReady: (File) -> Unit) {
        val activeLoc = _uiState.value.activePane.location
        val oppLoc = _uiState.value.oppositePane.location
        val remoteLoc = when {
            activeLoc is PaneLocation.RemoteDir && entry.key.startsWith("remote:") -> activeLoc
            oppLoc is PaneLocation.RemoteDir && entry.key.startsWith("remote:") -> oppLoc
            else -> null
        }
        if (remoteLoc == null && !entry.isInsideArchive && entry.safDocumentUri == null && entry.accessMode == StorageAccessMode.STANDARD) {
            onReady(File(entry.absolutePath))
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = "Menyiapkan ${entry.name}…") }
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val tempDir = File(repository.workspaceCacheDir, "fm_temp").apply { mkdirs() }
                    when {
                        remoteLoc != null -> {
                            val profile = remoteStore.getProfileById(remoteLoc.profileId)
                                ?: throw IllegalStateException("Profil server tidak ditemukan.")
                            val pwd = remoteStore.decryptProfilePassword(profile)
                            val dest = File(tempDir, FileManagerEngine.sanitizeName(entry.name))
                            when (val r = RemoteFileEngine.downloadFile(profile, pwd, entry.absolutePath, dest)) {
                                is FileOpResult.Success -> r.value
                                is FileOpResult.Error -> throw IllegalStateException(r.message)
                            }
                        }
                        entry.isInsideArchive && entry.archiveFilePath != null -> {
                            val arch = File(entry.archiveFilePath)
                            if (ExtendedArchiveEngine.isSevenZOrRar(arch.name)) {
                                ExtendedArchiveEngine.extractSingleEntry(arch, entry.absolutePath, tempDir, archivePasswords[arch.absolutePath]?.copyOf())
                            } else {
                                FileManagerEngine.extractArchiveEntryToFile(arch, entry.absolutePath, tempDir)
                            }
                        }
                        entry.safDocumentUri != null -> {
                            FileManagerEngine.copySafEntryToLocal(appContext, Uri.parse(entry.safDocumentUri), entry.name, tempDir)
                        }
                        entry.accessMode == StorageAccessMode.SHIZUKU -> {
                            val staged = File(tempDir, FileManagerEngine.sanitizeName(entry.name))
                            when (val r = ShizukuManager.stageToCache(entry.absolutePath, staged)) {
                                is FileOpResult.Success -> r.value
                                is FileOpResult.Error -> throw IllegalStateException(r.message)
                            }
                        }
                        entry.accessMode == StorageAccessMode.ROOT -> {
                            val staged = File(tempDir, FileManagerEngine.sanitizeName(entry.name))
                            when (val r = RootShellEngine.stageToCache(entry.absolutePath, staged)) {
                                is FileOpResult.Success -> r.value
                                is FileOpResult.Error -> throw IllegalStateException(r.message)
                            }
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
        when (val loc = _uiState.value.activePane.location) {
            is PaneLocation.RemoteDir -> {
                val profile = remoteStore.getProfileById(loc.profileId)
                    ?: return@runLocalOp FileOpResult.Error("Profil server tidak ditemukan.")
                val pwd = remoteStore.decryptProfilePassword(profile)
                RemoteFileEngine.createDirectory(profile, pwd, loc.remotePath, name)
            }
            is PaneLocation.PrivilegedDir -> {
                val target = "${loc.path.trimEnd('/')}/${FileManagerEngine.sanitizeName(name)}"
                if (loc.mode == StorageAccessMode.ROOT) RootShellEngine.mkdir(target)
                else if (loc.mode == StorageAccessMode.SHIZUKU) ShizukuManager.mkdir(target)
                else FileManagerEngine.createFolder(File(loc.path), name)
            }
            else -> {
                val dir = currentLocalDir(_uiState.value.activePane)
                    ?: return@runLocalOp FileOpResult.Error("Buka folder lokal terlebih dahulu.")
                FileManagerEngine.createFolder(dir, name)
            }
        }
    }

    fun createFile(name: String) = runLocalOp("Membuat file…") {
        when (val loc = _uiState.value.activePane.location) {
            is PaneLocation.PrivilegedDir -> {
                val target = "${loc.path.trimEnd('/')}/${FileManagerEngine.sanitizeName(name)}"
                if (loc.mode == StorageAccessMode.ROOT) RootShellEngine.createFile(target)
                else if (loc.mode == StorageAccessMode.SHIZUKU) ShizukuManager.createFile(target)
                else FileManagerEngine.createEmptyFile(File(loc.path), name)
            }
            else -> {
                val dir = currentLocalDir(_uiState.value.activePane)
                    ?: return@runLocalOp FileOpResult.Error("Buka folder lokal terlebih dahulu.")
                FileManagerEngine.createEmptyFile(dir, name)
            }
        }
    }

    fun renameEntry(entry: ManagedFileEntry, newName: String) = runLocalOp("Mengganti nama…") {
        val loc = _uiState.value.activePane.location
        when {
            loc is PaneLocation.RemoteDir && entry.key.startsWith("remote:") -> {
                val profile = remoteStore.getProfileById(loc.profileId)
                    ?: return@runLocalOp FileOpResult.Error("Profil server tidak ditemukan.")
                val pwd = remoteStore.decryptProfilePassword(profile)
                RemoteFileEngine.renameEntry(profile, pwd, entry.absolutePath, newName)
            }
            entry.isInsideArchive || entry.safDocumentUri != null -> {
                FileOpResult.Error("Ganti nama langsung hanya tersedia untuk folder lokal/Shizuku/Root/Remote.")
            }
            entry.accessMode == StorageAccessMode.ROOT -> RootShellEngine.rename(entry.absolutePath, newName)
            entry.accessMode == StorageAccessMode.SHIZUKU -> ShizukuManager.rename(entry.absolutePath, newName)
            else -> FileManagerEngine.renameFile(File(entry.absolutePath), newName)
        }
    }

    fun deleteEntries(entries: List<ManagedFileEntry>, forcePermanent: Boolean = false) = runLocalOp("Menghapus…") {
        val useTrash = _uiState.value.recycleBinEnabled && !forcePermanent
        var deleted = 0
        val standardTargets = mutableListOf<File>()

        val activeLoc = _uiState.value.activePane.location
        for (e in entries) {
            if (e.safDocumentUri != null) continue
            if (activeLoc is PaneLocation.RemoteDir && e.key.startsWith("remote:")) {
                val profile = remoteStore.getProfileById(activeLoc.profileId)
                if (profile != null) {
                    val pwd = remoteStore.decryptProfilePassword(profile)
                    val r = RemoteFileEngine.deleteEntry(profile, pwd, e.absolutePath, e.isDirectory)
                    if (r is FileOpResult.Success) deleted++
                }
                continue
            }
            if (e.isInsideArchive && e.archiveFilePath != null) {
                val arch = File(e.archiveFilePath)
                val pwd = archivePasswords[arch.absolutePath]?.copyOf()
                val r = ArchiveProEngine.removeEntryFromZipInPlace(arch, e.absolutePath, pwd)
                if (r is FileOpResult.Success) deleted++
                continue
            }
            when (e.accessMode) {
                StorageAccessMode.ROOT -> {
                    val r = RootShellEngine.delete(e.absolutePath)
                    if (r is FileOpResult.Success) deleted++
                }
                StorageAccessMode.SHIZUKU -> {
                    val r = ShizukuManager.delete(e.absolutePath)
                    if (r is FileOpResult.Success) deleted++
                }
                StorageAccessMode.STANDARD -> {
                    if (useTrash) {
                        standardTargets.add(File(e.absolutePath))
                    } else {
                        val r = FileManagerEngine.deleteFileRecursive(File(e.absolutePath))
                        if (r is FileOpResult.Success) deleted++
                    }
                }
            }
        }

        var trashMsg: String? = null
        if (standardTargets.isNotEmpty()) {
            when (val r = recycleBinEngine.moveToTrash(standardTargets)) {
                is FileOpResult.Success -> {
                    deleted += r.value
                    trashMsg = r.message
                }
                is FileOpResult.Error -> trashMsg = r.message
            }
        }

        clearSelection(_uiState.value.activeSide)
        if (deleted > 0) {
            FileOpResult.Success(deleted, trashMsg ?: "$deleted item dihapus.")
        } else {
            FileOpResult.Error(trashMsg ?: "Tidak ada item yang bisa dihapus.")
        }
    }

    fun copyOrMoveToOpposite(entries: List<ManagedFileEntry>, move: Boolean) {
        val srcLoc = _uiState.value.activePane.location
        val destLoc = _uiState.value.oppositePane.location
        if (srcLoc is PaneLocation.RemoteDir || destLoc is PaneLocation.RemoteDir) {
            val totalBytes = entries.sumOf { it.sizeBytes.coerceAtLeast(0L) }
            TransferQueueManager.enqueue(
                title = "${if (move) "Pindah" else "Salin"} ${entries.size} item",
                sourceLabel = srcLoc.shortTitle(),
                destinationLabel = destLoc.shortTitle(),
                totalBytes = totalBytes
            ) { updateProgress ->
                val tempDir = File(repository.workspaceCacheDir, "fm_remote_xfer").apply { mkdirs() }
                var done = 0
                var transferredBytes = 0L
                for ((idx, e) in entries.withIndex()) {
                    if (e.isDirectory) continue
                    val localFile = when {
                        srcLoc is PaneLocation.RemoteDir -> {
                            val sp = remoteStore.getProfileById(srcLoc.profileId)
                                ?: error("Profil sumber tidak ditemukan.")
                            val sPwd = remoteStore.decryptProfilePassword(sp)
                            val tmp = File(tempDir, FileManagerEngine.sanitizeName(e.name))
                            val dl = RemoteFileEngine.downloadFile(sp, sPwd, e.absolutePath, tmp) { cur, tot ->
                                val f = if (tot > 0) (idx + cur.toFloat() / tot.toFloat()) / entries.size else idx.toFloat() / entries.size
                                updateProgress(f, transferredBytes + cur, "Unduh ${e.name}")
                            }
                            if (dl is FileOpResult.Error) error(dl.message)
                            tmp
                        }
                        e.isInsideArchive && e.archiveFilePath != null -> {
                            val arch = File(e.archiveFilePath)
                            if (ExtendedArchiveEngine.isSevenZOrRar(arch.name)) {
                                ExtendedArchiveEngine.extractSingleEntry(arch, e.absolutePath, tempDir, archivePasswords[arch.absolutePath]?.copyOf())
                            } else {
                                FileManagerEngine.extractArchiveEntryToFile(arch, e.absolutePath, tempDir)
                            }
                        }
                        else -> File(e.absolutePath)
                    }

                    when (destLoc) {
                        is PaneLocation.RemoteDir -> {
                            val dp = remoteStore.getProfileById(destLoc.profileId)
                                ?: error("Profil tujuan tidak ditemukan.")
                            val dPwd = remoteStore.decryptProfilePassword(dp)
                            val up = RemoteFileEngine.uploadFile(dp, dPwd, localFile, destLoc.remotePath) { cur, tot ->
                                val f = if (tot > 0) (idx + cur.toFloat() / tot.toFloat()) / entries.size else idx.toFloat() / entries.size
                                updateProgress(f, transferredBytes + cur, "Unggah ${e.name}")
                            }
                            if (up is FileOpResult.Error) error(up.message)
                            if (move) {
                                if (srcLoc is PaneLocation.RemoteDir) {
                                    val sp = remoteStore.getProfileById(srcLoc.profileId)
                                    if (sp != null) RemoteFileEngine.deleteEntry(sp, remoteStore.decryptProfilePassword(sp), e.absolutePath, false)
                                } else if (e.accessMode == StorageAccessMode.STANDARD && !e.isInsideArchive) {
                                    File(e.absolutePath).delete()
                                }
                            }
                            done++
                            transferredBytes += localFile.length()
                        }
                        else -> {
                            val targetDir = currentLocalDir(_uiState.value.oppositePane)
                                ?: error("Panel tujuan harus folder lokal atau server remote.")
                            val outFile = File(targetDir, FileManagerEngine.sanitizeName(e.name))
                            localFile.copyTo(outFile, overwrite = true)
                            if (move && srcLoc is PaneLocation.RemoteDir) {
                                val sp = remoteStore.getProfileById(srcLoc.profileId)
                                if (sp != null) RemoteFileEngine.deleteEntry(sp, remoteStore.decryptProfilePassword(sp), e.absolutePath, false)
                            }
                            done++
                            transferredBytes += outFile.length()
                        }
                    }
                    if (localFile.parentFile == tempDir) localFile.delete()
                }
                tempDir.deleteRecursively()
                clearSelection(_uiState.value.activeSide)
                refreshBoth()
                "$done item selesai ditransfer."
            }
            _uiState.update { it.copy(statusMessage = "Transfer dimasukkan ke antrian latar belakang.") }
            return
        }

        runLocalOp(if (move) "Memindahkan ke panel seberang…" else "Menyalin ke panel seberang…") {
            val tempDir = File(repository.workspaceCacheDir, "fm_xfer").apply { mkdirs() }
            var count = 0
            when (destLoc) {
                is PaneLocation.PrivilegedDir -> {
                    val destDirPath = destLoc.path.trimEnd('/')
                    for (e in entries) {
                        val res: FileOpResult<*> = when {
                            e.accessMode == destLoc.mode -> {
                                if (destLoc.mode == StorageAccessMode.ROOT) {
                                    if (move) RootShellEngine.move(e.absolutePath, destDirPath)
                                    else RootShellEngine.copy(e.absolutePath, destDirPath)
                                } else {
                                    if (move) ShizukuManager.move(e.absolutePath, destDirPath)
                                    else ShizukuManager.copy(e.absolutePath, destDirPath)
                                }
                            }
                            e.accessMode == StorageAccessMode.STANDARD && !e.isInsideArchive && e.safDocumentUri == null -> {
                                val targetPath = "$destDirPath/${e.name}"
                                val writeRes = if (destLoc.mode == StorageAccessMode.ROOT) {
                                    RootShellEngine.copy(e.absolutePath, destDirPath)
                                } else {
                                    ShizukuManager.writeBackFromCache(File(e.absolutePath), targetPath)
                                }
                                if (move && writeRes is FileOpResult.Success) {
                                    FileManagerEngine.deleteFileRecursive(File(e.absolutePath))
                                }
                                writeRes
                            }
                            else -> FileOpResult.Error("Salin lintas-mode belum didukung untuk entri ini.")
                        }
                        if (res is FileOpResult.Success) count++
                    }
                    clearSelection(_uiState.value.activeSide)
                    if (count > 0) FileOpResult.Success(count, "$count item ${if (move) "dipindahkan" else "disalin"} ke ${File(destDirPath).name} (${destLoc.mode.label}).")
                    else FileOpResult.Error("Gagal memproses item ke mode ${destLoc.mode.label}.")
                }
                else -> {
                    val destDir = currentLocalDir(_uiState.value.oppositePane)
                        ?: return@runLocalOp FileOpResult.Error("Panel tujuan harus berupa folder lokal/Shizuku/Root.")
                    for (e in entries) {
                        when {
                            e.isInsideArchive && e.archiveFilePath != null -> {
                                FileManagerEngine.extractArchiveEntryToFile(File(e.archiveFilePath), e.absolutePath, destDir)
                                count++
                            }
                            e.safDocumentUri != null -> {
                                FileManagerEngine.copySafEntryToLocal(appContext, Uri.parse(e.safDocumentUri), e.name, destDir)
                                count++
                            }
                            e.accessMode == StorageAccessMode.ROOT -> {
                                val target = File(destDir, e.name)
                                val r = RootShellEngine.stageToCache(e.absolutePath, target)
                                if (r is FileOpResult.Success) {
                                    if (move) RootShellEngine.delete(e.absolutePath)
                                    count++
                                }
                            }
                            e.accessMode == StorageAccessMode.SHIZUKU -> {
                                val target = File(destDir, e.name)
                                val r = ShizukuManager.stageToCache(e.absolutePath, target)
                                if (r is FileOpResult.Success) {
                                    if (move) ShizukuManager.delete(e.absolutePath)
                                    count++
                                }
                            }
                            else -> {
                                val res = if (move) {
                                    FileManagerEngine.moveFileOrDir(File(e.absolutePath), destDir)
                                } else {
                                    FileManagerEngine.copyFileOrDir(File(e.absolutePath), destDir)
                                }
                                if (res is FileOpResult.Success) count++
                            }
                        }
                    }
                    tempDir.deleteRecursively()
                    clearSelection(_uiState.value.activeSide)
                    if (count > 0) {
                        FileOpResult.Success(count, "$count item ${if (move) "dipindahkan" else "disalin"} ke ${destDir.name}.")
                    } else {
                        FileOpResult.Error("Tidak ada item yang diproses.")
                    }
                }
            }
        }
    }

    fun compressEntries(entries: List<ManagedFileEntry>, zipName: String) = runLocalOp("Mengompres ZIP…") {
        val dir = currentLocalDir(_uiState.value.activePane) ?: workspaceRoot
        val cleanName = if (zipName.endsWith(".zip", ignoreCase = true)) zipName else "$zipName.zip"
        val sources = entries.filter { !it.isInsideArchive && it.safDocumentUri == null }.map { File(it.absolutePath) }
        if (sources.isEmpty()) return@runLocalOp FileOpResult.Error("Pilih file lokal untuk dikompres.")
        FileManagerEngine.compressToZip(sources, File(dir, FileManagerEngine.sanitizeName(cleanName)))
    }

    fun createArchiveAdvanced(
        entries: List<ManagedFileEntry>,
        archiveFileName: String,
        options: ArchiveCreateOptions
    ) = runLocalOp("Membuat arsip ${options.format.label}…") {
        val dir = currentLocalDir(_uiState.value.activePane) ?: workspaceRoot
        val sources = entries.filter { !it.isInsideArchive && it.safDocumentUri == null }.map { File(it.absolutePath) }
        if (sources.isEmpty()) return@runLocalOp FileOpResult.Error("Pilih file lokal untuk dikompres.")
        ArchiveProEngine.createArchive(sources, File(dir, FileManagerEngine.sanitizeName(archiveFileName)), options)
    }

    fun extractArchive(entry: ManagedFileEntry, toOppositePane: Boolean, password: CharArray? = null) =
        runLocalOp("Mengekstrak arsip…") {
            val arch = File(entry.absolutePath)
            val baseDest = if (toOppositePane) {
                currentLocalDir(_uiState.value.oppositePane) ?: defaultRightDir
            } else {
                val parent = arch.parentFile ?: defaultRightDir
                if (ArchiveProEngine.isSingleCompressedFile(arch.name)) parent
                else File(parent, arch.nameWithoutExtension)
            }
            val effectivePwd = password ?: archivePasswords[arch.absolutePath]?.copyOf()
            if (ArchiveProEngine.isTarFamily(arch.name) || ArchiveProEngine.isSingleCompressedFile(arch.name) || effectivePwd != null) {
                ArchiveProEngine.extractArchive(arch, baseDest, effectivePwd)
            } else {
                val isEncrypted = ArchiveProEngine.isPasswordProtectedZip(arch)
                if (isEncrypted) {
                    return@runLocalOp FileOpResult.Error("Arsip ZIP berpassword. Masukkan password terlebih dahulu.")
                }
                ArchiveProEngine.extractArchive(arch, baseDest, null)
            }
        }

    fun testArchiveIntegrity(entry: ManagedFileEntry, password: CharArray? = null) =
        runLocalOp("Menguji integritas arsip…") {
            val arch = File(entry.absolutePath)
            val effectivePwd = password ?: archivePasswords[arch.absolutePath]?.copyOf()
            ArchiveProEngine.testZipIntegrity(arch, effectivePwd)
        }

    fun addFilesToOppositeZip(entries: List<ManagedFileEntry>, password: CharArray? = null) =
        runLocalOp("Menambah file ke ZIP…") {
            val oppLoc = _uiState.value.oppositePane.location
            if (oppLoc !is PaneLocation.ArchiveDir) {
                return@runLocalOp FileOpResult.Error("Buka arsip ZIP di panel seberang terlebih dahulu.")
            }
            val arch = File(oppLoc.archivePath)
            if (!ArchiveProEngine.isZipArchive(arch.name)) {
                return@runLocalOp FileOpResult.Error("Panel seberang bukan arsip ZIP.")
            }
            val files = entries.filter { !it.isInsideArchive && it.safDocumentUri == null && it.accessMode == StorageAccessMode.STANDARD }
                .map { File(it.absolutePath) }
            if (files.isEmpty()) return@runLocalOp FileOpResult.Error("Pilih file lokal untuk ditambahkan ke ZIP.")
            val effectivePwd = password ?: archivePasswords[arch.absolutePath]?.copyOf()
            ArchiveProEngine.addFilesToZipInPlace(arch, files, oppLoc.innerPath, effectivePwd)
        }

    fun applyBatchRename(previews: List<RenamePreviewItem>) = runLocalOp("Menjalankan Multi-Rename…") {
        val undoEntries = previews
            .filter { it.status == com.example.core.tools.RenameItemStatus.OK }
            .mapNotNull { item ->
                val parent = item.source.parent ?: return@mapNotNull null
                RenameUndoEntry(parent, item.oldName, item.newName)
            }
        val res = BatchRenameEngine.apply(previews)
        if (res is FileOpResult.Success) {
            TransferQueueManager.saveRenameUndo(undoEntries)
            clearSelection(_uiState.value.activeSide)
        }
        res
    }

    fun mergeDexEntries(entries: List<ManagedFileEntry>, outputName: String) = runLocalOp("Menggabung DEX…") {
        val dexEntries = entries.filter { !it.isDirectory && it.kind == ManagedFileKind.DEX && !it.isInsideArchive && it.safDocumentUri == null }
        if (dexEntries.size < 2) {
            return@runLocalOp FileOpResult.Error("Pilih minimal 2 file .dex untuk digabungkan.")
        }
        try {
            val dir = currentLocalDir(_uiState.value.activePane) ?: workspaceRoot
            val mergedBytes = DexSmaliEngine.mergeDexFiles(dexEntries.map { File(it.absolutePath).readBytes() })
            val cleanOut = if (outputName.endsWith(".dex", ignoreCase = true)) outputName else "$outputName.dex"
            val dest = File(dir, FileManagerEngine.sanitizeName(cleanOut))
            dest.writeBytes(mergedBytes)
            clearSelection(_uiState.value.activeSide)
            FileOpResult.Success(dest, "${dexEntries.size} DEX digabung menjadi ${dest.name}.")
        } catch (e: Exception) {
            FileOpResult.Error("Gagal merge DEX: ${e.message ?: e::class.java.simpleName}")
        }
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
        is PaneLocation.PrivilegedDir -> null
        is PaneLocation.RemoteDir -> null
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
