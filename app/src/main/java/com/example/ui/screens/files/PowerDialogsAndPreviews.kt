package com.example.ui.screens.files

import android.media.MediaPlayer
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.tools.ExternalForceType
import com.example.core.tools.InternalOpenHandler
import com.example.core.tools.MediaExifReport
import com.example.core.tools.MediaMetadataAndExifEngine
import com.example.core.tools.OpenWithEngine
import com.example.core.tools.TransferQueueManager
import com.example.core.tools.TransferStatus
import com.example.ui.theme.LocalStudioColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun OpenWithDialog(
    file: File,
    currentDefaultAssociation: String?,
    onDismiss: () -> Unit,
    onOpenInternal: (handler: InternalOpenHandler, rememberAsDefault: Boolean) -> Unit,
    onOpenExternal: (forceType: ExternalForceType, rememberAsDefault: Boolean) -> Unit,
    onShare: () -> Unit,
    onClearDefault: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val studio = LocalStudioColors.current
    val ext = remember(file.name) { OpenWithEngine.extensionKey(file.name) }
    val mime = remember(file.name) { OpenWithEngine.detectMimeType(file.name) }
    val internalHandlers = remember(file.name) { OpenWithEngine.suggestedInternalHandlers(file.name) }
    var rememberDefault by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Buka dengan…", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "${file.name}  •  $mime",
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (ext.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = rememberDefault,
                            onCheckedChange = { rememberDefault = it },
                            modifier = Modifier.testTag("open_with_remember_checkbox")
                        )
                        Text(
                            "Jadikan default untuk .$ext",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        if (!currentDefaultAssociation.isNullOrBlank()) {
                            TextButton(onClick = onClearDefault) {
                                Text("Reset", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                Text("Aplikasi Eksternal Android", style = MaterialTheme.typography.labelLarge, color = cs.primary)
                ExternalForceType.entries.forEach { ft ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, studio.border, RoundedCornerShape(6.dp))
                            .clickable { onOpenExternal(ft, rememberDefault) }
                            .testTag("open_with_ext_${ft.id}"),
                        color = cs.surfaceContainerLow,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp), tint = cs.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ft.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    if (ft == ExternalForceType.AUTO) "MIME: $mime" else "MIME paksa: ${ft.mime}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = studio.border)
                Text("Penampil & Editor Internal AE Manager", style = MaterialTheme.typography.labelLarge, color = cs.primary)
                internalHandlers.forEach { handler ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, studio.border, RoundedCornerShape(6.dp))
                            .clickable { onOpenInternal(handler, rememberDefault) }
                            .testTag("open_with_int_${handler.id}"),
                        color = cs.surfaceContainerLow,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                            Text(handler.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(handler.description, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            OutlinedButton(
                onClick = onShare,
                modifier = Modifier.heightIn(min = 48.dp).testTag("open_with_share_button")
            ) {
                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Bagikan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Tutup")
            }
        }
    )
}

@Composable
fun AudioVideoPreviewDialog(
    file: File,
    onDismiss: () -> Unit
) {
    val isVideo = remember(file.name) {
        file.extension.lowercase(Locale.ROOT) in setOf("mp4", "mkv", "mov", "webm", "avi", "3gp")
    }
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        },
        text = {
            if (isVideo) {
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            val controller = MediaController(ctx)
                            controller.setAnchorView(this)
                            setMediaController(controller)
                            setVideoURI(Uri.fromFile(file))
                            start()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(240.dp)
                )
            } else {
                var playing by remember { mutableStateOf(false) }
                var positionMs by remember { mutableIntStateOf(0) }
                var durationMs by remember { mutableIntStateOf(1) }
                var errorMsg by remember { mutableStateOf<String?>(null) }

                val player = remember(file.absolutePath) {
                    runCatching {
                        MediaPlayer().apply {
                            setDataSource(file.absolutePath)
                            prepare()
                            durationMs = duration.coerceAtLeast(1)
                        }
                    }.onFailure { errorMsg = it.message }.getOrNull()
                }

                DisposableEffect(player) {
                    onDispose {
                        runCatching {
                            if (player?.isPlaying == true) player.stop()
                            player?.release()
                        }
                    }
                }

                LaunchedEffect(playing, player) {
                    while (playing && player != null) {
                        positionMs = runCatching { player.currentPosition }.getOrDefault(0)
                        if (!runCatching { player.isPlaying }.getOrDefault(false)) {
                            playing = false
                        }
                        delay(250L)
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (errorMsg != null) {
                        Text("Tidak dapat memutar audio: $errorMsg", color = cs.error, style = MaterialTheme.typography.bodySmall)
                    } else {
                        LinearProgressIndicator(
                            progress = { (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            "${MediaMetadataAndExifEngine.formatDurationMs(positionMs.toLong())} / ${MediaMetadataAndExifEngine.formatDurationMs(durationMs.toLong())}",
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Button(
                            onClick = {
                                player?.let { p ->
                                    if (p.isPlaying) {
                                        p.pause()
                                        playing = false
                                    } else {
                                        p.start()
                                        playing = true
                                    }
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (playing) "Jeda" else "Putar")
                        }
                    }
                }
            }
        },
        confirmButton = {
            OutlinedButton(
                onClick = { OpenWithEngine.openExternal(context, file) },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Pemutar Eksternal")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Tutup")
            }
        }
    )
}

@Composable
fun ExifMetadataDialog(
    file: File,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    var report by remember(file.absolutePath) { mutableStateOf<MediaExifReport?>(null) }

    LaunchedEffect(file.absolutePath) {
        report = withContext(Dispatchers.IO) { MediaMetadataAndExifEngine.readReport(file) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Metadata & EXIF", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) },
        text = {
            val r = report
            if (r == null) {
                Text("Membaca metadata...")
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(r.fileName, fontWeight = FontWeight.SemiBold)
                    if (r.fields.isEmpty()) {
                        Text(
                            "Tidak ada metadata EXIF atau tag media yang ditemukan pada file ini.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    } else {
                        r.fields.forEach { field ->
                            Row(
                                modifier = Modifier.fillMaxWidth().border(1.dp, studio.border, RoundedCornerShape(4.dp)).padding(8.dp)
                            ) {
                                Text(
                                    field.key,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(0.45f)
                                )
                                Text(
                                    field.value,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.weight(0.55f)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val isImg = report?.isImage == true
            if (isImg) {
                Button(
                    onClick = {
                        scope.launch {
                            val res = withContext(Dispatchers.IO) { MediaMetadataAndExifEngine.stripExif(file) }
                            res.onSuccess { count ->
                                report = withContext(Dispatchers.IO) { MediaMetadataAndExifEngine.readReport(file) }
                                onMessage("$count tag EXIF/GPS berhasil dibersihkan.")
                            }.onFailure {
                                onMessage("Gagal menghapus EXIF: ${it.message}")
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("strip_exif_button")
                ) {
                    Text("Hapus EXIF/GPS")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Tutup")
            }
        }
    )
}

@Composable
fun PatternSelectDialog(
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    var pattern by remember { mutableStateOf("*.apk") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pilih Berdasarkan Pola / Mask") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Gunakan wildcard * dan ?, contoh: *.apk, *.zip, log_*, atau *backup*.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    label = { Text("Pola") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("pattern_select_input")
                )
            }
        },
        confirmButton = {
            Button(
                enabled = pattern.isNotBlank(),
                onClick = { onSelect(pattern.trim()) },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Pilih")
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
fun SetTimestampDialog(
    currentMillis: Long,
    onDismiss: () -> Unit,
    onApply: (Long) -> Unit
) {
    val formatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US) }
    var text by remember(currentMillis) {
        mutableStateOf(formatter.format(Date(if (currentMillis > 0L) currentMillis else System.currentTimeMillis())))
    }
    var parseError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ubah Waktu File (Touch)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        parseError = null
                    },
                    label = { Text("Format: yyyy-MM-dd HH:mm:ss") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (parseError != null) {
                    Text(parseError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(
                    onClick = {
                        text = formatter.format(Date())
                        parseError = null
                    }
                ) {
                    Text("Set ke Sekarang")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = runCatching { formatter.parse(text.trim())?.time }.getOrNull()
                    if (parsed == null) {
                        parseError = "Format tanggal tidak valid."
                    } else {
                        onApply(parsed)
                    }
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Terapkan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Batal")
            }
        }
    )
}

data class CommandAction(
    val id: String,
    val title: String,
    val category: String,
    val subtitle: String,
    val onExecute: () -> Unit
)

@Composable
fun CommandPaletteDialog(
    actions: List<CommandAction>,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, actions) {
        if (query.isBlank()) actions
        else {
            val q = query.trim().lowercase(Locale.ROOT)
            actions.filter {
                it.title.lowercase(Locale.ROOT).contains(q) ||
                    it.category.lowercase(Locale.ROOT).contains(q) ||
                    it.subtitle.lowercase(Locale.ROOT).contains(q)
            }
        }
    }
    val cs = MaterialTheme.colorScheme
    val studio = LocalStudioColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Command Palette", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Cari perintah atau alat...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("command_palette_input")
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filtered, key = { it.id }) { action ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, studio.border, RoundedCornerShape(6.dp))
                                .clickable {
                                    onDismiss()
                                    action.onExecute()
                                }
                                .testTag("cmd_${action.id}"),
                            color = cs.surfaceContainerLow,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        action.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        action.category,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.primary
                                    )
                                }
                                if (action.subtitle.isNotBlank()) {
                                    Text(
                                        action.subtitle,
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
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Tutup")
            }
        }
    )
}

@Composable
fun TransferQueueDialog(
    onDismiss: () -> Unit
) {
    val jobs by TransferQueueManager.jobs.collectAsState()
    val logs by TransferQueueManager.logs.collectAsState()
    val cs = MaterialTheme.colorScheme
    val studio = LocalStudioColors.current
    var activeTab by remember { mutableIntStateOf(0) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Antrian & Log Operasi", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                IconButton(onClick = {
                    if (activeTab == 0) TransferQueueManager.clearFinished() else TransferQueueManager.clearLogs()
                }) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = "Bersihkan riwayat")
                }
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                TabRow(selectedTabIndex = activeTab) {
                    Tab(selected = activeTab == 0, onClick = { activeTab = 0 }, text = { Text("Transfer (${jobs.size})") })
                    Tab(selected = activeTab == 1, onClick = { activeTab = 1 }, text = { Text("Log (${logs.size})") })
                }
                Spacer(Modifier.height(8.dp))
                if (activeTab == 0) {
                    if (jobs.isEmpty()) {
                        Text("Belum ada tugas transfer.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(jobs, key = { it.id }) { job ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth().border(1.dp, studio.border, RoundedCornerShape(6.dp)),
                                    color = cs.surfaceContainerLow,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(job.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                            when (job.status) {
                                                TransferStatus.RUNNING, TransferStatus.QUEUED -> IconButton(
                                                    onClick = { TransferQueueManager.cancel(job.id) }
                                                ) {
                                                    Icon(Icons.Filled.Cancel, contentDescription = "Batalkan")
                                                }
                                                TransferStatus.COMPLETED -> Icon(Icons.Filled.CheckCircle, contentDescription = "Selesai", tint = studio.verified)
                                                TransferStatus.FAILED, TransferStatus.CANCELLED -> Icon(Icons.Filled.Error, contentDescription = "Gagal", tint = cs.error)
                                            }
                                        }
                                        if (job.status == TransferStatus.RUNNING) {
                                            LinearProgressIndicator(progress = { job.progress }, modifier = Modifier.fillMaxWidth())
                                        }
                                        Text(
                                            "${job.sourceLabel} → ${job.destinationLabel}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (job.detail.isNotBlank()) {
                                            Text(job.detail, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (logs.isEmpty()) {
                        Text("Belum ada log operasi.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    } else {
                        val df = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(logs, key = { it.id }) { log ->
                                Column(
                                    modifier = Modifier.fillMaxWidth().border(1.dp, studio.border, RoundedCornerShape(4.dp)).padding(8.dp)
                                ) {
                                    Text(
                                        "[${df.format(Date(log.timestampMillis))}] ${log.action}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (log.success) studio.verified else cs.error
                                    )
                                    Text(log.summary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Tutup")
            }
        }
    )
}
