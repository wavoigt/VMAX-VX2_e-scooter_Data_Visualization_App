package de.vmaxlive

import android.content.Context

/**
 * Konfigurationsdatei Downloads/VMax VX2 Pro/config.ini (Schluessel=Wert, # = Kommentar).
 * Beim ersten Start wird sie mit den Standardwerten angelegt, danach bei jedem App-Start und bei jedem
 * Klick auf "Starten" eingelesen. Wer die Datei mit einem Editor aendert, braucht die App nicht neu zu installieren.
 * Der Bildschirm "Einstellungen" schreibt seine Werte ebenfalls in diese Datei.
 */
object ConfigFile {
    const val NAME = "config.ini"

    /** Liest die Datei ein. Gibt eine Meldung zurueck, wenn Zeilen nicht erkannt wurden, sonst "". */
    fun load(ctx: Context): String {
        val found = MediaFiles.find(ctx, AppConfig.DEFAULT_FOLDER, NAME)
        if (found == null) {
            // Nur einmal anlegen, damit keine Kopien "config (1).ini" entstehen, falls die Datei von einer anderen App ersetzt wurde.
            // Im gewaehlten Ordner ist die Suche zuverlaessig: dort fehlende config.ini immer anlegen.
            if (!AppConfig.configFileCreated || Storage.tree(ctx) != null) save(ctx)
            return ""
        }
        val text = runCatching {
            ctx.contentResolver.openInputStream(found.first)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        }.getOrNull() ?: return ctx.getString(R.string.cfg_file_unreadable)
        val (msg, hadBad) = AppConfig.applyText(text)
        return if (hadBad) ctx.getString(R.string.cfg_file_warn, msg) else ""
    }

    /** Schreibt die aktuellen Einstellungen in die Datei (legt sie bei Bedarf an). */
    fun save(ctx: Context) {
        val body = "\uFEFF" + AppConfig.toText()
        runCatching {
            val found = MediaFiles.find(ctx, AppConfig.DEFAULT_FOLDER, NAME)
            if (found != null) {
                ctx.contentResolver.openOutputStream(found.first, "wt")?.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            } else {
                DownloadsWriter(ctx, NAME, "application/octet-stream", AppConfig.DEFAULT_FOLDER).also {
                    it.write(body)
                    it.close()
                }
            }
        }
        AppConfig.configFileCreated = true
    }
}

/** Laedt beim App-Start die zuletzt aufgezeichnete Mess-CSV (falls vorhanden). */
object LastRecording {
    class Loaded(val name: String, val samples: List<Sample>)

    fun load(ctx: Context): Loaded? {
        // Die neueste Datei kann leer sein (z. B. Verbindung ohne Messwerte): die naechsten Dateien probieren.
        for ((uri, name) in MediaFiles.list(ctx, AppConfig.csvFolder, "VMAX_VX2_Pro_%.csv", 10)) {
            val text = runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull() ?: continue
            val all = CsvImport.parse(text).samples ?: continue
            val max = (AppConfig.maxWindowSec * 1000L / AppConfig.sampleIntervalMs).toInt() + 2
            return Loaded(name, if (all.size > max) all.subList(all.size - max, all.size) else all)
        }
        return null
    }
}
