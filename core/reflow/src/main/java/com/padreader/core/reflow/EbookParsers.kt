package com.padreader.core.reflow

import java.io.ByteArrayInputStream
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

/**
 * Multi-format ebook parsing: every mainstream novel format is converted to
 * the same EditableParagraph list the PDF reflow pipeline produces, so smart
 * typesetting, auto-pagination, fonts and themes work identically.
 * Supported: EPUB, TXT, MOBI, AZW, AZW3, PRC, PDB, FB2, HTML, DOCX, ODT,
 * RTF, Markdown. (CBZ/CBR comics are handled as image pages in the app.)
 */
data class ParsedEbook(
    val title: String?,
    val author: String?,
    val paragraphs: List<EditableParagraph>,
    val coverBytes: ByteArray? = null,
    val chapterCount: Int = 1,
    val images: Map<String, ByteArray> = emptyMap()
)

object EbookParsers {

    val TEXT_FORMATS = setOf(
        "EPUB", "TXT", "MOBI", "AZW", "AZW3", "PRC", "PDB",
        "FB2", "HTML", "HTM", "XHTML", "DOCX", "ODT", "RTF", "MD", "MARKDOWN"
    )
    val COMIC_FORMATS = setOf("CBZ", "CBR")

    fun formatOf(fileName: String): String? {
        val name = fileName.lowercase()
        return when {
            name.endsWith(".fb2.zip") -> "FB2"
            else -> name.substringAfterLast('.', "").uppercase()
                .takeIf { it in TEXT_FORMATS || it in COMIC_FORMATS || it == "PDF" }
        }
    }

    fun parse(format: String, bytes: ByteArray): ParsedEbook = when (format) {
        "EPUB" -> parseEpub(bytes)
        "TXT" -> parseTxt(bytes)
        "MOBI", "AZW", "AZW3", "PRC", "PDB" -> parseMobi(bytes)
        "FB2" -> parseFb2(bytes)
        "HTML", "HTM", "XHTML" -> parseHtml(bytes)
        "DOCX" -> parseDocx(bytes)
        "ODT" -> parseOdt(bytes)
        "RTF" -> parseRtf(bytes)
        "MD", "MARKDOWN" -> parseMarkdown(bytes)
        else -> error("不支持的格式：$format")
    }

    // ---------- shared helpers ----------

    class ParaBuilder {
        val list = mutableListOf<EditableParagraph>()
        var chapter = 0
        private var seq = 0
        fun add(text: String, headingLevel: Int = 0) {
            val clean = text.replace(Regex("[ \\t\\u00A0]+"), " ").trim()
            if (clean.isEmpty()) return
            if (headingLevel > 0 && list.isNotEmpty()) chapter++
            list.add(EditableParagraph("eb_${seq++}", chapter, 0, seq.toFloat(), clean, headingLevel))
        }
        fun build(
            title: String?, author: String?, cover: ByteArray? = null,
            images: Map<String, ByteArray> = emptyMap()
        ) = ParsedEbook(title, author, list, cover, chapter + 1, images)
    }

    fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, Charsets.UTF_16LE).trimStart('\uFEFF')
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, Charsets.UTF_16BE).trimStart('\uFEFF')
        }
        val utf8 = String(bytes, Charsets.UTF_8)
        val bad = utf8.count { it == '\uFFFD' }
        if (bad == 0 || bad < utf8.length / 200 + 1) return utf8
        // Chinese novels are usually GBK / GB18030 when not UTF-8.
        return runCatching { String(bytes, Charset.forName("GB18030")) }.getOrDefault(utf8)
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val data = zip.readBytes()
                    if (data.size < 64 * 1024 * 1024) map[entry.name] = data
                }
                entry = zip.nextEntry
            }
        }
        return map
    }

    private fun unescapeHtml(s: String): String = s
        .replace("&nbsp;", " ").replace("&#160;", " ")
        .replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")
        .replace(Regex("&#x([0-9a-fA-F]+);")) { m ->
            m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: ""
        }
        .replace(Regex("&#(\\d+);")) { m ->
            m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: ""
        }
        .replace("&amp;", "&")

    /** Convert an HTML/XHTML fragment into paragraphs with heading levels. */
    fun htmlToParagraphs(html: String, builder: ParaBuilder) {
        var s = html
            .replace(Regex("(?is)<script.*?</script>"), "")
            .replace(Regex("(?is)<style.*?</style>"), "")
            .replace(Regex("(?is)<head.*?</head>"), "")
        // Mark block boundaries.
        s = s.replace(Regex("(?i)<img[^>]+src=\"([^\"]+)\"[^>]*>")) { m ->
            "\n\n[[IMG:${m.groupValues[1]}]]\n\n"
        }
        s = s.replace(Regex("(?i)<br\\s*/?>"), "\n")
        s = s.replace(Regex("(?i)</(p|div|li|blockquote|tr|section|article)>"), "\n\n")
        s = s.replace(Regex("(?i)<h1[^>]*>"), "\n\n\u0001H1\u0002")
            .replace(Regex("(?i)<h2[^>]*>"), "\n\n\u0001H2\u0002")
            .replace(Regex("(?i)<h[3-6][^>]*>"), "\n\n\u0001H3\u0002")
            .replace(Regex("(?i)</h[1-6]>"), "\n\n")
        s = s.replace(Regex("(?is)<[^>]+>"), "")
        s = unescapeHtml(s)
        for (chunk in s.split(Regex("\n\\s*\n"))) {
            val text = chunk.replace("\n", " ").trim()
            if (text.isEmpty()) continue
            when {
                text.startsWith("\u0001H1\u0002") -> builder.add(text.drop(4), 1)
                text.startsWith("\u0001H2\u0002") -> builder.add(text.drop(4), 2)
                text.startsWith("\u0001H3\u0002") -> builder.add(text.drop(4), 3)
                else -> builder.add(text)
            }
        }
    }

    private val CHAPTER_REGEX = Regex(
        "^\\s*(第[0-9零一二三四五六七八九十百千两]+[章回节卷部篇集].{0,40}|Chapter\\s+\\d+.{0,60}|卷[0-9零一二三四五六七八九十百千]+.{0,40}|序章|楔子|引子|尾声|后记|番外.{0,30})\\s*$",
        RegexOption.IGNORE_CASE
    )

    // ---------- TXT ----------

    private fun parseTxt(bytes: ByteArray): ParsedEbook {
        val text = decodeText(bytes)
        val b = ParaBuilder()
        var title: String? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (title == null && line.length <= 40 && !CHAPTER_REGEX.matches(line)) {
                title = line
                b.add(line, 1)
                continue
            }
            if (CHAPTER_REGEX.matches(line)) b.add(line, 2) else b.add(line)
        }
        return b.build(title, null)
    }

    // ---------- EPUB ----------

    private fun parseEpub(bytes: ByteArray): ParsedEbook {
        val files = unzip(bytes)
        val container = files["META-INF/container.xml"]?.let { decodeText(it) } ?: ""
        val opfPath = Regex("full-path=\"([^\"]+)\"").find(container)?.groupValues?.get(1)
            ?: files.keys.firstOrNull { it.endsWith(".opf", true) }
            ?: error("EPUB 缺少 OPF")
        val opf = decodeText(files[opfPath] ?: error("EPUB OPF 无法读取"))
        val opfDir = opfPath.substringBeforeLast('/', "")
        fun resolve(href: String): String {
            val clean = href.substringBefore('#')
                .replace("%20", " ")
            val joined = if (opfDir.isEmpty()) clean else "$opfDir/$clean"
            val parts = mutableListOf<String>()
            for (p in joined.split('/')) {
                when (p) {
                    "", "." -> Unit
                    ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                    else -> parts.add(p)
                }
            }
            return parts.joinToString("/")
        }
        val title = Regex("(?is)<dc:title[^>]*>(.*?)</dc:title>").find(opf)?.groupValues?.get(1)
            ?.let { unescapeHtml(it).trim() }
        val author = Regex("(?is)<dc:creator[^>]*>(.*?)</dc:creator>").find(opf)?.groupValues?.get(1)
            ?.let { unescapeHtml(it).trim() }
        val manifest = mutableMapOf<String, String>()
        var coverHref: String? = null
        for (m in Regex("(?is)<item\\s+([^>]+)/?>").findAll(opf)) {
            val attrs = m.groupValues[1]
            val id = Regex("id=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1) ?: continue
            val href = Regex("href=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1) ?: continue
            manifest[id] = href
            if (attrs.contains("cover-image") || id.contains("cover", true)) coverHref = href
        }
        Regex("(?is)<meta[^>]+name=\"cover\"[^>]+content=\"([^\"]+)\"").find(opf)
            ?.groupValues?.get(1)?.let { coverHref = manifest[it] ?: coverHref }
        val spine = Regex("(?is)<itemref\\s+[^>]*idref=\"([^\"]+)\"").findAll(opf)
            .map { it.groupValues[1] }.toList()
        val b = ParaBuilder()
        if (!title.isNullOrBlank()) b.add(title, 1)
        val images = mutableMapOf<String, ByteArray>()
        var imageSeq = 0
        fun rewriteImages(html: String, chapterHref: String): String {
            val chapterDir = resolve(chapterHref).substringBeforeLast('/', "")
            return html.replace(Regex("(?i)(<img[^>]+src=\")([^\"]+)(\")")) { m ->
                val src = m.groupValues[2]
                val resolved = if (chapterDir.isEmpty()) resolve(src)
                else resolve("$chapterDir/$src".removePrefix("$opfDir/"))
                val data = files[resolved] ?: files[src]
                    ?: files.entries.firstOrNull { it.key.endsWith(src.substringAfterLast('/')) }?.value
                if (data == null || data.size < 3000) {
                    m.value
                } else {
                    val ext = src.substringAfterLast('.', "jpg").lowercase()
                        .takeIf { it in setOf("jpg", "jpeg", "png", "webp", "gif") } ?: "jpg"
                    val name = "img_${imageSeq++}.$ext"
                    images[name] = data
                    m.groupValues[1] + name + m.groupValues[3]
                }
            }
        }
        for (idref in spine) {
            val href = manifest[idref] ?: continue
            val data = files[resolve(href)] ?: files[href] ?: continue
            htmlToParagraphs(rewriteImages(decodeText(data), href), b)
        }
        if (b.list.size <= 1) { // spine failed: fall back to all html files in name order
            files.keys.filter { it.endsWith(".xhtml", true) || it.endsWith(".html", true) || it.endsWith(".htm", true) }
                .sorted().forEach { htmlToParagraphs(decodeText(files[it]!!), b) }
        }
        val cover = coverHref?.let { files[resolve(it)] ?: files[it] }
        return b.build(title, author, cover, images)
    }

    // ---------- HTML / Markdown ----------

    private fun parseHtml(bytes: ByteArray): ParsedEbook {
        val html = decodeText(bytes)
        val title = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)
            ?.let { unescapeHtml(it).trim() }
        val b = ParaBuilder()
        htmlToParagraphs(html, b)
        return b.build(title, null)
    }

    private fun parseMarkdown(bytes: ByteArray): ParsedEbook {
        val b = ParaBuilder()
        var title: String? = null
        val buf = StringBuilder()
        fun flush() {
            if (buf.isNotBlank()) b.add(buf.toString())
            buf.clear()
        }
        for (raw in decodeText(bytes).lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#") -> {
                    flush()
                    val level = line.takeWhile { it == '#' }.length.coerceAtMost(3)
                    val text = line.dropWhile { it == '#' }.trim()
                    if (title == null) title = text
                    b.add(text, level)
                }
                line.isEmpty() -> flush()
                else -> {
                    val clean = line.replace(Regex("[*_`>]"), "")
                        .replace(Regex("\\[([^]]+)]\\([^)]+\\)"), "$1")
                    if (buf.isNotEmpty()) buf.append(' ')
                    buf.append(clean)
                }
            }
        }
        flush()
        return b.build(title, null)
    }

    // ---------- FB2 ----------

    private fun parseFb2(bytes: ByteArray): ParsedEbook {
        val data = if (bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            unzip(bytes).values.firstOrNull() ?: bytes
        } else bytes
        val xml = decodeText(data)
        val title = Regex("(?is)<book-title>(.*?)</book-title>").find(xml)?.groupValues?.get(1)
            ?.let { unescapeHtml(it).trim() }
        val first = Regex("(?is)<first-name>(.*?)</first-name>").find(xml)?.groupValues?.get(1)
        val last = Regex("(?is)<last-name>(.*?)</last-name>").find(xml)?.groupValues?.get(1)
        val author = listOfNotNull(first, last).joinToString(" ").trim().ifEmpty { null }
        val b = ParaBuilder()
        if (!title.isNullOrBlank()) b.add(title, 1)
        val body = Regex("(?is)<body[^>]*>(.*)</body>").find(xml)?.groupValues?.get(1) ?: xml
        // Section titles become headings, <p> become paragraphs, in order.
        val token = Regex("(?is)<title>(.*?)</title>|<subtitle>(.*?)</subtitle>|<p[^>]*>(.*?)</p>")
        for (m in token.findAll(body)) {
            val inner = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: continue
            val text = unescapeHtml(inner.replace(Regex("(?is)<[^>]+>"), " ")).trim()
            val isTitle = m.value.startsWith("<title", true) || m.value.startsWith("<subtitle", true)
            b.add(text, if (isTitle) 2 else 0)
        }
        return b.build(title, author)
    }

    // ---------- DOCX / ODT ----------

    private fun parseDocx(bytes: ByteArray): ParsedEbook {
        val files = unzip(bytes)
        val xml = files["word/document.xml"]?.let { decodeText(it) } ?: error("DOCX 缺少 document.xml")
        val core = files["docProps/core.xml"]?.let { decodeText(it) } ?: ""
        val title = Regex("(?is)<dc:title>(.*?)</dc:title>").find(core)?.groupValues?.get(1)
            ?.let { unescapeHtml(it).trim() }
        val author = Regex("(?is)<dc:creator>(.*?)</dc:creator>").find(core)?.groupValues?.get(1)
            ?.let { unescapeHtml(it).trim() }
        val b = ParaBuilder()
        for (m in Regex("(?is)<w:p[ >].*?</w:p>").findAll(xml)) {
            val p = m.value
            val style = Regex("w:pStyle w:val=\"([^\"]+)\"").find(p)?.groupValues?.get(1) ?: ""
            val text = Regex("(?is)<w:t[^>]*>(.*?)</w:t>").findAll(p)
                .joinToString("") { unescapeHtml(it.groupValues[1]) }
            val heading = when {
                style.contains("Heading1", true) || style.contains("Title", true) -> 1
                style.contains("Heading2", true) -> 2
                style.contains("Heading", true) -> 3
                CHAPTER_REGEX.matches(text.trim()) -> 2
                else -> 0
            }
            b.add(text, heading)
        }
        return b.build(title, author)
    }

    private fun parseOdt(bytes: ByteArray): ParsedEbook {
        val files = unzip(bytes)
        val xml = files["content.xml"]?.let { decodeText(it) } ?: error("ODT 缺少 content.xml")
        val meta = files["meta.xml"]?.let { decodeText(it) } ?: ""
        val title = Regex("(?is)<dc:title>(.*?)</dc:title>").find(meta)?.groupValues?.get(1)
            ?.let { unescapeHtml(it).trim() }
        val b = ParaBuilder()
        val token = Regex("(?is)<text:h[^>]*>(.*?)</text:h>|<text:p[^>]*>(.*?)</text:p>")
        for (m in token.findAll(xml)) {
            val inner = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() } ?: continue
            val text = unescapeHtml(inner.replace(Regex("(?is)<[^>]+>"), "")).trim()
            b.add(text, if (m.value.startsWith("<text:h", true)) 2 else 0)
        }
        return b.build(title, null)
    }

    // ---------- RTF ----------

    private fun parseRtf(bytes: ByteArray): ParsedEbook {
        val raw = String(bytes, Charsets.ISO_8859_1)
        val out = StringBuilder()
        var i = 0
        var skipDepth = -1
        var depth = 0
        val skipGroups = setOf("fonttbl", "colortbl", "stylesheet", "info", "pict", "object", "header", "footer")
        while (i < raw.length) {
            val c = raw[i]
            when {
                c == '{' -> { depth++; i++ }
                c == '}' -> {
                    if (skipDepth == depth) skipDepth = -1
                    depth--; i++
                }
                c == '\\' && i + 1 < raw.length -> {
                    val next = raw[i + 1]
                    if (next == '\'') { // \'xx byte in GBK/ANSI
                        val hex = raw.substring(i + 2, minOf(i + 4, raw.length))
                        val byteVal = hex.toIntOrNull(16)
                        if (byteVal != null && skipDepth < 0) {
                            // Collect consecutive \'xx as GBK bytes.
                            val gbk = mutableListOf<Byte>()
                            var j = i
                            while (j + 3 < raw.length && raw[j] == '\\' && raw[j + 1] == '\'') {
                                raw.substring(j + 2, j + 4).toIntOrNull(16)?.let { gbk.add(it.toByte()) }
                                j += 4
                            }
                            out.append(runCatching {
                                String(gbk.toByteArray(), Charset.forName("GB18030"))
                            }.getOrDefault(""))
                            i = j
                        } else i += 4
                    } else if (next.isLetter()) {
                        var j = i + 1
                        while (j < raw.length && raw[j].isLetter()) j++
                        val word = raw.substring(i + 1, j)
                        var num = ""
                        if (j < raw.length && (raw[j] == '-' || raw[j].isDigit())) {
                            val start = j
                            if (raw[j] == '-') j++
                            while (j < raw.length && raw[j].isDigit()) j++
                            num = raw.substring(start, j)
                        }
                        if (j < raw.length && raw[j] == ' ') j++
                        if (word in skipGroups && skipDepth < 0) skipDepth = depth
                        if (skipDepth < 0) {
                            when (word) {
                                "par", "sect", "page" -> out.append("\n\n")
                                "line" -> out.append("\n")
                                "tab" -> out.append(' ')
                                "u" -> num.toIntOrNull()?.let {
                                    out.append((if (it < 0) it + 65536 else it).toChar())
                                }
                            }
                        }
                        i = j
                    } else {
                        if (skipDepth < 0 && next in "\\{}") out.append(next)
                        i += 2
                    }
                }
                c == '\r' || c == '\n' -> i++
                else -> {
                    if (skipDepth < 0) out.append(c)
                    i++
                }
            }
        }
        val b = ParaBuilder()
        for (chunk in out.toString().split(Regex("\n\\s*\n"))) {
            val text = chunk.replace("\n", " ").trim()
            if (text.isEmpty()) continue
            b.add(text, if (CHAPTER_REGEX.matches(text)) 2 else 0)
        }
        return b.build(null, null)
    }

    // ---------- MOBI / AZW / AZW3 / PRC / PDB ----------

    private fun u16(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    private fun u32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 24) or ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or (b[off + 3].toLong() and 0xFF)

    /** PalmDOC LZ77 decompression. */
    private fun palmDocDecompress(data: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < data.size) {
            val c = data[i].toInt() and 0xFF
            i++
            when {
                c == 0 -> out.write(0)
                c in 1..8 -> {
                    val n = minOf(c, data.size - i)
                    out.write(data, i, n); i += n
                }
                c <= 0x7F -> out.write(c)
                c <= 0xBF -> {
                    if (i >= data.size) break
                    val pair = (c shl 8) or (data[i].toInt() and 0xFF)
                    i++
                    val distance = (pair shr 3) and 0x7FF
                    val length = (pair and 0x7) + 3
                    val buf = out.toByteArray()
                    var pos = buf.size - distance
                    if (distance == 0 || pos < 0) continue
                    repeat(length) {
                        val byte = if (pos < buf.size) buf[pos] else out.toByteArray()[pos]
                        out.write(byte.toInt())
                        pos++
                    }
                }
                else -> {
                    out.write(' '.code)
                    out.write(c xor 0x80)
                }
            }
        }
        return out.toByteArray()
    }

    private fun parseMobi(bytes: ByteArray): ParsedEbook {
        require(bytes.size > 78) { "文件太小，不是 MOBI" }
        val recordCount = u16(bytes, 76)
        require(recordCount > 0) { "MOBI 记录为空" }
        val offsets = (0 until recordCount).map { u32(bytes, 78 + it * 8).toInt() }
        fun record(index: Int): ByteArray {
            val start = offsets[index]
            val end = if (index + 1 < recordCount) offsets[index + 1] else bytes.size
            return bytes.copyOfRange(start.coerceIn(0, bytes.size), end.coerceIn(start, bytes.size))
        }
        val header = record(0)
        val compression = u16(header, 0)
        val textRecordCount = u16(header, 8)
        var encoding = Charsets.UTF_8
        var title: String? = null
        var extraDataFlags = 0
        if (header.size > 16 && String(header, 16, 4, Charsets.US_ASCII) == "MOBI") {
            val mobiLen = u32(header, 20).toInt()
            if (header.size >= 32) {
                encoding = if (u32(header, 28) == 65001L) Charsets.UTF_8
                else runCatching { Charset.forName("GB18030") }.getOrDefault(Charsets.ISO_8859_1)
            }
            if (header.size >= 92) {
                val nameOff = u32(header, 84).toInt()
                val nameLen = u32(header, 88).toInt()
                if (nameOff in header.indices && nameLen in 1..512 && nameOff + nameLen <= header.size) {
                    title = String(header, nameOff, nameLen, encoding).trim()
                }
            }
            if (mobiLen >= 0xF0 && header.size >= 16 + 0xF2) {
                extraDataFlags = u16(header, 16 + 0xF0)
            }
        }
        if (title.isNullOrBlank()) {
            title = String(bytes, 0, 32, Charsets.ISO_8859_1).trim('\u0000', ' ')
                .takeIf { it.isNotBlank() }
        }
        val textBytes = java.io.ByteArrayOutputStream()
        for (r in 1..minOf(textRecordCount, recordCount - 1)) {
            var rec = record(r)
            // Strip trailing extra-data entries flagged in the MOBI header.
            if (extraDataFlags != 0 && rec.isNotEmpty()) {
                var flags = extraDataFlags shr 1
                var size = rec.size
                while (flags != 0 && size > 0) {
                    if (flags and 1 != 0) {
                        // variable-width integer at the end, read backwards
                        var value = 0
                        var shift = 0
                        var pos = size - 1
                        while (pos >= 0) {
                            val byte = rec[pos].toInt() and 0xFF
                            value = value or ((byte and 0x7F) shl shift)
                            shift += 7
                            pos--
                            if (byte and 0x80 != 0) break
                        }
                        size -= value
                    }
                    flags = flags shr 1
                }
                if (extraDataFlags and 1 != 0) size -= (rec.last().toInt() and 0x3) + 1
                if (size in 0 until rec.size) rec = rec.copyOf(size)
            }
            val decoded = when (compression) {
                2 -> palmDocDecompress(rec)
                else -> rec
            }
            textBytes.write(decoded)
        }
        val html = String(textBytes.toByteArray(), encoding)
        val b = ParaBuilder()
        if (!title.isNullOrBlank()) b.add(title, 1)
        htmlToParagraphs(html, b)
        if (b.list.size <= 1) {
            // Plain PalmDOC text (PDB): split lines like TXT.
            for (line in html.lineSequence()) {
                val t = line.trim()
                if (t.isNotEmpty()) b.add(t, if (CHAPTER_REGEX.matches(t)) 2 else 0)
            }
        }
        return b.build(title, null)
    }
}
