package com.mazokazorb.ikarifiles.util

import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.Charset
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale

data class VcfContact(
    val name: String,
    val org: String = "",
    val phones: List<String> = emptyList(),
    val emails: List<String> = emptyList(),
    val note: String = ""
)

data class IcsEvent(
    val summary: String,
    val start: String = "",
    val end: String = "",
    val location: String = "",
    val description: String = "",
    val organizer: String = ""
)

data class DelimitedTable(
    val delimiter: Char,
    val headers: List<String>,
    val rows: List<List<String>>,
    val truncated: Boolean = false
)

data class CertInfo(
    val subject: String,
    val issuer: String,
    val serialHex: String,
    val validFrom: String,
    val validUntil: String,
    val algorithm: String,
    val sha256: String,
    val sha1: String
)

data class PlaylistEntry(
    val title: String,
    val target: String,
    val isRemoteUrl: Boolean
)

data class SubtitleCue(
    val index: String,
    val timing: String,
    val text: String
)

data class TorrentFileEntry(
    val path: String,
    val sizeBytes: Long
)

data class TorrentInfo(
    val name: String,
    val totalSizeBytes: Long,
    val announce: String,
    val trackers: List<String>,
    val comment: String,
    val createdBy: String,
    val files: List<TorrentFileEntry>
)

data class StructuredTreeNode(
    val key: String,
    val valuePreview: String = "",
    val children: List<StructuredTreeNode> = emptyList()
)

object ExtraFormatParsers {
    private val ASS_TAG_REGEX = Regex("\\{[^}]*\\}")
    private val BLANK_LINES_REGEX = Regex("\\n{2,}")
    private val SUB_TAG_REGEX = Regex("<[^>]+>")
    private val MD_CODE_REGEX = Regex("`([^`]+)`")
    private val MD_BOLD_REGEX = Regex("\\*\\*([^*]+)\\*\\*")
    private val MD_ITALIC_REGEX = Regex("\\*([^*]+)\\*")

    val STRUCTURED_EXTENSIONS = setOf(
        "vcf", "ics", "csv", "tsv", "pem", "crt", "cer", "der",
        "m3u", "m3u8", "pls", "srt", "vtt", "ass", "ssa",
        "fb2", "torrent"
    )

    fun isStructuredSupported(ext: String): Boolean = ext.lowercase() in STRUCTURED_EXTENSIONS

    // ─── #2 VCF ────────────────────────────────────────────────────────────────
    fun parseVcf(file: File): List<VcfContact> {
        val rawLines = unfoldLines(file.readText(Charsets.UTF_8))
        val out = mutableListOf<VcfContact>()
        var inCard = false
        var fn = ""
        var n = ""
        var org = ""
        var note = ""
        val phones = mutableListOf<String>()
        val emails = mutableListOf<String>()
        for (line in rawLines) {
            when {
                line.equals("BEGIN:VCARD", ignoreCase = true) -> {
                    inCard = true
                    fn = ""; n = ""; org = ""; note = ""
                    phones.clear(); emails.clear()
                }
                line.equals("END:VCARD", ignoreCase = true) && inCard -> {
                    inCard = false
                    val bestName = fn.ifBlank {
                        n.split(';').filter { it.isNotBlank() }.reversed().joinToString(" ")
                    }.ifBlank { "Contato" }
                    out.add(VcfContact(bestName, org, phones.toList(), emails.toList(), note))
                }
                inCard -> {
                    val colon = line.indexOf(':')
                    if (colon <= 0) continue
                    val keyPart = line.substring(0, colon).uppercase()
                    val keyBase = keyPart.substringBefore(';')
                    var value = line.substring(colon + 1).trim()
                    if (keyPart.contains("QUOTED-PRINTABLE")) value = decodeQuotedPrintable(value)
                    value = value.replace("\\n", "\n").replace("\\,", ",").replace("\\;", ";")
                    when (keyBase) {
                        "FN" -> fn = value
                        "N" -> n = value
                        "ORG" -> org = value.replace(';', ' ').trim()
                        "TEL" -> if (value.isNotBlank()) phones.add(value)
                        "EMAIL" -> if (value.isNotBlank()) emails.add(value)
                        "NOTE" -> note = value
                    }
                }
            }
        }
        return out
    }

