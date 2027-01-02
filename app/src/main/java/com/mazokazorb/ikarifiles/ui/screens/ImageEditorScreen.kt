package com.mazokazorb.ikarifiles.ui.screens

import androidx.compose.foundation.shape.CircleShape
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mazokazorb.ikarifiles.ui.theme.tvFocusHighlight
import com.mazokazorb.ikarifiles.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Pure, lightweight Image Viewer (editing mode removed as requested).
 * Supports pinch-to-zoom, double-tap zoom, pan, preview rotation, share, and file info.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageEditorScreen(
    path: String,
    isPt: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val imageExts = remember { setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif", "ico", "svg") }
    var activePath by remember(path) { mutableStateOf(path) }
    var siblings by remember(path) { mutableStateOf<List<String>>(listOf(path)) }
    val file = remember(activePath) { File(activePath) }
    var bitmap by remember(activePath) { mutableStateOf<Bitmap?>(null) }
    var svgContent by remember(activePath) { mutableStateOf<String?>(null) }
    var loading by remember(activePath) { mutableStateOf(true) }
    val isSvg = remember(activePath) { file.extension.equals("svg", true) }
    var showInfo by remember { mutableStateOf(false) }

    var scale by remember(activePath) { mutableFloatStateOf(1f) }
    var offset by remember(activePath) { mutableStateOf(Offset.Zero) }
    var rotationDeg by remember(activePath) { mutableFloatStateOf(0f) }

    val currentIndex = remember(siblings, activePath) { siblings.indexOf(activePath).coerceAtLeast(0) }
    val canPrev = currentIndex > 0
    val canNext = currentIndex < siblings.lastIndex

    LaunchedEffect(path) {
        siblings = withContext(Dispatchers.IO) {
            val parent = File(path).parentFile ?: return@withContext listOf(path)
            val list = parent.listFiles()
                ?.filter { it.isFile && it.extension.lowercase() in imageExts }
                ?.sortedBy { it.name.lowercase() }
                ?.map { it.absolutePath }
                .orEmpty()
            if (list.isEmpty()) listOf(path) else if (path in list) list else listOf(path) + list
        }
    }

    val transformState = rememberTransformableState { zoomChange, offsetChange, _ ->
        val newScale = (scale * zoomChange).coerceIn(1f, 5f)
        scale = newScale
        offset = if (newScale > 1f) offset + offsetChange else Offset.Zero
    }

    LaunchedEffect(activePath) {
        loading = true
        if (isSvg) {
            bitmap = null
            svgContent = withContext(Dispatchers.IO) { runCatching { file.readText(Charsets.UTF_8) }.getOrNull() }
        } else {
            svgContent = null
            bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, opts)
                    var sample = 1
                    while (opts.outWidth / sample > 2400 || opts.outHeight / sample > 2400) sample *= 2
                    BitmapFactory.decodeFile(
                        file.absolutePath,
                        BitmapFactory.Options().apply { inSampleSize = sample }
                    )
                }.getOrNull()
            }
        }
        loading = false
    }

    Scaffold(
        modifier = Modifier.onPreviewKeyEvent { ev ->
            if (ev.type == KeyEventType.KeyDown) {
                when (ev.key) {
                    Key.DirectionRight, Key.PageDown, Key.MediaNext -> {
                        if (canNext) { activePath = siblings[currentIndex + 1]; true } else false
                    }
                    Key.DirectionLeft, Key.PageUp, Key.MediaPrevious -> {
                        if (canPrev) { activePath = siblings[currentIndex - 1]; true } else false
                    }
                    else -> false
                }
            } else false
        },
        containerColor = Color.Black,
        bottomBar = {
            if (siblings.size > 1) {
                Surface(color = Color.Black.copy(alpha = 0.85f)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            enabled = canPrev,
                            onClick = { if (canPrev) activePath = siblings[currentIndex - 1] },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                        ) {
                            Text(if (isPt) "Anterior" else "Prev", color = if (canPrev) Color.White else Color.Gray)
                        }
                        Text(
                            "${currentIndex + 1} / ${siblings.size}",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        TextButton(
                            enabled = canNext,
                            onClick = { if (canNext) activePath = siblings[currentIndex + 1] },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                        ) {
                            Text(if (isPt) "Próxima" else "Next", color = if (canNext) Color.White else Color.Gray)
                        }
                    }
                }
            }
        },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = 0.85f),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                navigationIcon = {
                    IconButton(onClick = onBack,
                        modifier = Modifier.tvFocusHighlight(CircleShape)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Text(
                        file.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                },
                actions = {
                    IconButton(onClick = { rotationDeg = (rotationDeg + 90f) % 360f },
                        modifier = Modifier.tvFocusHighlight(CircleShape)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = if (isPt) "Girar visualização" else "Rotate preview")
                    }
                    IconButton(onClick = { FormatUtils.shareFile(context, file) },
                        modifier = Modifier.tvFocusHighlight(CircleShape)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = if (isPt) "Compartilhar" else "Share")
                    }
                    IconButton(onClick = { showInfo = true },
                        modifier = Modifier.tvFocusHighlight(CircleShape)
                    ) {
                        Icon(Icons.Rounded.Info, contentDescription = if (isPt) "Detalhes" else "Details")
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(padding)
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
                .transformable(state = transformState),
            contentAlignment = Alignment.Center
        ) {
            val currentBmp = bitmap
            when {
                loading -> CircularProgressIndicator(color = Color.White)
                isSvg && svgContent != null -> {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                                rotationZ = rotationDeg
                            },
                        factory = { ctx ->
                            WebView(ctx).apply {
                                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                                settings.javaScriptEnabled = false
                                settings.domStorageEnabled = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                val html = "<html><body style='margin:0;display:flex;align-items:center;justify-content:center;background:#111;height:100vh;'>$svgContent</body></html>"
                                tag = activePath
                                loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                            }
                        },
                        update = { wv ->
                            if (wv.tag != activePath) {
                                wv.tag = activePath
                                val html = "<html><body style='margin:0;display:flex;align-items:center;justify-content:center;background:#111;height:100vh;'>$svgContent</body></html>"
                                wv.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                            }
                        }
                    )
                }
                currentBmp != null -> {
                    Image(
                        bitmap = currentBmp.asImageBitmap(),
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
                else -> {
                    Text(
                        if (isPt) "Não foi possível abrir a imagem." else "Failed to load image.",
                        color = Color.LightGray,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }

    if (showInfo) {
        AlertDialog(
            shape = RoundedCornerShape(16.dp),
            onDismissRequest = { showInfo = false },
            title = { Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${if (isPt) "Tamanho" else "Size"}: ${FormatUtils.formatBytes(file.length())}", fontSize = 13.sp)
                    bitmap?.let { b ->
                        Text("${if (isPt) "Resolução" else "Resolution"}: ${b.width} × ${b.height} px", fontSize = 13.sp)
                    }
                    Text("${if (isPt) "Modificado" else "Modified"}: ${FormatUtils.formatDate(file.lastModified())}", fontSize = 13.sp)
                    Text("${if (isPt) "Caminho" else "Path"}: ${file.absolutePath}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfo = false },
                    modifier = Modifier.tvFocusHighlight(RoundedCornerShape(12.dp))
                ) { Text("OK") }
            }
        )
    }
}
