package de.vmaxlive

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Zugriff auf Dateien, die diese App im oeffentlichen Ordner "Downloads" angelegt hat (MediaStore). */
object MediaFiles {
    fun relPath(folder: String): String = Environment.DIRECTORY_DOWNLOADS + "/" + folder.trim('/') + "/"

    /** Eigene Dateien im Ordner, deren Name zum LIKE-Muster passt; neueste (nach Name) zuerst. */
    fun list(ctx: Context, folder: String, nameLike: String, limit: Int): List<Pair<Uri, String>> {
        val out = ArrayList<Pair<Uri, String>>()
        val proj = arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME)
        val sel = "${MediaStore.Downloads.RELATIVE_PATH} = ? AND ${MediaStore.Downloads.DISPLAY_NAME} LIKE ?"
        ctx.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI, proj, sel,
            arrayOf(relPath(folder), nameLike), "${MediaStore.Downloads.DISPLAY_NAME} DESC",
        )?.use { c ->
            while (c.moveToNext() && out.size < limit) {
                out += ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, c.getLong(0)) to c.getString(1)
            }
        }
        return out
    }

    fun find(ctx: Context, folder: String, name: String): Pair<Uri, String>? =
        list(ctx, folder, name, 1).firstOrNull()
}

/** Schreibt eine Textdatei nach Downloads/<folder> (MediaStore, ohne Speicherberechtigung). */
class DownloadsWriter(
    ctx: Context,
    val name: String,
    mime: String,
    folder: String = AppConfig.csvFolder,
) {
    private val uri: Uri
    private var out: OutputStream?

    init {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + folder.trim('/'))
        }
        val resolver = ctx.contentResolver
        uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Datei im Downloads-Ordner konnte nicht angelegt werden")
        out = resolver.openOutputStream(uri, "w")
    }

    fun write(text: String) {
        val o = out ?: return
        o.write(text.toByteArray(Charsets.UTF_8))
        o.flush()
    }

    fun close() {
        try { out?.close() } catch (_: IOException) { }
        out = null
    }
}

/**
 * CSV-Format nach App-Sprache:
 *  - Deutsch:  Spaltentrenner ";"  Dezimaltrenner ","  ETIME mm:ss,d
 *  - Englisch: Spaltentrenner ","  Dezimaltrenner "."  ETIME mm:ss.d
 * Spalten: TIME (hh:mm:ss), ETIME, SPEED, POWER, GEAR, TEMP, BATT
 */
object CsvFormat {
    private var german = true
    private val sep: String get() = if (german) ";" else ","
    private val loc: Locale get() = if (german) Locale.GERMANY else Locale.US
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    /** Pro Aufzeichnung einmal aufrufen (Sprache der App). */
    fun configure(ctx: Context) {
        german = ctx.resources.configuration.locales[0].language == "de"
    }

    fun header(): String = listOf("TIME", "ETIME", "SPEED", "POWER", "GEAR", "TEMP", "BATT").joinToString(sep)

    private fun num(v: Float, decimals: Int): String =
        if (v.isNaN()) "" else String.format(loc, "%.${decimals}f", v)

    /** mm:ss,d bzw. mm:ss.d (eine Nachkommastelle = Zehntelsekunde) */
    private fun etime(sec: Float): String {
        val tenths = (sec * 10f + 0.001f).toInt()
        val s = tenths / 10
        return String.format(loc, "%02d:%02d%s%d", s / 60, s % 60, if (german) "," else ".", tenths % 10)
    }

    fun row(wallMs: Long, s: Sample): String = listOf(
        timeFmt.format(Date(wallMs)),
        etime(s.tSec),
        num(s.speedKmh, 1),
        num(s.powerW, 0),
        num(s.gear, 0),
        num(s.tempC, 1),
        num(s.soc, 0),
    ).joinToString(sep)
}
