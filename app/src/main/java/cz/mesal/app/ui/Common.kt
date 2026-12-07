package cz.mesal.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.mesal.app.data.Channel
import cz.mesal.app.data.Keys
import cz.mesal.app.data.Person
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

fun channelColor(c: Channel): Color = when (c) {
    Channel.GMAIL -> Color(0xFFC5221F)
    Channel.OUTLOOK -> Color(0xFF0F5BA7)
    Channel.SEZNAM -> Color(0xFFC2410C)
    Channel.WHATSAPP -> Color(0xFF1E7E34)
    Channel.MESSENGER -> Color(0xFF0A62D0)
    Channel.INSTAGRAM -> Color(0xFFA3266F)
    Channel.PHONE -> Color(0xFF6B7280)
}

@Composable
fun ChannelChip(c: Channel) {
    Text(
        c.label,
        color = Color.White,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(channelColor(c))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
fun Avatar(name: String, size: Int = 40) {
    val initials = name.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
    val hue = (Keys.name(name).hashCode() and 0xFFFFFF) % 360
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Color.hsl(hue.toFloat(), 0.45f, 0.55f)),
        contentAlignment = Alignment.Center,
    ) { Text(initials.ifEmpty { "?" }, color = Color.White, fontWeight = FontWeight.Bold) }
}

fun formatTime(ts: Long): String {
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = ts }
    return if (now.get(Calendar.YEAR) == then.get(Calendar.YEAR) && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR))
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ts))
    else DateFormat.getDateInstance(DateFormat.SHORT).format(Date(ts))
}

fun formatDateTime(ts: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ts))

/** Dialog pro výběr osoby se zadáním hledaného textu; nabízí i vytvoření nové osoby. */
@Composable
fun PersonPickerDialog(
    title: String,
    initialQuery: String,
    loadPersons: suspend () -> List<Person>,
    onPick: (Person) -> Unit,
    onCreate: ((String) -> Unit)?,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf(initialQuery) }
    var persons by remember { mutableStateOf<List<Person>>(emptyList()) }
    LaunchedEffect(Unit) { persons = loadPersons() }
    val filtered = persons.filter { Keys.name(it.name).contains(Keys.name(query)) }.take(50)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            androidx.compose.foundation.layout.Column {
                OutlinedTextField(query, { query = it }, label = { Text("Jméno") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 320.dp).padding(top = 8.dp)) {
                    items(filtered, key = { it.id }) { p ->
                        Text(
                            p.name,
                            modifier = Modifier.fillMaxWidth().clickable { onPick(p) }.padding(vertical = 12.dp),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = {
            if (onCreate != null) TextButton(enabled = query.isNotBlank(), onClick = { onCreate(query) }) { Text("Nová osoba „${query.trim()}“") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}
