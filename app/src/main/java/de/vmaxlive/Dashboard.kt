package de.vmaxlive

import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

val BgColor = Color(0xFF0E1217)
val CardColor = Color(0xFF1A2029)
val TextColor = Color(0xFFE8EDF3)
val MutedColor = Color(0xFF9AA4B2)
val Teal = Color(0xFF4DD6C1)
private val GridV = Color(0xFF232B36)
private val GridH = Color(0xFF2F3947)
private val Green = Color(0xFF7BD88F)
private val Amber = Color(0xFFFFB454)

class ChartSpec(
    val label: String,
    val color: Color,
    val min: Float,
    val max: Float,
    val ticks: List<String>,   // 5 Eintraege, von oben nach unten
    val stepped: Boolean,
    val decimals: Int,
    val value: (Sample) -> Float,
)

private fun fmtTick(v: Float): String =
    if (abs(v - Math.round(v)) < 0.05f) Math.round(v).toString() else String.format(Locale.getDefault(), "%.1f", v)

private fun ticksOf(min: Float, max: Float): List<String> =
    (0..4).map { k -> fmtTick(max - k * (max - min) / 4f) }

/** Skalen kommen aus den Einstellungen (AppConfig), Titel aus strings.xml. */
fun buildCharts(ctx: Context): List<ChartSpec> {
    val tMin = AppConfig.tempMin
    val tMax = max(AppConfig.tempMax, tMin + 1f)
    return listOf(
        ChartSpec(ctx.getString(R.string.chart_speed), Color(0xFF4DD6C1), 0f, AppConfig.speedMax, ticksOf(0f, AppConfig.speedMax), false, 1) { it.speedKmh },
        ChartSpec(ctx.getString(R.string.chart_power), Color(0xFFFFB454), 0f, AppConfig.powerMax, ticksOf(0f, AppConfig.powerMax), false, 0) { it.powerW },
        ChartSpec(ctx.getString(R.string.chart_temp), Color(0xFFFF7A6B), tMin, tMax, ticksOf(tMin, tMax), false, 1) { it.tempC },
        ChartSpec(ctx.getString(R.string.chart_battery), Color(0xFF7BD88F), 0f, 100f, listOf("100", "75", "50", "25", "0"), false, 0) { it.soc },
        ChartSpec(ctx.getString(R.string.chart_gear), Color(0xFFB79CFF), 1f, 2f, listOf("2", "", "", "", "1"), true, 0) { it.gear },
    )
}

private fun fmt(v: Float, decimals: Int): String =
    if (v.isNaN()) "–" else String.format(Locale.getDefault(), "%.${decimals}f", v)

private fun fmtMin(sec: Float): String {
    val m = sec / 60f
    val r = Math.round(m)
    return if (abs(m - r) < 0.05f) r.toString() else String.format(Locale.getDefault(), "%.1f", m)
}

/** Live-Ansicht. Wird immer angezeigt, auch wenn der Scooter nicht verbunden ist. */
@Composable
fun DashboardScreen(
    state: SessionState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onTogglePause: () -> Unit,
    onPickFolder: () -> Unit,
) {
    val samples = state.samples
    val (chipText, chipColor) = if (state.paused && state.link != Link.IDLE) (stringResource(R.string.status_pause) to Amber) else when (state.link) {
        Link.IDLE -> stringResource(R.string.status_offline) to MutedColor
        Link.SCANNING -> stringResource(R.string.status_searching) to Amber
        Link.CONNECTING -> stringResource(R.string.status_connecting) to Amber
        Link.CONNECTED -> stringResource(R.string.status_live) to Green
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("VMAX VX2 Pro", color = TextColor, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(AppConfig.deviceName, color = MutedColor, fontSize = 12.sp)
            }
            Text(
                chipText,
                color = chipColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(chipColor.copy(alpha = 0.15f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        val ctxFolder = LocalContext.current
        val needsFolder = remember(state.cfgRev) { Storage.tree(ctxFolder) == null }
        val folderPath = remember(state.cfgRev) { Storage.displayPath(ctxFolder) }
        if (needsFolder) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardColor).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.banner_folder, folderPath), color = TextColor, fontSize = 12.sp, lineHeight = 16.sp)
                Button(onClick = onPickFolder) { Text(stringResource(R.string.btn_choose_folder)) }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            if (state.link == Link.IDLE) {
                Button(onClick = onStart) { Text(stringResource(R.string.btn_start)) }
            } else {
                Button(onClick = onTogglePause, enabled = state.link == Link.CONNECTED || state.paused) {
                    Text(stringResource(if (state.paused) R.string.btn_resume else R.string.btn_pause))
                }
                Button(onClick = onStop) { Text(stringResource(R.string.btn_stop)) }
            }
        }

        ChartsPanel(samples, state.sessionId, AppConfig.maxWindowSec.toFloat(), followLive = true)

        val csvName = state.csvName
        val sFile = if (csvName != null) stringResource(R.string.info_file, folderPath, csvName) else null
        val sNoValues = stringResource(R.string.info_no_values)
        val sOffline = stringResource(R.string.info_offline)
        val sPausedLost = stringResource(R.string.info_paused_disconnected)
        val sScanning = stringResource(R.string.info_scanning)
        val sLost = stringResource(R.string.info_connection_lost)
        val info = buildString {
            if (sFile != null) append(sFile).append('\n')
            if (state.message.isNotBlank()) append(state.message).append('\n')
            if (state.link == Link.CONNECTED && samples.isEmpty()) append(sNoValues).append('\n')
            if (state.link == Link.IDLE) append(sOffline).append('\n')
            if (state.paused && state.link != Link.CONNECTED && state.link != Link.IDLE) append(sPausedLost).append('\n')
            if (state.connLost && !state.paused && state.link != Link.CONNECTED && state.link != Link.IDLE) append(sLost).append('\n')
            if (state.link == Link.SCANNING && samples.isEmpty()) append(sScanning).append('\n')
        }
        if (info.isNotBlank()) Text(info.trim(), color = MutedColor, fontSize = 11.sp, lineHeight = 15.sp)
        Spacer(Modifier.height(8.dp))
    }
}

