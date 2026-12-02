package de.vmaxlive

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.sin

/**
 * Vordergrunddienst: haelt die Bluetooth-Verbindung, tastet alle 500 ms ab,
 * schreibt die CSV-Datei und fuettert die Oberflaeche.
 * Jede neue Verbindung (z. B. nach Aus-/Einschalten des Scooters) startet eine NEUE Sitzung:
 * neue CSV-Datei, Grafik bei 0.
 */
class ScooterService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val io = Executors.newSingleThreadExecutor()
    private val live = LiveValues()

    private var ble: BleClient? = null
    private var csv: DownloadsWriter? = null
    private var raw: DownloadsWriter? = null
    private var sampler: Job? = null
    private var poller: Job? = null
    private var sessionStartRt = 0L
    private var pausedTotalMs = 0L
    private var pauseStartRt = 0L
    private var paused = false        // manuelle Pause
    private var connLost = false      // Verbindung waehrend der Aufzeichnung verloren
    private var holdStartRt = 0L
    private var resumeWanted = false
    private var started = false
    @Volatile private var lastRaw = ""

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(LocaleHelper.wrap(base))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        when (intent?.action) {
            ACTION_PAUSE -> { setPaused(true); return START_STICKY }
            ACTION_RESUME -> { resumeRequested(); return START_STICKY }
        }
        if (!started) {
            started = true
            startWork()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        ble?.stop()
        endSession()
        scope.cancel()
        io.shutdown()
        SessionRepository.update { it.copy(link = Link.IDLE, paused = false, connLost = false) }
        super.onDestroy()
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW)
        )
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notif_text))
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
    }

    private fun startWork() {
        // Konfigurationsdatei neu einlesen und die Anzeige auf 0 zuruecksetzen (neuer Start).
        val cfgMsg = ConfigFile.load(this)
        SessionRepository.update {
            it.copy(
                sessionId = it.sessionId + 1,
                samples = emptyList(),
                csvName = null,
                lastRaw = "",
                message = cfgMsg,
                cfgRev = it.cfgRev + 1,
            )
        }
        if (AppConfig.demoMode) {
            SessionRepository.update { it.copy(message = getString(R.string.msg_demo)) }
            beginSession()
            scope.launch { demoLoop() }
            return
        }
        ble = BleClient(
            ctx = this,
            onLink = { l -> SessionRepository.update { it.copy(link = l) } },
            onReady = {
                // Nach einem Verbindungsabbruch dieselbe Sitzung (Grafik/CSV) fortsetzen; neu beginnt nur nach "Starten".
                if (sampler != null) continueAfterReconnect() else beginSession()
            },
            onLost = {
                if (sampler != null) {
                    // Aufzeichnung bleibt bestehen (Datei und Grafik); die App sucht den Scooter weiter und setzt dann fort.
                    poller?.cancel(); poller = null
                    setHold(paused, true)
                }
            },
            onData = { uuid, data -> onData(uuid, data) },
            onEvent = { msg ->
                raw?.let { w ->
                    val line = "${System.currentTimeMillis()};EVENT;$msg\r\n"
                    io.execute { runCatching { w.write(line) } }
                }
            },
            onLog = { msg ->
                Log.i(TAG, msg)
                SessionRepository.update { it.copy(message = msg) }
            },
        ).also { it.start() }
    }

    // ---------- Sitzung ----------

    private fun beginSession() {
        endSession()
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val csvName = "VMAX_VX2_Pro_$stamp.csv"
        CsvFormat.configure(this)   // CSV-Format nach App-Sprache (de: ";" und "," / sonst: "," und ".")
        csv = runCatching {
            DownloadsWriter(this, csvName, "text/csv").also { it.write("\uFEFF" + CsvFormat.header() + "\r\n") }
        }.getOrNull()
        if (AppConfig.rawLog) {
            raw = runCatching {
                DownloadsWriter(this, "VMAX_RAW_$stamp.csv", "text/csv").also {
                    it.write("\uFEFF" + (ble?.serviceDump ?: "") + (ble?.diagLog ?: ""))
                    it.write("Time_ms;Characteristic;Hex\r\n")
                }
            }.getOrNull()
        }
        sessionStartRt = SystemClock.elapsedRealtime()
        pausedTotalMs = 0L
        paused = false
        connLost = false
        resumeWanted = false
        live.reset()
        ScooterProtocol.reset()
        SessionRepository.update {
            it.copy(
                link = Link.CONNECTED,
                paused = false,
                connLost = false,
                sessionId = it.sessionId + 1,
                samples = emptyList(),
                csvName = if (csv != null) csvName else null,
                message = if (csv == null) getString(R.string.msg_csv_failed) else "",
            )
        }
        sampler = scope.launch {
            while (isActive) {
                delay(AppConfig.sampleIntervalMs)
                tick()
            }
        }
        startPolling()
    }

    private fun endSession() {
        sampler?.cancel(); sampler = null
        poller?.cancel(); poller = null
        val c = csv
        val r = raw
        csv = null
        raw = null
        if (c != null || r != null) io.execute { c?.close(); r?.close() }
    }

    private fun startPolling() {
        val client = ble ?: return
        val req = ScooterProtocol.pollRequest() ?: return
        poller = scope.launch {
            for (init in ScooterProtocol.initRequests()) {
                client.write(init.servicePrefix, init.characteristicPrefix, init.payload)
                delay(60)   // jeweils auf das Ende des vorigen Schreibzugriffs warten
            }
            while (isActive) {
                client.write(req.servicePrefix, req.characteristicPrefix, req.payload)
                delay(AppConfig.pollIntervalMs)
            }
        }
    }

    // ---------- Daten ----------

    private fun onData(uuid: UUID, data: ByteArray) {
        val hex = data.joinToString(" ") { String.format("%02X", it) }
        lastRaw = "$uuid: $hex"
        raw?.let { w ->
            val line = "${System.currentTimeMillis()};$uuid;$hex\r\n"
            io.execute { runCatching { w.write(line) } }
        }
        ScooterProtocol.parse(uuid, data)?.let { live.merge(it) }
    }

    /** Pause: keine neuen Messpunkte in Grafik und CSV; die Zeitachse zaehlt die Pause nicht mit. */
    private fun setPaused(p: Boolean) {
        if (p == paused || sampler == null) return   // nur waehrend einer laufenden Aufzeichnung
        setHold(p, connLost)
        if (!p) resumeWanted = false
    }

    private val holding: Boolean get() = paused || connLost

    /** Haelt die Aufzeichnung an (Pause oder Verbindungsverlust); diese Zeit zaehlt in der Zeitachse nicht mit. */
    private fun setHold(manualPause: Boolean, lost: Boolean) {
        val before = holding
        paused = manualPause
        connLost = lost
        val now = SystemClock.elapsedRealtime()
        if (!before && holding) holdStartRt = now
        if (before && !holding) pausedTotalMs += now - holdStartRt
        SessionRepository.update { it.copy(paused = manualPause, connLost = lost) }
    }

    /** "Weiter": sofort fortsetzen, oder bei getrennter Verbindung neu verbinden und danach automatisch fortsetzen. */
    private fun resumeRequested() {
        if (!paused || sampler == null) return
        if (ble == null || SessionRepository.state.value.link == Link.CONNECTED) {
            setPaused(false)
        } else {
            resumeWanted = true
            ble?.kick()
            SessionRepository.update { it.copy(message = getString(R.string.msg_reconnecting)) }
        }
    }

    private fun continueAfterReconnect() {
        live.reset()
        ScooterProtocol.reset()
        startPolling()
        SessionRepository.update { it.copy(message = "") }
        if (resumeWanted) {
            resumeWanted = false
            setHold(false, false)
        } else {
            setHold(paused, false)
        }
    }

    private fun tick() {
        if (holding) return
        val t = (SystemClock.elapsedRealtime() - sessionStartRt - pausedTotalMs) / 1000f
        if (!live.hasAny) {
            SessionRepository.update { it.copy(lastRaw = lastRaw) }
            return
        }
        val s = Sample(t, live.gear, live.speed, live.power, live.temp, live.soc)
        csv?.let { w ->
            val line = CsvFormat.row(System.currentTimeMillis(), s) + "\r\n"
            io.execute { runCatching { w.write(line) } }
        }
        val max = (AppConfig.maxWindowSec * 1000L / AppConfig.sampleIntervalMs).toInt() + 2
        SessionRepository.update { st ->
            val list = st.samples + s
            st.copy(
                samples = if (list.size > max) list.subList(list.size - max, list.size) else list,
                lastRaw = lastRaw,
            )
        }
    }

    private suspend fun demoLoop() {
        var i = 0
        while (scope.isActive) {
            val t = i * AppConfig.sampleIntervalMs / 1000.0
            val g = if (sin(t / 40.0) > 0.1) 2 else 1
            val speed = (g * 9.0 + 4 * sin(t / 7.0)).toFloat().coerceAtLeast(0f)
            live.merge(
                ScooterUpdate(
                    gear = g,
                    speedKmh = speed,
                    powerW = (speed * 36f + 80f * (1 + sin(t / 3.0)).toFloat()).coerceAtMost(1180f),
                    tempC = (30 + 22 * (1 - Math.exp(-t / 600.0))).toFloat(),
                    soc = (94 - t / 90.0).toFloat(),
                )
            )
            i++
            delay(AppConfig.sampleIntervalMs)
        }
    }

    companion object {
        const val ACTION_PAUSE = "de.vmaxlive.PAUSE"
        const val ACTION_RESUME = "de.vmaxlive.RESUME"
        private const val CHANNEL = "vmax_link"
        private const val TAG = "VmaxLive"
    }
}
