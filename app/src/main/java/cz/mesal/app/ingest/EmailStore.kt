package cz.mesal.app.ingest

import cz.mesal.app.data.Attachment
import cz.mesal.app.data.Channel
import cz.mesal.app.data.Keys
import cz.mesal.app.data.MediaFiles
import cz.mesal.app.data.Message
import cz.mesal.app.data.Repository

/** Příloha e-mailu před uložením: data = null znamená, že je moc velká a nestahuje se. */
class MailAttachment(val name: String, val mime: String?, val size: Long, val data: () -> ByteArray?)

/** Společné ukládání e-mailů z Gmailu, Outlooku a Seznamu. */
object EmailStore {

    /**
     * Uloží e-mail k osobě odesílatele (příchozí), nebo ke každému příjemci (odeslaný).
     * Vrací počet nově uložených zpráv.
     */
    suspend fun save(
        repo: Repository,
        channel: Channel,
        me: String,
        from: Pair<String, String>,
        to: List<Pair<String, String>>,
        subject: String?,
        text: String,
        timestamp: Long,
        id: String,
        attachments: List<MailAttachment>,
    ): Int {
        val outgoing = Keys.email(from.second) == Keys.email(me)
        val counterparts = if (outgoing) to else listOf(from)
        var saved = 0
        var stored: List<Attachment>? = null
        for ((name, address) in counterparts) {
            val key = Keys.email(address)
            if (key.isBlank() || key == Keys.email(me)) continue
            val identity = repo.identityFor(channel, key, if (name.isNotBlank()) "$name <$address>" else address, byName = false)
            if (identity.personId == null) {
                // Stejná adresa u jiného e-mailového kanálu, nebo stejné jméno jako kontakt.
                val byName = if (name.isNotBlank()) repo.dao.allPersons().singleOrNull { Keys.name(it.name) == Keys.name(name) }?.id else null
                byName?.let { repo.assign(identity.id, it) }
            }
            val sourceKey = "${channel.name.lowercase()}:$id:$key"
            val ok = repo.dao.insertMessage(
                Message(
                    identityId = identity.id, channel = channel, outgoing = outgoing,
                    text = text, subject = subject, timestamp = timestamp, sourceKey = sourceKey,
                )
            )
            if (ok == -1L) continue
            saved++
            if (attachments.isNotEmpty()) {
                if (stored == null) stored = attachments.map { a ->
                    val bytes = if (a.size <= MediaFiles.MAX_DOWNLOAD) runCatching { a.data() }.getOrNull() else null
                    val path = bytes?.let { MediaFiles.save(repo.appContext, "${channel.name.lowercase()}/${id.hashCode()}", a.name, it) }
                    Attachment(
                        messageKey = sourceKey, kind = MediaFiles.kindOf(a.mime, a.name), name = a.name,
                        mime = a.mime, size = a.size, uri = path,
                    )
                }
                repo.addAttachments(sourceKey, stored)
            }
        }
        return saved
    }

    /** Ořízne citovanou historii („> …“, „Dne … napsal:“, „On … wrote:“) a dlouhé texty. */
    fun cleanBody(text: String, max: Int = 2000): String {
        val out = StringBuilder()
        for (line in text.replace("\r", "").lines()) {
            val t = line.trim()
            if (t.startsWith(">")) break
            if (Regex("^(Dne .+napsal|On .+wrote:|-----Original Message|---------- Forwarded|Od: .+)", RegexOption.IGNORE_CASE).containsMatchIn(t)) break
            out.appendLine(line)
            if (out.length > max) break
        }
        return out.toString().trim().replace(Regex("\n{3,}"), "\n\n").take(max)
    }
}
