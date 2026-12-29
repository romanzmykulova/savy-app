package im.savy.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import im.savy.app.Savy
import im.savy.app.Signing
import im.savy.app.account.Found
import im.savy.app.account.Hello
import im.savy.app.account.siteAddress
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/** What is to be read of a sign-in that is under way or came to nothing; '' = none is. */
fun said(signing: Signing, words: Words) = when (signing) {
    Signing.None -> ""
    is Signing.Away -> words.inBrowser(signing.name)
    is Signing.Trading -> words.trading(signing.name)
    Signing.Declined -> words.declined
    is Signing.Failed -> signing.why.ifEmpty { words.failed }
}

/** The first thing anybody sees: where is your CRM? [offered] = an address a page of a CRM handed over; it only fills the field. */
@Composable
fun AddCompanyScreen(savy: Savy, offered: String, back: (() -> Unit)?) {
    val signing by savy.signing.collectAsState()
    AddCompany(savy::look, savy::signIn, signing, savy::calm, offered, back)
}

@Composable
fun AddCompany(look: suspend (String) -> Found, signIn: (Hello) -> Boolean, signing: Signing = Signing.None, calm: () -> Unit = {}, offered: String = "", back: (() -> Unit)? = null) {
    val words = LocalWords.current
    var typed by rememberSaveable { mutableStateOf("") }
    // What came of it by its name, so that a turned phone and another language draw it anew.
    var outcome by rememberSaveable { mutableStateOf("") }
    var about by rememberSaveable { mutableStateOf("") }
    // The address being looked at; a screen that was made anew meanwhile looks again.
    var asked by rememberSaveable { mutableStateOf("") }
    val looking = asked.isNotEmpty()
    val under = said(signing, words)
    val wrong = !looking && (outcome.isNotEmpty() || signing is Signing.Failed)
    val said = if (looking) words.looking else when (outcome) {
        "no-address" -> words.noAddress
        "not-for-app" -> words.notForApp(about)
        "no-crm" -> words.noCrm(about)
        "no-answer" -> words.noAnswer(about)
        "off" -> words.switchedOff(about)
        "no-browser" -> words.noBrowser
        else -> under
    }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val answer = remember { BringIntoViewRequester() }
    LaunchedEffect(asked) {
        if (asked.isEmpty()) return@LaunchedEffect
        val found = look(asked)
        about = (found as? Found.Crm)?.hello?.name.orEmpty().ifBlank { asked.removePrefix("https://") }
        outcome = when (found) { is Found.Crm -> if (found.hello.connect.isEmpty()) "off" else if (signIn(found.hello)) "" else "no-browser"; Found.NotForApp -> "not-for-app"; Found.NoCrm -> "no-crm"; Found.NoAnswer -> "no-answer" }
        asked = ""
    }

    LaunchedEffect(offered) { if (offered.isNotEmpty()) { typed = offered.removePrefix("https://"); outcome = "" } }

    fun go() {
        if (looking || typed.isBlank()) return
        // Or the keyboard covers the answer, and comes back with every turn of the phone.
        focus.clearFocus(); keyboard?.hide()
        val address = siteAddress(typed)
        if (address == null) outcome = "no-address" else { outcome = ""; asked = address }
    }

    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
    // Again when the room changes: the keyboard comes, the phone is turned.
    LaunchedEffect(said, maxHeight) { if (said.isNotEmpty()) { withFrameNanos {}; withFrameNanos {}; answer.bringIntoView() } }
    // Held sideways every line counts.
    val above = if (maxHeight < 480.dp) 12.dp else 48.dp
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = above)) {
            if (back != null) Tap(Signs.back, words.back, Modifier.padding(bottom = 8.dp).offset((-12).dp)) { calm(); back() }
            // Savy's own mark, until an organization answered: then it is theirs the person goes to.
            val to = when (signing) { is Signing.Away -> signing.name to signing.mark; is Signing.Trading -> signing.name to signing.mark; else -> null }
            if (to == null) Image(Signs.savy, null, Modifier.size(72.dp, 57.dp))
            else Mark(to.first, to.second, 64.dp, MaterialTheme.colorScheme.primary) { Path(to.second).takeIf { SystemFileSystem.exists(it) } }
            Spacer(Modifier.height(24.dp))
            Text(words.addCompany, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            Text(words.addCompanyWhy, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(28.dp))
            OutlinedTextField(
                typed, { typed = it; outcome = ""; if (signing !is Signing.Trading) calm() },
                Modifier.fillMaxWidth().testTag("address"),
                label = { Text(words.address) }, placeholder = { Text(words.addressExample) },
                shape = RoundedCornerShape(16.dp), singleLine = true, isError = wrong, readOnly = looking,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go() }),
            )
            Spacer(Modifier.height(8.dp))
            // Under the field, not under the button: there it is in sight also above a keyboard. Always there, or it would not be read aloud.
            Text(
                said, Modifier.fillMaxWidth().bringIntoViewRequester(answer).testTag("said").semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyLarge, color = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button({ go() }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("continue"), shape = RoundedCornerShape(16.dp), enabled = !looking && signing !is Signing.Trading && typed.isNotBlank()) { Text(words.goOn, style = MaterialTheme.typography.titleMedium) }
        }
    }
    }
}
