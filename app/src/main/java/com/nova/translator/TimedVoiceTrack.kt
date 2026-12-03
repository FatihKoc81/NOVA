package com.nova.translator

import android.content.ContentValues
import android.content.Context
import android.media.MediaStore
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Builds a timestamp-aligned PCM WAV voice track from translated subtitle cues.
 * This creates a separate voice track; it does not mux audio into the source video.
 */
object TimedVoiceTrack {
    suspend fun export(
        context: Context,
        engine: TextToSpeech,
        document: SubtitleDocument,
        onProgress: (Int, Int) -> Unit
    ): String = withContext(Dispatchers.IO) {
        require(document.cues.isNotEmpty()) { "Çevrilmiş altyazı boş." }
        val workDir = File(context.cacheDir, "nova-voice-track").apply {
            deleteRecursively()
            mkdirs()
        }
        val clips = mutableListOf<Clip>()
        try {
            document.cues.forEachIndexed { index, cue ->
                val file = File(workDir, "cue-$index.wav")
                synthesize(engine, cue.text, file)
                clips += readClip(file, cue.startMs)
                withContext(Dispatchers.Main) { onProgress(index + 1, document.cues.size) }
            }
            val first = clips.first()
            require(clips.all { it.sampleRate == first.sampleRate && it.channels == first.channels && it.bitsPerSample == 16 }) {
                "Cihazın TTS motoru uyumsuz ses biçimi üretti."
            }
            val durationMs = maxOf(document.durationMs, clips.maxOf { it.startMs + it.durationMs })
            val totalSamples = (durationMs * first.sampleRate / 1000L).coerceAtLeast(1L)
            val pcmBytes = totalSamples * first.channels * 2L
            val temp = File(workDir, "turkish-voice.wav")
            RandomAccessFile(temp, "rw").use { out ->
                writeWavHeader(out, pcmBytes, first.sampleRate, first.channels)
                out.setLength(44L + pcmBytes)
                clips.forEach { clip ->
                    val offsetSamples = clip.startMs * first.sampleRate / 1000L
                    val offsetBytes = 44L + offsetSamples * first.channels * 2L
                    val source = clip.pcm
                    val frameBytes = first.channels * 2
                    var position = 0
                    val buffer = ByteArray(16 * 1024)
                    while (position < source.size) {
                        val count = minOf(buffer.size, source.size - position)
                        out.seek(offsetBytes + position)
                        out.readFully(buffer, 0, count)
                        for (i in 0 until count step 2) {
                            val old = (buffer[i].toInt() and 0xff) or (buffer[i + 1].toInt() shl 8)
                            val oldSigned = if (old > 32767) old - 65536 else old
                            val incoming = (source[position + i].toInt() and 0xff) or (source[position + i + 1].toInt() shl 8)
                            val incomingSigned = if (incoming > 32767) incoming - 65536 else incoming
                            val mixed = (oldSigned + incomingSigned).coerceIn(-32768, 32767)
                            buffer[i] = mixed.toByte()
                            buffer[i + 1] = (mixed shr 8).toByte()
                        }
                        out.seek(offsetBytes + position)
                        out.write(buffer, 0, count)
                        position += count
                    }
                }
                out.seek(0)
                writeWavHeader(out, pcmBytes, first.sampleRate, first.channels)
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "NOVA_Turkce_Seslendirme.wav")
                put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
                if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/NOVA")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Ses dosyası oluşturulamadı.")
            context.contentResolver.openOutputStream(uri)?.use { output -> temp.inputStream().use { it.copyTo(output) } }
                ?: error("Ses dosyası kaydedilemedi.")
            "Türkçe zamanlı ses dosyası Downloads/NOVA/NOVA_Turkce_Seslendirme.wav konumuna kaydedildi."
        } finally {
            workDir.deleteRecursively()
        }
    }

    private suspend fun synthesize(engine: TextToSpeech, text: String, file: File) =
        suspendCancellableCoroutine<Unit> { continuation ->
            val id = "nova-${System.nanoTime()}"
            val finished = AtomicBoolean(false)
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == id && finished.compareAndSet(false, true) && continuation.isActive) continuation.resume(Unit)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == id && finished.compareAndSet(false, true) && continuation.isActive)
                        continuation.resumeWithException(IllegalStateException("TTS ses üretimi başarısız."))
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == id && finished.compareAndSet(false, true) && continuation.isActive)
                        continuation.resumeWithException(IllegalStateException("TTS hata kodu: $errorCode"))
                }
            })
            val result = engine.synthesizeToFile(text, Bundle(), file, id)
            if (result != TextToSpeech.SUCCESS && finished.compareAndSet(false, true) && continuation.isActive)
                continuation.resumeWithException(IllegalStateException("TTS dosya üretimini başlatamadı."))
            continuation.invokeOnCancellation { runCatching { engine.stop() } }
        }

    private data class Clip(
        val startMs: Long, val durationMs: Long, val sampleRate: Int,
        val channels: Int, val bitsPerSample: Int, val pcm: ByteArray
    )

    private fun readClip(file: File, startMs: Long): Clip {
        val bytes = file.readBytes()
        require(bytes.size > 44 && String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE") {
            "TTS WAV çıktısı okunamadı."
        }
        val view = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var channels = 1
        var sampleRate = 22050
        var bits = 16
        var dataOffset = -1
        var dataSize = 0
        var p = 12
        while (p + 8 <= bytes.size) {
            val id = String(bytes, p, 4)
            val size = view.getInt(p + 4).coerceAtLeast(0)
            val body = p + 8
            if (body + size > bytes.size) break
            when (id) {
                "fmt " -> {
                    val format = view.getShort(body).toInt() and 0xffff
                    require(format == 1) { "TTS PCM WAV yerine desteklenmeyen biçim üretti." }
                    channels = view.getShort(body + 2).toInt() and 0xffff
                    sampleRate = view.getInt(body + 4)
                    bits = view.getShort(body + 14).toInt() and 0xffff
                }
                "data" -> { dataOffset = body; dataSize = size; break }
            }
            p = body + size + (size and 1)
        }
        require(dataOffset >= 0 && bits == 16 && dataSize > 0) { "TTS WAV PCM verisi bulunamadı." }
        val pcm = bytes.copyOfRange(dataOffset, dataOffset + dataSize)
        val bytesPerSecond = sampleRate.toLong() * channels * 2L
        return Clip(startMs, pcm.size * 1000L / bytesPerSecond, sampleRate, channels, bits, pcm)
    }

    private fun writeWavHeader(out: RandomAccessFile, dataSize: Long, sampleRate: Int, channels: Int) {
        val byteRate = sampleRate * channels * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt((36L + dataSize).coerceAtMost(0xffffffffL).toInt())
        header.put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16); header.putShort(1); header.putShort(channels.toShort())
        header.putInt(sampleRate); header.putInt(byteRate); header.putShort((channels * 2).toShort())
        header.putShort(16); header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize.coerceAtMost(0xffffffffL).toInt())
        out.write(header.array())
    }
}
