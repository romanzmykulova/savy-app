package im.savy.app.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import im.savy.app.ui.drawn
import im.savy.app.ui.groundOf
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import im.savy.app.MainActivity
import im.savy.app.R
import im.savy.app.net.lenient
import kotlinx.io.files.Path
import java.io.File
import java.security.MessageDigest

/** What stands on the phone's screen: one notice a room or thread, which grows, and one bundle a company. */
object Notices {
    /** The kinds of sound the person keeps apart in the phone's own settings. */
    private val kinds = mapOf(
        "messages" to (R.string.channel_messages to NotificationManager.IMPORTANCE_HIGH), "mentions" to (R.string.channel_mentions to NotificationManager.IMPORTANCE_HIGH),
        "ai" to (R.string.channel_ai to NotificationManager.IMPORTANCE_HIGH), "other" to (R.string.channel_other to NotificationManager.IMPORTANCE_DEFAULT),
        CALL to (R.string.channel_call to NotificationManager.IMPORTANCE_LOW),
    )
    private const val ONE = 1
    private const val BUNDLE = 2
    /** The channel of a call that runs. */
    const val CALL = "running"
    const val NOTICE = "notice"; const val COMPANY = "company"; const val WORDS = "words"

    fun prepare(context: Context) = WorkNotice.prepare(context).also { context.getSystemService(NotificationManager::class.java)
        .createNotificationChannels(kinds.map { (id, how) -> NotificationChannel(id, context.getString(how.first), how.second) }) }

    fun may(context: Context) = (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
        && NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** `<company> room/<room>/<thread>`, or what the CRM calls it. The company's address holds no space. */
    private fun tagOf(company: String, notice: PushNotice) = if (notice.data.room > 0) tagOf(company, notice.data.room, notice.data.thread) else if (notice.data.chat > 0) "$company chat/${notice.data.chat}" else "$company ${notice.tag}"
    private fun tagOf(company: String, room: Int, root: Int) = "$company room/$room/$root"

    private fun standing(context: Context, company: String) = context.getSystemService(NotificationManager::class.java).activeNotifications.filter { it.id == ONE && it.tag?.startsWith("$company ") == true }

    fun rooms(context: Context, company: String): Set<Pair<Int, Int>> = standing(context, company).mapNotNull { n ->
        n.tag.substringAfter(" room/", "").split('/').mapNotNull(String::toIntOrNull).takeIf { it.size == 2 }?.let { it[0] to it[1] }
    }.toSet()

    fun clear(context: Context, company: String, room: Int, root: Int) = gone(context, company, tagOf(company, room, root))
    fun clear(context: Context, company: String, chat: Int) { gone(context, company, "$company chat/$chat"); WorkNotice.clear(context, company, chat) }
    fun clear(context: Context, company: String, notice: PushNotice) = gone(context, company, tagOf(company, notice))

    @Synchronized private fun gone(context: Context, company: String, tag: String) {
        NotificationManagerCompat.from(context).cancel(tag, ONE)
        // A bundle of nothing would stay: the phone takes ours away only by hand.
        if (standing(context, company).none { it.tag != tag }) NotificationManagerCompat.from(context).cancel(company, BUNDLE)
    }

    fun forget(context: Context, company: String) { standing(context, company).forEach { NotificationManagerCompat.from(context).cancel(it.tag, ONE) }; WorkNotice.forget(context, company); NotificationManagerCompat.from(context).cancel(company, BUNDLE) }

    /** [look] = the company's name, '' where there is one alone, and its colour. [mine] = what the person answered here: it joins the talk without a sound. */
    @Synchronized fun show(context: Context, company: String, look: Pair<String, String>, notice: PushNotice, mine: String? = null, mark: Path? = null): Boolean {
        if (!may(context)) return false
        val manager = NotificationManagerCompat.from(context); val data = notice.data; val tag = tagOf(company, notice)
        val colour = runCatching { Color.parseColor(look.second) }.getOrDefault(context.getColor(R.color.brand))
        val before = standing(context, company).firstOrNull { it.tag == tag }?.notification
        // Answered, and swept away meanwhile: it does not come back.
        if (mine != null && before == null) return false
        val built = NotificationCompat.Builder(context, data.kind.takeIf { it in kinds } ?: "other")
            .setSmallIcon(R.drawable.ic_notice).setColor(colour).setGroup(company).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setContentIntent(opens(context, company, tag, notice)).setAutoCancel(true).setOnlyAlertOnce(mine != null).setSilent(mine != null)
        if (look.first.isNotEmpty()) built.setSubText(look.first)
        // What an AI colleague wrote in a chat is answered here as a message in a room is.
        val chat = data.chat > 0 && data.from.isNotEmpty(); val where = if (chat) notice.title.removePrefix(data.from).trimStart(',', ' ') else data.where
        if (data.room > 0 || chat) {
            val who = Person.Builder().setName(data.from.ifEmpty { notice.title }).setKey("$company ${data.from}").setIcon(IconCompat.createWithBitmap(face(context, data))).build()
            val talk = before?.let(NotificationCompat.MessagingStyle::extractMessagingStyleFromNotification) ?: NotificationCompat.MessagingStyle(Person.Builder().setName(context.getString(R.string.me)).build())
            talk.setConversationTitle(where.ifEmpty { null }).setGroupConversation(where.isNotEmpty())
            if (mine == null) talk.addMessage(notice.body, if (data.at > 0) data.at * 1000 else System.currentTimeMillis(), who) else talk.addMessage(mine, System.currentTimeMillis(), null as Person?)
            built.setStyle(talk).setCategory(NotificationCompat.CATEGORY_MESSAGE).setNumber(talk.messages.count { it.person != null })
            built.addAction(NotificationCompat.Action.Builder(R.drawable.ic_notice, context.getString(R.string.reply), asks(context, company, tag, notice, NoticeReceiver.REPLY))
                .addRemoteInput(RemoteInput.Builder(WORDS).setLabel(context.getString(R.string.reply)).build()).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).setShowsUserInterface(false).setAllowGeneratedReplies(true).build())
            built.addAction(NotificationCompat.Action.Builder(R.drawable.ic_notice, context.getString(R.string.mark_read), asks(context, company, tag, notice, NoticeReceiver.READ))
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).setShowsUserInterface(false).build())
        } else built.setLargeIcon(mark?.let(::tile)).setContentTitle(notice.title).setContentText(notice.body).setStyle(NotificationCompat.BigTextStyle().bigText(notice.body)).setCategory(NotificationCompat.CATEGORY_STATUS)
        // A bundle of our own: the phone's would open nothing, and a tap on it would sweep away what nobody read.
        manager.notify(company, BUNDLE, NotificationCompat.Builder(context, "other").setSmallIcon(R.drawable.ic_notice).setColor(colour).setGroup(company).setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN).setSubText(look.first.ifEmpty { null }).setSilent(true)
            .setContentIntent(PendingIntent.getActivity(context, company.hashCode(), Intent(context, MainActivity::class.java).setAction(MainActivity.LIST).putExtra(COMPANY, company), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build())
        manager.notify(tag, ONE, built.build())
        return true
    }

