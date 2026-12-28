package ai.sourcereader.app.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

class HttpFailure(val status: Int, message: String) : IOException(message)

class HttpResponse(val url: URL, val contentType: String, val stream: InputStream)

/** One small client for everything, so the transport rules live in one place. */
object Http {
    private const val AGENT = "SourceAIReader/1.0 (Android; open-source reading app)"
    private const val MAX_REDIRECTS = 6

    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true; explicitNulls = false }

    /** Plain HTTP is allowed only for machines on the reader's own network. */
    fun requireAllowed(url: URL) {
        val host = url.host.orEmpty()
        require(host.isNotBlank() && url.userInfo == null) { "That web address is not valid." }
        when (url.protocol.lowercase()) {
            "https" -> Unit
            "http" -> require(isPrivateHost(host)) { "Use an https:// address. Plain http:// works only for devices on your own network." }
            else -> throw IllegalArgumentException("Only web addresses are supported.")
        }
    }

    fun isPrivateHost(host: String): Boolean {
        val name = host.trim('[', ']').lowercase()
        if (name == "localhost" || name.endsWith(".local") || name.endsWith(".lan") || name == "::1") return true
        val parts = name.split('.').map { it.toIntOrNull() ?: return false }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return false
        return parts[0] == 127 || parts[0] == 10 || parts[0] == 192 && parts[1] == 168 || parts[0] == 172 && parts[1] in 16..31 ||
            parts[0] == 169 && parts[1] == 254 || parts[0] == 100 && parts[1] in 64..127
    }

    fun parse(value: String): URL {
        val trimmed = value.trim()
        val url = runCatching { URL(if (trimmed.contains("://")) trimmed else "https://$trimmed") }.getOrElse { throw IllegalArgumentException("That web address is not valid.") }
        requireAllowed(url)
        return url
    }

    fun open(
        address: String,
        body: String? = null,
        token: String = "",
        accept: String = "*/*",
        headers: Map<String, String> = emptyMap(),
        readTimeoutMs: Int = 60_000,
    ): HttpResponse {
        var url = parse(address)
        val origin = url
        repeat(MAX_REDIRECTS) {
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 12_000
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", AGENT)
            connection.setRequestProperty("Accept", accept)
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            // Never forward credentials to a host the reader did not enter.
            if (token.isNotBlank() && url.host == origin.host) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val status = connection.responseCode
            if (status in setOf(301, 302, 303, 307, 308) && body == null) {
                val target = connection.getHeaderField("Location") ?: throw HttpFailure(status, "The page redirected nowhere.")
                connection.disconnect()
                url = URL(url, target)
                requireAllowed(url)
                return@repeat
            }
            if (status !in 200..299) {
                val detail = connection.errorStream?.use { String(readBounded(it, 64 * 1024)) }.orEmpty()
                connection.disconnect()
                throw HttpFailure(status, message(status, detail, url.host))
            }
            return HttpResponse(url, connection.contentType.orEmpty(), connection.inputStream)
        }
        throw IOException("Too many redirects.")
    }

    fun bytes(address: String, body: String? = null, token: String = "", limit: Int = 60 * 1024 * 1024): ByteArray =
        open(address, body, token).stream.use { readBounded(it, limit) }

    fun json(address: String, body: String? = null, token: String = "", headers: Map<String, String> = emptyMap(), readTimeoutMs: Int = 60_000): JsonElement =
        open(address, body, token, "application/json", headers, readTimeoutMs).stream.use { json.parseToJsonElement(String(readBounded(it, 16 * 1024 * 1024))) }

    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    fun readBounded(stream: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(1 shl 15)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) return out.toByteArray()
            if (out.size() + read > limit) throw IOException("This is larger than the ${limit / (1024 * 1024)} MB limit.")
            out.write(buffer, 0, read)
        }
    }

    private fun message(status: Int, detail: String, host: String): String {
        val stated = runCatching {
            val element = json.parseToJsonElement(detail) as JsonObject
            listOf("error", "message", "detail").firstNotNullOfOrNull { (element[it] as? JsonPrimitive)?.contentOrNull }
        }.getOrNull()
        return when {
            status == 429 -> "$host is busy. Try again in a minute."
            stated != null -> stated.take(200)
            status == 401 || status == 403 -> "$host refused access ($status)."
            status == 404 -> "$host has nothing at that address (404)."
            else -> "$host replied with error $status."
        }
    }
}
