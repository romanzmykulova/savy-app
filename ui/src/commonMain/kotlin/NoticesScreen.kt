package im.savy.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import im.savy.app.Savy
import im.savy.app.Space
import im.savy.app.account.Company
import im.savy.app.push.Table
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What rings, in one company: the table of My profile, each way of being told beside its event. */
@Composable
fun NoticesScreen(savy: Savy, space: Space, company: Company, back: () -> Unit) {
    val words = LocalWords.current; val scope = rememberCoroutineScope(); val seen by savy.isSeen.collectAsState()
    var table by remember { mutableStateOf<Table?>(null) }; var said by remember { mutableStateOf("") }; var asked by remember { mutableIntStateOf(0) }
    val one = remember { Mutex() }; var turn by remember { mutableIntStateOf(0) }
    // The phone's own settings may have changed while the person was there.
    val rings = remember(seen, asked, company.about.device) { savy.rings }
    val ask = ringAsk { asked++; savy.mayRing() }
    LaunchedEffect(seen, company.about.device) { if (seen) one.withLock { val at = turn; val got = space.table(); if (got == null) { if (table == null) said = words.noAnswerNow } else if (turn == at) { table = got; said = "" } } }
    // One after the other, reading too: each answer is the whole table, and one from before the last press says what was.
    fun change(by: suspend () -> Table?, now: (Table) -> Table) { val was = table ?: return; val mine = ++turn; table = now(was); said = ""; scope.launch { one.withLock { val got = by(); if (got == null) said = words.notSaved; val says = got ?: space.table() ?: was; if (turn == mine) table = says } } }
    Page({ Bar(words.notices, company.name, back) }) {
        if (said.isNotEmpty()) Line(said)
        LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).testTag("notices")) {
            item {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!rings) { Text(words.silent, style = MaterialTheme.typography.bodyLarge); Button(ask, Modifier.testTag("let-ring")) { Text(words.letRing) } }
                    else if (company.about.device == 0) Text(words.notYet, style = MaterialTheme.typography.bodyLarge)
                    else { Text(words.ringsHere, style = MaterialTheme.typography.bodyLarge); OutlinedButton({ scope.launch { said = if (space.tryNotice()) words.tried else words.notSaved } }, Modifier.testTag("try")) { Text(words.tryIt) } }
                    val now = table
                    if (now != null && now.elsewhere) {
                        Text(words.whereElse, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(now.where == "app", { change({ space.ringIn(false) }) { it.copy(where = "app") } }, { Text(words.onlyHere) })
                            FilterChip(now.where == "both", { change({ space.ringIn(true) }) { it.copy(where = "both") } }, { Text(words.inBoth) })
                        }
                    }
                }
            }
            val cols = table?.cols.orEmpty()
            for (group in table?.groups.orEmpty()) {
                item("g" + group.label) { Text(group.label, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer) }
                items(group.rows, { it.id }) { row ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(row.label, style = MaterialTheme.typography.bodyLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            // This app first: it is what the person came for.
                            for (col in cols.sortedBy { it.id != "app" }) row.cells[col.id]?.let { on -> FilterChip(on, { change({ space.choose(row.id, col.id, !on) }) { it.with(row.id, col.id, !on) } }, { Text(col.label) }, Modifier.testTag("${row.id}-${col.id}")) }
                        }
                    }
                }
            }
        }
    }
}

/** One thing the app asks or tells over the list, never two at once. */
@Composable
fun Asks(savy: Savy, space: Space, company: Company) {
    val words = LocalWords.current; val scope = rememberCoroutineScope(); val news by savy.news.collectAsState(); val seen by savy.isSeen.collectAsState()
    var asked by remember { mutableIntStateOf(0) }
    val ask = ringAsk { asked++; savy.mayRing() }
    val mayAsk = remember(seen, asked) { !savy.rings && savy.asksToRing }
    when {
        company.about.features.push && mayAsk -> Card(words.shallRing, words.letRing, ask, words.notNow) { savy.notNow(); asked++ }
        company.about.device > 0 && company.about.ask -> Card(words.alsoElsewhere(company.name), words.onlyHere, { scope.launch { space.ringIn(false) } }, words.inBoth) { scope.launch { space.ringIn(true) } }
        news.isNotEmpty() -> Card(words.newer(news), words.getIt, savy::getNews)
    }
}

@Composable
private fun Card(said: String, yes: String, does: () -> Unit, no: String = "", not: () -> Unit = {}) {
    val colours = MaterialTheme.colorScheme
    Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colours.primaryContainer).padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp).testTag("asks")) {
        Text(said, style = MaterialTheme.typography.bodyLarge, color = colours.onSurface)
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button(does, Modifier.testTag("yes")) { Text(yes) }; if (no.isNotEmpty()) TextButton(not, Modifier.testTag("no")) { Text(no, color = colours.onPrimaryContainer) } }
    }
}
