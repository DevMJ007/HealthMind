package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.PrimaryTerracotta
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmBackground
import com.example.ui.theme.WarmSurface
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck

@Composable
internal fun AppCheckDebugTokenScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var debugSecret by remember { mutableStateOf(readStoredDebugSecret(context)) }
    var isLoading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WarmBackground)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
            }
            Text(
                text = "App Check debug token",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
        }

        Text(
            "Generate this debug build's token, then add it in Firebase Console under App Check → Apps → Manage debug tokens.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )

        Button(
            onClick = {
                isLoading = true
                status = "Generating the device token…"
                FirebaseAppCheck.getInstance().getAppCheckToken(true).addOnCompleteListener {
                    isLoading = false
                    debugSecret = readStoredDebugSecret(context)
                    status = if (debugSecret != null) {
                        "Token is ready. Copy it and register it in Firebase Console."
                    } else {
                        "The debug token was not created. Confirm this is the debug APK and retry."
                    }
                }
            },
            enabled = !isLoading,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.height(20.dp), strokeWidth = 2.dp)
            } else {
                Text("Generate / refresh token")
            }
        }

        debugSecret?.let { secret ->
            SelectionContainer {
                Text(
                    text = secret,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(WarmSurface, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = TextPrimary
                )
            }
            OutlinedButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("App Check debug token", secret))
                    Toast.makeText(context, "Debug token copied", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null)
                Text("Copy token", modifier = Modifier.padding(start = 8.dp))
            }
        }

        if (status.isNotBlank()) {
            Text(status, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }

        Text(
            "Keep this token private. Register it only for your development phone, and never include it in a public release.",
            style = MaterialTheme.typography.labelMedium,
            color = PrimaryTerracotta
        )
    }
}

private fun readStoredDebugSecret(context: Context): String? {
    val app = FirebaseApp.getInstance()
    val preferencesName = "com.google.firebase.appcheck.debug.store.${app.persistenceKey}"
    return context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        .getString("com.google.firebase.appcheck.debug.DEBUG_SECRET", null)
}
