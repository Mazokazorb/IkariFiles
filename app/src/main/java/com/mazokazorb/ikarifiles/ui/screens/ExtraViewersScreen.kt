package com.mazokazorb.ikarifiles.ui.screens

import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.util.LruCache
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.provider.CalendarContract
import android.provider.ContactsContract
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.TextView
import com.github.junrar.Archive
import com.mazokazorb.ikarifiles.model.AppRoute
import com.mazokazorb.ikarifiles.ui.theme.IkariTeal
import com.mazokazorb.ikarifiles.ui.theme.tvFocusHighlight
import com.mazokazorb.ikarifiles.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipFile

// ─── #1 SQLite Read-Only Viewer ────────────────────────────────────────────────
private fun naturalCompare(a: String, b: String): Int {
    var ia = 0
    var ib = 0
    while (ia < a.length && ib < b.length) {
        val ca = a[ia]
        val cb = b[ib]
        if (ca.isDigit() && cb.isDigit()) {
            var ea = ia
            while (ea < a.length && a[ea].isDigit()) ea++
            var eb = ib
            while (eb < b.length && b[eb].isDigit()) eb++
            val sa = a.substring(ia, ea).trimStart('0').ifEmpty { "0" }
            val sb = b.substring(ib, eb).trimStart('0').ifEmpty { "0" }
            if (sa.length != sb.length) return sa.length - sb.length
            val cmp = sa.compareTo(sb)
            if (cmp != 0) return cmp
            ia = ea
            ib = eb
        } else {
            val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (cmp != 0) return cmp
            ia++
            ib++
        }
    }
    return a.length - b.length
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SqliteViewerScreen(path: String, isPt: Boolean, onBack: () -> Unit) {
    val file = remember(path) { File(path) }
    var tables by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedTable by remember { mutableStateOf<String?>(null) }
    var columns by remember { mutableStateOf<List<String>>(emptyList()) }
    var rows by remember { mutableStateOf<List<List<String>>>(emptyList()) }
    var page by remember { mutableIntStateOf(0) }
    var totalRows by remember { mutableIntStateOf(0) }
    var filterQuery by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    val pageSize = 50

    val dbLock = remember(path) { Any() }
    var dbRef by remember(path) { mutableStateOf<SQLiteDatabase?>(null) }
    DisposableEffect(path) {
        onDispose {
            synchronized(dbLock) {
                runCatching { dbRef?.close() }
                dbRef = null
            }
        }
    }
    fun getOrOpenDb(): SQLiteDatabase = synchronized(dbLock) {
        dbRef?.takeIf { it.isOpen } ?: SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY).also { dbRef = it }
    }

    val visibleRows = remember(rows, filterQuery) {
        val q = filterQuery.trim()
        if (q.isEmpty()) rows
        else rows.filter { row -> row.any { it.contains(q, ignoreCase = true) } }
    }

    LaunchedEffect(path) {
        loading = true
        val res = withContext(Dispatchers.IO) {
            runCatching {
                val db = getOrOpenDb()
                val list = mutableListOf<String>()
                db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name", null).use { c ->
                    while (c.moveToNext()) list.add(c.getString(0))
                }
                list
            }
        }
        loading = false
        res.onSuccess {
            tables = it
            selectedTable = it.firstOrNull { t -> !t.startsWith("android_") && !t.startsWith("sqlite_") } ?: it.firstOrNull()
        }.onFailure { errorMsg = it.localizedMessage }
    }

    LaunchedEffect(selectedTable, page) {
        val tbl = selectedTable ?: return@LaunchedEffect
        loading = true
        val res = withContext(Dispatchers.IO) {
            runCatching {
                val db = getOrOpenDb()
                val safeTbl = tbl.replace("\"", "\"\"")
                var count = 0
                db.rawQuery("SELECT COUNT(*) FROM \"$safeTbl\"", null).use { c ->
                    if (c.moveToFirst()) count = c.getInt(0)
                }
                val cols = mutableListOf<String>()
                val data = mutableListOf<List<String>>()
                db.rawQuery("SELECT * FROM \"$safeTbl\" LIMIT $pageSize OFFSET ${page * pageSize}", null).use { c ->
                    for (i in 0 until c.columnCount) cols.add(c.getColumnName(i))
                    while (c.moveToNext()) {
                        data.add((0 until c.columnCount).map { i ->
                            when (c.getType(i)) {
                                android.database.Cursor.FIELD_TYPE_NULL -> "NULL"
                                android.database.Cursor.FIELD_TYPE_BLOB -> "<BLOB ${c.getBlob(i).size}B>"
                                else -> c.getString(i).orEmpty()
                            }
                        })
                    }
                }
                Triple(count, cols, data)
            }
        }
        loading = false
        res.onSuccess { (cnt, cols, data) ->
            totalRows = cnt; columns = cols; rows = data; errorMsg = null
        }.onFailure { errorMsg = it.localizedMessage }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.tvFocusHighlight(CircleShape)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null)
                    }
                },
                title = {
                    Column {
                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("SQLite • ${tables.size} ${if (isPt) "tabelas" else "tables"} • ${FormatUtils.formatBytes(file.length())}", fontSize = 11.sp, color = IkariTeal)
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (tables.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    tables.forEach { t ->
                        FilterChip(
                            selected = t == selectedTable,
                            onClick = { selectedTable = t; page = 0 },
                            label = { Text(t, fontSize = 12.sp) },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(10.dp))
                        )
                    }
                }
            }
            if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = IkariTeal)
            errorMsg?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(14.dp)) }

            if (selectedTable != null && errorMsg == null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        if (isPt) "$totalRows registro(s) • pág. ${page + 1}" else "$totalRows row(s) • p. ${page + 1}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row {
                        TextButton(enabled = page > 0, onClick = { page-- }, modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))) {
                            Text(if (isPt) "Anterior" else "Prev")
                        }
                        TextButton(enabled = (page + 1) * pageSize < totalRows, onClick = { page++ }, modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))) {
                            Text(if (isPt) "Próxima" else "Next")
                        }
                    }
                }
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    singleLine = true,
                    placeholder = { Text(if (isPt) "Filtrar nesta página..." else "Filter this page...", fontSize = 12.sp) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                    shape = RoundedCornerShape(10.dp),
                    trailingIcon = {
                        if (filterQuery.isNotEmpty()) {
                            IconButton(onClick = { filterQuery = "" }) {
                                Icon(Icons.Rounded.Close, null, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                )
                val hScroll = rememberScrollState()
                SelectionContainer {
                    LazyColumn(modifier = Modifier.fillMaxSize().horizontalScroll(hScroll), contentPadding = PaddingValues(12.dp)) {
                        item {
                            Row(
                                modifier = Modifier.background(IkariTeal.copy(alpha = 0.2f), RoundedCornerShape(6.dp)).padding(8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                columns.forEach { col ->
                                    Text(col, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.width(120.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        itemsIndexed(visibleRows) { idx, row ->
                            Row(
                                modifier = Modifier
                                    .background(if (idx % 2 == 0) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                row.forEach { cell ->
                                    Text(cell, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(120.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ─── #4 Font Viewer (TTF / OTF) ───────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FontViewerScreen(path: String, isPt: Boolean, onBack: () -> Unit) {
    val file = remember(path) { File(path) }
    val typeface = remember(path) { runCatching { Typeface.createFromFile(file) }.getOrNull() }
    var sampleText by remember {
        mutableStateOf(
            if (isPt) "A rápida raposa marrom salta sobre o cão preguiçoso."
            else "The quick brown fox jumps over the lazy dog."
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.tvFocusHighlight(CircleShape)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null)
                    }
                },
                title = {
                    Column {
                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("${file.extension.uppercase()} • ${FormatUtils.formatBytes(file.length())}", fontSize = 11.sp, color = IkariTeal)
                    }
                }
            )
        }
    ) { padding ->
        if (typeface == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(if (isPt) "Não foi possível carregar esta fonte." else "Could not load this font.")
            }
            return@Scaffold
        }
        val textColor = MaterialTheme.colorScheme.onSurface
        val colorInt = android.graphics.Color.argb(
            (textColor.alpha * 255).toInt(),
            (textColor.red * 255).toInt(),
            (textColor.green * 255).toInt(),
            (textColor.blue * 255).toInt()
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                OutlinedTextField(
                    value = sampleText,
                    onValueChange = { sampleText = it },
                    label = { Text(if (isPt) "Texto de amostra" else "Sample text") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            items(listOf(14f, 18f, 24f, 32f, 42f)) { sz ->
                Column {
                    Text("${sz.toInt()} sp", fontSize = 11.sp, color = IkariTeal)
                    AndroidView(
                        factory = { ctx ->
                            TextView(ctx).apply {
                                this.typeface = typeface
                                setTextColor(colorInt)
                            }
                        },
                        update = { tv ->
                            tv.text = sampleText
                            tv.textSize = sz
                            tv.setTextColor(colorInt)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    HorizontalDivider(modifier = Modifier.padding(top = 8.dp), thickness = 0.5.dp)
                }
            }
            item {
                Text(if (isPt) "Alfabeto e números" else "Alphabet & digits", fontSize = 11.sp, color = IkariTeal)
                AndroidView(
                    factory = { ctx ->
                        TextView(ctx).apply {
                            this.typeface = typeface
                            textSize = 20f
                            setTextColor(colorInt)
                            text = "ABCDEFGHIJKLMNOPQRSTUVWXYZ\nabcdefghijklmnopqrstuvwxyz\n0123456789 !@#\$%&*()-+=?"
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

// ─── #14 Hex Viewer (streaming 4 KB pages) ─────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HexViewerScreen(path: String, isPt: Boolean, onBack: () -> Unit) {
    val file = remember(path) { File(path) }
    val pageBytes = 4096
    val fileLen = remember(path) { file.length() }
    val maxPage = remember(fileLen) { ((fileLen - 1L).coerceAtLeast(0L) / pageBytes).toInt() }
    var page by remember { mutableIntStateOf(0) }
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var rafRef by remember(path) { mutableStateOf<RandomAccessFile?>(null) }
    val rafLock = remember(path) { Any() }
    DisposableEffect(path) {
        onDispose {
            synchronized(rafLock) {
                runCatching { rafRef?.close() }
                rafRef = null
            }
        }
    }

    LaunchedEffect(path, page) {
        lines = withContext(Dispatchers.IO) {
            runCatching {
                val out = mutableListOf<String>()
                synchronized(rafLock) {
                    val raf = rafRef ?: RandomAccessFile(file, "r").also { rafRef = it }
                    val offset = page.toLong() * pageBytes
                    raf.seek(offset)
                    val buf = ByteArray(pageBytes)
                    val read = raf.read(buf).coerceAtLeast(0)
                    var i = 0
                    while (i < read) {
                        val end = (i + 8).coerceAtMost(read)
                        val hexPart = (i until end).joinToString(" ") { "%02X".format(buf[it]) }.padEnd(23, ' ')
                        val asciiPart = (i until end).map { idx ->
                            val b = buf[idx].toInt() and 0xFF
                            if (b in 32..126) b.toChar() else '.'
                        }.joinToString("")
                        out.add("%06X  %s  %s".format(offset + i, hexPart, asciiPart))
                        i += 8
                    }
                }
                out
            }.getOrDefault(emptyList())
        }
    }

    Scaffold(
        modifier = Modifier.onPreviewKeyEvent { ev ->
            if (ev.type == KeyEventType.KeyDown) {
                when (ev.key) {
                    Key.PageDown, Key.MediaNext -> {
                        if (page < maxPage) { page++; true } else false
                    }
                    Key.PageUp, Key.MediaPrevious -> {
                        if (page > 0) { page--; true } else false
                    }
                    else -> false
                }
            } else false
        },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.tvFocusHighlight(CircleShape)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null)
                    }
                },
                title = {
                    Column {
                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("HEX • ${FormatUtils.formatBytes(fileLen)} • ${page + 1}/${maxPage + 1}", fontSize = 11.sp, color = IkariTeal)
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 4.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(enabled = page > 0, onClick = { page-- }, modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))) {
                        Text(if (isPt) "Anterior" else "Prev")
                    }
                    Text("0x%X".format(page.toLong() * pageBytes), fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = IkariTeal)
                    TextButton(enabled = page < maxPage, onClick = { page++ }, modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))) {
                        Text(if (isPt) "Próxima" else "Next")
                    }
                }
            }
        }
    ) { padding ->
        SelectionContainer {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(12.dp)
            ) {
                items(lines) { l ->
                    Text(l, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, lineHeight = 17.sp)
                }
            }
        }
    }
}

// ─── #8 Comic Reader (CBZ / CBR) ───────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComicReaderScreen(path: String, isPt: Boolean, onBack: () -> Unit) {
    val file = remember(path) { File(path) }
    val imgExts = remember { setOf("jpg", "jpeg", "png", "webp", "bmp", "gif") }
    var pageNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var curIndex by remember { mutableIntStateOf(0) }
    var curBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    val isCbr = remember(path) { file.extension.equals("cbr", true) }
    var zipRef by remember(path) { mutableStateOf<ZipFile?>(null) }
    val zipLock = remember(path) { Any() }
    val pageCache = remember(path) { LruCache<Int, Bitmap>(6) }
    DisposableEffect(path) {
        onDispose {
            synchronized(zipLock) {
                runCatching { zipRef?.close() }
                zipRef = null
            }
            pageCache.evictAll()
        }
    }
    fun getOrOpenZip(): ZipFile = synchronized(zipLock) {
        zipRef ?: ZipFile(file).also { zipRef = it }
    }

    suspend fun loadPageBitmap(idx: Int): Bitmap? {
        pageCache.get(idx)?.let { return it }
        val target = pageNames.getOrNull(idx) ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val bytes = if (isCbr) {
                    Archive(file).use { rar ->
                        val h = rar.fileHeaders.firstOrNull { it.fileName == target } ?: return@use null
                        val baos = ByteArrayOutputStream()
                        rar.extractFile(h, baos)
                        baos.toByteArray()
                    }
                } else {
                    synchronized(zipLock) {
                        val zf = getOrOpenZip()
                        val e = zf.getEntry(target) ?: return@synchronized null
                        zf.getInputStream(e).use { it.readBytes() }
                    }
                } ?: return@runCatching null
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                var sample = 1
                while (opts.outWidth / sample > 1800 || opts.outHeight / sample > 2400) sample *= 2
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                if (decoded != null) pageCache.put(idx, decoded)
                decoded
            }.getOrNull()
        }
    }

    LaunchedEffect(path) {
        loading = true
        val res = withContext(Dispatchers.IO) {
            runCatching {
                if (isCbr) {
                    Archive(file).use { rar ->
                        rar.fileHeaders.filter { !it.isDirectory && it.fileName.substringAfterLast('.', "").lowercase() in imgExts }
                            .map { it.fileName }.sortedWith(::naturalCompare)
                    }
                } else {
                    synchronized(zipLock) {
                        val zf = getOrOpenZip()
                        zf.entries().toList().filter { !it.isDirectory && it.name.substringAfterLast('.', "").lowercase() in imgExts }
                            .map { it.name }.sortedWith(::naturalCompare)
                    }
                }
            }
        }
        loading = false
        res.onSuccess { pageNames = it; curIndex = 0 }
            .onFailure { errorMsg = it.localizedMessage }
    }

    LaunchedEffect(pageNames, curIndex) {
        if (pageNames.isEmpty()) return@LaunchedEffect
        curBitmap = loadPageBitmap(curIndex)
        zoom = 1f
        if (curIndex + 1 <= pageNames.lastIndex && pageCache.get(curIndex + 1) == null) {
            loadPageBitmap(curIndex + 1)
        }
        if (curIndex - 1 >= 0 && pageCache.get(curIndex - 1) == null) {
            loadPageBitmap(curIndex - 1)
        }
    }

    Scaffold(
        modifier = Modifier.onPreviewKeyEvent { ev ->
            if (ev.type == KeyEventType.KeyDown) {
                when (ev.key) {
                    Key.PageDown, Key.DirectionRight, Key.MediaNext -> {
                        if (curIndex < pageNames.lastIndex) { curIndex++; true } else false
                    }
                    Key.PageUp, Key.DirectionLeft, Key.MediaPrevious -> {
                        if (curIndex > 0) { curIndex--; true } else false
                    }
                    else -> false
                }
            } else false
        },
        containerColor = Color.Black,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = 0.85f),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.tvFocusHighlight(CircleShape)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null)
                    }
                },
                title = {
                    Text(
                        "${file.name} (${if (pageNames.isEmpty()) 0 else curIndex + 1}/${pageNames.size})",
                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp
                    )
                },
                actions = {
                    IconButton(onClick = { zoom = (zoom - 0.5f).coerceAtLeast(1f) }, modifier = Modifier.tvFocusHighlight(CircleShape)) {
                        Icon(Icons.Rounded.ZoomOut, null)
                    }
                    IconButton(onClick = { zoom = (zoom + 0.5f).coerceAtMost(3f) }, modifier = Modifier.tvFocusHighlight(CircleShape)) {
                        Icon(Icons.Rounded.ZoomIn, null)
                    }
                }
            )
        },
        bottomBar = {
            Surface(color = Color.Black.copy(alpha = 0.85f)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(enabled = curIndex > 0, onClick = { curIndex-- }, modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))) {
                        Text(if (isPt) "Anterior" else "Prev", color = Color.White)
                    }
                    Text("${if (pageNames.isEmpty()) 0 else curIndex + 1} / ${pageNames.size}", color = IkariTeal, fontWeight = FontWeight.Bold)
                    TextButton(enabled = curIndex < pageNames.lastIndex, onClick = { curIndex++ }, modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))) {
                        Text(if (isPt) "Próxima" else "Next", color = Color.White)
                    }
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            val err = errorMsg
            val bmp = curBitmap
            when {
                loading -> CircularProgressIndicator(color = IkariTeal)
                err != null -> Text(err, color = Color.White, modifier = Modifier.padding(20.dp))
                bmp != null -> Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(scaleX = zoom, scaleY = zoom)
                        .clickable { if (curIndex < pageNames.lastIndex) curIndex++ }
                )
                else -> Text(if (isPt) "Nenhuma página encontrada." else "No pages found.", color = Color.White)
            }
        }
    }
}

