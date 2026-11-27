package com.nova.translator

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private val Night = Color(0xFF050A18)
private val Cyan = Color(0xFF55D9FF)
private val Violet = Color(0xFF9276FF)
private const val RELEASES_API = "https://api.github.com/repos/FatihKoc81/NOVA/releases/latest"

class MainActivity : ComponentActivity() {
    private var pendingDownloadId = -1L
    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (id != pendingDownloadId) return
            try {
                val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                val status = manager.query(DownloadManager.Query().setFilterById(id)).use {
                    if (!it.moveToFirst()) -1 else it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                }
                if (status != DownloadManager.STATUS_SUCCESSFUL) {
                    Toast.makeText(context, "APK indirilemedi. Yeniden deneyin.", Toast.LENGTH_LONG).show(); return
                }
                val uri = manager.getUriForDownloadedFile(id) ?: return
                if (!packageManager.canRequestPackageInstalls()) {
                    Toast.makeText(context, "NOVA için bilinmeyen uygulama yükleme iznini açın.", Toast.LENGTH_LONG).show()
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))); return
                }
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch (e: Exception) {
                Toast.makeText(context, "Kurulum açılamadı: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(downloadReceiver, filter, Context.RECEIVER_EXPORTED)
        else registerReceiver(downloadReceiver, filter)
        setContent { NovaApp(onCheckUpdates = ::checkForUpdates) }
    }
    override fun onDestroy() { runCatching { unregisterReceiver(downloadReceiver) }; super.onDestroy() }

    private fun checkForUpdates(showMessage: (String) -> Unit) {
        lifecycleScope.launch {
            showMessage("NOVA sürümü kontrol ediliyor…")
            val release = withContext(Dispatchers.IO) {
                runCatching {
                    val c = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 12000; readTimeout = 12000
                        setRequestProperty("Accept", "application/vnd.github+json")
                        setRequestProperty("User-Agent", "NOVA-Android")
                    }
                    try {
                        if (c.responseCode !in 200..299) return@runCatching null
                        val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                        val tag = j.optString("tag_name").removePrefix("v")
                        val assets = j.optJSONArray("assets") ?: return@runCatching null
                        var apk: String? = null
                        for (i in 0 until assets.length()) {
                            val a = assets.getJSONObject(i)
                            if (a.optString("name").endsWith(".apk", true)) { apk = a.optString("browser_download_url"); break }
                        }
                        if (tag.isBlank() || apk.isNullOrBlank()) null else tag to apk
                    } finally { c.disconnect() }
                }.getOrNull()
            }
            if (release == null) { showMessage("Henüz yayımlanmış yeni APK bulunamadı."); return@launch }
            val (version, url) = release
            val installed = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
            if (version == installed) { showMessage("NOVA güncel. Sürüm $installed"); return@launch }
            if (!packageManager.canRequestPackageInstalls()) {
                showMessage("Güncellemeyi kurmak için NOVA'ya bilinmeyen uygulama yükleme izni verin.")
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))); return@launch
            }
            val request = DownloadManager.Request(Uri.parse(url)).setTitle("NOVA güncellemesi")
                .setDescription("NOVA $version indiriliyor")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "NOVA-$version.apk")
                .setMimeType("application/vnd.android.package-archive")
            pendingDownloadId = (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            showMessage("NOVA $version indiriliyor. İndirme bitince kurulum ekranı açılacak.")
        }
    }
}

private data class MediaInfo(val name: String, val duration: String, val kind: String)
private fun readMedia(context: Context, uri: Uri): MediaInfo {
    var name = "Seçilen medya"
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) name = it.getString(0) ?: name
    }
    var duration = "Süre bilgisi yok"
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        if (ms != null) {
            val s = ms / 1000
            duration = String.format(Locale.getDefault(), "%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
        }
    } catch (_: Exception) { duration = "Medya dosyası" } finally { runCatching { retriever.release() } }
    val mime = context.contentResolver.getType(uri).orEmpty()
    return MediaInfo(name, duration, if (mime.startsWith("audio/")) "SES DOSYASI" else "VİDEO DOSYASI")
}

