package ru.timsoid.mxoverlaymusic

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.Rating
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.util.Log
import android.view.*
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import android.content.pm.ServiceInfo
import android.provider.Settings
import android.widget.SeekBar

class MusicService : NotificationListenerService() {

    private val TAG = "mxMusicOverlay"
    private val CHANNEL_ID = "mx_overlay_channel_min"
    private val NOTIFICATION_ID = 1337

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var controlView: View? = null
    private var overlayParams: WindowManager.LayoutParams? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var bgThread: HandlerThread
    private lateinit var bgHandler: Handler

    private var currentStyleId: Int = -1
    private var isEditMode = false
    private var isHiddenByUser: Boolean = false

    private var initialX = 0; private var initialY = 0
    private var initialTouchX = 0f; private var initialTouchY = 0f

    // Перенос виджета долгим нажатием в обычном режиме
    private var isDragging = false
    private var gestureDownX = 0f
    private var gestureDownY = 0f
    private var gestureDownTime = 0L
    private var dragStartX = 0
    private var dragStartY = 0
    private val longPressRunnable = Runnable { startNormalDrag() }

    private var currentNotification: Notification? = null
    private var activeMediaController: MediaController? = null

    private var manuallyHiddenSongTitle: String = ""
    private var currentPlayingTitle: String = ""

    private var sessionManager: MediaSessionManager? = null
    private var sessionListenerRegistered = false
    private var trackedController: MediaController? = null
    private var lastPlaying = false

    companion object {
        // Диагностика: читается из MainActivity (тот же процесс)
        @Volatile var serviceAlive = false
        @Volatile var listenerConnected = false
        @Volatile var sessionApiState = "не вызывался"
        @Volatile var sessionsCount = 0
        @Volatile var sessionPackages = ""
        @Volatile var notifTotal = 0
        @Volatile var notifMedia = 0
        @Volatile var lastMediaNotifPackage = ""
        @Volatile var lastTrack = ""
        @Volatile var lastSource = ""
        @Volatile var lastEvent = ""
        @Volatile var likeInfo = ""
        @Volatile var likeResult = ""
    }

    private class LikePath(val name: String, val run: () -> Unit)
    private var likeInFlight = false

    private val hideRunnable = Runnable {
        val prefs = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)
        val isGlobalEnabled = prefs.getBoolean("autoStart", false)

