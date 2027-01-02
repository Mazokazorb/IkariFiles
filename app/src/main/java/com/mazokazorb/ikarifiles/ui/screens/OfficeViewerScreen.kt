package com.mazokazorb.ikarifiles.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mazokazorb.ikarifiles.ui.theme.IkariTeal
import com.mazokazorb.ikarifiles.ui.theme.tvFocusHighlight
import com.mazokazorb.ikarifiles.util.FormatUtils
import com.mazokazorb.ikarifiles.util.OfficeBlock
import com.mazokazorb.ikarifiles.util.OfficeDocumentContent
import com.mazokazorb.ikarifiles.util.OfficeTextExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfficeViewerScreen(
    path: String,
    isPt: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val file = remember(path) { File(path) }
    var doc by remember { mutableStateOf<OfficeDocumentContent?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var selectedSectionIndex by remember { mutableIntStateOf(0) }
    var fontSizeSp by remember { mutableStateOf(15f) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    LaunchedEffect(path) {
        loading = true
        errorMsg = null
        val res = withContext(Dispatchers.IO) {
            runCatching { OfficeTextExtractor.extract(file) }
        }
        loading = false
        res.onSuccess {
            doc = it
            selectedSectionIndex = 0
        }.onFailure {
            errorMsg = it.localizedMessage ?: if (isPt) "Não foi possível ler este documento." else "Could not read this document."
        }
    }

    val currentSection = doc?.sections?.getOrNull(selectedSectionIndex)
    val visibleBlocks = remember(currentSection, searchQuery) {
        val raw = currentSection?.blocks.orEmpty()
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) raw
        else raw.filter { b ->
            when (b) {
                is OfficeBlock.Heading -> b.text.lowercase().contains(q)
                is OfficeBlock.Paragraph -> b.text.lowercase().contains(q)
                is OfficeBlock.Bullet -> b.text.lowercase().contains(q)
                is OfficeBlock.TableRow -> b.cells.any { it.lowercase().contains(q) }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.tvFocusHighlight(CircleShape)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        val fmt = doc?.formatLabel ?: file.extension.uppercase()
                        Text(
                            "$fmt • ${FormatUtils.formatBytes(file.length())} • ${if (isPt) "Somente leitura" else "Read-only"}",
                            fontSize = 11.sp,
                            color = IkariTeal,
                            maxLines = 1
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showSearch = !showSearch; if (!showSearch) searchQuery = "" },
                        modifier = Modifier.tvFocusHighlight(CircleShape)
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = if (isPt) "Buscar" else "Search")
                    }
                    IconButton(
                        onClick = { fontSizeSp = (fontSizeSp - 2f).coerceAtLeast(12f) },
                        modifier = Modifier.tvFocusHighlight(CircleShape)
                    ) {
                        Icon(Icons.Rounded.TextDecrease, contentDescription = "A-")
                    }
                    IconButton(
                        onClick = { fontSizeSp = (fontSizeSp + 2f).coerceAtMost(24f) },
                        modifier = Modifier.tvFocusHighlight(CircleShape)
                    ) {
                        Icon(Icons.Rounded.TextIncrease, contentDescription = "A+")
                    }
                    IconButton(
                        onClick = {
                            val txt = doc?.plainText.orEmpty()
                            if (txt.isNotEmpty()) {
                                FormatUtils.copyToClipboard(
                                    context,
                                    file.name,
                                    txt,
                                    if (isPt) "Texto copiado!" else "Text copied!"
                                )
                            }
                        },
                        modifier = Modifier.tvFocusHighlight(CircleShape)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = if (isPt) "Copiar texto" else "Copy text")
                    }
                    IconButton(
                        onClick = { FormatUtils.openExternal(context, file) },
                        modifier = Modifier.tvFocusHighlight(CircleShape)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = if (isPt) "Abrir com..." else "Open with...")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (showSearch) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(if (isPt) "Filtrar no documento..." else "Filter in document...") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }

            val sections = doc?.sections.orEmpty()
            if (sections.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    sections.forEachIndexed { idx, sec ->
                        FilterChip(
                            selected = idx == selectedSectionIndex,
                            onClick = { selectedSectionIndex = idx },
                            label = { Text(sec.title ?: "${idx + 1}", fontSize = 12.sp, maxLines = 1) },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(10.dp))
                        )
                    }
                }
            }

            when {
                loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = IkariTeal)
                    }
                }
                errorMsg != null -> {
                    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Rounded.Description, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(errorMsg.orEmpty(), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Button(
                                onClick = { FormatUtils.openExternal(context, file) },
                                colors = ButtonDefaults.buttonColors(containerColor = IkariTeal),
                                modifier = Modifier.tvFocusHighlight(RoundedCornerShape(12.dp))
                            ) {
                                Text(if (isPt) "Abrir com outro app" else "Open with another app")
                            }
                        }
                    }
                }
                visibleBlocks.isEmpty() -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            if (searchQuery.isNotBlank()) (if (isPt) "Nenhum trecho encontrado." else "No matching text.")
                            else (if (isPt) "Documento sem texto legível." else "No readable text in document."),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                else -> {
                    SelectionContainer {
                        val listState = rememberLazyListState()
                        val scope = rememberCoroutineScope()
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown) {
                                        when (ev.key) {
                                            Key.PageDown -> {
                                                val target = (listState.firstVisibleItemIndex + 8).coerceAtMost((visibleBlocks.size - 1).coerceAtLeast(0))
                                                scope.launch { listState.animateScrollToItem(target) }
                                                true
                                            }
                                            Key.PageUp -> {
                                                val target = (listState.firstVisibleItemIndex - 8).coerceAtLeast(0)
                                                scope.launch { listState.animateScrollToItem(target) }
                                                true
                                            }
                                            else -> false
                                        }
                                    } else false
                                },
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(visibleBlocks) { block ->
                                when (block) {
                                    is OfficeBlock.Heading -> {
                                        val sizeBoost = when (block.level) {
                                            1 -> 6f
                                            2 -> 3f
                                            else -> 1.5f
                                        }
                                        Text(
                                            text = block.text,
                                            fontSize = (fontSizeSp + sizeBoost).sp,
                                            lineHeight = (fontSizeSp + sizeBoost + 6f).sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                                        )
                                    }
                                    is OfficeBlock.Paragraph -> {
                                        Text(
                                            text = block.text,
                                            fontSize = fontSizeSp.sp,
                                            lineHeight = (fontSizeSp + 7f).sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    is OfficeBlock.Bullet -> {
                                        Row(modifier = Modifier.fillMaxWidth().padding(start = 6.dp)) {
                                            Text(
                                                "•  ",
                                                fontSize = fontSizeSp.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = IkariTeal
                                            )
                                            Text(
                                                text = block.text,
                                                fontSize = fontSizeSp.sp,
                                                lineHeight = (fontSizeSp + 6f).sp,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                    is OfficeBlock.TableRow -> {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState())
                                                .background(
                                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                                    RoundedCornerShape(6.dp)
                                                )
                                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            block.cells.forEach { cell ->
                                                Text(
                                                    text = cell.ifBlank { "—" },
                                                    fontSize = (fontSizeSp - 1.5f).coerceAtLeast(11f).sp,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.widthIn(min = 56.dp, max = 260.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            if (doc?.truncated == true) {
                                item {
                                    Text(
                                        text = if (isPt) "Exibição limitada para manter o app rápido. Use 'Abrir com...' para o documento completo."
                                        else "Display truncated for performance. Use 'Open with...' for the full document.",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 12.dp)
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
