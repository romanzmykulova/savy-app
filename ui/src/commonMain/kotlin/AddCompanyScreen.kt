package im.savy.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import im.savy.app.account.Found
import im.savy.app.account.lookAt
import im.savy.app.account.siteAddress
import im.savy.app.net.Site
import kotlinx.coroutines.launch

/** The first thing anybody sees: where is your CRM? */
@Composable
fun AddCompanyScreen(look: suspend (String) -> Found = { address -> Site(address).let { site -> try { lookAt(site) } finally { site.client.close() } } }) {
    val words = LocalWords.current
    val scope = rememberCoroutineScope()
    var typed by rememberSaveable { mutableStateOf("") }
    var said by rememberSaveable { mutableStateOf("") }
    var wrong by rememberSaveable { mutableStateOf(false) }
    var looking by remember { mutableStateOf(false) }
    val answer = remember { BringIntoViewRequester() }
    // On a phone held sideways, or with large letters, the answer would stand below the edge.
    LaunchedEffect(said) { if (said.isNotEmpty()) answer.bringIntoView() }

    fun go() {
        if (looking) return
        val address = siteAddress(typed)
        if (address == null) { said = words.noAddress; wrong = true; return }
        val host = address.removePrefix("https://")
        looking = true; wrong = false; said = words.looking
        scope.launch {
            try {
                val found = look(address)
                wrong = found !is Found.Crm
                said = when (found) {
                    is Found.Crm -> words.foundIt(found.hello.name.ifBlank { host })
                    Found.NotForApp -> words.notForApp(host)
                    Found.NoCrm -> words.noCrm(host)
                    Found.NoAnswer -> words.noAnswer(host)
                }
            } finally { looking = false }
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp)) {
            Text("Savy", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(8.dp))
            Text(words.addCompany, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            Text(words.addCompanyWhy, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(28.dp))
            OutlinedTextField(
                typed, { typed = it; if (wrong) { wrong = false; said = "" } },
                Modifier.fillMaxWidth().testTag("address"),
                label = { Text(words.address) }, placeholder = { Text(words.addressExample) },
                singleLine = true, isError = wrong,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go() }),
            )
            Spacer(Modifier.height(16.dp))
            Button({ go() }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("continue"), enabled = !looking && typed.isNotBlank()) { Text(words.goOn, style = MaterialTheme.typography.titleMedium) }
            Spacer(Modifier.height(16.dp))
            Text(
                said, Modifier.fillMaxWidth().bringIntoViewRequester(answer).testTag("said").semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyLarge, color = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
