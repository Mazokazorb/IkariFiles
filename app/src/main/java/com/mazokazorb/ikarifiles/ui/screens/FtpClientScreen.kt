package com.mazokazorb.ikarifiles.ui.screens

import androidx.compose.foundation.shape.CircleShape
import android.os.Environment
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mazokazorb.ikarifiles.data.PrefsStore
import com.mazokazorb.ikarifiles.ftp.DiscoveredFtpHost
import com.mazokazorb.ikarifiles.ftp.FtpClient
import com.mazokazorb.ikarifiles.ftp.FtpConnectionParams
import com.mazokazorb.ikarifiles.ftp.FtpDiscovery
import com.mazokazorb.ikarifiles.model.AppRoute
import com.mazokazorb.ikarifiles.ftp.FtpClientSession
import com.mazokazorb.ikarifiles.ftp.FtpStreamProxy
import com.mazokazorb.ikarifiles.ftp.MediaHttpServer
import com.mazokazorb.ikarifiles.ftp.QrHelper
import com.mazokazorb.ikarifiles.model.FileCategory
import com.mazokazorb.ikarifiles.model.FtpRemoteEntry
import com.mazokazorb.ikarifiles.model.SortBy
import com.mazokazorb.ikarifiles.model.classifyExtension
import com.mazokazorb.ikarifiles.ui.theme.IkariMint
import com.mazokazorb.ikarifiles.ui.theme.IkariTeal
import com.mazokazorb.ikarifiles.ui.theme.LocalIsTv
import com.mazokazorb.ikarifiles.ui.theme.tvFocusHighlight
import androidx.compose.ui.input.key.onKeyEvent
import com.mazokazorb.ikarifiles.util.TransferQueueManager
import com.mazokazorb.ikarifiles.ui.components.UnifiedSearchFilterBar
import com.mazokazorb.ikarifiles.ui.components.FileConflictHelper
import com.mazokazorb.ikarifiles.ui.components.UnifiedFilterState
import com.mazokazorb.ikarifiles.util.FormatUtils
import com.mazokazorb.ikarifiles.util.OfficeTextExtractor
import com.mazokazorb.ikarifiles.util.SplitApkInstaller
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FtpClientScreen(
    initialUrl: String?,
    prefs: PrefsStore,
    isPt: Boolean,
    onBack: () -> Unit,
    onOpenScanner: () -> Unit,
    onNavigate: (AppRoute) -> Unit = { _ -> }
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val client = FtpClientSession.client
    val streamProxy = FtpClientSession.streamProxy

    var savedRemotes by remember { mutableStateOf(prefs.savedFtpRemotes) }
    var showConfigDialog by remember { mutableStateOf(false) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var editingParams by remember { mutableStateOf<FtpConnectionParams?>(null) }
    var connected by remember { mutableStateOf(FtpClientSession.connected) }
    var connectedLabel by remember { mutableStateOf(FtpClientSession.connectedLabel) }
    var connectedHost by remember { mutableStateOf(FtpClientSession.connectedHost) }
    var connectedHttpPort by remember { mutableIntStateOf(FtpClientSession.connectedHttpPort) }
    var currentPath by remember { mutableStateOf(FtpClientSession.currentPath) }
    var remoteEntries by remember { mutableStateOf(FtpClientSession.remoteEntries) }
    var loading by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var showMkdir by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FtpRemoteEntry?>(null) }
    var detailsTarget by remember { mutableStateOf<FtpRemoteEntry?>(null) }
    var deleteConfirmTargets by remember { mutableStateOf<List<FtpRemoteEntry>>(emptyList()) }
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    var showUploadPicker by remember { mutableStateOf(false) }
    var showUploadFolderPicker by remember { mutableStateOf(false) }
    var showDownloadDestPicker by remember { mutableStateOf(false) }
    var pendingDownloadEntries by remember { mutableStateOf<List<FtpRemoteEntry>>(emptyList()) }
    var pendingDownloadConflict by remember { mutableStateOf<Pair<FtpRemoteEntry, File>?>(null) }
    var showSyncDestPicker by remember { mutableStateOf(false) }
    val selectionBarFocusRequester = remember { FocusRequester() }
    var imagePreview by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }

    var discoveredHosts by remember { mutableStateOf<List<DiscoveredFtpHost>>(emptyList()) }
    var scanningLan by remember { mutableStateOf(false) }

    // Overflow / Sort / Hidden / Search / Selection / Clipboard / Favorites
    var showTopMenu by remember { mutableStateOf(false) }
    var showSortDialog by remember { mutableStateOf(false) }
    var sortOption by remember { mutableStateOf(SortOption.NAME_ASC) }
    var showHidden by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var recursiveSearch by remember { mutableStateOf(false) }
    var recursiveResults by remember { mutableStateOf<List<FtpRemoteEntry>?>(null) }
    var filterState by remember { mutableStateOf(UnifiedFilterState()) }
    var recentQueries by remember { mutableStateOf(prefs.recentSearchQueries) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var clipboardItems by remember { mutableStateOf<List<FtpRemoteEntry>>(emptyList()) }
    var clipboardIsCut by remember { mutableStateOf(false) }
    var favoriteRemotePaths by remember { mutableStateOf(listOf("/", "/Download", "/Movies", "/DCIM")) }

    fun scanLanHosts() {
        if (scanningLan) return
        scope.launch {
            scanningLan = true
            statusMsg = null
            val localIp = FormatUtils.getLocalIpAddress(context)
            val hosts = withContext(Dispatchers.IO) { FtpDiscovery.scan(localIp) }
            discoveredHosts = hosts
            scanningLan = false
            if (hosts.isEmpty()) {
                statusMsg = if (isPt) "Nenhum celular com FTP Host encontrado na rede Wi-Fi."
                else "No phones running FTP Host found on Wi-Fi."
            }
        }
    }

    fun loadDir(path: String) {
        scope.launch {
            loading = true
            val res = withContext(Dispatchers.IO) { runCatching { client.list(path) } }
            loading = false
            res.onSuccess {
                currentPath = path
                remoteEntries = it
                selectedPaths = emptySet()
            }.onFailure {
                statusMsg = it.localizedMessage
            }
        }
    }

    val displayedEntries by remember(remoteEntries, recursiveSearch, recursiveResults, showHidden, searchQuery, filterState, sortOption) {
        derivedStateOf {
            val rec = recursiveResults
            val baseList = if (recursiveSearch && rec != null && searchQuery.isNotBlank()) {
                rec
            } else {
                remoteEntries
            }
            FtpClientRules.filterAndSort(baseList, showHidden, searchQuery, sortOption).filter { entry ->
                filterState.matches(
                    name = entry.name,
                    isDirectory = entry.isDirectory,
                    sizeBytes = entry.sizeBytes
                )
            }
        }
    }

    fun openRemoteFileStreaming(entry: FtpRemoteEntry) {
        val ext = entry.name.substringAfterLast('.', "").lowercase()
        val cat = classifyExtension(ext)
        val isEpub = ext == "epub"
        val isOfficeDoc = OfficeTextExtractor.isSupported(ext)
        val isTextLike = cat == FileCategory.TEXT || ext in setOf(
            "txt", "md", "log", "json", "xml", "csv", "ini", "conf", "yaml", "yml",
            "kt", "java", "py", "js", "ts", "html", "htm", "css", "sh", "sql", "srt", "vtt", "lrc"
        )
        when {
            cat == FileCategory.VIDEO -> {
                scope.launch {
                    loading = true
                    statusMsg = if (isPt) "Abrindo vídeo em stream (sem baixar)..." else "Opening video stream..."
                    val httpOk = withContext(Dispatchers.IO) {
                        MediaHttpServer.pingOpen(connectedHost, connectedHttpPort)
                    }
                    val streamUrl = if (httpOk) {
                        val subUrl = withContext(Dispatchers.IO) {
                            MediaHttpServer.findSubtitleUrl(connectedHost, connectedHttpPort, entry.path)
                        }
                        val base = MediaHttpServer.streamUrl(connectedHost, connectedHttpPort, entry.path)
                        if (!subUrl.isNullOrBlank()) "$base&sub=${java.net.URLEncoder.encode(subUrl, "UTF-8")}" else base
                    } else {
                        streamProxy.urlFor(entry.path, entry.sizeBytes)
                    }
                    loading = false
                    statusMsg = null
                    onNavigate(AppRoute.VideoPlayer(streamUrl))
                }
            }
            cat == FileCategory.AUDIO -> {
                scope.launch {
                    loading = true
                    statusMsg = if (isPt) "Abrindo música em stream..." else "Opening music stream..."
                    val httpOk = withContext(Dispatchers.IO) {
                        MediaHttpServer.pingOpen(connectedHost, connectedHttpPort)
                    }
                    val streamUrl = if (httpOk) {
                        MediaHttpServer.streamUrl(connectedHost, connectedHttpPort, entry.path)
                    } else {
                        streamProxy.urlFor(entry.path, entry.sizeBytes)
                    }
                    loading = false
                    statusMsg = null
                    onNavigate(AppRoute.MusicPlayer(streamUrl))
                }
            }
            cat == FileCategory.IMAGE -> {
                scope.launch {
                    loading = true
                    statusMsg = if (isPt) "Carregando imagem na RAM..." else "Loading image into RAM..."
                    val bytes = withContext(Dispatchers.IO) {
                        runCatching { client.downloadToBytes(entry.path, maxBytes = 10 * 1024 * 1024) }.getOrNull()
                    }
                    loading = false
                    if (bytes != null && bytes.isNotEmpty()) {
                        statusMsg = null
                        imagePreview = entry.name to bytes
                    } else {
                        statusMsg = if (isPt) "Falha ao abrir imagem na memória." else "Failed to load image in RAM."
                    }
                }
            }
            cat == FileCategory.APK || ext in setOf("apk", "apks", "xapk", "apkm") -> {
                TransferQueueManager.enqueue(
                    label = "FTP ↓ ${entry.name}",
                    totalBytes = entry.sizeBytes
                ) { onProgress, cancelFlag ->
                    val dir = File(context.cacheDir, "ftp_preview").apply { mkdirs() }
                    val safeName = entry.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    val dst = File(dir, safeName)
                    client.download(entry.path, dst, cancelFlag) { done -> onProgress(done) }
                    if (!cancelFlag.get() && dst.exists() && dst.length() > 0L) {
                        if (SplitApkInstaller.isSplitBundle(dst)) {
                            SplitApkInstaller.install(context, dst, isPt)
                        } else {
                            withContext(Dispatchers.Main) {
                                FormatUtils.installApk(context, dst)
                            }
                        }
                    }
                }
                statusMsg = if (isPt) "Baixando APK na fila: ${entry.name}" else "Downloading APK in queue: ${entry.name}"
            }
            cat == FileCategory.PDF || isEpub || isOfficeDoc || isTextLike -> {
                scope.launch {
                    loading = true
                    val kindLabel = when {
                        cat == FileCategory.PDF -> "PDF"
                        isEpub -> "EPUB"
                        isOfficeDoc -> ext.uppercase()
                        else -> if (isPt) "texto" else "text"
                    }
                    statusMsg = if (isPt) "Abrindo $kindLabel..." else "Opening $kindLabel..."
                    val previewFile = withContext(Dispatchers.IO) {
                        runCatching {
                            val dir = File(context.cacheDir, "ftp_preview").apply { mkdirs() }
                            val safeName = entry.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                            val dst = File(dir, safeName)
                            val flag = AtomicBoolean(false)
                            client.download(entry.path, dst, flag) {}
                            dst
                        }.getOrNull()
                    }
                    loading = false
                    if (previewFile != null && previewFile.exists()) {
                        statusMsg = null
                        val route = when {
                            cat == FileCategory.PDF -> AppRoute.PdfViewer(previewFile.absolutePath)
                            isEpub -> AppRoute.EpubReader(previewFile.absolutePath)
                            isOfficeDoc -> AppRoute.OfficeViewer(previewFile.absolutePath)
                            else -> AppRoute.TextEditor(previewFile.absolutePath)
                        }
                        onNavigate(route)
                    } else {
                        statusMsg = if (isPt) "Falha ao abrir $kindLabel." else "Failed to open $kindLabel."
                    }
                }
            }
            else -> {
                detailsTarget = entry
            }
        }
    }

    fun queueDownloadEntry(entry: FtpRemoteEntry, destDir: File, resumeOffset: Long = 0L, destFileOverride: File? = null) {
        destDir.mkdirs()
        if (entry.isDirectory) {
            val destFolder = destFileOverride ?: File(destDir, entry.name)
            TransferQueueManager.enqueue(
                label = "FTP ↓ ${entry.name}/",
                totalBytes = 0L
            ) { onProgress, cancelFlag ->
                val count = client.downloadDirectory(entry.path, destFolder, cancelFlag, skipExistingSameSize = true) { done -> onProgress(done) }
                if (!cancelFlag.get()) {
                    withContext(Dispatchers.Main) {
                        statusMsg = if (isPt) "Pasta salva (${count} arq.): ${destFolder.absolutePath}"
                        else "Folder saved ($count files): ${destFolder.absolutePath}"
                    }
                }
            }
            return
        }
        val dest = destFileOverride ?: File(destDir, entry.name)
        TransferQueueManager.enqueue(
            label = "FTP ↓ ${dest.name}",
            totalBytes = entry.sizeBytes
        ) { onProgress, cancelFlag ->
            client.download(entry.path, dest, cancelFlag, resumeOffset = resumeOffset) { done -> onProgress(done) }
            if (!cancelFlag.get()) {
                withContext(Dispatchers.Main) {
                    statusMsg = if (isPt) "Salvo: ${dest.absolutePath}" else "Saved: ${dest.absolutePath}"
                }
            }
        }
    }

    fun startDownloads(entries: List<FtpRemoteEntry>, destDir: File) {
        if (entries.isEmpty()) return
        if (entries.size == 1 && !entries[0].isDirectory) {
            val single = entries[0]
            val target = File(destDir, single.name)
            if (target.exists()) {
                pendingDownloadConflict = single to target
                return
            }
        }
        entries.forEach { queueDownloadEntry(it, destDir) }
        statusMsg = if (isPt) "${entries.size} item(ns) adicionado(s) à fila de download."
        else "${entries.size} item(s) queued for download."
    }

    fun explicitDownload(entry: FtpRemoteEntry) {
        pendingDownloadEntries = listOf(entry)
        showDownloadDestPicker = true
    }

    fun executePaste() {
        if (clipboardItems.isEmpty()) return
        val items = clipboardItems
        val isCut = clipboardIsCut
        scope.launch {
            loading = true
            statusMsg = if (isPt) (if (isCut) "Movendo..." else "Copiando...") else (if (isCut) "Moving..." else "Copying...")
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val base = if (currentPath.endsWith("/")) currentPath else "$currentPath/"
                    for (item in items) {
                        val destPath = "$base${item.name}"
                        if (isCut) {
                            client.rename(item.path, destPath)
                        } else if (item.isDirectory) {
                            client.copyRemoteDirectory(item.path, currentPath, context.cacheDir, item.name)
                        } else {
                            client.copyRemoteFile(item.path, currentPath, context.cacheDir, item.name)
                        }
                    }
                }
            }
            loading = false
            if (res.isSuccess) {
                clipboardItems = emptyList()
                statusMsg = if (isPt) (if (isCut) "Movido!" else "Copiado!") else (if (isCut) "Moved!" else "Copied!")
                loadDir(currentPath)
            } else {
                statusMsg = res.exceptionOrNull()?.localizedMessage
            }
        }
    }



    fun connectWithParams(params: FtpConnectionParams) {
        scope.launch {
            loading = true
            statusMsg = null
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val pwd = client.connect(params)
                    pwd to client.list(pwd)
                }
            }
            loading = false
            res.onSuccess { (pwd, list) ->
                prefs.addRecentFtp(params.toUrl())
                connectedLabel = params.label.ifBlank { params.host }
                connectedHost = params.host
                connectedHttpPort = MediaHttpServer.httpPortFor(params.port)
                connected = true
                currentPath = pwd
                remoteEntries = list
            }.onFailure {
                connected = false
                statusMsg = it.localizedMessage ?: (if (isPt) "Falha ao conectar" else "Connection failed")
            }
        }
    }

    fun connectTo(rawUrl: String) {
        val params = QrHelper.parseFtpUrl(rawUrl)
        if (params == null) {
            statusMsg = if (isPt) "Endereço FTP inválido" else "Invalid FTP URL"
            return
        }
        connectWithParams(params)
    }

    // Keep FtpClientSession mirrored so opening players/viewers preserves folder & connection
    LaunchedEffect(connected, connectedLabel, connectedHost, connectedHttpPort, currentPath, remoteEntries) {
        FtpClientSession.connected = connected
        FtpClientSession.connectedLabel = connectedLabel
        FtpClientSession.connectedHost = connectedHost
        FtpClientSession.connectedHttpPort = connectedHttpPort
        FtpClientSession.currentPath = currentPath
        FtpClientSession.remoteEntries = remoteEntries
    }

    LaunchedEffect(recursiveSearch, searchQuery, currentPath, connected) {
        if (!connected || !recursiveSearch || searchQuery.trim().length < 2) {
            recursiveResults = null
            return@LaunchedEffect
        }
        delay(350L)
        loading = true
        val res = withContext(Dispatchers.IO) {
            runCatching { client.searchRecursive(currentPath, searchQuery) }
        }
        loading = false
        res.onSuccess { recursiveResults = it }
            .onFailure { statusMsg = it.localizedMessage }
    }

    // NOOP keep-alive heartbeat every 25s while connected
    LaunchedEffect(connected) {
        while (connected) {
            delay(25_000L)
            if (!loading) {
                withContext(Dispatchers.IO) { client.noop() }
            }
        }
    }

    LaunchedEffect(initialUrl) {
        if (!initialUrl.isNullOrBlank() && !FtpClientSession.connected) {
            connectTo(initialUrl)
        } else if (isTv && !FtpClientSession.connected) {
            scanLanHosts()
        }
    }

    BackHandler(enabled = connected) {
        when {
            selectedPaths.isNotEmpty() -> selectedPaths = emptySet()
            showSearch -> {
                showSearch = false
                searchQuery = ""
            }
            currentPath != "/" -> {
                val parent = currentPath.trimEnd('/').substringBeforeLast('/').ifBlank { "/" }
                loadDir(parent)
            }
            else -> showDisconnectConfirm = true
        }
    }

    Scaffold(
        topBar = {
            if (connected && selectedPaths.isNotEmpty()) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { selectedPaths = emptySet() },
                            modifier = Modifier.tvFocusHighlight(CircleShape)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear")
                        }
                    },
                    title = { Text("${selectedPaths.size}", fontWeight = FontWeight.Bold) },
                    actions = {
                        IconButton(onClick = {
                                selectedPaths = if (selectedPaths.size == displayedEntries.size) emptySet()
                                else displayedEntries.map { it.path }.toSet()
                            },
                            modifier = Modifier.tvFocusHighlight(CircleShape)
                        ) { Icon(Icons.Rounded.SelectAll, contentDescription = "Select all") }
                        if (isTv) {
                            IconButton(onClick = {
                                    val chosen = displayedEntries.filter { it.path in selectedPaths }
                                    selectedPaths = emptySet()
                                    pendingDownloadEntries = chosen
                                    showDownloadDestPicker = true
                                },
                                modifier = Modifier.tvFocusHighlight(CircleShape)
                            ) { Icon(Icons.Rounded.Download, contentDescription = if (isPt) "Baixar" else "Download") }
                            IconButton(onClick = {
                                    clipboardItems = displayedEntries.filter { it.path in selectedPaths }
                                    clipboardIsCut = false
                                    selectedPaths = emptySet()
                                    statusMsg = if (isPt) "${clipboardItems.size} item(ns) copiado(s)." else "${clipboardItems.size} copied."
                                },
                                modifier = Modifier.focusRequester(selectionBarFocusRequester)
                                    .tvFocusHighlight(RoundedCornerShape(12.dp))
                            ) { Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy") }
                            if (selectedPaths.size == 1) {
                                IconButton(onClick = {
                                        renameTarget = displayedEntries.firstOrNull { it.path in selectedPaths }
                                        selectedPaths = emptySet()
                                    },
                                    modifier = Modifier.tvFocusHighlight(CircleShape)
                                ) { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = if (isPt) "Renomear" else "Rename") }
                            }
                            IconButton(onClick = {
                                    clipboardItems = displayedEntries.filter { it.path in selectedPaths }
                                    clipboardIsCut = true
                                    selectedPaths = emptySet()
                                    statusMsg = if (isPt) "${clipboardItems.size} item(ns) recortado(s)." else "${clipboardItems.size} cut."
                                },
                                modifier = Modifier.tvFocusHighlight(CircleShape)
                            ) { Icon(Icons.Rounded.ContentCut, contentDescription = "Cut") }
                            IconButton(onClick = {
                                    deleteConfirmTargets = displayedEntries.filter { it.path in selectedPaths }
                                },
                                modifier = Modifier.tvFocusHighlight(CircleShape)
                            ) { Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error) }
                        }
                    }
                )
            } else {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = {
                                if (connected && currentPath != "/") {
                                    val parent = currentPath.trimEnd('/').substringBeforeLast('/').ifBlank { "/" }
                                    loadDir(parent)
                                } else if (connected) {
                                    showDisconnectConfirm = true
                                } else {
                                    onBack()
                                }
                            },
                            modifier = Modifier.tvFocusHighlight(CircleShape)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                if (connected) connectedLabel.ifBlank { "FTP" } else (if (isPt) "Remoto" else "Remote"),
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            if (connected) {
                                Text(currentPath, fontSize = 11.sp, color = IkariTeal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    },
                    actions = {
                        if (!connected) {
                            IconButton(onClick = onOpenScanner,
                                modifier = Modifier.tvFocusHighlight(CircleShape)
                            ) {
                                Icon(Icons.Rounded.QrCodeScanner, contentDescription = "Scan QR")
                            }
                        } else {
                            IconButton(onClick = { loadDir(currentPath) },
                                modifier = Modifier.tvFocusHighlight(CircleShape)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = if (isPt) "Atualizar" else "Refresh")
                            }
                            IconButton(onClick = { showSearch = !showSearch },
                                modifier = Modifier.tvFocusHighlight(CircleShape)
                            ) {
                                Icon(Icons.Rounded.Search, contentDescription = if (isPt) "Buscar" else "Search")
                            }
                            IconButton(onClick = { showUploadPicker = true },
                                modifier = Modifier.tvFocusHighlight(CircleShape)
                            ) {
                                Icon(Icons.Rounded.UploadFile, contentDescription = "Upload")
                            }
                            Box {
                                IconButton(onClick = { showTopMenu = true },
                                    modifier = Modifier.tvFocusHighlight(CircleShape)
                                ) {
                                    Icon(Icons.Rounded.MoreVert, contentDescription = "Menu")
                                }
                                DropdownMenu(
                                    expanded = showTopMenu,
                                    onDismissRequest = { showTopMenu = false },
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(if (isPt) "Enviar pasta" else "Upload folder", color = MaterialTheme.colorScheme.onSurface) },
                                        onClick = { showTopMenu = false; showUploadFolderPicker = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (isPt) "Sincronizar com local..." else "Sync with local...", color = MaterialTheme.colorScheme.onSurface) },
                                        onClick = { showTopMenu = false; showSyncDestPicker = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (isPt) "Nova pasta" else "New folder", color = MaterialTheme.colorScheme.onSurface) },
                                        onClick = { showTopMenu = false; showMkdir = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (isPt) "Ordenar por..." else "Sort by...", color = MaterialTheme.colorScheme.onSurface) },
                                        onClick = { showTopMenu = false; showSortDialog = true }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (isPt) "Selecionar tudo" else "Select all", color = MaterialTheme.colorScheme.onSurface) },
                                        onClick = {
                                            showTopMenu = false
                                            selectedPaths = displayedEntries.map { it.path }.toSet()
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (isPt) "Fixar pasta nos favoritos" else "Pin folder to favorites", color = MaterialTheme.colorScheme.onSurface) },
                                        onClick = {
                                            showTopMenu = false
                                            if (currentPath !in favoriteRemotePaths) {
                                                favoriteRemotePaths = favoriteRemotePaths + currentPath
                                            }
                                            statusMsg = if (isPt) "Pasta fixada!" else "Folder pinned!"
                                        }
                                    )
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (showHidden) (if (isPt) "Não mostrar arquivos ocultos" else "Hide hidden files")
                                                else (if (isPt) "Mostrar arquivos ocultos" else "Show hidden files"),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        },
                                        onClick = { showTopMenu = false; showHidden = !showHidden }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(if (isPt) "Desconectar" else "Disconnect", color = MaterialTheme.colorScheme.error) },
                                        onClick = {
                                            showTopMenu = false
                                            streamProxy.stop()
                                            scope.launch {
                                                withContext(Dispatchers.IO) { FtpClientSession.disconnectAndClear() }
                                                connected = false
                                                remoteEntries = emptyList()
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (connected && clipboardItems.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    tonalElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isPt) {
                                "${clipboardItems.size} item(ns) ${if (clipboardIsCut) "recortado(s)" else "copiado(s)"}"
                            } else {
                                "${clipboardItems.size} item(s) ${if (clipboardIsCut) "cut" else "copied"}"
                            },
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { clipboardItems = emptyList() },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(12.dp))
                        ) {
                            Text(if (isPt) "Cancelar" else "Cancel")
                        }
                        Button(onClick = { executePaste() },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(12.dp)),
                            colors = ButtonDefaults.buttonColors(containerColor = IkariTeal)
                        ) {
                            Text(if (isPt) "Colar aqui" else "Paste here", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else if (!isTv && connected && selectedPaths.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    tonalElevation = 6.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    val chosen = displayedEntries.filter { it.path in selectedPaths }
                                    selectedPaths = emptySet()
                                    pendingDownloadEntries = chosen
                                    showDownloadDestPicker = true
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                            Text(if (isPt) "Baixar" else "Download", fontSize = 11.sp)
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    clipboardItems = displayedEntries.filter { it.path in selectedPaths }
                                    clipboardIsCut = false
                                    selectedPaths = emptySet()
                                    statusMsg = if (isPt) "${clipboardItems.size} item(ns) copiado(s)." else "${clipboardItems.size} copied."
                                }
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(20.dp))
                            Text(if (isPt) "Copiar" else "Copy", fontSize = 11.sp)
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    clipboardItems = displayedEntries.filter { it.path in selectedPaths }
                                    clipboardIsCut = true
                                    selectedPaths = emptySet()
                                    statusMsg = if (isPt) "${clipboardItems.size} item(ns) recortado(s)." else "${clipboardItems.size} cut."
                                }
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCut, contentDescription = null, modifier = Modifier.size(20.dp))
                            Text(if (isPt) "Mover" else "Move", fontSize = 11.sp)
                        }
                        if (selectedPaths.size == 1) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        renameTarget = displayedEntries.firstOrNull { it.path in selectedPaths }
                                        selectedPaths = emptySet()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null, modifier = Modifier.size(20.dp))
                                Text(if (isPt) "Renomear" else "Rename", fontSize = 11.sp)
                            }
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    deleteConfirmTargets = displayedEntries.filter { it.path in selectedPaths }
                                }
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                            Text(if (isPt) "Excluir" else "Delete", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 14.dp)
        ) {
            if (!connected) {
                Spacer(Modifier.height(10.dp))
                if (loading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                }
                statusMsg?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    prefs.recentFtpUrls.firstOrNull()?.let { lastUrl ->
                        item {
                            Button(onClick = { connectTo(lastUrl) },
                                modifier = Modifier.fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .tvFocusHighlight(RoundedCornerShape(12.dp)),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = IkariMint,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) {
                                Icon(Icons.Rounded.History, null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        if (isPt) "Reconectar ao último FTP" else "Reconnect to last FTP",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                    Text(
                                        lastUrl,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                                Icon(Icons.Rounded.ChevronRight, null)
                            }
                        }
                    }

                    item {
                        Button(onClick = { scanLanHosts() },
                            enabled = !scanningLan,
                            modifier = Modifier.fillMaxWidth()
                                .height(48.dp)
                                .tvFocusHighlight(RoundedCornerShape(12.dp)),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = IkariTeal,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(Icons.Rounded.WifiFind, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (scanningLan) {
                                    if (isPt) "Buscando celulares na rede..." else "Searching phones on Wi-Fi..."
                                } else {
                                    if (isPt) "Buscar celular com FTP Host na rede" else "Find phone FTP Host on Wi-Fi"
                                },
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }

                    if (discoveredHosts.isNotEmpty()) {
                        item {
                            Text(
                                if (isPt) "Encontrados na rede Wi-Fi" else "Found on Wi-Fi",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = IkariMint,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        items(discoveredHosts.size, key = { dIdx -> "${discoveredHosts[dIdx].ip}:${discoveredHosts[dIdx].port}" }) { dIdx ->
                            val host = discoveredHosts[dIdx]
                            Card(
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, IkariMint.copy(alpha = 0.35f)),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusHighlight(RoundedCornerShape(12.dp))
                                    .clickable {
                                        val params = FtpConnectionParams(
                                            host = host.ip,
                                            port = host.port,
                                            username = PrefsStore.DEFAULT_FTP_USER,
                                            password = "",
                                            anonymous = host.anonymous,
                                            label = host.name
                                        )
                                        if (host.anonymous) {
                                            connectedHttpPort = host.httpPort
                                            connectWithParams(params)
                                        } else {
                                            editingIndex = null
                                            editingParams = params
                                            showConfigDialog = true
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Smartphone, null, tint = IkariMint, modifier = Modifier.size(26.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(host.name, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${host.ip}:${host.port} • " + if (host.anonymous) (if (isPt) "Sem senha (1 toque)" else "No password (1 tap)") else (if (isPt) "Requer senha" else "Password required"),
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(Icons.Rounded.ChevronRight, null, tint = IkariMint)
                                }
                            }
                        }
                    }

                    items(savedRemotes.size, key = { idx -> "${savedRemotes[idx].host}:${savedRemotes[idx].port}:${savedRemotes[idx].username}" }) { idx ->
                        val remote = savedRemotes[idx]
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusHighlight(RoundedCornerShape(12.dp))
                                .clickable { connectWithParams(remote) }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = if (remote.useFtps) IkariTeal.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(
                                            if (remote.useFtps) Icons.Rounded.Lock else Icons.Rounded.FolderShared,
                                            null,
                                            tint = if (remote.useFtps) IkariTeal else Color(0xFFD4A76A),
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Text(
                                            if (remote.useFtps) "FTPS" else "FTP",
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(remote.host, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        buildString {
                                            if (remote.label.isNotBlank()) { append(remote.label); append(" • ") }
                                            append(":${remote.port}")
                                            if (remote.anonymous) append(" • Anônimo")
                                            else if (remote.username.isNotBlank()) append(" • ${remote.username}")
                                        },
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { editingIndex = idx; editingParams = remote; showConfigDialog = true },
                                    modifier = Modifier.tvFocusHighlight(CircleShape)
                                ) { Icon(Icons.Rounded.Edit, contentDescription = "Edit", modifier = Modifier.size(20.dp)) }
                                IconButton(onClick = { prefs.removeFtpRemote(idx); savedRemotes = prefs.savedFtpRemotes },
                                    modifier = Modifier.tvFocusHighlight(CircleShape)
                                ) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp)) }
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvFocusHighlight(RoundedCornerShape(12.dp))
                                .clickable {
                                    editingIndex = null
                                    editingParams = FtpConnectionParams(host = "", port = 21, username = "", password = "")
                                    showConfigDialog = true
                                }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 14.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Add, null, tint = IkariTeal)
                                Spacer(Modifier.width(8.dp))
                                Text(if (isPt) "Adicionar uma localização remota" else "Add a remote location", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            }
                        }
                    }

                    item {
                        FilledTonalButton(onClick = onOpenScanner,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).tvFocusHighlight(RoundedCornerShape(12.dp))
                        ) {
                            Icon(Icons.Rounded.QrCodeScanner, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (isPt) "Conectar via QR Code" else "Connect via QR Code")
                        }
                    }

                    if (prefs.recentFtpUrls.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(10.dp))
                            Text(if (isPt) "Recentes" else "Recent", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        items(prefs.recentFtpUrls, key = { it }) { recent ->
                            Surface(
                                modifier = Modifier.fillMaxWidth().tvFocusHighlight(RoundedCornerShape(12.dp)).clickable { connectTo(recent) },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface
                            ) {
                                Text(recent, fontFamily = FontFamily.Monospace, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
                            }
                        }
                    }
                }
            } else {
                // Breadcrumb + Favorites chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val segments = currentPath.trim('/').split('/').filter { it.isNotBlank() }
                    AssistChip(
                        onClick = { loadDir("/") },
                        label = { Text("/", fontWeight = FontWeight.Bold) },
                        modifier = Modifier.tvFocusHighlight(RoundedCornerShape(12.dp))
                    )
                    var acc = ""
                    segments.forEach { seg ->
                        acc += "/$seg"
                        val target = acc
                        Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                        AssistChip(
                            onClick = { loadDir(target) },
                            label = { Text(seg, maxLines = 1) },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(12.dp))
                        )
                    }
                }

                // Remote folder favorites strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    favoriteRemotePaths.forEach { fav ->
                        FilterChip(
                            selected = currentPath == fav,
                            onClick = { loadDir(fav) },
                            leadingIcon = { Icon(Icons.Rounded.Star, null, modifier = Modifier.size(14.dp)) },
                            label = { Text(fav.ifBlank { "/" }, fontSize = 11.sp) },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(12.dp))
                        )
                    }
                }

                if (showSearch) {
                    UnifiedSearchFilterBar(
                        state = filterState,
                        isPt = isPt,
                        recentQueries = recentQueries,
                        showDateFilters = false,
                        onSubmit = { q ->
                            recentQueries = prefs.addRecentSearchQuery(q)
                        },
                        onChange = { next ->
                            filterState = next
                            searchQuery = next.query
                        },
                        onClose = {
                            showSearch = false
                            filterState = UnifiedFilterState()
                            searchQuery = ""
                            recursiveSearch = false
                            recursiveResults = null
                        }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = recursiveSearch,
                            onClick = {
                                recursiveSearch = !recursiveSearch
                                if (!recursiveSearch) recursiveResults = null
                            },
                            leadingIcon = { Icon(Icons.Rounded.AccountTree, null, modifier = Modifier.size(16.dp)) },
                            label = { Text(if (isPt) "Buscar em subpastas" else "Include subfolders", fontSize = 11.sp) },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(12.dp))
                        )
                        val recCount = recursiveResults?.size
                        if (recursiveSearch && recCount != null) {
                            Text(
                                text = if (isPt) "$recCount resultado(s)" else "$recCount result(s)",
                                fontSize = 11.sp,
                                color = IkariTeal
                            )
                        }
                    }
                }

                if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                statusMsg?.let {
                    Text(it, color = IkariTeal, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
                }

                if (displayedEntries.isEmpty() && !loading) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(52.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            Text(if (isPt) "Pasta vazia" else "Empty folder", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                } else {
                    PullToRefreshBox(
                        isRefreshing = loading,
                        onRefresh = { loadDir(currentPath) },
                        modifier = Modifier.fillMaxSize()
                    ) {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(displayedEntries, key = { it.path }) { entry ->
                            val isSelected = entry.path in selectedPaths
                            var menuOpen by remember { mutableStateOf(false) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else Color.Transparent)
                                    .onKeyEvent { ev ->
                                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.Menu) {
                                            menuOpen = true
                                            true
                                        } else false
                                    }
                                    .padding(vertical = if (isTv) 8.dp else 4.dp, horizontal = if (isTv) 24.dp else 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // LEFT focus stop: Icon/Thumb -> click toggles selection without opening
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isSelected) IkariTeal else Color.Transparent)
                                        .tvFocusHighlight(RoundedCornerShape(10.dp), focusScale = 1.0f)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress); selectedPaths = if (isSelected) selectedPaths - entry.path else selectedPaths + entry.path
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            Icons.Rounded.Check,
                                            contentDescription = if (isPt) "Selecionado" else "Selected",
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    } else {
                                        Icon(
                                            when {
                                                entry.isDirectory -> Icons.Rounded.Folder
                                                classifyExtension(entry.name.substringAfterLast('.', "")) == FileCategory.VIDEO -> Icons.Rounded.VideoFile
                                                classifyExtension(entry.name.substringAfterLast('.', "")) == FileCategory.AUDIO -> Icons.Rounded.AudioFile
                                                classifyExtension(entry.name.substringAfterLast('.', "")) == FileCategory.IMAGE -> Icons.Rounded.Image
                                                else -> Icons.AutoMirrored.Rounded.InsertDriveFile
                                            },
                                            null,
                                            tint = if (entry.isDirectory) IkariTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                // CENTER focus stop: Name/Meta -> click opens; Left=Thumb, Right=⋮ menu
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .tvFocusHighlight(RoundedCornerShape(10.dp), focusScale = 1.0f)
                                        .combinedClickable(
                                            onClick = {
                                                if (selectedPaths.isNotEmpty()) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress); selectedPaths = if (isSelected) selectedPaths - entry.path else selectedPaths + entry.path
                                                } else if (entry.isDirectory) {
                                                    loadDir(entry.path)
                                                } else {
                                                    openRemoteFileStreaming(entry)
                                                }
                                            },
                                            onLongClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress); selectedPaths = if (isSelected) selectedPaths - entry.path else selectedPaths + entry.path
                                            }
                                        )
                                        .padding(vertical = 8.dp, horizontal = 8.dp)
                                ) {
                                    Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                    Text(
                                        if (entry.isDirectory) entry.rawDate
                                        else "${FormatUtils.formatBytes(entry.sizeBytes)} • ${entry.rawDate}",
                                        fontSize = if (isTv) 12.sp else 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Box {
                                    IconButton(onClick = { menuOpen = true },
                                        modifier = Modifier.tvFocusHighlight(CircleShape)
                                    ) {
                                        Icon(Icons.Rounded.MoreVert, null, modifier = Modifier.size(18.dp))
                                    }
                                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                        if (!entry.isDirectory) {
                                            DropdownMenuItem(
                                                text = { Text(if (isPt) "Abrir em stream" else "Stream now") },
                                                onClick = { menuOpen = false; openRemoteFileStreaming(entry) }
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    if (entry.isDirectory) (if (isPt) "Baixar pasta inteira" else "Download folder")
                                                    else (if (isPt) "Baixar para o aparelho" else "Download")
                                                )
                                            },
                                            onClick = { menuOpen = false; explicitDownload(entry) }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(if (isPt) "Copiar" else "Copy") },
                                            onClick = {
                                                menuOpen = false
                                                clipboardItems = listOf(entry)
                                                clipboardIsCut = false
                                                statusMsg = if (isPt) "Copiado: ${entry.name}" else "Copied: ${entry.name}"
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(if (isPt) "Recortar" else "Cut") },
                                            onClick = {
                                                menuOpen = false
                                                clipboardItems = listOf(entry)
                                                clipboardIsCut = true
                                                statusMsg = if (isPt) "Recortado: ${entry.name}" else "Cut: ${entry.name}"
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(if (isPt) "Renomear" else "Rename") },
                                            onClick = { renameTarget = entry; menuOpen = false }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(if (isPt) "Copiar caminho" else "Copy path") },
                                            onClick = {
                                                menuOpen = false
                                                FormatUtils.copyToClipboard(context, "FTP Path", entry.path, if (isPt) "Caminho copiado!" else "Path copied!")
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(if (isPt) "Detalhes" else "Details") },
                                            onClick = { menuOpen = false; detailsTarget = entry }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(if (isPt) "Excluir" else "Delete", color = MaterialTheme.colorScheme.error) },
                                            onClick = {
                                                menuOpen = false
                                                deleteConfirmTargets = listOf(entry)
                                            }
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                        }
                    }
                    }
                }
            }
        }
    }

    if (showSortDialog) {
        SortByModalDialog(
            current = sortOption,
            isPt = isPt,
            onSelect = { sortOption = it },
            onDismiss = { showSortDialog = false }
        )
    }

    detailsTarget?.let { entry ->
        val streamUrl = if (!entry.isDirectory) MediaHttpServer.streamUrl(connectedHost, connectedHttpPort, entry.path) else null
        FtpEntryDetailsDialog(entry = entry, streamUrl = streamUrl, isPt = isPt, onDismiss = { detailsTarget = null })
    }

    imagePreview?.let { (name, bytes) ->
        val imgList = remember(displayedEntries) {
            displayedEntries.filter { !it.isDirectory && classifyExtension(it.name.substringAfterLast('.', "")) == FileCategory.IMAGE }
        }
        val curIdx = imgList.indexOfFirst { it.name == name }
        val openAt: (Int) -> Unit = { targetIdx ->
            val target = imgList.getOrNull(targetIdx)
            if (target != null) {
                scope.launch {
                    val res = withContext(Dispatchers.IO) {
                        runCatching { client.downloadToBytes(target.path, maxBytes = 10 * 1024 * 1024) }
                    }
                    res.onSuccess { b -> imagePreview = target.name to b }
                        .onFailure { statusMsg = it.localizedMessage }
                }
            }
        }
        FtpImagePreviewDialog(
            name = name,
            bytes = bytes,
            indexText = if (curIdx >= 0 && imgList.size > 1) "${curIdx + 1} / ${imgList.size}" else null,
            onPrev = if (curIdx > 0) ({ openAt(curIdx - 1) }) else null,
            onNext = if (curIdx >= 0 && curIdx < imgList.lastIndex) ({ openAt(curIdx + 1) }) else null,
            onDismiss = { imagePreview = null }
        )
    }

    if (deleteConfirmTargets.isNotEmpty()) {
        val targets = deleteConfirmTargets
        FtpDeleteConfirmDialog(
            targets = targets,
            isPt = isPt,
            onConfirm = {
                deleteConfirmTargets = emptyList()
                scope.launch {
                    loading = true
                    withContext(Dispatchers.IO) {
                        for (t in targets) {
                            runCatching { client.deleteRecursive(t.path, t.isDirectory) }
                        }
                    }
                    loading = false
                    selectedPaths = emptySet()
                    loadDir(currentPath)
                }
            },
            onDismiss = { deleteConfirmTargets = emptyList() }
        )
    }

    if (showConfigDialog) {
        FtpConfigDialog(
            initial = editingParams ?: FtpConnectionParams(host = "", port = 21, username = "", password = ""),
            isPt = isPt,
            onDismiss = { showConfigDialog = false },
            onSaveAndConnect = { params ->
                prefs.upsertFtpRemote(params, editingIndex)
                savedRemotes = prefs.savedFtpRemotes
                showConfigDialog = false
                connectWithParams(params)
            }
        )
    }

    if (showMkdir) {
        FtpMkdirDialog(
            isPt = isPt,
            onCreate = { name ->
                val base = if (currentPath.endsWith("/")) currentPath else "$currentPath/"
                scope.launch {
                    withContext(Dispatchers.IO) { runCatching { client.makeDir("$base$name") } }
                    loadDir(currentPath)
                }
                showMkdir = false
            },
            onDismiss = { showMkdir = false }
        )
    }

    renameTarget?.let { target ->
        FtpRenameDialog(
            initialName = target.name,
            isPt = isPt,
            onRename = { newName ->
                val parent = target.path.substringBeforeLast('/').ifBlank { "/" }
                val newPath = if (parent == "/") "/$newName" else "$parent/$newName"
                scope.launch {
                    withContext(Dispatchers.IO) { runCatching { client.rename(target.path, newPath) } }
                    loadDir(currentPath)
                }
                renameTarget = null
            },
            onDismiss = { renameTarget = null }
        )
    }

    if (showDisconnectConfirm) {
        FtpDisconnectConfirmDialog(
            connectedLabel = connectedLabel,
            isPt = isPt,
            onConfirm = {
                showDisconnectConfirm = false
                streamProxy.stop()
                scope.launch {
                    withContext(Dispatchers.IO) { FtpClientSession.disconnectAndClear() }
                    connected = false
                    remoteEntries = emptyList()
                    onBack()
                }
            },
            onDismiss = { showDisconnectConfirm = false }
        )
    }

    if (showUploadPicker) {
        LocalFilePickerDialog(
            isPt = isPt,
            title = if (isPt) "Enviar arquivo(s) para FTP" else "Upload file(s) to FTP",
            multiSelect = true,
            onSelectFiles = { files ->
                showUploadPicker = false
                val targetDir = currentPath
                files.forEach { f ->
                    TransferQueueManager.enqueue(
                        label = "FTP ↑ ${f.name}",
                        totalBytes = f.length()
                    ) { onProgress, cancelFlag ->
                        client.upload(
                            localFile = f,
                            remoteDir = targetDir,
                            targetName = f.name,
                            cancelFlag = cancelFlag,
                            onProgress = { done -> onProgress(done) }
                        )
                        withContext(Dispatchers.Main) { if (currentPath == targetDir) loadDir(targetDir) }
                    }
                }
                statusMsg = if (isPt) "${files.size} arquivo(s) adicionados à fila em segundo plano."
                else "${files.size} file(s) added to background queue." 
            },
            onDismiss = { showUploadPicker = false }
        )
    }

    if (showUploadFolderPicker) {
        LocalFilePickerDialog(
            isPt = isPt,
            title = if (isPt) "Enviar pasta inteira para FTP" else "Upload folder to FTP",
            pickDirectory = true,
            onSelectDirectory = { folder ->
                showUploadFolderPicker = false
                val targetDir = currentPath
                val totalBytes = runCatching {
                    folder.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                }.getOrDefault(0L)
                TransferQueueManager.enqueue(
                    label = "FTP ↑ ${folder.name}/",
                    totalBytes = totalBytes
                ) { onProgress, cancelFlag ->
                    val count = client.uploadDirectory(folder, targetDir, cancelFlag) { done -> onProgress(done) }
                    if (!cancelFlag.get()) {
                        withContext(Dispatchers.Main) {
                            statusMsg = if (isPt) "Pasta enviada (${count} arq.): ${folder.name}"
                            else "Folder uploaded ($count files): ${folder.name}"
                            if (currentPath == targetDir) loadDir(targetDir)
                        }
                    }
                }
                statusMsg = if (isPt) "Enviando pasta na fila: ${folder.name}" else "Queued folder upload: ${folder.name}"
            },
            onDismiss = { showUploadFolderPicker = false }
        )
    }

    if (showDownloadDestPicker) {
        LocalFilePickerDialog(
            isPt = isPt,
            title = if (isPt) "Escolher pasta de destino" else "Choose destination folder",
            pickDirectory = true,
            onSelectDirectory = { destDir ->
                showDownloadDestPicker = false
                val items = pendingDownloadEntries
                pendingDownloadEntries = emptyList()
                startDownloads(items, destDir)
            },
            onDismiss = {
                showDownloadDestPicker = false
                pendingDownloadEntries = emptyList()
            }
        )
    }

    if (showSyncDestPicker) {
        LocalFilePickerDialog(
            isPt = isPt,
            title = if (isPt) "Pasta local para sincronizar" else "Local folder to sync",
            pickDirectory = true,
            onSelectDirectory = { localDir ->
                showSyncDestPicker = false
                val remoteDir = currentPath
                TransferQueueManager.enqueue(
                    label = "FTP Sync ↓ ${localDir.name}/",
                    totalBytes = 0L
                ) { onProgress, cancelFlag ->
                    val (dlCount, skipCount) = client.syncDirectoryFromRemote(remoteDir, localDir, cancelFlag) { done ->
                        onProgress(done)
                    }
                    if (!cancelFlag.get()) {
                        withContext(Dispatchers.Main) {
                            statusMsg = if (isPt) "Sync concluído: $dlCount baixado(s), $skipCount já atualizado(s)."
                            else "Sync done: $dlCount downloaded, $skipCount up to date."
                        }
                    }
                }
                statusMsg = if (isPt) "Sincronizando na fila: ${localDir.name}" else "Queued sync: ${localDir.name}"
            },
            onDismiss = { showSyncDestPicker = false }
        )
    }

    pendingDownloadConflict?.let { (entry, existingFile) ->
        val canResume = existingFile.length() in 1L until entry.sizeBytes
        AlertDialog(
            onDismissRequest = { pendingDownloadConflict = null },
            title = { Text(if (isPt) "Arquivo já existe" else "File already exists", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    buildString {
                        append(entry.name)
                        append("\n")
                        if (isPt) {
                            append("Local: ${FormatUtils.formatBytes(existingFile.length())}")
                            if (entry.sizeBytes > 0L) append(" • Remoto: ${FormatUtils.formatBytes(entry.sizeBytes)}")
                        } else {
                            append("Local: ${FormatUtils.formatBytes(existingFile.length())}")
                            if (entry.sizeBytes > 0L) append(" • Remote: ${FormatUtils.formatBytes(entry.sizeBytes)}")
                        }
                    },
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (canResume) {
                        Button(
                            onClick = {
                                pendingDownloadConflict = null
                                queueDownloadEntry(entry, existingFile.parentFile ?: existingFile, resumeOffset = existingFile.length(), destFileOverride = existingFile)
                                statusMsg = if (isPt) "Retomando: ${entry.name}" else "Resuming: ${entry.name}"
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = IkariTeal),
                            modifier = Modifier.fillMaxWidth().tvFocusHighlight(RoundedCornerShape(10.dp))
                        ) { Text(if (isPt) "Retomar (REST)" else "Resume (REST)") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = {
                                pendingDownloadConflict = null
                                queueDownloadEntry(entry, existingFile.parentFile ?: existingFile, resumeOffset = 0L, destFileOverride = existingFile)
                                statusMsg = if (isPt) "Substituindo: ${entry.name}" else "Replacing: ${entry.name}"
                            },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(10.dp))
                        ) { Text(if (isPt) "Substituir" else "Replace") }
                        TextButton(
                            onClick = {
                                pendingDownloadConflict = null
                                val parent = existingFile.parentFile ?: return@TextButton
                                val unique = FileConflictHelper.uniqueTarget(parent, entry.name)
                                queueDownloadEntry(entry, parent, resumeOffset = 0L, destFileOverride = unique)
                                statusMsg = if (isPt) "Salvando como ${unique.name}" else "Saving as ${unique.name}"
                            },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(10.dp))
                        ) { Text(if (isPt) "Manter ambos" else "Keep both") }
                        TextButton(
                            onClick = { pendingDownloadConflict = null },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(10.dp))
                        ) { Text(if (isPt) "Pular" else "Skip") }
                    }
                }
            }
        )
    }
}
