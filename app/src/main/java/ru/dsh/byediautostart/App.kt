package ru.dsh.byediautostart

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val prefs = Prefs(this)
        prefs.initializeDefaults()
        ThemeManager.apply(prefs)
        Notifications.ensureChannels(this)
        AutomationController.attach(this)
        UpdateChecker.init(this)
    }
}
