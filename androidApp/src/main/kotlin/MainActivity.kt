package im.savy.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import im.savy.app.push.Notices
import im.savy.app.ui.SavyApp

class MainActivity : ComponentActivity() {
    private val savy get() = (application as SavyApplication).savy

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // A screen made anew carries the same link once more: it was dealt with.
        if (savedInstanceState == null) came(intent)
        // Names of parts for whoever tests by the screen.
        setContent { SavyApp(savy, Modifier.semantics { testTagsAsResourceId = true }) }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); came(intent) }
    override fun onStart() { super.onStart(); savy.seen(true) }
    override fun onStop() { if (!isChangingConfigurations) savy.seen(false); super.onStop() }

    private fun came(intent: Intent?) {
        val again = intent != null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        when (intent?.action) {
            Intent.ACTION_VIEW -> intent.dataString?.let(savy::came)
            // Begun anew from the list of recent apps, the phone hands over the old tap once more.
            TAPPED -> if (!again) Notices.noticeOf(intent)?.let { (company, notice) -> Notices.clear(this, company, notice); savy.tapped(company, notice) }
            CALL -> savy.toCall()
            LIST -> if (!again) intent.getStringExtra(Notices.COMPANY)?.let(savy::toList)
        }
    }

    companion object { const val TAPPED = "im.savy.app.TAPPED"; const val LIST = "im.savy.app.LIST"; const val CALL = "im.savy.app.CALL" }
}