/**
 * Ausschnitt-Regler (von beiden Seiten) und die fuenf Kurven.
 * maxWindowSec = null: gesamter Verlauf (Dateiansicht); sonst gleitendes Fenster (Live).
 */
@Composable
fun ChartsPanel(samples: List<Sample>, resetKey: Any, maxWindowSec: Float?, followLive: Boolean) {
    val elapsed = samples.lastOrNull()?.tSec ?: 0f
    val domStart = if (maxWindowSec != null) max(0f, elapsed - maxWindowSec) else 0f
    val domEnd = max(elapsed, domStart + 5f)

    // Auswahl zuruecksetzen, sobald eine neue Sitzung beginnt (Scooter neu eingeschaltet) bzw. eine neue Datei geladen wird.
    var selStart by remember(resetKey) { mutableStateOf<Float?>(null) }
    var selEnd by remember(resetKey) { mutableStateOf<Float?>(null) }
    val a = (selStart ?: domStart).coerceIn(domStart, domEnd - 1f)
    val b = (selEnd ?: domEnd).coerceIn(a + 1f, domEnd)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.range_label, fmtMin(a), fmtMin(b)), color = MutedColor, fontSize = 12.sp)
        RangeBar(domStart, domEnd, a, b) { na, nb ->
            selStart = if (na <= domStart + 0.5f) null else na
            selEnd = if (nb >= domEnd - 0.5f) null else nb
        }
        val ctx = LocalContext.current
        for (spec in buildCharts(ctx)) {
            ChartCard(spec, samples, a, b, live = followLive && selEnd == null)
        }
    }
}