    // ─── #3 ICS ────────────────────────────────────────────────────────────────
    fun parseIcs(file: File): List<IcsEvent> {
        val rawLines = unfoldLines(file.readText(Charsets.UTF_8))
        val out = mutableListOf<IcsEvent>()
        var inEvent = false
        var summary = ""; var start = ""; var end = ""; var loc = ""; var desc = ""; var org = ""
        for (line in rawLines) {
            when {
                line.equals("BEGIN:VEVENT", ignoreCase = true) -> {
                    inEvent = true
                    summary = ""; start = ""; end = ""; loc = ""; desc = ""; org = ""
                }
                line.equals("END:VEVENT", ignoreCase = true) && inEvent -> {
                    inEvent = false
                    out.add(IcsEvent(summary.ifBlank { "Evento" }, start, end, loc, desc, org))
                }
                inEvent -> {
                    val colon = line.indexOf(':')
                    if (colon <= 0) continue
                    val keyBase = line.substring(0, colon).substringBefore(';').uppercase()
                    val value = line.substring(colon + 1)
                        .replace("\\n", "\n").replace("\\,", ",").replace("\\;", ";").trim()
                    when (keyBase) {
                        "SUMMARY" -> summary = value
                        "DTSTART" -> start = formatIcsDate(value)
                        "DTEND" -> end = formatIcsDate(value)
                        "LOCATION" -> loc = value
                        "DESCRIPTION" -> desc = value
                        "ORGANIZER" -> org = value.removePrefix("mailto:").removePrefix("MAILTO:")
                    }
                }
            }
        }
        return out
    }

    private fun unfoldLines(text: String): List<String> {
        val result = mutableListOf<String>()
        for (line in text.replace("\r\n", "\n").replace("\r", "\n").split('\n')) {
            if ((line.startsWith(' ') || line.startsWith('\t')) && result.isNotEmpty()) {
                result[result.lastIndex] = result.last() + line.substring(1)
            } else if (line.isNotBlank()) {
                result.add(line)
            }
        }
        return result
    }

    private fun decodeQuotedPrintable(input: String): String {
        val bytes = mutableListOf<Byte>()
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c == '=' && i + 2 < input.length) {
                val hex = input.substring(i + 1, i + 3)
                val b = hex.toIntOrNull(16)
                if (b != null) {
                    bytes.add(b.toByte())
                    i += 3
                    continue
                }
            }
            bytes.add(c.code.toByte())
            i++
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    private fun formatIcsDate(raw: String): String {
        val clean = raw.trimEnd('Z')
        return when {
            clean.length >= 15 && clean[8] == 'T' -> {
                val y = clean.substring(0, 4); val m = clean.substring(4, 6); val d = clean.substring(6, 8)
                val hh = clean.substring(9, 11); val mm = clean.substring(11, 13)
                "$d/$m/$y $hh:$mm" + if (raw.endsWith('Z')) " UTC" else ""
            }
            clean.length >= 8 -> {
                "${clean.substring(6, 8)}/${clean.substring(4, 6)}/${clean.substring(0, 4)}"
            }
            else -> raw
        }
    }

    // ─── #5 CSV / TSV ──────────────────────────────────────────────────────────
    fun parseDelimited(file: File, maxRows: Int = 500): DelimitedTable {
        val isTsv = file.extension.equals("tsv", true)
        val lines = file.bufferedReader(Charset.forName(CharsetDetector.detectCharsetName(file))).useLines { seq ->
            seq.take(maxRows + 2).toList()
        }
        if (lines.isEmpty()) return DelimitedTable(',', emptyList(), emptyList())
        val delimiter = when {
            isTsv -> '\t'
            lines.first().count { it == ';' } > lines.first().count { it == ',' } -> ';'
            lines.first().count { it == '\t' } > lines.first().count { it == ',' } -> '\t'
            else -> ','
        }
        val parsed = lines.map { splitDelimitedLine(it, delimiter) }
        val headers = parsed.first()
        val dataRows = parsed.drop(1).take(maxRows)
        val truncated = parsed.size - 1 > maxRows
        return DelimitedTable(delimiter, headers, dataRows, truncated)
    }

