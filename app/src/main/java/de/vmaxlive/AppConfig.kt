package de.vmaxlive

import android.content.Context
import android.content.SharedPreferences
import java.util.Locale

/**
 * Alle einstellbaren Parameter. Gespeichert in den App-Einstellungen (Bildschirm "Einstellungen"),
 * zusaetzlich als Textdatei exportier-/importierbar (toText/applyText).
 */
object AppConfig {
    /** Standardordner in Downloads (CSV, Rohdaten und config.ini). */
    const val DEFAULT_FOLDER = "VMax VX2 Pro"

    private var prefs: SharedPreferences? = null
    private var appCtx: Context? = null

    private fun tr(id: Int, vararg a: Any): String = appCtx?.let { LocaleHelper.wrap(it).getString(id, *a) } ?: ""

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        if (prefs == null) prefs = ctx.applicationContext.getSharedPreferences("vmax_config", Context.MODE_PRIVATE)
    }

    private fun str(k: String, d: String) = prefs?.getString(k, d) ?: d
    private fun flt(k: String, d: Float) = prefs?.getFloat(k, d) ?: d
    private fun lng(k: String, d: Long) = prefs?.getLong(k, d) ?: d
    private fun bool(k: String, d: Boolean) = prefs?.getBoolean(k, d) ?: d
    private fun put(k: String, v: Any) {
        val e = prefs?.edit() ?: return
        when (v) {
            is String -> e.putString(k, v)
            is Float -> e.putFloat(k, v)
            is Long -> e.putLong(k, v)
            is Boolean -> e.putBoolean(k, v)
        }
        e.apply()
    }

    /** Bluetooth-Name bzw. Adresse des Scooters. */
    var deviceName: String
        get() = str("device_name", "HW_ZA692210")
        set(v) = put("device_name", v.trim())
    var deviceMac: String
        get() = str("device_mac", "BF:01:13:09:37:80")
        set(v) = put("device_mac", v.trim().uppercase(Locale.ROOT))

    /** Maximal angezeigte Dauer in Minuten (danach gleitendes Fenster). */
    var maxGraphMin: Float
        get() = flt("max_graph_minutes", 60f)
        set(v) = put("max_graph_minutes", v.coerceIn(1f, 180f))
    val maxWindowSec: Int get() = (maxGraphMin * 60f).toInt()

    /** Abtastrate fuer Grafik und CSV. */
    var sampleIntervalMs: Long
        get() = lng("sample_interval_ms", 500L)
        set(v) = put("sample_interval_ms", v.coerceIn(100L, 5000L))

    /** Abfrageintervall, falls der Scooter nur auf Anfrage antwortet (ScooterProtocol.pollRequest). */
    var pollIntervalMs: Long
        get() = lng("poll_interval_ms", 500L)
        set(v) = put("poll_interval_ms", v.coerceIn(100L, 5000L))

    /** Hex-Inhalt der zyklischen Anfrage an den Scooter (leer = keine Anfrage). */
    var pollHex: String
        get() = str("poll_hex", "A5 02 FD 5A")
        set(v) = put("poll_hex", v.trim())

    /** Zusaetzliche Rohdaten-Datei in Downloads (zum Entschluesseln des Protokolls). */
    var rawLog: Boolean
        get() = bool("raw_log", false)
        set(v) = put("raw_log", v)

    /** Simulierte Werte ohne Bluetooth (Test). */
    var demoMode: Boolean
        get() = bool("demo_mode", false)
        set(v) = put("demo_mode", v)

    /** Per Ordnerauswahl gewaehlter Datenordner (Baum-URI, mit takePersistableUriPermission gesichert). Leer = keiner. */
    var treeUri: String
        get() = str("tree_uri", "")
        set(v) = put("tree_uri", v)

    /** App-Sprache: "auto" (Systemsprache), "de" oder "en". */
    var language: String
        get() = str("language", "auto")
        set(v) = put("language", if (v == "de" || v == "en") v else "auto")

    /** Unterordner in Downloads fuer die Mess-CSV und die Rohdaten-Datei. */
    var csvFolder: String
        get() = str("csv_folder", DEFAULT_FOLDER)
        set(v) = put("csv_folder", v.replace('\\', '/').trim().trim('/').ifEmpty { DEFAULT_FOLDER })

    /** Merker, dass config.ini schon einmal angelegt wurde. */
    var configFileCreated: Boolean
        get() = bool("config_file_created", false)
        set(v) = put("config_file_created", v)

    // Skalen der Kurven
    var speedMax: Float
        get() = flt("speed_max_kmh", 32f)
        set(v) = put("speed_max_kmh", v.coerceAtLeast(1f))
    var powerMax: Float
        get() = flt("power_max_w", 900f)
        set(v) = put("power_max_w", v.coerceAtLeast(1f))
    var tempMin: Float
        get() = flt("temp_min_c", 0f)
        set(v) = put("temp_min_c", v)
    var tempMax: Float
        get() = flt("temp_max_c", 80f)
        set(v) = put("temp_max_c", v)

    private fun n(v: Float): String =
        if (v == Math.round(v).toFloat()) Math.round(v).toString() else String.format(Locale.US, "%s", v)

    /** Einstellungen als menschenlesbare Textdatei (Schluessel=Wert). */
    fun toText(): String = listOf(
        tr(R.string.cfg_comment_1),
        tr(R.string.cfg_comment_2, appCtx?.let { Storage.displayPath(it) } ?: DEFAULT_FOLDER),
        "device_name=$deviceName",
        "device_mac=$deviceMac",
        "max_graph_minutes=${n(maxGraphMin)}",
        "sample_interval_ms=$sampleIntervalMs",
        "poll_interval_ms=$pollIntervalMs",
        "raw_log=$rawLog",
        "# language: auto, de or en",
        "language=$language",
        "demo_mode=$demoMode",
        "poll_hex=$pollHex",
        "csv_folder=$csvFolder",
        "speed_max_kmh=${n(speedMax)}",
        "power_max_w=${n(powerMax)}",
        "temp_min_c=${n(tempMin)}",
        "temp_max_c=${n(tempMax)}",
    ).joinToString("\n") + "\n"

    /** Liest eine solche Textdatei ein. Gibt (Meldung fuer den Benutzer, Zeilen nicht erkannt?) zurueck. */
    fun applyText(text: String): Pair<String, Boolean> {
        var count = 0
        val bad = mutableListOf<String>()
        for (raw in text.removePrefix("\uFEFF").lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val i = line.indexOf('=')
            if (i <= 0) { bad += line; continue }
            val k = line.substring(0, i).trim()
            val v = line.substring(i + 1).trim()
            val f = v.replace(',', '.').toFloatOrNull()
            val ok = when (k) {
                "device_name" -> { deviceName = v; true }
                "device_mac" -> { deviceMac = v; true }
                "max_graph_minutes" -> f?.let { maxGraphMin = it; true } ?: false
                "sample_interval_ms" -> f?.let { sampleIntervalMs = it.toLong(); true } ?: false
                "poll_interval_ms" -> f?.let { pollIntervalMs = it.toLong(); true } ?: false
                "raw_log" -> { rawLog = v.equals("true", true); true }
                "demo_mode" -> { demoMode = v.equals("true", true); true }
                "language" -> if (v.lowercase() in listOf("auto", "de", "en")) { language = v.lowercase(); true } else false
                "poll_hex" -> { pollHex = v; true }
                "csv_folder" -> { csvFolder = v; true }
                "speed_max_kmh" -> f?.let { speedMax = it; true } ?: false
                "power_max_w" -> f?.let { powerMax = it; true } ?: false
                "temp_min_c" -> f?.let { tempMin = it; true } ?: false
                "temp_max_c" -> f?.let { tempMax = it; true } ?: false
                else -> false
            }
            if (ok) count++ else bad += line
        }
        return if (bad.isEmpty()) tr(R.string.cfg_applied, count) to false
        else tr(R.string.cfg_applied_bad, count, bad.joinToString(" | ")) to true
    }
}
