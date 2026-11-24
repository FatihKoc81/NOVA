package com.nova.translator

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val CURRENT_VERSION = "0.1.0"
private const val RELEASES_API = "https://api.github.com/repos/FatihKoc81/NOVA/releases/latest"

class MainActivity : ComponentActivity() {
    private var pendingDownloadId: Long = -1L

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (id != pendingDownloadId) return
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            val uri = manager.getUriForDownloadedFile(id)
            if (uri == null) {
                Toast.makeText(context, "APK indirilemedi. Tekrar deneyin.", Toast.LENGTH_LONG).show()
                return
            }
            if (!packageManager.canRequestPackageInstalls()) {
                Toast.makeText(context, "Kurulum izni gerekli. İzni verdikten sonra güncellemeyi yeniden başlatın.", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                return
            }
            val install = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(install)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(downloadReceiver, filter, Context.RECEIVER_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(downloadReceiver, filter)
        setContent { NovaHome(onCheckUpdates = ::checkForUpdates) }
    }

    override fun onDestroy() {
        unregisterReceiver(downloadReceiver)
        super.onDestroy()
    }

    private fun checkForUpdates(showMessage: (String) -> Unit) {
        lifecycleScope.launch {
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
            if (latestVersion == CURRENT_VERSION) {
                showMessage("NOVA güncel. Yüklü sürüm: $CURRENT_VERSION")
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
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NovaHome(onCheckUpdates: ((String) -> Unit) -> Unit) {
    var menuExpanded by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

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
                        Text("Sürüm: $CURRENT_VERSION")
                        Button(
                            onClick = { onCheckUpdates { message = it } },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Güncellemeleri denetle") }
                        OutlinedButton(onClick = { settingsOpen = false }) { Text("Ana sayfaya dön") }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("NOVA", style = MaterialTheme.typography.displayMedium)
                        Text("AI Video Translation & Voice Engine")
                        Text("Videoları Türkçe dinle", modifier = Modifier.padding(top = 24.dp))
                        Button(onClick = { }) { Text("Medya seç") }
                        OutlinedButton(onClick = { }) { Text("Video bağlantısı ekle") }
                        Text(
                            "İlk sürüm: medya içe aktarma ve Türkçe ses üretimi",
                            modifier = Modifier.padding(top = 20.dp)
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
private fun BoxMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSettings: () -> Unit
) {
    Box {
        IconButton(onClick = { onExpandedChange(true) }) {
            Icon(Icons.Default.MoreVert, contentDescription = "Menü")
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
