package com.muzice.app.ui.screens

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.muzice.app.BuildConfig
import com.muzice.app.R
import com.muzice.app.auth.GoogleAuthManager
import com.muzice.app.data.model.DownloadFormat
import com.muzice.app.ui.components.glass
import com.muzice.app.ui.theme.ThemeMode
import com.muzice.app.vm.AppViewModel
import kotlinx.coroutines.launch
import java.io.File

@Composable
private fun SettingsCard(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    Column(
        Modifier
            .fillMaxWidth()
            .glass(RoundedCornerShape(24.dp))
            .padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, tint = primary, modifier = Modifier.size(18.dp)) }
            Spacer(Modifier.width(10.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(14.dp))
        content()
    }
}

/** A small picture of the app in each theme, so the choice is visual. */
@Composable
private fun ThemeTile(mode: ThemeMode, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val (bg, card) = when (mode) {
        ThemeMode.LIGHT -> Color(0xFFF5F6F3) to Color.White
        ThemeMode.DARK -> Color(0xFF09090B) to Color(0xFF1A1A1E)
        ThemeMode.SYSTEM -> Color(0xFF09090B) to Color(0xFF1A1A1E)
    }
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .clip(shape)
            .border(if (selected) 2.dp else 1.dp, if (selected) primary else MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (mode == ThemeMode.SYSTEM) Brush.linearGradient(0.5f to Color(0xFFF5F6F3), 0.5f to bg)
                    else Brush.linearGradient(listOf(bg, bg))
                )
                .padding(8.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(22.dp, 6.dp).clip(CircleShape).background(primary))
                Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(4.dp)).background(card))
                Box(Modifier.fillMaxWidth(0.7f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(card))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            mode.name.lowercase().replaceFirstChar { it.uppercase() },
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) primary else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val mode by vm.themeMode.collectAsState()
    val format by vm.downloadFormat.collectAsState()
    val account by vm.account.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val auth = remember(context) { (context as? Activity)?.let { GoogleAuthManager(it) } }
    val clipboard = LocalClipboardManager.current
    var crashFile by remember { mutableStateOf(File(context.filesDir, "muzice_crash.log").takeIf { it.exists() }) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column(Modifier.padding(start = 4.dp, top = 22.dp, bottom = 2.dp)) {
            Text("Settings", style = MaterialTheme.typography.headlineLarge)
            Text("Make Muzice yours", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        SettingsCard("Appearance", Icons.Outlined.Palette) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.SYSTEM).forEach { m ->
                    ThemeTile(m, selected = mode == m, onClick = { vm.setTheme(m) }, modifier = Modifier.weight(1f))
                }
            }
        }

        SettingsCard("Downloads", Icons.Outlined.Download) {
            Text("Default format", style = MaterialTheme.typography.titleMedium)
            DownloadFormat.entries.forEach { f ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { vm.setDownloadFormat(f) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = f == format, onClick = { vm.setDownloadFormat(f) })
                    Column(Modifier.padding(vertical = 6.dp)) {
                        Text(f.label, style = MaterialTheme.typography.bodyLarge)
                        Text(f.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Files are saved to Music/Muzice, so any music player can find them. Downloaded songs play from your phone, even offline.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (BuildConfig.GOOGLE_CLIENT_ID.isNotBlank() || account != null) {
            SettingsCard("Google account", Icons.Outlined.AccountCircle) {
                val acc = account
                if (acc != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(model = acc.pictureUrl, contentDescription = null, modifier = Modifier.size(40.dp).clip(CircleShape))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(acc.name.ifBlank { "Signed in" }, style = MaterialTheme.typography.bodyLarge)
                            Text(acc.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedButton(onClick = { scope.launch { auth?.signOut(); vm.setAccount(null) } }) { Text("Sign out") }
                    }
                } else {
                    Button(enabled = auth != null, onClick = {
                        scope.launch {
                            auth?.signIn()
                                ?.onSuccess { vm.setAccount(it) }
                                ?.onFailure { vm.say("Sign-in failed: ${it.message}") }
                        }
                    }) { Text("Sign in with Google") }
                }
            }
        }

        crashFile?.let { file ->
            SettingsCard("Diagnostics", Icons.Outlined.BugReport) {
                Text("A crash report was saved on this device.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        clipboard.setText(AnnotatedString(runCatching { file.readText().takeLast(20_000) }.getOrDefault("")))
                        vm.say("Crash report copied")
                    }) { Text("Copy report") }
                    OutlinedButton(onClick = { file.delete(); crashFile = null }) { Text("Dismiss") }
                }
            }
        }

        SettingsCard("About", Icons.Outlined.Info) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.muzice_icon), null, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)))
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("Muzice ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Search, stream and download music. Powered by NewPipeExtractor, running entirely on your phone.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Only download content you have the right to keep.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}
