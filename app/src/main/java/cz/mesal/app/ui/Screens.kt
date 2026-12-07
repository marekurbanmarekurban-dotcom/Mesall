package cz.mesal.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem

import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import cz.mesal.app.data.Channel
import cz.mesal.app.data.Identity
import cz.mesal.app.data.Keys

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MesalRoot(vm: MainViewModel = viewModel()) {
    val screen by vm.screen.collectAsState()
    val status by vm.status.collectAsState()
    val busy by vm.busy.collectAsState()
    val pending by vm.pendingImport.collectAsState()
    val unassigned by vm.unassigned.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(status) {
        status?.let { snackbar.showSnackbar(it); vm.clearStatus() }
    }
    BackHandler(enabled = screen != Screen.People) { vm.back() }

    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF3B5BDB))) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (screen !is Screen.PersonDetail) NavigationBar {
                    NavigationBarItem(screen == Screen.People, { vm.go(Screen.People) }, { Icon(Icons.Filled.Person, null) }, label = { Text("Lidé") })
                    NavigationBarItem(
                        screen == Screen.Unassigned, { vm.go(Screen.Unassigned) },
                        {
                            BadgedBox(badge = { if (unassigned.isNotEmpty()) Badge { Text("${unassigned.size}") } }) { Icon(Icons.Filled.Info, null) }
                        },
                        label = { Text("Nepřiřazené") },
                    )
                    NavigationBarItem(screen == Screen.Sources, { vm.go(Screen.Sources) }, { Icon(Icons.Filled.Settings, null) }, label = { Text("Zdroje") })
                }
            },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                busy?.let {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
                }
                when (val s = screen) {
                    Screen.People -> PeopleScreen(vm)
                    is Screen.PersonDetail -> PersonScreen(vm, s.personId)
                    Screen.Unassigned -> UnassignedScreen(vm)
                    Screen.Sources -> SourcesScreen(vm)
                }
            }
        }
        pending?.let { ImportConfirmDialog(it, vm) }
    }
}

