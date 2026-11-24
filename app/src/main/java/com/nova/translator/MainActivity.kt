package com.nova.translator

import android.app.DownloadManager
import android.graphics.BitmapFactory
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaMetadataRetriever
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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

private const val RELEASES_API = "https://api.github.com/repos/FatihKoc81/NOVA/releases/latest"

class MainActivity : ComponentActivity() {
    private var pendingDownloadId: Long = -1L

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (id != pendingDownloadId) return
            try {
                val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                val status = manager.query(android.app.DownloadManager.Query().setFilterById(id)).use { cursor ->
                    if (!cursor.moveToFirst()) -1 else cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                }
                if (status != DownloadManager.STATUS_SUCCESSFUL) {
                    Toast.makeText(context, "APK indirilemedi. Güncellemeyi yeniden deneyin.", Toast.LENGTH_LONG).show()
                    return
                }
                val uri = manager.getUriForDownloadedFile(id)
                if (uri == null) {
                    Toast.makeText(context, "İndirilen APK açılamadı.", Toast.LENGTH_LONG).show()
                    return
                }
                if (!packageManager.canRequestPackageInstalls()) {
                    Toast.makeText(context, "NOVA için bilinmeyen uygulama yükleme iznini açın, sonra güncellemeyi yeniden başlatın.", Toast.LENGTH_LONG).show()
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return
                }
                val install = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(install)
            } catch (error: Exception) {
                Toast.makeText(context, "Güncelleme kurulumu açılamadı: ${error.localizedMessage ?: "bilinmeyen hata"}", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(downloadReceiver, filter, Context.RECEIVER_EXPORTED)
        else registerReceiver(downloadReceiver, filter)
        setContent { NovaHome(onCheckUpdates = ::checkForUpdates) }
    }

    override fun onDestroy() {
        unregisterReceiver(downloadReceiver)
        super.onDestroy()
    }

    private fun checkForUpdates(showMessage: (String) -> Unit) {
        lifecycleScope.launch {
            try {
            showMessage("Güncellemeler denetleniyor…")
            val release = withContext(Dispatchers.IO) {
                runCatching {
                    val connection = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 12000
                        readTimeout = 12000
                        setRequestProperty("Accept", "application/vnd.github+json")
                        setRequestProperty("User-Agent", "NOVA-Android")
                    }
                    try {
                        if (connection.responseCode !in 200..299) return@runCatching null
                        val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                        val tag = json.optString("tag_name").removePrefix("v")
                        val assets = json.optJSONArray("assets") ?: return@runCatching null
                        var apkUrl: String? = null
                        for (i in 0 until assets.length()) {
                            val asset = assets.getJSONObject(i)
                            if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                                apkUrl = asset.optString("browser_download_url")
                                break
                            }
                        }
                        if (tag.isBlank() || apkUrl.isNullOrBlank()) null else tag to apkUrl
                    } finally {
                        connection.disconnect()
                    }
                }.getOrNull()
            }

            if (release == null) {
                showMessage("Yayımlanmış APK güncellemesi bulunamadı. Yeni sürüm GitHub Releases bölümüne APK olarak yayımlandığında burada görünecek.")
                return@launch
            }
            val (latestVersion, apkUrl) = release
            val installedVersion = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
            if (latestVersion == installedVersion) {
                showMessage("NOVA güncel. Yüklü sürüm: $installedVersion")
                return@launch
            }
            if (!packageManager.canRequestPackageInstalls()) {
                showMessage("Güncellemeyi kurabilmek için NOVA'ya bilinmeyen uygulama yükleme izni vermeniz gerekiyor. Açılan Android ayarından izni açın, sonra yeniden denetleyin.")
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                return@launch
            }

            val request = DownloadManager.Request(Uri.parse(apkUrl))
                .setTitle("NOVA güncellemesi")
                .setDescription("NOVA $latestVersion indiriliyor")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "NOVA-$latestVersion.apk")
                .setMimeType("application/vnd.android.package-archive")
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            pendingDownloadId = manager.enqueue(request)
            showMessage("Yeni sürüm $latestVersion bulundu. APK indiriliyor; indirme tamamlanınca Android kurulum ekranı açılacak.")
            } catch (error: Exception) {
                showMessage("Güncelleme kontrolü başarısız: ${error.localizedMessage ?: "beklenmeyen hata"}. Uygulama açık kalıyor.")
            }
        }
    }
}

private data class MediaDetails(val name: String, val duration: String, val type: String)

