package im.savy.app.voice

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import im.savy.app.MainActivity
import im.savy.app.R
import im.savy.app.push.Notices

/** Holds the app while a call runs, with the notice that says so: it leads back to the call and hangs up. */
class CallService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == HANG) { PhoneCall.now?.hungUp(); return START_NOT_STICKY }
        // Whoever starts such a service owes its notice, also when the call is over by now.
        val name = PhoneCall.now?.name ?: getString(R.string.app_name)
        try { startForeground(ID, notice(name), ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) } catch (e: Exception) { Log.w("SavyVoice", "no service: ${e.javaClass.simpleName}"); stopSelf() }
        if (PhoneCall.now == null) stopSelf()
        return START_NOT_STICKY
    }

    private fun notice(name: String): Notification {
        val hang = PendingIntent.getService(this, 0, Intent(this, CallService::class.java).setAction(HANG), PendingIntent.FLAG_IMMUTABLE)
        val opens = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).setAction(MainActivity.CALL), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, Notices.CALL).setSmallIcon(R.drawable.ic_notice).setColor(getColor(R.color.brand)).setContentIntent(opens).setOngoing(true).setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_CALL).setUsesChronometer(true).setWhen(System.currentTimeMillis()).setContentText(getString(R.string.call_runs))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).setStyle(NotificationCompat.CallStyle.forOngoingCall(Person.Builder().setName(name).setImportant(true).build(), hang)).build()
    }

    companion object {
        private const val ID = 7; private const val HANG = "im.savy.app.HANG"
        /** false = the app is out of sight: the phone lets nothing begin then. */
        fun start(context: Context): Boolean = runCatching { context.startForegroundService(Intent(context, CallService::class.java)) }.isSuccess
        fun stop(context: Context) { context.stopService(Intent(context, CallService::class.java)) }
    }
}
