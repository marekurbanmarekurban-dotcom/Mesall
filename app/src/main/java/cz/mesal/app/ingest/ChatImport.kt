package cz.mesal.app.ingest

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import cz.mesal.app.data.Attachment
import cz.mesal.app.data.Channel
import cz.mesal.app.data.Keys
import cz.mesal.app.data.MediaFiles
import cz.mesal.app.data.Repository
import java.io.File
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Calendar
import java.util.zip.ZipInputStream

/** Médium ze zálohy: uri = soubor v aplikaci nebo content:// odkaz do vybrané složky. */
data class ParsedMedia(val name: String, val uri: String, val size: Long = 0)

data class ParsedMessage(
    val sender: String,
    val text: String,
    val timestamp: Long,
    val media: List<ParsedMedia> = emptyList(),
)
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

    /**
     * Načte export chatu z WhatsAppu („Exportovat chat“). Varianta „S médii“ je .zip,
     * ze kterého se fotky, videa a hlasovky uloží do aplikace a připojí ke zprávám.
     */
    fun readWhatsApp(context: Context, uris: List<Uri>): ImportPreview {
        val chats = uris.map { uri ->
            val name = fileName(context, uri)
            val media = mutableMapOf<String, ParsedMedia>()
            val sub = "whatsapp/" + Keys.name(name).hashCode().toUInt().toString(16)
            val lines = context.contentResolver.openInputStream(uri)!!.use { input ->
                if (name.endsWith(".zip", ignoreCase = true)) {
                    val zip = ZipInputStream(input)
                    var result: List<String> = emptyList()
                    var entry = zip.nextEntry
                    while (entry != null) {
                        val entryName = entry.name.substringAfterLast('/')
                        if (entry.isDirectory) { /* nic */ }
                        else if (entryName.endsWith(".txt", ignoreCase = true) && result.isEmpty()) {
                            result = BufferedReader(InputStreamReader(zip, Charsets.UTF_8)).readLines()
                        } else {
                            val path = MediaFiles.save(context, sub, entryName, zip)
                            media[entryName] = ParsedMedia(entryName, path, File(path).length())
                        }
                        entry = zip.nextEntry
                    }
                    result
                } else BufferedReader(InputStreamReader(input, Charsets.UTF_8)).readLines()
            }
            ParsedChat(chatTitleFromFile(name), attachWhatsAppMedia(parseWhatsAppLines(lines), media))
        }
        return ImportPreview(Channel.WHATSAPP, chats)
    }

    // „IMG-20251205-WA0003.jpg (soubor přiložen)“, „<attached: 00000012-PHOTO-….jpg>“
    private val WA_MEDIA = Regex(
        """^\u200E?(?:<(?:attached|příloha|Příloha|přiloženo): )?([\w\-. ]+\.[A-Za-z0-9]{2,5})>?(?:\s*\((?:file attached|soubor přiložen|soubor je přiložen|přiložený soubor)\))?\s*(?:\n|$)"""
    )

    private fun attachWhatsAppMedia(messages: List<ParsedMessage>, media: Map<String, ParsedMedia>): List<ParsedMessage> {
        if (media.isEmpty()) return messages
        return messages.map { m ->
            val match = WA_MEDIA.find(m.text) ?: return@map m
            val file = media[match.groupValues[1].trim()] ?: return@map m
            m.copy(text = m.text.removeRange(match.range).trim(), media = listOf(file))
        }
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

    /**
     * Načte rozbalený export „Stáhnout vaše informace“ (formát JSON) z Facebooku nebo Instagramu.
     * Stačí vybrat kořenovou složku exportu; aplikace sama najde konverzace i jejich fotky a videa.
     */
    fun readMetaFolder(context: Context, tree: Uri, channel: Channel): ImportPreview {
        runCatching {
            context.contentResolver.takePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val root = DocumentFile.fromTreeUri(context, tree) ?: error("Složku nelze otevřít")
        val threadDirs = mutableListOf<DocumentFile>()
        findThreadDirs(root, 0, threadDirs)
        if (threadDirs.isEmpty()) error("Ve složce nejsou žádné konverzace (messages/inbox). Vyberte rozbalený export ve formátu JSON.")

        val chats = threadDirs.mapNotNull { dir ->
            val files = dir.listFiles()
            val media = mutableMapOf<String, ParsedMedia>()
            files.filter { it.isDirectory }.forEach { sub ->
                sub.listFiles().filter { it.isFile }.forEach { f ->
                    val n = f.name ?: return@forEach
                    media[n] = ParsedMedia(n, f.uri.toString(), f.length())
                }
            }
            val list = mutableListOf<ParsedMessage>()
            var title = dir.name ?: "chat"
            files.filter { it.isFile && (it.name ?: "").matches(Regex("message_\\d+\\.json")) }.forEach { f ->
                val json = context.contentResolver.openInputStream(f.uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                val r = parseMetaJson(json, media)
                title = r.first
                list += r.second
            }
            if (list.isEmpty()) null else ParsedChat(title, list.sortedBy { it.timestamp })
        }
        return ImportPreview(channel, chats)
    }

    private fun findThreadDirs(dir: DocumentFile, depth: Int, out: MutableList<DocumentFile>) {
        if (depth > 5) return
        for (child in dir.listFiles()) {
            if (!child.isDirectory) continue
            val n = child.name ?: continue
            if (n in setOf("inbox", "archived_threads", "e2ee_cutover", "message_requests", "filtered_threads")) {
                out += child.listFiles().filter { it.isDirectory }
            } else if (n !in setOf("photos", "videos", "audio", "files", "gifs", "stickers_used")) {
                findThreadDirs(child, depth + 1, out)
            }
        }
    }

    private fun parseMetaJson(json: String, media: Map<String, ParsedMedia>): Pair<String, List<ParsedMessage>> {
        val root = JSONObject(json)
        val title = fixMeta(root.optString("title", "chat"))
        val msgs = root.optJSONArray("messages") ?: return title to emptyList()
        val out = mutableListOf<ParsedMessage>()
        for (i in 0 until msgs.length()) {
            val o = msgs.getJSONObject(i)
            val sender = fixMeta(o.optString("sender_name", ""))
            if (sender.isEmpty()) continue
            val attached = mutableListOf<ParsedMedia>()
            for (key in listOf("photos", "videos", "audio_files", "files", "gifs")) {
                val arr = o.optJSONArray(key) ?: continue
                for (j in 0 until arr.length()) {
                    val u = arr.getJSONObject(j).optString("uri").substringAfterLast('/')
                    media[u]?.let { attached += it }
                }
            }
            val text = when {
                o.has("content") -> fixMeta(o.getString("content"))
                attached.isNotEmpty() -> ""
                o.has("photos") -> "[fotka]"
                o.has("videos") -> "[video]"
                o.has("audio_files") -> "[hlasová zpráva]"
                o.has("share") -> "[sdílený odkaz]"
                o.has("sticker") -> "[nálepka]"
                else -> continue
            }
            out += ParsedMessage(sender, text, o.optLong("timestamp_ms"), attached)
        }
        return title to out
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
                val key = "import:${preview.channel.name}:${Keys.name(contact)}:${m.timestamp}:${Keys.name(m.sender)}:${(m.text + m.media.joinToString { it.name }).hashCode()}"
                val ok = repo.addNamedMessage(
                    channel = preview.channel,
                    contactName = contact,
                    outgoing = mine,
                    text = m.text,
                    timestamp = m.timestamp,
                    conversation = if (isGroup) chat.title else null,
                    sourceKey = key,
                )
                if (ok) {
                    saved++
                    if (m.media.isNotEmpty()) repo.addAttachments(key, m.media.map { md ->
                        val mime = MediaFiles.mimeOf(md.name)
                        Attachment(messageKey = key, kind = MediaFiles.kindOf(mime, md.name), name = md.name, mime = mime, size = md.size, uri = md.uri)
                    })
                }
            }
        }
        if (me.isNotBlank()) repo.myName = me
        return CommitResult(saved, skipped)
    }
}
