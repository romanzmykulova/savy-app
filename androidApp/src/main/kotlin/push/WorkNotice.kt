package im.savy.app.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Color
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import im.savy.app.R

/** Running work of an AI colleague: one quiet notice a chat that stays, says at which step it is, and goes when the work is over. */
object WorkNotice {
    const val CHANNEL = "work"
    private const val ID = 3
    /** Nobody renewed it for so long: the word that it is over was lost. The CRM says each five minutes that it still runs. */
    private const val LASTS = 15 * 60_000L
    /** Swept away by the person: it stays away until that work is over. */
    private val away = HashSet<String>()

    fun prepare(context: Context) = context.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.channel_work), NotificationManager.IMPORTANCE_LOW))

    /** Does the person let the phone show it? */
    fun on(context: Context) = Notices.may(context) && context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    private fun tagOf(company: String, chat: Int) = "$company work/$chat"

    @Synchronized fun clear(context: Context, company: String, chat: Int) = NotificationManagerCompat.from(context).cancel(tagOf(company, chat), ID)
    @Synchronized fun over(context: Context, company: String, chat: Int) { away -= tagOf(company, chat); clear(context, company, chat) }
    @Synchronized fun swept(company: String, chat: Int) { away += tagOf(company, chat) }
    fun forget(context: Context, company: String) = context.getSystemService(NotificationManager::class.java).activeNotifications.filter { it.id == ID && it.tag?.startsWith("$company ") == true }.forEach { NotificationManagerCompat.from(context).cancel(it.tag, ID) }

    /** [look] = the company's name, '' where there is one alone, and its colour. */
    @Synchronized fun show(context: Context, company: String, look: Pair<String, String>, notice: PushNotice) {
        val data = notice.data; val tag = tagOf(company, data.chat)
        if (data.state != "works") return over(context, company, data.chat)
        if (!on(context) || tag in away) return
        val said = if (data.all > 0) context.getString(R.string.step_of, minOf(data.done + 1, data.all), data.all) + (if (data.step.isEmpty()) "" else ": ${data.step}") else data.step.ifEmpty { context.getString(R.string.works) }
        val built = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notice).setColor(runCatching { Color.parseColor(look.second) }.getOrDefault(context.getColor(R.color.brand)))
            .setLargeIcon(Notices.face(context, data)).setContentTitle(listOf(data.from, data.title).filter { it.isNotEmpty() }.joinToString(": ")).setContentText(said).setStyle(NotificationCompat.BigTextStyle().bigText(said))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS).setOngoing(true).setSilent(true).setOnlyAlertOnce(true).setTimeoutAfter(LASTS)
            .setContentIntent(Notices.opens(context, company, tag, notice)).setDeleteIntent(Notices.asks(context, company, tag, notice, NoticeReceiver.SWEPT))
            .addAction(NotificationCompat.Action.Builder(R.drawable.ic_notice, context.getString(R.string.stop), Notices.asks(context, company, tag, notice, NoticeReceiver.STOP)).setShowsUserInterface(false).build())
        if (data.all > 0) built.setProgress(data.all, data.done, false)
        if (data.began > 0) built.setWhen(data.began * 1000).setShowWhen(true).setUsesChronometer(true)
        if (look.first.isNotEmpty()) built.setSubText(look.first)
        NotificationManagerCompat.from(context).notify(tag, ID, built.build())
    }

    /** The CRM did not take the Stop. */
    fun notStopped(context: Context, company: String, look: Pair<String, String>, notice: PushNotice) = show(context, company, look, notice.copy(data = notice.data.copy(all = 0, step = context.getString(R.string.not_stopped))))
}