private fun readMediaDetails(context: Context, uri: Uri): MediaDetails {
    var name = "Seçilen medya"
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0) name = cursor.getString(index) ?: name
        }
    }

    var durationText = "Süre bilgisi alınamadı"
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        if (durationMs != null && durationMs > 0) {
            val totalSeconds = durationMs / 1000
            durationText = String.format(
                Locale.getDefault(),
                "%02d:%02d:%02d",
                totalSeconds / 3600,
                (totalSeconds % 3600) / 60,
                totalSeconds % 60
            )
        }
    } catch (_: Exception) {
        durationText = "Ses dosyası"
    } finally {
        runCatching { retriever.release() }
    }

    val mime = context.contentResolver.getType(uri).orEmpty()
    val type = if (mime.startsWith("audio/")) "Ses dosyası" else "Video dosyası"
    return MediaDetails(name, durationText, type)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NovaHome(onCheckUpdates: ((String) -> Unit) -> Unit) {
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedMedia by remember { mutableStateOf<MediaDetails?>(null) }
    var selectedImage by remember { mutableStateOf<ImageBitmap?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedImage = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)?.asImageBitmap()
                }
            }.getOrNull()
            message = if (selectedImage != null) "Fotoğraf NOVA ekranına eklendi." else "Fotoğraf açılamadı. Başka bir görsel seçin."
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            selectedUri = uri
            selectedMedia = runCatching { readMediaDetails(context, uri) }
                .getOrElse { MediaDetails("Seçilen medya", "Süre bilgisi alınamadı", "Medya dosyası") }
        }
    }

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text(if (settingsOpen) "Ayarlar" else "NOVA") },
                        actions = {
                            if (!settingsOpen) {
                                BoxMenu(
                                    expanded = menuExpanded,
                                    onExpandedChange = { menuExpanded = it },
                                    onSettings = { settingsOpen = true }
                                )
                            }
                        }
                    )
                }
            ) { padding ->
                if (settingsOpen) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text("Uygulama ayarları", style = MaterialTheme.typography.headlineSmall)
                        Text("Sürüm: ${context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()}")
                        Button(
                            onClick = { onCheckUpdates { message = it } },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Güncellemeleri denetle") }
                        OutlinedButton(onClick = { settingsOpen = false }) { Text("Ana sayfaya dön") }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("NOVA", style = MaterialTheme.typography.displayMedium)
                        Text("Videoları Türkçe dinle")
                        Text(
                            "Video veya ses dosyanı seçerek dublaj hazırlığına başla.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Button(
                            onClick = { onCheckUpdates { message = it } },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Uygulamayı güncelle") }
                        Button(
                            onClick = { mediaPicker.launch(arrayOf("video/*", "audio/*")) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (selectedMedia == null) "Video / ses dosyası seç" else "Başka medya seç") }
                        OutlinedButton(
                            onClick = { imagePicker.launch(arrayOf("image/*")) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Fotoğraf / görsel ekle") }
                        selectedImage?.let { bitmap ->
                            Image(
                                bitmap = bitmap,
                                contentDescription = "Seçilen görsel",
                                modifier = Modifier.fillMaxWidth().height(180.dp),
                                contentScale = ContentScale.Fit
                            )
                            OutlinedButton(onClick = { selectedImage = null }) { Text("Görseli kaldır") }
                        }

                        selectedMedia?.let { media ->
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("Seçilen dosya", style = MaterialTheme.typography.titleMedium)
                                Text(media.name, style = MaterialTheme.typography.bodyMedium)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(media.type)
                                    Text(media.duration)
                                }
                                Text(
                                    "Dosya NOVA tarafından seçildi. Türkçe konuşma tanıma ve ses üretme aşamaları henüz entegre ediliyor.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            OutlinedButton(
                                onClick = { message = "Medya içe aktarma tamam. Sıradaki geliştirme: ses parçasını çıkarma, konuşmayı zaman damgalarıyla yazıya dökme ve Türkçe dublaj üretme." },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Dublaj işlemine hazırlan") }
                            TextButtonCompat(
                                onClick = {
                                    selectedUri = null
                                    selectedMedia = null
                                }
                            )
                        }
                        Text(
                            "NOVA • Ücretsiz ve açık kaynak odaklı",
                            modifier = Modifier.padding(top = 12.dp),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
            message?.let {
                AlertDialog(
                    onDismissRequest = { message = null },
                    confirmButton = { Button(onClick = { message = null }) { Text("Tamam") } },
                    title = { Text("NOVA") },
                    text = { Text(it) }
                )
            }
        }
    }
}

@Composable
private fun TextButtonCompat(onClick: () -> Unit) {
    androidx.compose.material3.TextButton(onClick = onClick) { Text("Seçimi temizle") }
}

@Composable
private fun BoxMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSettings: () -> Unit
) {
    Box {
        IconButton(onClick = { onExpandedChange(true) }) {
            Text("⋮", fontSize = 28.sp)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
            DropdownMenuItem(
                text = { Text("Ayarlar") },
                onClick = {
                    onExpandedChange(false)
                    onSettings()
                }
            )
        }
    }
}
