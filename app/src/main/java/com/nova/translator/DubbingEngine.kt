package com.nova.translator

import android.content.ContentValues
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

object DubbingEngine {
    suspend fun createTurkishDub(
        context: Context,
        source: Uri,
        apiKey: String,
        progress: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        require(apiKey.startsWith("sk-") && apiKey.length > 20) { "OpenAI API anahtarı geçerli görünmüyor." }
        progress("Medya hazırlanıyor…")
        val input = copyOrExtractAudio(context, source)
        try {
            require(input.length() <= 24L * 1024L * 1024L) {
                "Ses dosyası 24 MB sınırını aşıyor. Daha kısa veya küçük bir dosya seçin."
            }
            progress("Konuşma yazıya çevriliyor…")
            val transcript = transcribe(input, apiKey)
            require(transcript.isNotBlank()) { "Dosyada anlaşılabilir konuşma bulunamadı." }
            progress("Türkçeye çevriliyor…")
            val translated = translate(transcript, apiKey)
            require(translated.isNotBlank()) { "Çeviri boş döndü." }
            progress("Türkçe dublaj sesi oluşturuluyor…")
            val mp3 = synthesize(translated, apiKey)
            progress("Dublaj dosyası kaydediliyor…")
            val name = "NOVA_Dublaj_${System.currentTimeMillis()}.mp3"
            val uri = saveToDownloads(context, name, mp3)
            "Dublaj hazır: Downloads/NOVA/$name\n\nNot: Bu ilk sürüm çevrilmiş ses dosyası üretir. Videoya otomatik yerleştirme ve dudak/sahne senkronu sonraki aşamadır."
        } finally {
            input.delete()
        }
    }

    private fun copyOrExtractAudio(context: Context, uri: Uri): File {
        val mime = context.contentResolver.getType(uri).orEmpty()
        val originalName = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0).orEmpty() else ""
        }.orEmpty()
        val extension = originalName.substringAfterLast('.', "m4a").lowercase().takeIf { it.matches(Regex("[a-z0-9]{2,5}")) } ?: "m4a"
        val file = File(context.cacheDir, "nova_input_${UUID.randomUUID()}.${if (mime.startsWith("video/")) "m4a" else extension}")
        if (mime.startsWith("video/")) {
            extractAudio(context, uri, file)
        } else {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(file).use { output -> input.copyTo(output) }
            } ?: error("Dosya okunamadı.")
        }
        require(file.exists() && file.length() > 0) { "Dosyadan ses alınamadı." }
        return file
    }

    private fun extractAudio(context: Context, uri: Uri, output: File) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    audioTrack = i; format = f; break
                }
            }
            require(audioTrack >= 0 && format != null) { "Videoda ses kanalı bulunamadı." }
            extractor.selectTrack(audioTrack)
            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outTrack = muxer.addTrack(format!!)
            muxer.start()
            val buffer = java.nio.ByteBuffer.allocate(1024 * 1024)
            val info = android.media.MediaCodec.BufferInfo()
            while (true) {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = extractor.sampleTime
                info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0)
                    android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                muxer.writeSampleData(outTrack, buffer, info)
                extractor.advance()
            }
            muxer.stop()
        } finally {
            runCatching { extractor.release() }
            runCatching { muxer?.release() }
        }
    }

    private fun transcribe(file: File, key: String): String {
        val boundary = "----NOVA${UUID.randomUUID()}"
        val c = (URL("https://api.openai.com/v1/audio/transcriptions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true
            connectTimeout = 30000; readTimeout = 180000
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }
        try {
            c.outputStream.use { out ->
                fun field(name: String, value: String) {
                    out.write("--$boundary\r\n".toByteArray())
                    out.write("Content-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
                }
                field("model", "whisper-1")
                field("response_format", "json")
                out.write("--$boundary\r\n".toByteArray())
                out.write("Content-Disposition: form-data; name=\"file\"; filename=\"audio.${file.extension}\"\r\n".toByteArray())
                val audioMime = when (file.extension.lowercase()) {
                    "mp3", "mpeg", "mpga" -> "audio/mpeg"
                    "wav" -> "audio/wav"
                    "webm" -> "audio/webm"
                    "mp4", "m4a" -> "audio/mp4"
                    else -> "application/octet-stream"
                }
                out.write("Content-Type: $audioMime\r\n\r\n".toByteArray())
                file.inputStream().use { it.copyTo(out) }
                out.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
            if (code !in 200..299) throw IllegalStateException(apiError(body, code))
            return JSONObject(body).optString("text")
        } finally { c.disconnect() }
    }

    private fun translate(text: String, key: String): String {
        val payload = JSONObject()
            .put("model", "gpt-4o-mini")
            .put("temperature", 0.2)
            .put("messages", org.json.JSONArray().put(JSONObject()
                .put("role", "system")
                .put("content", "Sen profesyonel bir dublaj çevirmenisin. Verilen konuşmayı doğal, akıcı ve konuşma diline uygun Türkçeye çevir. Anlamı koru. Açıklama, başlık veya not ekleme; yalnızca dublaj metnini döndür."))
                .put(JSONObject().put("role", "user").put("content", text)))
        val body = postJson("https://api.openai.com/v1/chat/completions", key, payload.toString())
        return JSONObject(body).getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content").trim()
    }

    private fun synthesize(text: String, key: String): ByteArray {
        val pieces = text.chunked(3500)
        val output = java.io.ByteArrayOutputStream()
        for (piece in pieces) {
            val payload = JSONObject().put("model", "gpt-4o-mini-tts")
                .put("voice", "alloy").put("input", piece)
                .put("instructions", "Speak Turkish naturally, clearly and with a professional dubbing delivery.")
                .put("response_format", "mp3")
            val c = (URL("https://api.openai.com/v1/audio/speech").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true; connectTimeout = 30000; readTimeout = 180000
                setRequestProperty("Authorization", "Bearer $key")
                setRequestProperty("Content-Type", "application/json")
            }
            try {
                c.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = c.responseCode
                if (code !in 200..299) {
                    val error = c.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    throw IllegalStateException(apiError(error, code))
                }
                c.inputStream.use { it.copyTo(output) }
            } finally { c.disconnect() }
        }
        return output.toByteArray()
    }

    private fun postJson(url: String, key: String, body: String): String {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 30000; readTimeout = 180000
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val response = (if (code in 200..299) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
            if (code !in 200..299) throw IllegalStateException(apiError(response, code))
            return response
        } finally { c.disconnect() }
    }

    private fun apiError(body: String, code: Int): String {
        val message = runCatching { JSONObject(body).getJSONObject("error").optString("message") }.getOrNull()
        return "OpenAI API hatası ($code): ${message ?: body.take(300)}"
    }

    private fun saveToDownloads(context: Context, name: String, bytes: ByteArray): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/mpeg")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/NOVA")
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("İndirme klasörüne kayıt açılamadı.")
        try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("Dublaj dosyası yazılamadı.")
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }
}
