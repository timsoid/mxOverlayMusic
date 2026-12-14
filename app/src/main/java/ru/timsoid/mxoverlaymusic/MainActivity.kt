package ru.timsoid.mxoverlaymusic

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.widget.TextView
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.slider.Slider
import io.appmetrica.analytics.AppMetrica
import io.appmetrica.analytics.AppMetricaConfig

class MainActivity : AppCompatActivity() {

    // Контейнеры блоков
    private lateinit var layoutPermissions: LinearLayout
    private lateinit var layoutMainApp: LinearLayout

    // Кнопки разрешений
    private lateinit var btnGrantNotify: MaterialButton
    private lateinit var btnGrantOverlay: MaterialButton

    // Основной интерфейс
    private lateinit var btnEditMode: Button
    private lateinit var btnToggleService: MaterialButton

    // Карточки стилей
    private lateinit var cardStyleClassic: MaterialCardView
    private lateinit var cardStyleCompact: MaterialCardView
    private lateinit var cardStyleControls: MaterialCardView

    // Настройки Авто-скрытия
    private lateinit var toggleGroupAutoHide: MaterialButtonToggleGroup
    private lateinit var btnAutoHide: MaterialButton
    private lateinit var seekHideDuration: Slider

    private var isServiceRunning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // --- Инициализация AppMetrica ---
        val config = AppMetricaConfig.newConfigBuilder("b6cdd424-11db-4713-ba47-a8f71bb8fed4").build()
        AppMetrica.activate(this, config)

        setContentView(R.layout.activity_main)

