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
            if (p.headingLevel > 0) sb.append("\n").append(p.text.trim()).append("\n\n")
            else sb.append("　　").append(p.text.trim()).append("\n")
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    fun exportEpub(title: String, paragraphs: List<EditableParagraph>): ByteArray {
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
            val manifest = chapters.indices.joinToString("\n") {
                """<item id="ch$it" href="ch$it.xhtml" media-type="application/xhtml+xml"/>"""
            }
            val spine = chapters.indices.joinToString("\n") { """<itemref idref="ch$it"/>""" }
            add(
                "OEBPS/content.opf",
                """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" unique-identifier="bookid" version="3.0">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="bookid">urn:uuid:${java.util.UUID.randomUUID()}</dc:identifier>
    <dc:title>${esc(title)}</dc:title>
    <dc:language>zh-CN</dc:language>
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
            chapters.forEachIndexed { index, (chapterTitle, paras) ->
                val body = paras.joinToString("\n") { p ->
                    if (p.headingLevel > 0) "<h2>${esc(p.text.trim())}</h2>"
                    else "<p>${esc(p.text.trim())}</p>"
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
