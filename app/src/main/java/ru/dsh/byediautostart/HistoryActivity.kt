package ru.dsh.byediautostart

import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryActivity : BaseScreenActivity() {
    override val screenTitle: String = "История работы"
    private val format = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault())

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
        val events = HistoryStore.all(this)
        hint("Последние ${events.size} событий (хранится до 500). Данные никуда не отправляются.", contentView)
        if (events.isEmpty()) {
            val card = addCard("Пока пусто")
            hint("Здесь появятся включения и выключения VPN с причиной, приложением и профилем.", card)
            return
        }
        val body = addCard("События")
        events.forEach { e ->
            val action = when (e.action) {
                "start" -> "ВКЛ"
                "stop" -> "ВЫКЛ"
                "keep" -> "ОСТАВЛЕН"
                else -> e.action
            }
            val tv = TextView(this).apply {
                text = "${format.format(Date(e.time))}  •  $action\n${e.reason}" +
                    (e.packageName?.let { "\nПриложение: ${appLabel(it)}" } ?: "") +
                    (e.profileName?.let { "\nПрофиль: $it" } ?: "")
                textSize = 14f
                setTextColor(ContextCompat.getColor(this@HistoryActivity, R.color.text_primary))
                setPadding(0, dp(8), 0, dp(8))
            }
            body.addView(tv)
        }
    }

    private fun appLabel(pkg: String): String = try {
        val info = packageManager.getApplicationInfo(pkg, 0)
        packageManager.getApplicationLabel(info).toString()
    } catch (e: Exception) {
        pkg
    }
}