        if (!isEditMode && !isHiddenByUser && !isDragging && isGlobalEnabled) {
            animateHide()
        }
    }

    override fun onCreate() {
        super.onCreate()
        serviceAlive = true
        createNotificationChannel()

        val prefs = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)
        if (prefs.getBoolean("autoStart", false)) {
            startMyForeground()
        }

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        bgThread = HandlerThread("MusicOverlayWorker")
        bgThread.start()
        bgHandler = Handler(bgThread.looper)
    }

    private var isForeground = false

    /** Уведомление «Слушаю музыку» показывается только если включено в настройках. */
    private fun startMyForeground() {
        val prefs = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("showServiceNotification", false)) {
            if (isForeground) {
                stopForegroundCompat()
                isForeground = false
            }
            return
        }

        val notification = createNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        isForeground = true
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(CHANNEL_ID, "mxOverlay Music Service", NotificationManager.IMPORTANCE_MIN)
            val manager = getSystemService(NotificationManager::class.java)
            manager.deleteNotificationChannel("mx_overlay_channel")
            manager.createNotificationChannel(serviceChannel)
        }
    }

    private fun createNotification(): Notification {
        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("mxOverlay Music")
            .setContentText("Слушаю музыку...")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)
        val isGlobalEnabled = prefs.getBoolean("autoStart", false)

        if (intent != null) {
            when (intent.action) {
                "ACTION_SHUTDOWN" -> {
                    performShutdown()
                    return START_NOT_STICKY
                }
                "ACTION_EDIT_MODE" -> {
                    startMyForeground()
                    isEditMode = true

                    if (overlayView != null) {
                        try { windowManager?.removeView(overlayView) } catch (e: Exception) {}
                        overlayView = null
                    }

                    showControlPanel()

                    val testCoverBitmap = try {
                        android.graphics.BitmapFactory.decodeResource(resources, R.drawable.test_cover)
                    } catch (e: Exception) { null }

                    updateOverlayData("KARA BAY", "HANQYZY", testCoverBitmap)
                    Toast.makeText(this, "Название, исполнитель и обложка - пример для настройки вида", Toast.LENGTH_LONG).show()

                    overlayView?.findViewById<View>(R.id.btnResize)?.visibility = View.VISIBLE
                    showOverlay()
                }
                "ACTION_RESET" -> performReset()
                "ACTION_NORMAL_MODE" -> {
                    startMyForeground()
                    isEditMode = false
                    overlayView?.findViewById<View>(R.id.btnResize)?.visibility = View.GONE
                    hideControlPanel()

                    checkActiveMusic()
                }
            }
        } else {
            if (!isGlobalEnabled) {
                performShutdown()
                return START_NOT_STICKY
            } else {
                startMyForeground()
            }
        }

        return START_STICKY
    }

    private fun performShutdown() {
        mainHandler.removeCallbacksAndMessages(null)
        isDragging = false
        stopSessionTracking()
        try { if (overlayView != null) windowManager?.removeView(overlayView) } catch (e: Exception) { logError("removeView overlay", e) }
        try { if (controlView != null) windowManager?.removeView(controlView) } catch (e: Exception) { logError("removeView control", e) }
        overlayView = null
        controlView = null

        stopForegroundCompat()
        isForeground = false
        stopSelf()
    }

    private fun performReset() {
        isHiddenByUser = false
        manuallyHiddenSongTitle = ""
        val prefs = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)
        val styleId = prefs.getInt("styleId", 0) // Узнаем текущий стиль для сброса

        prefs.edit()
            .putInt("winX_$styleId", 0)
            .putInt("winY_$styleId", 100)
            .remove("winWidth_$styleId")
            .remove("winHeight_$styleId")
            .apply()

        overlayParams?.x = 0
        overlayParams?.y = 100
        overlayParams?.width = WindowManager.LayoutParams.WRAP_CONTENT
        overlayParams?.height = WindowManager.LayoutParams.WRAP_CONTENT

        if (overlayView != null && overlayParams != null) {
            windowManager?.updateViewLayout(overlayView, overlayParams)
        }
    }

    // ========== ЛОГИКА ПАНЕЛИ УПРАВЛЕНИЯ ==========
    private fun showControlPanel() {
        if (!Settings.canDrawOverlays(this)) return
        if (controlView != null) return

        val prefs = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)
        val editor = prefs.edit()
        currentStyleId = prefs.getInt("styleId", 0)

        controlView = LayoutInflater.from(this).inflate(R.layout.layout_edit_controls, null)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        params.dimAmount = 0.5f
        params.gravity = Gravity.BOTTOM

        val txtTitleSize = controlView?.findViewById<TextView>(R.id.txtTitleSize)
        val txtArtistSize = controlView?.findViewById<TextView>(R.id.txtArtistSize)
        val txtCoverSize = controlView?.findViewById<TextView>(R.id.txtCoverSize)
        val txtButtonSize = controlView?.findViewById<TextView>(R.id.txtButtonSize)
        val txtOpacity = controlView?.findViewById<TextView>(R.id.txtOpacity)

        val seekTitleSize = controlView?.findViewById<SeekBar>(R.id.seekTitleSize)
        val seekArtistSize = controlView?.findViewById<SeekBar>(R.id.seekArtistSize)
        val seekCoverSize = controlView?.findViewById<SeekBar>(R.id.seekCoverSize)
        val seekButtonSize = controlView?.findViewById<SeekBar>(R.id.seekButtonSize)
        val seekOpacity = controlView?.findViewById<SeekBar>(R.id.seekOpacity)

        val layoutCoverText = controlView?.findViewById<View>(R.id.layoutCoverText)
        val layoutButtonText = controlView?.findViewById<View>(R.id.layoutButtonText)

        // Загрузка размеров ИМЕННО ДЛЯ ТЕКУЩЕГО СТИЛЯ
        var titleSize = prefs.getFloat("titleSize_$currentStyleId", 18f)
        var artistSize = prefs.getFloat("artistSize_$currentStyleId", 14f)
        var coverSize = prefs.getInt("coverSize_$currentStyleId", 50)
        var buttonSize = prefs.getInt("buttonSize_$currentStyleId", 48)
        var opacity = prefs.getInt("opacity_$currentStyleId", 100)

        when (currentStyleId) {
            0 -> {
                layoutCoverText?.visibility = View.GONE
                layoutButtonText?.visibility = View.GONE
                seekCoverSize?.visibility = View.GONE
                seekButtonSize?.visibility = View.GONE
            }
            1 -> {
                layoutCoverText?.visibility = View.VISIBLE
                layoutButtonText?.visibility = View.GONE
                seekCoverSize?.visibility = View.VISIBLE
                seekButtonSize?.visibility = View.GONE
            }
            2 -> {
                layoutCoverText?.visibility = View.VISIBLE
                layoutButtonText?.visibility = View.VISIBLE
                seekCoverSize?.visibility = View.VISIBLE
                seekButtonSize?.visibility = View.VISIBLE
            }
        }

        seekTitleSize?.progress = titleSize.toInt() - 10
        seekArtistSize?.progress = artistSize.toInt() - 10
        seekCoverSize?.progress = coverSize - 30
        seekButtonSize?.progress = buttonSize - 20
        seekOpacity?.progress = opacity

        fun updateUI() {
            txtTitleSize?.text = titleSize.toInt().toString()
            txtArtistSize?.text = artistSize.toInt().toString()
            txtCoverSize?.text = coverSize.toString()
            txtButtonSize?.text = buttonSize.toString()
            txtOpacity?.text = opacity.toString()

            // Сохраняем размеры с привязкой к стилю
            editor.putFloat("titleSize_$currentStyleId", titleSize)
            editor.putFloat("artistSize_$currentStyleId", artistSize)
            editor.putInt("coverSize_$currentStyleId", coverSize)
            editor.putInt("buttonSize_$currentStyleId", buttonSize)
            editor.putInt("opacity_$currentStyleId", opacity)
            editor.apply()

            applySizesToOverlay()
        }
        updateUI()

        val seekBarListener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                when (seekBar?.id) {
                    R.id.seekTitleSize -> titleSize = (progress + 10).toFloat()
                    R.id.seekArtistSize -> artistSize = (progress + 10).toFloat()
                    R.id.seekCoverSize -> coverSize = progress + 30
                    R.id.seekButtonSize -> buttonSize = progress + 20
                    R.id.seekOpacity -> opacity = progress
                }
                updateUI()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }

        seekTitleSize?.setOnSeekBarChangeListener(seekBarListener)
        seekArtistSize?.setOnSeekBarChangeListener(seekBarListener)
        seekCoverSize?.setOnSeekBarChangeListener(seekBarListener)
        seekButtonSize?.setOnSeekBarChangeListener(seekBarListener)
        seekOpacity?.setOnSeekBarChangeListener(seekBarListener)

        controlView?.findViewById<Button>(R.id.btnResetPos)?.setOnClickListener {
            performReset()
            titleSize = 18f; artistSize = 14f; coverSize = 50; buttonSize = 48; opacity = 100
            updateUI()
            Toast.makeText(this, "Сброшено для этого стиля!", Toast.LENGTH_SHORT).show()
        }

        controlView?.findViewById<Button>(R.id.btnSaveExit)?.setOnClickListener {
            val prefsEditor = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE).edit()

            if (overlayParams != null) {
                // Сохраняем координаты и размеры окна с привязкой к стилю
                prefsEditor.putInt("winX_$currentStyleId", overlayParams!!.x)
                prefsEditor.putInt("winY_$currentStyleId", overlayParams!!.y)
                prefsEditor.putInt("winWidth_$currentStyleId", overlayParams!!.width)
                prefsEditor.putInt("winHeight_$currentStyleId", overlayParams!!.height)
                prefsEditor.apply()
            }

            isEditMode = false
            hideControlPanel()

            if (overlayView != null) {
                try {
                    windowManager?.removeView(overlayView)
                } catch (e: Exception) {
                    Log.e(TAG, "Ошибка при удалении оверлея: ${e.message}")
                }
                overlayView = null
            }

            val normalIntent = Intent(this, MusicService::class.java).apply {
                action = "ACTION_NORMAL_MODE"
            }
            onStartCommand(normalIntent, 0, 0)

            Toast.makeText(this, "Настройки сохранены", Toast.LENGTH_SHORT).show()
        }

        try {
            val spacer = controlView?.findViewById<View>(R.id.landscapeSpacerControls)
            val isLandscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

            if (isLandscape) {
                spacer?.visibility = View.INVISIBLE
            } else {
                spacer?.visibility = View.GONE
            }

            windowManager?.addView(controlView, params)
        } catch (e: Exception) {
            Log.e(TAG, "Ошибка WindowManager: ${e.message}")
        }
    }

    private fun hideControlPanel() {
        if (controlView != null) {
            try { windowManager?.removeView(controlView) } catch (e: Exception) { logError("removeView control", e) }
            controlView = null
        }
    }

    private fun applySizesToOverlay() {
        if (overlayView == null) return
        val prefs = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)
        val titleView = overlayView?.findViewById<TextView>(R.id.songTitle)
        val artistView = overlayView?.findViewById<TextView>(R.id.artistName)
        val coverCard = overlayView?.findViewById<View>(R.id.coverCard)
        val cardContainer = overlayView?.findViewById<View>(R.id.cardContainer)

        // Прозрачность всего виджета (карточки)
        val opacity = prefs.getInt("opacity_$currentStyleId", 100)
        cardContainer?.alpha = opacity / 100f

        // Загружаем размеры для текущего стиля
        titleView?.textSize = prefs.getFloat("titleSize_$currentStyleId", 18f)
        artistView?.textSize = prefs.getFloat("artistSize_$currentStyleId", 14f)

        if (coverCard != null && currentStyleId != 0) {
            val sizePx = dpToPx(prefs.getInt("coverSize_$currentStyleId", 50))
            val lp = coverCard.layoutParams
            lp.width = sizePx
            lp.height = sizePx
            coverCard.layoutParams = lp
        }

        if (currentStyleId == 2) {
            val btnSizePx = dpToPx(prefs.getInt("buttonSize_$currentStyleId", 48))
            val btnPrev = overlayView?.findViewById<ImageView>(R.id.btnMediaPrev)
            val btnPlay = overlayView?.findViewById<ImageView>(R.id.btnMediaPlay)
            val btnNext = overlayView?.findViewById<ImageView>(R.id.btnMediaNext)
            val btnLike = overlayView?.findViewById<ImageView>(R.id.btnMediaHeart)

            listOf(btnPrev, btnPlay, btnNext, btnLike).forEach { btn ->
                if (btn != null) {
                    val lp = btn.layoutParams
                    lp.width = btnSizePx
                    lp.height = btnSizePx
                    btn.layoutParams = lp
                }
            }
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    // ========== ФУНКЦИИ ЛАЙКОВ И КНОПОК ==========
    private val likeKeywords = listOf("like", "нрав", "fav", "heart", "love", "избран", "любим")
    private val dislikeKeywords = listOf("dislike", "не нрав", "дизлайк")

    /** true/false - лайк есть/нет, null - плеер не отдаёт рейтинг. */
    private fun readLiked(controller: MediaController?): Boolean? {
        return try {
            val r = controller?.metadata?.getRating(MediaMetadata.METADATA_KEY_USER_RATING) ?: return null
            if (!r.isRated) return false
            when (r.ratingStyle) {
                Rating.RATING_HEART -> r.hasHeart()
                Rating.RATING_THUMB_UP_DOWN -> r.isThumbUp
                else -> null
            }
        } catch (e: Exception) { null }
    }

    private fun ratingStyleOf(controller: MediaController): Int {
        var style = try { controller.ratingType } catch (e: Exception) { Rating.RATING_NONE }
        if (style == Rating.RATING_NONE) {
            // Плеер мог не объявить тип, но отдаёт рейтинг в метаданных
            style = try { controller.metadata?.getRating(MediaMetadata.METADATA_KEY_USER_RATING)?.ratingStyle ?: Rating.RATING_NONE } catch (e: Exception) { Rating.RATING_NONE }
        }
        return style
    }

    private fun ratingStyleName(style: Int) = when (style) {
        Rating.RATING_NONE -> "нет"
        Rating.RATING_HEART -> "сердце"
        Rating.RATING_THUMB_UP_DOWN -> "палец"
        Rating.RATING_3_STARS -> "3 звезды"
        Rating.RATING_4_STARS -> "4 звезды"
        Rating.RATING_5_STARS -> "5 звёзд"
        Rating.RATING_PERCENTAGE -> "проценты"
        else -> "тип $style"
    }

    private fun matchesLike(text: String, liked: Boolean?): Boolean {
        val t = text.lowercase()
        if (likeKeywords.none { t.contains(it) }) return false
        // Если лайка нет, "не нравится/dislike" ставить не нужно
        if (liked != true && dislikeKeywords.any { t.contains(it) }) return false
        return true
    }

    private fun notificationActionsOf(controller: MediaController): List<Notification.Action> {
        val notif = currentNotification ?: findPlayerNotification(controller.packageName)?.notification
        return notif?.actions?.toList() ?: emptyList()
    }

    /** Собирает диагностику лайка: что именно умеет плеер. */
    private fun updateLikeDiag(controller: MediaController) {
        try {
            val style = ratingStyleName(ratingStyleOf(controller))
            val custom = controller.playbackState?.customActions?.joinToString { "${it.action}/${it.name}" } ?: ""
            val notif = notificationActionsOf(controller).joinToString { it.title?.toString() ?: "?" }
            val liked = readLiked(controller)
            likeInfo = "рейтинг: $style, лайк: ${liked ?: "?"}\n" +
                "customActions: ${custom.ifEmpty { "-" }}\n" +
                "действия уведомления: ${notif.ifEmpty { "-" }}"
        } catch (e: Exception) {
            likeInfo = "ошибка диагностики лайка: ${e.message}"
        }
    }

    private fun buildLikePaths(controller: MediaController, liked: Boolean?): List<LikePath> {
        val paths = mutableListOf<LikePath>()
        val newState = !(liked ?: false)

        // 1. Рейтинг через контроллер (то же, откуда читается состояние)
        when (ratingStyleOf(controller)) {
            Rating.RATING_HEART -> paths.add(LikePath("setRating(сердце)") {
                controller.transportControls.setRating(Rating.newHeartRating(newState))
            })
            Rating.RATING_THUMB_UP_DOWN -> paths.add(LikePath("setRating(палец)") {
                controller.transportControls.setRating(Rating.newThumbRating(newState))
            })
        }

        // 2. Custom actions медиасессии
        controller.playbackState?.customActions?.forEach { ca ->
            if (matchesLike("${ca.action} ${ca.name}", liked)) {
                paths.add(LikePath("customAction ${ca.action}") {
                    controller.transportControls.sendCustomAction(ca, null)
                })
            }
        }

        // 3. Действия уведомления (только по названию, без "последнего по умолчанию")
        notificationActionsOf(controller).forEach { act ->
            val title = act.title?.toString() ?: ""
            if (act.actionIntent != null && matchesLike(title, liked)) {
                paths.add(LikePath("уведомление \"$title\"") { act.actionIntent.send() })
            }
        }
        return paths
    }

    private fun triggerLikeAction() {
        val controller = trackedController ?: activeMediaController
        if (controller == null) {
            likeResult = "нет активного плеера"
            Toast.makeText(this, "Нет активного плеера", Toast.LENGTH_SHORT).show()
            return
        }
        if (likeInFlight) return

        val before = readLiked(controller)
        val paths = try { buildLikePaths(controller, before) } catch (e: Exception) {
            logError("buildLikePaths", e); emptyList()
        }
        updateLikeDiag(controller)

        if (paths.isEmpty()) {
            likeResult = "нет способа поставить лайк (см. данные выше)"
            Toast.makeText(this, "Плеер не поддерживает лайк из виджета", Toast.LENGTH_SHORT).show()
            return
        }

        likeInFlight = true
        // Сразу показываем ожидаемое состояние, при неудаче вернём
        toggleHeartVisuals(!(before ?: false))
        tryLikePath(controller, paths, 0, before)
    }

    private fun tryLikePath(controller: MediaController, paths: List<LikePath>, index: Int, before: Boolean?) {
        val path = paths[index]
        try {
            path.run()
            likeResult = "отправлено: ${path.name}"
        } catch (e: Exception) {
            logError("Лайк через ${path.name}", e)
            likeResult = "ошибка ${path.name}: ${e.javaClass.simpleName}"
        }

        mainHandler.postDelayed({
            val now = readLiked(controller)
            val expected = !(before ?: false)
            // Если рейтинг не отдаётся, подтвердить нельзя - считаем отправку успешной
            val confirmed = now == null || now == expected
            if (confirmed) {
                likeResult = "${path.name}: " + if (now == null) "отправлено (плеер не отдаёт рейтинг)" else "подтверждено"
                likeInFlight = false
                Toast.makeText(this, if (expected) "\u2764\uFE0F" else "Лайк снят", Toast.LENGTH_SHORT).show()
            } else if (index + 1 < paths.size) {
                likeResult = "${path.name}: не подтверждено, пробую ${paths[index + 1].name}"
                tryLikePath(controller, paths, index + 1, before)
            } else {
                likeResult = "${path.name}: плеер не принял лайк"
                likeInFlight = false
                toggleHeartVisuals(now ?: false)
                Toast.makeText(this, "Плеер не принял лайк", Toast.LENGTH_SHORT).show()
            }
        }, 1500)
    }

    private fun updatePlayButtonState(view: View, controller: MediaController?) {
        val playBtn = view.findViewById<ImageView>(R.id.btnMediaPlay) ?: return
        var isPlaying = false
        if (controller != null) {
            val state = controller.playbackState
            if (state != null && state.state == PlaybackState.STATE_PLAYING) isPlaying = true
        }
        if (isPlaying) playBtn.setImageResource(android.R.drawable.ic_media_pause) else playBtn.setImageResource(android.R.drawable.ic_media_play)
    }

    private fun updateHeartState(view: View, controller: MediaController?) {
        if (likeInFlight) return
        var isLiked = readLiked(controller)
        if (isLiked == null) {
            // Запасной вариант: по названию действия в уведомлении
            val notif = currentNotification
            val lastAction = notif?.actions?.lastOrNull()
            val title = lastAction?.title?.toString()?.lowercase() ?: ""
            isLiked = title.contains("не нравится") || title.contains("снять") || title.contains("unlike") || title.contains("dislike")
        }
        toggleHeartVisuals(isLiked)
    }

    private fun toggleHeartVisuals(isLiked: Boolean) {
        val heartBtn = overlayView?.findViewById<ImageView>(R.id.btnMediaHeart) ?: return
        if (isLiked) {
            heartBtn.setColorFilter(Color.parseColor("#FF4081"))
            heartBtn.setImageResource(R.drawable.ic_heart_filled)
        } else {
            heartBtn.setColorFilter(Color.WHITE)
            heartBtn.setImageResource(R.drawable.ic_heart_outline)
        }
    }

    // ========== ПЕРЕХВАТ МУЗЫКИ ==========
    // Основной путь: MediaSessionManager (не зависит от формата уведомления плеера).
    // Запасной путь: разбор медиа-уведомления (EXTRA_MEDIA_SESSION).

    override fun onListenerConnected() {
        super.onListenerConnected()
        listenerConnected = true
        logEvent("Слушатель уведомлений подключён")
        if (!isEditMode) checkActiveMusic()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        listenerConnected = false
        logEvent("Слушатель уведомлений отключён системой")
        stopSessionTracking()
    }

    private fun logEvent(msg: String) {
        Log.d(TAG, msg)
        lastEvent = msg
    }

    private fun logError(msg: String, e: Throwable? = null) {
        Log.e(TAG, msg, e)
        lastEvent = if (e != null) "$msg: ${e.javaClass.simpleName}: ${e.message}" else msg
    }

    /** false, если оверлей выключен пользователем (и прячет его) или идёт режим редактирования. */
    private fun shouldProcess(): Boolean {
        val prefs = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("autoStart", false)) {
            mainHandler.post { if (overlayView?.visibility == View.VISIBLE) animateHide() }
            return false
        }
        return !isEditMode
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        if (shouldProcess()) applySessions(controllers)
    }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            val c = trackedController ?: return
            if (shouldProcess()) refreshFromController(c, "metadata", null)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            if (isEditMode) return
            val playing = state?.state == PlaybackState.STATE_PLAYING
            overlayView?.let { updatePlayButtonState(it, trackedController) }
            if (playing != lastPlaying) {
                lastPlaying = playing
                val c = trackedController
                if (playing && c != null && shouldProcess()) refreshFromController(c, "playing", null)
            }
        }

        override fun onSessionDestroyed() {
            untrackController()
            mainHandler.post { if (shouldProcess()) refreshSessions() }
        }
    }

    private fun ensureSessionTracking(): MediaSessionManager? {
        try {
            val msm = sessionManager
                ?: (getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager).also { sessionManager = it }
            if (!sessionListenerRegistered) {
                msm.addOnActiveSessionsChangedListener(sessionsListener, ComponentName(this, MusicService::class.java), mainHandler)
                sessionListenerRegistered = true
            }
            return msm
        } catch (e: Exception) {
            sessionApiState = "ошибка: ${e.javaClass.simpleName}"
            logError("MediaSessionManager недоступен", e)
            return null
        }
    }

    private fun stopSessionTracking() {
        untrackController()
        if (sessionListenerRegistered) {
            try { sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener) } catch (e: Exception) {}
            sessionListenerRegistered = false
        }
    }

    /** Берёт актуальный список сессий. true, если сессии есть (и они обработаны). */
    private fun refreshSessions(): Boolean {
        val msm = ensureSessionTracking() ?: return false
        return try {
            val controllers = msm.getActiveSessions(ComponentName(this, MusicService::class.java))
            sessionApiState = "ок"
            applySessions(controllers)
            controllers.isNotEmpty()
        } catch (e: Exception) {
            sessionApiState = "ошибка: ${e.javaClass.simpleName}"
            logError("getActiveSessions", e)
            false
        }
    }

    private fun applySessions(controllers: List<MediaController>?) {
        val list = controllers ?: emptyList()
        sessionsCount = list.size
        sessionPackages = list.joinToString { it.packageName }

        val chosen = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (chosen == null) {
            untrackController()
            if (!isEditMode) animateHide()
            return
        }
        trackController(chosen)
        refreshFromController(chosen, "сессии", null)
    }

    private fun trackController(c: MediaController) {
        val old = trackedController
        if (old != null && old.sessionToken == c.sessionToken) return
        untrackController()
        try {
            c.registerCallback(controllerCallback, mainHandler)
        } catch (e: Exception) {
            logError("registerCallback", e)
        }
        trackedController = c
        activeMediaController = c
        lastPlaying = c.playbackState?.state == PlaybackState.STATE_PLAYING
    }

    private fun untrackController() {
        try { trackedController?.unregisterCallback(controllerCallback) } catch (e: Exception) {}
        trackedController = null
    }

    private fun checkActiveMusic() {
        if (isEditMode) return
        if (!shouldProcess()) return
        if (refreshSessions()) return

        // Запасной путь: сессий нет или API не сработал — ищем медиа-уведомление
        try {
            val sbn = activeNotifications?.firstOrNull { it.notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) }
            if (sbn != null) handleNotificationFallback(sbn) else animateHide()
        } catch (e: Exception) {
            logError("activeNotifications", e)
            animateHide()
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        notifTotal++
        val isMedia = sbn.notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
        if (isMedia) {
            notifMedia++
            lastMediaNotifPackage = sbn.packageName
        }

        if (!shouldProcess()) return
        if (!isMedia) return

        if (refreshSessions()) return
        handleNotificationFallback(sbn)
    }

    private fun getMediaToken(n: Notification): MediaSession.Token? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            n.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
        } else {
            @Suppress("DEPRECATION")
            n.extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION)
        }
    }

    private fun handleNotificationFallback(sbn: StatusBarNotification) {
        if (!shouldProcess()) return
        bgHandler.post {
            try {
                val token = getMediaToken(sbn.notification)
                if (token == null) {
                    logEvent("[уведомление] ${sbn.packageName}: нет токена медиасессии")
                    return@post
                }
                val controller = MediaController(this, token)
                if (trackedController == null) mainHandler.post { trackController(controller) }
                loadAndShow(controller, "уведомление", sbn)
            } catch (e: Exception) {
                logError("Обработка уведомления ${sbn.packageName}", e)
            }
        }
    }

    private fun refreshFromController(controller: MediaController, source: String, sbn: StatusBarNotification?) {
        if (!shouldProcess()) return
        bgHandler.post { loadAndShow(controller, source, sbn) }
    }

    /** Должен вызываться в фоновом потоке. */
    private fun loadAndShow(controller: MediaController, source: String, sbnArg: StatusBarNotification?) {
        try {
            val pkg = controller.packageName
            val metadata = controller.metadata
            val sbn = sbnArg ?: findPlayerNotification(pkg)
            val extras = sbn?.notification?.extras

            var title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotEmpty() }
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.takeIf { it.isNotEmpty() }
                ?: ""
            var artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotEmpty() }
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.takeIf { it.isNotEmpty() }
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)?.takeIf { it.isNotEmpty() }
                ?: ""

            // Если плеер не отдал метаданные — берём текст из самого уведомления
            if (title.isEmpty() && extras != null) {
                title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
                if (artist.isEmpty()) artist = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
            }

            if (title.isEmpty()) {
                logEvent("[$source] $pkg: нет названия трека (метаданные ${if (metadata == null) "null" else "пусты"})")
                return
            }

            var artwork = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
            if (artwork == null) {
                val largeIcon = sbn?.notification?.getLargeIcon()
                if (largeIcon != null) artwork = drawableToBitmap(largeIcon.loadDrawable(this))
            }

            lastTrack = "$title — $artist ($pkg)"
            lastSource = source
            val notif = sbn?.notification
            val finalArtwork = artwork
            val finalTitle = title
            val finalArtist = artist
            mainHandler.post { presentTrack(controller, finalTitle, finalArtist, finalArtwork, notif) }
        } catch (e: Exception) {
            logError("[$source] Ошибка чтения трека", e)
        }
    }

    /** Уведомление плеера по имени пакета: нужно для обложки и кнопки лайка. */
    private fun findPlayerNotification(pkg: String): StatusBarNotification? {
        return try {
            val own = activeNotifications?.filter { it.packageName == pkg } ?: return null
            own.firstOrNull { it.notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) }
                ?: own.firstOrNull { !it.notification.actions.isNullOrEmpty() }
        } catch (e: Exception) {
            null
        }
    }

    private fun presentTrack(controller: MediaController, title: String, artist: String, artwork: Bitmap?, notif: Notification?) {
        if (isEditMode) return
        val prefs = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)

        currentNotification = notif
        activeMediaController = controller

        if (currentPlayingTitle != title) {
            manuallyHiddenSongTitle = ""
            currentPlayingTitle = title
        }

        updateOverlayData(title, artist, artwork)

        overlayView?.let {
            updatePlayButtonState(it, activeMediaController)
            updateHeartState(it, activeMediaController)
        }
        updateLikeDiag(controller)

        if (manuallyHiddenSongTitle != title) {
            showOverlay()
            mainHandler.removeCallbacks(hideRunnable)
            val hideDuration = prefs.getInt("hideDuration", 5) * 1000L
            if (prefs.getBoolean("autoHide", true) && hideDuration > 0) {
                mainHandler.postDelayed(hideRunnable, hideDuration)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) && !isEditMode) animateHide()
    }

    private fun updateOverlayData(title: String, artist: String, artwork: Bitmap?) {
        val prefs = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)
        val savedStyleId = prefs.getInt("styleId", 0)

        if (overlayView == null || currentStyleId != savedStyleId) {
            if (overlayView != null) {
                try { windowManager?.removeView(overlayView) } catch (e: Exception) {}
            }
            createOverlay()
        }

        overlayView?.findViewById<TextView>(R.id.songTitle)?.apply {
            text = title
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            isSelected = true
        }

        overlayView?.findViewById<TextView>(R.id.artistName)?.apply {
            text = artist
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            isSelected = true
        }

        val albumArtView = overlayView?.findViewById<ImageView>(R.id.albumArt)
        if (artwork != null) albumArtView?.setImageBitmap(artwork)
        else albumArtView?.setImageResource(android.R.drawable.ic_menu_gallery)
    }

    private fun createOverlay() {
        val prefs = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)
        val styleChoice = prefs.getInt("styleId", 0)
        currentStyleId = styleChoice

        val layoutId = when (styleChoice) {
            1 -> R.layout.overlay_left
            2 -> R.layout.overlay_bottom_controls
            else -> R.layout.overlay_layout
        }

        overlayView = LayoutInflater.from(this).inflate(layoutId, null)

        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        // Загрузка ширины и высоты ДЛЯ ВЫБРАННОГО СТИЛЯ
        val savedWidth = prefs.getInt("winWidth_$styleChoice", WindowManager.LayoutParams.WRAP_CONTENT)
        val savedHeight = prefs.getInt("winHeight_$styleChoice", WindowManager.LayoutParams.WRAP_CONTENT)

        overlayParams = WindowManager.LayoutParams(
            savedWidth, savedHeight,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            flags, PixelFormat.TRANSLUCENT
        )

        overlayParams?.gravity = Gravity.TOP or Gravity.START

        // Загрузка координат X и Y ДЛЯ ВЫБРАННОГО СТИЛЯ
        overlayParams?.x = prefs.getInt("winX_$styleChoice", 0)
        overlayParams?.y = prefs.getInt("winY_$styleChoice", 100)

        applySizesToOverlay()

        val btnResize = overlayView?.findViewById<ImageView>(R.id.btnResize)
        btnResize?.visibility = if (isEditMode) View.VISIBLE else View.GONE

        if (styleChoice == 2) {
            overlayView?.findViewById<View>(R.id.btnMediaPrev)?.setOnClickListener { sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
            overlayView?.findViewById<View>(R.id.btnMediaPlay)?.setOnClickListener { sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
            overlayView?.findViewById<View>(R.id.btnMediaNext)?.setOnClickListener { sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT) }
            overlayView?.findViewById<ImageView>(R.id.btnMediaHeart)?.setOnClickListener { triggerLikeAction() }

            listOf(R.id.btnMediaPrev, R.id.btnMediaPlay, R.id.btnMediaNext, R.id.btnMediaHeart).forEach { id ->
                overlayView?.findViewById<View>(id)?.setOnTouchListener { v, event ->
                    if (isEditMode) return@setOnTouchListener false
                    val consumed = handleNormalTouch(event, isRoot = false)
                    if (consumed && isDragging) v.isPressed = false
                    consumed
                }
            }
        }

        overlayView?.setOnTouchListener { _, event ->
            if (!isEditMode) {
                return@setOnTouchListener handleNormalTouch(event, isRoot = true)
            }

            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = overlayParams?.x ?: 0; initialY = overlayParams?.y ?: 0
                    initialTouchX = event.rawX; initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    overlayParams?.x = initialX + (event.rawX - initialTouchX).toInt()
                    overlayParams?.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager?.updateViewLayout(overlayView, overlayParams)
                    true
                }
                else -> false
            }
        }

        var resizeInitWidth = 0
        var resizeInitHeight = 0
        var resizeInitTouchX = 0f
        var resizeInitTouchY = 0f

        btnResize?.setOnTouchListener { _, event ->
            if (!isEditMode) return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    resizeInitWidth = overlayView?.width ?: 0
                    resizeInitHeight = overlayView?.height ?: 0
                    resizeInitTouchX = event.rawX
                    resizeInitTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val newWidth = resizeInitWidth + (event.rawX - resizeInitTouchX).toInt()
                    val newHeight = resizeInitHeight + (event.rawY - resizeInitTouchY).toInt()

                    overlayParams?.width = maxOf(dpToPx(150), newWidth)
                    overlayParams?.height = maxOf(dpToPx(60), newHeight)

                    windowManager?.updateViewLayout(overlayView, overlayParams)
                    true
                }
                else -> false
            }
        }

        try {
            windowManager?.addView(overlayView, overlayParams)
            overlayView?.visibility = View.GONE
        } catch (e: Exception) {
            logError("addView оверлея", e)
        }
    }

    /**
     * Касания в обычном режиме. Короткий тап по виджету скрывает его, долгое нажатие
     * включает перенос. isRoot=false для кнопок: они сами обрабатывают клики,
     * мы лишь следим за долгим нажатием и перехватываем жест, когда идёт перенос.
     */
    private fun handleNormalTouch(event: MotionEvent, isRoot: Boolean): Boolean {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                gestureDownX = event.rawX
                gestureDownY = event.rawY
                gestureDownTime = System.currentTimeMillis()
                mainHandler.removeCallbacks(longPressRunnable)
                mainHandler.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                return isRoot
            }
            MotionEvent.ACTION_MOVE -> {
                if (isDragging) {
                    val params = overlayParams ?: return true
                    params.x = dragStartX + (event.rawX - gestureDownX).toInt()
                    params.y = dragStartY + (event.rawY - gestureDownY).toInt()
                    try { windowManager?.updateViewLayout(overlayView, params) } catch (e: Exception) { logError("drag updateViewLayout", e) }
                    return true
                }
                val dx = Math.abs(event.rawX - gestureDownX)
                val dy = Math.abs(event.rawY - gestureDownY)
                if (dx > slop || dy > slop) mainHandler.removeCallbacks(longPressRunnable)
                return isRoot
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(longPressRunnable)
                if (isDragging) {
                    endNormalDrag()
                    return true
                }
                if (isRoot && event.actionMasked == MotionEvent.ACTION_UP) {
                    val duration = System.currentTimeMillis() - gestureDownTime
                    val dx = Math.abs(event.rawX - gestureDownX)
                    val dy = Math.abs(event.rawY - gestureDownY)
                    if (duration < 200 && dx < 20 && dy < 20) {
                        manuallyHiddenSongTitle = currentPlayingTitle
                        animateHide()
                    }
                }
                return isRoot
            }
        }
        return isRoot
    }

    private fun startNormalDrag() {
        val view = overlayView ?: return
        val params = overlayParams ?: return
        if (isEditMode || view.visibility != View.VISIBLE) return

        isDragging = true
        mainHandler.removeCallbacks(hideRunnable)
        dragStartX = params.x
        dragStartY = params.y

        // Затемняем экран под виджетом и слегка увеличиваем сам виджет
        params.flags = params.flags or WindowManager.LayoutParams.FLAG_DIM_BEHIND
        params.dimAmount = 0.5f
        try { windowManager?.updateViewLayout(view, params) } catch (e: Exception) { logError("drag start", e) }
        view.animate().cancel()
        view.alpha = 1f
        view.animate().scaleX(1.05f).scaleY(1.05f).setDuration(150).start()
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun endNormalDrag() {
        isDragging = false
        val view = overlayView
        val params = overlayParams
        if (view != null && params != null) {
            params.flags = params.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND.inv()
            try { windowManager?.updateViewLayout(view, params) } catch (e: Exception) { logError("drag end", e) }
            view.animate().scaleX(1f).scaleY(1f).setDuration(150).start()

            getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE).edit()
                .putInt("winX_$currentStyleId", params.x)
                .putInt("winY_$currentStyleId", params.y)
                .apply()
        }

        // Возвращаем автоскрытие, как после появления виджета
        val prefs = getSharedPreferences("OverlayPrefs", Context.MODE_PRIVATE)
        val hideDuration = prefs.getInt("hideDuration", 5) * 1000L
        mainHandler.removeCallbacks(hideRunnable)
        if (prefs.getBoolean("autoHide", true) && hideDuration > 0) {
            mainHandler.postDelayed(hideRunnable, hideDuration)
        }
    }

    private fun showOverlay() {
        if (overlayView?.visibility != View.VISIBLE) {
            overlayView?.alpha = 0f
            overlayView?.visibility = View.VISIBLE
            overlayView?.animate()?.alpha(1f)?.setDuration(300)?.start()
        }
    }

    private fun animateHide() {
        mainHandler.post {
            if (isDragging) return@post
            overlayView?.animate()?.alpha(0f)?.setDuration(500)?.withEndAction { overlayView?.visibility = View.GONE }?.start()
        }
    }

    private fun sendMediaKey(keyCode: Int) {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    private fun drawableToBitmap(d: Drawable?): Bitmap? {
        if (d is BitmapDrawable) return d.bitmap
        if (d == null) return null
        val b = Bitmap.createBitmap(d.intrinsicWidth.coerceAtLeast(1), d.intrinsicHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(b); d.setBounds(0, 0, c.width, c.height); d.draw(c); return b
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceAlive = false
        listenerConnected = false
        performShutdown()
    }
}