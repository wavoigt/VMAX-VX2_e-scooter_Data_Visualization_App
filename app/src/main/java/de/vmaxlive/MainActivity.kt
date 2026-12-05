package de.vmaxlive

import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) { App() }
        }
    }
}

private enum class Screen(@StringRes val labelRes: Int) {
    LIVE(R.string.tab_live), FILE(R.string.tab_file), SETTINGS(R.string.tab_settings)
}

private fun requiredPermissions(): Array<String> {
    val list = mutableListOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
    return list.toTypedArray()
}

private fun btGranted(ctx: Context): Boolean =
    listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT).all {
        ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED
    }

private fun startScooterService(ctx: Context) {
    ContextCompat.startForegroundService(ctx, Intent(ctx, ScooterService::class.java))
}

private fun sendServiceAction(ctx: Context, action: String) {
    ContextCompat.startForegroundService(ctx, Intent(ctx, ScooterService::class.java).setAction(action))
}

private fun stopScooterService(ctx: Context) {
    ctx.stopService(Intent(ctx, ScooterService::class.java))
}

@Composable
private fun App() {
    val ctx = LocalContext.current
    val state by SessionRepository.state.collectAsState()
    var granted by remember { mutableStateOf(btGranted(ctx)) }
    var screenIdx by rememberSaveable { mutableStateOf(0) }   // bleibt nach Sprachwechsel (Neustart der Activity) erhalten
    val screen = Screen.entries[screenIdx]
    // Reihenfolge der besuchten Reiter fuer die "Zurueck"-Taste (bleibt nach Sprachwechsel erhalten)
    var history by rememberSaveable { mutableStateOf<List<Int>>(emptyList()) }

    // "Zurueck": in Datei/Einstellungen zum vorherigen Reiter (zuletzt zur Live-Ansicht); erst in der Live-Ansicht schliesst "Zurueck" die App
    // (die Aufzeichnung laeuft im Hintergrunddienst weiter; zum Stoppen gibt es "Beenden").
    BackHandler(enabled = screen != Screen.LIVE) {
        val prev = history.lastOrNull() ?: Screen.LIVE.ordinal
        history = history.dropLast(1)
        screenIdx = prev
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = btGranted(ctx)
        if (granted) startScooterService(ctx)
    }
    // Laedt config.ini und die zuletzt aufgezeichnete CSV (aus dem gewaehlten Ordner, sonst aus Downloads) und zeigt sie offline an.
    suspend fun loadStored() {
        val st = SessionRepository.state.value
        if (st.link != Link.IDLE || st.sessionId != 0) return
        val langBefore = AppConfig.language
        val (cfgMsg, last) = withContext(Dispatchers.IO) { ConfigFile.load(ctx) to LastRecording.load(ctx) }
        SessionRepository.update { s ->
            if (s.link != Link.IDLE || s.sessionId != 0) s
            else s.copy(
                samples = last?.samples ?: emptyList(),
                csvName = last?.name,
                message = listOfNotNull(
                    if (last != null) ctx.getString(R.string.msg_last_loaded) else null,
                    cfgMsg.ifBlank { null },
                ).joinToString(" "),
                cfgRev = s.cfgRev + 1,
            )
        }
        // config.ini kann eine andere Sprache vorgeben: Activity neu starten
        if (AppConfig.language != langBefore) ctx.findActivity()?.recreate()
    }

    // Ordnerauswahl: Zugriff dauerhaft sichern (takePersistableUriPermission) und neu laden
    val scope = rememberCoroutineScope()
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            Storage.setTree(ctx, uri)
            SessionRepository.update { it.copy(cfgRev = it.cfgRev + 1) }
            scope.launch { loadStored() }
        }
    }
    // Der Dialog oeffnet im aktuell gewaehlten Ordner (sonst im Standardordner)
    val pickFolder: () -> Unit = { folderLauncher.launch(Storage.pickerStart(ctx)) }

    // App startet OFFLINE: keine Bluetooth-Verbindung und keine Berechtigungsabfrage vor dem Klick auf "Starten".
    LaunchedEffect(Unit) {
        if (SessionRepository.state.value.samples.isEmpty()) loadStored()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(BgColor)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(Modifier.fillMaxWidth()) {
            for (s in Screen.entries) {
                TextButton(onClick = {
                    if (s.ordinal != screenIdx) {
                        history = if (s == Screen.LIVE) emptyList() else history + screenIdx
                        screenIdx = s.ordinal
                    }
                }, modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(s.labelRes),
                        color = if (screen == s) Teal else MutedColor,
                        fontWeight = if (screen == s) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
        Box(Modifier.weight(1f)) {
            when (screen) {
                Screen.LIVE -> DashboardScreen(
                    state = state,
                    onStart = { if (granted) startScooterService(ctx) else launcher.launch(requiredPermissions()) },
                    onStop = { stopScooterService(ctx) },
                    onTogglePause = {
                        sendServiceAction(ctx, if (state.paused) ScooterService.ACTION_RESUME else ScooterService.ACTION_PAUSE)
                    },
                    onPickFolder = pickFolder,
                )
                Screen.FILE -> FileViewerScreen(folderRev = state.cfgRev)
                Screen.SETTINGS -> SettingsScreen(
                    folderRev = state.cfgRev,
                    // Skalen usw. sofort uebernehmen; die Verbindung wird nicht neu gestartet (laufende Aufzeichnung bleibt erhalten)
                    onApplied = { SessionRepository.update { it.copy(cfgRev = it.cfgRev + 1) } },
                    onPickFolder = pickFolder,
                )
            }
        }
    }
}
