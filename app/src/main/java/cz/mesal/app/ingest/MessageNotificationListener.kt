package cz.mesal.app.ingest

import android.app.Notification
import android.os.Bundle
import android.os.Parcelable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import cz.mesal.app.data.Channel
import cz.mesal.app.data.Repository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Zachytává příchozí zprávy z notifikací WhatsAppu, Messengeru a Instagramu.
 * Funguje jen pro zprávy, které přijdou jako notifikace (ne pro starou historii
 * a ne pro zprávy, které odešlete vy). Historii doplňují importy exportů.
 */
class MessageNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repo: Repository

    override fun onCreate() {
        super.onCreate()
        repo = Repository(applicationContext)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val channel = PACKAGES[sbn.packageName] ?: return
        val n = sbn.notification ?: return
        // Souhrnné notifikace („5 nových zpráv“) přeskočíme, zprávy jsou v jednotlivých notifikacích.
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val parsed = parse(n) ?: return
        scope.launch {
            for (m in parsed) {
                if (m.text.isBlank()) continue
                val outgoing = m.sender == null || repo.isMe(m.sender)
                val contact = when {
                    !outgoing -> m.sender!!
                    m.conversation != null && !m.isGroup -> m.conversation
                    else -> continue // vlastní zpráva ve skupině – nevíme, komu patří
                }
                repo.addNamedMessage(
                    channel = channel,
                    contactName = contact,
                    outgoing = outgoing,
                    text = m.text,
                    timestamp = m.timestamp,
                    conversation = if (m.isGroup) m.conversation else null,
                    sourceKey = "notif:${channel.name}:${contact.lowercase()}:${m.timestamp}:${m.text.hashCode()}",
                )
            }
        }
    }

    private data class Parsed(
        val sender: String?,
        val text: String,
        val timestamp: Long,
        val conversation: String?,
        val isGroup: Boolean,
    )

    private fun parse(n: Notification): List<Parsed>? {
        val extras = n.extras ?: return null
        val conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val isGroup = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)

        // Moderní notifikace typu MessagingStyle obsahují jednotlivé zprávy i s odesílatelem a časem.
        @Suppress("DEPRECATION")
        val raw: Array<Parcelable>? = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (!raw.isNullOrEmpty()) {
            return raw.mapNotNull { p ->
                val b = p as? Bundle ?: return@mapNotNull null
                val text = b.getCharSequence("text")?.toString() ?: return@mapNotNull null
                val time = b.getLong("time", System.currentTimeMillis())
                // sender == null znamená zprávu, kterou jste odeslali vy (odpověď z notifikace apod.)
                Parsed(senderName(b), text, time, conversationTitle, isGroup)
            }
        }

        // Starší / jednodušší notifikace: titulek = odesílatel, text = zpráva.
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return null
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString() ?: return null
        if (IGNORED_TITLES.any { title.contains(it, ignoreCase = true) }) return null
        // WhatsApp ve skupinách: titulek „Skupina: Jméno“ nebo „Jméno @ Skupina“
        val (sender, group) = when {
            ": " in title -> title.substringAfter(": ") to title.substringBefore(": ")
            " @ " in title -> title.substringBefore(" @ ") to title.substringAfter(" @ ")
            else -> title to null
        }
        return listOf(Parsed(sender, text, n.`when`.takeIf { it > 0 } ?: System.currentTimeMillis(), group, group != null))
    }

    private fun senderName(b: Bundle): String? {
        b.getCharSequence("sender")?.let { return it.toString() }
        @Suppress("DEPRECATION")
        val person = b.get("sender_person") as? android.app.Person
        return person?.name?.toString()
    }

    companion object {
        val PACKAGES = mapOf(
            "com.whatsapp" to Channel.WHATSAPP,
            "com.whatsapp.w4b" to Channel.WHATSAPP,
            "com.facebook.orca" to Channel.MESSENGER,
            "com.facebook.mlite" to Channel.MESSENGER,
            "com.instagram.android" to Channel.INSTAGRAM,
        )
        private val IGNORED_TITLES = listOf("WhatsApp", "Messenger", "Instagram", "Zálohování", "Backup")
    }
}
