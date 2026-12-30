package im.savy.app.push

import android.content.Context
import android.util.Log
import im.savy.app.SavyApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.UnifiedPush
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

/** The way of the CRMs into this phone: Google's push service, spoken to as a browser does, without a Firebase project. A company is an instance of its own. */
class AndroidBell(private val context: Context) : Bell {
    override fun may() = Notices.may(context)
    override fun ask(company: String, key: String, anew: Boolean) {
        // Ours by name, always: another app that hands out push addresses would give one the CRM does not call.
        UnifiedPush.saveDistributor(context, context.packageName)
        if (anew) UnifiedPush.unregister(context, company)
        UnifiedPush.register(context, instance = company, vapid = key)
    }
    override fun forget(company: String) { UnifiedPush.unregister(context, company); Notices.forget(context, company) }
    override fun standing(company: String) = Notices.rooms(context, company)
    override fun clear(company: String, room: Int, root: Int) = Notices.clear(context, company, room, root)
    override fun clear(company: String, chat: Int) = Notices.clear(context, company, chat)
    override fun showsWork() = WorkNotice.on(context)
}

class SavyPushService : PushService() {
    private val savy get() = (application as SavyApplication).savy

    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        val keys = endpoint.pubKeySet ?: return Unit.also { Log.w(TAG, "a push address without keys") }
        savy.addressed(instance, PushAddress(endpoint.url, keys.pubKey, keys.auth))
    }

    override fun onMessage(message: PushMessage, instance: String) {
        val notice = if (message.decrypted) pushNotice(message.content.decodeToString()) else null
        if (notice == null) { Log.w(TAG, "a push that cannot be read, decrypted: ${message.decrypted}"); return }
        val look = savy.lookOf(instance); val before = savy.isBefore(instance, notice) || savy.rang(instance, notice)
        if (notice.data.kind == "work") {
            if (look != null) { if (before && notice.data.state == "works") WorkNotice.clear(this, instance, notice.data.chat) else WorkNotice.show(this, instance, look, notice) }
            later.launch { Notices.learn(applicationContext, notice.data) { url, into -> savy.face(instance, url, into) } }
            return
        }
        if (notice.data.chat > 0) WorkNotice.over(this, instance, notice.data.chat)
        val shown = before || (look != null && Notices.show(this, instance, look, notice, mark = savy.markOf(instance)))
        later.launch { savy.arrived(instance, notice, shown); Notices.learn(applicationContext, notice.data) { url, into -> savy.face(instance, url, into) } }
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) { Log.w(TAG, "no push address: $reason") }
    override fun onUnregistered(instance: String) {}

    private companion object {
        const val TAG = "SavyPush"
        val later = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
