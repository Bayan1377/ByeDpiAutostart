package ru.dsh.byediautostart

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryActivity : BaseScreenActivity() {
    override val screenTitle: String = "История"
    override val navItem = R.id.nav_history
    override val screenIcon = R.drawable.ic_history
    private val dayFormat = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault())
    private var filter = 0
    private var limit = PAGE

    override fun refresh() {
        contentView.removeAllViews()
        val all = HistoryStore.all(this)
        val action = listOf(null, "start", "stop")[filter]
        val events = if (action == null) all else all.filter { it.action == action }

        choices(contentView, listOf("Все", "Включения", "Выключения"), filter) {
            filter = it
            limit = PAGE
            refresh()
        }
        if (all.isNotEmpty()) addButton(contentView, "Очистить") { confirmClear() }
        hint("Показано ${minOf(limit, events.size)} из ${events.size} событий (хранится до 500). Данные никуда не отправляются.", contentView)
        if (events.isEmpty()) {
            val card = addCard("Пока пусто")
            hint("Здесь появятся включения и выключения VPN с причиной, приложением и профилем.", card)
            return
        }
        events.take(limit).groupBy { dayFormat.format(Date(it.time)) }.forEach { (day, list) ->
            val body = addCard(day)
            list.forEach { addHistoryRow(body, it) }
        }
        if (events.size > limit) {
            addButton(contentView, "Показать ещё") {
                limit += PAGE
                refresh()
            }
        }
    }

    private fun confirmClear() {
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

    private companion object {
        const val PAGE = 100
    }
}
