package im.savy.app.calls

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log
import im.savy.app.voice.PhoneCall
import im.savy.app.voice.Way
import im.savy.app.voice.Ways
import io.livekit.android.AudioOptions
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.RoomOptions
import io.livekit.android.audio.NoAudioHandler
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.track.LocalAudioTrack
import io.livekit.android.room.track.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import livekit.org.webrtc.AudioTrackSink
import livekit.org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer

/** The sound of a call between people over LiveKit's own library. Where it comes out, and that the phone knows of the call, is [PhoneCall]'s. */
class LiveKitMedia(private val context: Context) : Media {
    private val out = MutableStateFlow(Ways())
    override val ways: StateFlow<Ways> = out
    @Volatile private var now: One? = null

    override suspend fun open(name: String, answers: Boolean, loud: Boolean, to: Hears): Boolean {
        val one = One(to); val call = PhoneCall(context, name, loud, answers, one); one.call = call
        if (!call.begin()) return false
        now?.end(); now = one; one.scope.launch { call.ways.collect { out.value = it } }
        return true
    }
    override suspend fun connect(url: String, token: String, muted: Boolean): String = now?.connect(url, token, muted) ?: "no"
    override fun mute(on: Boolean) { now?.mute(on) }
    override suspend fun revive(): Boolean = now?.revive() ?: false
    override fun cut() { now?.cut() }
    override fun resume() { now?.call?.resume() }
    override fun go(way: Way) { now?.call?.go(way) }
    override fun sound(which: Signal) { now?.tone(which) }
    override fun close(of: Hears) { now?.takeIf { it.to === of }?.let { now = null; it.end(); out.value = Ways() } }

    private inner class One(val to: Hears) : PhoneCall.On, AudioTrackSink {
        lateinit var call: PhoneCall
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        @Volatile private var room: Room? = null
        private var slower: Slower? = null; private var rate = 0
        private val tones = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 60) }.getOrNull()

        override fun held(on: Boolean) { room?.setSpeakerMute(on); to.held(on) }
        override fun hungUp() = to.hungUp()
        override fun muted(on: Boolean) = to.muted(on)

        /** What the person wants last; one change at a time, or a quick press after another would end the wrong way round. */
        @Volatile private var shut = false
        private val turns = Mutex()

        suspend fun connect(url: String, token: String, muted: Boolean): String {
            if (room == null && !asked) shut = muted
            cut()
            val r = try { LiveKit.create(context, RoomOptions(), LiveKitOverrides(audioOptions = AudioOptions(audioHandler = NoAudioHandler(), javaAudioDeviceModuleCustomizer = { it.setAudioRecordErrorCallback(wrong) }))) }
                catch (e: Exception) { Log.w(TAG, "no media: ${e.javaClass.simpleName}"); return "no" }
            room = r; scope.launch { r.events.collect { if (room === r) heard(r, it) } }
            return try {
                r.connect(url, token); if (room !== r) return "no"
                val sent = send(r); if (room !== r) return "no"
                mutes(r); if (sent) "" else "mic"
            } catch (e: CancellationException) { drop(r); throw e } catch (e: Exception) { Log.w(TAG, "no line: ${e.javaClass.simpleName}"); drop(r); "no" }
        }

        /** The microphone goes to the others, and beside them to the line of words. */
        private suspend fun send(r: Room): Boolean = turns.withLock { try {
            val me = r.localParticipant; val sent = me.setMicrophoneEnabled(true)
            (me.getTrackPublication(Track.Source.MICROPHONE)?.track as? LocalAudioTrack)?.addSink(this)
            if (shut) me.setMicrophoneEnabled(false); sent
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "no microphone: ${e.javaClass.simpleName}"); false } }

        fun mute(on: Boolean) { shut = on; asked = true; val r = room ?: return; scope.launch { turns.withLock { runCatching { r.localParticipant.setMicrophoneEnabled(!shut) } } } }
        /** Muted or not was said since the call began: older words of it do not count. */
        @Volatile private var asked = false

        suspend fun revive(): Boolean {
            val r = room ?: return false; val me = r.localParticipant
            me.getTrackPublication(Track.Source.MICROPHONE)?.track?.let { runCatching { me.unpublishTrack(it) } }
            return send(r)
        }

        override fun onData(audioData: ByteBuffer, bitsPerSample: Int, sampleRate: Int, numberOfChannels: Int, numberOfFrames: Int, absoluteCaptureTimestampMs: Long) {
            if (bitsPerSample != 16) return
            if (slower == null || rate != sampleRate) { rate = sampleRate; slower = Slower(sampleRate, to::frame) }
            val pcm = ByteArray(audioData.remaining()); audioData.get(pcm); slower?.put(pcm, numberOfChannels)
        }

        private fun heard(r: Room, e: RoomEvent) {
            when (e) {
                is RoomEvent.ActiveSpeakersChanged -> to.speaks(e.speakers.mapNotNull { it.identity?.value })
                is RoomEvent.TrackMuted, is RoomEvent.TrackUnmuted, is RoomEvent.TrackPublished, is RoomEvent.TrackUnpublished -> mutes(r)
                is RoomEvent.ParticipantConnected, is RoomEvent.ParticipantDisconnected -> { mutes(r); to.moved() }
                is RoomEvent.Reconnecting -> to.fell()
                is RoomEvent.Reconnected -> to.stands()
                is RoomEvent.Disconnected -> { drop(r); to.gone() }
                else -> {}
            }
        }
        private fun mutes(r: Room) { val (open, closed) = r.remoteParticipants.values.filter { it.trackPublications.isNotEmpty() }.partition { it.isMicrophoneEnabled }; to.mutes(closed.mapNotNull { it.identity?.value }, open.mapNotNull { it.identity?.value }) }

        private val wrong = object : JavaAudioDeviceModule.AudioRecordErrorCallback {
            override fun onWebRtcAudioRecordInitError(errorMessage: String?) = to.micGone()
            override fun onWebRtcAudioRecordStartError(errorCode: JavaAudioDeviceModule.AudioRecordStartErrorCode?, errorMessage: String?) = to.micGone()
            override fun onWebRtcAudioRecordError(errorMessage: String?) = to.micGone()
        }

        fun tone(which: Signal) { tones?.runCatching { when (which) { Signal.WAIT -> startTone(ToneGenerator.TONE_SUP_RINGTONE, 1_000); Signal.CAME -> startTone(ToneGenerator.TONE_PROP_ACK, 200); Signal.LEFT -> startTone(ToneGenerator.TONE_PROP_PROMPT, 200); Signal.LOST -> startTone(ToneGenerator.TONE_SUP_ERROR, 500) } } }

        /** Its last word to the server goes out before the library lets go of it. */
        private fun drop(r: Room) { if (room === r) room = null; runCatching { r.disconnect() }; runCatching { r.release() } }
        fun cut() { room?.let(::drop); slower = null }
        fun end() { cut(); scope.cancel(); tones?.release(); call.end() }
    }
    private companion object { const val TAG = "SavyCalls" }
}
