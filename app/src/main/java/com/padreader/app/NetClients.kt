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
    private val onFileReceived: (fileName: String, bytes: ByteArray) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    @Volatile private var running = false

    fun start(): String? {
        stop()
        val socket = ServerSocket(0)
        serverSocket = socket
        running = true
        thread(isDaemon = true) {
            while (running) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { handle(client) } }
            }
        }
        val ip = localIpAddress() ?: return null
        return "http://$ip:${socket.localPort}"
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun localIpAddress(): String? {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
        for (iface in interfaces) {
            if (!iface.isUp || iface.isLoopback) continue
            for (addr in iface.inetAddresses) {
                if (!addr.isLoopbackAddress && addr.hostAddress?.contains('.') == true) {
                    return addr.hostAddress
                }
            }
        }
        return null
    }

    private fun handle(client: Socket) {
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
            if (requestLine.startsWith("GET")) {
                val html = """
                    <!doctype html><html lang="zh"><head><meta charset="utf-8">
                    <meta name="viewport" content="width=device-width,initial-scale=1">
                    <title>PadReaderPro WiFi 传书</title></head>
                    <body style="font-family:sans-serif;max-width:520px;margin:40px auto;padding:0 20px">
                    <h2>PadReaderPro WiFi 传书</h2>
                    <p>支持 PDF、EPUB、TXT、MOBI、AZW3、FB2、DOCX、CBZ 等格式。</p>
                    <form method="post" enctype="multipart/form-data">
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
            val boundary = contentType.substringAfter("boundary=", "")
            val body = ByteArray(contentLength)
            var read = 0
            while (read < contentLength) {
                val n = input.read(body, read, contentLength - read)
                if (n < 0) break
                read += n
            }
            val bodyText = String(body, 0, read, Charsets.ISO_8859_1)
            val fileName = Regex("filename=\"([^\"]+)\"").find(bodyText)?.groupValues?.get(1)
                ?: "book"
            val headerEnd = bodyText.indexOf("\r\n\r\n")
            val footerStart = if (boundary.isNotEmpty()) {
                bodyText.lastIndexOf("\r\n--$boundary")
            } else -1
            if (headerEnd < 0 || footerStart <= headerEnd) {
                respond(out, "400 Bad Request", "无法解析上传文件")
                return
            }
            val fileBytes = body.copyOfRange(headerEnd + 4, footerStart)
            onFileReceived(fileName, fileBytes)
            respond(
                out, "200 OK",
                "<!doctype html><html lang=\"zh\"><head><meta charset=\"utf-8\"></head>" +
                    "<body style=\"font-family:sans-serif;text-align:center;margin-top:60px\">" +
                    "<h2>上传成功</h2><p>《$fileName》已加入书架，可以关掉这个页面了。</p></body></html>"
            )
        }
    }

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