    private fun carries(intent: Intent, company: String, tag: String, notice: PushNotice) = intent.setData(Uri.fromParts("notice", tag, null)).putExtra(COMPANY, company).putExtra(NOTICE, lenient.encodeToString(PushNotice.serializer(), notice))
    fun noticeOf(intent: Intent): Pair<String, PushNotice>? = runCatching { intent.getStringExtra(COMPANY)!! to lenient.decodeFromString(PushNotice.serializer(), intent.getStringExtra(NOTICE)!!) }.getOrNull()

    internal fun opens(context: Context, company: String, tag: String, notice: PushNotice) = PendingIntent.getActivity(context, 0, carries(Intent(context, MainActivity::class.java).setAction(MainActivity.TAPPED), company, tag, notice), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    internal fun asks(context: Context, company: String, tag: String, notice: PushNotice, what: String) = PendingIntent.getBroadcast(context, 0, carries(Intent(context, NoticeReceiver::class.java).setAction(what), company, tag, notice),
        PendingIntent.FLAG_UPDATE_CURRENT or if (what == NoticeReceiver.REPLY) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE)

    // ── faces ──────────────────────────────────────────────────────────────

    private fun kept(context: Context, url: String) = File(File(context.cacheDir, "faces").apply { mkdirs() }, MessageDigest.getInstance("SHA-256").digest(url.encodeToByteArray()).joinToString("") { "%02x".format(it) })

    /** The person's picture if the phone has it, else their letters: no notice waits for a picture. */
    internal fun face(context: Context, data: PushNotice.Data): Bitmap {
        val side = 128; val out = createBitmap(side, side); val on = Canvas(out); val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val picture = if (data.face.isEmpty()) null else kept(context, data.face).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        if (picture != null) {
            paint.shader = BitmapShader(Bitmap.createScaledBitmap(picture, side, side, true), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            on.drawCircle(side / 2f, side / 2f, side / 2f, paint); return out
        }
        paint.color = im.savy.app.faceColour(if (data.by > 0) data.by else data.from.hashCode()).toInt(); on.drawCircle(side / 2f, side / 2f, side / 2f, paint)
        val letters = data.from.split(' ').mapNotNull { it.firstOrNull(Char::isLetterOrDigit) }.take(2).joinToString("").uppercase().ifEmpty { "?" }
        paint.color = Color.WHITE; paint.textSize = side * 0.38f; paint.typeface = Typeface.DEFAULT_BOLD; paint.textAlign = Paint.Align.CENTER
        on.drawText(letters, side / 2f, side / 2f - (paint.ascent() + paint.descent()) / 2, paint)
        return out
    }

    /** The mark of the organization on its field, as the app draws it: what is no message of a person comes from the organization. */
    private fun tile(mark: Path): Bitmap? = drawn(mark.toString(), 200)?.let { picture ->
        val how = groundOf(picture) ?: return null; val side = 128f; val out = createBitmap(128, 128); val on = Canvas(out); val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); val field = RectF(0f, 0f, side, side)
        on.clipPath(android.graphics.Path().apply { addRoundRect(field, side * 0.28f, side * 0.28f, android.graphics.Path.Direction.CW) }); paint.color = how.ground.toArgb(); on.drawRect(field, paint)
        val by = if (how.fills) maxOf(side / picture.width, side / picture.height) else side * 0.72f / maxOf(picture.width, picture.height)
        val w = picture.width * by; val h = picture.height * by; paint.color = Color.BLACK
        on.drawBitmap(picture.asAndroidBitmap(), null, RectF((side - w) / 2, (side - h) / 2, (side + w) / 2, (side + h) / 2), paint); out
    }

    /** For the next notice of this person. */
    suspend fun learn(context: Context, data: PushNotice.Data, had: suspend (String, Path) -> Boolean) {
        if (data.face.isEmpty()) return
        val at = kept(context, data.face)
        if (!at.exists() && had(data.face, Path(at.path)) && BitmapFactory.decodeFile(at.path) == null) at.delete()
    }
}
