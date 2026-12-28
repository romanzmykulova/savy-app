package im.savy.app.push

import android.content.Context
import android.util.Log
import im.savy.app.net.Site
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.UnifiedPush
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage
import java.io.File
import java.net.URLEncoder

/** The way of the CRMs into this phone: Google's push service, spoken to as a browser does, without a Firebase project. */
object Push {
    /**
     * Asks for an address at which this one company may ring. [company] is its address and names the registration; [key] is
     * its public VAPID key. The answer comes to [SavyPushService].
     */
    fun register(context: Context, company: String, key: String) {
        // Ours by name, always: another app that hands out push addresses would give one the CRM does not call.
        UnifiedPush.saveDistributor(context, context.packageName)
        UnifiedPush.register(context, instance = company, vapid = key)
    }

    /** Where the address for a company is kept until its CRM has it. */
    fun kept(context: Context, company: String) = File(File(context.filesDir, "push").apply { mkdirs() }, URLEncoder.encode(company, "UTF-8") + ".json")
}

class SavyPushService : PushService() {
    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        val keys = endpoint.pubKeySet ?: return
        Push.kept(this, instance).writeText(buildJsonObject { put("endpoint", endpoint.url); put("p256dh", keys.pubKey); put("auth", keys.auth) }.toString())
        Log.i(TAG, "a push address is there")
    }

    override fun onMessage(message: PushMessage, instance: String) {
        val notice = if (message.decrypted) pushNotice(message.content.decodeToString()) else null
        if (notice == null) { Log.w(TAG, "a push that cannot be read, decrypted: ${message.decrypted}"); return }
        if (!Notices.show(this, instance, notice) || notice.data.token.isEmpty()) return
        later.launch {
            val site = Site(instance)
            try { site.post("phone/arrived", buildJsonObject { put("token", notice.data.token) }) } catch (e: Exception) { Log.w(TAG, "not told that it arrived: ${e::class.simpleName}") } finally { site.client.close() }
        }
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) { Log.w(TAG, "no push address: $reason") }
    override fun onUnregistered(instance: String) { Push.kept(this, instance).delete() }

    private companion object {
        const val TAG = "SavyPush"
        val later = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
