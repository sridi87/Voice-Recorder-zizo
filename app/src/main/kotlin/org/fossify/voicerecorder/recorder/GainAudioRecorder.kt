package org.fossify.voicerecorder.recorder

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AutomaticGainControl
import kotlin.math.roundToInt

class GainAudioRecorder(
    private val sampleRate: Int = 44100,
    private val channelConfig: Int = AudioFormat.CHANNEL_IN_MONO,
    private val audioFormat: Int = AudioFormat.ENCODING_PCM_16BIT
) {
    private var audioRecord: AudioRecord? = null
    private var agc: AutomaticGainControl? = null

    @Volatile
    var gainFactor: Float = 1.0f

    fun start(audioSource: Int = MediaRecorder.AudioSource.MIC, disableAgc: Boolean = true): Boolean {
        val minBuffer = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
        if (minBuffer <= 0) return false

        val recorder = AudioRecord(audioSource, sampleRate, channelConfig, audioFormat, minBuffer * 2)
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return false
        }

        if (disableAgc && AutomaticGainControl.isAvailable()) {
            agc = AutomaticGainControl.create(recorder.audioSessionId)?.apply {
                enabled = false
            }
        }

        recorder.startRecording()
        audioRecord = recorder
        return true
    }

    fun readGainAdjusted(buffer: ShortArray, offset: Int = 0, size: Int = buffer.size): Int {
        val recorder = audioRecord ?: return -1
        val read = recorder.read(buffer, offset, size)
        if (read <= 0) return read

        val gain = gainFactor
        if (gain != 1.0f) {
            for (i in offset until (offset + read)) {
                val amplified = (buffer[i] * gain).roundToInt()
                buffer[i] = amplified.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
        return read
    }

    fun stop() {
        agc?.release()
        agc = null
        audioRecord?.run {
            if (recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                stop()
            }
            release()
        }
        audioRecord = null
    }
}
