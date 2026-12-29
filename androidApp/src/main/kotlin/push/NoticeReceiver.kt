package im.savy.app.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import im.savy.app.R
import im.savy.app.SavyApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** *Reply* and *Mark as read* in a notice. */
class NoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val (company, notice) = Notices.noticeOf(intent) ?: return
        val savy = (context.applicationContext as SavyApplication).savy; val data = notice.data
        val words = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notices.WORDS)?.toString()?.trim().orEmpty()
        val done = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                when (intent.action) {
                    // The notice says at once what was written: the phone turns its wheel until then.
                    REPLY -> if (words.isNotEmpty()) { savy.lookOf(company)?.let { Notices.show(context, company, it, notice, mine = words) }; if (!savy.answer(company, data.room, data.thread, data.message, words)) savy.lookOf(company)?.let { Notices.show(context, company, it, notice, mine = context.getString(R.string.not_sent)) } }
                    READ -> { Notices.clear(context, company, notice); savy.marked(company, data.room, data.thread, data.message) }
                }
            } finally { done.finish() }
        }
    }

    companion object { const val REPLY = "im.savy.app.REPLY"; const val READ = "im.savy.app.READ" }
}
