package com.nova.translator

import android.content.Intent
import android.provider.Settings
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI

@Composable
fun FilmDubbingPanel() {
    val context = LocalContext.current
    var filmUrl by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Film veya bölüm bağlantısını buraya yapıştır.") }
    var checking by remember { mutableStateOf(false) }
    var subtitleInfo by remember { mutableStateOf<SubtitleDocument?>(null) }
    var subtitleName by remember { mutableStateOf("") }
    var playbackSnapshot by remember { mutableStateOf<ExternalPlaybackSnapshot?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            playbackSnapshot = PlaybackSessionListener.currentPlayback()
            delay(1000)
        }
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
                subtitleName = picked.lastPathSegment?.substringAfterLast('/') ?: "Altyazı"
                status = "${doc.cues.size} zaman kodlu konuşma satırı bulundu. Film süresi: ${formatSubtitleTime(doc.durationMs)}. Seslendirme henüz yapılmadı."
            }.onFailure { status = it.localizedMessage ?: "Altyazı okunamadı." }
        }
    }

    Column(Modifier.fillMaxWidth().background(Color(0xCC111D34), RoundedCornerShape(20.dp))
        .border(1.dp, Color(0x6655D9FF), RoundedCornerShape(20.dp)).padding(16.dp)) {
        Text("NOVA FİLM DUBLAJI", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(5.dp))
        Text("Film bağlantısını ekle veya zaman kodlu altyazını içe aktar.", color = Color(0xFFB6C4DE), fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(value = filmUrl, onValueChange = { filmUrl = it },
            modifier = Modifier.fillMaxWidth(), placeholder = { Text("Film bağlantısını yapıştır") }, singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                focusedBorderColor = Color(0xFF55D9FF), unfocusedBorderColor = Color(0x6655D9FF), cursorColor = Color(0xFF55D9FF)))
        Spacer(Modifier.height(9.dp))
        Button(onClick = {
            if (!checking) {
                checking = true; status = "Bağlantı kontrol ediliyor…"
                scope.launch { status = inspectFilmLink(filmUrl); checking = false }
            }
        }, enabled = !checking && filmUrl.isNotBlank(), modifier = Modifier.fillMaxWidth().height(46.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF17658A))) {
            Text(if (checking) "KONTROL EDİLİYOR…" else "FİLM BAĞLANTISINI KONTROL ET", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(9.dp))
        OutlinedButton(onClick = { subtitlePicker.launch(arrayOf("text/*", "application/x-subrip", "application/octet-stream")) },
            modifier = Modifier.fillMaxWidth()) { Text("＋  SRT / VTT ALTYAZI İÇE AKTAR", color = Color(0xFF55D9FF)) }
        Spacer(Modifier.height(6.dp))
        OutlinedButton(
            onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
            modifier = Modifier.fillMaxWidth()
        ) { Text("DIŞ OYNATICI SENKRON İZNİNİ AÇ", color = Color(0xFF55D9FF)) }
        Text(
            if (PlaybackSessionListener.hasNotificationAccess(context)) "Oynatıcı izni açık. NOVA, desteklenen uygulamaların MediaSession zaman bilgisini okuyabilir."
            else "Otomatik senkron için Android bildirim erişiminden NOVA'ya izin vermen gerekir. Bu izin ses kaydı yapmaz.",
            color = Color(0xFF8F9DB6), fontSize = 10.sp
        )
        playbackSnapshot?.let { playback ->
            Text(
                "Oynatıcı: ${playback.title} • ${formatSubtitleTime(playback.positionMs)} / ${formatSubtitleTime(playback.durationMs)} • ${if (playback.isPlaying) "Oynuyor" else "Duraklatıldı"}",
                color = Color(0xFF55D9FF), fontSize = 11.sp
            )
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
        Text("Netflix/HBO bağlantısı tek başına film sesini veya altyazısını NOVA'ya vermez. DRM koruması aşılmaz. Bu sürüm altyazı zaman çizelgesini okuyabilir; çeviri, karakter sesleri, dış oynatıcı takibi ve TV ses karışımı henüz tamamlanmadı.",
            color = Color(0xFF8F9DB6), fontSize = 10.sp)
    }
}

private fun formatSubtitleTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000
    return String.format("%02d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60)
}

private suspend fun inspectFilmLink(raw: String): String = withContext(Dispatchers.IO) {
    val parsed = runCatching { URI(raw.trim()) }.getOrNull() ?: return@withContext "Geçerli bir bağlantı girin."
    if (parsed.scheme !in listOf("http", "https") || parsed.host.isNullOrBlank())
        return@withContext "Bağlantı http:// veya https:// ile başlamalı."
    val host = parsed.host.lowercase()
    val platform = when {
        host.contains("netflix.com") -> "Netflix"
        host.contains("hbomax.com") || host.contains("max.com") -> "HBO Max"
        host.contains("youtube.com") || host == "youtu.be" -> "YouTube"
        host.contains("disneyplus.com") -> "Disney+"
        else -> host
    }
    if (platform in setOf("Netflix", "HBO Max", "YouTube", "Disney+"))
        return@withContext "$platform bağlantısı tanındı. Bu bağlantı tek başına film sesini/altyazısını NOVA'ya vermez."
    val connection = runCatching {
        (java.net.URL(raw.trim()).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"; connectTimeout = 7000; readTimeout = 7000
            instanceFollowRedirects = true; setRequestProperty("User-Agent", "NOVA-Android")
        }
    }.getOrNull() ?: return@withContext "Bağlantı açılamadı."
    try {
        val code = connection.responseCode; val type = connection.contentType.orEmpty(); val path = parsed.path.lowercase()
        val subtitle = path.endsWith(".srt") || path.endsWith(".vtt")
        val media = type.startsWith("video/") || type.startsWith("audio/") ||
            listOf(".mp4", ".mkv", ".webm", ".mp3", ".m4a").any { path.endsWith(it) }
        when {
            code !in 200..299 -> "Kaynak yanıtı: $code. İçeriğe erişim doğrulanamadı."
            subtitle -> "Altyazı bağlantısı bulundu ($type)."
            media -> "Doğrudan medya bağlantısı algılandı ($type)."
            else -> "Bağlantı açılıyor ancak video, ses veya altyazı olduğu doğrulanamadı."
        }
    } catch (e: Exception) { "Bağlantı kontrol edilemedi: ${e.localizedMessage ?: "ağ hatası"}" }
    finally { connection.disconnect() }
}
