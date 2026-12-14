package ru.timsoid.mxoverlaymusic

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

class DiagnosticsActivity : AppCompatActivity() {

    private lateinit var txtDiagnostics: TextView
    private val uiHandler = Handler(Looper.getMainLooper())
    private var rebindRequested = false

    private val refresh = object : Runnable {
        override fun run() {
            txtDiagnostics.text = buildReport()
            uiHandler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_diagnostics)
        txtDiagnostics = findViewById(R.id.txtDiagnostics)

        findViewById<MaterialButton>(R.id.btnShareDiagnostics).setOnClickListener {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "mxOverlayMusic: диагностика")
                putExtra(Intent.EXTRA_TEXT, buildReport())
            }
            startActivity(Intent.createChooser(send, "Отправить диагностику"))
        }

        findViewById<MaterialButton>(R.id.btnCopyDiagnostics).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("mxOverlayMusic diagnostics", buildReport()))
            Toast.makeText(this, "Скопировано", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        uiHandler.post(refresh)
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(refresh)
    }

    private fun isNotificationServiceEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        return flat != null && flat.contains(packageName)
    }

    private fun buildReport(): String {
        val enabled = isNotificationServiceEnabled()
        val overlay = Settings.canDrawOverlays(this)

        // Доступ выдан, а система не привязала слушатель (бывает на EMUI/MIUI): просим переподключить
        if (enabled && !MusicService.listenerConnected && !rebindRequested) {
            rebindRequested = true
            try {
                NotificationListenerService.requestRebind(ComponentName(this, MusicService::class.java))
            } catch (e: Exception) {}
        }
        if (MusicService.listenerConnected) rebindRequested = false

        val prefs = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)
        val versionName = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "?" }
        fun yn(b: Boolean) = if (b) "да" else "НЕТ"

        val sb = StringBuilder()
        sb.append("mxOverlayMusic $versionName\n")
        sb.append("Устройство: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
        sb.append("Доступ к уведомлениям выдан: ${yn(enabled)}\n")
        sb.append("Поверх окон выдан: ${yn(overlay)}\n")
        sb.append("Оверлей включён: ${yn(prefs.getBoolean("autoStart", false))}\n")
        sb.append("Уведомление в шторке: ${yn(prefs.getBoolean("showServiceNotification", false))}\n")
        sb.append("Сервис запущен: ${yn(MusicService.serviceAlive)}\n")
        sb.append("Слушатель подключён системой: ${yn(MusicService.listenerConnected)}\n")
        sb.append("MediaSession API: ${MusicService.sessionApiState}\n")
        sb.append("Активных медиасессий: ${MusicService.sessionsCount}")
        if (MusicService.sessionPackages.isNotEmpty()) sb.append(" (${MusicService.sessionPackages})")
        sb.append("\n")
        sb.append("Уведомлений получено: ${MusicService.notifTotal}, медиа: ${MusicService.notifMedia}")
        if (MusicService.lastMediaNotifPackage.isNotEmpty()) sb.append(" (${MusicService.lastMediaNotifPackage})")
        sb.append("\n")
        sb.append("Последний трек: ${MusicService.lastTrack.ifEmpty { "-" }}")
        if (MusicService.lastSource.isNotEmpty()) sb.append(" [${MusicService.lastSource}]")
        sb.append("\n")
        sb.append("Последнее событие: ${MusicService.lastEvent.ifEmpty { "-" }}\n")
        sb.append("Лайк - ${MusicService.likeInfo.ifEmpty { "-" }}\n")
        sb.append("Лайк, последнее нажатие: ${MusicService.likeResult.ifEmpty { "-" }}")
        return sb.toString()
    }
}
