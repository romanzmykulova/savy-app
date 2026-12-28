package im.savy.app

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import im.savy.app.push.Notices
import im.savy.app.ui.SavyApp

class SavyApplication : Application() {
    override fun onCreate() { super.onCreate(); Notices.prepare(this) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Names of parts for whoever tests by the screen.
        setContent { SavyApp(Modifier.semantics { testTagsAsResourceId = true }) }
    }
}
