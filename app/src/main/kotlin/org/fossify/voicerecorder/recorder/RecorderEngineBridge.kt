package org.fossify.voicerecorder.recorder

import android.media.MediaRecorder
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import kotlin.math.sqrt

class RecorderEngineBridge(
    private val sampleRate: Int = 44100,
    private val channels: Int = 1
) {
    private val recorder = GainAudioRecorder(sampleRate = sampleRate)
    @Volatile private var isRecording = false
    private var worker: Thread? = null

    var gainFactor: Float
        get() = recorder.gainFactor
        set(value) { recorder.gainFactor = value.coerceIn(0.1f, 4.0f) }

    var skipSilence: Boolean = false
    var silenceRmsThreshold: Double = 250.0 // اضبطها حسب الضوضاء المحيطة

    fun startToWav(
        outputFile: File,
        audioSource: Int = MediaRecorder.AudioSource.MIC,
        disableAgc: Boolean = true,
        onError: (String) -> Unit = {}
    ): Boolean {
        if (isRecording) return false
        outputFile.parentFile?.mkdirs()

        if (!recorder.start(audioSource = audioSource, disableAgc = disableAgc)) {
            onError("AudioRecord init failed")
            return false
        }

        isRecording = true
        worker = Thread({
            val buffer = ShortArray(2048)
            val byteBuffer = ByteArray(buffer.size * 2)
            var pcmBytesWritten = 0L

            try {
                FileOutputStream(outputFile).use { out ->
                    out.write(ByteArray(44)) // حجز رأس WAV

                    while (isRecording) {
                        val read = recorder.readGainAdjusted(buffer, 0, buffer.size)
                        if (read <= 0) continue

                        if (skipSilence && computeRms(buffer, read) < silenceRmsThreshold) {
                            continue
                        }

                        var idx = 0
                        for (i in 0 until read) {
                            val s = buffer[i].toInt()
                            byteBuffer[idx++] = (s and 0xFF).toByte()
                            byteBuffer[idx++] = ((s ushr 8) and 0xFF).toByte()
                        }
                        out.write(byteBuffer, 0, idx)
                        pcmBytesWritten += idx
                    }
                }
                writeWavHeader(outputFile, pcmBytesWritten, sampleRate, channels, 16)
            } catch (e: Exception) {
                onError(e.message ?: "Recording error")
            } finally {
                recorder.stop()
                isRecording = false
            }
        }, "SridiRecorderWorker").apply { start() }

        return true
    }

    fun stop() {
        isRecording = false
        worker?.join(1500)
        worker = null
    }

    private fun computeRms(samples: ShortArray, count: Int): Double {
        var sum = 0.0
        for (i in 0 until count) {
            val v = samples[i].toDouble()
            sum += v * v
        }
        return sqrt(sum / count)
    }

    private fun writeWavHeader(
        file: File,
        pcmDataSize: Long,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ) {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val totalDataLen = pcmDataSize + 36

        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.writeBytes("RIFF")
            raf.writeIntLE(totalDataLen.toInt())
            raf.writeBytes("WAVE")
            raf.writeBytes("fmt ")
            raf.writeIntLE(16)
            raf.writeShortLE(1) // PCM
            raf.writeShortLE(channels)
            raf.writeIntLE(sampleRate)
            raf.writeIntLE(byteRate)
            raf.writeShortLE(blockAlign)
            raf.writeShortLE(bitsPerSample)
            raf.writeBytes("data")
            raf.writeIntLE(pcmDataSize.toInt())
        }
    }

    private fun RandomAccessFile.writeIntLE(value: Int) {
        write(value and 0xFF)
        write((value ushr 8) and 0xFF)
        write((value ushr 16) and 0xFF)
        write((value ushr 24) and 0xFF)
    }

    private fun RandomAccessFile.writeShortLE(value: Int) {
        write(value and 0xFF)
        write((value ushr 8) and 0xFF)
    }
}