    private fun splitDelimitedLine(line: String, delim: Char): List<String> {
        val out = mutableListOf<String>()
        val buf = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        buf.append('"'); i += 2; continue
                    }
                    inQuotes = !inQuotes
                }
                c == delim && !inQuotes -> {
                    out.add(buf.toString().trim()); buf.setLength(0)
                }
                else -> buf.append(c)
            }
            i++
        }
        out.add(buf.toString().trim())
        return out
    }

    // ─── #10 PEM / CRT / CER / DER ─────────────────────────────────────────────
    fun parseCertificate(file: File): List<CertInfo> {
        val cf = CertificateFactory.getInstance("X.509")
        val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())
        val certs = file.inputStream().use { ins -> cf.generateCertificates(ins) }
        return certs.filterIsInstance<X509Certificate>().map { cert ->
            val enc = cert.encoded
            CertInfo(
                subject = cert.subjectX500Principal.name,
                issuer = cert.issuerX500Principal.name,
                serialHex = cert.serialNumber.toString(16).uppercase(),
                validFrom = sdf.format(cert.notBefore),
                validUntil = sdf.format(cert.notAfter),
                algorithm = cert.sigAlgName,
                sha256 = digestHex(enc, "SHA-256"),
                sha1 = digestHex(enc, "SHA-1")
            )
        }
    }

    private fun digestHex(data: ByteArray, alg: String): String {
        val md = MessageDigest.getInstance(alg).digest(data)
        return md.joinToString(":") { "%02X".format(it) }
    }

    // ─── #11 M3U / M3U8 / PLS ──────────────────────────────────────────────────
    fun parsePlaylist(file: File): List<PlaylistEntry> {
        val lines = file.readLines(Charsets.UTF_8).map { it.trim() }.filter { it.isNotEmpty() }
        val ext = file.extension.lowercase()
        val out = mutableListOf<PlaylistEntry>()
        if (ext == "pls") {
            val files = mutableMapOf<String, String>()
            val titles = mutableMapOf<String, String>()
            for (l in lines) {
                if (l.startsWith("File", true) && '=' in l) {
                    val k = l.substringBefore('=').substring(4)
                    files[k] = l.substringAfter('=').trim()
                } else if (l.startsWith("Title", true) && '=' in l) {
                    val k = l.substringBefore('=').substring(5)
                    titles[k] = l.substringAfter('=').trim()
                }
            }
            files.toSortedMap().forEach { (k, target) ->
                val title = titles[k] ?: File(target).name.ifBlank { target }
                val isUrl = target.startsWith("http://", true) || target.startsWith("https://", true)
                val resolved = if (isUrl || File(target).isAbsolute) target else File(file.parentFile, target).absolutePath
                out.add(PlaylistEntry(title, resolved, isUrl))
            }
        } else {
            var pendingTitle: String? = null
            for (l in lines) {
                if (l.startsWith("#EXTINF:", true)) {
                    pendingTitle = l.substringAfter(',', "").trim().ifBlank { null }
                } else if (!l.startsWith('#')) {
                    val isUrl = l.startsWith("http://", true) || l.startsWith("https://", true)
                    val resolved = if (isUrl || File(l).isAbsolute) l else File(file.parentFile, l).absolutePath
                    val title = pendingTitle ?: File(l).name.ifBlank { l }
                    out.add(PlaylistEntry(title, resolved, isUrl))
                    pendingTitle = null
                }
            }
        }
        return out
    }

    // ─── #12 SRT / VTT / ASS / SSA ─────────────────────────────────────────────
    fun parseSubtitles(file: File): List<SubtitleCue> {
        val text = file.readText(Charset.forName(CharsetDetector.detectCharsetName(file)))
            .replace("\uFEFF", "").replace("\r\n", "\n").replace("\r", "\n")
        val ext = file.extension.lowercase()
        val out = mutableListOf<SubtitleCue>()
        if (ext == "ass" || ext == "ssa") {
            var idx = 1
            for (line in text.split('\n')) {
                if (line.startsWith("Dialogue:", true)) {
                    val parts = line.substringAfter(':').split(',', limit = 10)
                    if (parts.size >= 10) {
                        val timing = "${parts[1].trim()} → ${parts[2].trim()}"
                        val cleaned = parts[9]
                            .replace(ASS_TAG_REGEX, "")
                            .replace("\\N", "\n")
                            .replace("\\n", "\n")
                            .trim()
                        if (cleaned.isNotEmpty()) out.add(SubtitleCue("#${idx++}", timing, cleaned))
                    }
                }
            }
            return out
        }
        // SRT / VTT
        val blocks = text.split(BLANK_LINES_REGEX)
        var idx = 1
        for (b in blocks) {
            val lines = b.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty() || lines[0].startsWith("WEBVTT", true) || lines[0].startsWith("NOTE")) continue
            val timeIdx = lines.indexOfFirst { "-->" in it }
            if (timeIdx < 0) continue
            val cueNum = if (timeIdx > 0) lines[0] else "#$idx"
            val timing = lines[timeIdx]
            val body = lines.drop(timeIdx + 1).joinToString("\n")
                .replace(SUB_TAG_REGEX, "").trim()
            if (body.isNotEmpty()) {
                out.add(SubtitleCue(cueNum, timing, body))
                idx++
            }
        }
        return out
    }

    // ─── #13 FB2 ───────────────────────────────────────────────────────────────
    fun parseFb2(file: File): OfficeDocumentContent {
        val blocks = mutableListOf<OfficeBlock>()
        var bookTitle = ""
        file.inputStream().use { ins ->
            val p = Xml.newPullParser()
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            p.setInput(ins, "UTF-8")
            var event = p.eventType
            var inBody = false
            var inTitle = false
            var inTitleInfo = false
            var inBookTitle = false
            var inParagraph = false
            val buf = StringBuilder()
            while (event != XmlPullParser.END_DOCUMENT && blocks.size < 2500) {
                when (event) {
                    XmlPullParser.START_TAG -> when (p.name.substringAfter(':')) {
                        "title-info" -> inTitleInfo = true
                        "book-title" -> if (inTitleInfo) { inBookTitle = true; buf.setLength(0) }
                        "body" -> inBody = true
                        "title" -> if (inBody) inTitle = true
                        "p" -> if (inBody) { inParagraph = true; buf.setLength(0) }
                    }
                    XmlPullParser.TEXT -> if (inBookTitle || inParagraph) buf.append(p.text.orEmpty())
                    XmlPullParser.END_TAG -> when (p.name.substringAfter(':')) {
                        "title-info" -> inTitleInfo = false
                        "book-title" -> {
                            bookTitle = buf.toString().trim()
                            inBookTitle = false
                        }
                        "title" -> inTitle = false
                        "p" -> {
                            val txt = buf.toString().trim()
                            if (txt.isNotEmpty()) {
                                blocks.add(if (inTitle) OfficeBlock.Heading(txt, 2) else OfficeBlock.Paragraph(txt))
                            }
                            inParagraph = false
                        }
                        "body" -> inBody = false
                    }
                }
                event = p.next()
            }
        }
        return OfficeDocumentContent("FB2", listOf(OfficeSection(bookTitle.ifBlank { null }, blocks)))
    }

    // ─── #15 Torrent (Pure Kotlin Bencode) ─────────────────────────────────────
    fun parseTorrent(file: File): TorrentInfo {
        val data = file.readBytes()
        val dec = BencodeDecoder(data)
        val root = dec.decode() as? Map<*, *> ?: throw IllegalStateException("Arquivo .torrent inválido.")
        val announce = root["announce"]?.asBencodeString().orEmpty()
        val trackers = mutableListOf<String>()
        if (announce.isNotBlank()) trackers.add(announce)
        (root["announce-list"] as? List<*>)?.forEach { tier ->
            (tier as? List<*>)?.forEach { u ->
                val s = u?.asBencodeString().orEmpty()
                if (s.isNotBlank() && s !in trackers) trackers.add(s)
            }
        }
        val comment = root["comment"]?.asBencodeString().orEmpty()
        val createdBy = root["created by"]?.asBencodeString().orEmpty()
        val info = root["info"] as? Map<*, *> ?: emptyMap<Any, Any>()
        val name = info["name"]?.asBencodeString().orEmpty().ifBlank { file.nameWithoutExtension }
        val filesList = mutableListOf<TorrentFileEntry>()
        val multi = info["files"] as? List<*>
        val totalSize = if (multi != null) {
            var sum = 0L
            for (item in multi) {
                val m = item as? Map<*, *> ?: continue
                val len = (m["length"] as? Long) ?: 0L
                val pathParts = (m["path"] as? List<*>)?.mapNotNull { it?.asBencodeString() }.orEmpty()
                val relPath = pathParts.joinToString("/").ifBlank { "?" }
                filesList.add(TorrentFileEntry(relPath, len))
                sum += len
            }
            sum
        } else {
            val len = (info["length"] as? Long) ?: 0L
            filesList.add(TorrentFileEntry(name, len))
            len
        }
        return TorrentInfo(name, totalSize, announce, trackers, comment, createdBy, filesList)
    }

    private fun Any.asBencodeString(): String = when (this) {
        is ByteArray -> String(this, Charsets.UTF_8)
        else -> toString()
    }

    private class BencodeDecoder(private val data: ByteArray) {
        private var pos = 0
        fun decode(): Any {
            if (pos >= data.size) throw IllegalStateException("Fim inesperado no .torrent")
            return when (data[pos].toInt().toChar()) {
                'i' -> decodeInt()
                'l' -> decodeList()
                'd' -> decodeDict()
                in '0'..'9' -> decodeBytes()
                else -> throw IllegalStateException("Byte Bencode inválido na posição $pos")
            }
        }
        private fun decodeInt(): Long {
            pos++ // skip 'i'
            val end = data.indexOfFrom('e'.code.toByte(), pos)
            val s = String(data, pos, end - pos, Charsets.US_ASCII)
            pos = end + 1
            return s.toLongOrNull() ?: 0L
        }
        private fun decodeBytes(): ByteArray {
            val colon = data.indexOfFrom(':'.code.toByte(), pos)
            val len = String(data, pos, colon - pos, Charsets.US_ASCII).toInt()
            pos = colon + 1
            val slice = data.copyOfRange(pos, (pos + len).coerceAtMost(data.size))
            pos += len
            return slice
        }
        private fun decodeList(): List<Any> {
            pos++ // skip 'l'
            val list = mutableListOf<Any>()
            while (pos < data.size && data[pos].toInt().toChar() != 'e') {
                list.add(decode())
            }
            if (pos < data.size) pos++
            return list
        }
        private fun decodeDict(): Map<String, Any> {
            pos++ // skip 'd'
            val map = linkedMapOf<String, Any>()
            while (pos < data.size && data[pos].toInt().toChar() != 'e') {
                val k = String(decodeBytes(), Charsets.UTF_8)
                val v = decode()
                map[k] = v
            }
            if (pos < data.size) pos++
            return map
        }
        private fun ByteArray.indexOfFrom(target: Byte, start: Int): Int {
            for (i in start until size) if (this[i] == target) return i
            throw IllegalStateException("Delimitador ausente no .torrent")
        }
    }

    // ─── #16 JSON / XML Tree ───────────────────────────────────────────────────
    fun parseJsonTree(file: File): StructuredTreeNode {
        val raw = file.readText(Charsets.UTF_8)
        val parsed = JSONTokener(raw).nextValue()
        return jsonToNode(file.name, parsed, 0)
    }

    private fun jsonToNode(key: String, value: Any?, depth: Int): StructuredTreeNode {
        if (depth > 16) return StructuredTreeNode(key, "...")
        return when (value) {
            is JSONObject -> {
                val kids = mutableListOf<StructuredTreeNode>()
                val keys = value.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    kids.add(jsonToNode(k, value.opt(k), depth + 1))
                }
                StructuredTreeNode(key, "{${kids.size}}", kids)
            }
            is JSONArray -> {
                val kids = (0 until value.length().coerceAtMost(300)).map { idx ->
                    jsonToNode("[$idx]", value.opt(idx), depth + 1)
                }
                StructuredTreeNode(key, "[${value.length()}]", kids)
            }
            null, JSONObject.NULL -> StructuredTreeNode(key, "null")
            else -> StructuredTreeNode(key, value.toString())
        }
    }

    fun parseXmlTree(file: File): StructuredTreeNode {
        val ins: InputStream = ByteArrayInputStream(file.readBytes())
        val stack = ArrayDeque<MutableNode>()
        var rootNode: MutableNode? = null
        ins.use {
            val p = Xml.newPullParser()
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            p.setInput(it, "UTF-8")
            var event = p.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val attrs = (0 until p.attributeCount).joinToString(" ") { i ->
                            "${p.getAttributeName(i)}=\"${p.getAttributeValue(i)}\""
                        }
                        val node = MutableNode(p.name, attrs)
                        if (stack.isNotEmpty()) stack.last().children.add(node)
                        else rootNode = node
                        stack.addLast(node)
                    }
                    XmlPullParser.TEXT -> {
                        val t = p.text?.trim().orEmpty()
                        if (t.isNotEmpty() && stack.isNotEmpty()) {
                            stack.last().text.append(t)
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (stack.isNotEmpty()) stack.removeLast()
                    }
                }
                event = p.next()
            }
        }
        return rootNode?.toImmutable() ?: StructuredTreeNode(file.name, "(vazio)")
    }

    private class MutableNode(val key: String, val attrs: String) {
        val text = StringBuilder()
        val children = mutableListOf<MutableNode>()
        fun toImmutable(): StructuredTreeNode {
            val preview = buildString {
                if (attrs.isNotEmpty()) append(attrs)
                val t = text.toString().trim()
                if (t.isNotEmpty()) {
                    if (isNotEmpty()) append(" • ")
                    append(t.take(120))
                }
            }
            return StructuredTreeNode(key, preview, children.map { it.toImmutable() })
        }
    }

    // ─── #6 Markdown to Safe HTML ──────────────────────────────────────────────
    fun markdownToSafeHtml(md: String, isDark: Boolean): String {
        val bg = if (isDark) "#121212" else "#FFFFFF"
        val fg = if (isDark) "#EAEAEA" else "#1E1E1E"
        val codeBg = if (isDark) "#1E1E1E" else "#F2F4F7"
        val border = if (isDark) "#333333" else "#D0D7DE"
        val accent = "#00BFA5"

        val body = StringBuilder()
        var inCode = false
        var inList = false
        for (raw in md.replace("\r\n", "\n").split('\n')) {
            val line = raw
            if (line.trim().startsWith("```")) {
                if (inList) { body.append("</ul>"); inList = false }
                if (!inCode) { body.append("<pre><code>"); inCode = true }
                else { body.append("</code></pre>"); inCode = false }
                continue
            }
            if (inCode) {
                body.append(escapeHtml(line)).append('\n')
                continue
            }
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                if (inList) { body.append("</ul>"); inList = false }
                continue
            }
            when {
                trimmed.startsWith("### ") -> {
                    if (inList) { body.append("</ul>"); inList = false }
                    body.append("<h3>").append(inlineMd(trimmed.substring(4))).append("</h3>")
                }
                trimmed.startsWith("## ") -> {
                    if (inList) { body.append("</ul>"); inList = false }
                    body.append("<h2>").append(inlineMd(trimmed.substring(3))).append("</h2>")
                }
                trimmed.startsWith("# ") -> {
                    if (inList) { body.append("</ul>"); inList = false }
                    body.append("<h1>").append(inlineMd(trimmed.substring(2))).append("</h1>")
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    if (!inList) { body.append("<ul>"); inList = true }
                    body.append("<li>").append(inlineMd(trimmed.substring(2))).append("</li>")
                }
                trimmed.startsWith("> ") -> {
                    if (inList) { body.append("</ul>"); inList = false }
                    body.append("<blockquote>").append(inlineMd(trimmed.substring(2))).append("</blockquote>")
                }
                trimmed == "---" || trimmed == "***" -> {
                    if (inList) { body.append("</ul>"); inList = false }
                    body.append("<hr/>")
                }
                else -> {
                    if (inList) { body.append("</ul>"); inList = false }
                    body.append("<p>").append(inlineMd(trimmed)).append("</p>")
                }
            }
        }
        if (inList) body.append("</ul>")
        if (inCode) body.append("</code></pre>")

        return """
            <!DOCTYPE html><html><head><meta charset="utf-8"/>
            <style>
            body{background:$bg;color:$fg;font-family:sans-serif;line-height:1.55;padding:16px;font-size:15px;word-wrap:break-word;}
            h1,h2,h3{color:$accent;margin-top:1.1em;margin-bottom:0.4em;}
            h1{border-bottom:1px solid $border;padding-bottom:6px;font-size:1.5em;}
            h2{font-size:1.25em;} h3{font-size:1.1em;}
            pre{background:$codeBg;border:1px solid $border;border-radius:8px;padding:12px;overflow-x:auto;}
            code{background:$codeBg;padding:2px 5px;border-radius:4px;font-family:monospace;font-size:0.92em;}
            pre code{background:transparent;padding:0;}
            blockquote{border-left:3px solid $accent;margin:8px 0;padding:4px 12px;opacity:0.85;}
            hr{border:none;border-top:1px solid $border;margin:16px 0;}
            </style></head><body>$body</body></html>
        """.trimIndent()
    }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun inlineMd(s: String): String {
        var r = escapeHtml(s)
        r = r.replace(MD_CODE_REGEX, "<code>$1</code>")
        r = r.replace(MD_BOLD_REGEX, "<strong>$1</strong>")
        r = r.replace(MD_ITALIC_REGEX, "<em>$1</em>")
        return r
    }
}
