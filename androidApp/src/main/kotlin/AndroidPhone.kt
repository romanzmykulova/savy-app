package im.savy.app

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.FileProvider
import im.savy.app.calls.AndroidRinger
import im.savy.app.calls.LiveKitMedia
import im.savy.app.calls.Media
import im.savy.app.calls.Ringer
import im.savy.app.push.AndroidBell
import im.savy.app.push.Bell
import im.savy.app.push.Notices
import im.savy.app.push.SendJob
import im.savy.app.store.Folder
import im.savy.app.store.Vault
import im.savy.app.voice.AndroidMicrophone
import im.savy.app.voice.AndroidSpeaker
import im.savy.app.voice.Speaker
import im.savy.app.voice.Microphone
import kotlinx.coroutines.Dispatchers
import kotlinx.io.files.Path
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Lives as long as the process: a turned phone makes a new screen, not a new app. */
class SavyApplication : Application() {
    lateinit var savy: Savy private set

    override fun onCreate() {
        super.onCreate()
        Notices.prepare(this)
        savy = Savy(AndroidPhone(this), Dispatchers.Default)
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = savy.online()
        })
    }
}

class AndroidPhone(private val context: Context) : Phone {
    override val vault = KeyStoreVault(File(context.filesDir, "vault"))
    override val files = Folder(Path(context.filesDir.path, "savy"))
    override val name: String get() = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL

    /** Over the app, as a Custom Tab where the browser has them (the empty session asks for one); else in the browser itself. The person's own sign-ins hold there. */
    override fun browse(url: String): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) }))
        true
    } catch (_: ActivityNotFoundException) { false }

    override val microphone: Microphone = AndroidMicrophone(context)
    override val speaker: Speaker = AndroidSpeaker(context)
    override val media: Media = LiveKitMedia(context)
    override val ringer: Ringer = AndroidRinger(context)
    override val bell: Bell = AndroidBell(context)
    override val build get() = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()

    override fun show(file: Path, mime: String): Boolean = try {
        val type = mime.ifEmpty { "application/octet-stream" }
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.files", File(file.toString())), type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) { false }

    override fun sendLater() = SendJob.plan(context)
}

/** Sealed with a key that never leaves the phone's key store. A value that cannot be opened (a key gone with a restore) is none. */
class KeyStoreVault(private val folder: File) : Vault {
    private fun key(): SecretKey = synchronized(KeyStoreVault) {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    private fun file(name: String) = File(folder.apply { mkdirs() }, Base64.encodeToString(name.encodeToByteArray(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))

    override fun get(name: String): String? = runCatching {
        val all = file(name).takeIf { it.exists() }?.readBytes() ?: return null
        Cipher.getInstance(KIND).run { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12)); updateAAD(name.encodeToByteArray()); doFinal(all, 12, all.size - 12).decodeToString() }
    }.getOrNull()

    override fun put(name: String, value: String?): Unit = synchronized(KeyStoreVault) {
        val at = file(name)
        if (value == null) { at.delete(); return }
        val sealed = Cipher.getInstance(KIND).run { init(Cipher.ENCRYPT_MODE, key()); updateAAD(name.encodeToByteArray()); iv + doFinal(value.encodeToByteArray()) }
        val beside = File(folder, "new").apply { writeBytes(sealed) }
        check(beside.renameTo(at))
    }

    private companion object { const val ALIAS = "savy"; const val KIND = "AES/GCM/NoPadding" }
}
