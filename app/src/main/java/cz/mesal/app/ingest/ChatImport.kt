package cz.mesal.app.ingest

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import cz.mesal.app.data.Channel
import cz.mesal.app.data.Keys
import cz.mesal.app.data.Repository
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Calendar
import java.util.zip.ZipInputStream

data class ParsedMessage(val sender: String, val text: String, val timestamp: Long)
data class ParsedChat(val title: String, val messages: List<ParsedMessage>) {
    val senders: Set<String> get() = messages.mapTo(linkedSetOf()) { it.sender }
}

/** Výsledek načtení souborů – před uložením se uživatel ještě zeptá, které jméno je „já“. */
data class ImportPreview(val channel: Channel, val chats: List<ParsedChat>) {
    /** Jméno, které je ve všech konverzacích, je skoro jistě sám uživatel. */
    fun guessMe(savedName: String): String? {
        val all = chats.flatMap { it.senders }
        if (savedName.isNotBlank() && all.any { Keys.name(it) == Keys.name(savedName) }) {
            return all.first { Keys.name(it) == Keys.name(savedName) }
        }
        return all.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            ?.takeIf { chats.size > 1 }
    }
    val allSenders: List<String> get() = chats.flatMap { it.senders }.distinct().sorted()
    val messageCount: Int get() = chats.sumOf { it.messages.size }
}

object ChatImport {

    fun fileName(context: Context, uri: Uri): String =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment ?: "chat"

    // ------------------------------------------------------------------ WhatsApp (.txt / .zip)

    /** Načte export chatu z WhatsAppu („Exportovat chat“ → bez médií nebo s médii jako .zip). */
    fun readWhatsApp(context: Context, uris: List<Uri>): ImportPreview {
        val chats = uris.map { uri ->
            val name = fileName(context, uri)
            val lines = context.contentResolver.openInputStream(uri)!!.use { input ->
                if (name.endsWith(".zip", ignoreCase = true)) {
                    val zip = ZipInputStream(input)
                    var entry = zip.nextEntry
                    var result: List<String> = emptyList()
                    while (entry != null) {
                        if (entry.name.endsWith(".txt", ignoreCase = true)) {
                            result = BufferedReader(InputStreamReader(zip, Charsets.UTF_8)).readLines(); break
                        }
                        entry = zip.nextEntry
                    }
                    result
                } else BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readLines()
            }
            ParsedChat(chatTitleFromFile(name), parseWhatsAppLines(lines))
        }
        return ImportPreview(Channel.WHATSAPP, chats)
    }

    private fun chatTitleFromFile(name: String): String =
        name.substringBeforeLast('.')
            .replace(Regex("^(WhatsApp Chat with |WhatsApp Chat - |Chat WhatsApp s |Chat služby WhatsApp s |Chat WhatsApp – )", RegexOption.IGNORE_CASE), "")
            .trim()

    // [06.12.26 22:43:12] Jméno: text      (iPhone)
    // 06.12.26 22:43 - Jméno: text         (Android, CZ)
    // 12/6/26, 10:43 PM - Name: text       (Android, US)
    private val LINE = Regex(
        """^‎?\[?(\d{1,2})[./-](\d{1,2})[./-](\d{2,4}),?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?\s*([AaPp]\.?\s?[Mm]\.?)?\]?\s*(?:[-–]\s*)?([^:]{1,80}?):\s(.*)$"""
    )

    /** Řádek začínající datem, ale bez odesílatele = systémová hláška WhatsAppu (šifrování, přidání do skupiny…). */
    private val SYSTEM_LINE = Regex("""^\u200E?\[?\d{1,2}[./-]\d{1,2}[./-]\d{2,4},?\s+\d{1,2}:\d{2}""")