@Composable
private fun ChartCard(spec: ChartSpec, samples: List<Sample>, a: Float, b: Float, live: Boolean) {
    val tm = rememberTextMeasurer()
    val labelStyle = TextStyle(color = MutedColor, fontSize = 11.sp)
    val last = samples.lastOrNull { !spec.value(it).isNaN() }?.let(spec.value) ?: Float.NaN

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardColor)
            .padding(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Text(spec.label, color = TextColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(fmt(last, spec.decimals), color = spec.color, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Canvas(Modifier.fillMaxWidth().height(96.dp)) {
            val left = 28.dp.toPx()
            val right = size.width - 8.dp.toPx()
            val top = 6.dp.toPx()
            val bottom = size.height - 18.dp.toPx()
            val w = right - left
            val h = bottom - top

            // Gitter und Y-Beschriftung (5 Marken)
            for (k in 0..4) {
                val y = top + k * h / 4f
                drawLine(GridH, Offset(left, y), Offset(right, y), strokeWidth = 1f)
                val txt = spec.ticks[k]
                if (txt.isNotEmpty()) {
                    val r = tm.measure(txt, labelStyle)
                    drawText(r, topLeft = Offset(left - 4.dp.toPx() - r.size.width, y - r.size.height / 2f))
                }
            }
            // Gitter und X-Beschriftung (6 Marken, Minuten ohne Einheit)
            for (k in 0..5) {
                val x = left + k * w / 5f
                drawLine(GridV, Offset(x, top), Offset(x, bottom), strokeWidth = 1f)
                val r = tm.measure(fmtMin(a + k * (b - a) / 5f), labelStyle)
                drawText(r, topLeft = Offset(x - r.size.width / 2f, bottom + 3.dp.toPx()))
            }

            // Kurve (Luecken bei fehlenden Werten, ggf. Treppenform)
            val vis = samples.filter { it.tSec in a..b }
            val stride = max(1, vis.size / 500)
            val segs = mutableListOf<MutableList<Offset>>()
            var cur: MutableList<Offset>? = null
            var idx = 0
            while (idx < vis.size) {
                val s = vis[idx]
                val v = spec.value(s)
                if (v.isNaN()) {
                    cur = null
                } else {
                    val x = left + (s.tSec - a) / (b - a) * w
                    val y = bottom - (v.coerceIn(spec.min, spec.max) - spec.min) / (spec.max - spec.min) * h
                    var seg = cur
                    if (seg == null) {
                        seg = mutableListOf()
                        segs.add(seg)
                        cur = seg
                    }
                    if (spec.stepped && seg.isNotEmpty()) seg.add(Offset(x, seg.last().y))
                    seg.add(Offset(x, y))
                }
                idx += stride
            }
            for (seg in segs) {
                if (seg.size < 2) {
                    drawCircle(spec.color, 2.dp.toPx(), seg[0])
                    continue
                }
                val line = Path().apply {
                    moveTo(seg[0].x, seg[0].y)
                    for (p in seg.drop(1)) lineTo(p.x, p.y)
                }
                val fill = Path().apply {
                    moveTo(seg[0].x, bottom)
                    for (p in seg) lineTo(p.x, p.y)
                    lineTo(seg.last().x, bottom)
                    close()
                }
                drawPath(fill, spec.color.copy(alpha = 0.14f))
                drawPath(line, spec.color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            if (live) segs.lastOrNull()?.lastOrNull()?.let { drawCircle(spec.color, 3.5.dp.toPx(), it) }
        }
    }
}

/**
 * Ausschnitt-Balken: linken/rechten Griff ziehen = Grenze aendern,
 * den Balken dazwischen ziehen = den (gezoomten) Ausschnitt entlang der Zeitachse verschieben.
 */
@Composable
private fun RangeBar(domStart: Float, domEnd: Float, a: Float, b: Float, onChange: (Float, Float) -> Unit) {
    val dS by rememberUpdatedState(domStart)
    val dE by rememberUpdatedState(domEnd)
    val curA by rememberUpdatedState(a)
    val curB by rememberUpdatedState(b)
    val cb by rememberUpdatedState(onChange)

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(Unit) {
                var mode = 0   // 1 = Start, 2 = Ende, 3 = verschieben
                val inset = 12.dp.toPx()
                val slop = 24.dp.toPx()
                detectDragGestures(
                    onDragStart = { pos ->
                        val usable = size.width - 2 * inset
                        val range = (dE - dS).coerceAtLeast(1f)
                        val xa = inset + (curA - dS) / range * usable
                        val xb = inset + (curB - dS) / range * usable
                        val da = abs(pos.x - xa)
                        val db = abs(pos.x - xb)
                        mode = when {
                            da <= slop && da <= db -> 1
                            db <= slop -> 2
                            pos.x in xa..xb -> 3
                            else -> 0
                        }
                    },
                    onDrag = { change, drag ->
                        if (mode != 0) {
                            change.consume()
                            val usable = size.width - 2 * inset
                            val range = (dE - dS).coerceAtLeast(1f)
                            val d = drag.x / usable * range
                            val minSpan = min(5f, range)
                            when (mode) {
                                1 -> cb((curA + d).coerceIn(dS, max(dS, curB - minSpan)), curB)
                                2 -> cb(curA, (curB + d).coerceIn(min(dE, curA + minSpan), dE))
                                else -> {
                                    val span = curB - curA
                                    val na = (curA + d).coerceIn(dS, max(dS, dE - span))
                                    cb(na, na + span)
                                }
                            }
                        }
                    },
                )
            },
    ) {
        val inset = 12.dp.toPx()
        val usable = size.width - 2 * inset
        val range = (domEnd - domStart).coerceAtLeast(1f)
        val xa = inset + (a - domStart) / range * usable
        val xb = inset + (b - domStart) / range * usable
        val cy = size.height / 2f
        drawRoundRect(Color(0xFF222A35), Offset(inset, cy - 2.dp.toPx()), Size(usable, 4.dp.toPx()), CornerRadius(2.dp.toPx()))
        drawRoundRect(Teal.copy(alpha = 0.35f), Offset(xa, cy - 9.dp.toPx()), Size(xb - xa, 18.dp.toPx()), CornerRadius(9.dp.toPx()))
        for (x in listOf(xa, xb)) {
            drawCircle(Color(0xFF0E1217), 11.dp.toPx(), Offset(x, cy))
            drawCircle(Teal, 9.dp.toPx(), Offset(x, cy))
        }
    }
}
