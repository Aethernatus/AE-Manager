package com.example.ui.screens.files

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.pdf.PdfRenderer
import android.database.sqlite.SQLiteDatabase
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.tools.ScriptExecMode
import com.example.core.tools.ShellScriptEngine
import com.example.core.tools.formatCompactBytes
import com.example.ui.components.StudioBadge
import com.example.ui.components.studioTextFieldColors
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalStudioColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Full-screen offline Image Viewer with pinch-to-zoom, pan, double-tap reset, and 90° rotation.
 */
@Composable
fun ImageViewerDialog(
    file: File,
    onDismiss: () -> Unit
) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    var bitmap by remember(file.absolutePath) { mutableStateOf<Bitmap?>(null) }
    var naturalSize by remember(file.absolutePath) { mutableStateOf<Pair<Int, Int>?>(null) }
    var errorMsg by remember(file.absolutePath) { mutableStateOf<String?>(null) }

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var rotationDeg by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(file.absolutePath) {
        withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                naturalSize = bounds.outWidth to bounds.outHeight
                val maxDim = max(bounds.outWidth, bounds.outHeight)
                var sample = 1
                while (maxDim / sample > 2048) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(file.absolutePath, opts)
                    ?: throw IllegalStateException("Format gambar tidak didukung atau file rusak.")
            }.onSuccess { bmp ->
                bitmap = bmp
            }.onFailure { err ->
                errorMsg = err.message ?: "Gagal membuka gambar."
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(color = cs.background, modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(color = studio.toolbar, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onDismiss, modifier = Modifier.testTag("viewer_close")) {
                            Icon(Icons.Outlined.Close, contentDescription = "Tutup")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val dimText = naturalSize?.let { "${it.first}×${it.second} • " } ?: ""
                            Text(
                                text = "$dimText${formatCompactBytes(file.length())}",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { rotationDeg = (rotationDeg + 90f) % 360f }) {
                            Icon(Icons.Outlined.RotateRight, contentDescription = "Putar 90 derajat")
                        }
                        IconButton(onClick = { scale = 1f; offset = Offset.Zero; rotationDeg = 0f }) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Reset zoom")
                        }
                    }
                }
                HorizontalDivider(color = studio.border)

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.2f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                }
                            )
                        }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(0.8f, 6f)
                                scale = nextScale
                                offset = if (nextScale > 1f) offset + pan else Offset.Zero
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val bmp = bitmap
                    when {
                        errorMsg != null -> Text(errorMsg ?: "", color = cs.error, modifier = Modifier.padding(24.dp))
                        bmp == null -> Text("Memuat gambar…", color = cs.onSurfaceVariant)
                        else -> Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = file.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offset.x
                                    translationY = offset.y
                                    rotationZ = rotationDeg
                                }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Offline Font Viewer for `.ttf` and `.otf` files with live editable sample text and size slider.
 */
