package ru.timsoid.mxoverlaymusic

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import io.appmetrica.analytics.AppMetrica

class SupportActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_support)

        // --- Управление шириной (левая 1/3 экрана в альбоме) ---
        val spacer = findViewById<View>(R.id.landscapeSpacer)
        val isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

        if (isLandscape) {
            spacer.visibility = View.INVISIBLE // Распорка занимает место (2/3 экрана)
        } else {
            spacer.visibility = View.GONE // Распорка исчезает, контент на весь экран
        }
        // --------------------------------------------------------

        val btnBack = findViewById<Button>(R.id.btnBack)
        val btnBankLink = findViewById<Button>(R.id.btnBankLink)

        // Логика кнопки "Назад"
        btnBack.setOnClickListener {
            finish()
        }

        // Логика кнопки банка
        btnBankLink.setOnClickListener {
            // ОТПРАВКА СОБЫТИЯ в AppMetrica: Реальный переход по ссылке банка
            AppMetrica.reportEvent("Переход_по_ссылке_банка")

            val url = "https://pay.cloudtips.ru/p/e2ad2fdd" // Ваша ссылка
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        }
    }
}