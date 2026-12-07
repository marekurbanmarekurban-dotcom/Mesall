package cz.mesal.app.data

import android.content.Context
import androidx.room.withTransaction

/**
 * Centrální místo, kudy tečou všechny zprávy ze všech zdrojů.
 * Postará se o nalezení/vytvoření identity a o přiřazení k osobě.
 */
class Repository(context: Context) {
    private val db = MesalDatabase.get(context)
    val dao = db.dao()
    private val prefs = context.getSharedPreferences("mesal", Context.MODE_PRIVATE)
    val secrets = SecretStore(context)
    val appContext: Context = context.applicationContext

    var outlookClientId: String
        get() = prefs.getString("outlook_client_id", "") ?: ""
        set(v) = prefs.edit().putString("outlook_client_id", v.trim()).apply()

    var outlookAccount: String?
        get() = prefs.getString("outlook_account", null)
        set(v) = prefs.edit().putString("outlook_account", v).apply()

    var seznamEmail: String
        get() = prefs.getString("seznam_email", "") ?: ""
        set(v) = prefs.edit().putString("seznam_email", v.trim()).apply()

    var seznamConnected: Boolean
        get() = prefs.getBoolean("seznam_ok", false)
        set(v) = prefs.edit().putBoolean("seznam_ok", v).apply()

    var myName: String
        get() = prefs.getString("my_name", "") ?: ""
        set(v) = prefs.edit().putString("my_name", v.trim()).apply()

    var gmailAccount: String?
        get() = prefs.getString("gmail_account", null)
        set(v) = prefs.edit().putString("gmail_account", v).apply()

    var gmailLastSync: Long
        get() = prefs.getLong("gmail_last_sync", 0)
        set(v) = prefs.edit().putLong("gmail_last_sync", v).apply()

    fun isMe(senderName: String): Boolean =
        myName.isNotBlank() && Keys.name(senderName) == Keys.name(myName)

    /**
     * Najde identitu pro daný kanál a klíč, případně ji vytvoří.
     * Nová identita se automaticky přiřadí osobě, pokud:
     *  - stejný klíč (e-mail/telefon) už má jiná identita s osobou, nebo
     *  - jde o jméno a existuje právě jedna osoba se stejným jménem.
     */
    suspend fun identityFor(channel: Channel, key: String, display: String, byName: Boolean): Identity {
        dao.identity(channel, key)?.let { return it }
        val personId = dao.assignedIdentityByKey(key)?.personId
            ?: if (byName) matchPersonByName(display) else null
        dao.insertIdentity(Identity(personId = personId, channel = channel, key = key, display = display))
        return dao.identity(channel, key)!!
    }

    private suspend fun matchPersonByName(display: String): Long? {
        val k = Keys.name(display)
        val hits = dao.allPersons().filter { Keys.name(it.name) == k }
        return hits.singleOrNull()?.id
    }

    /** Přílohy k již uložené zprávě (podle sourceKey). */
    suspend fun addAttachments(messageKey: String, items: List<Attachment>) {
        for (a in items) dao.insertAttachment(a.copy(id = 0, messageKey = messageKey))
    }

    /** Uloží zprávu od / pro osobu identifikovanou jménem (WhatsApp, Messenger, Instagram). */
    suspend fun addNamedMessage(
        channel: Channel,
        contactName: String,
        outgoing: Boolean,
        text: String,
        timestamp: Long,
        conversation: String? = null,
        sourceKey: String,
    ): Boolean {
        val identity = identityFor(channel, Keys.name(contactName), contactName.trim(), byName = true)
        return dao.insertMessage(
            Message(
                identityId = identity.id, channel = channel, outgoing = outgoing, text = text,
                conversation = conversation, timestamp = timestamp, sourceKey = sourceKey,
            )
        ) != -1L
    }

    /** Ruční přiřazení identity k existující osobě. */
    suspend fun assign(identityId: Long, personId: Long) = dao.assign(identityId, personId)

    /** Vytvoří novou osobu a přiřadí jí identitu. */
    suspend fun assignToNewPerson(identityId: Long, name: String) {
        db.withTransaction {
            val pid = dao.insertPerson(Person(name = name.trim()))
            dao.assign(identityId, pid)
        }
    }

    /** Sloučí dvě osoby do jedné (všechny účty a zprávy přejdou na `into`). */
    suspend fun mergePersons(from: Long, into: Long) {
        if (from == into) return
        db.withTransaction {
            dao.moveIdentities(from, into)
            dao.deletePerson(from)
        }
    }

    suspend fun detach(identityId: Long) = dao.assign(identityId, null)
}
