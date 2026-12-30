package im.savy.app.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Process
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.concurrent.thread

class AndroidMicrophone(private val context: Context) : Microphone {
    private val sound = context.getSystemService(AudioManager::class.java)
    private var now: Taken? = null

    override suspend fun open(talks: Boolean, to: Ear): String = withContext(Dispatchers.IO) {
        when {
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED -> "denied"
            !context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE) -> "none"
            else -> synchronized(this@AndroidMicrophone) { now?.end(); now = null; val one = runCatching { Taken(talks, to) }.onFailure { Log.w("SavyVoice", "no microphone: ${it.javaClass.simpleName}") }.getOrNull(); now = one; if (one == null) "other" else "" }
        }
    }

    override fun close(of: Ear) { synchronized(this) { if (now?.to === of) { now?.end(); now = null } } }

    @SuppressLint("MissingPermission")
    private inner class Taken(talks: Boolean, val to: Ear) {
        // Android knows who asked by this object: one for each, or the one before would give back what is ours.
        private val own = object : AudioManager.OnAudioFocusChangeListener { override fun onAudioFocusChange(change: Int) {} }
        // Music and videos rest while somebody speaks into the phone.
        private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setOnAudioFocusChangeListener(own).build()
        private val record = AudioRecord.Builder().setAudioSource(if (talks) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(VoiceLine.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
            .setBufferSizeInBytes(maxOf(AudioRecord.getMinBufferSize(VoiceLine.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), VoiceLine.FRAME_BYTES * 12)).build()
        /** Of a talk the voice out of the speaker is taken out of what is heard; its sound is the call's own matter ([PhoneCall]). */
        private val echo = if (talks) runCatching { AcousticEchoCanceler.create(record.audioSessionId)?.apply { enabled = true } }.getOrNull() else null
        private val alone = !talks
        @Volatile private var over = false
        @Volatile private var silenced = false
        /** A call from outside or another app has it: Android then gives us silence and says so here alone. */
        private val watch = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(all: List<AudioRecordingConfiguration>) {
                val mine = all.firstOrNull { it.clientAudioSessionId == record.audioSessionId } ?: return
                if (over || mine.isClientSilenced == silenced) return
                silenced = !silenced; if (silenced) to.away() else to.back()
            }
        }

        init {
            try { record.startRecording(); check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) } catch (e: Exception) { record.release(); throw e }
            if (alone) sound.requestAudioFocus(focus); record.registerAudioRecordingCallback(context.mainExecutor, watch)
            thread(name = "savy-microphone") {
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                while (!over) {
                    val frame = ByteArray(VoiceLine.FRAME_BYTES); var at = 0
                    while (at < frame.size && !over) { val n = record.read(frame, at, frame.size - at); if (n <= 0) { if (!over) { over = true; to.gone() }; break }; at += n }
                    if (!over && !silenced) to.frame(frame)
                }
                record.unregisterAudioRecordingCallback(watch); runCatching { record.stop() }; echo?.release(); record.release(); if (alone) sound.abandonAudioFocusRequest(focus)
            }
        }

        fun end() { over = true }
    }
}
