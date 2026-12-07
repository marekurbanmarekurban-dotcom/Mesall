package cz.mesal.app.ingest

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Minimální HTTP klient pro REST API (Gmail, Microsoft Graph). */
class Http(private val headers: Map<String, String> = emptyMap()) {

    fun getJson(url: String): JSONObject = request("GET", url, null, null)

    fun postForm(url: String, form: Map<String, String>): JSONObject =
        request(
            "POST", url,
            form.entries.joinToString("&") { "${URLEncoder.encode(it.key, "UTF-8")}=${URLEncoder.encode(it.value, "UTF-8")}" },
            "application/x-www-form-urlencoded",
        )

    private fun request(method: String, url: String, body: String?, contentType: String?): JSONObject {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        conn.connectTimeout = 15000; conn.readTimeout = 60000
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", contentType)
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText().orEmpty()
        if (code !in 200..299) throw IllegalStateException("HTTP $code: ${text.take(300)}")
        return JSONObject(text.ifBlank { "{}" })
    }
}
