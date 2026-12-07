package cz.mesal.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cz.mesal.app.MesalApp
import cz.mesal.app.data.Channel
import cz.mesal.app.data.Person
import cz.mesal.app.ingest.ChatImport
import cz.mesal.app.ingest.ContactsImporter
import cz.mesal.app.ingest.GmailSync
import cz.mesal.app.ingest.ImportPreview
import cz.mesal.app.ingest.OutlookSync
import cz.mesal.app.ingest.SeznamSync
import cz.mesal.app.OAuthRedirect
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object People : Screen
    data class PersonDetail(val personId: Long) : Screen
    data object Unassigned : Screen
    data object Sources : Screen
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val repo = (app as MesalApp).repo
    private val dao = repo.dao

    private val _screen = MutableStateFlow<Screen>(Screen.People)
    val screen = _screen.asStateFlow()

    /** Krátké hlášení pro uživatele (snackbar). */
    private val _status = MutableStateFlow<String?>(null)
    val status = _status.asStateFlow()

    private val _busy = MutableStateFlow<String?>(null)
    val busy = _busy.asStateFlow()

    /** Načtený import čekající na potvrzení „které jméno jste vy“. */
    private val _pendingImport = MutableStateFlow<ImportPreview?>(null)
    val pendingImport = _pendingImport.asStateFlow()

    val people = dao.personSummaries().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val unassigned = dao.unassigned().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun messagesOf(personId: Long) = dao.messagesOf(personId)
    fun attachmentsOf(personId: Long) = dao.attachmentsOf(personId)

    val outlook = OutlookSync(repo)
    private val seznam = SeznamSync(repo)

    init {
        // Návrat z přihlášení Microsoft → vyměnit kód za token a stáhnout poštu.
        viewModelScope.launch {
            OAuthRedirect.pending.filterNotNull().collect { uri ->
                OAuthRedirect.pending.value = null
                work("Přihlašuji Outlook…") {
                    outlook.handleRedirect(uri)
                    syncOutlookNow()
                }
            }
        }
    }
    fun identitiesOf(personId: Long) = dao.identitiesOf(personId)
    suspend fun person(id: Long) = dao.person(id)
    suspend fun allPersons(): List<Person> = dao.allPersons()

    fun go(s: Screen) { _screen.value = s }
    fun back(): Boolean {
        if (_screen.value == Screen.People) return false
        _screen.value = Screen.People
        return true
    }
    fun clearStatus() { _status.value = null }
    fun say(msg: String) { _status.value = msg }

    private fun work(label: String, block: suspend () -> String) {
        viewModelScope.launch {
            _busy.value = label
            _status.value = try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: Exception) {
                "Chyba: ${e.message}"
            } finally {
                _busy.value = null
            }
        }
    }

    // ---- zdroje
    fun importContacts() = work("Načítám kontakty…") {
        val r = ContactsImporter(getApplication(), repo).import()
        "Kontakty načteny: ${r.persons} nových osob, ${r.identities} e-mailů a čísel."
    }

    fun syncGmail(token: String) = work("Stahuji Gmail…") {
        val r = GmailSync(repo).sync(token) { i, n -> _busy.value = "Stahuji Gmail… $i / $n" }
        "Gmail (${r.account}): zpracováno ${r.fetched} e-mailů, ${r.saved} nových zpráv."
    }

    fun loadWhatsApp(uris: List<Uri>) = work("Čtu export WhatsAppu…") {
        val p = ChatImport.readWhatsApp(getApplication(), uris)
        _pendingImport.value = p
        "Načteno ${p.messageCount} zpráv z ${p.chats.size} chatů. Vyberte, které jméno jste vy."
    }

    private suspend fun syncOutlookNow(): String {
        val r = outlook.sync { i, n -> _busy.value = "Stahuji Outlook… $i / $n" }
        return "Outlook (${r.account}): zpracováno ${r.fetched} e-mailů, ${r.saved} nových zpráv."
    }

    fun syncOutlook() = work("Stahuji Outlook…") { syncOutlookNow() }

    fun connectSeznam(email: String, password: String) = work("Připojuji Seznam…") {
        val r = seznam.connectAndSync(email, password) { i, n -> _busy.value = "Stahuji Seznam… $i / $n" }
        "Seznam (${r.account}): zpracováno ${r.fetched} e-mailů, ${r.saved} nových zpráv."
    }

    fun syncSeznam() = work("Stahuji Seznam…") {
        val r = seznam.sync { i, n -> _busy.value = "Stahuji Seznam… $i / $n" }
        "Seznam (${r.account}): zpracováno ${r.fetched} e-mailů, ${r.saved} nových zpráv."
    }

    fun loadMeta(tree: Uri, channel: Channel) = work("Čtu export ${channel.label}…") {
        val p = ChatImport.readMetaFolder(getApplication(), tree, channel)
        _pendingImport.value = p
        "Načteno ${p.messageCount} zpráv z ${p.chats.size} konverzací. Vyberte, které jméno jste vy."
    }

    fun confirmImport(me: String) {
        val p = _pendingImport.value ?: return
        _pendingImport.value = null
        work("Ukládám zprávy…") {
            val r = ChatImport.commit(repo, p, me)
            "Uloženo ${r.saved} nových zpráv" + if (r.skippedGroupOwn > 0) " (vaše zprávy ve skupinách přeskočeny: ${r.skippedGroupOwn})." else "."
        }
    }

    fun cancelImport() { _pendingImport.value = null }

    fun setMyName(name: String) { repo.myName = name }

    // ---- přiřazování
    fun assign(identityId: Long, personId: Long) = viewModelScope.launch { repo.assign(identityId, personId) }
    fun assignToNew(identityId: Long, name: String) = viewModelScope.launch { repo.assignToNewPerson(identityId, name) }
    fun detach(identityId: Long) = viewModelScope.launch { repo.detach(identityId) }
    fun rename(personId: Long, name: String) = viewModelScope.launch { dao.renamePerson(personId, name.trim()) }
    fun merge(from: Long, into: Long) = viewModelScope.launch {
        repo.mergePersons(from, into)
        _screen.value = Screen.PersonDetail(into)
    }
}
