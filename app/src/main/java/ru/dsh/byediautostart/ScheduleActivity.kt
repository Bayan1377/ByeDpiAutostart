package ru.dsh.byediautostart

import android.app.TimePickerDialog
import android.content.DialogInterface
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import java.util.Calendar
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class ScheduleActivity : BaseScreenActivity() {
    override val screenTitle: String = "Расписание"
    private lateinit var prefs: Prefs
    private var ruleDialog: AlertDialog? = null
    private var timeDialog: TimePickerDialog? = null
    /** Что сейчас введено в открытом окне правила; null — окно закрыто. */
    private var ruleDraft: (() -> ScheduleRule)? = null
    private val dayNames = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")

    override fun onScreenReady() {
        prefs = Prefs(this)
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        ruleDraft?.let { outState.putString(KEY_DRAFT, it().toDraft()) }
    }

    /** Телефон сложили или повернули: открываем окно правила снова, с тем же содержимым. */
    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        savedInstanceState.getString(KEY_DRAFT)?.let { ScheduleRule.fromDraft(it) }?.let { editRule(it) }
    }

    override fun onDestroy() {
        timeDialog?.dismiss()
        ruleDialog?.dismiss()
        super.onDestroy()
    }

    override fun refresh() {
        if (!::prefs.isInitialized) return
        contentView.removeAllViews()
        val enabledSwitch = MaterialSwitch(this).apply {
            text = "Расписание включено"
            isChecked = prefs.scheduleEnabled
            setOnCheckedChangeListener { _, checked ->
                prefs.scheduleEnabled = checked
                if (checked) ScheduleManager.reschedule(this@ScheduleActivity)
                else ScheduleManager.cancelAlarm(this@ScheduleActivity)
            }
        }
        contentView.addView(enabledSwitch)
        hint(
            "Правила проверяются сверху вниз: срабатывает первое подходящее. " +
                "Вне правил включается профиль «Основной». Время местное; расписание меняет профиль, " +
                "но не включает и не выключает ручной VPN.",
            contentView,
        )
        addButton(contentView, "Добавить правило") {
            editRule(ScheduleRule(UUID.randomUUID().toString(), 0x7f, 8 * 60, 18 * 60, ProfileStore.DEFAULT_ID))
        }
        val rules = ScheduleManager.load(this)
        if (prefs.scheduleEnabled) {
            val next = ScheduleManager.nextBoundary(rules, System.currentTimeMillis())
            if (next != null) hint("Следующее переключение: ${nextLabel(next)}", contentView)
        }
        if (rules.isEmpty()) {
            val body = addCard("Правил пока нет")
            hint("Добавьте интервал, например будни 08:00–18:00 → профиль «Работа».", body)
        }
        val nowCal = Calendar.getInstance()
        val today = nowCal.get(Calendar.DAY_OF_WEEK).let { if (it == Calendar.SUNDAY) 7 else it - 1 }
        val nowMinute = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)
        rules.forEach { rule ->
            val profileName = ProfileStore.get(this, prefs, rule.profileId)?.name ?: "профиль удалён"
            val activeNow = prefs.scheduleEnabled && ScheduleManager.isActive(rule, today, nowMinute)
            val body = addCard("${timeLabel(rule.startMinute)}–${timeLabel(rule.endMinute)}")
            hint("Профиль: $profileName" + if (activeNow) "  •  действует сейчас" else "", body)
            val chips = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.START
                setPadding(0, dp(4), 0, dp(4))
            }
            dayNames.forEachIndexed { index, name ->
                val on = (rule.daysMask and (1 shl index)) != 0
                val chip = TextView(this).apply {
                    text = name
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setTypeface(typeface, if (on) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (on) color(R.color.palette_on_primary) else androidx.core.content.ContextCompat.getColor(this@ScheduleActivity, R.color.text_secondary))
                    background = GradientDrawable().apply {
                        setColor(if (on) ThemeManager.accentColor(this@ScheduleActivity) else Color.TRANSPARENT)
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(1), androidx.core.content.ContextCompat.getColor(this@ScheduleActivity, R.color.card_stroke))
                    }
                    setPadding(dp(6), dp(3), dp(6), dp(3))
                }
                chips.addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(4)
                })
            }
            body.addView(chips)
            addRow(
                body,
                button("Изменить") { editRule(rule) },
                button("Удалить") { deleteRule(rule) },
            )
        }
    }

    private fun daysLabel(mask: Int): String =
        if (mask == 0x7f) "Каждый день" else dayNames.filterIndexed { i, _ -> (mask and (1 shl i)) != 0 }.joinToString(", ")

    private fun timeLabel(minute: Int): String = "%02d:%02d".format(minute / 60, minute % 60)

    private fun nextLabel(millis: Long): String {
        val target = Calendar.getInstance().apply { timeInMillis = millis }
        val now = Calendar.getInstance()
        val sameDay = target.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
            target.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        return if (sameDay) "сегодня ${fmt.format(Date(millis))}"
        else SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(millis))
    }

    private fun editRule(rule: ScheduleRule) {
        val isNew = ScheduleManager.load(this).none { it.id == rule.id }
        var daysMask = rule.daysMask
        var start = rule.startMinute
        var end = rule.endMinute
        var profileId = rule.profileId
        val ctx = this
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        layout.addView(TextView(this).apply { text = "Дни недели"; textSize = 14f })
        // Два ряда: семь флажков в один на узком экране не помещаются.
        val rows = List(2) { LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL } }
        val boxes = mutableListOf<CheckBox>()
        dayNames.forEachIndexed { i, name ->
            val cb = CheckBox(this).apply {
                text = name
                textSize = 12f
                isChecked = (daysMask and (1 shl i)) != 0
                setOnCheckedChangeListener { _, checked ->
                    daysMask = if (checked) daysMask or (1 shl i) else daysMask and (1 shl i).inv()
                }
            }
            boxes += cb
            rows[i / 4].addView(cb, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        rows[1].addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) // выравнивает три дня под четырьмя
        rows.forEach { layout.addView(it) }
        val quick = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun applyMask(mask: Int) {
            daysMask = mask
            boxes.forEachIndexed { i, cb -> cb.isChecked = (mask and (1 shl i)) != 0 }
        }
        quick.addView(button("Будни") { applyMask(0b0011111) })
        quick.addView(button("Выходные") { applyMask(0b1100000) })
        quick.addView(button("Все") { applyMask(0x7f) })
        layout.addView(quick)

        val startButton = button("Начало: ${timeLabel(start)}") {}
        val endButton = button("Конец: ${timeLabel(end)}") {}
        fun pickTime(initial: Int, onPicked: (Int) -> Unit) {
            timeDialog = TimePickerDialog(ctx, { _, h, m -> onPicked(h * 60 + m) }, initial / 60, initial % 60, true)
                .also { it.show() }
        }
        startButton.setOnClickListener {
            pickTime(start) {
                start = it
                startButton.text = "Начало: ${timeLabel(start)}"
            }
        }
        endButton.setOnClickListener {
            pickTime(end) {
                end = it
                endButton.text = "Конец: ${timeLabel(end)}"
            }
        }
        layout.addView(startButton)
        layout.addView(endButton)
        hint("Если конец раньше начала — интервал переходит через полночь. Равное время = весь день.", layout)

        layout.addView(TextView(this).apply { text = "Профиль"; textSize = 14f; setPadding(0, dp(8), 0, 0) })
        val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val profiles = ProfileStore.load(this, prefs)
        profiles.forEach { p ->
            val rb = RadioButton(this).apply {
                id = View.generateViewId()
                text = p.name
                tag = p.id
                isChecked = p.id == profileId
                setOnClickListener { profileId = p.id }
            }
            group.addView(rb)
        }
        layout.addView(group)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(if (isNew) "Новое правило" else "Изменить правило")
            .setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton("Сохранить", null)
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener {
                ruleDialog = null
                ruleDraft = null
            }
            .show()
        ruleDialog = dialog
        ruleDraft = { ScheduleRule(rule.id, daysMask, start, end, profileId) }
        // Свой обработчик: без дней окно остаётся открытым, введённое не теряется.
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            if (daysMask == 0) {
                Toast.makeText(ctx, "Выберите хотя бы один день", Toast.LENGTH_LONG).show()
            } else {
                val list = ScheduleManager.load(ctx).toMutableList()
                val idx = list.indexOfFirst { it.id == rule.id }
                val fresh = ScheduleRule(rule.id, daysMask, start, end, profileId)
                if (idx >= 0) list[idx] = fresh else list.add(fresh)
                ScheduleManager.save(ctx, list)
                if (prefs.scheduleEnabled) ScheduleManager.reschedule(ctx)
                refresh()
                dialog.dismiss()
            }
        }
    }

    private fun deleteRule(rule: ScheduleRule) {
        val list = ScheduleManager.load(this).filter { it.id != rule.id }
        ScheduleManager.save(this, list)
        if (prefs.scheduleEnabled) ScheduleManager.reschedule(this) else ScheduleManager.cancelAlarm(this)
        refresh()
    }

    private companion object {
        const val KEY_DRAFT = "rule_draft"
    }
}
