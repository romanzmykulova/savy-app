package im.savy.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import im.savy.app.Savy
import im.savy.app.Space

@Composable
fun CompaniesScreen(savy: Savy, spaces: List<Space>, open: String, back: () -> Unit, chosen: (String) -> Unit, notices: (String) -> Unit, add: () -> Unit) {
    val words = LocalWords.current
    val asPhone by savy.asPhone.collectAsState()
    var leaving by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Bar(words.companies, back = back)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            for (space in spaces) {
                val company by space.now.collectAsState(); val list by space.chat.list.collectAsState()
                val here = company.address == open
                Row(Modifier.fillMaxWidth().selectable(here, role = Role.RadioButton) { chosen(company.address) }.heightIn(min = 72.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Each in its own main colour, as its notices are.
                    Face(company.name, 0, 44.dp, colour(company.about.colours.let { if (it.mode == "dark") it.dark else it.light }["primary"]))
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Text(company.name, style = MaterialTheme.typography.titleMedium, fontWeight = if (here) FontWeight.Bold else null)
                        Text(listOf(company.about.person.name, company.host).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Mark(list.rooms.any { it.unread && !it.muted }, list.rooms.sumOf { it.calls })
                    if (company.about.features.push) Box(Modifier.size(48.dp).clip(CircleShape).clickable { notices(company.address) }.semantics { contentDescription = words.noticesOf(company.name) }.testTag("bell"), Alignment.Center) { Text("🔔", Modifier.clearAndSetSemantics {}, fontSize = 20.sp) }
                    TextButton({ leaving = company.address }) { Text(words.signOut) }
                }
                HorizontalDivider()
            }
            OutlinedButton(add, Modifier.padding(16.dp).fillMaxWidth().heightIn(min = 52.dp).testTag("another")) { Text(words.another) }
            Row(Modifier.fillMaxWidth().toggleable(asPhone, role = Role.Switch, onValueChange = savy::lookAsPhone).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 16.dp)) {
                    Text(words.asPhone, style = MaterialTheme.typography.bodyLarge)
                    Text(words.asPhoneWhy, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(asPhone, null)
            }
        }
    }
    val gone = spaces.firstOrNull { it.now.value.address == leaving }
    if (gone != null) AlertDialog(
        { leaving = "" }, text = { Text(words.signOutSure(gone.now.value.name), style = MaterialTheme.typography.bodyLarge) },
        confirmButton = { TextButton({ savy.signOut(leaving); leaving = "" }, Modifier.testTag("sign-out")) { Text(words.signOut, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ leaving = "" }) { Text(words.cancel, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
    )
}
