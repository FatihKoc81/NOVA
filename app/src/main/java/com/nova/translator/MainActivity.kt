package com.nova.translator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NovaHome() }
    }
}

@Composable
private fun NovaHome() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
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
}
