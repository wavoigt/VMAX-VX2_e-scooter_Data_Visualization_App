package de.vmaxlive

import android.app.Application

class VmaxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        LocaleHelper.systemLocale = java.util.Locale.getDefault()
        AppConfig.init(this)
    }
}
