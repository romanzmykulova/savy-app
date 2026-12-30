package im.savy.app.calls

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.graphics.drawable.IconCompat
import im.savy.app.R
import im.savy.app.SavyApplication
import im.savy.app.push.Notices
import im.savy.app.push.PushNotice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Somebody calls: while the app is out of sight a notice of the phone's own kind, over the whole of a locked phone; in the app its card with a tone and a tremble. Whichever, the person's own settings of the phone say whether it sounds. */
class AndroidRinger(private val context: Context) : Ringer {
    private val notices = NotificationManagerCompat.from(context); private var stands = emptyMap<String, Long>()
    private var tone: Ringtone? = null; private val trembles = context.getSystemService(Vibrator::class.java)

    @Synchronized override fun rings(all: List<Incoming>, seen: Boolean, busy: Boolean) {
        // A call beside another one says so without a tone in the person's ear.
        val outside = if (seen) emptyList() else all
        for (tag in stands.keys - outside.map(::tagOf).toSet()) notices.cancel(tag, ID)
        for (one in outside) if (stands[tagOf(one)] != one.until) show(one, busy)
        stands = outside.associate { tagOf(it) to it.until }
        if (seen && all.isNotEmpty()) sound(busy) else quiet()
    }

    private fun tagOf(one: Incoming) = "${one.company} calls/${one.call}"

    @SuppressLint("MissingPermission")
    private fun show(one: Incoming, busy: Boolean) {
        if (!Notices.may(context)) return
        val left = one.until - System.currentTimeMillis(); if (left <= 0) return
        prepare(context)
        val face = IconCompat.createWithBitmap(Notices.face(context, PushNotice.Data(from = one.name, by = one.by, face = one.face)))
        val who = Person.Builder().setName(one.name).setIcon(face).setImportant(true).build()
        // The buttons open a page of their own, for only from there the phone gives the microphone: it lies over a locked phone too, and shows nothing but the call.
        fun page(what: String) = PendingIntent.getActivity(context, 0, CallActivity.of(context, one, what), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val no = PendingIntent.getBroadcast(context, 0, CallActivity.carries(Intent(context, DeclineReceiver::class.java), one), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val where = if (one.where.isEmpty()) null else one.where
        val built = NotificationCompat.Builder(context, if (busy) BESIDE else RINGS).setSmallIcon(R.drawable.ic_notice).setColor(context.getColor(R.color.brand)).setCategory(NotificationCompat.CATEGORY_CALL).setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentTitle(one.name).setContentText(where ?: context.getString(R.string.call_comes)).setOngoing(true).setTimeoutAfter(left).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(page(CallActivity.LOOK)).setFullScreenIntent(page(CallActivity.LOOK), true).setStyle(NotificationCompat.CallStyle.forIncomingCall(who, no, page(CallActivity.ANSWER))).build()
        // It rings on until it is answered, declined or over.
        built.flags = built.flags or android.app.Notification.FLAG_INSISTENT
        try { notices.notify(tagOf(one), ID, built) } catch (e: Exception) { Log.w("SavyCalls", "no notice of a call: ${e.javaClass.simpleName}") }
    }

    private fun sound(busy: Boolean) {
        if (tone != null) return; val sound = context.getSystemService(AudioManager::class.java); val calm = context.getSystemService(NotificationManager::class.java).currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
        if (calm || sound.ringerMode == AudioManager.RINGER_MODE_SILENT) return
        trembles?.takeIf { it.hasVibrator() }?.vibrate(VibrationEffect.createWaveform(if (busy) longArrayOf(0, 200) else longArrayOf(0, 700, 1_300), if (busy) -1 else 0))
        if (!busy && sound.ringerMode == AudioManager.RINGER_MODE_NORMAL) tone = RingtoneManager.getRingtone(context, uri())?.apply { audioAttributes = rings; isLooping = true; play() }
    }
    private fun quiet() { tone?.stop(); tone = null; trembles?.cancel() }

    companion object {
        private const val ID = 3; private const val RINGS = "calls"; private const val BESIDE = "calls_beside"
        private val rings = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        private fun uri(): Uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        fun prepare(context: Context) = context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
            NotificationChannel(RINGS, context.getString(R.string.channel_calls), NotificationManager.IMPORTANCE_HIGH).apply { setSound(uri(), rings); enableVibration(true); vibrationPattern = longArrayOf(0, 700, 1_300); lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC; lightColor = Color.BLUE },
            NotificationChannel(BESIDE, context.getString(R.string.channel_beside), NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(true) }))
    }
}

/** *Decline* in the notice. */
class DeclineReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val one = CallActivity.callOf(intent) ?: return; val callers = (context.applicationContext as SavyApplication).savy.callers; val done = goAsync()
        CoroutineScope(Dispatchers.Default).launch { try { withTimeoutOrNull(9_000) { callers.decline(one) } } finally { done.finish() } }
    }
}
