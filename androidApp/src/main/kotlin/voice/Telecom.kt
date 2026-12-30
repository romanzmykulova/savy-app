package im.savy.app.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.PowerManager
import android.telecom.DisconnectCause
import android.util.Log
import androidx.core.telecom.CallAttributesCompat
import androidx.core.telecom.CallControlResult
import androidx.core.telecom.CallControlScope
import androidx.core.telecom.CallEndpointCompat
import androidx.core.telecom.CallException
import androidx.core.telecom.CallsManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A call as the phone knows it: its service and its notice, so that a locked screen does not end it; Bluetooth, earpiece and loudspeaker;
 * a call from outside holds it. One at a time ([now]), begun in the open app. A phone that knows no calls of apps gets the sound of one alone.
 */
class PhoneCall(private val context: Context, val name: String, /** Out of the loudspeaker, when nothing is on the ears. */ private val loud: Boolean, val answers: Boolean, private val on: On) {
    interface On {
        /** Another call took the sound, or gave it back. */
        fun held(on: Boolean)
        /** Hung up in the notice, on a headset, in a car. */
        fun hungUp()
        /** Muted on a headset or in a car. */
        fun muted(on: Boolean) {}
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sound = context.getSystemService(AudioManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val wakes = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "savy:call").apply { setReferenceCounted(false) }
    /** At the ear the screen goes dark: a cheek presses nothing. */
    @SuppressLint("InvalidWakeLockTag")
    private val near = if (power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "savy:ear").apply { setReferenceCounted(false) } else null
    private val out = MutableStateFlow(Ways())
    val ways: StateFlow<Ways> = out
    private var control: CallControlScope? = null
    private var ends = emptyList<CallEndpointCompat>()
    private var bare: AudioFocusRequest? = null
    private var over = false

    /** false = the phone lets no call begin now: another one runs that it cannot hold, or the app is out of sight. */
    suspend fun begin(): Boolean = withContext(Dispatchers.Main.immediate) {
        now?.end(); now = this@PhoneCall
        if (!CallService.start(context)) { end(); return@withContext false }
        @SuppressLint("WakelockTimeout") wakes.acquire()
        val began = CompletableDeferred<Boolean?>()
        scope.launch {
            try {
                val manager = CallsManager(context).apply { registerAppWithTelecom(CallsManager.CAPABILITY_BASELINE) }
                val how = CallAttributesCompat(name, Uri.fromParts("savy", "call", null), if (answers) CallAttributesCompat.DIRECTION_INCOMING else CallAttributesCompat.DIRECTION_OUTGOING, CallAttributesCompat.CALL_TYPE_AUDIO_CALL, CallAttributesCompat.SUPPORTS_SET_INACTIVE, null, true)
                manager.addCall(how, onAnswer = {}, onDisconnect = { if (!over) on.hungUp() }, onSetActive = { on.held(false) }, onSetInactive = { on.held(true) }) {
                    control = this
                    launch { began.complete((if (answers) answer(CallAttributesCompat.CALL_TYPE_AUDIO_CALL) else setActive()) is CallControlResult.Success) }
                    launch { combine(availableEndpoints, currentCallEndpoint) { all, one -> ends = all; Ways(all.mapNotNull(::way).distinct(), way(one)) }.collect(::stands) }
                    launch { val first = availableEndpoints.first { it.isNotEmpty() }; if (loud && first.none { way(it) == Way.WIRE || way(it) == Way.BLUETOOTH }) go(Way.LOUD) }
                    launch { isMuted.collect { on.muted(it) } }
                }
            } catch (e: CallException) { Log.w("SavyVoice", "no call: ${e.code}"); began.complete(if (e.code == CallException.ERROR_CANNOT_HOLD_CURRENT_ACTIVE_CALL || e.code == CallException.ERROR_CALL_NOT_PERMITTED_AT_PRESENT_TIME) false else null) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { Log.w("SavyVoice", "no calls here: ${e.javaClass.simpleName}"); began.complete(null) }
        }
        val got = withTimeoutOrNull(6_000) { began.await() }
        if (over) return@withContext false
        if (got == false) { end(); return@withContext false }
        if (got == null) plain()
        true
    }

    /** Without the phone's own calls: the sound of one, and the word of the phone when somebody else needs it. */
    private fun plain() {
        control = null; sound.mode = AudioManager.MODE_IN_COMMUNICATION
        bare = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_GAIN) on.held(false) else if (it < 0) on.held(true) }.build().also { sound.requestAudioFocus(it) }
        stands(Ways(listOf(Way.LOUD, Way.EAR), null)); go(if (loud) Way.LOUD else Way.EAR)
    }

    private fun way(e: CallEndpointCompat): Way? = when (e.type) { CallEndpointCompat.TYPE_SPEAKER -> Way.LOUD; CallEndpointCompat.TYPE_EARPIECE -> Way.EAR; CallEndpointCompat.TYPE_WIRED_HEADSET -> Way.WIRE; CallEndpointCompat.TYPE_BLUETOOTH -> Way.BLUETOOTH; else -> null }

    @SuppressLint("WakelockTimeout")
    private fun stands(w: Ways) { if (over) return; out.value = w; near?.let { if (w.now == Way.EAR) it.acquire() else if (it.isHeld) it.release() } }

    fun go(to: Way) { scope.launch {
        val c = control
        if (c != null) ends.firstOrNull { way(it) == to }?.let { c.requestEndpointChange(it) }
        else if (bare != null) { @Suppress("DEPRECATION") sound.isSpeakerphoneOn = to == Way.LOUD; stands(out.value.copy(now = to)) }
    } }

    /** The person goes on after another call held it. */
    fun resume() { scope.launch { control?.setActive(); bare?.let { sound.requestAudioFocus(it) } } }

    internal fun hungUp() = on.hungUp()

    fun end() {
        if (over) return; over = true; if (now === this) now = null
        if (wakes.isHeld) wakes.release(); near?.let { if (it.isHeld) it.release() }
        bare?.let { sound.abandonAudioFocusRequest(it); @Suppress("DEPRECATION") sound.isSpeakerphoneOn = false; sound.mode = AudioManager.MODE_NORMAL }
        val c = control; control = null
        scope.launch { try { if (c != null) withTimeoutOrNull(2_000) { c.disconnect(DisconnectCause(DisconnectCause.LOCAL)) } } finally { if (now == null) CallService.stop(context); scope.cancel() } }
    }

    companion object {
        /** The one that runs. */
        @Volatile var now: PhoneCall? = null; private set
    }
}
