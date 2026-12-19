package ru.dsh.byediautostart

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryActivity : BaseScreenActivity() {
    override val screenTitle: String = "История работы"
    private val dayFormat = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private var filter = "all"

    override fun refresh() {
        contentView.removeAllViews()
        addButton(contentView, "Очистить историю") {
            MaterialAlertDialogBuilder(this)
                .setTitle("Очистить историю?")
                .setMessage("Все события истории будут удалены.")
                .setPositiveButton("Очистить") { _, _ ->
                    HistoryStore.clear(this)
                    refresh()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

        val group = MaterialButtonToggleGroup(this).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }
        val defs = listOf("all" to "Все", "start" to "ВКЛ", "stop" to "ВЫКЛ")
        val ids = defs.map { View.generateViewId() }
        defs.forEachIndexed { index, (_, label) ->
            val b = MaterialButton(this).apply {
                id = ids[index]
                text = label
                isAllCaps = false
                textSize = 13f
            }
            group.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        group.check(ids[defs.indexOfFirst { it.first == filter }.coerceAtLeast(0)])
        group.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val idx = ids.indexOf(checkedId)
            if (idx >= 0) {
                filter = defs[idx].first
                refresh()
            }
        }
        contentView.addView(group, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(8) })

        val all = HistoryStore.all(this)
        val events = if (filter == "all") all else all.filter { it.action == filter }
        hint("Показано ${events.size} из ${all.size} событий (хранится до 500). Данные никуда не отправляются.", contentView)
        if (events.isEmpty()) {
            val card = addCard("Пока пусто")
            hint("Здесь появятся включения и выключения VPN с причиной, приложением и профилем.", card)
            return
        }

        events.groupBy { dayFormat.format(Date(it.time)) }.forEach { (day, list) ->
            val body = addCard(day)
            list.forEach { e ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.TOP
                    setPadding(0, dp(7), 0, dp(7))
                }
                val action = when (e.action) {
                    "start" -> "ВКЛ"
                    "stop" -> "ВЫКЛ"
                    "keep" -> "ОСТАВЛЕН"
                    else -> e.action
                }
                val badgeColor = when (e.action) {
                    "start" -> Color.parseColor("#2E7D32")
                    "stop" -> Color.parseColor("#C62828")
                    else -> Color.parseColor("#8D6E00")
                }
                val badge = TextView(this).apply {
                    text = action
                    textSize = 11f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    background = GradientDrawable().apply {
                        setColor(badgeColor)
                        cornerRadius = dp(7).toFloat()
                    }
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                }
                row.addView(badge, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(10) })

                val text = TextView(this).apply {
                    this.text = buildString {
                        append(timeFormat.format(Date(e.time)))
                        append("  •  ")
                        append(e.reason)
                        e.packageName?.let { append("\nПриложение: ${appLabel(it)}") }
                        e.profileName?.let { append("\nПрофиль: $it") }
                    }
                    textSize = 14f
                    setTextColor(ContextCompat.getColor(this@HistoryActivity, R.color.text_primary))
                }
                row.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                body.addView(row)
            }
        }
    }

    private fun appLabel(pkg: String): String = try {
        val info = packageManager.getApplicationInfo(pkg, 0)
        packageManager.getApplicationLabel(info).toString()
    } catch (e: Exception) {
        pkg
    }
}
