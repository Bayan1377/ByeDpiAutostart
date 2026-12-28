package ru.dsh.byediautostart

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val prefs = Prefs(this)
        prefs.initializeDefaults()
        ProfileStore.load(this, prefs)
        ThemeManager.apply(prefs)
        Notifications.ensureChannels(this)
        AutomationController.attach(this)
        ScheduleManager.applyDue(this)
        ScheduleManager.scheduleNextAlarm(this)
        RebootReminder.check(this)
        UpdateChecker.init(this)
    }
}
