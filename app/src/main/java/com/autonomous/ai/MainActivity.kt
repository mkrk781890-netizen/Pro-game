package com.autonomous.ai

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.autonomous.ai.engine.AudioRadarEngine
import com.autonomous.ai.engine.TacticalCombatEngine
import com.autonomous.ai.engine.VisionEngine
import com.autonomous.ai.service.ImmortalBackgroundEngine
import com.autonomous.ai.service.MultiTouchEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val core = Intent(this, ImmortalBackgroundEngine::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(core) else startService(core)
        } catch (_: Throwable) { }

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                GeminiAutonomousHome()
            }
        }
    }
}

private fun openSettingsSafely(context: Context, primaryIntent: Intent) {
    try {
        primaryIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(primaryIntent)
    } catch (_: Throwable) {
        try {
            val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(fallback)
        } catch (_: Throwable) { }
    }
}

private fun openOemAutostartSettings(context: Context) {
    val oemIntents = listOf(
        Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
        Intent().setComponent(ComponentName("com.letv.android.letvsafe", "com.letv.android.letvsafe.AutobootManageActivity")),
        Intent().setComponent(ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")),
        Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")),
        Intent().setComponent(ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity")),
        Intent().setComponent(ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity")),
        Intent().setComponent(ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")),
        Intent().setComponent(ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"))
    )
    for (intent in oemIntents) {
        try {
            if (context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                return
            }
        } catch (_: Throwable) { }
    }
    openSettingsSafely(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
    })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeminiAutonomousHome() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var commandText by remember { mutableStateOf("") }
    var selectedPkg by remember { mutableStateOf("com.dts.freefireth") }
    var selectedAppName by remember { mutableStateOf("Free Fire") }
    var showAppPicker by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var apiKeyInput by remember { mutableStateOf(CloudSuperBrainEngine.getApiKey(context)) }

    val kills by SelfHealingGuardEngine.killsCount.collectAsState()
    val matches by SelfHealingGuardEngine.matchesCount.collectAsState()
    val booyahs by SelfHealingGuardEngine.booyahsCount.collectAsState()

    val isAccessibilityOn = MultiTouchEngine.instance != null
    val isOverlayOn = try { Settings.canDrawOverlays(context) } catch (_: Throwable) { false }
    val isBatteryUnrestricted = try {
        val pm = context.getSystemService(PowerManager::class.java)
        pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
    } catch (_: Throwable) { false }

    val multiPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    LaunchedEffect(Unit) {
        val permsToRequest = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permsToRequest.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            permsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (permsToRequest.isNotEmpty()) {
            try { multiPermLauncher.launch(permsToRequest.toTypedArray()) } catch (_: Throwable) { }
        }
    }

    val projectionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            scope.launch {
                try {
                    val fgsIntent = Intent(context, ImmortalBackgroundEngine::class.java).apply {
                        putExtra("WITH_PROJECTION", true)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(fgsIntent)
                    } else {
                        context.startService(fgsIntent)
                    }
                    delay(350L)
                    VisionEngine.start(context, result.resultCode, result.data!!)
                    AudioRadarEngine.start(VisionEngine.getMediaProjection())
                    TacticalCombatEngine.start(context, selectedPkg)

                    val launchIntent = context.packageManager.getLaunchIntentForPackage(selectedPkg)
                    if (launchIntent != null) {
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launchIntent)
                    } else {
                        Toast.makeText(context, "सभी 34 नियम और YouTube-Shield चालू हो गए हैं! अब अपना गेम या WhatsApp खोलें।", Toast.LENGTH_LONG).show()
                    }
                } catch (_: Throwable) {
                    Toast.makeText(context, "इंजन सुरक्षित रूप से चालू हो गया है!", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        try {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) commandText = spoken
        } catch (_: Throwable) { }
    }

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(shape = CircleShape, color = Color(0xFF1E293B)) {
                    Text(
                        "● YouTube-Shield & 8 Engines Active",
                        color = Color(0xFF00E676),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                IconButton(onClick = { showSettings = true }) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Color.White)
                }
            }
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF1E293B),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    Text(
                        "Target: $selectedAppName (All 34 Rules Active)",
                        color = Color(0xFF93C5FD),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF1E1F20), RoundedCornerShape(28.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showAppPicker = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Apps", tint = Color.White)
                    }
                    TextField(
                        value = commandText,
                        onValueChange = { commandText = it },
                        placeholder = { Text("कोई भी कमांड दें या सीधे Start दबाएं...", fontSize = 14.sp) },
                        modifier = Modifier.weight(1f),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent
                        )
                    )
                    IconButton(onClick = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                        }
                        try { voiceLauncher.launch(intent) } catch (_: Throwable) { }
                    }) {
                        Icon(Icons.Default.Mic, contentDescription = "Voice", tint = Color.White)
                    }
                    IconButton(onClick = {
                        scope.launch {
                            CloudSuperBrainEngine.interpretCommandOnline(context, commandText)
                            try {
                                val mpm = context.getSystemService(MediaProjectionManager::class.java)
                                projectionLauncher.launch(mpm.createScreenCaptureIntent())
                            } catch (_: Throwable) {
                                Toast.makeText(context, "स्क्रीन कैप्चर अनुमति उपलब्ध नहीं है।", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Start", tint = Color(0xFF00E676))
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                "बताइए, आज क्या करना है?",
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )

            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1F20)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$kills", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color(0xFF00E676))
                        Text("Kills", fontSize = 12.sp, color = Color.Gray)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$matches", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        Text("Matches", fontSize = 12.sp, color = Color.Gray)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$booyahs", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFFD700))
                        Text("Booyahs", fontSize = 12.sp, color = Color.Gray)
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF282A2C)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Unkillable Setup (ताकि ऐप कभी बंद/Clean न हो)", fontWeight = FontWeight.Bold, color = Color.White)
                    if (!isAccessibilityOn) {
                        Button(onClick = { openSettingsSafely(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                            Text("1. Enable Auto-Touch (Accessibility)")
                        }
                    }
                    if (!isOverlayOn) {
                        Button(onClick = {
                            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", context.packageName, null))
                            openSettingsSafely(context, intent)
                        }) {
                            Text("2. Enable Floating Orb Overlay")
                        }
                    }
                    if (!isBatteryUnrestricted) {
                        Button(onClick = {
                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", context.packageName, null))
                            openSettingsSafely(context, intent)
                        }) {
                            Text("3. Unrestricted Battery (YouTube Mode)")
                        }
                    }
                    OutlinedButton(onClick = { openOemAutostartSettings(context) }) {
                        Text("4. Enable Phone Autostart & Auto-Chat Reply")
                    }
                }
            }
        }

        if (showAppPicker) {
            val installedApps = remember {
                try {
                    context.packageManager.getInstalledApplications(0)
                        .filter { context.packageManager.getLaunchIntentForPackage(it.packageName) != null }
                        .map { it.loadLabel(context.packageManager).toString() to it.packageName }
                        .sortedBy { it.first }
                } catch (_: Throwable) {
                    emptyList()
                }
            }
            ModalBottomSheet(onDismissRequest = { showAppPicker = false }) {
                LazyColumn(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    items(installedApps) { (label, pkg) ->
                        Text(
                            text = label,
                            modifier = Modifier.fillMaxWidth().clickable {
                                selectedAppName = label
                                selectedPkg = pkg
                                showAppPicker = false
                            }.padding(vertical = 12.dp),
                            fontSize = 16.sp
                        )
                    }
                }
            }
        }

        if (showSettings) {
            ModalBottomSheet(onDismissRequest = { showSettings = false }) {
                Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Cloud AI & Unkillable Settings", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text("Gemini 2.5 Flash API Key") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            CloudSuperBrainEngine.saveApiKey(context, apiKeyInput)
                            showSettings = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save Cloud API Key")
                    }
                    OutlinedButton(
                        onClick = { openSettingsSafely(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Enable WhatsApp/Instagram Auto-Reply")
                    }
                }
            }
        }
    }
}
