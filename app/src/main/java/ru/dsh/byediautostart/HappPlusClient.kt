package ru.dsh.byediautostart

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Happ Plus (com.happ.plushap) не имеет внешнего API. Управляем его главным экраном
 * через службу доступности: центральная кнопка питания находится примерно на 32% высоты.
 */
object HappPlusClient {

    const val PACKAGE = "com.happ.plushap"
    private const val TAG = "HappPlusClient"

    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (e: Exception) {
        false
    }

    fun start(context: Context): Boolean = toggle(context)

    fun stop(context: Context): Boolean = toggle(context)

    private fun toggle(context: Context): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(PACKAGE) ?: return false
        val appContext = context.applicationContext
        return try {
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION))
            val handler = Handler(Looper.getMainLooper())
            // Жест и «Назад» по координатам — только когда сверху точно Happ Plus, иначе нажмём в чужом окне.
            // Нажатие по id кнопки потребовало бы canRetrieveWindowContent (чтение экрана всех приложений).
            handler.postDelayed({ tapWhenOnTop(handler, attemptsLeft = 3) }, 1_400L)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Не удалось открыть Happ Plus", e)
            false
        }
    }

    /** Холодный запуск Happ Plus бывает дольше 1,4 с — тогда проверяем ещё несколько раз. */
    private fun tapWhenOnTop(handler: Handler, attemptsLeft: Int) {
        if (!onTop()) {
            if (attemptsLeft > 0) {
                handler.postDelayed({ tapWhenOnTop(handler, attemptsLeft - 1) }, 700L)
            }
            return
        }
        AppWatcherService.instance?.tapAtFraction(0.5f, 0.32f)
        handler.postDelayed({
            if (onTop()) AppWatcherService.instance?.performBack()
        }, 900L)
    }

    private fun onTop(): Boolean {
        val top = AppWatcherService.instance?.topPackage()
        if (top != PACKAGE) Log.w(TAG, "Сверху $top, а не Happ Plus — нажатие пропущено")
        return top == PACKAGE
    }
}
