package im.savy.app.calls

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import im.savy.app.MainActivity
import im.savy.app.SavyApplication
import im.savy.app.ui.LockedCall

/** Somebody calls, or the call answered there, over whatever the phone shows, a locked screen too: who it is, the buttons, and nothing else of the app. It is a call between people: talks with an AI colleague never come here. */
class CallActivity : ComponentActivity() {
    private val savy get() = (application as SavyApplication).savy
    private val answers = kotlinx.coroutines.flow.MutableStateFlow<Incoming?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(); super.onCreate(savedInstanceState)
        setShowWhenLocked(true); setTurnScreenOn(true)
        if (savedInstanceState == null) came(intent)
        setContent { LockedCall(savy, answers, ::finish, ::talk, { getSystemService(KeyguardManager::class.java).isKeyguardLocked }, Modifier.semantics { testTagsAsResourceId = true }) }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); came(intent) }

    private fun came(intent: Intent) { if (intent.action == ANSWER) answers.value = callOf(intent) }

    /** Into the app, which wants the phone unlocked. */
    private fun talk() {
        fun go() { savy.toCall(); startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }
        val lock = getSystemService(KeyguardManager::class.java)
        if (lock.isKeyguardLocked) lock.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() { override fun onDismissSucceeded() = go() }) else go()
    }

    companion object {
        const val LOOK = "im.savy.app.CALL_LOOK"; const val ANSWER = "im.savy.app.CALL_ANSWER"
        fun of(context: Context, one: Incoming, what: String) = carries(Intent(context, CallActivity::class.java).setAction(what).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), one)
        fun carries(intent: Intent, one: Incoming): Intent = intent.setData(Uri.fromParts("call", "${one.company} ${one.call}", null)).putExtra("company", one.company).putExtra("call", one.call).putExtra("room", one.room).putExtra("by", one.by)
            .putExtra("name", one.name).putExtra("face", one.face).putExtra("where", one.where).putExtra("direct", one.direct).putExtra("until", one.until)
        fun callOf(i: Intent): Incoming? = i.getStringExtra("company")?.let { Incoming(it, i.getIntExtra("call", 0), i.getIntExtra("room", 0), i.getIntExtra("by", 0), i.getStringExtra("name").orEmpty(), i.getStringExtra("face").orEmpty(), i.getStringExtra("where").orEmpty(), i.getBooleanExtra("direct", true), i.getLongExtra("until", 0)) }
    }
}
