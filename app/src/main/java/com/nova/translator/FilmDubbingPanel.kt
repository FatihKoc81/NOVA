package com.nova.translator

import android.content.ContentValues
import android.media.AudioAttributes
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.provider.MediaStore
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.tasks.await
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.common.model.DownloadConditions
import java.util.Locale

@Composable
fun FilmDubbingPanel() {
    val context = LocalContext.current
    var status by remember { mutableStateOf("Film veya bölüm bağlantısını buraya yapıştır.") }
    var subtitleInfo by remember { mutableStateOf<SubtitleDocument?>(null) }
    var subtitleName by remember { mutableStateOf("") }
    var translatedDocument by remember { mutableStateOf<SubtitleDocument?>(null) }
    var translating by remember { mutableStateOf(false) }
    var translatingProgress by remember { mutableStateOf("") }
    var exportingAudio by remember { mutableStateOf(false) }
    var audioProgress by remember { mutableStateOf("") }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    var ttsReady by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val engine = TextToSpeech(context) { initStatus ->
            val languageStatus = if (initStatus == TextToSpeech.SUCCESS) {
                tts?.setLanguage(Locale("tr", "TR")) ?: TextToSpeech.LANG_MISSING_DATA
            } else TextToSpeech.LANG_MISSING_DATA
            ttsReady = initStatus == TextToSpeech.SUCCESS &&
                languageStatus != TextToSpeech.LANG_MISSING_DATA &&
                languageStatus != TextToSpeech.LANG_NOT_SUPPORTED
        }
        tts = engine
        onDispose { runCatching { engine.stop(); engine.shutdown() }; tts = null }
    }
    val scope = rememberCoroutineScope()
    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        if (picked != null) scope.launch {
            status = "Altyazı okunuyor…"
            val parsed = withContext(Dispatchers.IO) {
                runCatching {
                    val content = context.contentResolver.openInputStream(picked)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: error("Dosya açılamadı.")
                    SubtitleParser.parse(content)
                }
            }
            parsed.onSuccess { doc ->
                subtitleInfo = doc
                translatedDocument = null
                subtitleName = picked.lastPathSegment?.substringAfterLast('/') ?: "Altyazı"
                status = "${doc.cues.size} zaman kodlu konuşma satırı bulundu. Film süresi: ${formatSubtitleTime(doc.durationMs)}. Seslendirme henüz yapılmadı."
            }.onFailure { status = it.localizedMessage ?: "Altyazı okunamadı." }
        }
    }

    Column(Modifier.fillMaxWidth().background(Color(0xCC111D34), RoundedCornerShape(20.dp))
        .border(1.dp, Color(0x6655D9FF), RoundedCornerShape(16.dp)).padding(9.dp)) {
        Text("NOVA FİLM DUBLAJI", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(5.dp))
        Text("Film bağlantısını ekle veya zaman kodlu altyazını içe aktar.", color = Color(0xFFB6C4DE), fontSize = 12.sp)
        Spacer(Modifier.height(5.dp))
        OutlinedButton(
            onClick = { subtitlePicker.launch(arrayOf("text/*", "application/x-subrip", "application/octet-stream")) },
            modifier = Modifier.fillMaxWidth().height(38.dp),
            contentPadding = PaddingValues(2.dp)
        ) { Text("＋  SRT / VTT ALTYAZI İÇE AKTAR", color = Color(0xFF55D9FF), fontSize = 11.sp) }
        subtitleInfo?.let { doc ->
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (!translating) scope.launch {
                            translating = true
                            translatingProgress = "Türkçe çeviri modeli hazırlanıyor…"
                            val translator = Translation.getClient(
                                TranslatorOptions.Builder()
                                    .setSourceLanguage(TranslateLanguage.ENGLISH)
                                    .setTargetLanguage(TranslateLanguage.TURKISH)
                                    .build()
                            )
                            try {
                                translator.downloadModelIfNeeded(DownloadConditions.Builder().requireWifi().build()).await()
                                val converted = mutableListOf<SubtitleCue>()
                                doc.cues.forEachIndexed { index, cue ->
                                    translatingProgress = "Çevriliyor: ${index + 1}/${doc.cues.size}"
                                    val translated = translator.translate(cue.text).await()
                                    converted += cue.copy(text = translated)
                                }
                                translatedDocument = SubtitleDocument(converted, "SRT")
                                status = "${converted.size} altyazı satırı cihaz üzerinde Türkçeye çevrildi."
                            } catch (e: Exception) {
                                status = "Ücretsiz çeviri başarısız: ${e.localizedMessage ?: "Model indirilemedi"}"
                            } finally {
                                translator.close()
                                translating = false
                                translatingProgress = ""
                            }
                        }
                    },
                    enabled = !translating,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF17658A))
                ) { Text(if (translating) "ÇEVRİLİYOR…" else "ÜCRETSİZ TÜRKÇEYE ÇEVİR", fontSize = 10.sp) }
                OutlinedButton(
                    onClick = {
                        val translated = translatedDocument ?: return@OutlinedButton
                        val text = translated.cues.joinToString("\n\n") { cue ->
                            "${cue.index}\n${subtitleTimestamp(cue.startMs)} --> ${subtitleTimestamp(cue.endMs)}\n${cue.text}"
                        }
                        runCatching {
                            val values = ContentValues().apply {
                                put(MediaStore.MediaColumns.DISPLAY_NAME, "NOVA_Turkce_Altyazi.srt")
                                put(MediaStore.MediaColumns.MIME_TYPE, "application/x-subrip")
                                if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/NOVA")
                            }
                            val outUri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                                ?: error("Dosya oluşturulamadı.")
                            context.contentResolver.openOutputStream(outUri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(text) }
                                ?: error("Dosya yazılamadı.")
                            status = "Türkçe altyazı Downloads/NOVA klasörüne kaydedildi."
                        }.onFailure { status = it.localizedMessage ?: "Altyazı kaydedilemedi." }
                    },
                    enabled = translatedDocument != null,
                    modifier = Modifier.weight(1f)
                ) { Text("SRT KAYDET", color = Color(0xFF55D9FF), fontSize = 10.sp) }
            }
            translatedDocument?.let { translated ->
                Spacer(Modifier.height(8.dp))
                Text("TÜRKÇE SESLENDİRME", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("${translated.cues.size} çevrilmiş satır hazır. Zaman kodlarına göre ayrı WAV ses izi oluşturabilirsin.",
                    color = Color(0xFF8F9DB6), fontSize = 10.sp)
                Button(
                    onClick = {
                        if (!exportingAudio) scope.launch {
                            exportingAudio = true
                            audioProgress = "Zamanlı Türkçe ses hazırlanıyor…"
                            try {
                                status = TimedVoiceTrack.export(context, tts ?: error("Türkçe TTS hazır değil."), translated) { done, total ->
                                    audioProgress = "Ses oluşturuluyor: $done/$total"
                                }
                            } catch (e: Exception) {
                                status = "Ses dosyası üretilemedi: ${e.localizedMessage ?: "TTS hatası"}"
                            } finally {
                                exportingAudio = false
                                audioProgress = ""
                            }
                        }
                    },
                    enabled = !exportingAudio && ttsReady,
                    modifier = Modifier.fillMaxWidth().height(40.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF17658A))
                ) { Text(if (exportingAudio) "SES DOSYASI OLUŞTURULUYOR…" else "ZAMANLI TÜRKÇE SES DOSYASI OLUŞTUR (WAV)", fontSize = 10.sp) }
                if (exportingAudio) Text(audioProgress, color = Color(0xFF55D9FF), fontSize = 10.sp)
                OutlinedButton(
                    onClick = {
                        val allText = translated.cues.joinToString(" ") { it.text }
                        val chunks = allText.chunked(2500)
                        tts?.stop()
                        chunks.forEachIndexed { index, part ->
                            tts?.speak(part, if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, Bundle(), "nova_tr_$index")
                        }
                        status = if (ttsReady) "Türkçe seslendirme cihazdan başlatıldı." else "Cihazda Türkçe TTS sesi yüklü olmayabilir."
                    },
                    enabled = translatedDocument != null,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("▶  TÜRKÇE SESLENDİRMEYİ DİNLE", color = Color(0xFF55D9FF)) }
            }
            if (translating) Text(translatingProgress, color = Color(0xFF55D9FF), fontSize = 10.sp)
        }
        subtitleInfo?.let { doc ->
            Spacer(Modifier.height(8.dp))
            Text("ALTYAZI: $subtitleName", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text("${doc.cues.size} satır • ${doc.format} • ${formatSubtitleTime(doc.durationMs)}", color = Color(0xFF55D9FF), fontSize = 11.sp)
            doc.cues.take(3).forEach { cue ->
                Text("${formatSubtitleTime(cue.startMs)}  ${cue.speakerLabel?.let { "[$it] " } ?: ""}${cue.text}",
                    color = Color(0xFFB6C4DE), fontSize = 10.sp, maxLines = 2)
            }
            if (doc.cues.size > 3) Text("… ve ${doc.cues.size - 3} satır daha", color = Color(0xFF8F9DB6), fontSize = 10.sp)
        }
        Spacer(Modifier.height(9.dp))
        Text(status, color = Color(0xFFB6C4DE), fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        Text("Bağlantı kontrolü film sesini veya altyazısını NOVA'ya vermez. DRM koruması aşılmaz. Bu sürüm altyazı zaman çizelgesini okuyabilir; çeviri, karakter sesleri, dış oynatıcı takibi ve TV ses karışımı henüz tamamlanmadı.",
            color = Color(0xFF8F9DB6), fontSize = 10.sp)
    }
}

private fun subtitleTimestamp(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val h = safe / 3_600_000
    val m = (safe % 3_600_000) / 60_000
    val s = (safe % 60_000) / 1000
    val milli = safe % 1000
    return String.format("%02d:%02d:%02d,%03d", h, m, s, milli)
}

private fun formatSubtitleTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000
    return String.format("%02d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60)
}

