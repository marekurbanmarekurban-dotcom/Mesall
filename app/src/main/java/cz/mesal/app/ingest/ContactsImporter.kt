package cz.mesal.app.ingest

import android.content.Context
import android.provider.ContactsContract
import cz.mesal.app.data.Channel
import cz.mesal.app.data.Identity
import cz.mesal.app.data.Keys
import cz.mesal.app.data.Person
import cz.mesal.app.data.Repository

/**
 * Načte kontakty z telefonu (včetně Google kontaktů synchronizovaných do telefonu)
 * a z každého udělá osobu s identitami: e-maily (→ Gmail) a telefonní čísla.
 * Jméno kontaktu se pak používá k automatickému párování zpráv z WhatsAppu apod.
 */
class ContactsImporter(private val context: Context, private val repo: Repository) {

    data class Result(val persons: Int, val identities: Int)

    suspend fun import(): Result {
        val cr = context.contentResolver
        val names = mutableMapOf<Long, String>()
        cr.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                names[c.getLong(0)] = name
            }
        }

        val emails = mutableMapOf<Long, MutableSet<String>>()
        cr.query(
            ContactsContract.CommonDataKinds.Email.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Email.CONTACT_ID, ContactsContract.CommonDataKinds.Email.ADDRESS),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val v = c.getString(1) ?: continue
                emails.getOrPut(c.getLong(0)) { mutableSetOf() }.add(v)
            }
        }

        val phones = mutableMapOf<Long, MutableSet<String>>()
        cr.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val v = c.getString(1) ?: continue
                phones.getOrPut(c.getLong(0)) { mutableSetOf() }.add(v)
            }
        }

        val dao = repo.dao
        var persons = 0
        var identities = 0
        for ((contactId, name) in names) {
            val ids = mutableListOf<Identity>()
            emails[contactId].orEmpty().forEach {
                ids += Identity(personId = null, channel = Channel.GMAIL, key = Keys.email(it), display = it)
            }
            phones[contactId].orEmpty().forEach {
                val k = Keys.phone(it)
                if (k.isNotEmpty()) ids += Identity(personId = null, channel = Channel.PHONE, key = k, display = it)
            }
            // Najdi osobu, která už některou z těchto identit má (opakovaný import), jinak vytvoř novou.
            val existing = ids.firstNotNullOfOrNull { dao.identity(it.channel, it.key)?.personId }
                ?: dao.allPersons().firstOrNull { Keys.name(it.name) == Keys.name(name) }?.id
            val personId = existing ?: dao.insertPerson(Person(name = name)).also { persons++ }
            for (i in ids) {
                val found = dao.identity(i.channel, i.key)
                if (found == null) {
                    dao.insertIdentity(i.copy(personId = personId)); identities++
                } else if (found.personId == null) {
                    dao.assign(found.id, personId)
                }
            }
            // Jména v chatech (WhatsApp/Messenger/Instagram), která zatím nikdo nepřiřadil, spáruj podle jména kontaktu.
            for (ch in listOf(Channel.WHATSAPP, Channel.MESSENGER, Channel.INSTAGRAM)) {
                val named = dao.identity(ch, Keys.name(name))
                if (named != null && named.personId == null) dao.assign(named.id, personId)
            }
        }
        return Result(persons, identities)
    }
}
