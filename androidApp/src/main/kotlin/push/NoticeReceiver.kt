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

/** *Reply*, *Mark as read* and *Stop* in a notice. */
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
                    REPLY -> if (words.isNotEmpty()) { savy.lookOf(company)?.let { Notices.show(context, company, it, notice, mine = words) }; if (!(if (data.room > 0) savy.answer(company, data.room, data.thread, data.message, words) else savy.answerAi(company, data.chat, words))) savy.lookOf(company)?.let { Notices.show(context, company, it, notice, mine = context.getString(R.string.not_sent)) } }
                    READ -> { Notices.clear(context, company, notice); if (data.room > 0) savy.marked(company, data.room, data.thread, data.message) else savy.sawAi(company, data.chat) }
                    // It goes once the CRM has stopped the work, not before.
                    STOP -> if (savy.stopAi(company, data.chat)) WorkNotice.over(context, company, data.chat) else savy.lookOf(company)?.let { WorkNotice.notStopped(context, company, it, notice) }
                    SWEPT -> WorkNotice.swept(company, data.chat)
                }
            } finally { done.finish() }
        }
    }

    companion object { const val REPLY = "im.savy.app.REPLY"; const val READ = "im.savy.app.READ"; const val STOP = "im.savy.app.STOP"; const val SWEPT = "im.savy.app.SWEPT" }
}
