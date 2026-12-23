package com.michael.chargecurve.sync

import android.util.Base64
import com.michael.chargecurve.data.WebDavConfig
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URLEncoder
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * 轻量 WebDAV 客户端：Android 的 HttpURLConnection 会拒绝 MKCOL/OPTIONS 之外的
 * WebDAV 自定义方法，这里直接基于 TLS Socket 发送 HTTP/1.1 请求。
 */
class WebDavClient(private val config: WebDavConfig) {

    private val baseUri: URI = URI(config.url.trim().trimEnd('/'))
    private val host: String
    private val port: Int
    private val basePath: String

    init {
        require(baseUri.scheme == "https" && !baseUri.host.isNullOrBlank()) {
            "服务器 URL 需以 https:// 开头且包含有效主机名"
        }
        require(config.username.isNotBlank()) { "请填写用户名" }
        require(config.password.isNotBlank()) { "请填写密码" }
        host = baseUri.host!!
        port = if (baseUri.port > 0) baseUri.port else 443
        basePath = (baseUri.rawPath ?: "").trimEnd('/')
    }

    /** 测试连通性与认证，失败时抛出带原因信息的 IOException */
    fun testConnection() {
        val path = if (basePath.isEmpty()) "/" else "$basePath/"
        val response = request("OPTIONS", path, extraHeaders = mapOf("Depth" to "0"))
        when {
            response.code == 401 || response.code == 403 ->
                throw IOException("认证失败 HTTP ${response.code}，请检查用户名和应用密码")
            response.code !in 200..299 && response.code != 405 ->
                throw IOException("连接失败 HTTP ${response.code}${response.detail()}")
        }
    }

    fun upload(storagePath: String, fileName: String, data: ByteArray) {
        ensureDirectories(storagePath)
        val response = request(
            method = "PUT",
            path = remotePath(joinPath(storagePath, fileName)),
            body = data,
            extraHeaders = mapOf("Content-Type" to "application/gzip")
        )
        if (response.code !in 200..299) {
            throw IOException("上传失败 HTTP ${response.code}${response.detail()}")
        }
    }

    /** 返回 null 表示云端文件不存在 */
    fun download(storagePath: String, fileName: String): ByteArray? {
        val response = request("GET", remotePath(joinPath(storagePath, fileName)))
        if (response.code == 404) return null
        if (response.code !in 200..299) {
            throw IOException("下载失败 HTTP ${response.code}${response.detail()}")
        }
        return response.body
    }

    private fun ensureDirectories(storagePath: String) {
        val segments = storagePath.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        if (segments.isEmpty()) return
        var path = ""
        for (segment in segments) {
            path = if (path.isEmpty()) segment else "$path/$segment"
            val response = request("MKCOL", remotePath(path))
            if (response.code !in listOf(200, 201, 204, 405)) {
                throw IOException("创建目录失败 HTTP ${response.code}${response.detail()}")
            }
        }
    }

    private fun remotePath(remotePath: String): String {
        val encoded = remotePath.split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return if (encoded.isEmpty()) {
            if (basePath.isEmpty()) "/" else basePath
        } else {
            "$basePath/$encoded"
        }
    }

    private fun joinPath(storagePath: String, fileName: String): String {
        val dir = storagePath.trim().trim('/')
        return if (dir.isEmpty()) fileName else "$dir/$fileName"
    }

    private data class Response(val code: Int, val body: ByteArray) {
        fun detail(): String {
            if (body.isEmpty()) return ""
            val text = body.toString(Charsets.UTF_8).trim()
            return if (text.isEmpty()) "" else "：${text.take(120)}"
        }
    }

    private fun request(
        method: String,
        path: String,
        body: ByteArray? = null,
        extraHeaders: Map<String, String> = emptyMap()
    ): Response {
        val socket = openSocket()
        try {
            val hostHeader = if (port == 443) host else "$host:$port"
            val basic = Base64.encodeToString(
                "${config.username}:${config.password}".toByteArray(Charsets.UTF_8),
                Base64.NO_WRAP
            )
            val header = buildString {
                append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
                append("Host: ").append(hostHeader).append("\r\n")
                append("User-Agent: BatteryHelper\r\n")
                append("Authorization: Basic ").append(basic).append("\r\n")
                append("Connection: close\r\n")
                append("Content-Length: ").append(body?.size ?: 0).append("\r\n")
                for ((key, value) in extraHeaders) {
                    append(key).append(": ").append(value).append("\r\n")
                }
                append("\r\n")
            }
            val out = BufferedOutputStream(socket.getOutputStream())
            out.write(header.toByteArray(Charsets.US_ASCII))
            if (body != null) out.write(body)
            out.flush()

            val input = BufferedInputStream(socket.getInputStream())
            val statusLine = readLine(input) ?: throw IOException("服务器未返回响应")
            val parts = statusLine.split(' ', limit = 3)
            val code = parts.getOrNull(1)?.toIntOrNull() ?: throw IOException("响应格式异常：$statusLine")
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    headers[line.substring(0, idx).trim().lowercase()] =
                        line.substring(idx + 1).trim()
                }
            }
            val responseBody = readBody(input, headers, method)
            return Response(code, responseBody)
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun openSocket(): SSLSocket {
        val plain = Socket()
        plain.connect(InetSocketAddress(host, port), 15_000)
        plain.soTimeout = 60_000
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        // 传入 host 以启用 SNI 与证书主机名校验
        val socket = factory.createSocket(plain, host, port, true) as SSLSocket
        val params = socket.sslParameters
        params.endpointIdentificationAlgorithm = "HTTPS"
        socket.sslParameters = params
        socket.startHandshake()
        return socket
    }

    private fun readLine(input: BufferedInputStream): String? {
        val buffer = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (buffer.isEmpty()) null else buffer.toString()
            if (b == '\n'.code) break
            if (b != '\r'.code) buffer.append(b.toChar())
        }
        return buffer.toString()
    }

    private fun readBody(
        input: BufferedInputStream,
        headers: Map<String, String>,
        method: String
    ): ByteArray {
        if (method == "HEAD") return ByteArray(0)
        val transferEncoding = headers["transfer-encoding"]?.lowercase().orEmpty()
        if (transferEncoding.contains("chunked")) {
            val out = java.io.ByteArrayOutputStream()
            while (true) {
                val sizeLine = readLine(input) ?: break
                val size = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: break
                if (size == 0) {
                    // 读取 trailer 直到空行
                    while (true) {
                        val trailer = readLine(input) ?: break
                        if (trailer.isEmpty()) break
                    }
                    break
                }
                val chunk = ByteArray(size)
                var offset = 0
                while (offset < size) {
                    val read = input.read(chunk, offset, size - offset)
                    if (read <= 0) break
                    offset += read
                }
                out.write(chunk, 0, offset)
                readLine(input)
            }
            return out.toByteArray()
        }
        val contentLength = headers["content-length"]?.toLongOrNull()
        if (contentLength != null && contentLength >= 0) {
            val result = ByteArray(contentLength.toInt())
            var offset = 0
            while (offset < result.size) {
                val read = input.read(result, offset, result.size - offset)
                if (read <= 0) break
                offset += read
            }
            return if (offset == result.size) result else result.copyOf(offset)
        }
        return input.readBytes()
    }
}
