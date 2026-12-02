package de.vmaxlive

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import java.util.Locale

/**
 * App-Sprache: "auto" (Systemsprache), "de" oder "en" (Einstellung "language" in AppConfig / config.ini).
 * Wird in Activity und Service ueber attachBaseContext angewendet; ein Wechsel zur Laufzeit startet die Activity neu.
 */
object LocaleHelper {
    /** Systemsprache beim Start des Prozesses (fuer "auto"). */
    var systemLocale: Locale = Locale.getDefault()

    private fun chosen(): Locale = when (AppConfig.language) {
        "de" -> Locale.GERMAN
        "en" -> Locale.ENGLISH
        else -> systemLocale
    }

    fun wrap(base: Context): Context {
        val loc = chosen()
        Locale.setDefault(loc)
        if (AppConfig.language == "auto") return base
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(loc)
        return base.createConfigurationContext(cfg)
    }
}

fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
