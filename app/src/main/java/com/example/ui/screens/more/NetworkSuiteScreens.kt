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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.network.DiscoveredHost
import com.example.core.network.FtpServerStatus
import com.example.core.network.LanFtpServerEngine
import com.example.core.network.LanHttpServerEngine
import com.example.core.network.LanScannerEngine
import com.example.core.network.LanServerStatus
import com.example.core.network.RemoteFileEngine
import com.example.core.network.RemoteProfile
import com.example.core.network.RemoteProfileStore
import com.example.core.network.RemoteProtocol
import com.example.core.network.SshTerminalEngine
import com.example.core.tools.FileOpResult
import com.example.ui.theme.LocalStudioColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

@Composable
private fun NetworkTopHeader(
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {}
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
            IconButton(onClick = onBack, modifier = Modifier.testTag("network_back_button")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
            }
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            actions()
        }
        HorizontalDivider(color = studio.border)
    }
}

@Composable
fun ConnectionsScreen(
    onBack: () -> Unit,
    onOpenRemoteProfile: (RemoteProfile) -> Unit,
    onOpenSshProfile: (RemoteProfile) -> Unit,
    onMessage: (String) -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val store = remember { RemoteProfileStore(context) }
    val scope = rememberCoroutineScope()
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    var profiles by remember { mutableStateOf(store.loadProfiles()) }
    var editingProfile by remember { mutableStateOf<RemoteProfile?>(null) }
    var showDialog by remember { mutableStateOf(false) }
    var testingId by remember { mutableStateOf<String?>(null) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingProfile = null
                    showDialog = true
                },
                modifier = Modifier.testTag("add_remote_profile_fab")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Tambah koneksi")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(cs.background)
        ) {
            NetworkTopHeader(
                title = "Koneksi Jaringan",
                subtitle = "FTP / FTPS / SFTP / SMB2-3 / WebDAV",
                onBack = onBack
            )

            if (profiles.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Filled.Cloud,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(48.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Belum ada profil server tersimpan",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Tekan + untuk menambah FTP, FTPS, SFTP, SMB2/3, atau WebDAV mandiri. Password dienkripsi dengan Android Keystore.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(profiles, key = { it.id }) { profile ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, studio.border, RoundedCornerShape(8.dp)),
                            color = cs.surfaceContainerLow,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        color = cs.primaryContainer,
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            text = profile.protocol.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.onPrimaryContainer,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = profile.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    IconButton(
                                        onClick = {
                                            editingProfile = profile
                                            showDialog = true
                                        },
                                        modifier = Modifier.testTag("edit_profile_${profile.id}")
                                    ) {
                                        Icon(Icons.Filled.Edit, contentDescription = "Ubah profil")
                                    }
                                    IconButton(
                                        onClick = {
                                            store.deleteProfile(profile.id)
                                            profiles = store.loadProfiles()
                                            onMessage("Profil ${profile.label} dihapus.")
                                        },
                                        modifier = Modifier.testTag("delete_profile_${profile.id}")
                                    ) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Hapus profil")
                                    }
                                }
                                Text(
                                    text = profile.displayEndpoint(),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (profile.username.isNotBlank()) {
                                    Text(
                                        text = "User: ${profile.username}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Button(
                                        onClick = { onOpenRemoteProfile(profile) },
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                            .testTag("open_profile_${profile.id}")
                                    ) {
                                        Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Buka")
                                    }
                                    OutlinedButton(
                                        enabled = testingId == null,
                                        onClick = {
                                            testingId = profile.id
                                            scope.launch {
                                                val pwd = store.decryptProfilePassword(profile)
                                                val res = withContext(Dispatchers.IO) {
                                                    RemoteFileEngine.testConnection(profile, pwd)
                                                }
                                                testingId = null
                                                when (res) {
                                                    is FileOpResult.Success -> onMessage("Terhubung ke ${profile.label}: ${res.message}")
                                                    is FileOpResult.Error -> onMessage("Gagal konek: ${res.message}")
                                                }
                                            }
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                            .testTag("test_profile_${profile.id}")
                                    ) {
                                        if (testingId == profile.id) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        } else {
                                            Text("Tes")
                                        }
                                    }
                                    if (profile.protocol == RemoteProtocol.SFTP) {
                                        OutlinedButton(
                                            onClick = { onOpenSshProfile(profile) },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                                .testTag("ssh_profile_${profile.id}")
                                        ) {
                                            Icon(Icons.Filled.Terminal, contentDescription = "Terminal SSH", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }
        }
    }

    if (showDialog) {
        RemoteProfileDialog(
            initial = editingProfile,
            onDismiss = { showDialog = false },
            onSave = { profile, plainPassword ->
                store.saveProfile(profile, plainPassword)
                profiles = store.loadProfiles()
                showDialog = false
                onMessage("Profil ${profile.label} disimpan.")
            }
        )
    }
}

@Composable
private fun RemoteProfileDialog(
    initial: RemoteProfile?,
    onDismiss: () -> Unit,
    onSave: (RemoteProfile, String?) -> Unit
) {
    var label by remember(initial) { mutableStateOf(initial?.label.orEmpty()) }
    var protocol by remember(initial) { mutableStateOf(initial?.protocol ?: RemoteProtocol.SFTP) }
    var host by remember(initial) { mutableStateOf(initial?.host.orEmpty()) }
    var portText by remember(initial) { mutableStateOf((initial?.port ?: protocol.defaultPort).toString()) }
    var basePath by remember(initial) { mutableStateOf(initial?.basePath ?: "/") }
    var username by remember(initial) { mutableStateOf(initial?.username.orEmpty()) }
    var password by remember(initial) { mutableStateOf("") }
    var useHttps by remember(initial) { mutableStateOf(initial?.useHttps ?: true) }
    var passiveMode by remember(initial) { mutableStateOf(initial?.passiveMode ?: true) }
    var smbShare by remember(initial) { mutableStateOf(initial?.smbShare.orEmpty()) }
    var smbDomain by remember(initial) { mutableStateOf(initial?.smbDomain.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Tambah Koneksi Server" else "Ubah Koneksi Server") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Protokol", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RemoteProtocol.entries.take(3).forEach { p ->
                        FilterChip(
                            selected = protocol == p,
                            onClick = {
                                protocol = p
                                portText = p.defaultPort.toString()
                            },
                            label = { Text(p.name, maxLines = 1) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RemoteProtocol.entries.drop(3).forEach { p ->
                        FilterChip(
                            selected = protocol == p,
                            onClick = {
                                protocol = p
                                portText = p.defaultPort.toString()
                            },
                            label = { Text(p.name, maxLines = 1) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Nama Profil") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("profile_label_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text("Host / IP") },
                        singleLine = true,
                        modifier = Modifier.weight(2f).testTag("profile_host_input")
                    )
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter(Char::isDigit) },
                        label = { Text("Port") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = basePath,
                    onValueChange = { basePath = it },
                    label = { Text("Folder Awal") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (protocol == RemoteProtocol.SMB) {
                    OutlinedTextField(
                        value = smbShare,
                        onValueChange = { smbShare = it },
                        label = { Text("Nama Share SMB") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = smbDomain,
                        onValueChange = { smbDomain = it },
                        label = { Text("Domain (opsional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("Username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = {
                        Text(
                            if (initial != null && initial.encryptedPassword.isNotEmpty())
                                "Password (kosong = pertahankan)"
                            else "Password"
                        )
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (protocol == RemoteProtocol.WEBDAV) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = useHttps, onCheckedChange = { useHttps = it })
                        Text("Gunakan HTTPS", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (protocol == RemoteProtocol.FTP || protocol == RemoteProtocol.FTPS) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = passiveMode, onCheckedChange = { passiveMode = it })
                        Text("Mode Pasif (PASV)", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = host.isNotBlank(),
                onClick = {
                    val saved = RemoteProfile(
                        id = initial?.id ?: java.util.UUID.randomUUID().toString(),
                        label = label.ifBlank { "${protocol.name} $host" },
                        protocol = protocol,
                        host = host.trim(),
                        port = portText.toIntOrNull() ?: protocol.defaultPort,
                        basePath = basePath.ifBlank { "/" },
                        username = username.trim(),
                        encryptedPassword = initial?.encryptedPassword.orEmpty(),
                        useHttps = useHttps,
                        passiveMode = passiveMode,
                        smbShare = smbShare.trim(),
                        smbDomain = smbDomain.trim()
                    )
                    val newPwd = if (initial != null && password.isEmpty()) null else password
                    onSave(saved, newPwd)
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("save_profile_button")
            ) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Batal")
            }
        }
    )
}

@Composable
fun LanScannerScreen(
    onBack: () -> Unit,
    onCreateFromHost: (DiscoveredHost) -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val store = remember { RemoteProfileStore(context) }
    val scope = rememberCoroutineScope()
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    var localIp by remember { mutableStateOf(LanScannerEngine.getLocalIpv4Address()) }
    var scanning by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("Siap memindai subnet Wi-Fi lokal (port 21, 22, 445, 8080)") }
    var progressFraction by remember { mutableStateOf(0f) }
    val cancelFlag = remember { AtomicBoolean(false) }
    val discovered = remember { mutableStateListOf<DiscoveredHost>() }

    DisposableEffect(Unit) {
        onDispose { cancelFlag.set(true) }
    }

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        NetworkTopHeader(
            title = "Pemindai Jaringan LAN",
            subtitle = "IP Perangkat: ${localIp ?: "Tidak terhubung Wi-Fi/LAN"}",
            onBack = {
                cancelFlag.set(true)
                onBack()
            }
        )

        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !scanning,
                    onClick = {
                        localIp = LanScannerEngine.getLocalIpv4Address()
                        if (localIp == null) {
                            progressText = "Alamat IPv4 LAN tidak ditemukan. Pastikan terhubung ke Wi-Fi."
                            return@Button
                        }
                        discovered.clear()
                        cancelFlag.set(false)
                        scanning = true
                        progressFraction = 0f
                        progressText = "Memindai subnet dari $localIp..."
                        scope.launch {
                            val list = withContext(Dispatchers.IO) {
                                LanScannerEngine.scanSubnet(
                                    localIp = localIp,
                                    isCancelled = { cancelFlag.get() },
                                    onProgress = { done, total ->
                                        progressFraction = done.toFloat() / total.coerceAtLeast(1)
                                        progressText = "Memindai $done / $total alamat..."
                                    },
                                    onFound = { host ->
                                        scope.launch(Dispatchers.Main) {
                                            if (discovered.none { it.ip == host.ip }) {
                                                discovered.add(host)
                                            }
                                        }
                                    }
                                )
                            }
                            scanning = false
                            progressText = if (cancelFlag.get()) {
                                "Pemindaian dibatalkan (${list.size} perangkat ditemukan)."
                            } else {
                                "Selesai: ${list.size} host aktif ditemukan."
                            }
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("lan_scan_start_button")
                ) {
                    Icon(Icons.Filled.Radar, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pindai LAN")
                }
                if (scanning) {
                    OutlinedButton(
                        onClick = { cancelFlag.set(true) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("lan_scan_stop_button")
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Henti")
                    }
                }
            }
            if (scanning) {
                LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Text(progressText, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }

        HorizontalDivider(color = studio.border)

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(discovered, key = { it.ip }) { host ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, studio.border, RoundedCornerShape(8.dp)),
                    color = cs.surfaceContainerLow,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Lan, contentDescription = null, tint = cs.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                host.ip,
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Layanan: ${host.serviceLabels().joinToString(", ")} (port ${host.openPorts.joinToString(", ")})",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val proto = when {
                                    22 in host.openPorts -> RemoteProtocol.SFTP
                                    445 in host.openPorts -> RemoteProtocol.SMB
                                    21 in host.openPorts -> RemoteProtocol.FTP
                                    else -> RemoteProtocol.WEBDAV
                                }
                                store.saveProfile(
                                    RemoteProfile(
                                        label = "${proto.name} ${host.ip}",
                                        protocol = proto,
                                        host = host.ip,
                                        port = proto.defaultPort,
                                        useHttps = false
                                    ),
                                    ""
                                )
                                onCreateFromHost(host)
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Simpan")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HttpServerScreen(
    initialDirectory: File,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    BackHandler { onBack() }
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val engine = remember { LanHttpServerEngine() }

    var rootPath by remember { mutableStateOf(initialDirectory.absolutePath) }
    var portText by remember { mutableStateOf("8080") }
    var pinText by remember { mutableStateOf(LanHttpServerEngine.generatePin()) }
    var requirePin by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf(LanServerStatus(running = false)) }
    val logs = remember { mutableStateListOf<String>() }

    DisposableEffect(Unit) {
        onDispose { engine.stop() }
    }

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        NetworkTopHeader(
            title = "Server Transfer Wi-Fi (HTTP)",
            subtitle = "Akses berkas dari browser PC/HP di jaringan yang sama",
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = rootPath,
                onValueChange = { rootPath = it },
                enabled = !status.running,
                label = { Text("Folder yang Dibagikan") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter(Char::isDigit) },
                    enabled = !status.running,
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = pinText,
                    onValueChange = { pinText = it },
                    enabled = !status.running && requirePin,
                    label = { Text("PIN Akses") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = requirePin,
                    enabled = !status.running,
                    onCheckedChange = { requirePin = it }
                )
                Text("Wajibkan PIN di browser (lebih aman)")
            }

            Button(
                onClick = {
                    if (status.running) {
                        engine.stop()
                        status = LanServerStatus(running = false, lastMessage = "Server dihentikan.")
                        logs.add(0, "Server dihentikan.")
                    } else {
                        val port = portText.toIntOrNull() ?: 8080
                        val pin = if (requirePin) pinText.trim() else ""
                        status = engine.start(File(rootPath), port, pin) { entry ->
                            logs.add(0, entry)
                            if (logs.size > 80) logs.removeAt(logs.lastIndex)
                        }
                        onMessage(status.lastMessage)
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("http_server_toggle_button")
            ) {
                Icon(
                    if (status.running) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                    contentDescription = null
                )
                Spacer(Modifier.width(8.dp))
                Text(if (status.running) "Hentikan Server HTTP" else "Jalankan Server HTTP")
            }

            if (status.running) {
                Surface(
                    modifier = Modifier.fillMaxWidth().border(1.dp, studio.verified, RoundedCornerShape(8.dp)),
                    color = studio.verifiedContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Wifi, contentDescription = null, tint = studio.verifiedOnContainer)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                status.url,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = studio.verifiedOnContainer
                            )
                            if (status.pin.isNotEmpty()) {
                                Text(
                                    "PIN: ${status.pin}  (atau ${status.url}?pin=${status.pin})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = studio.verifiedOnContainer
                                )
                            }
                        }
                        IconButton(onClick = {
                            clipboard.setText(AnnotatedString(status.url))
                            onMessage("URL server disalin.")
                        }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Salin URL", tint = studio.verifiedOnContainer)
                        }
                    }
                }
            }

            Text("Log Aktivitas", style = MaterialTheme.typography.labelLarge)
            Surface(
                modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 320.dp)
                    .border(1.dp, studio.border, RoundedCornerShape(8.dp)),
                color = studio.codeSurface,
                shape = RoundedCornerShape(8.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (logs.isEmpty()) {
                        Text("Belum ada aktivitas transfer.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    } else {
                        logs.take(30).forEach { line ->
                            Text(
                                line,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FtpServerScreen(
    initialDirectory: File,
    onBack: () -> Unit,
    onMessage: (String) -> Unit
) {
    BackHandler { onBack() }
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val engine = remember { LanFtpServerEngine() }

    var rootPath by remember { mutableStateOf(initialDirectory.absolutePath) }
    var portText by remember { mutableStateOf("2121") }
    var username by remember { mutableStateOf("ae") }
    var password by remember { mutableStateOf(LanHttpServerEngine.generatePin()) }
    var status by remember { mutableStateOf(FtpServerStatus(running = false)) }
    val logs = remember { mutableStateListOf<String>() }

    DisposableEffect(Unit) {
        onDispose { engine.stop() }
    }

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        NetworkTopHeader(
            title = "Server FTP LAN",
            subtitle = "Mode Pasif (PASV) — cocok untuk FileZilla / Windows / Total Commander",
            onBack = onBack
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = rootPath,
                onValueChange = { rootPath = it },
                enabled = !status.running,
                label = { Text("Folder Root FTP") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter(Char::isDigit) },
                    enabled = !status.running,
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    enabled = !status.running,
                    label = { Text("Username") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                enabled = !status.running,
                label = { Text("Password (kosong = anonim)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    if (status.running) {
                        engine.stop()
                        status = FtpServerStatus(running = false, lastMessage = "Server FTP dihentikan.")
                        logs.add(0, "FTP Server dihentikan.")
                    } else {
                        status = engine.start(
                            directory = File(rootPath),
                            preferredPort = portText.toIntOrNull() ?: 2121,
                            username = username.trim(),
                            password = password
                        ) { entry ->
                            logs.add(0, entry)
                            if (logs.size > 80) logs.removeAt(logs.lastIndex)
                        }
                        onMessage(status.lastMessage)
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("ftp_server_toggle_button")
            ) {
                Icon(
                    if (status.running) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                    contentDescription = null
                )
                Spacer(Modifier.width(8.dp))
                Text(if (status.running) "Hentikan Server FTP" else "Jalankan Server FTP")
            }

            if (status.running) {
                Surface(
                    modifier = Modifier.fillMaxWidth().border(1.dp, studio.verified, RoundedCornerShape(8.dp)),
                    color = studio.verifiedContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                status.url,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = studio.verifiedOnContainer
                            )
                            Text(
                                "User: ${status.username}  •  Pass: ${if (status.password.isEmpty()) "(tanpa password)" else status.password}",
                                style = MaterialTheme.typography.bodySmall,
                                color = studio.verifiedOnContainer
                            )
                        }
                        IconButton(onClick = {
                            clipboard.setText(AnnotatedString(status.url))
                            onMessage("Alamat FTP disalin.")
                        }) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Salin alamat FTP", tint = studio.verifiedOnContainer)
                        }
                    }
                }
            }

            Text("Log FTP", style = MaterialTheme.typography.labelLarge)
            Surface(
                modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 320.dp)
                    .border(1.dp, studio.border, RoundedCornerShape(8.dp)),
                color = studio.codeSurface,
                shape = RoundedCornerShape(8.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (logs.isEmpty()) {
                        Text("Menunggu koneksi klien FTP...", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    } else {
                        logs.take(30).forEach { line ->
                            Text(line, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SshTerminalScreen(
    initialProfile: RemoteProfile?,
    onBack: () -> Unit
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val store = remember { RemoteProfileStore(context) }
    val scope = rememberCoroutineScope()
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme

    val sshProfiles = remember { store.loadProfiles().filter { it.protocol == RemoteProtocol.SFTP } }
    var activeProfile by remember { mutableStateOf(initialProfile ?: sshProfiles.firstOrNull()) }
    var commandInput by remember { mutableStateOf("uname -a && ls -la") }
    var running by remember { mutableStateOf(false) }
    val cancelFlag = remember { AtomicBoolean(false) }
    val outputLines = remember { mutableStateListOf<String>() }

    DisposableEffect(Unit) {
        onDispose { cancelFlag.set(true) }
    }

    Column(modifier = Modifier.fillMaxSize().background(cs.background)) {
        NetworkTopHeader(
            title = "Terminal SSH",
            subtitle = activeProfile?.let { "${it.username}@${it.host}:${it.port}" } ?: "Pilih profil SFTP",
            onBack = {
                cancelFlag.set(true)
                onBack()
            }
        )

        if (sshProfiles.isEmpty() && activeProfile == null) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Belum ada profil SFTP. Tambahkan koneksi SFTP terlebih dahulu di menu Koneksi Jaringan.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant
                )
            }
        } else {
            if (sshProfiles.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    sshProfiles.take(3).forEach { p ->
                        FilterChip(
                            selected = activeProfile?.id == p.id,
                            onClick = { activeProfile = p },
                            label = { Text(p.label, maxLines = 1) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .border(1.dp, studio.border, RoundedCornerShape(8.dp)),
                color = studio.codeSurface,
                shape = RoundedCornerShape(8.dp)
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (outputLines.isEmpty()) {
                        item {
                            Text(
                                "Siap menjalankan perintah SSH menggunakan profil SFTP.",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = cs.onSurfaceVariant
                            )
                        }
                    } else {
                        items(outputLines) { line ->
                            Text(
                                line,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = cs.onSurface
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = commandInput,
                    onValueChange = { commandInput = it },
                    placeholder = { Text("Perintah SSH...") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.weight(1f).testTag("ssh_command_input")
                )
                Button(
                    enabled = activeProfile != null && (running || commandInput.isNotBlank()),
                    onClick = {
                        if (running) {
                            cancelFlag.set(true)
                        } else {
                            val prof = activeProfile ?: return@Button
                            val cmd = commandInput.trim()
                            cancelFlag.set(false)
                            running = true
                            outputLines.add("$ $cmd")
                            scope.launch {
                                val pwd = store.decryptProfilePassword(prof)
                                val res = withContext(Dispatchers.IO) {
                                    SshTerminalEngine.executeCommand(
                                        profile = prof,
                                        password = pwd,
                                        command = cmd,
                                        isCancelled = { cancelFlag.get() },
                                        onLine = { line ->
                                            scope.launch(Dispatchers.Main) {
                                                outputLines.add(line)
                                                if (outputLines.size > 500) outputLines.removeAt(0)
                                            }
                                        }
                                    )
                                }
                                running = false
                                outputLines.add("[exit=${res.exitCode}, ${res.durationMs}ms]")
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("ssh_run_button")
                ) {
                    Icon(
                        if (running) Icons.Filled.Stop else Icons.AutoMirrored.Filled.Send,
                        contentDescription = if (running) "Hentikan" else "Jalankan"
                    )
                }
            }
        }
    }
}
