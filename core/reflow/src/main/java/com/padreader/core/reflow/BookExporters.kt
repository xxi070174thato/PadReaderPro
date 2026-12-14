package com.padreader.core.reflow

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Export a reflowed book back out as EPUB or TXT. */
object BookExporters {

    fun exportTxt(title: String, paragraphs: List<EditableParagraph>): ByteArray {
        val sb = StringBuilder()
        sb.append(title).append("\n\n")
        for (p in paragraphs) {
            if (p.text.trim().startsWith("[[IMG:")) continue
            if (p.headingLevel > 0) sb.append("\n").append(p.text.trim()).append("\n\n")
            else {
                val text = p.text.trim()
                val indent = if (text.any { it.code in 0x4E00..0x9FFF }) "　　" else ""
                sb.append(indent).append(text).append("\n")
            }
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    fun exportEpub(
        title: String,
        paragraphs: List<EditableParagraph>,
        images: Map<String, ByteArray> = emptyMap()
    ): ByteArray {
        // Split into chapters by headings.
        val chapters = mutableListOf<Pair<String, MutableList<EditableParagraph>>>()
        var currentTitle = title
        var current = mutableListOf<EditableParagraph>()
        chapters.add(currentTitle to current)
        for (p in paragraphs) {
            if (p.headingLevel in 1..2 && current.isNotEmpty()) {
                currentTitle = p.text.trim()
                current = mutableListOf()
                chapters.add(currentTitle to current)
            }
            current.add(p)
        }
        fun esc(s: String): String = s
            .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;")

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            // mimetype must be first and stored.
            val mime = "application/epub+zip".toByteArray(Charsets.US_ASCII)
            val crc = CRC32().apply { update(mime) }
            zip.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mime.size.toLong()
                this.crc = crc.value
            })
            zip.write(mime)
            zip.closeEntry()

            fun add(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            add(
                "META-INF/container.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>"""
            )
            val usedImages = paragraphs.mapNotNull {
                it.text.trim().removePrefix("[[IMG:").removeSuffix("]]")
                    .takeIf { name -> it.text.trim().startsWith("[[IMG:") && images.containsKey(name) }
            }.distinct()
            val language = if (paragraphs.any { para ->
                    para.text.any { it.code in 0x4E00..0x9FFF }
                }
            ) "zh-CN" else "en"
            val navItems = chapters.indices.joinToString("\n") {
                "<li><a href=\"ch$it.xhtml\">${esc(chapters[it].first)}</a></li>"
            }
            val manifest = (listOf(
                "<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>"
            ) + chapters.indices.map {
                """<item id="ch$it" href="ch$it.xhtml" media-type="application/xhtml+xml"/>"""
            } + usedImages.mapIndexed { index, name ->
                val media = when (name.substringAfterLast('.', "").lowercase()) {
                    "png" -> "image/png"
                    "webp" -> "image/webp"
                    "gif" -> "image/gif"
                    "svg" -> "image/svg+xml"
                    else -> "image/jpeg"
                }
                """<item id="img$index" href="images/$name" media-type="$media"/>"""
            }).joinToString("\n")
            val spine = chapters.indices.joinToString("\n") { """<itemref idref="ch$it"/>""" }
            add(
                "OEBPS/content.opf",
                """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" unique-identifier="bookid" version="3.0">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="bookid">urn:uuid:${java.util.UUID.randomUUID()}</dc:identifier>
    <dc:title>${esc(title)}</dc:title>
    <dc:language>$language</dc:language>
    <meta property="dcterms:modified">2026-01-01T00:00:00Z</meta>
  </metadata>
  <manifest>
$manifest
  </manifest>
  <spine>
$spine
  </spine>
</package>"""
            )
            add(
                "OEBPS/nav.xhtml",
                """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
<head><title>目录</title></head>
<body><nav epub:type="toc"><ol>
$navItems
</ol></nav></body></html>"""
            )
            for (name in usedImages) {
                zip.putNextEntry(ZipEntry("OEBPS/images/$name"))
                zip.write(images.getValue(name))
                zip.closeEntry()
            }
            chapters.forEachIndexed { index, (chapterTitle, paras) ->
                val body = paras.joinToString("\n") { p ->
                    val trimmed = p.text.trim()
                    when {
                        trimmed.startsWith("[[IMG:") -> {
                            val name = trimmed.removePrefix("[[IMG:").removeSuffix("]]")
                            if (images.containsKey(name)) {
                                "<p><img src=\"images/$name\" alt=\"\"/></p>"
                            } else ""
                        }
                        p.headingLevel > 0 -> "<h2>${esc(trimmed)}</h2>"
                        else -> "<p>${esc(trimmed)}</p>"
                    }
                }
                add(
                    "OEBPS/ch$index.xhtml",
                    """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>${esc(chapterTitle)}</title></head>
<body>
$body
</body></html>"""
                )
            }
        }
        return out.toByteArray()
    }
}
