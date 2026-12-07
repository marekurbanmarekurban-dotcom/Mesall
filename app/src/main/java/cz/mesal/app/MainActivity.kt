package cz.mesal.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import cz.mesal.app.ui.MesalRoot
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        setContent { MesalRoot() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == "cz.mesal.app" && data.host == "auth") OAuthRedirect.pending.value = data
    }
}

/** Předává návrat z přihlášení Microsoft do ViewModelu. */
object OAuthRedirect {
    val pending = MutableStateFlow<android.net.Uri?>(null)
}
