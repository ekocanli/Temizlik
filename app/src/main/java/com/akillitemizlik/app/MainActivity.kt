package com.akillitemizlik.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

private val Mint = Color(0xFF42D6B0)
private data class FoundFile(val uri: Uri, val name: String, val size: Long, val kind: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createChannel(this)
        setContent { CleanerScreen() }
    }
}

@Composable
private fun CleanerScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var root by remember { mutableStateOf<Uri?>(null) }
    var threshold by remember { mutableFloatStateOf(100f) }
    var scanning by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf(emptyList<FoundFile>()) }
    var selected by remember { mutableStateOf(setOf<Uri>()) }
    var status by remember { mutableStateOf("Başlamak için taranacak klasörü seç.") }
    var reminder by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(listOf<String>()) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            root = uri
            status = "Klasör seçildi. Şimdi taramayı başlatabilirsin."
        }
    }
    val duplicates = results.filter { it.kind == "Yinelenen" }
    val large = results.filter { it.kind == "Büyük dosya" }
    val apks = results.filter { it.kind == "APK" }
    val empty = results.filter { it.kind == "Boş klasör" }

    MaterialTheme(colorScheme = darkColorScheme(primary = Mint, secondary = Mint, background = Color(0xFF0B1220), surface = Color(0xFF172337))) {
        Scaffold(containerColor = Color(0xFF0B1220)) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CleaningServices, null, tint = Mint, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("AKILLI TEMİZLİK", fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleLarge)
                            Text("PRO • Sürüm 2.0", color = Mint)
                        }
                        AssistChip(onClick = {}, label = { Text("GÜVENLİ MOD") })
                    }
                }
                item {
                    Card {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Depolama taraması", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(status, color = Color.LightGray)
                            OutlinedButton(onClick = { picker.launch(null) }, modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("Taranacak klasörü seç")
                            }
                            Text("Büyük dosya sınırı: ${threshold.toInt()} MB")
                            Slider(value = threshold, onValueChange = { threshold = it }, valueRange = 10f..1000f)
                            Button(
                                enabled = root != null && !scanning,
                                onClick = {
                                    scanning = true
                                    scope.launch {
                                        results = withContext(Dispatchers.IO) { scan(context, root!!, threshold.toLong() * 1024L * 1024L) }
                                        selected = emptySet()
                                        scanning = false
                                        status = "Tarama tamamlandı: ${results.size} bulgu."
                                        history = (listOf("Tarama: ${results.size} bulgu") + history).take(8)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (scanning) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                else { Icon(Icons.Default.Search, null); Spacer(Modifier.width(8.dp)); Text("Şimdi tara") }
                            }
                        }
                    }
                }
                item {
                    Text("Tarama sonuçları", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SummaryCard("Yinelenen", duplicates.size.toString(), Modifier.weight(1f))
                        SummaryCard("Büyük", large.size.toString(), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SummaryCard("APK", apks.size.toString(), Modifier.weight(1f))
                        SummaryCard("Boş klasör", empty.size.toString(), Modifier.weight(1f))
                    }
                }
                item { Text("Bulunan öğeler", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                if (results.isEmpty()) item { Text("Henüz sonuç yok. Bir klasör seçip tarama yap.", color = Color.LightGray) }
                items(results.take(300), key = { it.uri.toString() + it.kind }) { file ->
                    Card {
                        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = file.uri in selected, onCheckedChange = { checked ->
                                selected = if (checked) selected + file.uri else selected - file.uri
                            })
                            Column(Modifier.weight(1f)) {
                                Text(file.name, maxLines = 1)
                                Text(file.kind, color = Mint, style = MaterialTheme.typography.labelSmall)
                            }
                            Text(formatSize(file.size), color = Color.LightGray, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                item {
                    Button(onClick = { confirmDelete = true }, enabled = selected.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.DeleteOutline, null); Spacer(Modifier.width(8.dp)); Text("Seçilenleri sil (${selected.size})")
                    }
                }
                item {
                    Card {
                        Column(Modifier.padding(16.dp)) {
                            Text("Haftalık tarama hatırlatıcısı", fontWeight = FontWeight.Bold)
                            Text("Bildirim gönderir; arka planda otomatik dosya silmez.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Hatırlatıcı açık", Modifier.weight(1f))
                                Switch(checked = reminder, onCheckedChange = { enabled -> reminder = enabled; setReminder(context, enabled) })
                            }
                        }
                    }
                }
                item {
                    Card {
                        Column(Modifier.padding(16.dp)) {
                            Text("Son işlemler", fontWeight = FontWeight.Bold)
                            if (history.isEmpty()) Text("Henüz işlem yok.", color = Color.LightGray)
                            history.forEach { Text("• $it", modifier = Modifier.padding(top = 5.dp)) }
                        }
                    }
                }
                item {
                    Text("Güvenlik: Android izin verdiğin klasörler taranır. Fotoğraf, video ve belgeler otomatik silinmez. Silme işlemi yalnızca senin seçimin ve onayınla yapılır.", color = Color(0xFF9AA9BC), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
        if (confirmDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("Silme işlemini onayla") },
                text = { Text("${selected.size} seçili öğe kalıcı olarak silinmeye çalışılacak. Devam edilsin mi?") },
                confirmButton = {
                    TextButton(onClick = {
                        confirmDelete = false
                        val targets = results.filter { it.uri in selected }
                        scope.launch {
                            val deleted = withContext(Dispatchers.IO) {
                                targets.count { f -> runCatching { DocumentFile.fromSingleUri(context, f.uri)?.delete() == true }.getOrDefault(false) }
                            }
                            results = results.filterNot { it.uri in selected }
                            selected = emptySet()
                            status = "$deleted öğe silindi."
                            history = (listOf("Silinen öğe: $deleted") + history).take(8)
                        }
                    }) { Text("Sil", color = Color.Red) }
                },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Vazgeç") } }
            )
        }
    }
}

@Composable
private fun SummaryCard(title: String, value: String, modifier: Modifier) {
    Card(modifier = modifier) {
        Column(Modifier.padding(12.dp)) {
            Text(value, color = Mint, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(title, style = MaterialTheme.typography.labelSmall, color = Color.LightGray)
        }
    }
}

private fun scan(context: Context, uri: Uri, threshold: Long): List<FoundFile> {
    val root = DocumentFile.fromTreeUri(context, uri) ?: return emptyList()
    val found = mutableListOf<FoundFile>()
    val hashes = mutableSetOf<String>()
    var visited = 0
    fun walk(folder: DocumentFile, depth: Int) {
        if (depth > 12 || visited > 15000) return
        val children = runCatching { folder.listFiles() }.getOrDefault(emptyArray())
        visited++
        if (children.isEmpty() && folder.uri != root.uri) found += FoundFile(folder.uri, folder.name ?: "Adsız klasör", 0, "Boş klasör")
        children.forEach { file ->
            if (file.isDirectory) walk(file, depth + 1)
            else if (file.isFile) {
                val name = file.name ?: "Adsız dosya"
                val size = file.length()
                if (name.endsWith(".apk", true)) found += FoundFile(file.uri, name, size, "APK")
                if (size >= threshold && threshold > 0) found += FoundFile(file.uri, name, size, "Büyük dosya")
                if (size in 1..(256L * 1024 * 1024)) {
                    val hash = runCatching {
                        context.contentResolver.openInputStream(file.uri)?.use { input ->
                            val digest = MessageDigest.getInstance("SHA-256")
                            val buffer = ByteArray(64 * 1024)
                            while (true) { val count = input.read(buffer); if (count <= 0) break; digest.update(buffer, 0, count) }
                            digest.digest().joinToString("") { "%02x".format(it) }
                        }
                    }.getOrNull()
                    if (hash != null && !hashes.add(hash)) found += FoundFile(file.uri, name, size, "Yinelenen")
                }
            }
        }
    }
    walk(root, 0)
    return found.distinctBy { it.uri to it.kind }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "%.1f GB".format(bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
    bytes >= 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

class ReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(applicationContext, "cleaner_reminders") else @Suppress("DEPRECATION") Notification.Builder(applicationContext)
        manager.notify(2401, builder.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Akıllı Temizlik PRO").setContentText("Depolama alanını kontrol etmek için tarama yapabilirsin.").build())
        return Result.success()
    }
}

private fun createChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= 26) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel("cleaner_reminders", "Temizlik hatırlatmaları", NotificationManager.IMPORTANCE_DEFAULT))
    }
}

private fun setReminder(context: Context, enabled: Boolean) {
    val work = WorkManager.getInstance(context)
    if (enabled) {
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(7, TimeUnit.DAYS).build()
        work.enqueueUniquePeriodicWork("weekly_cleaner_reminder", ExistingPeriodicWorkPolicy.UPDATE, request)
    } else work.cancelUniqueWork("weekly_cleaner_reminder")
}