// ------------------------------------------------------------------ Lidé

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleScreen(vm: MainViewModel) {
    val people by vm.people.collectAsState()
    var query by remember { mutableStateOf("") }
    var showAll by remember { mutableStateOf(false) }
    val shown = people
        .filter { showAll || it.messageCount > 0 }
        .filter { query.isBlank() || Keys.name(it.name).contains(Keys.name(query)) }

    Column {
        TopAppBar(windowInsets = WindowInsets(0, 0, 0, 0), title = { Text("MESAL") })
        OutlinedTextField(
            query, { query = it }, placeholder = { Text("Hledat osobu") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Zobrazit i kontakty bez zpráv", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(showAll, { showAll = it })
        }
        if (shown.isEmpty()) {
            Text(
                if (people.isEmpty()) "Zatím tu nikdo není. Otevřete Zdroje, načtěte kontakty, připojte Gmail a zapněte zachytávání notifikací."
                else "Nic nenalezeno.",
                Modifier.padding(24.dp),
            )
        }
        LazyColumn {
            items(shown, key = { it.id }) { p ->
                Row(
                    Modifier.fillMaxWidth().clickable { vm.go(Screen.PersonDetail(p.id)) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(p.name)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (p.lastText != null) Row(verticalAlignment = Alignment.CenterVertically) {
                            p.lastChannel?.let { ChannelChip(it); Spacer(Modifier.width(6.dp)) }
                            Text(p.lastText.ifBlank { "Příloha" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
                        }
                    }
                    p.lastTimestamp?.let { Text(formatTime(it), style = MaterialTheme.typography.bodySmall, color = Color.Gray) }
                }
                HorizontalDivider()
            }
        }
    }
}

// ------------------------------------------------------------------ Detail osoby

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PersonScreen(vm: MainViewModel, personId: Long) {
    val person by produceState<cz.mesal.app.data.Person?>(null, personId) { value = vm.person(personId) }
    val messages by remember(personId) { vm.messagesOf(personId) }.collectAsState(emptyList())
    val identities by remember(personId) { vm.identitiesOf(personId) }.collectAsState(emptyList())
    val attachments by remember(personId) { vm.attachmentsOf(personId) }.collectAsState(emptyList())
    val attachmentsByKey = attachments.groupBy { it.messageKey }
    var filter by remember { mutableStateOf<Channel?>(null) }
    var showAccounts by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var merging by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val shown = messages.filter { filter == null || it.channel == filter }
    val idsById = identities.associateBy { it.id }

    LaunchedEffect(shown.size) { if (shown.isNotEmpty()) listState.scrollToItem(shown.size - 1) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            windowInsets = WindowInsets(0, 0, 0, 0),
            title = { Text(person?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton({ vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zpět") } },
            actions = {
                IconButton({ renaming = true }) { Icon(Icons.Filled.Edit, "Přejmenovat") }
                TextButton({ showAccounts = true }) { Text("Účty (${identities.size})") }
            },
        )
        val channels = messages.map { it.channel }.distinct()
        if (channels.size > 1) FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(filter == null, { filter = null }, { Text("Vše") })
            channels.forEach { c -> FilterChip(filter == c, { filter = if (filter == c) null else c }, { Text(c.label) }) }
        }
        if (shown.isEmpty()) Text("S touto osobou zatím nemáte žádné zprávy.", Modifier.padding(24.dp))
        LazyColumn(state = listState, modifier = Modifier.weight(1f), contentPadding = PaddingValues(12.dp)) {
            items(shown, key = { it.id }) { m ->
                Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = if (m.outgoing) Alignment.CenterEnd else Alignment.CenterStart) {
                    Column(
                        Modifier.widthIn(max = 300.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (m.outgoing) Color(0xFFDDE4FF) else Color(0xFFF1F3F5))
                            .padding(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ChannelChip(m.channel)
                            m.conversation?.let { Text("  $it", style = MaterialTheme.typography.labelSmall, color = Color.Gray) }
                        }
                        m.subject?.takeIf { it.isNotBlank() }?.let { Text(it, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp)) }
                        attachmentsByKey[m.sourceKey]?.let { AttachmentList(it) }
                        if (m.text.isNotBlank()) Text(m.text, Modifier.padding(top = 4.dp))
                        Text(
                            formatDateTime(m.timestamp) + (idsById[m.identityId]?.let { if (it.channel in setOf(Channel.GMAIL, Channel.OUTLOOK, Channel.SEZNAM)) " · ${it.display}" else "" } ?: ""),
                            style = MaterialTheme.typography.labelSmall, color = Color.Gray, modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
    }

    if (renaming) {
        var name by remember { mutableStateOf(person?.name ?: "") }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Přejmenovat osobu") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton({ vm.rename(personId, name); renaming = false }) { Text("Uložit") } },
            dismissButton = { TextButton({ renaming = false }) { Text("Zrušit") } },
        )
    }
    if (showAccounts) AccountsDialog(identities, onDetach = { vm.detach(it.id) }, onMerge = { showAccounts = false; merging = true }) { showAccounts = false }
    if (merging) PersonPickerDialog(
        title = "Sloučit s osobou",
        initialQuery = "",
        loadPersons = { vm.allPersons().filter { it.id != personId } },
        onPick = { other -> merging = false; vm.merge(from = other.id, into = personId) },
        onCreate = null,
        onDismiss = { merging = false },
    )
}

@Composable
private fun AccountsDialog(identities: List<Identity>, onDetach: (Identity) -> Unit, onMerge: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Účty této osoby") },
        text = {
            LazyColumn {
                items(identities, key = { it.id }) { i ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        ChannelChip(i.channel)
                        Text(i.display, Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TextButton({ onDetach(i) }) { Text("Odebrat") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onMerge) { Text("Sloučit s jinou osobou…") } },
        dismissButton = { TextButton(onDismiss) { Text("Zavřít") } },
    )
}

// ------------------------------------------------------------------ Nepřiřazené

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnassignedScreen(vm: MainViewModel) {
    val list by vm.unassigned.collectAsState()
    var picking by remember { mutableStateOf<cz.mesal.app.data.UnassignedIdentity?>(null) }
    Column {
        TopAppBar(windowInsets = WindowInsets(0, 0, 0, 0), title = { Text("Nepřiřazené účty") })
        Text(
            "Zprávy od těchto jmen a adres zatím nepatří žádné osobě. Klepněte a vyberte, komu patří.",
            Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyMedium,
        )
        if (list.isEmpty()) Text("Všechno je přiřazené.", Modifier.padding(24.dp))
        LazyColumn {
            items(list, key = { it.id }) { u ->
                Row(
                    Modifier.fillMaxWidth().clickable { picking = u }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChannelChip(u.channel)
                    Text(u.display, Modifier.weight(1f).padding(horizontal = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${u.messageCount} zpráv", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                }
                HorizontalDivider()
            }
        }
    }
    picking?.let { u ->
        PersonPickerDialog(
            title = "Komu patří ${u.display}?",
            initialQuery = u.display.substringBefore('<').substringBefore('@').trim(),
            loadPersons = { vm.allPersons() },
            onPick = { vm.assign(u.id, it.id); picking = null },
            onCreate = { vm.assignToNew(u.id, it); picking = null },
            onDismiss = { picking = null },
        )
    }
}

// ------------------------------------------------------------------ Potvrzení importu

@Composable
fun ImportConfirmDialog(p: cz.mesal.app.ingest.ImportPreview, vm: MainViewModel) {
    var me by remember(p) { mutableStateOf(p.guessMe(vm.repo.myName) ?: vm.repo.myName) }
    AlertDialog(
        onDismissRequest = { vm.cancelImport() },
        title = { Text("Které jméno jste vy?") },
        text = {
            Column {
                Text("${p.channel.label}: ${p.messageCount} zpráv v ${p.chats.size} konverzacích. Vaše zprávy se uloží jako odeslané.")
                LazyColumn(Modifier.padding(top = 8.dp)) {
                    items(p.allSenders) { s ->
                        Row(
                            Modifier.fillMaxWidth().clickable { me = s }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.RadioButton(Keys.name(me) == Keys.name(s), { me = s })
                            Text(s)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ vm.confirmImport(me) }) { Text("Uložit") } },
        dismissButton = { TextButton({ vm.cancelImport() }) { Text("Zrušit") } },
    )
}
