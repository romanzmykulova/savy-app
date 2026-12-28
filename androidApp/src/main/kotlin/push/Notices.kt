package im.savy.app.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import im.savy.app.MainActivity
import im.savy.app.R

object Notices {
    private const val MESSAGES = "messages"

    fun prepare(context: Context) {
        val channel = NotificationChannel(MESSAGES, context.getString(R.string.channel_messages), NotificationManager.IMPORTANCE_HIGH)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** A newer notice with the same tag, from the same company, takes the place of the older one. */
    fun show(context: Context, company: String, notice: PushNotice): Boolean {
        val may = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val manager = NotificationManagerCompat.from(context)
        if (!may || !manager.areNotificationsEnabled()) return false
        val tag = "$company ${notice.tag}"
        val open = PendingIntent.getActivity(context, tag.hashCode(), Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(tag, 1, NotificationCompat.Builder(context, MESSAGES)
            .setSmallIcon(R.drawable.ic_notice).setColor(context.getColor(R.color.brand))
            .setContentTitle(notice.title).setContentText(notice.body).setStyle(NotificationCompat.BigTextStyle().bigText(notice.body))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open).setAutoCancel(true).build())
        return true
    }
}
