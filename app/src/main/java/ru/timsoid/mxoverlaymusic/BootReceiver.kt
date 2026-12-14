package ru.timsoid.mxoverlaymusic


import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

class BootReceiver : BroadcastReceiver() {

    private val TAG = "mxBootReceiver"

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        Log.d(TAG, "Устройство загрузилось, action: $action")

        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == "com.htc.intent.action.QUICKBOOT_POWERON") {

            // Без уведомления сервису не нужен запуск: систему привяжет его сама как слушателя уведомлений
            val prefs = context.getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("showServiceNotification", false)) return

            // Сразу запускаем музыкальный сервис
            val serviceIntent = Intent(context, MusicService::class.java).apply {
                this.action = "ACTION_NORMAL_MODE"
            }

            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(serviceIntent)
                } else {
                    context.startService(serviceIntent)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Ошибка при запуске сервиса после загрузки: ${e.message}")
            }
        }
    }
}