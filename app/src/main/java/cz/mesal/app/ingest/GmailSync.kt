package cz.mesal.app.ingest

import android.app.Activity
import android.app.PendingIntent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity as GoogleIdentity
import com.google.android.gms.common.api.Scope
import cz.mesal.app.data.Channel
import cz.mesal.app.data.Keys
import cz.mesal.app.data.Message
import cz.mesal.app.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Stahuje e-maily přes oficiální Gmail API (jen čtení).
 * Ukládá předmět a úryvek každého e-mailu k osobě podle e-mailové adresy.
 */
class GmailSync(private val repo: Repository) {

    sealed interface Auth {
        data class Token(val accessToken: String) : Auth
        /** Google potřebuje, aby uživatel souhlasil – spusťte tento intent a pak zavolejte znovu authorize(). */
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

    /** Stáhne e-maily za posledních [days] dní (doručené i odeslané, bez spamu a propagačních). */
    suspend fun sync(token: String, days: Int = 90, max: Int = 500, onProgress: (Int, Int) -> Unit = { _, _ -> }): SyncResult =
        withContext(Dispatchers.IO) {
            val me = Keys.email(getJson(token, "users/me/profile").getString("emailAddress"))
            repo.gmailAccount = me

            val ids = mutableListOf<String>()
            var pageToken: String? = null
            val q = URLEncoder.encode("newer_than:${days}d -category:promotions -category:social -in:spam -in:chats", "UTF-8")
            do {
                val page = getJson(token, "users/me/messages?maxResults=100&q=$q" + (pageToken?.let { "&pageToken=$it" } ?: ""))
                page.optJSONArray("messages")?.let { arr -> for (i in 0 until arr.length()) ids += arr.getJSONObject(i).getString("id") }
                pageToken = page.optString("nextPageToken").ifEmpty { null }
            } while (pageToken != null && ids.size < max)

            var saved = 0
            ids.take(max).forEachIndexed { index, id ->
                onProgress(index + 1, minOf(ids.size, max))
                val msg = getJson(token, "users/me/messages/$id?format=metadata&metadataHeaders=From&metadataHeaders=To&metadataHeaders=Subject")
                val headers = msg.getJSONObject("payload").optJSONArray("headers")
                val h = mutableMapOf<String, String>()
                if (headers != null) for (i in 0 until headers.length()) {
                    val o = headers.getJSONObject(i); h[o.getString("name").lowercase()] = o.getString("value")
                }
                val from = parseAddresses(h["from"].orEmpty()).firstOrNull() ?: return@forEachIndexed
                val outgoing = Keys.email(from.second) == me
                val counterparts = if (outgoing) parseAddresses(h["to"].orEmpty()) else listOf(from)
                val ts = msg.optString("internalDate").toLongOrNull() ?: System.currentTimeMillis()
                val snippet = android.text.Html.fromHtml(msg.optString("snippet"), android.text.Html.FROM_HTML_MODE_LEGACY).toString()
                for ((name, address) in counterparts) {
                    val key = Keys.email(address)
                    if (key == me) continue
                    val identity = repo.identityFor(Channel.GMAIL, key, if (name.isNotBlank()) "$name <$address>" else address, byName = false)
                    // Neznámý odesílatel s jménem → zkusíme ho spárovat s osobou stejného jména.
                    if (identity.personId == null && name.isNotBlank()) {
                        repo.dao.allPersons().singleOrNull { Keys.name(it.name) == Keys.name(name) }
                            ?.let { repo.assign(identity.id, it.id) }
                    }
                    val ok = repo.dao.insertMessage(
                        Message(
                            identityId = identity.id, channel = Channel.GMAIL, outgoing = outgoing,
                            text = snippet, subject = h["subject"], timestamp = ts, sourceKey = "gmail:$id:$key",
                        )
                    )
                    if (ok != -1L) saved++
                }
            }
            repo.gmailLastSync = System.currentTimeMillis()
            SyncResult(ids.size, saved, me)
        }

    private fun getJson(token: String, path: String): JSONObject {
        val conn = URL("https://gmail.googleapis.com/gmail/v1/$path").openConnection() as HttpURLConnection
        conn.setRequestProperty("Authorization", "Bearer $token")
        conn.connectTimeout = 15000; conn.readTimeout = 30000
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText().orEmpty()
        if (code !in 200..299) throw IllegalStateException("Gmail API $code: ${body.take(300)}")
        return JSONObject(body)
    }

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
