package ru.dsh.byediautostart

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import org.json.JSONObject

class AutomationWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { updateWidget(context, appWidgetManager, it) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        updateWidget(context, appWidgetManager, appWidgetId)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val edit = sp.edit()
        appWidgetIds.forEach { edit.remove("widget_cfg_$it") }
        edit.apply()
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val widgetId = intent.getIntExtra(EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        when (intent.action) {
            ACTION_TOGGLE -> {
                val prefs = Prefs(context)
                AutomationController.setEnabled(!prefs.enabled)
            }
            ACTION_STOP -> AutomationController.stopVpnNow("Виджет: Стоп VPN")
            ACTION_OPEN -> {
                context.startActivity(
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                )
            }
        }
        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            updateWidget(context, AppWidgetManager.getInstance(context), widgetId)
        }
        updateAll(context)
    }

    companion object {
        private const val PREFS = "byedpi_autostart"
        private const val EXTRA_WIDGET_ID = "widget_id"
        const val ACTION_TOGGLE = "ru.dsh.byediautostart.WIDGET_TOGGLE"
        const val ACTION_STOP = "ru.dsh.byediautostart.WIDGET_STOP"
        const val ACTION_OPEN = "ru.dsh.byediautostart.WIDGET_OPEN"
        const val CFG_TOGGLE = "toggle"
        const val CFG_STOP = "stop"
        const val CFG_OPEN = "open"

        fun shortLabel(context: Context, action: String): String = when (action) {
            CFG_STOP -> "Стоп"
            CFG_OPEN -> "Открыть"
            else -> "Авто"
        }

        fun wideLabel(context: Context, action: String): String = when (action) {
            CFG_STOP -> "Остановить VPN"
            CFG_OPEN -> "Открыть приложение"
            else -> {
                if (!Prefs(context).enabled) "Автозапуск: выкл"
                else if (AutomationState.vpnUp) "VPN активен"
                else "Автозапуск: вкл"
            }
        }

        fun saveConfig(context: Context, widgetId: Int, wide: String, small1: String, small2: String) {
            val json = JSONObject()
                .put("wide", wide)
                .put("small1", small1)
                .put("small2", small2)
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString("widget_cfg_$widgetId", json.toString()).apply()
        }

        fun config(context: Context, widgetId: Int): Triple<String, String, String> {
            val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("widget_cfg_$widgetId", null)
            if (raw != null) {
                try {
                    val o = JSONObject(raw)
                    return Triple(
                        o.optString("wide", CFG_TOGGLE),
                        o.optString("small1", CFG_TOGGLE),
                        o.optString("small2", CFG_STOP),
                    )
                } catch (_: Exception) {
                }
            }
            return Triple(CFG_TOGGLE, CFG_TOGGLE, CFG_STOP)
        }

        fun updateAll(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, AutomationWidgetProvider::class.java))
            ids.forEach { updateWidget(context, mgr, it) }
        }

        private fun pending(context: Context, widgetId: Int, slot: Int, action: String): PendingIntent {
            val intent = Intent(context, AutomationWidgetProvider::class.java)
                .setAction(action)
                .putExtra(EXTRA_WIDGET_ID, widgetId)
            return PendingIntent.getBroadcast(
                context,
                widgetId * 10 + slot,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun actionIntent(action: String): String = when (action) {
            CFG_STOP -> ACTION_STOP
            CFG_OPEN -> ACTION_OPEN
            else -> ACTION_TOGGLE
        }

        fun updateWidget(context: Context, mgr: AppWidgetManager, widgetId: Int) {
            val views = RemoteViews(context.packageName, R.layout.widget_automation)
            val opts = mgr.getAppWidgetOptions(widgetId)
            val minWidth = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
            val wide = minWidth >= 180
            val (wideAction, small1, small2) = config(context, widgetId)
            views.setViewVisibility(R.id.widgetSmall, if (wide) View.GONE else View.VISIBLE)
            views.setViewVisibility(R.id.widgetWide, if (wide) View.VISIBLE else View.GONE)
            views.setTextViewText(R.id.widgetWide, wideLabel(context, wideAction))
            views.setTextViewText(R.id.widgetSmall1, shortLabel(context, small1))
            views.setTextViewText(R.id.widgetSmall2, shortLabel(context, small2))
            views.setOnClickPendingIntent(R.id.widgetWide, pending(context, widgetId, 0, actionIntent(wideAction)))
            views.setOnClickPendingIntent(R.id.widgetSmall1, pending(context, widgetId, 1, actionIntent(small1)))
            views.setOnClickPendingIntent(R.id.widgetSmall2, pending(context, widgetId, 2, actionIntent(small2)))
            mgr.updateAppWidget(widgetId, views)
        }
    }
}
