package ru.dsh.byediautostart

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Кнопки виджета и постоянного уведомления. Не экспортирован: чужие приложения нажать их не могут. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AutomationController.attach(context)
        when (intent.action) {
            ACTION_TOGGLE -> AutomationController.setEnabled(!Prefs(context).enabled)
            ACTION_STOP -> AutomationController.stopVpnNow(intent.getStringExtra(EXTRA_REASON) ?: "Виджет: Стоп VPN")
            ACTION_OPEN -> context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        }
        AutomationWidgetProvider.updateAll(context)
    }

    companion object {
        const val ACTION_TOGGLE = "ru.dsh.byediautostart.WIDGET_TOGGLE"
        const val ACTION_STOP = "ru.dsh.byediautostart.WIDGET_STOP"
        const val ACTION_OPEN = "ru.dsh.byediautostart.WIDGET_OPEN"
        const val EXTRA_REASON = "reason"
    }
}
