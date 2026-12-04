package bg.tradepulse24.engine

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class HttpResponse(val code: Int, val body: String)

/** Мрежата е зад интерфейс, за да се тества без истински заявки. */
interface Http {
    fun get(url: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 30_000): HttpResponse
    fun post(url: String, body: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 60_000): HttpResponse
}

class UrlHttp(private val userAgent: String = "Mozilla/5.0 (compatible; TradePulse24Mobile/1.0)") : Http {
    override fun get(url: String, headers: Map<String, String>, timeoutMs: Int): HttpResponse = call("GET", url, null, headers, timeoutMs)
    override fun post(url: String, body: String, headers: Map<String, String>, timeoutMs: Int): HttpResponse = call("POST", url, body, headers, timeoutMs)

    private fun call(method: String, url: String, body: String?, headers: Map<String, String>, timeoutMs: Int): HttpResponse {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = minOf(timeoutMs, 20_000)
            connection.readTimeout = timeoutMs
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", userAgent)
            connection.setRequestProperty("Accept-Encoding", "identity")
            for ((name, value) in headers) connection.setRequestProperty(name, value)
            if (body != null) {
                connection.doOutput = true
                if (!headers.keys.any { it.equals("Content-Type", true) }) connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            return HttpResponse(code, text)
        } catch (error: IOException) {
            throw IOException("Мрежова грешка: " + (error.message ?: error.javaClass.simpleName), error)
        } finally {
            connection.disconnect()
        }
    }
}

/** Кратък текст от отговора за съобщенията — без HTML и без ключове. */
fun shortDetail(body: String, max: Int = 200): String =
    body.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim().take(max)
