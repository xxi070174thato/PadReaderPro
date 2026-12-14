package com.padreader.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

/** Dictionary lookup + translation for selected words (free public APIs). */
object DictionaryClient {
    fun lookup(text: String): String {
        val word = text.trim().split(Regex("\\s+")).firstOrNull()
            ?.trim { !it.isLetter() && it != '-' && it != '\'' }
            .orEmpty()
        if (word.isEmpty()) return "没有可查的单词。"
        val sb = StringBuilder()
        runCatching {
            val url = URL(
                "https://api.dictionaryapi.dev/api/v2/entries/en/" +
                    URLEncoder.encode(word, "UTF-8")
            )
            val json = httpGet(url)
            val arr = JSONArray(json)
            val first = arr.getJSONObject(0)
            val phonetic = first.optString("phonetic")
            if (phonetic.isNotBlank()) sb.append(phonetic).append("\n")
            val meanings = first.optJSONArray("meanings")
            if (meanings != null) {
                for (i in 0 until minOf(meanings.length(), 3)) {
                    val meaning = meanings.getJSONObject(i)
                    val part = meaning.optString("partOfSpeech")
                    val defs = meaning.optJSONArray("definitions")
                    if (defs != null && defs.length() > 0) {
                        sb.append(part).append(". ")
                            .append(defs.getJSONObject(0).optString("definition"))
                            .append("\n")
                    }
                }
            }
        }
        runCatching {
            val url = URL(
                "https://api.mymemory.translated.net/get?q=" +
                    URLEncoder.encode(text.take(200), "UTF-8") + "&langpair=en|zh-CN"
            )
            val json = JSONObject(httpGet(url))
            val translated = json.optJSONObject("responseData")?.optString("translatedText")
            if (!translated.isNullOrBlank()) {
                if (sb.isNotEmpty()) sb.append("\n")
                sb.append("中文：").append(translated)
            }
        }
        return sb.toString().trim().ifBlank { "没有查到释义，检查网络后重试。" }
    }

