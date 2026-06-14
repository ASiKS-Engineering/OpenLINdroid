package com.example.openlindroid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.openlindroid.ui.theme.OpenLINdroidTheme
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
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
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
    val ldfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let {
            val contentResolver = context.contentResolver
            val inputStream = contentResolver.openInputStream(it)
            val file = File(context.cacheDir, "temp.ldf")
            FileOutputStream(file).use { output ->
                inputStream?.copyTo(output)
            }
            viewModel.loadLdf(file)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { 
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(id = R.drawable.app_icon),
                                contentDescription = null,
                                modifier = Modifier.size(28.dp).clip(CircleShape),
                                tint = Color.Unspecified
                            )
                            Spacer(Modifier.width(12.dp))
                            Text("OpenLINdroid", fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "by ASiKS-Engineering",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.padding(start = 40.dp)
                        )
                    }
                },
                actions = {
                    if (viewModel.selectedMode == LinViewModel.LinMode.MONITOR && viewModel.linMessages.isNotEmpty()) {
                        IconButton(onClick = { viewModel.clearMonitor() }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear Monitor")
                        }
                    }
                    IconButton(onClick = {
                        if (viewModel.connectionStatus == "Connected") {
                            viewModel.disconnect()
                        } else {
                            viewModel.connect(context)
                        }
                    }) {
                        Icon(
                            if (viewModel.connectionStatus == "Connected") Icons.Rounded.UsbOff else Icons.Rounded.Usb,
                            contentDescription = "Connection",
                            tint = if (viewModel.connectionStatus == "Connected") MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            
            // Status Summary Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (viewModel.connectionStatus == "Connected") Color.Green else Color.Red)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        viewModel.connectionStatus,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    
                    Spacer(Modifier.weight(1f))
                    
                    if (viewModel.ldfData != null) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.padding(start = 8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
                                Icon(Icons.Rounded.FilePresent, contentDescription = null, modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    "v${viewModel.ldfData?.protocolVersion}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(12.dp))
            
            // Load LDF Action
            OutlinedButton(
                onClick = { ldfPickerLauncher.launch("*/*") },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium
            ) {
                Icon(Icons.Rounded.FileUpload, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (viewModel.ldfData == null) "Load LDF File" else "Reload LDF")
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            
            // Mode Selector
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                LinViewModel.LinMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = viewModel.selectedMode == mode,
                        onClick = { viewModel.selectedMode = mode },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = LinViewModel.LinMode.entries.size),
                        icon = {}
                    ) {
                        Text(mode.name, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            
            // Content area
            Box(modifier = Modifier.weight(1f)) {
                when (viewModel.selectedMode) {
                    LinViewModel.LinMode.MONITOR -> MonitorScreen(viewModel)
                    LinViewModel.LinMode.MASTER -> MasterScreen(viewModel)
                    LinViewModel.LinMode.SLAVE -> SlaveScreen(viewModel)
                }
            }
            
            Spacer(modifier = Modifier.height(8.dp))
            
            // Logs Section (Collapsible placeholder)
            var showLogs by remember { mutableStateOf(false) }
            Column {
                TextButton(
                    onClick = { showLogs = !showLogs },
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("System Logs", style = MaterialTheme.typography.labelMedium)
                        Icon(if (showLogs) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
                    }
                }
                AnimatedVisibility(visible = showLogs) {
                    Card(
                        modifier = Modifier.height(120.dp).fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        LazyColumn(modifier = Modifier.padding(8.dp)) {
                            items(viewModel.logMessages) { log ->
                                Text(log, style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                            }
                        }
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            
            // Build Info
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.GIT_HASH})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
                Text(
                    "Built: ${BuildConfig.BUILD_TIME}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
fun MonitorScreen(viewModel: LinViewModel) {
    val sdf = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()) }
    
    Column {
        Text("Live Bus Traffic", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(8.dp))
        if (viewModel.linMessages.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No messages captured yet", color = MaterialTheme.colorScheme.outline)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(viewModel.linMessages) { msg ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (msg.direction == LinMessage.MessageDirection.SENT) 
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f) 
                            else MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (msg.direction == LinMessage.MessageDirection.SENT) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = if (msg.direction == LinMessage.MessageDirection.SENT) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "ID: 0x${String.format("%02X", msg.id)}",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Spacer(Modifier.width(8.dp))
                                if (msg.frameName != null) {
                                    Text(
                                        msg.frameName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                Text(
                                    sdf.format(Date(msg.timestamp)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                msg.data.joinToString(" ") { String.format("%02X", it) },
                                style = MaterialTheme.typography.bodyLarge,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                letterSpacing = 2.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MasterScreen(viewModel: LinViewModel) {
    val ldf = viewModel.ldfData
    if (ldf == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Please load an LDF file to use Master Mode", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    
    Column {
        Text("Master Controller", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ldf.frames.values.toList()) { frame ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { /* Could show details */ }
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(frame.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "ID: 0x${String.format("%02X", frame.id)} | Length: ${frame.size} bytes",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { viewModel.sendMasterFrame(frame.id, ByteArray(frame.size)) },
                            colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send", tint = MaterialTheme.colorScheme.onPrimaryContainer)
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
    if (ldf == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Please load an LDF file to use Slave Mode", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }

    Column {
        Text("Slave Emulation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(4.dp))
        Text("Configure response data for specific headers", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
        Spacer(modifier = Modifier.height(12.dp))
        
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ldf.frames.values.toList()) { frame ->
                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(frame.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "ID: 0x${String.format("%02X", frame.id)} | Size: ${frame.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = { viewModel.setupSlaveResponse(frame.id, ByteArray(frame.size)) },
                            shape = MaterialTheme.shapes.small,
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Icon(Icons.Rounded.Rule, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Set Resp")
                        }
                    }
                }
            }
        }
    }
}