    fun parseWhatsAppLines(lines: List<String>): List<ParsedMessage> {
        val matches = lines.map { LINE.find(it.replace(' ', ' ')) }
        // Pořadí den/měsíc: když je někde první číslo > 12, je to den (evropský formát), když druhé, je to americký formát.
        val firsts = matches.mapNotNull { it?.groupValues?.get(1)?.toInt() }
        val seconds = matches.mapNotNull { it?.groupValues?.get(2)?.toInt() }
        val monthFirst = firsts.none { it > 12 } && seconds.any { it > 12 }

        val out = mutableListOf<ParsedMessage>()
        var current: ParsedMessage? = null
        lines.forEachIndexed { i, line ->
            val m = matches[i]
            if (m == null && SYSTEM_LINE.containsMatchIn(line)) {
                current?.let { out += it }
                current = null
                return@forEachIndexed
            }
            if (m == null) {
                // pokračování víceřádkové zprávy
                current = current?.let { it.copy(text = it.text + "\n" + line) }
                return@forEachIndexed
            }
            current?.let { out += it }
            val g = m.groupValues
            val a = g[1].toInt(); val b = g[2].toInt()
            val day = if (monthFirst) b else a
            val month = if (monthFirst) a else b
            var year = g[3].toInt(); if (year < 100) year += 2000
            var hour = g[4].toInt()
            val ampm = g[7].lowercase()
            if (ampm.startsWith("p") && hour < 12) hour += 12
            if (ampm.startsWith("a") && hour == 12) hour = 0
            val cal = Calendar.getInstance().apply {
                clear(); set(year, month - 1, day, hour, g[5].toInt(), g[6].ifEmpty { "0" }.toInt())
            }
            current = ParsedMessage(g[8].trim().trimStart('‎'), g[9].trimStart('‎'), cal.timeInMillis)
        }
        current?.let { out += it }
        return out
    }

    // ------------------------------------------------------------------ Messenger / Instagram (JSON z „Stáhnout vaše údaje“)

    fun readMetaJson(context: Context, uris: List<Uri>, channel: Channel): ImportPreview {
        val byThread = linkedMapOf<String, MutableList<ParsedMessage>>()
        val titles = mutableMapOf<String, String>()
        for (uri in uris) {
            val json = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
            val root = JSONObject(json)
            val title = fixMeta(root.optString("title", fileName(context, uri)))
            val msgs = root.optJSONArray("messages") ?: continue
            val list = byThread.getOrPut(root.optString("thread_path", title)) { mutableListOf() }
            for (i in 0 until msgs.length()) {
                val o = msgs.getJSONObject(i)
                val sender = fixMeta(o.optString("sender_name", ""))
                val text = when {
                    o.has("content") -> fixMeta(o.getString("content"))
                    o.has("photos") -> "[fotka]"
                    o.has("videos") -> "[video]"
                    o.has("audio_files") -> "[hlasová zpráva]"
                    o.has("share") -> "[sdílený odkaz]"
                    o.has("sticker") -> "[nálepka]"
                    else -> continue
                }
                if (sender.isNotEmpty()) list += ParsedMessage(sender, text, o.optLong("timestamp_ms"))
            }
            titles[root.optString("thread_path", title)] = title
        }
        return ImportPreview(channel, byThread.map { (k, v) -> ParsedChat(titles[k] ?: k, v.sortedBy { it.timestamp }) })
    }

    /** Meta ukládá UTF-8 jako Latin-1 escapované znaky („Ä\u008d“ místo „č“) – tady to opravíme. */
    private fun fixMeta(s: String): String =
        if (s.any { it.code > 0xFF }) s else try { String(s.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8) } catch (_: Exception) { s }

    // ------------------------------------------------------------------ uložení

    data class CommitResult(val saved: Int, val skippedGroupOwn: Int)

    /**
     * Uloží načtené konverzace. Zprávy od ostatních se přiřadí odesílateli,
     * vaše vlastní zprávy v soukromém chatu tomu druhému. Vaše zprávy ve skupinách přeskočíme.
     */
    suspend fun commit(repo: Repository, preview: ImportPreview, me: String): CommitResult {
        val meKey = Keys.name(me)
        var saved = 0
        var skipped = 0
        for (chat in preview.chats) {
            val others = chat.senders.filter { Keys.name(it) != meKey }
            val isGroup = others.size > 1
            val partner = others.singleOrNull() ?: chat.title.takeIf { !isGroup && it.isNotBlank() }
            for (m in chat.messages) {
                val mine = Keys.name(m.sender) == meKey
                val contact = when {
                    !mine -> m.sender
                    !isGroup && partner != null -> partner
                    else -> { skipped++; continue }
                }
                val ok = repo.addNamedMessage(
                    channel = preview.channel,
                    contactName = contact,
                    outgoing = mine,
                    text = m.text,
                    timestamp = m.timestamp,
                    conversation = if (isGroup) chat.title else null,
                    sourceKey = "import:${preview.channel.name}:${Keys.name(contact)}:${m.timestamp}:${Keys.name(m.sender)}:${m.text.hashCode()}",
                )
                if (ok) saved++
            }
        }
        if (me.isNotBlank()) repo.myName = me
        return CommitResult(saved, skipped)
    }
}
