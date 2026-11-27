package com.nova.translator

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI

@Composable
fun FilmDubbingPanel() {
    var filmUrl by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Film veya bölüm bağlantısını buraya yapıştır.") }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        Modifier.fillMaxWidth()
            .background(Color(0xCC111D34), RoundedCornerShape(20.dp))
            .border(1.dp, Color(0x6655D9FF), RoundedCornerShape(20.dp))
            .padding(16.dp)
    ) {
        Text("NOVA FİLM DUBLAJI", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(5.dp))
        Text(
            "Filmin bağlantısını ekle. NOVA, erişilebilir kaynak ve altyazı seçeneklerini kontrol edecek.",
            color = Color(0xFFB6C4DE), fontSize = 12.sp
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = filmUrl,
            onValueChange = { filmUrl = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Film bağlantısını yapıştır") },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color(0xFF55D9FF),
                unfocusedBorderColor = Color(0x6655D9FF),
                cursorColor = Color(0xFF55D9FF)
            )
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                if (!checking) {
                    checking = true
                    status = "Bağlantı kontrol ediliyor…"
                    scope.launch {
                        status = inspectFilmLink(filmUrl)
                        checking = false
                    }
                }
            },
            enabled = !checking && filmUrl.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF17658A))
        ) {
            Text(if (checking) "KONTROL EDİLİYOR…" else "FİLM BAĞLANTISINI KONTROL ET", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        Text(status, color = Color(0xFFB6C4DE), fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            "Not: Bu ilk entegrasyon ekranıdır. Netflix/HBO gibi DRM korumalı servislerin film akışını bağlantıdan indirmez veya korumayı aşmaz. Ön analiz ve dublaj üretim hattı henüz tamamlanmadı.",
            color = Color(0xFF8F9DB6), fontSize = 10.sp
        )
    }
}

private suspend fun inspectFilmLink(raw: String): String = withContext(Dispatchers.IO) {
    val parsed = runCatching { URI(raw.trim()) }.getOrNull()
        ?: return@withContext "Geçerli bir bağlantı girin."
    if (parsed.scheme !in listOf("http", "https") || parsed.host.isNullOrBlank()) {
        return@withContext "Bağlantı http:// veya https:// ile başlamalı."
    }
    val host = parsed.host.lowercase()
    val platform = when {
        host.contains("netflix.com") -> "Netflix"
        host.contains("hbomax.com") || host.contains("max.com") -> "HBO Max"
        host.contains("youtube.com") || host == "youtu.be" -> "YouTube"
        host.contains("disneyplus.com") -> "Disney+"
        else -> host
    }
    if (platform in setOf("Netflix", "HBO Max", "YouTube", "Disney+")) {
        return@withContext "$platform bağlantısı tanındı. Bu platform bağlantısı tek başına film sesini/altyazısını NOVA'ya vermez. Desteklenen bir altyazı veya kullanıcı tarafından erişilebilen medya kaynağı gerekiyor."
    }
    val connection = runCatching {
        (java.net.URL(raw.trim()).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = 7000
            readTimeout = 7000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NOVA-Android")
        }
    }.getOrNull() ?: return@withContext "Bağlantı açılamadı."
    try {
        val code = connection.responseCode
        val type = connection.contentType.orEmpty()
        val path = parsed.path.lowercase()
        val subtitle = path.endsWith(".srt") || path.endsWith(".vtt")
        val media = type.startsWith("video/") || type.startsWith("audio/") ||
            listOf(".mp4", ".mkv", ".webm", ".mp3", ".m4a").any { path.endsWith(it) }
        when {
            code !in 200..299 -> "Kaynak sunucuya ulaşıldı ancak erişim yanıtı $code. Bu bağlantıdan içerik alınabildiği doğrulanamadı."
            subtitle -> "Altyazı bağlantısı bulundu ($type). Zaman kodlu Türkçe dublaj üretimi sonraki geliştirme aşamasında bağlanacak."
            media -> "Doğrudan medya bağlantısı algılandı ($type). Kaynak erişilebilir görünüyor; otomatik konuşmacı analizi ve dublaj üretimi henüz bu ekrana bağlanmadı."
            else -> "Bağlantı açılıyor ancak doğrudan video, ses veya altyazı dosyası olduğu doğrulanamadı."
        }
    } catch (e: Exception) {
        "Bağlantı kontrol edilemedi: ${e.localizedMessage ?: "ağ hatası"}"
    } finally {
        connection.disconnect()
    }
}
