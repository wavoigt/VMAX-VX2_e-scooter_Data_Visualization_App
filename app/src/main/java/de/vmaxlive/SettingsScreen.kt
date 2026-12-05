package de.vmaxlive

import androidx.compose.ui.res.stringResource
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

private fun fmtNum(v: Float): String =
    if (v == Math.round(v).toFloat()) Math.round(v).toString() else v.toString().let { if (Locale.getDefault().language == "de") it.replace('.', ',') else it }

private fun parse(s: String): Float? = s.trim().replace(',', '.').toFloatOrNull()

@Composable
fun SettingsScreen(folderRev: Int, onApplied: () -> Unit, onPickFolder: () -> Unit) {
    val ctx = LocalContext.current
    var version by remember { mutableStateOf(0) }   // erhoeht sich nach Import -> Felder neu laden
    var name by remember(version) { mutableStateOf(AppConfig.deviceName) }
    var mac by remember(version) { mutableStateOf(AppConfig.deviceMac) }
    var maxMin by remember(version) { mutableStateOf(fmtNum(AppConfig.maxGraphMin)) }
    var interval by remember(version) { mutableStateOf(AppConfig.sampleIntervalMs.toString()) }
    var speedMax by remember(version) { mutableStateOf(fmtNum(AppConfig.speedMax)) }
    var powerMax by remember(version) { mutableStateOf(fmtNum(AppConfig.powerMax)) }
    var tempMin by remember(version) { mutableStateOf(fmtNum(AppConfig.tempMin)) }
    var tempMax by remember(version) { mutableStateOf(fmtNum(AppConfig.tempMax)) }
    var rawLog by remember(version) { mutableStateOf(AppConfig.rawLog) }
    var demo by remember(version) { mutableStateOf(AppConfig.demoMode) }
    var msg by remember { mutableStateOf("") }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            val ok = runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(AppConfig.toText().toByteArray(Charsets.UTF_8)) }
            }.isSuccess
            msg = ctx.getString(if (ok) R.string.msg_exported else R.string.msg_export_failed)
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (text == null) {
                msg = ctx.getString(R.string.msg_read_failed)
            } else {
                val langBefore = AppConfig.language
                msg = AppConfig.applyText(text).first
                ConfigFile.save(ctx)
                if (AppConfig.language != langBefore) ctx.findActivity()?.recreate()
                version++
                onApplied()
            }
        }
    }

    fun save() {
        AppConfig.deviceName = name
        AppConfig.deviceMac = mac
        parse(maxMin)?.let { AppConfig.maxGraphMin = it }
        parse(interval)?.let { AppConfig.sampleIntervalMs = it.toLong() }
        parse(speedMax)?.let { AppConfig.speedMax = it }
        parse(powerMax)?.let { AppConfig.powerMax = it }
        parse(tempMin)?.let { AppConfig.tempMin = it }
        parse(tempMax)?.let { AppConfig.tempMax = it }
        AppConfig.rawLog = rawLog
        AppConfig.demoMode = demo
        ConfigFile.save(ctx)
        version++
        msg = ctx.getString(R.string.msg_saved)
        onApplied()
    }

    val num = KeyboardOptions(keyboardType = KeyboardType.Decimal)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.settings_title), color = TextColor, fontSize = 20.sp, fontWeight = FontWeight.Bold)

        Text(stringResource(R.string.folder_title), color = MutedColor, fontSize = 12.sp)
        val tree = remember(folderRev) { Storage.tree(ctx) }   // folderRev aendert sich nach der Ordnerauswahl -> Anzeige sofort aktuell
        Text(
            if (tree != null) stringResource(R.string.folder_current, Storage.label(tree))
            else stringResource(R.string.folder_none, remember(folderRev) { Storage.displayPath(ctx) }),
            color = TextColor, fontSize = 13.sp,
        )
        OutlinedButton(onClick = onPickFolder) { Text(stringResource(R.string.btn_choose_folder)) }

        Text(stringResource(R.string.lang_title), color = MutedColor, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((code, labelRes) in listOf("auto" to R.string.lang_auto, "de" to R.string.lang_de, "en" to R.string.lang_en)) {
                val selected = AppConfig.language == code
                val click: () -> Unit = {
                    if (!selected) {
                        // Sprache sofort anwenden (Activity startet neu; nicht gespeicherte Feldaenderungen gehen dabei verloren)
                        AppConfig.language = code
                        ConfigFile.save(ctx)
                        ctx.findActivity()?.recreate()
                    }
                }
                if (selected) Button(onClick = click, modifier = Modifier.weight(1f)) { Text(stringResource(labelRes)) }
                else OutlinedButton(onClick = click, modifier = Modifier.weight(1f)) { Text(stringResource(labelRes)) }
            }
        }

        OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.set_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(mac, { mac = it }, label = { Text(stringResource(R.string.set_mac)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(maxMin, { maxMin = it }, label = { Text(stringResource(R.string.set_max_graph)) }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(interval, { interval = it }, label = { Text(stringResource(R.string.set_interval)) }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())

        Text(stringResource(R.string.set_scales), color = MutedColor, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        OutlinedTextField(speedMax, { speedMax = it }, label = { Text(stringResource(R.string.set_speed_max)) }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(powerMax, { powerMax = it }, label = { Text(stringResource(R.string.set_power_max)) }, singleLine = true, keyboardOptions = num, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(tempMin, { tempMin = it }, label = { Text(stringResource(R.string.set_temp_min)) }, singleLine = true, keyboardOptions = num, modifier = Modifier.weight(1f))
            OutlinedTextField(tempMax, { tempMax = it }, label = { Text(stringResource(R.string.set_temp_max)) }, singleLine = true, keyboardOptions = num, modifier = Modifier.weight(1f))
        }

        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.set_raw_log), color = TextColor, fontSize = 14.sp)
            Switch(checked = rawLog, onCheckedChange = { rawLog = it })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.set_demo), color = TextColor, fontSize = 14.sp)
            Switch(checked = demo, onCheckedChange = { demo = it })
        }

        Button(onClick = { save() }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text(stringResource(R.string.btn_save)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { exportLauncher.launch(ctx.getString(R.string.export_filename)) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.btn_export)) }
            OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.btn_import)) }
        }
        if (msg.isNotBlank()) Text(msg, color = MutedColor, fontSize = 12.sp)
    }
}
