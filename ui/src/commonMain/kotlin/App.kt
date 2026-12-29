package im.savy.app.ui

import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
    val now = Place(open, path); val at = remember { SeekableTransitionState(now) }
    // Left: what was remembered of a page goes once it is off the screen, and only if the person is not on it or over it again. The lists stay as they were.
    val known = remember { mutableSetOf<Place>() }; val drawnNow = remember { mutableStateListOf<Place>() }
    fun back() { path = path.substringBeforeLast('\n', "") }
    LaunchedEffect(drawnNow.toList(), now) {
        known += drawnNow
        known.filter { it.path.isNotEmpty() && it !in drawnNow && !(it.company == now.company && "${now.path}\n".startsWith("${it.path}\n")) }.forEach { places.removeState("${it.company} ${it.path}"); known -= it }
    }
    fun columns(of: String) = of.split('\n').map { it.split('/') }.filter { it[0] == "room" || it[0] == "thread" }.flatMap { listOf(it[1].toInt() to 0, it[1].toInt() to (it.getOrNull(2)?.toInt() ?: 0)) }.toSet()
    // A room under its thread stays open, so that the way back leads to the same place in it; one that slides, in or out, keeps its words until it is gone.
    LaunchedEffect(space, path, drawnNow.toList()) { val here = columns(path); space?.chat?.show(drawnNow.filter { it.company == open }.flatMap { columns(it.path) }.toSet() - here + here) }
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
                Slides(at, now, ::back) { drawn ->
                    // The page that slides out is drawn as it was, not as what comes.
                    val there = spaces.firstOrNull { it.now.value.address == drawn.company }; val its = there?.now?.collectAsState()?.value
                    val place = drawn.path.substringAfterLast('\n').split('/')
                    DisposableEffect(drawn) { drawnNow += drawn; onDispose { drawnNow -= drawn } }
                    // Only the page one is on obeys: not the one that leaves, nor the one a finger looks under.
                    val on = drawn == now; val away = { if (on) back() }
                    // Names, not the objects: what is remembered under them outlives the process. The organization's too: nothing of one is ever drawn in the place of another.
                    CompositionLocalProvider(LocalSpace provides there) { places.SaveableStateProvider("${drawn.company} ${drawn.path}") {
                        when {
                            // Signed out while its page still leaves.
                            there == null && !on -> {}
                            there == null || its == null || place[0] == "add" -> AddCompanyScreen(savy, offered, back = if (space == null) null else away)
                            place[0] == "companies" -> CompaniesScreen(savy, spaces, open, away, chosen = { if (on) { savy.open(it); path = "" } }, notices = { if (on) { savy.open(it); go("notices") } }, add = { if (on) go("add") })
                            place[0] == "notices" -> NoticesScreen(savy, there, its, away)
                            place[0] == "room" || place[0] == "thread" -> ColumnScreen(savy, there, its, place[1].toInt(), place.getOrNull(2)?.toInt() ?: 0, on, away) { root -> if (on) go("thread/${place[1]}/$root") }
                            else -> RoomsScreen(savy, there, its, companies = { if (on) go("companies") }, room = { if (on) go("room/$it") })
                        }
                    } }
                }
            }
        }
    }
}
