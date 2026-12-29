package ru.dsh.byediautostart

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log

/** VPN-приложения с открытыми командами «включить» и «выключить»: сервер выбирают в них самих. */
enum class ExtraVpnClient(val packageName: String, val repo: String) {
    /** Команды описаны на karing.app/cooperation/android_automation, работают с 1.2.20. */
    KARING("com.nebula.karing", "KaringX/karing") {
        override fun send(context: Context, on: Boolean) = context.sendBroadcast(
            Intent("$packageName.action.${if (on) "CONNECT" else "DISCONNECT"}")
                .setPackage(packageName)
                .addFlags(BROADCAST_FLAGS),
        )
    },

    /**
     * До 5.9.15 включительно любое действие, кроме CREATE_SHORTCUT, просто переключает VPN,
     * отдельные команды появятся в следующих версиях. Поэтому у провайдера стоит oneButton.
     */
    HIDDIFY("app.hiddify.com", "hiddify/hiddify-app") {
        override fun send(context: Context, on: Boolean) = context.startActivity(
            Intent("com.hiddify.app.${if (on) "CONNECT" else "DISCONNECT"}")
                .setComponent(ComponentName(packageName, "com.hiddify.hiddify.ShortcutActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
        )
    },

    /** Команда, которую v2rayNG принимает от Tasker; Default — сервер, выбранный в самом v2rayNG. */
    V2RAYNG("com.v2ray.ang", "2dust/v2rayNG") {
        override fun send(context: Context, on: Boolean) = context.sendBroadcast(
            Intent("com.twofortyfouram.locale.intent.action.FIRE_SETTING")
                .setComponent(ComponentName(packageName, "com.v2ray.ang.receiver.TaskerReceiver"))
                .putExtra(
                    "com.twofortyfouram.locale.intent.extra.BUNDLE",
                    Bundle().apply {
                        putBoolean("tasker_extra_bundle_switch", on)
                        putString("tasker_extra_bundle_guid", "Default")
                    },
                )
                .addFlags(BROADCAST_FLAGS),
        )
    },

    FLCLASH("com.follow.clash", "concord-net/FlClash") {
        override fun send(context: Context, on: Boolean) = context.startActivity(
            Intent("$packageName.action.${if (on) "START" else "STOP"}")
                .setComponent(ComponentName(packageName, "com.follow.clash.QuickActionActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
        )
    };

    protected abstract fun send(context: Context, on: Boolean)

    fun isInstalled(context: Context): Boolean = TargetPackages.isInstalled(context, packageName)

    fun start(context: Context): Boolean = trySend(context, true)

    fun stop(context: Context): Boolean = trySend(context, false)

    private fun trySend(context: Context, on: Boolean): Boolean = try {
        send(context, on)
        true
    } catch (e: Exception) {
        Log.e("ExtraVpnClient", "$name: команда не отправлена, включить=$on", e)
        false
    }

    companion object {
        private const val BROADCAST_FLAGS = Intent.FLAG_RECEIVER_FOREGROUND or Intent.FLAG_INCLUDE_STOPPED_PACKAGES
    }
}
