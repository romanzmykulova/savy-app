package im.savy.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.intl.Locale
import im.savy.app.Savy
import im.savy.app.account.Colours

/**
 * The app. Where the person is stands in one line of text (`room/73`, `thread/73/745`, `companies`, `add`), one place a line, so that it
 * outlives a turned phone and an ended process.
 */
@Composable
fun SavyApp(savy: Savy, modifier: Modifier = Modifier) {
    val spaces by savy.spaces.collectAsState()
    val open by savy.open.collectAsState()
    val offered by savy.offered.collectAsState()
    val asPhone by savy.asPhone.collectAsState()
    val space = spaces.firstOrNull { it.now.value.address == open }
    val company = space?.now?.collectAsState()?.value
    var path by rememberSaveable { mutableStateOf("") }
    fun go(place: String) { path = if (path.isEmpty()) place else "$path\n$place" }
    val places = rememberSaveableStateHolder()
    fun back() { places.removeState("$open $path"); path = path.substringBeforeLast('\n', "") }
    // A room under its thread stays open, so that the way back leads to the same place in it.
    LaunchedEffect(space, path) { space?.chat?.show(path.split('\n').map { it.split('/') }.filter { it[0] == "room" || it[0] == "thread" }.flatMap { listOf(it[1].toInt() to 0, it[1].toInt() to (it.getOrNull(2)?.toInt() ?: 0)) }.toSet()) }
    // A notice was tapped: the room it speaks of, a thread over its room.
    val leads by savy.leads.collectAsState()
    LaunchedEffect(leads) { leads?.let { to -> path = if (to.room == 0) "" else "room/${to.room}" + (if (to.root > 0) "\nthread/${to.room}/${to.root}" else ""); savy.arrivedAt(to) } }
    // A page of a CRM handed its address over, or a company was added: the places before are nobody's any more.
    LaunchedEffect(offered) { if (offered.isNotEmpty()) path = "add" }
    // Signed out of the last one: whoever signs in again begins at the rooms.
    LaunchedEffect(space == null) { if (space == null && offered.isEmpty()) path = "" }
    LaunchedEffect(open, space) { if (path == "add" || path.endsWith("\nadd")) { if (space != null && offered.isEmpty()) path = "" } }

    SavyTheme(company?.about?.colours ?: Colours(), asPhone) {
        CompositionLocalProvider(LocalWords provides wordsOf(Locale.current.language)) {
            Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                val place = path.substringAfterLast('\n').split('/')
                PhoneBack(path.isNotEmpty(), ::back)
                when {
                    space == null || company == null || place[0] == "add" -> AddCompanyScreen(savy, offered, back = if (space == null) null else ::back)
                    place[0] == "companies" -> CompaniesScreen(savy, spaces, open, ::back, chosen = { savy.open(it); path = "" }, notices = { savy.open(it); go("notices") }, add = { go("add") })
                    place[0] == "notices" -> key(open) { NoticesScreen(savy, space, company, ::back) }
                    // The key is the company's: nothing of one is ever drawn in the place of another.
                    place[0] == "room" || place[0] == "thread" -> // Names, not the objects: what is remembered under them outlives the process.
                    key("$open $path") {
                        places.SaveableStateProvider("$open $path") { ColumnScreen(savy, space, company, place[1].toInt(), place.getOrNull(2)?.toInt() ?: 0, ::back) { root -> go("thread/${place[1]}/$root") } }
                    }
                    else -> key(open) { RoomsScreen(savy, space, company, companies = { go("companies") }, room = { go("room/$it") }) }
                }
            }
        }
    }
}