        val prefs = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)

        // 1. Инициализация контейнеров
        layoutPermissions = findViewById(R.id.layoutPermissions)
        layoutMainApp = findViewById(R.id.layoutMainApp)

        // 2. Инициализация кнопок разрешений
        btnGrantNotify = findViewById(R.id.btnGrantNotify)
        btnGrantOverlay = findViewById(R.id.btnGrantOverlay)

        btnGrantNotify.setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        btnGrantOverlay.setOnClickListener {
            val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            startActivity(intent)
        }

        // 3. Инициализация основного интерфейса
        btnEditMode = findViewById(R.id.btnEditMode)
        btnToggleService = findViewById(R.id.btnToggleService)

        cardStyleClassic = findViewById(R.id.cardStyleClassic)
        cardStyleCompact = findViewById(R.id.cardStyleCompact)
        cardStyleControls = findViewById(R.id.cardStyleControls)

        toggleGroupAutoHide = findViewById(R.id.toggleGroupAutoHide)
        btnAutoHide = findViewById(R.id.btnAutoHide)
        seekHideDuration = findViewById(R.id.seekHideDuration)

        // --- Логика выбора стиля ---
        fun updateStyleCardsUI(selectedStyleId: Int) {
            val defaultStroke = Color.parseColor("#555555")
            val defaultBg = Color.parseColor("#2C2C2E")
            val activeStroke = Color.parseColor("#03DAC5")
            val activeBg = Color.parseColor("#3D4544")

            // Сброс
            arrayOf(cardStyleClassic, cardStyleCompact, cardStyleControls).forEach {
                it.strokeColor = defaultStroke
                it.setCardBackgroundColor(defaultBg)
            }

            // Подсветка
            when (selectedStyleId) {
                0 -> { cardStyleClassic.strokeColor = activeStroke; cardStyleClassic.setCardBackgroundColor(activeBg) }
                1 -> { cardStyleCompact.strokeColor = activeStroke; cardStyleCompact.setCardBackgroundColor(activeBg) }
                2 -> { cardStyleControls.strokeColor = activeStroke; cardStyleControls.setCardBackgroundColor(activeBg) }
            }
        }

        val currentStyle = prefs.getInt("styleId", 0)
        updateStyleCardsUI(currentStyle)

        // Функция для сохранения стиля, обновления UI и показа уведомления
        fun setStyleAndNotify(styleId: Int) {
            prefs.edit().putInt("styleId", styleId).apply()
            updateStyleCardsUI(styleId)

            // --- ОТПРАВКА СОБЫТИЯ в AppMetrica: Выбор дизайна ---
            val styleName = when (styleId) {
                0 -> "cardStyleClassic"
                1 -> "cardStyleCompact"
                2 -> "cardStyleControls"
                else -> "Unknown"
            }
            AppMetrica.reportEvent("Выбор_дизайна", "{\"Стиль\": \"$styleName\"}")


            if (isServiceRunning) {
                val updateIntent = Intent(this@MainActivity, MusicService::class.java).apply {
                    action = "ACTION_NORMAL_MODE"
                }
                startServiceIntent(updateIntent)
            }
        }

        cardStyleClassic.setOnClickListener { setStyleAndNotify(0) }
        cardStyleCompact.setOnClickListener { setStyleAndNotify(1) }
        cardStyleControls.setOnClickListener { setStyleAndNotify(2) }

        // --- Настройки автоскрытия ---
        val isAutoHide = prefs.getBoolean("autoHide", true)
        val hideDur = prefs.getInt("hideDuration", 5)

        seekHideDuration.value = hideDur.toFloat()
        btnAutoHide.text = "Скрывать через $hideDur сек."

        // Устанавливаем правильную кнопку при запуске
        if (isAutoHide) {
            toggleGroupAutoHide.check(R.id.btnAutoHide)
        } else {
            toggleGroupAutoHide.check(R.id.btnAlwaysShow)
        }

        // Слушатель нажатий на кнопки (Всегда / Скрывать)
        toggleGroupAutoHide.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                val autoHideEnabled = checkedId == R.id.btnAutoHide
                prefs.edit().putBoolean("autoHide", autoHideEnabled).apply()
            }
        }

        seekHideDuration.addOnChangeListener { _, value, _ ->
            val p = value.toInt()
            btnAutoHide.text = "Скрывать через $p сек."
            prefs.edit().putInt("hideDuration", p).apply()
        }

        // --- Главный рубильник ---
        isServiceRunning = prefs.getBoolean("autoStart", false)

        fun updateServiceUI() {
            if (isServiceRunning) {
                btnToggleService.text = "✓ ОВЕРЛЕЙ ВКЛЮЧЕН"
                btnToggleService.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#03DAC5"))
            } else {
                btnToggleService.text = "✗ ОВЕРЛЕЙ ВЫКЛЮЧЕН"
                btnToggleService.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#CF6679"))
            }
        }
        updateServiceUI()

        btnToggleService.setOnClickListener {
            isServiceRunning = !isServiceRunning
            prefs.edit().putBoolean("autoStart", isServiceRunning).apply()

            val serviceIntent = Intent(this, MusicService::class.java).apply {
                action = if (isServiceRunning) "ACTION_NORMAL_MODE" else "ACTION_SHUTDOWN"
            }
            startServiceIntent(serviceIntent)
            updateServiceUI()
        }

        btnEditMode.setOnClickListener {
            isServiceRunning = true
            prefs.edit().putBoolean("autoStart", true).apply()
            updateServiceUI()

            val intent = Intent(this, MusicService::class.java).apply {
                action = "ACTION_EDIT_MODE"
            }
            startServiceIntent(intent)
        }

        // --- Уведомление «Слушаю музыку» (по умолчанию выключено) ---
        val switchNotif = findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.switchServiceNotification)
        switchNotif.isChecked = prefs.getBoolean("showServiceNotification", false)
        switchNotif.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("showServiceNotification", checked).apply()
            if (checked) requestPostNotificationsIfNeeded()
            if (isServiceRunning) {
                startServiceIntent(Intent(this, MusicService::class.java).apply { action = "ACTION_NORMAL_MODE" })
            }
        }

        // --- Диагностика ---
        findViewById<MaterialButton>(R.id.btnDiagnostics).setOnClickListener {
            startActivity(Intent(this, DiagnosticsActivity::class.java))
        }

        // ========================================================
        // НОВЫЙ КОД: Переход на экран "Поддержать автора"
        // ========================================================
        val btnSupportMenu = findViewById<MaterialButton>(R.id.btnSupportMenu)
        btnSupportMenu.setOnClickListener {
            // --- ОТПРАВКА СОБЫТИЯ в AppMetrica: Открытие окна поддержки ---
            AppMetrica.reportEvent("Открытие_экрана_поддержки")

            val intent = Intent(this, SupportActivity::class.java)
            startActivity(intent)
        }
        // ========================================================
    }

    override fun onResume() {
        super.onResume()
        checkPermissions()
    }

    private fun requestPostNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }
    }

    private fun checkPermissions() {
        val hasNotify = isNotificationServiceEnabled()
        val hasOverlay = Settings.canDrawOverlays(this)
        val layoutPermissions = findViewById<LinearLayout>(R.id.layoutPermissions)
        val layoutMainApp = findViewById<LinearLayout>(R.id.layoutMainApp)
        val spacer = findViewById<View>(R.id.landscapeSpacer)
        val isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        if (isLandscape) {
            spacer.visibility = View.INVISIBLE
        } else {
            spacer.visibility = View.GONE
        }
        if (hasNotify && hasOverlay) {
            layoutPermissions.visibility = View.GONE
            layoutMainApp.visibility = View.VISIBLE
        } else {
            layoutPermissions.visibility = View.VISIBLE
            layoutMainApp.visibility = View.GONE

            updateGrantButton(btnGrantNotify, "Чтение уведомлений", hasNotify)
            updateGrantButton(btnGrantOverlay, "Поверх других окон", hasOverlay)
        }
    }

    private fun updateGrantButton(btn: MaterialButton, title: String, granted: Boolean) {
        if (granted) {
            btn.text = "✓ $title"
            btn.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#4CAF50"))
            btn.alpha = 0.6f
            btn.isEnabled = false
        } else {
            btn.text = "$title (Не выдано)"
            btn.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#2C2C2E"))
            btn.alpha = 1.0f
            btn.isEnabled = true
        }
    }

    private fun isNotificationServiceEnabled(): Boolean {
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        return flat != null && flat.contains(packageName)
    }

    private fun startServiceIntent(intent: Intent) {
        val prefs = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)
        val foreground = prefs.getBoolean("showServiceNotification", false)
        // startForegroundService обязывает сервис показать уведомление, иначе приложение упадёт
        if (foreground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }
}