// ─── #2, #3, #5, #10, #11, #12, #13, #15, #16 Structured Viewer ────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StructuredDataViewerScreen(
    path: String,
    isPt: Boolean,
    onBack: () -> Unit,
    onNavigate: (AppRoute) -> Unit
) {
    val context = LocalContext.current
    val file = remember(path) { File(path) }
    val ext = remember(path) { file.extension.lowercase() }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var vcfList by remember { mutableStateOf<List<VcfContact>>(emptyList()) }
    var icsList by remember { mutableStateOf<List<IcsEvent>>(emptyList()) }
    var tableData by remember { mutableStateOf<DelimitedTable?>(null) }
    var certList by remember { mutableStateOf<List<CertInfo>>(emptyList()) }
    var playlist by remember { mutableStateOf<List<PlaylistEntry>>(emptyList()) }
    var subtitles by remember { mutableStateOf<List<SubtitleCue>>(emptyList()) }
    var fb2Doc by remember { mutableStateOf<OfficeDocumentContent?>(null) }
    var torrent by remember { mutableStateOf<TorrentInfo?>(null) }
    var treeRoot by remember { mutableStateOf<StructuredTreeNode?>(null) }

    LaunchedEffect(path) {
        loading = true
        errorMsg = null
        val res = withContext(Dispatchers.IO) {
            runCatching {
                when (ext) {
                    "vcf" -> vcfList = ExtraFormatParsers.parseVcf(file)
                    "ics" -> icsList = ExtraFormatParsers.parseIcs(file)
                    "csv", "tsv" -> tableData = ExtraFormatParsers.parseDelimited(file)
                    "pem", "crt", "cer", "der" -> certList = ExtraFormatParsers.parseCertificate(file)
                    "m3u", "m3u8", "pls" -> playlist = ExtraFormatParsers.parsePlaylist(file)
                    "srt", "vtt", "ass", "ssa" -> subtitles = ExtraFormatParsers.parseSubtitles(file)
                    "fb2" -> fb2Doc = ExtraFormatParsers.parseFb2(file)
                    "torrent" -> torrent = ExtraFormatParsers.parseTorrent(file)
                    "json" -> treeRoot = ExtraFormatParsers.parseJsonTree(file)
                    "xml" -> treeRoot = ExtraFormatParsers.parseXmlTree(file)
                    else -> throw UnsupportedOperationException("Formato não suportado: .$ext")
                }
            }
        }
        loading = false
        res.onFailure { errorMsg = it.localizedMessage }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.tvFocusHighlight(CircleShape)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null)
                    }
                },
                title = {
                    Column {
                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("${ext.uppercase()} • ${FormatUtils.formatBytes(file.length())}", fontSize = 11.sp, color = IkariTeal)
                    }
                },
                actions = {
                    IconButton(onClick = { FormatUtils.openExternal(context, file) }, modifier = Modifier.tvFocusHighlight(CircleShape)) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = if (isPt) "Abrir com..." else "Open with...")
                    }
                }
            )
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                loading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = IkariTeal)
                errorMsg != null -> Text(errorMsg.orEmpty(), color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center).padding(20.dp))
                ext == "vcf" -> LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(vcfList) { c ->
                        Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(c.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                if (c.org.isNotBlank()) Text(c.org, fontSize = 12.sp, color = IkariTeal)
                                c.phones.forEach { Text("☎ $it", fontSize = 13.sp) }
                                c.emails.forEach { Text("✉ $it", fontSize = 13.sp) }
                                if (c.note.isNotBlank()) Text(c.note, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                TextButton(onClick = {
                                    val intent = Intent(Intent.ACTION_INSERT).apply {
                                        type = ContactsContract.RawContacts.CONTENT_TYPE
                                        putExtra(ContactsContract.Intents.Insert.NAME, c.name)
                                        c.phones.firstOrNull()?.let { putExtra(ContactsContract.Intents.Insert.PHONE, it) }
                                        c.emails.firstOrNull()?.let { putExtra(ContactsContract.Intents.Insert.EMAIL, it) }
                                    }
                                    runCatching { context.startActivity(intent) }
                                }, modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))) {
                                    Text(if (isPt) "Salvar na agenda" else "Add to contacts")
                                }
                            }
                        }
                    }
                }
                ext == "ics" -> LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(icsList) { ev ->
                        Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(ev.summary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                if (ev.start.isNotBlank()) Text("${ev.start}${if (ev.end.isNotBlank()) " → ${ev.end}" else ""}", fontSize = 13.sp, color = IkariTeal)
                                if (ev.location.isNotBlank()) Text(ev.location, fontSize = 13.sp)
                                if (ev.organizer.isNotBlank()) Text(ev.organizer, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (ev.description.isNotBlank()) Text(ev.description, fontSize = 13.sp)
                                TextButton(onClick = {
                                    val intent = Intent(Intent.ACTION_INSERT).apply {
                                        data = CalendarContract.Events.CONTENT_URI
                                        putExtra(CalendarContract.Events.TITLE, ev.summary)
                                        if (ev.location.isNotBlank()) putExtra(CalendarContract.Events.EVENT_LOCATION, ev.location)
                                        if (ev.description.isNotBlank()) putExtra(CalendarContract.Events.DESCRIPTION, ev.description)
                                    }
                                    runCatching { context.startActivity(intent) }
                                }, modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))) {
                                    Text(if (isPt) "Adicionar ao calendário" else "Add to calendar")
                                }
                            }
                        }
                    }
                }
                ext == "csv" || ext == "tsv" -> tableData?.let { tbl ->
                    val hScroll = rememberScrollState()
                    SelectionContainer {
                        LazyColumn(modifier = Modifier.fillMaxSize().horizontalScroll(hScroll), contentPadding = PaddingValues(12.dp)) {
                            item {
                                Row(
                                    modifier = Modifier.background(IkariTeal.copy(alpha = 0.2f), RoundedCornerShape(6.dp)).padding(8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    tbl.headers.forEach { h ->
                                        Text(h, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.width(120.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            itemsIndexed(tbl.rows) { idx, row ->
                                Row(
                                    modifier = Modifier
                                        .background(if (idx % 2 == 0) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    row.forEach { cell ->
                                        Text(cell, fontSize = 12.sp, modifier = Modifier.width(120.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
                ext in setOf("pem", "crt", "cer", "der") -> LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(certList) { cert ->
                        Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            SelectionContainer {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(if (isPt) "Titular" else "Subject", fontSize = 11.sp, color = IkariTeal)
                                    Text(cert.subject, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    Text(if (isPt) "Emissor" else "Issuer", fontSize = 11.sp, color = IkariTeal)
                                    Text(cert.issuer, fontSize = 13.sp)
                                    Text("${if (isPt) "Validade" else "Validity"}: ${cert.validFrom} → ${cert.validUntil}", fontSize = 12.sp)
                                    Text("${if (isPt) "Algoritmo" else "Algorithm"}: ${cert.algorithm} • Serial: ${cert.serialHex}", fontSize = 12.sp)
                                    Text("SHA-256: ${cert.sha256}", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                    Text("SHA-1: ${cert.sha1}", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                }
                            }
                        }
                    }
                }
                ext in setOf("m3u", "m3u8", "pls") -> LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(playlist) { idx, entry ->
                        Card(
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().tvFocusHighlight(RoundedCornerShape(10.dp)).clickable {
                                val extTarget = entry.target.substringAfterLast('.', "").lowercase()
                                val route = if (extTarget in setOf("mp4", "mkv", "webm", "avi", "mov", "m3u8", "ts")) {
                                    AppRoute.VideoPlayer(entry.target)
                                } else {
                                    AppRoute.MusicPlayer(entry.target)
                                }
                                onNavigate(route)
                            }
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${idx + 1}", fontWeight = FontWeight.Bold, color = IkariTeal, modifier = Modifier.width(28.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(entry.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(entry.target, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Icon(Icons.Rounded.PlayArrow, null, tint = IkariTeal)
                            }
                        }
                    }
                }
                ext in setOf("srt", "vtt", "ass", "ssa") -> SelectionContainer {
                    LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(subtitles) { cue ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                                    .padding(10.dp)
                            ) {
                                Text("${cue.index}  •  ${cue.timing}", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = IkariTeal)
                                Spacer(Modifier.height(2.dp))
                                Text(cue.text, fontSize = 14.sp)
                            }
                        }
                    }
                }
                ext == "fb2" -> fb2Doc?.let { doc ->
                    val blocks = doc.sections.firstOrNull()?.blocks.orEmpty()
                    SelectionContainer {
                        LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            doc.sections.firstOrNull()?.title?.let { title ->
                                item { Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = IkariTeal) }
                            }
                            items(blocks) { b ->
                                when (b) {
                                    is OfficeBlock.Heading -> Text(b.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                                    is OfficeBlock.Paragraph -> Text(b.text, fontSize = 15.sp, lineHeight = 22.sp)
                                    else -> Unit
                                }
                            }
                        }
                    }
                }
                ext == "torrent" -> torrent?.let { t ->
                    LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item {
                            Card(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(t.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                    Text("${if (isPt) "Tamanho total" else "Total size"}: ${FormatUtils.formatBytes(t.totalSizeBytes)}", fontSize = 13.sp, color = IkariTeal)
                                    if (t.createdBy.isNotBlank()) Text("${if (isPt) "Criado por" else "Created by"}: ${t.createdBy}", fontSize = 12.sp)
                                    if (t.comment.isNotBlank()) Text(t.comment, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        item {
                            Text("${if (isPt) "Arquivos" else "Files"} (${t.files.size})", fontWeight = FontWeight.SemiBold, color = IkariTeal)
                        }
                        items(t.files) { f ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(f.path, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.width(8.dp))
                                Text(FormatUtils.formatBytes(f.sizeBytes), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (t.trackers.isNotEmpty()) {
                            item {
                                Spacer(Modifier.height(6.dp))
                                Text("${if (isPt) "Rastreadores" else "Trackers"} (${t.trackers.size})", fontWeight = FontWeight.SemiBold, color = IkariTeal)
                            }
                            items(t.trackers) { tr ->
                                Text(tr, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                ext == "json" || ext == "xml" -> treeRoot?.let { root ->
                    LazyColumn(contentPadding = PaddingValues(12.dp)) {
                        item { TreeNodeItem(root, 0) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TreeNodeItem(node: StructuredTreeNode, depth: Int) {
    var expanded by remember { mutableStateOf(depth < 1) }
    Column(modifier = Modifier.fillMaxWidth().padding(start = (depth * 14).dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = node.children.isNotEmpty()) { expanded = !expanded }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (node.children.isNotEmpty()) {
                Icon(
                    if (expanded) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,
                    null,
                    tint = IkariTeal,
                    modifier = Modifier.size(18.dp)
                )
            } else {
                Spacer(Modifier.width(18.dp))
            }
            Text(node.key, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
            if (node.valuePreview.isNotBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    node.valuePreview,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (expanded) {
            node.children.forEach { child -> TreeNodeItem(child, depth + 1) }
        }
    }
}