@Composable
fun FontViewerDialog(
    file: File,
    onDismiss: () -> Unit
) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    var fontFamily by remember(file.absolutePath) { mutableStateOf<FontFamily?>(null) }
    var errorMsg by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var sampleText by remember {
        mutableStateOf("AE Manager 0123456789\nThe quick brown fox jumps over the lazy dog.\nContoh huruf besar & kecil: Aa Bb Cc Xx Yy Zz")
    }
    var fontSizeSp by remember { mutableFloatStateOf(24f) }

    LaunchedEffect(file.absolutePath) {
        withContext(Dispatchers.IO) {
            runCatching {
                val tf = Typeface.createFromFile(file)
                FontFamily(tf)
            }.onSuccess { fontFamily = it }
                .onFailure { errorMsg = "Gagal memuat font: ${it.message}" }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(color = cs.background, modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(color = studio.toolbar, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Outlined.Close, contentDescription = "Tutup")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Font • ${formatCompactBytes(file.length())}", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                    }
                }
                HorizontalDivider(color = studio.border)

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Ukuran: ${fontSizeSp.roundToInt()} sp", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                        Slider(
                            value = fontSizeSp,
                            onValueChange = { fontSizeSp = it },
                            valueRange = 12f..56f,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    OutlinedTextField(
                        value = sampleText,
                        onValueChange = { sampleText = it },
                        label = { Text("Teks contoh") },
                        minLines = 2,
                        maxLines = 5,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Surface(
                        color = studio.codeSurface,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, studio.border),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp)
                    ) {
                        Box(modifier = Modifier.padding(16.dp)) {
                            when {
                                errorMsg != null -> Text(errorMsg ?: "", color = cs.error)
                                fontFamily == null -> Text("Memuat font…", color = cs.onSurfaceVariant)
                                else -> Text(
                                    text = sampleText,
                                    fontFamily = fontFamily,
                                    fontSize = fontSizeSp.sp,
                                    lineHeight = (fontSizeSp * 1.35f).sp,
                                    color = cs.onSurface
                                )
                            }
                        }
                    }

                    fontFamily?.let { ff ->
                        Surface(
                            color = cs.surfaceContainerLow,
                            shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, studio.border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Pratinjau Skala", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                                listOf(12, 16, 20, 28, 36).forEach { sz ->
                                    Text(
                                        text = "${sz}sp — ABC abc 0123",
                                        fontFamily = ff,
                                        fontSize = sz.sp,
                                        color = cs.onSurface,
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

/**
 * Offline PDF Viewer backed by Android's native `PdfRenderer`.
 */
@Composable
fun PdfViewerDialog(
    file: File,
    onDismiss: () -> Unit
) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    var pageIndex by remember(file.absolutePath) { mutableIntStateOf(0) }
    var pageCount by remember(file.absolutePath) { mutableIntStateOf(0) }
    var currentBitmap by remember(file.absolutePath) { mutableStateOf<Bitmap?>(null) }
    var errorMsg by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var zoomFactor by remember { mutableFloatStateOf(1f) }
    var rendererState by remember(file.absolutePath) { mutableStateOf<Pair<ParcelFileDescriptor, PdfRenderer>?>(null) }

    DisposableEffect(file.absolutePath) {
        val opened = runCatching {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(pfd)
            pfd to renderer
        }
        opened.onSuccess { pair ->
            rendererState = pair
            pageCount = pair.second.pageCount
        }.onFailure { err ->
            errorMsg = "Gagal membuka PDF: ${err.message}"
        }
        onDispose {
            currentBitmap?.recycle()
            currentBitmap = null
            runCatching { rendererState?.second?.close() }
            runCatching { rendererState?.first?.close() }
            rendererState = null
        }
    }

    LaunchedEffect(rendererState, pageIndex) {
        val renderer = rendererState?.second ?: return@LaunchedEffect
        if (pageCount <= 0) return@LaunchedEffect
        val safeIdx = pageIndex.coerceIn(0, pageCount - 1)
        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                renderer.openPage(safeIdx).use { page ->
                    val targetW = (page.width * 2).coerceIn(600, 1800)
                    val targetH = ((page.height.toFloat() / page.width.coerceAtLeast(1)) * targetW).roundToInt().coerceIn(600, 2600)
                    val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    out.eraseColor(android.graphics.Color.WHITE)
                    page.render(out, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    out
                }
            }.getOrNull()
        }
        if (bmp != null) {
            val old = currentBitmap
            currentBitmap = bmp
            if (old != null && old != bmp) old.recycle()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(color = cs.background, modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(color = studio.toolbar, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Outlined.Close, contentDescription = "Tutup")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = if (pageCount > 0) "Halaman ${pageIndex + 1} / $pageCount" else "PDF",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { zoomFactor = (zoomFactor - 0.25f).coerceAtLeast(1f) }) {
                            Icon(Icons.Outlined.ZoomOut, contentDescription = "Perkecil")
                        }
                        IconButton(onClick = { zoomFactor = (zoomFactor + 0.25f).coerceAtMost(3f) }) {
                            Icon(Icons.Outlined.ZoomIn, contentDescription = "Perbesar")
                        }
                    }
                }
                HorizontalDivider(color = studio.border)

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val bmp = currentBitmap
                    when {
                        errorMsg != null -> Text(errorMsg ?: "", color = cs.error)
                        bmp == null -> Text("Merender halaman…", color = cs.onSurfaceVariant)
                        else -> Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Halaman ${pageIndex + 1}",
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier
                                .fillMaxWidth(if (zoomFactor <= 1f) 1f else 1f)
                                .graphicsLayer {
                                    scaleX = zoomFactor
                                    scaleY = zoomFactor
                                }
                        )
                    }
                }

                HorizontalDivider(color = studio.border)
                Surface(color = studio.toolbar, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            enabled = pageIndex > 0,
                            onClick = { pageIndex-- }
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sebelumnya")
                        }
                        Text(
                            text = if (pageCount > 0) "${pageIndex + 1} / $pageCount" else "-",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant
                        )
                        OutlinedButton(
                            enabled = pageIndex < pageCount - 1,
                            onClick = { pageIndex++ }
                        ) {
                            Text("Berikutnya")
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

private data class SqliteQueryResult(
    val columns: List<String>,
    val rows: List<List<String>>,
    val error: String? = null
)

/**
 * Read-only SQLite Database Viewer (`.db`, `.sqlite`, `.sqlite3`) capped at 200 rows.
 */
@Composable
fun SqliteViewerDialog(
    file: File,
    onDismiss: () -> Unit
) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    var tables by remember(file.absolutePath) { mutableStateOf<List<String>>(emptyList()) }
    var activeTable by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var queryText by remember(file.absolutePath) { mutableStateOf("") }
    var result by remember(file.absolutePath) { mutableStateOf<SqliteQueryResult?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    fun runReadOnlyQuery(sql: String) {
        val trimmed = sql.trim()
        val lower = trimmed.lowercase()
        val allowed = lower.startsWith("select") || lower.startsWith("pragma") || lower.startsWith("explain")
        if (!allowed) {
            result = SqliteQueryResult(emptyList(), emptyList(), "Hanya kueri baca (SELECT / PRAGMA / EXPLAIN) yang diizinkan.")
            return
        }
        scope.launch {
            isBusy = true
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                        db.rawQuery(trimmed, null).use { cursor ->
                            val cols = cursor.columnNames.toList()
                            val rows = ArrayList<List<String>>()
                            while (cursor.moveToNext() && rows.size < 200) {
                                val row = ArrayList<String>(cols.size)
                                for (i in cols.indices) {
                                    val cell = when (cursor.getType(i)) {
                                        android.database.Cursor.FIELD_TYPE_NULL -> "NULL"
                                        android.database.Cursor.FIELD_TYPE_BLOB -> "<BLOB ${cursor.getBlob(i)?.size ?: 0}B>"
                                        else -> cursor.getString(i) ?: ""
                                    }
                                    row.add(cell)
                                }
                                rows.add(row)
                            }
                            SqliteQueryResult(cols, rows)
                        }
                    }
                }.getOrElse { err ->
                    SqliteQueryResult(emptyList(), emptyList(), err.message ?: "Gagal menjalankan kueri.")
                }
            }
            isBusy = false
            result = res
        }
    }

    LaunchedEffect(file.absolutePath) {
        isBusy = true
        val discovered = withContext(Dispatchers.IO) {
            runCatching {
                SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                    db.rawQuery(
                        "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name",
                        null
                    ).use { cursor ->
                        buildList {
                            while (cursor.moveToNext()) add(cursor.getString(0))
                        }
                    }
                }
            }.getOrElse { emptyList() }
        }
        isBusy = false
        tables = discovered
        if (discovered.isNotEmpty()) {
            val first = discovered.first()
            activeTable = first
            val defaultSql = "SELECT * FROM \"$first\" LIMIT 200"
            queryText = defaultSql
            runReadOnlyQuery(defaultSql)
        } else {
            result = SqliteQueryResult(emptyList(), emptyList(), "Tidak ada tabel pengguna atau file bukan SQLite valid.")
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(color = cs.background, modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(color = studio.toolbar, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Outlined.Close, contentDescription = "Tutup")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("SQLite Read-Only • ${tables.size} tabel", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                    }
                }
                if (isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                HorizontalDivider(color = studio.border)

                if (tables.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(tables) { tbl ->
                            FilterChip(
                                selected = activeTable == tbl,
                                onClick = {
                                    activeTable = tbl
                                    val sql = "SELECT * FROM \"$tbl\" LIMIT 200"
                                    queryText = sql
                                    runReadOnlyQuery(sql)
                                },
                                label = { Text(tbl, maxLines = 1) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = queryText,
                        onValueChange = { queryText = it },
                        label = { Text("Kueri SQL (hanya baca)") },
                        singleLine = true,
                        colors = studioTextFieldColors(),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = !isBusy && queryText.isNotBlank(),
                        onClick = { runReadOnlyQuery(queryText) }
                    ) {
                        Text("Jalankan")
                    }
                }

                HorizontalDivider(color = studio.border, modifier = Modifier.padding(top = 6.dp))

                val qr = result
                when {
                    qr == null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("Memuat tabel…", color = cs.onSurfaceVariant)
                    }
                    qr.error != null -> Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp)) {
                        Text(qr.error, color = cs.error, style = MaterialTheme.typography.bodySmall)
                    }
                    else -> {
                        Text(
                            text = "${qr.rows.size} baris ditampilkan (maks 200) • ${qr.columns.size} kolom",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                        val hScroll = rememberScrollState()
                        Column(modifier = Modifier.weight(1f).horizontalScroll(hScroll)) {
                            Row(
                                modifier = Modifier
                                    .background(studio.toolbar)
                                    .padding(vertical = 6.dp)
                            ) {
                                qr.columns.forEach { col ->
                                    Text(
                                        text = col,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.width(140.dp).padding(horizontal = 8.dp)
                                    )
                                }
                            }
                            HorizontalDivider(color = studio.border)
                            LazyColumn(modifier = Modifier.weight(1f)) {
                                items(qr.rows) { row ->
                                    Row(modifier = Modifier.padding(vertical = 6.dp)) {
                                        row.forEach { cell ->
                                            Text(
                                                text = cell,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = cs.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.width(140.dp).padding(horizontal = 8.dp)
                                            )
                                        }
                                    }
                                    HorizontalDivider(color = studio.border)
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
 * Interactive Shell Script Console (`.sh`) with live output streaming, stop/cancel, and sh/su mode.
 */
@Composable
fun ShellScriptDialog(
    file: File,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val studio = LocalStudioColors.current
    val cs = MaterialTheme.colorScheme
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var scriptText by remember(file.absolutePath) {
        mutableStateOf(runCatching { file.readText(Charsets.UTF_8) }.getOrDefault(""))
    }
    var execMode by remember { mutableStateOf(ScriptExecMode.STANDARD) }
    var isRunning by remember { mutableStateOf(false) }
    var exitSummary by remember { mutableStateOf<String?>(null) }
    val consoleLines = remember { mutableStateListOf<String>() }
    val cancelFlag = remember { AtomicBoolean(false) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(consoleLines.size) {
        if (consoleLines.isNotEmpty()) {
            listState.animateScrollToItem(consoleLines.lastIndex)
        }
    }

    DisposableEffect(Unit) {
        onDispose { cancelFlag.set(true) }
    }

    Dialog(
        onDismissRequest = {
            cancelFlag.set(true)
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(color = cs.background, modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(color = studio.toolbar, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { cancelFlag.set(true); onDismiss() }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Tutup")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Konsol Skrip Shell", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                        IconButton(onClick = {
                            clipboard.setText(AnnotatedString(consoleLines.joinToString("\n")))
                            onShowMessage("Log konsol disalin")
                        }) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Salin log")
                        }
                    }
                }
                if (isRunning) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                HorizontalDivider(color = studio.border)

                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ScriptExecMode.entries.forEach { mode ->
                            FilterChip(
                                selected = execMode == mode,
                                enabled = !isRunning,
                                onClick = { execMode = mode },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = scriptText,
                        onValueChange = { scriptText = it },
                        label = { Text("Isi skrip (dapat diedit sementara)") },
                        minLines = 3,
                        maxLines = 6,
                        colors = studioTextFieldColors(),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!isRunning) {
                            Button(
                                onClick = {
                                    consoleLines.clear()
                                    exitSummary = null
                                    cancelFlag.set(false)
                                    isRunning = true
                                    activeJob = scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            ShellScriptEngine.runScript(
                                                scriptText = scriptText,
                                                workingDir = file.parentFile,
                                                mode = execMode,
                                                isCancelled = { cancelFlag.get() },
                                                onLine = { line ->
                                                    scope.launch(Dispatchers.Main) {
                                                        consoleLines.add(line)
                                                    }
                                                }
                                            )
                                        }
                                        isRunning = false
                                        exitSummary = if (res.cancelled) {
                                            "Dibatalkan (${res.durationMs} ms)"
                                        } else {
                                            "Exit ${res.exitCode} • ${res.durationMs} ms"
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("shell_run_button")
                            ) {
                                Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Jalankan")
                            }
                        } else {
                            OutlinedButton(
                                onClick = { cancelFlag.set(true); activeJob?.cancel() }
                            ) {
                                Icon(Icons.Outlined.Stop, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Hentikan")
                            }
                        }
                        exitSummary?.let { summary ->
                            StudioBadge(
                                label = summary,
                                containerColor = cs.surfaceContainerHigh,
                                contentColor = cs.onSurface
                            )
                        }
                    }
                }

                HorizontalDivider(color = studio.border)
                Surface(
                    color = studio.codeSurface,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    if (consoleLines.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(16.dp)) {
                            Text(
                                text = "Output konsol akan tampil di sini saat skrip dijalankan.",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            items(consoleLines) { line ->
                                Text(
                                    text = line,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
