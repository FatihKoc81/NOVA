package com.nova.translator

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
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
import java.util.Locale
import fk.update.OneTapUpdater

private val Night = Color(0xFF050A18)
private val Cyan = Color(0xFF55D9FF)
private val Violet = Color(0xFF9276FF)
class MainActivity : ComponentActivity() {
    private lateinit var updater: OneTapUpdater
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updater = OneTapUpdater(this, "NOVA", "nova-android-latest", "NOVA-Android.apk", BuildConfig.INTERNET_UPDATES)
        setContent { NovaApp(onCheckUpdates = { updater.check() }) }
    }
    override fun onResume() {
        super.onResume()
        if (::updater.isInitialized) updater.resume()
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
private fun NovaApp(onCheckUpdates: () -> Unit) {
    val context = LocalContext.current
    var uri by remember { mutableStateOf<Uri?>(null) }
    var media by remember { mutableStateOf<MediaInfo?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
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
                        NeonButton("GÜNCELLEMELERİ DENETLE", Modifier.fillMaxWidth()) { onCheckUpdates() }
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
                            Text("Ücretsiz altyazı çevirisi ve Türkçe seslendirme aşağıdaki Film Dublajı bölümünden yapılır. Videodan otomatik konuşma tanıma ve videoya senkron ses yerleştirme henüz hazır değil.",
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
