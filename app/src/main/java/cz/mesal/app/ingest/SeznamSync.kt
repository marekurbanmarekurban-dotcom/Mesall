package cz.mesal.app.ingest

import cz.mesal.app.data.Channel
import cz.mesal.app.data.Keys
import cz.mesal.app.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.Properties
import javax.mail.Address
import javax.mail.Folder
import javax.mail.Multipart
import javax.mail.Part
import javax.mail.Session
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeUtility
import javax.mail.search.ComparisonTerm
import javax.mail.search.ReceivedDateTerm

/**
 * Seznam e-mail (a jiné IMAP schránky) – jen čtení.
 * imap.seznam.cz:993 přes SSL. Při dvoufázovém ověření je potřeba heslo pro aplikace.
 */
class SeznamSync(private val repo: Repository) {

    data class SyncResult(val fetched: Int, val saved: Int, val account: String)

    suspend fun connectAndSync(email: String, password: String, onProgress: (Int, Int) -> Unit = { _, _ -> }): SyncResult {
        repo.seznamEmail = email
        repo.secrets.put("seznam_password", password)
        val r = sync(onProgress = onProgress)
        repo.seznamConnected = true
        return r
    }

    suspend fun sync(days: Int = 90, max: Int = 500, onProgress: (Int, Int) -> Unit = { _, _ -> }): SyncResult =
        withContext(Dispatchers.IO) {
            val email = repo.seznamEmail.ifBlank { error("Zadejte e-mail") }
            val password = repo.secrets.get("seznam_password") ?: error("Zadejte heslo")
            val props = Properties().apply {
                put("mail.store.protocol", "imaps")
                put("mail.imaps.host", HOST)
                put("mail.imaps.port", "993")
                put("mail.imaps.ssl.enable", "true")
                put("mail.imaps.connectiontimeout", "20000")
                put("mail.imaps.timeout", "60000")
            }
            val store = Session.getInstance(props).getStore("imaps")
            try {
                store.connect(HOST, email, password)
            } catch (e: javax.mail.AuthenticationFailedException) {
                error("Seznam odmítl přihlášení. Zkontrolujte heslo; s dvoufázovým ověřením je potřeba heslo pro aplikace.")
            }
            try {
                val me = Keys.email(email)
                val folders = mutableListOf(store.getFolder("INBOX"))
                store.defaultFolder.list("*").firstOrNull { f ->
                    val attrs = (f as? com.sun.mail.imap.IMAPFolder)?.attributes.orEmpty()
                    "\\Sent" in attrs || f.name.lowercase() in setOf("sent", "odeslaná", "odeslane", "odeslaná pošta")
                }?.let { folders += it }

                val since = Date(System.currentTimeMillis() - days * 86_400_000L)
                val todo = folders.flatMap { f ->
                    f.open(Folder.READ_ONLY)
                    f.search(ReceivedDateTerm(ComparisonTerm.GE, since)).toList()
                }.sortedByDescending { it.receivedDate ?: it.sentDate }.take(max)

                var saved = 0
                todo.forEachIndexed { index, msg ->
                    onProgress(index + 1, todo.size)
                    val from = msg.from?.firstOrNull()?.let { pair(it) } ?: return@forEachIndexed
                    val to = listOf(javax.mail.Message.RecipientType.TO, javax.mail.Message.RecipientType.CC)
                        .flatMap { type -> msg.getRecipients(type)?.toList() ?: emptyList<Address>() }
                        .mapNotNull { pair(it) }
                    val texts = mutableListOf<String>()
                    val attachments = mutableListOf<MailAttachment>()
                    walk(msg, texts, attachments)
                    val text = EmailStore.cleanBody(texts.firstOrNull().orEmpty())
                    val id = (msg.getHeader("Message-ID")?.firstOrNull() ?: "${msg.folder.name}:${msg.messageNumber}").hashCode().toString()
                    saved += EmailStore.save(
                        repo, Channel.SEZNAM, me, from, to, msg.subject, text,
                        (msg.receivedDate ?: msg.sentDate ?: Date()).time, id, attachments,
                    )
                }
                folders.forEach { if (it.isOpen) it.close(false) }
                SyncResult(todo.size, saved, me)
            } finally {
                store.close()
            }
        }

    private fun pair(a: Address): Pair<String, String>? =
        (a as? InternetAddress)?.let { (it.personal ?: "") to (it.address ?: return null) }

    private fun walk(p: Part, texts: MutableList<String>, attachments: MutableList<MailAttachment>) {
        val fileName = p.fileName?.let { runCatching { MimeUtility.decodeText(it) }.getOrDefault(it) }
        when {
            p.isMimeType("multipart/*") -> {
                val mp = p.content as Multipart
                for (i in 0 until mp.count) walk(mp.getBodyPart(i), texts, attachments)
            }
            fileName != null || Part.ATTACHMENT.equals(p.disposition, ignoreCase = true) -> {
                val size = p.size.toLong().coerceAtLeast(0)
                attachments += MailAttachment(fileName ?: "příloha", p.contentType.substringBefore(';').lowercase(), size) {
                    p.inputStream.use { it.readBytes() }
                }
            }
            p.isMimeType("text/plain") -> texts += (p.content as? String).orEmpty()
            p.isMimeType("text/html") && texts.isEmpty() ->
                texts += android.text.Html.fromHtml(p.content as? String ?: "", android.text.Html.FROM_HTML_MODE_LEGACY).toString()
        }
    }

    companion object { const val HOST = "imap.seznam.cz" }
}
