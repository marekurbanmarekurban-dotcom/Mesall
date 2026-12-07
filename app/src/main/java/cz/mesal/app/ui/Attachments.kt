package cz.mesal.app.ui

import android.content.ActivityNotFoundException
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import cz.mesal.app.data.Attachment
import cz.mesal.app.data.AttachmentKind
import cz.mesal.app.data.MediaFiles

/** Přílohy jedné zprávy: fotky a videa jako náhledy, ostatní jako řádek se souborem. */
@Composable
fun AttachmentList(items: List<Attachment>) {
    val context = LocalContext.current
    val loader = remember {
        ImageLoader.Builder(context).components { add(VideoFrameDecoder.Factory()) }.build()
    }
    fun open(a: Attachment) {
        val intent = MediaFiles.viewIntent(context, a) ?: return
        try { context.startActivity(intent) } catch (_: ActivityNotFoundException) { }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
        for (a in items) {
            val uri = a.uri
            when {
                uri != null && (a.kind == AttachmentKind.IMAGE || a.kind == AttachmentKind.VIDEO) -> Box(
                    Modifier.size(240.dp, 160.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFDEE2E6)).clickable { open(a) },
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = MediaFiles.model(uri), imageLoader = loader, contentDescription = a.name,
                        contentScale = ContentScale.Crop, modifier = Modifier.size(240.dp, 160.dp),
                    )
                    if (a.kind == AttachmentKind.VIDEO) Box(
                        Modifier.size(48.dp).clip(CircleShape).background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.PlayArrow, "Přehrát video", tint = Color(0xFF1F2430)) }
                }
                else -> Row(
                    Modifier.width(240.dp).clip(RoundedCornerShape(10.dp)).background(Color.White)
                        .border(1.dp, Color(0xFFDEE2E6), RoundedCornerShape(10.dp))
                        .clickable(enabled = uri != null) { open(a) }.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val ext = a.name.substringAfterLast('.', "").uppercase().take(4).ifEmpty { "?" }
                    Box(
                        Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(if (a.kind == AttachmentKind.AUDIO) Color(0xFF1E7E34) else Color(0xFF495057)),
                        contentAlignment = Alignment.Center,
                    ) { Text(ext, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            formatSize(a.size) + if (uri == null) " · jen v původní schránce" else "",
                            style = MaterialTheme.typography.labelSmall, color = Color(0xFF5C6370),
                        )
                    }
                }
            }
        }
    }
}

fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> ""
    bytes < 1024 * 1024 -> "${(bytes + 1023) / 1024} kB"
    else -> String.format("%.1f MB", bytes / 1024.0 / 1024.0)
}