    internal fun httpGet(url: URL): String {
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 12000
        conn.setRequestProperty("User-Agent", "PadReaderPro")
        return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}

/**
 * WiFi book transfer: a tiny HTTP server on the local network.
 * The upload page accepts one file; bytes go to [onFileReceived].
 */
class WifiTransferServer(
    private val cacheDir: java.io.File,
    private val onFileReceived: (fileName: String, file: java.io.File) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    @Volatile private var running = false
    // One-time access token: only devices that open the exact URL shown
    // on the tablet can view the page or upload.
    private val token: String = java.security.SecureRandom().let { random ->
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        bytes.joinToString("") { "%02x".format(it) }
    }
    private val clientPermits = java.util.concurrent.Semaphore(4)

    fun start(): String? {
        stop()
        val socket = ServerSocket(0)
        serverSocket = socket
        running = true
        thread(isDaemon = true) {
            while (running) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                if (!clientPermits.tryAcquire()) {
                    runCatching { client.close() }
                    continue
                }
                thread(isDaemon = true) {
                    try {
                        runCatching { handle(client) }
                    } finally {
                        clientPermits.release()
                    }
                }
            }
        }
        thread(isDaemon = true) {
            Thread.sleep(5 * 60 * 1000L)
            if (running) stop()
        }
        val ip = localIpAddress() ?: return null
        return "http://$ip:${socket.localPort}/?token=$token"
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun localIpAddress(): String? {
        val interfaces = NetworkInterface.getNetworkInterfaces()?.toList() ?: return null
        // Prefer Wi-Fi interfaces; cellular/VPN addresses are unreachable
        // from the user's computer on the same LAN.
        val sorted = interfaces.sortedByDescending {
            it.name.startsWith("wlan") || it.name.startsWith("wifi")
        }
        for (iface in sorted) {
            if (!iface.isUp || iface.isLoopback) continue
            if (iface.name.startsWith("tun") || iface.name.startsWith("rmnet")) continue
            for (addr in iface.inetAddresses) {
                if (!addr.isLoopbackAddress && addr.hostAddress?.contains('.') == true) {
                    return addr.hostAddress
                }
            }
        }
        return null
    }

    private fun handle(client: Socket) {
        client.soTimeout = 30_000
        client.use { socket ->
            val input = socket.getInputStream()
            // Read headers byte-by-byte so no body bytes get buffered away.
            val headerBytes = java.io.ByteArrayOutputStream()
            var matched = 0
            val terminator = byteArrayOf(13, 10, 13, 10)
            while (matched < 4) {
                val b = input.read()
                if (b < 0) return
                headerBytes.write(b)
                matched = if (b.toByte() == terminator[matched]) matched + 1 else 0
                if (headerBytes.size() > 65536) return
            }
            val headers = String(headerBytes.toByteArray(), Charsets.ISO_8859_1)
            val requestLine = headers.lineSequence().firstOrNull() ?: return
            var contentLength = 0
            var contentType = ""
            for (line in headers.lineSequence().drop(1)) {
                val lower = line.lowercase()
                if (lower.startsWith("content-length:")) {
                    contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                }
                if (lower.startsWith("content-type:")) {
                    contentType = line.substringAfter(':').trim()
                }
            }
            val out = socket.getOutputStream()
            val queryToken = requestLine.substringAfter("token=", "")
                .substringBefore(' ').substringBefore('&')
            if (!java.security.MessageDigest.isEqual(
                    queryToken.toByteArray(), token.toByteArray()
                )
            ) {
                respond(out, "403 Forbidden", "需要平板上显示的完整链接")
                return
            }
            if (requestLine.startsWith("GET")) {
                val html = """
                    <!doctype html><html lang="zh"><head><meta charset="utf-8">
                    <meta name="viewport" content="width=device-width,initial-scale=1">
                    <title>PadReaderPro WiFi 传书</title></head>
                    <body style="font-family:sans-serif;max-width:520px;margin:40px auto;padding:0 20px">
                    <h2>PadReaderPro WiFi 传书</h2>
                    <p>支持 PDF、EPUB、TXT、MOBI、AZW3、FB2、DOCX、CBZ 等格式。</p>
                    <form method="post" action="/?token=$token" enctype="multipart/form-data">
                    <input type="file" name="book" required>
                    <button type="submit" style="margin-left:12px;padding:8px 20px">上传到书架</button>
                    </form></body></html>
                """.trimIndent()
                respond(out, "200 OK", html)
                return
            }
            if (!requestLine.startsWith("POST") || contentLength <= 0) {
                respond(out, "400 Bad Request", "bad request")
                return
            }
            if (contentLength > 200 * 1024 * 1024) {
                respond(out, "413 Payload Too Large", "文件超过 200MB 上限")
                return
            }
            val boundary = contentType.substringAfter("boundary=", "").trim().trim('"')
            // Stream the body to a temp file instead of holding the whole
            // upload in memory.
            val tempFile = java.io.File.createTempFile("wifi_upload", ".tmp", cacheDir)
            var readTotal = 0L
            tempFile.outputStream().use { fileOut ->
                val buffer = ByteArray(64 * 1024)
                var remaining = contentLength
                while (remaining > 0) {
                    val n = input.read(buffer, 0, minOf(buffer.size, remaining))
                    if (n < 0) break
                    fileOut.write(buffer, 0, n)
                    remaining -= n
                    readTotal += n
                }
            }
            if (readTotal < contentLength) {
                tempFile.delete()
                respond(out, "400 Bad Request", "上传中断")
                return
            }
            // Parse multipart header/footer from the temp file edges.
            val headBytes = ByteArray(minOf(8192L, tempFile.length()).toInt())
            tempFile.inputStream().use { it.read(headBytes) }
            val headText = String(headBytes, Charsets.ISO_8859_1)
            val rawName = Regex("filename=\"([^\"]+)\"").find(headText)?.groupValues?.get(1)
                ?: "book"
            // Browsers send UTF-8 filenames; head was decoded as ISO-8859-1
            // to preserve byte offsets, so re-decode the name as UTF-8.
            val fileName = java.io.File(
                String(rawName.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
            ).name.ifBlank { "book" }
            val headerEnd = headText.indexOf("\r\n\r\n")
            val footerMarker = "\r\n--$boundary"
            val tailSize = minOf(8192L, tempFile.length()).toInt()
            val tailBytes = ByteArray(tailSize)
            java.io.RandomAccessFile(tempFile, "r").use { raf ->
                raf.seek(tempFile.length() - tailSize)
                raf.readFully(tailBytes)
            }
            val tailText = String(tailBytes, Charsets.ISO_8859_1)
            val footerInTail = tailText.lastIndexOf(footerMarker)
            if (headerEnd < 0 || footerInTail < 0) {
                tempFile.delete()
                respond(out, "400 Bad Request", "无法解析上传文件")
                return
            }
            val dataStart = headerEnd + 4L
            val dataEnd = tempFile.length() - tailSize + footerInTail
            val extracted = java.io.File.createTempFile("wifi_book", ".bin", cacheDir)
            java.io.RandomAccessFile(tempFile, "r").use { raf ->
                raf.seek(dataStart)
                extracted.outputStream().use { fileOut ->
                    val buffer = ByteArray(64 * 1024)
                    var remaining = dataEnd - dataStart
                    while (remaining > 0) {
                        val n = raf.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (n < 0) break
                        fileOut.write(buffer, 0, n)
                        remaining -= n
                    }
                }
            }
            tempFile.delete()
            onFileReceived(fileName, extracted)
            // One authorised upload per session: close the server after it.
            thread(isDaemon = true) {
                Thread.sleep(500)
                stop()
            }
            respond(
                out, "200 OK",
                "<!doctype html><html lang=\"zh\"><head><meta charset=\"utf-8\"></head>" +
                    "<body style=\"font-family:sans-serif;text-align:center;margin-top:60px\">" +
                    "<h2>上传成功</h2><p>《" + escapeHtml(fileName) + "》已加入书架，可以关掉这个页面了。</p></body></html>"
            )
        }
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;")

    private fun respond(out: java.io.OutputStream, status: String, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        out.write(
            ("HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n")
                .toByteArray(Charsets.US_ASCII)
        )
        out.write(bytes)
        out.flush()
    }
}
