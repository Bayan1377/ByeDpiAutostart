package ru.dsh.byediautostart

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import com.google.android.material.button.MaterialButton

class WidgetConfigActivity : BaseScreenActivity() {
    override val screenTitle: String = "Настроить виджет"
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var wide = AutomationWidgetProvider.CFG_TOGGLE
    private var small1 = AutomationWidgetProvider.CFG_TOGGLE
    private var small2 = AutomationWidgetProvider.CFG_STOP

    override fun onScreenReady() {
        widgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val cfg = AutomationWidgetProvider.config(this, widgetId)
        wide = cfg.first
        small1 = cfg.second
        small2 = cfg.third
        hint(
            "Виджет 1×1 показывает две кнопки, виджет 2×1 — одну широкую. " +
                "Изменить размер можно на рабочем столе. Нажмите «Сохранить».",
            contentView,
        )
        addChoosers("Широкая кнопка (2×1)", wide) { wide = it }
        addChoosers("Верхняя кнопка (1×1)", small1) { small1 = it }
        addChoosers("Нижняя кнопка (1×1)", small2) { small2 = it }
        addButton(contentView, "Сохранить") { save() }
    }

    private fun addChoosers(title: String, current: String, onPick: (String) -> Unit) {
        val body = addCard(title)
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val options = listOf(
            AutomationWidgetProvider.CFG_TOGGLE to "Переключить автоматизацию",
            AutomationWidgetProvider.CFG_STOP to "Остановить VPN",
            AutomationWidgetProvider.CFG_OPEN to "Открыть приложение",
        )
        options.forEach { (value, label) ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = label
                tag = value
                isChecked = value == current
                buttonTintList = ColorStateList.valueOf(ThemeManager.accentColor(this@WidgetConfigActivity))
                setOnClickListener { onPick(value) }
            }
            group.addView(rb)
        }
        body.addView(group)
    }

    private fun save() {
        AutomationWidgetProvider.saveConfig(this, widgetId, wide, small1, small2)
        AutomationWidgetProvider.updateWidget(this, AppWidgetManager.getInstance(this), widgetId)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        setResult(RESULT_OK, result)
        finish()
    }
}
