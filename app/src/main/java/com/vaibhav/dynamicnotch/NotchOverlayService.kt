package com.vaibhav.dynamicnotch

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.sin

class NotchOverlayService : Service() {

    companion object {
        var isRunning = false
        private var instance: NotchOverlayService? = null

        fun updateLayoutFromPrefs() {
            instance?.applyPositionAndVisibility()
        }

        fun triggerDemoMedia() {
            val demo = LiveMediaState(
                hasMedia = true,
                title = "Apna Bana Le (Live Preview)",
                artist = "Arijit Singh · Spotify",
                appLabel = "SPOTIFY",
                accentColor = Color.parseColor("#1DB954"),
                isPlaying = true,
                positionMs = 48000L,
                durationMs = 210000L,
                updateTimeMs = SystemClock.elapsedRealtime()
            )
            MediaListenerService.currentState = demo
            instance?.renderMediaState(demo)
            instance?.setExpanded(true)
        }
    }

    private lateinit var windowManager: WindowManager
    private lateinit var rootContainer: FrameLayout
    private lateinit var pillCard: LinearLayout
    private lateinit var compactRow: LinearLayout
    private lateinit var expandedCard: LinearLayout

    private lateinit var dotView: View
    private lateinit var compactTitle: TextView
    private lateinit var compactEq: MiniWaveBarsView

    private lateinit var expBadge: TextView
    private lateinit var expTitle: TextView
    private lateinit var expArtist: TextView
    private lateinit var waveSlider: VivoLiquidWaveSlider
    private lateinit var timeCurrent: TextView
    private lateinit var timeTotal: TextView
    private lateinit var btnPlayPause: TextView

    private var layoutParams: WindowManager.LayoutParams? = null
    private var isExpanded = false
    private var isGameHidden = false
    private val handler = Handler(Looper.getMainLooper())

    private val gamePackages = setOf(
        "com.mojang.minecraftpe",
        "com.ea.games.nfs13_row",
        "com.ea.gp.fifamobile",
        "com.pubg.imobile",
        "com.dts.freefireth",
        "com.dts.freefiremax"
    )

    private val progressTicker = object : Runnable {
        override fun run() {
            val st = MediaListenerService.currentState
            if (st.hasMedia) {
                val elapsed = if (st.isPlaying) (SystemClock.elapsedRealtime() - st.updateTimeMs) else 0L
                val livePos = (st.positionMs + elapsed).coerceIn(0L, st.durationMs)
                val ratio = livePos.toFloat() / st.durationMs.toFloat()
                waveSlider.setProgress(ratio, st.isPlaying)
                compactEq.setPlaying(st.isPlaying)
                timeCurrent.text = formatTime(livePos)
                timeTotal.text = formatTime(st.durationMs)
            }
            handler.postDelayed(this, 33L)
        }
    }

    private val gameWatcher = object : Runnable {
        override fun run() {
            val prefs = getSharedPreferences("notch_prefs", Context.MODE_PRIVATE)
            val autoHide = prefs.getBoolean("auto_hide_games", true)
            if (autoHide) {
                val fg = getForegroundPackage()
                val shouldHide = fg != null && (gamePackages.contains(fg) || fg.contains("game"))
                if (shouldHide != isGameHidden) {
                    isGameHidden = shouldHide
                    applyPositionAndVisibility()
                }
            } else if (isGameHidden) {
                isGameHidden = false
                applyPositionAndVisibility()
            }
            handler.postDelayed(this, 2000L)
        }
    }

    private val autoCollapseRunnable = Runnable {
        if (isExpanded) setExpanded(false)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        instance = this
        startForegroundNotification()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        buildOverlayView()
        MediaListenerService.onMediaChanged = { state ->
            handler.post { renderMediaState(state) }
        }
        MediaListenerService.refreshNow()
        renderMediaState(MediaListenerService.currentState)
        handler.post(progressTicker)
        handler.post(gameWatcher)
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        instance = null
        MediaListenerService.onMediaChanged = null
        handler.removeCallbacksAndMessages(null)
        try {
            windowManager.removeView(rootContainer)
        } catch (_: Exception) {
        }
    }

