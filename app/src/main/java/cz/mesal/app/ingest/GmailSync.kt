package cz.mesal.app.ingest

import android.app.Activity
import android.app.PendingIntent
import android.util.Base64
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity as GoogleIdentity
import com.google.android.gms.common.api.Scope
import cz.mesal.app.data.Channel
import cz.mesal.app.data.Keys
import cz.mesal.app.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder

/** Stahuje e-maily (text i přílohy) přes oficiální Gmail API, jen čtení. */
class GmailSync(private val repo: Repository) {

    sealed interface Auth {
        data class Token(val accessToken: String) : Auth
        /** Google potřebuje souhlas uživatele – spusťte intent a výsledek předejte do fromResult(). */
        data class NeedsConsent(val intent: PendingIntent) : Auth
    }

    suspend fun authorize(activity: Activity): Auth {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(SCOPE_READONLY), Scope("email")))
            .build()
        val result: AuthorizationResult = GoogleIdentity.getAuthorizationClient(activity).authorize(request).await()
        return fromResult(result)
    }

    fun fromResult(result: AuthorizationResult): Auth {
        result.pendingIntent?.takeIf { result.hasResolution() }?.let { return Auth.NeedsConsent(it) }
        return Auth.Token(result.accessToken ?: error("Google nevrátil přístupový token"))
    }

    data class SyncResult(val fetched: Int, val saved: Int, val account: String)

    suspend fun sync(token: String, days: Int = 90, max: Int = 500, onProgress: (Int, Int) -> Unit = { _, _ -> }): SyncResult =
        withContext(Dispatchers.IO) {
            val http = Http(mapOf("Authorization" to "Bearer $token"))
            val base = "https://gmail.googleapis.com/gmail/v1/users/me"
            val me = Keys.email(http.getJson("$base/profile").getString("emailAddress"))
            repo.gmailAccount = me

            val ids = mutableListOf<String>()
            var pageToken: String? = null
            val q = URLEncoder.encode("newer_than:${days}d -category:promotions -category:social -in:spam -in:chats", "UTF-8")
            do {
                val page = http.getJson("$base/messages?maxResults=100&q=$q" + (pageToken?.let { "&pageToken=$it" } ?: ""))
                page.optJSONArray("messages")?.let { arr -> for (i in 0 until arr.length()) ids += arr.getJSONObject(i).getString("id") }
                pageToken = page.optString("nextPageToken").ifEmpty { null }
            } while (pageToken != null && ids.size < max)

            var saved = 0
            val total = minOf(ids.size, max)
            ids.take(max).forEachIndexed { index, id ->
                onProgress(index + 1, total)
                val msg = http.getJson("$base/messages/$id?format=full")
                val payload = msg.getJSONObject("payload")
                val h = mutableMapOf<String, String>()
                payload.optJSONArray("headers")?.let { hs ->
                    for (i in 0 until hs.length()) { val o = hs.getJSONObject(i); h[o.getString("name").lowercase()] = o.getString("value") }
                }
                val from = parseAddresses(h["from"].orEmpty()).firstOrNull() ?: return@forEachIndexed
                val parts = mutableListOf<JSONObject>().also { collectParts(payload, it) }
                val plain = parts.firstOrNull { it.optString("mimeType") == "text/plain" && it.optJSONObject("body")?.has("data") == true }
                    ?.let { decode(it.getJSONObject("body").getString("data")) }
                val snippet = android.text.Html.fromHtml(msg.optString("snippet"), android.text.Html.FROM_HTML_MODE_LEGACY).toString()
                val text = plain?.let { EmailStore.cleanBody(it) }?.ifBlank { null } ?: snippet
                val attachments = parts.filter { it.optString("filename").isNotBlank() && it.optJSONObject("body")?.has("attachmentId") == true }
                    .map { p ->
                        val body = p.getJSONObject("body")
                        MailAttachment(p.getString("filename"), p.optString("mimeType").ifBlank { null }, body.optLong("size")) {
                            decodeBytes(http.getJson("$base/messages/$id/attachments/${body.getString("attachmentId")}").getString("data"))
                        }
                    }
                saved += EmailStore.save(
                    repo, Channel.GMAIL, me, from, parseAddresses(h["to"].orEmpty()) + parseAddresses(h["cc"].orEmpty()),
                    h["subject"], text, msg.optString("internalDate").toLongOrNull() ?: System.currentTimeMillis(), id, attachments,
                )
            }
            repo.gmailLastSync = System.currentTimeMillis()
            SyncResult(ids.size, saved, me)
        }

    private fun collectParts(part: JSONObject, out: MutableList<JSONObject>) {
        out += part
        part.optJSONArray("parts")?.let { for (i in 0 until it.length()) collectParts(it.getJSONObject(i), out) }
    }

    private fun decodeBytes(data: String): ByteArray = Base64.decode(data, Base64.URL_SAFE)
    private fun decode(data: String): String = String(decodeBytes(data), Charsets.UTF_8)

    companion object {
        const val SCOPE_READONLY = "https://www.googleapis.com/auth/gmail.readonly"

        /** "Petr Novák <petr@x.cz>, jana@y.cz" → [(Petr Novák, petr@x.cz), ("", jana@y.cz)] */
        fun parseAddresses(header: String): List<Pair<String, String>> =
            Regex("""(?:"?([^"<,]*)"?\s*)?<([^>]+)>|([^\s,<>"]+@[^\s,<>"]+)""").findAll(header).map { m ->
                if (m.groupValues[2].isNotEmpty()) m.groupValues[1].trim() to m.groupValues[2].trim()
                else "" to m.groupValues[3].trim()
            }.toList()
    }
}
