package ru.dsh.byediautostart

import android.app.Activity
import android.content.DialogInterface
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Окно загрузки, которое переживает пересоздание экрана: складывание телефона, смену оформления.
 * Загрузка меняет состояние окна, а показывает его тот экран, который сейчас открыт.
 *
 * [button] — подпись кнопки, доступной после загрузки; null — кнопки нет.
 * [onCancel] — что сделать по «Отмене»; null — окно закрыть нельзя.
 */
class DownloadWindow(
    private var title: String,
    private var message: String,
    private val button: String? = null,
    private val onCancel: (() -> Unit)? = null,
) {
    private var onButton: ((Activity) -> Unit)? = null
    private var onHost: ((Activity) -> Unit)? = null
    private var host: Activity? = null
    private var dialog: AlertDialog? = null

    fun show(activity: Activity) {
        open += this
        attach(activity)
    }

    fun progress(text: String) = onUi {
        message = text
        dialog?.setMessage(text)
    }

    /** Загружено: кнопка включается и окна не закрывает — после выдачи разрешения её нажимают ещё раз. */
    fun ready(newTitle: String, text: String, action: (Activity) -> Unit) = onUi {
        title = newTitle
        message = text
        onButton = action
        dialog?.setTitle(newTitle)
        dialog?.setMessage(text)
        bindButton()
    }

    /** Закрывает окно и выполняет [action] на открытом экране; если экран как раз пересоздаётся — на новом. */
    fun finish(action: (Activity) -> Unit) = onUi {
        hide()
        onHost = action
        runOnHost()
    }

    fun fail(text: String) = finish { Toast.makeText(it, text, Toast.LENGTH_LONG).show() }

    private fun onUi(block: () -> Unit) {
        main.post { if (this in open) block() }
    }

    private fun attach(activity: Activity) {
        if (host === activity) return
        hide()
        host = activity
        if (onHost != null) {
            runOnHost()
            return
        }
        val builder = MaterialAlertDialogBuilder(activity).setTitle(title).setMessage(message)
        if (button != null) builder.setPositiveButton(button, null)
        if (onCancel != null) {
            builder.setNegativeButton(android.R.string.cancel) { _, _ -> cancel() }
            builder.setOnCancelListener { cancel() }
        } else {
            builder.setCancelable(false)
        }
        dialog = builder.create().apply {
            setCanceledOnTouchOutside(false)
            show()
        }
        bindButton()
    }

    private fun bindButton() {
        dialog?.getButton(DialogInterface.BUTTON_POSITIVE)?.apply {
            isEnabled = onButton != null
            setOnClickListener { host?.let { screen -> onButton?.invoke(screen) } }
        }
    }

    private fun runOnHost() {
        val screen = host ?: return
        open -= this
        host = null
        onHost?.invoke(screen)
    }

    private fun cancel() {
        open -= this
        host = null
        dialog = null
        onCancel?.invoke()
    }

    /** Убирает окно с экрана; загрузку это не отменяет. */
    private fun hide() {
        dialog?.dismiss()
        dialog = null
    }

    companion object {
        private val main = Handler(Looper.getMainLooper())
        private val open = mutableListOf<DownloadWindow>()

        /** Есть незакрытое окно: его файл ещё нужен. */
        val isOpen get() = open.isNotEmpty()

        /** Экран открыт: незакрытые окна загрузки переходят на него. */
        fun attachAll(activity: Activity) = open.toList().forEach { it.attach(activity) }

        /** Экран уничтожается: окна ждут следующего. */
        fun detachAll(activity: Activity) = open.filter { it.host === activity }.forEach {
            it.hide()
            it.host = null
        }
    }
}
