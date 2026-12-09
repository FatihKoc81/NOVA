package com.nova.translator

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private data class SocialSite(val name: String, val url: String, val packages: List<String>)

private val socialSites = listOf(
    SocialSite("Instagram", "https://www.instagram.com/", listOf("com.instagram.android")),
    SocialSite("TikTok", "https://www.tiktok.com/", listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")),
    SocialSite("X", "https://x.com/home", listOf("com.twitter.android"))
)

@Composable
fun SocialHubPanel() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("nova_social", Context.MODE_PRIVATE) }
    var openSite by remember { mutableStateOf<SocialSite?>(null) }
    var caption by remember { mutableStateOf(prefs.getString("caption", "").orEmpty()) }
    var media by remember { mutableStateOf<Uri?>(null) }
    var mediaName by remember { mutableStateOf("Medya seçilmedi") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        if (picked != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(picked, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            media = picked
            mediaName = runCatching {
                context.contentResolver.query(picked, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull() ?: "Seçilen medya"
        }
    }

    Column(
        Modifier.fillMaxWidth().background(Color(0xCC10182B), RoundedCornerShape(22.dp))
            .border(1.dp, Color(0x5545BDEB), RoundedCornerShape(22.dp)).padding(18.dp)
    ) {
        Text("SOSYAL MEDYA", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text("Hesaplarına bir kez giriş yap, hep açık kalır.", color = Color(0xFF9EABC4), fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            socialSites.forEach { s ->
                OutlinedButton(onClick = { openSite = s }, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(4.dp)) { Text(s.name, color = Color(0xFF55D9FF), fontSize = 12.sp) }
            }
        }
        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = Color(0x334D9DBB))
        Spacer(Modifier.height(12.dp))
        Text("TEK SEFERDE PAYLAŞ", color = Color(0xFF55D9FF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text(mediaName, color = Color.White, fontSize = 13.sp, maxLines = 1)
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { picker.launch(arrayOf("image/*", "video/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text("FOTOĞRAF / VİDEO SEÇ", color = Color.LightGray)
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = caption,
            onValueChange = { caption = it; prefs.edit().putString("caption", it).apply() },
            label = { Text("Açıklama ve #etiketler") },
            minLines = 3,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            socialSites.forEach { s ->
                Button(onClick = {
                    if (!shareTo(context, s, media, caption)) openSite = s
                }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(4.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF17658A), contentColor = Color.White)) {
                    Text(s.name, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Text("Açıklama otomatik kopyalanır; açıklama kutusuna yapıştır.",
            color = Color(0xFF9EABC4), fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
    }

    openSite?.let { s -> SocialWebDialog(s) { openSite = null } }
}

private fun shareTo(context: Context, site: SocialSite, media: Uri?, caption: String): Boolean {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
        .setPrimaryClip(ClipData.newPlainText("NOVA", caption))
    val base = Intent(Intent.ACTION_SEND).apply {
        if (media != null) {
            type = context.contentResolver.getType(media) ?: "image/*"
            putExtra(Intent.EXTRA_STREAM, media)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, caption)
    }
    for (p in site.packages) {
        try {
            context.startActivity(Intent(base).setPackage(p))
            Toast.makeText(context, "Açıklama kopyalandı", Toast.LENGTH_SHORT).show()
            return true
        } catch (_: ActivityNotFoundException) {}
    }
    Toast.makeText(context, "${site.name} uygulaması yok, web açılıyor", Toast.LENGTH_SHORT).show()
    return false
}

@Composable
private fun SocialWebDialog(site: SocialSite, onClose: () -> Unit) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var fileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        fileCallback = null
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BackHandler {
            val w = webView
            if (w != null && w.canGoBack()) w.goBack() else onClose()
        }
        Column(Modifier.fillMaxSize().background(Color(0xFF050A18)).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(site.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f).padding(8.dp))
                TextButton(onClick = { webView?.reload() }) { Text("YENİLE", color = Color(0xFF55D9FF)) }
                TextButton(onClick = onClose) { Text("KAPAT", color = Color.LightGray) }
            }
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                            val scheme = r.url.scheme ?: return false
                            if (scheme == "http" || scheme == "https") return false
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, r.url)) }
                            return true
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                            fileCallback?.onReceiveValue(null)
                            fileCallback = cb
                            return try { filePicker.launch(p.createIntent()); true } catch (_: Exception) { fileCallback = null; false }
                        }
                    }
                    loadUrl(site.url)
                    webView = this
                }
            })
        }
    }
    DisposableEffect(Unit) { onDispose { CookieManager.getInstance().flush(); webView?.destroy() } }
}
