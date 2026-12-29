package im.savy.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import im.savy.app.Savy
import im.savy.app.Space

@Composable
fun CompaniesScreen(savy: Savy, spaces: List<Space>, open: String, back: () -> Unit, chosen: (String) -> Unit, notices: (String) -> Unit, add: () -> Unit) {
    val words = LocalWords.current
    val asPhone by savy.asPhone.collectAsState()
    var leaving by rememberSaveable { mutableStateOf("") }
    Page({ Bar(words.companies, back = back) }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (space in spaces) {
                val company by space.now.collectAsState(); val list by space.chat.list.collectAsState()
                val here = company.address == open; val colours = MaterialTheme.colorScheme; val shape = RoundedCornerShape(20.dp)
                // Each with its own mark and its own main colour, as its notices are.
                val its = colour(company.about.colours.let { if (it.mode == "dark") it.dark else it.light }["primary"]) ?: colours.primary
                Column(Modifier.fillMaxWidth().clip(shape).background(colours.surfaceVariant).then(if (here) Modifier.border(2.dp, its, shape) else Modifier)) {
                    Row(Modifier.fillMaxWidth().selectable(here, role = Role.RadioButton) { chosen(company.address) }.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Mark(space, company, 52.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text(company.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            if (company.about.person.name.isNotEmpty()) Text(company.about.person.name, style = MaterialTheme.typography.bodyMedium)
                            Text(company.host, style = MaterialTheme.typography.bodySmall, color = colours.onSurfaceVariant)
                        }
                        Badge(list.rooms.any { it.unread && !it.muted }, list.rooms.sumOf { it.calls })
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colours.outlineVariant)
                    FlowRow(Modifier.padding(start = 6.dp, end = 6.dp, top = 2.dp, bottom = 6.dp)) {
                        if (company.about.features.push) Act(Signs.bell, words.notices, Modifier.semantics { contentDescription = words.noticesOf(company.name) }.testTag("bell")) { notices(company.address) }
                        Act(Signs.leave, words.signOut) { leaving = company.address }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).border(1.5.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = add).heightIn(min = 60.dp).padding(horizontal = 16.dp).testTag("another"), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Sign(Signs.add, tint = MaterialTheme.colorScheme.onPrimaryContainer); Text(words.another, style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp), color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).toggleable(asPhone, role = Role.Switch, onValueChange = savy::lookAsPhone).heightIn(min = 64.dp).padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 16.dp)) {
                    Text(words.asPhone, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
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

/** Something to do, as a sign and a word. */
@Composable
private fun Act(sign: ImageVector, said: String, modifier: Modifier = Modifier, does: () -> Unit) = Row(modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = does).heightIn(min = 48.dp).padding(horizontal = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    Sign(sign, 20.dp, MaterialTheme.colorScheme.onSurfaceVariant); Text(said, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
}