    private fun startForegroundNotification() {
        val channelId = "dynamic_notch_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                channelId,
                "Dynamic Notch Overlay",
                NotificationManager.IMPORTANCE_MIN
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(ch)
        }
        val notification = Notification.Builder(this, channelId)
            .setContentTitle("Dynamic Notch OS Active")
            .setContentText("Listening for real-time media & status")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
        startForeground(101, notification)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun buildOverlayView() {
        rootContainer = FrameLayout(this)

        pillCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F5000000"))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.parseColor("#2A2F3D"))
            }
            elevation = dp(12).toFloat()
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }

        // Compact Pill Row
        compactRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(24)
        }

        dotView = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#1DB954"))
            }
        }
        compactRow.addView(dotView, LinearLayout.LayoutParams(dp(10), dp(10)))

        // Spacer for Redmi Note 12 5G center camera cutout
        val cameraGap = View(this)
        compactRow.addView(cameraGap, LinearLayout.LayoutParams(dp(34), dp(1)))

        compactTitle = TextView(this).apply {
            text = "Dynamic Notch"
            setTextColor(Color.WHITE)
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MARQUEE
            isSelected = true
        }
        compactRow.addView(compactTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        compactEq = MiniWaveBarsView(this)
        compactRow.addView(compactEq, LinearLayout.LayoutParams(dp(18), dp(14)).apply {
            marginStart = dp(6)
        })

        // Expanded Vivo T5x / Apple Card
        expandedCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(6), dp(26), dp(6), dp(6))
        }

        val topHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        expBadge = TextView(this).apply {
            text = "SPOTIFY"
            setTextColor(Color.parseColor("#1DB954"))
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
        }
        topHeader.addView(expBadge, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val btnClose = TextView(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 13f
            setPadding(dp(8), dp(2), dp(4), dp(2))
            setOnClickListener {
                vibrateTick()
                setExpanded(false)
            }
        }
        topHeader.addView(btnClose)
        expandedCard.addView(topHeader)

        expTitle = TextView(this).apply {
            text = "No Track Playing"
            setTextColor(Color.WHITE)
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        expandedCard.addView(expTitle, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(2) })

        expArtist = TextView(this).apply {
            text = "Open Spotify or YT Music"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        expandedCard.addView(expArtist)

        // Vivo T5x Liquid Wave Slider
        waveSlider = VivoLiquidWaveSlider(this).apply {
            onSeekRatio = { ratio ->
                val dur = MediaListenerService.currentState.durationMs
                MediaListenerService.seekTo((dur * ratio).toLong())
                resetAutoCollapse()
            }
        }
        expandedCard.addView(waveSlider, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(26)
        ).apply { topMargin = dp(8) })

        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        timeCurrent = TextView(this).apply {
            text = "0:00"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 10f
        }
        timeTotal = TextView(this).apply {
            text = "3:00"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 10f
            gravity = Gravity.END
        }
        timeRow.addView(timeCurrent, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        timeRow.addView(timeTotal, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        expandedCard.addView(timeRow)

        // Glossy Vivo T5x Controls Row
        val controlsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val btnPrev = makeGlassButton("⏮", false) {
            vibrateTick()
            MediaListenerService.skipPrev()
            resetAutoCollapse()
        }
        btnPlayPause = makeGlassButton("▶", true) {
            vibrateTick()
            MediaListenerService.togglePlayPause()
            resetAutoCollapse()
        }
        val btnNext = makeGlassButton("⏭", false) {
            vibrateTick()
            MediaListenerService.skipNext()
            resetAutoCollapse()
        }

        controlsRow.addView(btnPrev, LinearLayout.LayoutParams(dp(44), dp(36)).apply { marginEnd = dp(14) })
        controlsRow.addView(btnPlayPause, LinearLayout.LayoutParams(dp(56), dp(38)))
        controlsRow.addView(btnNext, LinearLayout.LayoutParams(dp(44), dp(36)).apply { marginStart = dp(14) })

        expandedCard.addView(controlsRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })

        pillCard.addView(compactRow)
        pillCard.addView(expandedCard)

        pillCard.setOnClickListener {
            if (!isExpanded) {
                vibrateTick()
                setExpanded(true)
            }
        }

        val prefs = getSharedPreferences("notch_prefs", Context.MODE_PRIVATE)
        val widthDp = prefs.getInt("pill_width", 190)
        rootContainer.addView(pillCard, FrameLayout.LayoutParams(dp(widthDp), FrameLayout.LayoutParams.WRAP_CONTENT))

        val typeFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            typeFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = prefs.getInt("offset_x", 0)
            y = dp(prefs.getInt("offset_y", 8))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        windowManager.addView(rootContainer, layoutParams)
        applyPositionAndVisibility()
    }

    private fun makeGlassButton(label: String, primary: Boolean, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = if (primary) 15f else 13f
            setTextColor(if (primary) Color.BLACK else Color.WHITE)
            background = GradientDrawable().apply {
                setColor(if (primary) Color.parseColor("#F8FAFC") else Color.parseColor("#1E2433"))
                cornerRadius = dp(18).toFloat()
                if (!primary) setStroke(dp(1), Color.parseColor("#334155"))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun setExpanded(expand: Boolean) {
        if (isExpanded == expand) return
        isExpanded = expand
        val prefs = getSharedPreferences("notch_prefs", Context.MODE_PRIVATE)
        val compactW = dp(prefs.getInt("pill_width", 190))
        val expandedW = dp(336)

        val startW = if (expand) compactW else expandedW
        val endW = if (expand) expandedW else compactW

        if (expand) {
            compactRow.visibility = View.GONE
            expandedCard.visibility = View.VISIBLE
            resetAutoCollapse()
        } else {
            expandedCard.visibility = View.GONE
            compactRow.visibility = View.VISIBLE
            handler.removeCallbacks(autoCollapseRunnable)
        }

        ValueAnimator.ofInt(startW, endW).apply {
            duration = if (expand) 340L else 240L
            interpolator = if (expand) OvershootInterpolator(1.15f) else AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                val lp = pillCard.layoutParams
                lp.width = anim.animatedValue as Int
                pillCard.layoutParams = lp
            }
            start()
        }
    }

    private fun resetAutoCollapse() {
        handler.removeCallbacks(autoCollapseRunnable)
        handler.postDelayed(autoCollapseRunnable, 7500L)
    }

    private fun renderMediaState(st: LiveMediaState) {
        compactTitle.text = if (st.hasMedia) st.title else "Dynamic Notch"
        expBadge.text = st.appLabel
        expBadge.setTextColor(st.accentColor)
        expTitle.text = st.title
        expArtist.text = st.artist
        btnPlayPause.text = if (st.isPlaying) "⏸" else "▶"
        (dotView.background as? GradientDrawable)?.setColor(st.accentColor)
        waveSlider.setAccentColor(st.accentColor)
        applyPositionAndVisibility()
    }

    fun applyPositionAndVisibility() {
        val lp = layoutParams ?: return
        val prefs = getSharedPreferences("notch_prefs", Context.MODE_PRIVATE)
        lp.x = dp(prefs.getInt("offset_x", 0))
        lp.y = dp(prefs.getInt("offset_y", 8))

        if (!isExpanded) {
            val pillLp = pillCard.layoutParams
            pillLp.width = dp(prefs.getInt("pill_width", 190))
            pillCard.layoutParams = pillLp
        }

        val alwaysIdle = prefs.getBoolean("always_show_idle", true)
        val hasMedia = MediaListenerService.currentState.hasMedia
        val shouldShow = !isGameHidden && (hasMedia || alwaysIdle)
        rootContainer.visibility = if (shouldShow) View.VISIBLE else View.GONE

        try {
            windowManager.updateViewLayout(rootContainer, lp)
        } catch (_: Exception) {
        }
    }

    private fun getForegroundPackage(): String? {
        return try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 10000, now)
            stats?.maxByOrNull { it.lastTimeUsed }?.packageName
        } catch (_: Exception) {
            null
        }
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val min = totalSec / 60L
        val sec = totalSec % 60L
        return "%d:%02d".format(min, sec)
    }

    private fun vibrateTick() {
        try {
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(18, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Exception) {
        }
    }
}

