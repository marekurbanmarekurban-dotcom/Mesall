package cz.mesal.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class Channel(val label: String) {
    GMAIL("Gmail"),
    OUTLOOK("Outlook"),
    SEZNAM("Seznam"),
    WHATSAPP("WhatsApp"),
    MESSENGER("Messenger"),
    INSTAGRAM("Instagram"),
    PHONE("Telefon"),
}

/** Jedna skutečná osoba, pod kterou se sdružují všechny její účty a zprávy. */
@Entity(tableName = "person")
data class Person(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
)

/**
 * Jeden „účet“ osoby v jednom kanálu: e-mail, telefonní číslo nebo jméno,
 * pod kterým se osoba ukazuje ve WhatsAppu, Messengeru či Instagramu.
 * personId = null znamená, že identitu ještě nikdo nepřiřadil.
 */
@Entity(
    tableName = "identity",
    indices = [Index(value = ["channel", "key"], unique = true), Index("personId")],
)
data class Identity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val personId: Long?,
    val channel: Channel,
    /** Normalizovaná hodnota pro párování (malá písmena, bez diakritiky/mezer v čísle). */
    val key: String,
    /** Hodnota tak, jak ji zobrazujeme. */
    val display: String,
)

@Entity(
    tableName = "message",
    indices = [Index(value = ["sourceKey"], unique = true), Index("identityId"), Index("timestamp")],
)
data class Message(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val identityId: Long,
    val channel: Channel,
    val outgoing: Boolean,
    val text: String,
    val subject: String? = null,
    /** Název skupiny / konverzace, pokud zpráva nepřišla v soukromém chatu. */
    val conversation: String? = null,
    val timestamp: Long,
    /** Jedinečný klíč ze zdroje, aby se stejná zpráva neuložila dvakrát. */
    val sourceKey: String,
)

enum class AttachmentKind { IMAGE, VIDEO, AUDIO, FILE }

/**
 * Příloha zprávy (fotka, video, hlasovka, soubor). Vazba na zprávu přes její sourceKey.
 * uri = cesta k souboru v aplikaci ("/data/…") nebo content:// odkaz do exportu;
 * null = příloha byla příliš velká, existuje jen v původní schránce.
 */
@Entity(
    tableName = "attachment",
    indices = [Index("messageKey"), Index(value = ["messageKey", "name"], unique = true)],
)
data class Attachment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val messageKey: String,
    val kind: AttachmentKind,
    val name: String,
    val mime: String?,
    val size: Long,
    val uri: String?,
)

data class PersonSummary(
    val id: Long,
    val name: String,
    val lastTimestamp: Long?,
    val lastText: String?,
    val lastChannel: Channel?,
    val messageCount: Int,
)

data class UnassignedIdentity(
    val id: Long,
    val channel: Channel,
    val display: String,
    val messageCount: Int,
)
