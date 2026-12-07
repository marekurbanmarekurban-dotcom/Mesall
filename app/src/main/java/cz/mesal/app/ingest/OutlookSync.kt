package cz.mesal.app.ingest

import android.net.Uri
import android.util.Base64
import cz.mesal.app.data.Channel
import cz.mesal.app.data.Keys
import cz.mesal.app.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Outlook / Hotmail / Microsoft 365 přes Microsoft Graph (Mail.Read, jen čtení).
 * Přihlášení: OAuth 2.0 s PKCE v prohlížeči, návrat přes cz.mesal.app://auth.
 */
class OutlookSync(private val repo: Repository) {

    /** Vytvoří adresu přihlášení a uloží si ověřovací kód pro výměnu tokenu. */
    fun loginUrl(): Uri {
        val clientId = repo.outlookClientId.ifBlank { error("Nejdřív vložte Client ID z Azure (viz README).") }
        val verifier = randomString(64)
        val state = randomString(16)
        repo.secrets.put("outlook_verifier", verifier)
        repo.secrets.put("outlook_state", state)
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP,
        )
        return Uri.parse(AUTHORITY + "authorize").buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT)
            .appendQueryParameter("response_mode", "query")
            .appendQueryParameter("scope", SCOPES)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .appendQueryParameter("prompt", "select_account")
            .build()
    }

    /** Zpracuje návrat z prohlížeče (cz.mesal.app://auth?code=…). */
    suspend fun handleRedirect(uri: Uri) = withContext(Dispatchers.IO) {
        uri.getQueryParameter("error")?.let { error(uri.getQueryParameter("error_description") ?: it) }
        val code = uri.getQueryParameter("code") ?: error("Microsoft nevrátil kód přihlášení")
        if (uri.getQueryParameter("state") != repo.secrets.get("outlook_state")) error("Neplatný stav přihlášení, zkuste to znovu")
        val json = Http().postForm(
            AUTHORITY + "token",
            mapOf(
                "client_id" to repo.outlookClientId, "grant_type" to "authorization_code", "code" to code,
                "redirect_uri" to REDIRECT, "code_verifier" to (repo.secrets.get("outlook_verifier") ?: ""), "scope" to SCOPES,
            ),
        )
        repo.secrets.put("outlook_refresh", json.getString("refresh_token"))
    }

    private fun accessToken(): String {
        val refresh = repo.secrets.get("outlook_refresh") ?: error("Outlook není připojený")
        val json = Http().postForm(
            AUTHORITY + "token",
            mapOf("client_id" to repo.outlookClientId, "grant_type" to "refresh_token", "refresh_token" to refresh, "scope" to SCOPES),
        )
        json.optString("refresh_token").takeIf { it.isNotBlank() }?.let { repo.secrets.put("outlook_refresh", it) }
        return json.getString("access_token")
    }

    fun isConnected() = repo.secrets.get("outlook_refresh") != null

    data class SyncResult(val fetched: Int, val saved: Int, val account: String)

    suspend fun sync(days: Int = 90, max: Int = 500, onProgress: (Int, Int) -> Unit = { _, _ -> }): SyncResult =
        withContext(Dispatchers.IO) {
            val http = Http(mapOf("Authorization" to "Bearer ${accessToken()}", "Prefer" to "outlook.body-content-type=\"text\""))
            val profile = http.getJson("$GRAPH/me")
            val me = Keys.email(profile.optString("mail").ifBlank { profile.getString("userPrincipalName") })
            repo.outlookAccount = me

            val since = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                .format(Date(System.currentTimeMillis() - days * 86_400_000L))
            val filter = URLEncoder.encode("receivedDateTime ge $since", "UTF-8")
            val select = "id,subject,body,bodyPreview,from,toRecipients,ccRecipients,receivedDateTime,hasAttachments"
            var next: String? = "$GRAPH/me/messages?\$top=50&\$select=$select&\$filter=$filter&\$orderby=receivedDateTime%20desc"
            val messages = mutableListOf<JSONObject>()
            while (next != null && messages.size < max) {
                val page = http.getJson(next)
                page.optJSONArray("value")?.let { for (i in 0 until it.length()) messages += it.getJSONObject(i) }
                next = page.optString("@odata.nextLink").ifBlank { null }
            }

            var saved = 0
            val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            messages.take(max).forEachIndexed { index, m ->
                onProgress(index + 1, minOf(messages.size, max))
                val id = m.getString("id")
                val from = m.optJSONObject("from")?.optJSONObject("emailAddress")?.let { it.optString("name") to it.optString("address") }
                    ?: return@forEachIndexed
                val to = recipients(m, "toRecipients") + recipients(m, "ccRecipients")
                val body = m.optJSONObject("body")?.optString("content").orEmpty()
                val text = EmailStore.cleanBody(body).ifBlank { m.optString("bodyPreview") }
                val ts = runCatching { iso.parse(m.getString("receivedDateTime").take(19))!!.time }.getOrDefault(System.currentTimeMillis())
                val attachments = if (m.optBoolean("hasAttachments")) {
                    val arr = http.getJson("$GRAPH/me/messages/$id/attachments").optJSONArray("value")
                    (0 until (arr?.length() ?: 0)).map { arr!!.getJSONObject(it) }
                        .filter { it.optString("@odata.type") == "#microsoft.graph.fileAttachment" && !it.optBoolean("isInline") }
                        .map { a ->
                            MailAttachment(a.optString("name", "příloha"), a.optString("contentType").ifBlank { null }, a.optLong("size")) {
                                a.optString("contentBytes").takeIf { it.isNotBlank() }?.let { Base64.decode(it, Base64.DEFAULT) }
                            }
                        }
                } else emptyList()
                saved += EmailStore.save(repo, Channel.OUTLOOK, me, from, to, m.optString("subject"), text, ts, id.takeLast(40), attachments)
            }
            SyncResult(messages.size, saved, me)
        }

    private fun recipients(m: JSONObject, field: String): List<Pair<String, String>> {
        val arr = m.optJSONArray(field) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.getJSONObject(i).optJSONObject("emailAddress")?.let { it.optString("name") to it.optString("address") }
        }
    }

    private fun randomString(len: Int): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        val rnd = SecureRandom()
        return (1..len).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
    }

    companion object {
        const val REDIRECT = "cz.mesal.app://auth"
        const val SCOPES = "offline_access User.Read Mail.Read"
        private const val AUTHORITY = "https://login.microsoftonline.com/common/oauth2/v2.0/"
        private const val GRAPH = "https://graph.microsoft.com/v1.0"
    }
}