@Composable
private fun NovaApp(onCheckUpdates: ((String) -> Unit) -> Unit) {
    val context = LocalContext.current
    var uri by remember { mutableStateOf<Uri?>(null) }
    var media by remember { mutableStateOf<MediaInfo?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var apiKey by remember { mutableStateOf(ApiKeyVault.load(context).orEmpty()) }
    var apiKeySaved by remember { mutableStateOf(apiKey.isNotBlank()) }
    var apiKeyBusy by remember { mutableStateOf(false) }
    var apiKeyVisible by remember { mutableStateOf(false) }
    var dubbing by remember { mutableStateOf(false) }
    var dubbingProgress by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { runCatching { player?.release() } } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        if (picked != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(picked, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            runCatching { player?.release() }; player = null; playing = false
            uri = picked
            media = runCatching { readMedia(context, picked) }.getOrElse { MediaInfo("Seçilen medya", "Okunamadı", "MEDYA DOSYASI") }
        }
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = Cyan, secondary = Violet, background = Night, surface = Color(0xFF101A31))) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF142449), Night, Color(0xFF080D1B))))) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.nova_logo), "NOVA logosu", Modifier.size(52.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("NOVA", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 3.sp)
                            Text("YAPAY ZEKÂ ASİSTANI", color = Cyan, fontSize = 9.sp, letterSpacing = 1.4.sp)
                        }
                    }
                    TextButton(onClick = { settings = !settings }) { Text(if (settings) "ANA SAYFA" else "AYARLAR", color = Color.LightGray) }
                }
                Spacer(Modifier.height(20.dp))
                if (settings) {
                    GlassPanel {
                        Text("NOVA AYARLARI", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("Sürüm ${context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()}", color = Color.LightGray)
                        Spacer(Modifier.height(14.dp))
                        NeonButton("GÜNCELLEMELERİ DENETLE", Modifier.fillMaxWidth()) { onCheckUpdates { message = it } }
                    }
                } else {
                    Image(painterResource(R.drawable.nova_logo), "NOVA", Modifier.size(190.dp), contentScale = ContentScale.Fit)
                    Text("Yapay zekâ ile içeriklerini anla.", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text("Video ve ses dosyalarını içe aktar. NOVA çalışma alanında yönet.",
                        color = Color(0xFFB6C4DE), fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                    Spacer(Modifier.height(22.dp))
                    GlassPanel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(Color(0x223CCFFF)), contentAlignment = Alignment.Center) {
                                Text("▶", color = Cyan, fontSize = 21.sp)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("MEDYA ÇALIŞMA ALANI", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text("Video veya ses dosyanı seç", color = Color(0xFF9EABC4), fontSize = 12.sp)
                            }
                        }
                        Spacer(Modifier.height(15.dp))
                        NeonButton("＋  VİDEO / SES DOSYASI SEÇ", Modifier.fillMaxWidth()) {
                            picker.launch(arrayOf("video/*", "audio/*"))
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("OPENAI API ANAHTARI", color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it.trim(); apiKeySaved = false },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            placeholder = { Text("sk-…") },
                            visualTransformation = if (apiKeyVisible) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                TextButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                                    Text(if (apiKeyVisible) "GİZLE" else "GÖSTER", color = Cyan, fontSize = 10.sp)
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                                focusedBorderColor = Cyan, unfocusedBorderColor = Color(0x6655D9FF),
                                focusedLabelColor = Cyan, cursorColor = Cyan
                            )
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    if (!apiKeyBusy) {
                                        apiKeyBusy = true
                                        scope.launch {
                                            message = try {
                                                ApiKeyVault.validate(apiKey)
                                                "OpenAI API bağlantısı başarılı. Anahtar geçerli ve API erişimi var."
                                            } catch (e: Exception) {
                                                "API bağlantısı başarısız: ${e.localizedMessage ?: "Bilinmeyen hata"}"
                                            } finally { apiKeyBusy = false }
                                        }
                                    }
                                },
                                enabled = apiKey.isNotBlank() && !apiKeyBusy,
                                modifier = Modifier.weight(1f)
                            ) { Text(if (apiKeyBusy) "KONTROL…" else "API'Yİ TEST ET", color = Cyan, fontSize = 10.sp) }
                            Button(
                                onClick = {
                                    try {
                                        ApiKeyVault.save(context, apiKey)
                                        apiKeySaved = true
                                        message = "API anahtarı bu cihazda Android Keystore ile şifrelenerek kaydedildi."
                                    } catch (e: Exception) {
                                        message = "Anahtar kaydedilemedi: ${e.localizedMessage ?: "Depolama hatası"}"
                                    }
                                },
                                enabled = apiKey.isNotBlank() && !apiKeyBusy,
                                modifier = Modifier.weight(1f)
                            ) { Text("KAYDET", fontSize = 10.sp) }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(if (apiKeySaved) "✓ Bu cihazda güvenli kayıtlı" else "Henüz kaydedilmedi", color = if (apiKeySaved) Color(0xFF65D6A6) else Color(0xFFFFC46B), fontSize = 10.sp)
                            TextButton(onClick = {
                                ApiKeyVault.delete(context)
                                apiKey = ""; apiKeySaved = false; apiKeyVisible = false
                                message = "Kayıtlı API anahtarı cihazdan silindi."
                            }, enabled = apiKeySaved) { Text("ANAHTARI SİL", color = Color(0xFFFF8A8A), fontSize = 10.sp) }
                        }


                        media?.let { m ->
                            Spacer(Modifier.height(14.dp)); HorizontalDivider(color = Color(0x334D9DBB)); Spacer(Modifier.height(12.dp))
                            Text(m.kind, color = Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                            Text(m.name, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 2)
                            Text("Süre: ${m.duration}", color = Color(0xFFADBBD1), fontSize = 12.sp)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = {
                                    val chosen = uri ?: return@OutlinedButton
                                    try {
                                        if (player == null) player = MediaPlayer().apply {
                                            setDataSource(context, chosen); setOnCompletionListener { playing = false }; prepare()
                                        }
                                        if (playing) { player?.pause(); playing = false } else { player?.start(); playing = true }
                                    } catch (e: Exception) { message = "Önizleme açılamadı: ${e.localizedMessage}" }
                                }, modifier = Modifier.weight(1f)) { Text(if (playing) "DURAKLAT" else "ÖNİZLE", color = Cyan) }
                                OutlinedButton(onClick = {
                                    runCatching { player?.release() }; player = null; uri = null; media = null; playing = false
                                }, modifier = Modifier.weight(1f)) { Text("KALDIR", color = Color.LightGray) }
                            }
                            Spacer(Modifier.height(8.dp))
                            NeonButton(
                                if (dubbing) "DUBLAJ HAZIRLANIYOR…" else "✦  TÜRKÇE DUBLAJ OLUŞTUR",
                                Modifier.fillMaxWidth()
                            ) {
                                if (apiKey.isBlank()) {
                                    message = "Önce OpenAI API anahtarınızı girin."
                                } else if (!apiKeySaved) {
                                    message = "Dublajdan önce API anahtarını KAYDET düğmesiyle güvenli biçimde kaydedin."
                                } else if (!dubbing) {
                                    val selected = uri
                                    if (selected != null) {
                                        dubbing = true
                                        dubbingProgress = "İşlem başlatılıyor…"
                                        scope.launch {
                                            try {
                                                val result = DubbingEngine.createTurkishDub(context, selected, apiKey) { stage ->
                                                    dubbingProgress = stage
                                                }
                                                message = result
                                            } catch (e: Exception) {
                                                message = e.localizedMessage ?: "Dublaj oluşturulamadı."
                                            } finally {
                                                dubbing = false
                                                dubbingProgress = ""
                                            }
                                        }
                                    }
                                }
                            }
                            if (dubbing) {
                                Spacer(Modifier.height(10.dp))
                                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Cyan)
                                Text(dubbingProgress, color = Cyan, fontSize = 11.sp)
                            }
                            Text("İlk aşama: konuşmayı yazıya çevirir, Türkçeye aktarır ve MP3 dublaj üretir. Videoya senkron ses yerleştirme sonraki aşamada eklenecek.",
                                color = Color(0xFF9EABC4), fontSize = 11.sp)
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Spacer(Modifier.height(18.dp))
                    FilmDubbingPanel()
                    Spacer(Modifier.height(18.dp))
                    Text("NOVA ARAÇLARI", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        modifier = Modifier.align(Alignment.Start))
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FeatureTile("✦", "YAPAY ZEKÂ", "Çoklu model", Modifier.weight(1f))
                        FeatureTile("◉", "ÇEVİRİ", "Türkçe içerik", Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FeatureTile("♫", "SESLENDİRME", "Ses motoru", Modifier.weight(1f))
                        FeatureTile("▣", "PROJELER", "Çalışmalarım", Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text("NOVA  •  AKILLI İÇERİK ASİSTANI", color = Color(0xFF63738F), fontSize = 9.sp, letterSpacing = 1.2.sp)
            }
            message?.let { msg ->
                AlertDialog(onDismissRequest = { message = null },
                    confirmButton = { TextButton(onClick = { message = null }) { Text("TAMAM") } },
                    title = { Text("NOVA") }, text = { Text(msg) })
            }
        }
    }
}

@Composable private fun GlassPanel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
        .background(Brush.linearGradient(listOf(Color(0xDD172743), Color(0xCC10182B))))
        .border(1.dp, Color(0x5545BDEB), RoundedCornerShape(22.dp)).padding(18.dp), content = content)
}
@Composable private fun NeonButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier.height(52.dp), shape = RoundedCornerShape(15.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF17658A), contentColor = Color.White)) {
        Text(label, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, fontSize = 12.sp)
    }
}
@Composable private fun FeatureTile(icon: String, title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xBB121F37))
        .border(1.dp, Color(0x3348BCE9), RoundedCornerShape(18.dp)).padding(15.dp)) {
        Text(icon, color = Cyan, fontSize = 24.sp); Spacer(Modifier.height(8.dp))
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        Text(subtitle, color = Color(0xFF9EABC4), fontSize = 10.sp)
    }
}