class MiniWaveBarsView(context: Context) : View(context) {
    private var phase = 0f
    private var playing = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 5f
    }

    fun setPlaying(isPlaying: Boolean) {
        playing = isPlaying
        if (playing) phase += 0.28f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val midY = height / 2f
        val spacing = width / 4f
        for (i in 1..3) {
            val amp = if (playing) (0.35f + 0.55f * kotlin.math.abs(sin(phase + i * 1.3f))) else 0.18f
            val halfH = (height * 0.45f) * amp
            val x = spacing * i
            canvas.drawLine(x, midY - halfH, x, midY + halfH, paint)
        }
    }
}

class VivoLiquidWaveSlider(context: Context) : View(context) {
    private var progress = 0.25f
    private var phase = 0f
    private var ampFactor = 0f
    private var accent = Color.parseColor("#38BDF8")
    var onSeekRatio: ((Float) -> Unit)? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#263042")
        strokeWidth = 7f
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }

    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 8f
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }

    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val path = Path()

    fun setAccentColor(color: Int) {
        accent = color
    }

    fun setProgress(ratio: Float, isPlaying: Boolean) {
        progress = ratio.coerceIn(0f, 1f)
        if (isPlaying) {
            phase += 0.22f
            ampFactor += (1f - ampFactor) * 0.15f
        } else {
            ampFactor += (0f - ampFactor) * 0.15f
        }
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                val pad = 16f
                val usable = (width - pad * 2).coerceAtLeast(1f)
                progress = ((event.x - pad) / usable).coerceIn(0f, 1f)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                onSeekRatio?.invoke(progress)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pad = 16f
        val startX = pad
        val endX = width - pad
        val midY = height / 2f
        val activeX = startX + (endX - startX) * progress

        // Inactive track
        canvas.drawLine(activeX, midY, endX, midY, trackPaint)

        // Glowing Vivo T5x liquid sine wave
        wavePaint.shader = LinearGradient(
            startX, midY, activeX.coerceAtLeast(startX + 1f), midY,
            accent, Color.parseColor("#A855F7"), Shader.TileMode.CLAMP
        )
        path.reset()
        path.moveTo(startX, midY)
        val maxAmp = 7f * ampFactor
        var x = startX
        while (x <= activeX) {
            val y = midY + sin((x * 0.08f) - phase) * maxAmp
            path.lineTo(x, y)
            x += 4f
        }
        canvas.drawPath(path, wavePaint)

        // Pill Thumb
        canvas.drawRoundRect(activeX - 5f, midY - 13f, activeX + 5f, midY + 13f, 6f, 6f, thumbPaint)
    }
}
