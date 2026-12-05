package de.vmaxlive

import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** Liest eine von dieser App geschriebene Mess-CSV wieder ein (deutsch: ";" und Dezimalkomma, englisch: "," und Dezimalpunkt; neue und alte Spaltentitel). */
object CsvImport {
    class Result(val samples: List<Sample>?, @StringRes val errorRes: Int?)

    fun parse(text: String): Result {
        val lines = text.removePrefix("\uFEFF").lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.isEmpty()) return Result(null, R.string.csv_err_empty)
        val sep = if (lines[0].contains(';')) ';' else ','   // deutsches (;) oder englisches (,) CSV-Format
        val head = lines[0].trim().split(sep).map { it.trim() }
        fun col(vararg names: String): Int {
            for (n in names) {
                val i = head.indexOfFirst { it.equals(n, ignoreCase = true) }
                if (i >= 0) return i
            }
            return -1
        }
        // neue Titel (ETIME, SPEED, ...) und die der frueheren Version (Zeit_s, Geschwindigkeit_kmh, ...)
        val iE = col("ETIME")
        val iT = col("Zeit_s")
        val iG = col("GEAR", "Fahrstufe")
        val iS = col("SPEED", "Geschwindigkeit_kmh")
        val iP = col("POWER", "Leistung_W")
        val iTe = col("TEMP", "Temperatur_C")
        val iSoc = col("BATT", "Akku_Prozent")
        if ((iE < 0 && iT < 0) || (iG < 0 && iS < 0 && iP < 0 && iTe < 0 && iSoc < 0)) {
            return Result(null, R.string.csv_err_format)
        }
        fun num(parts: List<String>, i: Int): Float =
            if (i < 0 || i >= parts.size) Float.NaN
            else parts[i].trim().replace(',', '.').toFloatOrNull() ?: Float.NaN

        // ETIME ist mm:ss,d (neu) bzw. mm:ss (alte Dateien; dort werden mehrere Zeilen pro Sekunde ueber das Abtastintervall aufgeteilt).
        fun etimeSec(s: String?): Float {
            val txt = s?.trim()?.replace(',', '.') ?: return -1f
            val p = txt.split(':')
            val last = p.lastOrNull()?.toFloatOrNull() ?: return -1f
            val head = p.dropLast(1).map { it.toIntOrNull() ?: return -1f }
            return when (head.size) {
                1 -> head[0] * 60 + last
                2 -> head[0] * 3600 + head[1] * 60 + last
                else -> -1f
            }
        }

        val step = AppConfig.sampleIntervalMs / 1000f
        var prevSec = -1
        var dup = 0
        val out = ArrayList<Sample>(lines.size)
        for (k in 1 until lines.size) {
            val parts = lines[k].split(sep)
            val t: Float
            if (iT >= 0) {
                t = num(parts, iT)
                if (t.isNaN()) continue
            } else {
                val raw = parts.getOrNull(iE) ?: ""
                val sec = etimeSec(raw)
                if (sec < 0f) continue
                if (raw.contains(',') || raw.contains('.')) {
                    t = sec
                } else {
                    val whole = sec.toInt()
                    if (whole == prevSec) dup++ else { dup = 0; prevSec = whole }
                    t = whole + minOf(dup * step, 0.99f)
                }
            }
            out += Sample(t, num(parts, iG), num(parts, iS), num(parts, iP), num(parts, iTe), num(parts, iSoc))
        }
        if (out.isEmpty()) return Result(null, R.string.csv_err_no_rows)
        return Result(out, null)
    }

    fun displayName(ctx: Context, uri: Uri): String {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return uri.lastPathSegment ?: ctx.getString(R.string.viewer_default_name)
    }
}

/** Ansicht einer gespeicherten CSV-Datei mit denselben Kurven wie live. */
@Composable
fun FileViewerScreen(folderRev: Int) {
    val ctx = LocalContext.current
    val folderPath = remember(folderRev) { Storage.displayPath(ctx) }
    var name by remember { mutableStateOf<String?>(null) }
    var samples by remember { mutableStateOf<List<Sample>>(emptyList()) }
    var error by remember { mutableStateOf<Int?>(null) }
    var loading by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf(0) }
    var pending by remember { mutableStateOf<Uri?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pending = uri
    }

    LaunchedEffect(pending) {
        val u = pending ?: return@LaunchedEffect
        loading = true
        error = null
        val res = withContext(Dispatchers.IO) {
            runCatching {
                ctx.contentResolver.openInputStream(u)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()?.let { CsvImport.parse(it) }
        }
        loading = false
        if (res == null) {
            error = R.string.msg_read_failed
        } else if (res.samples == null) {
            error = res.errorRes
        } else {
            samples = res.samples
            name = CsvImport.displayName(ctx, u)
            key++
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.viewer_title), color = TextColor, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Button(onClick = { picker.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.btn_open_csv)) }
        if (loading) Text(stringResource(R.string.viewer_loading), color = MutedColor, fontSize = 12.sp)
        error?.let { Text(stringResource(it), color = MutedColor, fontSize = 12.sp) }
        if (samples.isEmpty()) {
            if (!loading && error == null) {
                Text(
                    stringResource(R.string.viewer_hint, folderPath),
                    color = MutedColor, fontSize = 12.sp,
                )
            }
        } else {
            val dur = samples.last().tSec
            Text(
                stringResource(R.string.viewer_summary, name ?: "", samples.size, String.format(Locale.getDefault(), "%.1f", dur / 60f)),
                color = MutedColor, fontSize = 12.sp,
            )
            ChartsPanel(samples, key, maxWindowSec = null, followLive = false)
        }
    }
}
