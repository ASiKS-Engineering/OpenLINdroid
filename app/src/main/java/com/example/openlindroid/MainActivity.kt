package com.example.openlindroid

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Rule
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.openlindroid.ui.theme.OpenLINdroidTheme
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OpenLINdroidTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    LinApp()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinApp(viewModel: LinViewModel = viewModel()) {
    val context = LocalContext.current
    val ldfPickerLauncher = rememberLauncherForActivityResult(contract = ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            val contentResolver = context.contentResolver
            val inputStream = contentResolver.openInputStream(it)
            val file = File(context.cacheDir, "temp.ldf")
            FileOutputStream(file).use { output -> inputStream?.copyTo(output) }
            viewModel.loadLdf(file)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(painter = painterResource(id = R.drawable.app_icon), contentDescription = null, modifier = Modifier.size(32.dp).clip(CircleShape), tint = Color.Unspecified)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("OpenLINdroid", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.ExtraBold)
                            Text("ASiKS-Engineering", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                },
                actions = {
                    if (viewModel.selectedMode == LinViewModel.LinMode.MONITOR) {
                        IconButton(onClick = { viewModel.isSortDescending = !viewModel.isSortDescending }) {
                            Icon(if (viewModel.isSortDescending) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward, contentDescription = "Sort")
                        }
                        IconButton(onClick = { viewModel.clearMonitor() }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear")
                        }
                    }
                    IconButton(onClick = { ldfPickerLauncher.launch("*/*") }) {
                        Icon(if (viewModel.ldfData == null) Icons.Rounded.FileOpen else Icons.Rounded.FilePresent, contentDescription = "LDF", tint = if (viewModel.ldfData != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 8.dp) {
                LinViewModel.LinMode.entries.forEach { mode ->
                    val icon = when(mode) {
                        LinViewModel.LinMode.MONITOR -> Icons.Rounded.Dvr
                        LinViewModel.LinMode.MASTER -> Icons.Rounded.SettingsInputComponent
                        LinViewModel.LinMode.SLAVE -> Icons.Rounded.SdCard
                        LinViewModel.LinMode.LOG -> Icons.Rounded.ListAlt
                        LinViewModel.LinMode.SETTINGS -> Icons.Rounded.Settings
                    }
                    NavigationBarItem(
                        selected = viewModel.selectedMode == mode,
                        onClick = { viewModel.selectedMode = mode },
                        icon = { Icon(icon, contentDescription = mode.name) },
                        label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            StatusHeader(viewModel)
            Box(modifier = Modifier.weight(1f).padding(horizontal = 16.dp)) {
                AnimatedContent(targetState = viewModel.selectedMode, label = "mode_switch") { targetMode ->
                    when (targetMode) {
                        LinViewModel.LinMode.MONITOR -> MonitorScreen(viewModel)
                        LinViewModel.LinMode.MASTER -> MasterScreen(viewModel)
                        LinViewModel.LinMode.SLAVE -> SlaveScreen(viewModel)
                        LinViewModel.LinMode.LOG -> LogScreen(viewModel)
                        LinViewModel.LinMode.SETTINGS -> SettingsScreen(viewModel)
                    }
                }
            }
        }
    }
}

@Composable
fun StatusHeader(viewModel: LinViewModel) {
    val statusColor = when(viewModel.connectionStatus) {
        "Connected to Car" -> Color(0xFF4CAF50)
        "USB Connected" -> Color(0xFFFFC107)
        "No Car Power" -> Color(0xFFE91E63)
        else -> Color(0xFFF44336)
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(statusColor))
            Spacer(Modifier.width(8.dp))
            Text(viewModel.connectionStatus, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(if (viewModel.ldfData != null) "LDF Loaded" else "Manual: ${viewModel.manualBaudRate} bps", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
fun MonitorScreen(viewModel: LinViewModel) {
    val messages = viewModel.linMessages
    
    Column(modifier = Modifier.fillMaxSize()) {
        // Table Header - Materialized
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(vertical = 8.dp)) {
                MonitorHeaderCell("Time (ms)", weight = 1.2f)
                MonitorHeaderCell("State", weight = 1.5f)
                MonitorHeaderCell("Chk", weight = 1.2f)
                MonitorHeaderCell("Header", weight = 2.0f)
                MonitorHeaderCell("Data-Byte", weight = 3.0f)
                MonitorHeaderCell("CS", weight = 0.8f)
            }
        }
        
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

        if (messages.isEmpty()) {
            EmptyState(Icons.Rounded.MonitorHeart, "No LIN messages captured yet")
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(messages, key = { it.index }) { msg ->
                    MonitorRow(msg, viewModel.firstFrameTimestamp ?: msg.timestamp)
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
            }
        }
    }
}

@Composable
fun RowScope.MonitorHeaderCell(text: String, weight: Float) {
    Box(modifier = Modifier.weight(weight).padding(horizontal = 6.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun MonitorRow(msg: LinMessage, referenceTime: Long) {
    val timeFormatted = (msg.timestamp - referenceTime).toString()
    val isNoAnswer = msg.state == "NoAnswer"
    
    val contentColor = if (isNoAnswer) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MonitorCell(timeFormatted, weight = 1.2f, color = MaterialTheme.colorScheme.outline)
        MonitorCell(
            text = if (isNoAnswer) "NoAnswer" else "OK", 
            weight = 1.5f, 
            color = contentColor,
            fontWeight = if (isNoAnswer) FontWeight.Bold else FontWeight.Normal
        )
        MonitorCell(if (isNoAnswer) "---" else msg.checksumModel, weight = 1.2f, color = MaterialTheme.colorScheme.onSurfaceVariant)
        
        // Header always visible
        MonitorCell(
            text = "00 55 ${String.format("%02X", msg.pid)}", 
            weight = 2.0f, 
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium
        )
        
        // Data
        MonitorCell(
            text = msg.data.joinToString(" ") { String.format("%02X", it) }, 
            weight = 3.0f, 
            color = contentColor
        )
        
        // Checksum
        MonitorCell(
            text = String.format("%02X", msg.checksum), 
            weight = 0.8f, 
            color = MaterialTheme.colorScheme.outline
        )
    }
}

@Composable
fun RowScope.MonitorCell(
    text: String, 
    weight: Float, 
    color: Color = MaterialTheme.colorScheme.onSurface,
    fontWeight: FontWeight = FontWeight.Normal
) {
    Box(modifier = Modifier.weight(weight).padding(horizontal = 6.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                fontSize = 11.sp,
                fontWeight = fontWeight
            ),
            color = color,
            maxLines = 1
        )
    }
}

@Composable
fun MasterScreen(viewModel: LinViewModel) {
    val ldf = viewModel.ldfData
    if (ldf == null) { EmptyState(Icons.Rounded.FileOpen, "Load LDF file to start Master tasks"); return }
    Column(modifier = Modifier.fillMaxSize()) {
        Spacer(Modifier.height(12.dp))
        Text("Publish Frames", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ldf.frames.values.toList()) { frame ->
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(frame.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                            Text("ID: 0x${String.format("%02X", frame.id)} • ${frame.size} Bytes", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
                        }
                        FilledIconButton(onClick = { viewModel.sendMasterFrame(frame.id, ByteArray(frame.size)) }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send", modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SlaveScreen(viewModel: LinViewModel) {
    val ldf = viewModel.ldfData
    if (ldf == null) { EmptyState(Icons.Rounded.FileOpen, "Load LDF file to start Slave tasks"); return }
    Column(modifier = Modifier.fillMaxSize()) {
        Spacer(Modifier.height(12.dp))
        Text("Response Configuration", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ldf.frames.values.toList()) { frame ->
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(frame.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                            Text("ID: 0x${String.format("%02X", frame.id)} • Size: ${frame.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline)
                        }
                        Button(onClick = { viewModel.setupSlaveResponse(frame.id, ByteArray(frame.size)) }, shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.Rule, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Setup")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LogScreen(viewModel: LinViewModel) {
    Column(modifier = Modifier.fillMaxSize()) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("System Logs", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.weight(1f))
            Text("${viewModel.logMessages.size} entries", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        }
        Spacer(Modifier.height(8.dp))
        Card(modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                items(viewModel.logMessages) { log ->
                    Text(log, style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, modifier = Modifier.padding(vertical = 2.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
fun SettingsScreen(viewModel: LinViewModel) {
    val context = LocalContext.current
    val baudRates = listOf("2400", "4800", "9600", "19200", "20000", "115200")
    Column(modifier = Modifier.fillMaxSize()) {
        Spacer(Modifier.height(12.dp))
        Text("Hardware Configuration", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(8.dp))
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
            Column(modifier = Modifier.padding(16.dp)) {
                ListItem(headlineContent = { Text("SmartLIN-USB V2.1") }, supportingContent = { Text("VID: 10C4 | PID: 8569") }, leadingContent = { Icon(Icons.Rounded.Memory, null) }, colors = ListItemDefaults.colors(containerColor = Color.Transparent))
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Text("Baud Rate Selection", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.height(12.dp))
                FlowRow(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    baudRates.forEach { rate -> FilterChip(selected = viewModel.manualBaudRate == rate, onClick = { viewModel.manualBaudRate = rate }, label = { Text(rate) }) }
                }
                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        val logFile = File(context.filesDir, "openlindroid.log")
                        if (logFile.exists()) {
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", logFile)
                            val viewIntent = Intent(Intent.ACTION_VIEW).apply { setDataAndType(uri, "text/plain"); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                            context.startActivity(Intent.createChooser(viewIntent, "Open Log File"))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Rounded.ListAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Open Log File Directly")
                }
            }
        }
        Spacer(modifier = Modifier.weight(1f))
        Button(
            onClick = { if (viewModel.connectionStatus != "Disconnected") viewModel.disconnect() else viewModel.connect(context) },
            modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = if (viewModel.connectionStatus == "Disconnected") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.errorContainer)
        ) {
            Icon(if (viewModel.connectionStatus == "Disconnected") Icons.Rounded.Usb else Icons.Rounded.UsbOff, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Text(if (viewModel.connectionStatus == "Disconnected") "Connect Adapter" else "Disconnect Hardware", fontWeight = FontWeight.Bold)
        }
        OutlinedButton(onClick = { viewModel.deleteLogFile() }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
            Icon(Icons.Rounded.DeleteForever, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Delete Log File")
        }
        Spacer(Modifier.height(12.dp))
        Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_HASH})", modifier = Modifier.align(Alignment.CenterHorizontally), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
fun EmptyState(icon: ImageVector, message: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            Spacer(Modifier.height(12.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
        }
    }
}
