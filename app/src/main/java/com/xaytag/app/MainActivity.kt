package com.xaytag.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appName = applicationInfo.loadLabel(packageManager).toString()
        setContent {
            AppTheme { HomeScreen(appName) }
        }
    }
}

/** Startbildschirm der Vorlage. Hier beginnt die eigentliche App. */
@Composable
fun HomeScreen(appName: String) {
    Scaffold(Modifier.fillMaxSize()) { insets ->
        Column(Modifier.padding(insets).padding(24.dp)) {
            Text(appName, style = MaterialTheme.typography.headlineMedium)
            Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
        }
    }
}
