package com.mazokazorb.ikarifiles

import com.mazokazorb.ikarifiles.archive.ArchiveManager
import com.mazokazorb.ikarifiles.archive.ArchiveSplitHelper
import com.mazokazorb.ikarifiles.archive.IsoReader
import com.mazokazorb.ikarifiles.util.ExtraFormatParsers
import com.mazokazorb.ikarifiles.util.OfficeTextExtractor
import com.mazokazorb.ikarifiles.audio.QueueMath
import com.mazokazorb.ikarifiles.ftp.QrHelper
import com.mazokazorb.ikarifiles.model.FileCategory
import com.mazokazorb.ikarifiles.model.classifyExtension
import com.mazokazorb.ikarifiles.ui.screens.computeBatchRenamedName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IkariFilesUnitTests {

    @Test
    fun classifyExtension_recognizesAllCoreCategories() {
        assertEquals(FileCategory.VIDEO, classifyExtension("mp4"))
        assertEquals(FileCategory.VIDEO, classifyExtension("MKV"))
        assertEquals(FileCategory.AUDIO, classifyExtension("mp3"))
        assertEquals(FileCategory.AUDIO, classifyExtension("flac"))
        assertEquals(FileCategory.IMAGE, classifyExtension("png"))
        assertEquals(FileCategory.PDF, classifyExtension("pdf"))
        assertEquals(FileCategory.ARCHIVE, classifyExtension("zip"))
        assertEquals(FileCategory.ARCHIVE, classifyExtension("7z"))
        assertEquals(FileCategory.APK, classifyExtension("apk"))
        assertEquals(FileCategory.DOCUMENT, classifyExtension("epub"))
        assertEquals(FileCategory.TEXT, classifyExtension("kt"))
        assertEquals(FileCategory.OTHER, classifyExtension("unknownext"))
    }

    @Test
    fun parseFtpUrl_supportsFtpFtpsAndInitialPath() {
        val plain = QrHelper.parseFtpUrl("ftp://USER:1234@192.168.1.101:2121/musicas")
        assertNotNull(plain)
        assertEquals("192.168.1.101", plain!!.host)
        assertEquals(2121, plain.port)
        assertEquals("USER", plain.username)
        assertEquals("1234", plain.password)
        assertFalse(plain.useFtps)
        assertFalse(plain.anonymous)
        assertEquals("/musicas", plain.initialPath)

        val secure = QrHelper.parseFtpUrl("ftps://10.0.0.5:990")
        assertNotNull(secure)
        assertTrue(secure!!.useFtps)
        assertTrue(secure.anonymous)
        assertEquals(990, secure.port)
        assertEquals("/", secure.initialPath)
    }

    @Test
    fun queueMath_updatesCurrentIndexOnMove() {
        assertEquals(3, QueueMath.indexAfterMove(currentIndex = 1, fromIndex = 1, toIndex = 3))
        assertEquals(0, QueueMath.indexAfterMove(currentIndex = 1, fromIndex = 0, toIndex = 2))
        assertEquals(2, QueueMath.indexAfterMove(currentIndex = 1, fromIndex = 3, toIndex = 0))
        assertEquals(1, QueueMath.indexAfterMove(currentIndex = 1, fromIndex = 2, toIndex = 4))
    }

    @Test
    fun queueMath_updatesCurrentIndexOnRemove() {
        assertEquals(0, QueueMath.indexAfterRemove(currentIndex = 1, removedIndex = 0, newSize = 3))
        assertEquals(1, QueueMath.indexAfterRemove(currentIndex = 1, removedIndex = 2, newSize = 3))
        assertEquals(1, QueueMath.indexAfterRemove(currentIndex = 2, removedIndex = 2, newSize = 2))
        assertEquals(0, QueueMath.indexAfterRemove(currentIndex = 0, removedIndex = 0, newSize = 0))
    }

    @Test
    fun batchRename_appliesPrefixSuffixReplaceAndNumbering() {
        val f = File("/tmp/foto antiga.jpg")
        val renamed = computeBatchRenamedName(
            original = f,
            index = 0,
            prefix = "viagem_",
            suffix = "_edit",
            findText = "antiga",
            replaceText = "nova",
            addNumbering = true
        )
        assertEquals("viagem_foto nova_edit_001.jpg", renamed)
    }

    @Test
    fun classifyExtension_recognizesNewArchiveAndBundleFormats() {
        assertEquals(FileCategory.ARCHIVE, classifyExtension("iso"))
        assertEquals(FileCategory.ARCHIVE, classifyExtension("arj"))
        assertEquals(FileCategory.ARCHIVE, classifyExtension("lz4"))
        assertEquals(FileCategory.ARCHIVE, classifyExtension("mtz"))
        assertEquals(FileCategory.ARCHIVE, classifyExtension("001"))
        assertEquals(FileCategory.ARCHIVE, classifyExtension("z01"))
        assertEquals(FileCategory.APK, classifyExtension("apkm"))
        assertTrue(ArchiveSplitHelper.isZipLike("tema.mtz"))
        assertTrue(ArchiveSplitHelper.isZipLike("pacote.apkm"))
    }

    @Test
    fun archiveSplitHelper_detectsAndAssemblesNumericVolumes() {
        val dir = kotlin.io.path.createTempDirectory("ikari_split_test").toFile()
        try {
            val part1 = File(dir, "backup.zip.001").apply { writeText("AB") }
            val part2 = File(dir, "backup.zip.002").apply { writeText("CD") }
            assertTrue(ArchiveSplitHelper.isNumericSplitVolume(part1.name))
            assertEquals("backup.zip", ArchiveSplitHelper.baseArchiveName(part1.name))
            assertEquals("backup", ArchiveSplitHelper.suggestedExtractFolderName("backup.zip.001"))
            assertEquals("projeto", ArchiveSplitHelper.suggestedExtractFolderName("projeto.tar.gz"))
            assertEquals("logs", ArchiveSplitHelper.suggestedExtractFolderName("logs.tar.bz2"))
            assertEquals("dump", ArchiveSplitHelper.suggestedExtractFolderName("dump.tar.lz4"))
            assertEquals("sistema", ArchiveSplitHelper.suggestedExtractFolderName("sistema.iso"))
            val vols = ArchiveSplitHelper.collectNumericVolumes(part1)
            assertEquals(listOf(part1, part2), vols)
            val joined = ArchiveSplitHelper.assembleToTemp(vols, File(dir, "tmp"))
            assertEquals("ABCD", joined.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun archiveManager_compressesAndTestsTarBz2AndTarLz4() {
        val dir = kotlin.io.path.createTempDirectory("ikari_arc_test").toFile()
        try {
            val src = File(dir, "nota.txt").apply { writeText("IkariFiles v2.2.0 offline test!") }
            for (fmt in listOf(ArchiveManager.Format.TAR_BZ2, ArchiveManager.Format.TAR_LZ4, ArchiveManager.Format.ZIP)) {
                val out = File(dir, "pacote.${fmt.ext}")
                ArchiveManager.compress(listOf(src), out, fmt)
                assertTrue("${fmt.ext} should exist", out.exists() && out.length() > 0L)
                val entries = ArchiveManager.listEntries(out)
                assertTrue(entries.any { it.name.endsWith("nota.txt") })
                val tr = ArchiveManager.testArchive(out)
                assertTrue("${fmt.ext} integrity failed: ${tr.failedEntries}", tr.allOk)
                assertEquals(1, tr.okFiles)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun isoReader_listsExtractsAndVerifiesSyntheticIso9660() {
        val dir = kotlin.io.path.createTempDirectory("ikari_iso_test").toFile()
        try {
            val sectorSize = 2048
            val isoBytes = ByteArray(sectorSize * 20)
            // Sector 16: Primary Volume Descriptor
            val pvd = 16 * sectorSize
            isoBytes[pvd] = 1
            "CD001".toByteArray(Charsets.US_ASCII).copyInto(isoBytes, pvd + 1)
            isoBytes[pvd + 6] = 1
            // Root directory record at offset 156: points to sector 18, size 2048
            val rootRec = pvd + 156
            isoBytes[rootRec] = 34
            writeLe32(isoBytes, rootRec + 2, 18)
            writeLe32(isoBytes, rootRec + 10, sectorSize)
            isoBytes[rootRec + 25] = 0x02 // directory
            isoBytes[rootRec + 32] = 1
            isoBytes[rootRec + 33] = 0

            // Sector 17: Terminator
            val term = 17 * sectorSize
            isoBytes[term] = 0xFF.toByte()
            "CD001".toByteArray(Charsets.US_ASCII).copyInto(isoBytes, term + 1)

            // Sector 18: Root directory containing HELLO.TXT;1 at sector 19
            val payload = "Ola ISO-9660!".toByteArray(Charsets.UTF_8)
            val dOff = 18 * sectorSize
            val nameBytes = "HELLO.TXT;1".toByteArray(Charsets.US_ASCII)
            val recLen = 33 + nameBytes.size + (if (nameBytes.size % 2 == 0) 1 else 0)
            isoBytes[dOff] = recLen.toByte()
            writeLe32(isoBytes, dOff + 2, 19)
            writeLe32(isoBytes, dOff + 10, payload.size)
            isoBytes[dOff + 25] = 0x00 // file
            isoBytes[dOff + 32] = nameBytes.size.toByte()
            nameBytes.copyInto(isoBytes, dOff + 33)

            // Sector 19: File payload
            payload.copyInto(isoBytes, 19 * sectorSize)

            val isoFile = File(dir, "teste.iso").apply { writeBytes(isoBytes) }
            val entries = IsoReader.listEntries(isoFile)
            assertEquals(1, entries.size)
            assertEquals("HELLO.TXT", entries.first().name)
            assertTrue(IsoReader.verify(isoFile).allOk)

            val outDir = File(dir, "out")
            IsoReader.extract(isoFile, outDir, want = { true })
            assertEquals("Ola ISO-9660!", File(outDir, "HELLO.TXT").readText())
        } finally {
            dir.deleteRecursively()
        }
    }


    @Test
    fun officeTextExtractorSupportsMicrosoftVariantsAndRtf() {
        val supported = listOf("docx", "docm", "dotx", "dotm", "xlsx", "xlsm", "xltx", "xltm", "pptx", "pptm", "potx", "potm", "ppsx", "ppsm", "odt", "ods", "odp", "rtf")
        supported.forEach { ext ->
            assertTrue("Expected .$ext to be supported", OfficeTextExtractor.isSupported(ext))
        }
        assertFalse(OfficeTextExtractor.isSupported("exe"))

        val f = File.createTempFile("ikari_rtf_", ".rtf")
        try {
            f.writeText("{\\rtf1\\ansi Ola mundo!\\par Segunda linha}")
            val doc = OfficeTextExtractor.extract(f)
            assertEquals("RTF", doc.formatLabel)
            assertTrue(doc.sections.isNotEmpty())
            val joined = doc.sections.flatMap { it.blocks }.joinToString(" ") {
                when (it) {
                    is com.mazokazorb.ikarifiles.util.OfficeBlock.Paragraph -> it.text
                    is com.mazokazorb.ikarifiles.util.OfficeBlock.Heading -> it.text
                    is com.mazokazorb.ikarifiles.util.OfficeBlock.Bullet -> it.text
                    is com.mazokazorb.ikarifiles.util.OfficeBlock.TableRow -> it.cells.joinToString(" ")
                }
            }
            assertTrue(joined.contains("Ola mundo"))
        } finally {
            f.delete()
        }
    }

    @Test
    fun extraFormatParsersCsvAndTsv() {
        val f = File.createTempFile("ikari_csv_", ".csv")
        try {
            f.writeText("nome,idade,cidade\nAna,28,Recife\n\"Joao, Jr\",35,Olinda\n")
            val tbl = ExtraFormatParsers.parseDelimited(f)
            assertEquals(listOf("nome", "idade", "cidade"), tbl.headers)
            assertEquals(2, tbl.rows.size)
            assertEquals("Joao, Jr", tbl.rows[1][0])
            assertEquals("Olinda", tbl.rows[1][2])
        } finally {
            f.delete()
        }
    }

    @Test
    fun extraFormatParsersVcfAndIcs() {
        val vcf = File.createTempFile("ikari_vcf_", ".vcf")
        val ics = File.createTempFile("ikari_ics_", ".ics")
        try {
            vcf.writeText("BEGIN:VCARD\nVERSION:3.0\nFN:Maria Silva\nTEL:+5581999990000\nEMAIL:maria@example.com\nEND:VCARD\n")
            val contacts = ExtraFormatParsers.parseVcf(vcf)
            assertEquals(1, contacts.size)
            assertEquals("Maria Silva", contacts[0].name)
            assertEquals("+5581999990000", contacts[0].phones.first())

            ics.writeText("BEGIN:VCALENDAR\nBEGIN:VEVENT\nSUMMARY:Reuniao Ikari\nDTSTART:20270110T140000Z\nLOCATION:Online\nEND:VEVENT\nEND:VCALENDAR\n")
            val events = ExtraFormatParsers.parseIcs(ics)
            assertEquals(1, events.size)
            assertEquals("Reuniao Ikari", events[0].summary)
            assertEquals("Online", events[0].location)
        } finally {
            vcf.delete()
            ics.delete()
        }
    }

    @Test
    fun extraFormatParsersSubtitlesPlaylistAndMarkdown() {
        val srt = File.createTempFile("ikari_sub_", ".srt")
        val ass = File.createTempFile("ikari_sub_", ".ass")
        val m3u = File.createTempFile("ikari_pl_", ".m3u")
        try {
            srt.writeText("1\n00:00:01,000 --> 00:00:03,000\n<i>Ola</i> mundo\n\n2\n00:00:04,000 --> 00:00:06,000\nTudo bem?\n")
            val srtCues = ExtraFormatParsers.parseSubtitles(srt)
            assertEquals(2, srtCues.size)
            assertEquals("Ola mundo", srtCues[0].text)

            ass.writeText("[Events]\nDialogue: 0,0:00:01.00,0:00:03.00,Default,,0,0,0,,{\\i1}Linha 1\\NLinha 2\n")
            val assCues = ExtraFormatParsers.parseSubtitles(ass)
            assertEquals(1, assCues.size)
            assertEquals("Linha 1\nLinha 2", assCues[0].text)

            m3u.writeText("#EXTM3U\n#EXTINF:120,Faixa Um\n/music/um.mp3\n")
            val entries = ExtraFormatParsers.parsePlaylist(m3u)
            assertEquals(1, entries.size)
            assertEquals("Faixa Um", entries[0].title)
            assertEquals("/music/um.mp3", entries[0].target)

            val html = ExtraFormatParsers.markdownToSafeHtml("# Titulo\n\n**Negrito** e <script>alert(1)</script>", isDark = true)
            assertTrue(html.contains("<h1>Titulo</h1>"))
            assertTrue(html.contains("<strong>Negrito</strong>"))
            assertFalse(html.contains("<script>"))
        } finally {
            srt.delete()
            ass.delete()
            m3u.delete()
        }
    }

    @Test
    fun extraFormatParsersTorrentAndFb2() {
        val tor = File.createTempFile("ikari_tor_", ".torrent")
        val fb2 = File.createTempFile("ikari_fb2_", ".fb2")
        try {
            // Minimal valid bencoded torrent: d4:infod6:lengthi1024e4:name9:demo.file12:piece lengthi262144e6:pieces20:01234567890123456789ee
            val bencode = "d8:announce18:http://t.local/ann4:infod6:lengthi1024e4:name9:demo.file12:piece lengthi262144e6:pieces20:01234567890123456789ee"
            tor.writeBytes(bencode.toByteArray(Charsets.ISO_8859_1))
            val info = ExtraFormatParsers.parseTorrent(tor)
            assertEquals("demo.file", info.name)
            assertEquals(1024L, info.totalSizeBytes)
            assertTrue(info.trackers.contains("http://t.local/ann"))

            // Confirm structured viewer extension routing (FB2 uses android.util.Xml on-device)
            listOf("vcf", "ics", "csv", "tsv", "pem", "crt", "cer", "der", "m3u", "m3u8", "pls", "srt", "vtt", "ass", "ssa", "fb2", "torrent").forEach { ext ->
                assertTrue("Expected .$ext to be structured-supported", ExtraFormatParsers.isStructuredSupported(ext))
            }
            assertFalse(ExtraFormatParsers.isStructuredSupported("exe"))
        } finally {
            tor.delete()
            fb2.delete()
        }
    }

    private fun writeLe32(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }
}
