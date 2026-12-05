package de.vmaxlive

import android.content.ContentUris
import android.content.Intent
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Gewaehlter Datenordner (Ordnerauswahl) mit dauerhafter Zugriffsberechtigung (takePersistableUriPermission).
 * Der Zugriff bleibt auch nach Neuinstallation oder Schluesselwechsel (Debug -> signiert) erhalten, sobald der Ordner
 * einmal gewaehlt wurde. Ohne gewaehlten Ordner werden die Dateien wie bisher ueber MediaStore in Downloads/<csv_folder> abgelegt.
 */
object Storage {
    private const val FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    /** Der gewaehlte Ordner (Baum-URI) oder null, wenn keiner gewaehlt ist oder die Berechtigung fehlt. */
    fun tree(ctx: Context): Uri? {
        val s = AppConfig.treeUri
        if (s.isEmpty()) return null
        val uri = Uri.parse(s)
        val ok = ctx.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        }
        return if (ok) uri else null
    }

    /** Ordner merken und die Berechtigung dauerhaft sichern. */
    fun setTree(ctx: Context, uri: Uri) {
        val old = AppConfig.treeUri
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, FLAGS) }
        if (old.isNotEmpty() && old != uri.toString()) {
            runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(old), FLAGS) }
        }
        AppConfig.treeUri = uri.toString()
    }

    /** Lesbare Bezeichnung des Ordners, z. B. "primary:Download/VMax VX2 Pro". */
    fun label(tree: Uri): String = Uri.decode(DocumentsContract.getTreeDocumentId(tree))

    /** Pfad des aktuellen Datenordners zur Anzeige, z. B. "Download/VMax VX2 Pro" (gewaehlter Ordner, sonst Standardordner). */
    fun displayPath(ctx: Context): String {
        val t = tree(ctx) ?: return Environment.DIRECTORY_DOWNLOADS + "/" + AppConfig.csvFolder
        val l = label(t)
        val after = l.substringAfter(':', "")
        return if (after.isEmpty()) l else after
    }

    /** Startordner fuer den Dialog "Ordner waehlen": der aktuell gewaehlte Ordner, sonst der Standardordner. */
    fun pickerStart(ctx: Context): Uri {
        val t = tree(ctx)
        return if (t != null) DocumentsContract.buildDocumentUriUsingTree(t, DocumentsContract.getTreeDocumentId(t))
        else DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:" + Environment.DIRECTORY_DOWNLOADS + "/" + AppConfig.csvFolder)
    }

    /** Alle Dateien im gewaehlten Ordner: (Dokument-URI, Name). */
    fun children(ctx: Context, tree: Uri): List<Pair<Uri, String>> {
        val parentId = DocumentsContract.getTreeDocumentId(tree)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val out = ArrayList<Pair<Uri, String>>()
        ctx.contentResolver.query(
            childrenUri,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                out += DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)) to c.getString(1)
            }
        }
        return out
    }

    /** Neue Datei im gewaehlten Ordner anlegen. */
    fun create(ctx: Context, tree: Uri, name: String, mime: String): Uri? {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return DocumentsContract.createDocument(ctx.contentResolver, parent, mime, name)
    }
}

/** Dateisuche: im gewaehlten Ordner (falls vorhanden), sonst bei den eigenen MediaStore-Dateien in Downloads/<folder>. */
object MediaFiles {
    fun relPath(folder: String): String = Environment.DIRECTORY_DOWNLOADS + "/" + folder.trim('/') + "/"

    /** LIKE-Muster ("%" = beliebig) gegen einen Namen pruefen. */
    private fun likeMatches(like: String, name: String): Boolean =
        Regex(like.split('%').joinToString(".*") { Regex.escape(it) }, RegexOption.IGNORE_CASE).matches(name)

    /** Dateien, deren Name zum LIKE-Muster passt; neueste (nach Name) zuerst. */
    fun list(ctx: Context, folder: String, nameLike: String, limit: Int): List<Pair<Uri, String>> {
        val tree = Storage.tree(ctx)
        if (tree != null) {
            return runCatching {
                Storage.children(ctx, tree)
                    .filter { likeMatches(nameLike, it.second) }
                    .sortedByDescending { it.second }
                    .take(limit)
            }.getOrDefault(emptyList())
        }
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

/** Schreibt eine Textdatei in den gewaehlten Ordner, sonst (MediaStore) nach Downloads/<folder>. */
class DownloadsWriter(
    ctx: Context,
    val name: String,
    mime: String,
    folder: String = AppConfig.csvFolder,
) {
    private val uri: Uri
    private var out: OutputStream?

    init {
        val resolver = ctx.contentResolver
        val tree = Storage.tree(ctx)
        uri = if (tree != null) {
            Storage.create(ctx, tree, name, mime) ?: throw IOException("Datei im gewaehlten Ordner konnte nicht angelegt werden")
        } else {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + folder.trim('/'))
            }
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Datei im Downloads-Ordner konnte nicht angelegt werden")
        }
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
