package cz.mesal.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.io.InputStream

/** Ukládání a otevírání příloh. Soubory leží v interním úložišti aplikace (files/media/…). */
object MediaFiles {
    const val MAX_DOWNLOAD = 5L * 1024 * 1024

    fun dir(context: Context, sub: String): File =
        File(context.filesDir, "media/$sub").apply { mkdirs() }

    fun safeName(name: String): String =
        name.replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").take(120).ifBlank { "soubor" }

    fun save(context: Context, sub: String, name: String, input: InputStream): String {
        val f = File(dir(context, sub), safeName(name))
        f.outputStream().use { input.copyTo(it) }
        return f.absolutePath
    }

    fun save(context: Context, sub: String, name: String, bytes: ByteArray): String {
        val f = File(dir(context, sub), safeName(name))
        f.writeBytes(bytes)
        return f.absolutePath
    }

    fun mimeOf(name: String): String? =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())

    fun kindOf(mime: String?, name: String): AttachmentKind {
        val m = mime ?: mimeOf(name) ?: ""
        return when {
            m.startsWith("image/") -> AttachmentKind.IMAGE
            m.startsWith("video/") -> AttachmentKind.VIDEO
            m.startsWith("audio/") || name.endsWith(".opus", true) -> AttachmentKind.AUDIO
            else -> AttachmentKind.FILE
        }
    }

    /** Model pro načtení obrázku (Coil): soubor nebo content:// odkaz. */
    fun model(uri: String): Any = if (uri.startsWith("/")) File(uri) else Uri.parse(uri)

    fun viewIntent(context: Context, a: Attachment): Intent? {
        val u = a.uri ?: return null
        val uri = if (u.startsWith("/")) FileProvider.getUriForFile(context, context.packageName + ".files", File(u)) else Uri.parse(u)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, a.mime ?: mimeOf(a.name) ?: "*/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
