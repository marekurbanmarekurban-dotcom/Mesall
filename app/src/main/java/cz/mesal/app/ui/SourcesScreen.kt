package cz.mesal.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.android.gms.auth.api.identity.Identity as GoogleIdentity
import cz.mesal.app.data.Channel
import cz.mesal.app.ingest.GmailSync
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcesScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val activity = context as Activity
    val scope = rememberCoroutineScope()

    var notifEnabled by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        notifEnabled = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        onPauseOrDispose { }
    }

    // --- kontakty
    val contactsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.importContacts() else vm.say("Bez oprávnění ke kontaktům je nelze načíst.")
    }

    // --- Gmail
    val gmail = remember { GmailSync(vm.repo) }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode != Activity.RESULT_OK) { vm.say("Přístup ke Gmailu nebyl povolen."); return@rememberLauncherForActivityResult }
        try {
            val result = GoogleIdentity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(res.data)
            when (val a = gmail.fromResult(result)) {
                is GmailSync.Auth.Token -> vm.syncGmail(a.accessToken)
                is GmailSync.Auth.NeedsConsent -> vm.say("Google stále vyžaduje souhlas, zkuste to znovu.")
            }
        } catch (e: Exception) { vm.say("Chyba Google přihlášení: ${e.message}") }
    }
    fun connectGmail() = scope.launch {
        try {
            when (val a = gmail.authorize(activity)) {
                is GmailSync.Auth.Token -> vm.syncGmail(a.accessToken)
                is GmailSync.Auth.NeedsConsent -> consent.launch(IntentSenderRequest.Builder(a.intent.intentSender).build())
            }
        } catch (e: Exception) {
            vm.say("Chyba Google přihlášení: ${e.message}. Je v Google Cloud nastavený OAuth klient pro Android? (viz README)")
        }
    }

    // --- importy
    val whatsappFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.loadWhatsApp(uris)
    }
    var metaChannel by remember { mutableStateOf(Channel.MESSENGER) }
    val metaFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) vm.loadMeta(tree, metaChannel)
    }
    var outlookClientId by remember { mutableStateOf(vm.repo.outlookClientId) }
    var seznamEmail by remember { mutableStateOf(vm.repo.seznamEmail) }
    var seznamPassword by remember { mutableStateOf("") }

    var myName by remember { mutableStateOf(vm.repo.myName) }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        TopAppBar(windowInsets = WindowInsets(0, 0, 0, 0), title = { Text("Zdroje zpráv") })

        Section("Vaše jméno", "Jak se jmenujete v chatech. Podle toho poznáme, které zprávy jste odeslali vy.") {
            OutlinedTextField(
                myName, { myName = it; vm.setMyName(it) }, singleLine = true,
                label = { Text("Např. Marek Urban") }, modifier = Modifier.fillMaxWidth(),
            )
        }

        Section("1. Kontakty z telefonu", "Vytvoří osoby z vašich kontaktů (i Google kontaktů) včetně e-mailů a čísel. Zprávy se k nim pak přiřazují automaticky.") {
            Button({ contactsPermission.launch(Manifest.permission.READ_CONTACTS) }) { Text("Načíst kontakty") }
        }

        Section(
            "2. Gmail",
            "Stáhne e-maily za posledních 90 dní přes oficiální Gmail API (jen čtení). " +
                (vm.repo.gmailAccount?.let { "Připojeno: $it." } ?: "Zatím nepřipojeno."),
        ) {
            Button({ connectGmail() }) { Text(if (vm.repo.gmailAccount == null) "Připojit Gmail" else "Synchronizovat znovu") }
        }

        Section(
            "3. Outlook / Hotmail",
            "Přihlášení účtem Microsoft, e-maily za 90 dní, jen čtení. Poprvé vložte Client ID z Azure (návod v README). " +
                (vm.repo.outlookAccount?.let { "Připojeno: $it." } ?: "Zatím nepřipojeno."),
        ) {
            if (vm.repo.outlookAccount == null) OutlinedTextField(
                outlookClientId, { outlookClientId = it; vm.repo.outlookClientId = it }, singleLine = true,
                label = { Text("Client ID z Azure") }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
            Button({
                if (vm.outlook.isConnected()) vm.syncOutlook()
                else try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, vm.outlook.loginUrl()))
                } catch (e: Exception) { vm.say(e.message ?: "Chyba") }
            }) { Text(if (vm.outlook.isConnected()) "Synchronizovat znovu" else "Připojit Outlook") }
        }

        Section(
            "4. Seznam e-mail",
            "Máte-li dvoufázové ověření, použijte heslo pro aplikace z nastavení Seznamu. Heslo zůstává šifrované v telefonu.",
        ) {
            if (!vm.repo.seznamConnected) {
                OutlinedTextField(seznamEmail, { seznamEmail = it }, singleLine = true, label = { Text("E-mail") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    seznamPassword, { seznamPassword = it }, singleLine = true, label = { Text("Heslo pro aplikace") },
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
                Button({ vm.connectSeznam(seznamEmail, seznamPassword) }, enabled = seznamEmail.isNotBlank() && seznamPassword.isNotBlank()) { Text("Připojit Seznam") }
            } else {
                Text("Připojeno: ${vm.repo.seznamEmail}", Modifier.padding(bottom = 8.dp))
                Button({ vm.syncSeznam() }) { Text("Synchronizovat znovu") }
            }
        }

        Section(
            "5. Nové zprávy z WhatsAppu, Messengeru a Instagramu",
            "Aplikace čte notifikace těchto aplikací a ukládá příchozí zprávy (u WhatsAppu i náhled fotky). Funguje jen pro zprávy přijaté od zapnutí, " +
                "a jen když se notifikace zobrazí (konverzace nesmí být ztlumená). Stav: " +
                if (notifEnabled) "zapnuto ✅" else "vypnuto",
        ) {
            OutlinedButton({ context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
                Text(if (notifEnabled) "Nastavení přístupu k notifikacím" else "Povolit přístup k notifikacím")
            }
        }

        Section("6. Historie z WhatsAppu", "Ve WhatsAppu otevřete chat → ⋮ → Více → Exportovat chat → S médii a uložte .zip. Pak ho (nebo více najednou) vyberte tady. Fotky a videa se zobrazí v časové ose.") {
            Button({ whatsappFiles.launch(arrayOf("text/plain", "application/zip", "application/octet-stream")) }) { Text("Vybrat export (.txt / .zip)") }
        }

        Section(
            "7. Historie z Messengeru a Instagramu",
            "Ve Facebooku / Instagramu: Centrum účtů → Vaše informace a oprávnění → Stáhnout vaše informace → Zprávy, formát JSON. " +
                "Po stažení archiv rozbalte a vyberte celou rozbalenou složku, aby se načetly i fotky.",
        ) {
            Button({ metaChannel = Channel.MESSENGER; metaFolder.launch(null) }) { Text("Vybrat složku Messenger") }
            OutlinedButton({ metaChannel = Channel.INSTAGRAM; metaFolder.launch(null) }, Modifier.padding(top = 6.dp)) { Text("Vybrat složku Instagram") }
        }

        Text(
            "Všechna data zůstávají jen v tomto telefonu.",
            Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun Section(title: String, body: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Text(body, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium)
            content()
        }
    }
}
