package com.realme.livealerts.hyperos.engine

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.view.animation.AccelerateInterpolator
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.palette.graphics.Palette
import com.realme.livealerts.hyperos.R
import com.realme.livealerts.hyperos.data.OverlayConfig
import com.realme.livealerts.hyperos.data.PrefsManager
import com.realme.livealerts.hyperos.model.AlertStage
import com.realme.livealerts.hyperos.model.LiveAlertPayload
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Hardware-accelerated TYPE_ACCESSIBILITY_OVERLAY controller implementing Realme UI 6.0 / 7.0
 * 3-stage Dynamic Bar morphing via SpringAnimation, tuned for POCO M4 5G 90Hz Waterdrop notch.
 */
class DynamicIslandOverlayController(
    private val context: Context,
    private val prefsManager: PrefsManager
) : SharedPreferences.OnSharedPreferenceChangeListener {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density

    private var config: OverlayConfig = prefsManager.getConfig()
    private var currentStage: AlertStage = AlertStage.IDLE
    private var currentAlert: LiveAlertPayload? = null

    private var isAttached = false
    private var isUserSeeking = false
    private var lastPaletteGenId: Int = -1
    private var cachedPaletteAccent: Int? = null

    // Root & Stage Views
    private val overlayRoot: FrameLayout
    private val pillContainer: FrameLayout
    private val pillBackground = GradientDrawable()

    // Stage 1
    private val stage1MiniContainer: LinearLayout
    private val miniLeftIcon: ImageView
    private val miniAudioWave: AudioWaveView
    private val miniRightText: TextView

    // Stage 2
    private val stage2CompactContainer: LinearLayout
    private val compactArtwork: ImageView
    private val compactTitle: TextView
    private val compactSubtitle: TextView
    private val compactMusicControls: LinearLayout
    private val compactCallControls: LinearLayout
    private val compactGenericControls: LinearLayout
    private val btnCompactPrev: ImageButton
    private val btnCompactPlayPause: ImageButton
    private val btnCompactNext: ImageButton
    private val btnCompactSpeaker: ImageButton
    private val btnCompactEndCall: ImageButton
    private val btnCompactOpen: ImageButton
    private val btnCompactStop: ImageButton
    private val btnCompactSingleAction: TextView

    // Stage 3
    private val stage3ExpandedContainer: LinearLayout
    private val expandedHeaderRow: LinearLayout
    private val expandedArtwork: ImageView
    private val expandedTitle: TextView
    private val expandedSubtitle: TextView
    private val expandedOpenBadge: TextView
    private val expandedMusicSeekRow: LinearLayout
    private val expandedElapsedText: TextView
    private val expandedSeekBar: SeekBar
    private val expandedDurationText: TextView
    private val expandedDetailBanner: TextView
    private val expandedMusicActions: LinearLayout
    private val btnExpandedPrev: ImageButton
    private val btnExpandedPlayPause: ImageButton
    private val btnExpandedNext: ImageButton
    private val expandedCallActions: LinearLayout
    private val btnExpandedSpeaker: TextView
    private val btnExpandedEndCall: TextView
    private val expandedGenericActions: LinearLayout
    private val btnExpandedOpenApp: TextView
    private val btnExpandedStop: TextView

    private val layoutParams: WindowManager.LayoutParams

    // Spring animation state
    private var animatedWidthPx: Float = dpToPx(config.pillWidthDp.toFloat())
    private var animatedHeightPx: Float = dpToPx(config.pillHeightDp.toFloat())
    private var animatedRadiusPx: Float = dpToPx(config.cornerRadiusDp.toFloat())
    private var activeSpringCount = 0

    private val widthSpring = SpringAnimation(FloatValueHolder(animatedWidthPx))
    private val heightSpring = SpringAnimation(FloatValueHolder(animatedHeightPx))
    private val radiusSpring = SpringAnimation(FloatValueHolder(animatedRadiusPx))

    private val tickerRunnable = object : Runnable {
        override fun run() {
            val alert = currentAlert ?: return
            if (currentStage == AlertStage.IDLE) return
            updateLiveTickFields(alert)
            mainHandler.postDelayed(this, 500L)
        }
    }

    init {
        val inflater = LayoutInflater.from(context)
        val root = inflater.inflate(R.layout.overlay_live_alert, null) as FrameLayout
        overlayRoot = root
        pillContainer = root.findViewById(R.id.pillContainer)

        stage1MiniContainer = root.findViewById(R.id.stage1MiniContainer)
        miniLeftIcon = root.findViewById(R.id.miniLeftIcon)
        miniAudioWave = root.findViewById(R.id.miniAudioWave)
        miniRightText = root.findViewById(R.id.miniRightText)

        stage2CompactContainer = root.findViewById(R.id.stage2CompactContainer)
        compactArtwork = root.findViewById(R.id.compactArtwork)
        compactTitle = root.findViewById(R.id.compactTitle)
        compactSubtitle = root.findViewById(R.id.compactSubtitle)
        compactMusicControls = root.findViewById(R.id.compactMusicControls)
        compactCallControls = root.findViewById(R.id.compactCallControls)
        compactGenericControls = root.findViewById(R.id.compactGenericControls)
        btnCompactPrev = root.findViewById(R.id.btnCompactPrev)
        btnCompactPlayPause = root.findViewById(R.id.btnCompactPlayPause)
        btnCompactNext = root.findViewById(R.id.btnCompactNext)
        btnCompactSpeaker = root.findViewById(R.id.btnCompactSpeaker)
        btnCompactEndCall = root.findViewById(R.id.btnCompactEndCall)
        btnCompactOpen = root.findViewById(R.id.btnCompactOpen)
        btnCompactStop = root.findViewById(R.id.btnCompactStop)
        btnCompactSingleAction = root.findViewById(R.id.btnCompactSingleAction)

        stage3ExpandedContainer = root.findViewById(R.id.stage3ExpandedContainer)
        expandedHeaderRow = root.findViewById(R.id.expandedHeaderRow)
        expandedArtwork = root.findViewById(R.id.expandedArtwork)
        expandedTitle = root.findViewById(R.id.expandedTitle)
        expandedSubtitle = root.findViewById(R.id.expandedSubtitle)
        expandedOpenBadge = root.findViewById(R.id.expandedOpenBadge)
        expandedMusicSeekRow = root.findViewById(R.id.expandedMusicSeekRow)
        expandedElapsedText = root.findViewById(R.id.expandedElapsedText)
        expandedSeekBar = root.findViewById(R.id.expandedSeekBar)
        expandedDurationText = root.findViewById(R.id.expandedDurationText)
        expandedDetailBanner = root.findViewById(R.id.expandedDetailBanner)
        expandedMusicActions = root.findViewById(R.id.expandedMusicActions)
        btnExpandedPrev = root.findViewById(R.id.btnExpandedPrev)
        btnExpandedPlayPause = root.findViewById(R.id.btnExpandedPlayPause)
        btnExpandedNext = root.findViewById(R.id.btnExpandedNext)
        expandedCallActions = root.findViewById(R.id.expandedCallActions)
        btnExpandedSpeaker = root.findViewById(R.id.btnExpandedSpeaker)
        btnExpandedEndCall = root.findViewById(R.id.btnExpandedEndCall)
        expandedGenericActions = root.findViewById(R.id.expandedGenericActions)
        btnExpandedOpenApp = root.findViewById(R.id.btnExpandedOpenApp)
        btnExpandedStop = root.findViewById(R.id.btnExpandedStop)

        pillContainer.background = pillBackground
        setupRoundedArtworkOutlines()
        setupSprings()
        setupInteractions()

        layoutParams = createWindowLayoutParams()
        applyColorsAndBorders(null)
    }

    private fun createWindowLayoutParams(): WindowManager.LayoutParams {
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED

        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = dpToPx(config.offsetXDp.toFloat()).roundToInt()
            y = dpToPx(config.offsetYDp.toFloat()).roundToInt()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun setupRoundedArtworkOutlines() {
        applyCircularOutline(miniLeftIcon, 6f)
        applyCircularOutline(compactArtwork, 12f)
        applyCircularOutline(expandedArtwork, 14f)
    }

    private fun applyCircularOutline(view: View, cornerDp: Float) {
        view.clipToOutline = true
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, dpToPx(cornerDp))
            }
        }
    }

    private fun setupSprings() {
        fun buildSpringForce(target: Float) = SpringForce(target).apply {
            dampingRatio = SpringForce.DAMPING_RATIO_LOW_BOUNCY
            stiffness = SpringForce.STIFFNESS_MEDIUM
        }

        widthSpring.spring = buildSpringForce(animatedWidthPx)
        heightSpring.spring = buildSpringForce(animatedHeightPx)
        radiusSpring.spring = buildSpringForce(animatedRadiusPx)

        widthSpring.addUpdateListener { _, value, _ ->
            animatedWidthPx = value.coerceAtLeast(dpToPx(64f))
            applyPillGeometry()
        }
        heightSpring.addUpdateListener { _, value, _ ->
            animatedHeightPx = value.coerceAtLeast(dpToPx(24f))
            applyPillGeometry()
        }
        radiusSpring.addUpdateListener { _, value, _ ->
            animatedRadiusPx = value.coerceAtLeast(dpToPx(6f))
            pillBackground.cornerRadius = animatedRadiusPx
        }

        val endListener = androidx.dynamicanimation.animation.DynamicAnimation.OnAnimationEndListener { _, _, _, _ ->
            activeSpringCount = (activeSpringCount - 1).coerceAtLeast(0)
            if (activeSpringCount == 0) {
                pillContainer.setLayerType(View.LAYER_TYPE_NONE, null)
            }
        }
        widthSpring.addEndListener(endListener)
        heightSpring.addEndListener(endListener)
        radiusSpring.addEndListener(endListener)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupInteractions() {
        var downY = 0f
        var downX = 0f
        var velocityTracker: VelocityTracker? = null
        val swipeThresholdPx = dpToPx(28f)
        val touchSlopPx = dpToPx(10f)

        overlayRoot.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE &&
                (currentStage == AlertStage.COMPACT_BAR || currentStage == AlertStage.EXPANDED_CARD)
            ) {
                transitionToStage(AlertStage.MINI_PILL)
                return@setOnTouchListener true
            }
            false
        }

        pillContainer.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    velocityTracker?.recycle()
                    velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    velocityTracker?.addMovement(event)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    velocityTracker?.addMovement(event)
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vy = velocityTracker?.yVelocity ?: 0f
                    velocityTracker?.recycle()
                    velocityTracker = null

                    val dy = event.rawY - downY
                    val dx = event.rawX - downX

                    if (dy < -swipeThresholdPx || vy < -650f) {
                        if (currentStage == AlertStage.COMPACT_BAR || currentStage == AlertStage.EXPANDED_CARD) {
                            transitionToStage(AlertStage.MINI_PILL)
                            return@setOnTouchListener true
                        } else if (currentStage == AlertStage.MINI_PILL) {
                            currentAlert?.let { AlertStateBus.dismissCurrentBySwipe(it) }
                            return@setOnTouchListener true
                        }
                    }

                    if (abs(dx) < touchSlopPx && abs(dy) < touchSlopPx) {
                        handlePillTap()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    velocityTracker?.recycle()
                    velocityTracker = null
                    true
                }
                else -> false
            }
        }

        // Music controls
        btnCompactPrev.setOnClickListener { AlertStateBus.handlePrev() }
        btnCompactPlayPause.setOnClickListener { AlertStateBus.handlePlayPause() }
        btnCompactNext.setOnClickListener { AlertStateBus.handleNext() }
        btnExpandedPrev.setOnClickListener { AlertStateBus.handlePrev() }
        btnExpandedPlayPause.setOnClickListener { AlertStateBus.handlePlayPause() }
        btnExpandedNext.setOnClickListener { AlertStateBus.handleNext() }

        expandedSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val music = currentAlert as? LiveAlertPayload.MusicAlert ?: return
                if (music.durationMs > 0L) {
                    val targetMs = (music.durationMs * progress) / 1000L
                    expandedElapsedText.text = formatMillis(targetMs)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isUserSeeking = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                val music = currentAlert as? LiveAlertPayload.MusicAlert
                if (music != null && music.durationMs > 0L && seekBar != null) {
                    val targetMs = (music.durationMs * seekBar.progress) / 1000L
                    AlertStateBus.handleSeekTo(targetMs)
                }
                isUserSeeking = false
            }
        })

        // Call controls
        btnCompactSpeaker.setOnClickListener { AlertStateBus.handleToggleSpeaker() }
        btnExpandedSpeaker.setOnClickListener { AlertStateBus.handleToggleSpeaker() }
        btnCompactEndCall.setOnClickListener { AlertStateBus.handleEndCall() }
        btnExpandedEndCall.setOnClickListener { AlertStateBus.handleEndCall() }

        // Generic Open / Stop controls
        val openAppAction = View.OnClickListener { openCurrentAlertApp() }
        btnCompactOpen.setOnClickListener(openAppAction)
        expandedOpenBadge.setOnClickListener(openAppAction)
        btnExpandedOpenApp.setOnClickListener(openAppAction)
        expandedHeaderRow.setOnClickListener(openAppAction)

        val stopAction = View.OnClickListener {
            currentAlert?.let { AlertStateBus.handleStopTrackingOrTimer(it) }
        }
        btnCompactStop.setOnClickListener(stopAction)
        btnExpandedStop.setOnClickListener(stopAction)

        btnCompactSingleAction.setOnClickListener {
            when (val alert = currentAlert) {
                is LiveAlertPayload.TorchAlert -> AlertStateBus.handleTurnOffTorch(alert.cameraId)
                is LiveAlertPayload.HotspotAlert -> {
                    if (alert.contentIntent != null) {
                        try {
                            alert.contentIntent.send()
                            transitionToStage(AlertStage.MINI_PILL)
                            return@setOnClickListener
                        } catch (_: Throwable) {
                        }
                    }
                    AlertStateBus.handleOpenHotspotSettings()
                    transitionToStage(AlertStage.MINI_PILL)
                }
                else -> Unit
            }
        }
    }

    private fun handlePillTap() {
        when (currentStage) {
            AlertStage.MINI_PILL -> transitionToStage(AlertStage.COMPACT_BAR)
            AlertStage.COMPACT_BAR -> transitionToStage(AlertStage.EXPANDED_CARD)
            AlertStage.EXPANDED_CARD -> openCurrentAlertApp()
            AlertStage.IDLE -> Unit
        }
    }

    fun attach() {
        if (isAttached) return
        try {
            windowManager.addView(overlayRoot, layoutParams)
            isAttached = true
            prefsManager.prefs.registerOnSharedPreferenceChangeListener(this)
        } catch (_: Throwable) {
            isAttached = false
        }
    }

    fun detach() {
        mainHandler.removeCallbacks(tickerRunnable)
        prefsManager.prefs.unregisterOnSharedPreferenceChangeListener(this)
        miniAudioWave.setPlaying(false)
        if (!isAttached) return
        try {
            windowManager.removeViewImmediate(overlayRoot)
        } catch (_: Throwable) {
        } finally {
            isAttached = false
        }
    }

    fun updateAlert(alert: LiveAlertPayload?) {
        val previousCategory = currentAlert?.category
        currentAlert = alert

        if (alert == null) {
            transitionToStage(AlertStage.IDLE)
            return
        }

        if (currentStage == AlertStage.IDLE) {
            transitionToStage(AlertStage.MINI_PILL)
        } else if (previousCategory != null && previousCategory != alert.category) {
            // Reset to compact pill when high-priority category preempts (e.g. Call interrupts Music)
            transitionToStage(AlertStage.MINI_PILL)
        }

        bindAlertContent(alert)
        restartTickerIfNeeded(alert)
    }

    fun transitionToStage(targetStage: AlertStage) {
        if (currentStage == targetStage && overlayRoot.visibility ==
            if (targetStage == AlertStage.IDLE) View.GONE else View.VISIBLE
        ) {
            return
        }

        currentStage = targetStage
        AlertStateBus.currentStage = targetStage

        if (targetStage == AlertStage.IDLE) {
            mainHandler.removeCallbacks(tickerRunnable)
            miniAudioWave.setPlaying(false)
            updateOutsideTouchFlag(false)
            shrinkAndHideToIdle()
            return
        }

        if (!isAttached) attach()
        pillContainer.animate().cancel()
        pillContainer.scaleX = 1f
        pillContainer.scaleY = 1f
        pillContainer.alpha = 1f
        overlayRoot.visibility = View.VISIBLE
        updateOutsideTouchFlag(targetStage != AlertStage.MINI_PILL)

        stage1MiniContainer.visibility = if (targetStage == AlertStage.MINI_PILL) View.VISIBLE else View.GONE
        stage2CompactContainer.visibility = if (targetStage == AlertStage.COMPACT_BAR) View.VISIBLE else View.GONE
        stage3ExpandedContainer.visibility = if (targetStage == AlertStage.EXPANDED_CARD) View.VISIBLE else View.GONE

        if (targetStage == AlertStage.COMPACT_BAR) {
            compactTitle.isSelected = true
        } else if (targetStage == AlertStage.EXPANDED_CARD) {
            expandedTitle.isSelected = true
        }

        val (targetW, targetH, targetR) = targetDimensionsForStage(targetStage, currentAlert)
        animatePillTo(targetW, targetH, targetR)
        currentAlert?.let { restartTickerIfNeeded(it) }
    }

    private fun shrinkAndHideToIdle() {
        if (overlayRoot.visibility != View.VISIBLE) {
            pillContainer.setLayerType(View.LAYER_TYPE_NONE, null)
            return
        }
        widthSpring.cancel()
        heightSpring.cancel()
        radiusSpring.cancel()
        pillContainer.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        pillContainer.animate()
            .scaleX(0.55f)
            .scaleY(0.55f)
            .alpha(0f)
            .setDuration(170L)
            .setInterpolator(AccelerateInterpolator())
            .withEndAction {
                if (currentStage == AlertStage.IDLE) {
                    overlayRoot.visibility = View.GONE
                }
                pillContainer.scaleX = 1f
                pillContainer.scaleY = 1f
                pillContainer.alpha = 1f
                pillContainer.setLayerType(View.LAYER_TYPE_NONE, null)
            }
            .start()
    }

    private fun targetDimensionsForStage(
        stage: AlertStage,
        alert: LiveAlertPayload?
    ): Triple<Float, Float, Float> {
        return when (stage) {
            AlertStage.IDLE, AlertStage.MINI_PILL -> Triple(
                dpToPx(config.pillWidthDp.toFloat()),
                dpToPx(config.pillHeightDp.toFloat()),
                dpToPx(config.cornerRadiusDp.toFloat())
            )
            AlertStage.COMPACT_BAR -> Triple(
                dpToPx(334f),
                dpToPx(86f),
                dpToPx(24f)
            )
            AlertStage.EXPANDED_CARD -> {
                val h = if (alert is LiveAlertPayload.MusicAlert) 196f else 178f
                Triple(dpToPx(350f), dpToPx(h), dpToPx(28f))
            }
        }
    }

    private fun animatePillTo(targetWidthPx: Float, targetHeightPx: Float, targetRadiusPx: Float) {
        pillContainer.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        activeSpringCount = 3

        widthSpring.setStartValue(animatedWidthPx)
        widthSpring.spring.finalPosition = targetWidthPx
        widthSpring.start()

        heightSpring.setStartValue(animatedHeightPx)
        heightSpring.spring.finalPosition = targetHeightPx
        heightSpring.start()

        radiusSpring.setStartValue(animatedRadiusPx)
        radiusSpring.spring.finalPosition = targetRadiusPx
        radiusSpring.start()
    }

    private fun applyPillGeometry() {
        val lp = pillContainer.layoutParams ?: return
        lp.width = animatedWidthPx.roundToInt()
        lp.height = animatedHeightPx.roundToInt()
        pillContainer.layoutParams = lp
    }

    private fun updateOutsideTouchFlag(watchOutside: Boolean) {
        if (!isAttached) return
        val newFlags = if (watchOutside) {
            layoutParams.flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        } else {
            layoutParams.flags and WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH.inv()
        }
        if (newFlags != layoutParams.flags) {
            layoutParams.flags = newFlags
            try {
                windowManager.updateViewLayout(overlayRoot, layoutParams)
            } catch (_: Throwable) {
            }
        }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        config = prefsManager.getConfig()
        layoutParams.x = dpToPx(config.offsetXDp.toFloat()).roundToInt()
        layoutParams.y = dpToPx(config.offsetYDp.toFloat()).roundToInt()

        if (isAttached) {
            try {
                windowManager.updateViewLayout(overlayRoot, layoutParams)
            } catch (_: Throwable) {
            }
        }

        if (currentStage == AlertStage.MINI_PILL) {
            animatedWidthPx = dpToPx(config.pillWidthDp.toFloat())
            animatedHeightPx = dpToPx(config.pillHeightDp.toFloat())
            animatedRadiusPx = dpToPx(config.cornerRadiusDp.toFloat())
            applyPillGeometry()
            pillBackground.cornerRadius = animatedRadiusPx
        }
        applyColorsAndBorders(currentAlert)
    }

    private fun bindAlertContent(alert: LiveAlertPayload) {
        applyColorsAndBorders(alert)

        when (alert) {
            is LiveAlertPayload.MusicAlert -> {
                if (alert.albumArt != null) {
                    miniLeftIcon.setImageBitmap(alert.albumArt)
                    compactArtwork.setImageBitmap(alert.albumArt)
                    expandedArtwork.setImageBitmap(alert.albumArt)
                } else {
                    miniLeftIcon.setImageResource(R.drawable.ic_music_note)
                    compactArtwork.setImageResource(R.drawable.ic_music_note)
                    expandedArtwork.setImageResource(R.drawable.ic_music_note)
                }

                miniAudioWave.visibility = View.VISIBLE
                miniRightText.visibility = View.GONE
                miniAudioWave.setPlaying(alert.isPlaying)

                compactTitle.text = alert.title
                compactSubtitle.text = alert.artist
                expandedTitle.text = alert.title
                expandedSubtitle.text = alert.artist

                val playRes = if (alert.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                btnCompactPlayPause.setImageResource(playRes)
                btnExpandedPlayPause.setImageResource(playRes)

                compactMusicControls.visibility = View.VISIBLE
                compactCallControls.visibility = View.GONE
                compactGenericControls.visibility = View.GONE
                btnCompactSingleAction.visibility = View.GONE

                expandedMusicSeekRow.visibility = View.VISIBLE
                expandedDetailBanner.visibility = View.GONE
                expandedMusicActions.visibility = View.VISIBLE
                expandedCallActions.visibility = View.GONE
                expandedGenericActions.visibility = View.GONE

                updateMusicProgressUi(alert)
            }

            is LiveAlertPayload.CallAlert -> {
                miniLeftIcon.setImageResource(R.drawable.ic_call)
                compactArtwork.setImageResource(R.drawable.ic_call)
                expandedArtwork.setImageResource(R.drawable.ic_call)

                miniAudioWave.setPlaying(false)
                miniAudioWave.visibility = View.GONE
                miniRightText.visibility = View.VISIBLE
                miniRightText.setTextColor(Color.parseColor("#00E676"))

                compactTitle.text = alert.callerName
                expandedTitle.text = alert.callerName
                expandedSubtitle.text = alert.statusText

                val speakerTint = if (alert.isSpeakerOn) Color.parseColor("#38BDF8") else Color.WHITE
                btnCompactSpeaker.imageTintList = ColorStateList.valueOf(speakerTint)
                btnExpandedSpeaker.text = if (alert.isSpeakerOn) "Speaker: On" else "Speaker: Off"

                compactMusicControls.visibility = View.GONE
                compactCallControls.visibility = View.VISIBLE
                compactGenericControls.visibility = View.GONE
                btnCompactSingleAction.visibility = View.GONE

                expandedMusicSeekRow.visibility = View.GONE
                expandedDetailBanner.visibility = View.VISIBLE
                expandedMusicActions.visibility = View.GONE
                expandedCallActions.visibility = View.VISIBLE
                expandedGenericActions.visibility = View.GONE

                updateCallTimerUi(alert)
            }

            is LiveAlertPayload.NavigationAlert -> {
                miniLeftIcon.setImageResource(R.drawable.ic_navigation)
                compactArtwork.setImageResource(R.drawable.ic_navigation)
                expandedArtwork.setImageResource(R.drawable.ic_navigation)

                miniAudioWave.setPlaying(false)
                miniAudioWave.visibility = View.GONE
                miniRightText.visibility = View.VISIBLE
                miniRightText.setTextColor(Color.parseColor("#38BDF8"))
                miniRightText.text = alert.statusChip

                compactTitle.text = alert.title
                compactSubtitle.text = alert.subtitle
                expandedTitle.text = alert.title
                expandedSubtitle.text = "Live Navigation & Tracking"
                expandedDetailBanner.text = alert.subtitle

                compactMusicControls.visibility = View.GONE
                compactCallControls.visibility = View.GONE
                compactGenericControls.visibility = View.VISIBLE
                btnCompactSingleAction.visibility = View.GONE

                expandedMusicSeekRow.visibility = View.GONE
                expandedDetailBanner.visibility = View.VISIBLE
                expandedMusicActions.visibility = View.GONE
                expandedCallActions.visibility = View.GONE
                expandedGenericActions.visibility = View.VISIBLE
                btnExpandedOpenApp.text = "Open App"
                btnExpandedStop.text = "Stop"
            }

            is LiveAlertPayload.TimerAlert -> {
                miniLeftIcon.setImageResource(R.drawable.ic_timer)
                compactArtwork.setImageResource(R.drawable.ic_timer)
                expandedArtwork.setImageResource(R.drawable.ic_timer)

                miniAudioWave.setPlaying(false)
                miniAudioWave.visibility = View.GONE
                miniRightText.visibility = View.VISIBLE
                miniRightText.setTextColor(Color.parseColor("#FFB300"))

                compactTitle.text = alert.label
                expandedTitle.text = alert.label
                expandedSubtitle.text = if (alert.isCountdown) "Active Countdown" else "Active Stopwatch"

                compactMusicControls.visibility = View.GONE
                compactCallControls.visibility = View.GONE
                compactGenericControls.visibility = View.VISIBLE
                btnCompactSingleAction.visibility = View.GONE

                expandedMusicSeekRow.visibility = View.GONE
                expandedDetailBanner.visibility = View.VISIBLE
                expandedMusicActions.visibility = View.GONE
                expandedCallActions.visibility = View.GONE
                expandedGenericActions.visibility = View.VISIBLE
                btnExpandedOpenApp.text = "Open App"
                btnExpandedStop.text = "Dismiss"

                updateTimerUi(alert)
            }

            is LiveAlertPayload.TorchAlert -> {
                miniLeftIcon.setImageResource(R.drawable.ic_flashlight)
                compactArtwork.setImageResource(R.drawable.ic_flashlight)
                expandedArtwork.setImageResource(R.drawable.ic_flashlight)

                miniAudioWave.setPlaying(false)
                miniAudioWave.visibility = View.GONE
                miniRightText.visibility = View.VISIBLE
                miniRightText.setTextColor(Color.parseColor("#FACC15"))
                miniRightText.text = alert.label

                compactTitle.text = alert.label
                compactSubtitle.text = alert.detail
                expandedTitle.text = "Flashlight Active"
                expandedSubtitle.text = "Camera LED Torch"
                expandedDetailBanner.text = "Tap Turn Off Torch to disable flashlight immediately"

                compactMusicControls.visibility = View.GONE
                compactCallControls.visibility = View.GONE
                compactGenericControls.visibility = View.GONE
                btnCompactSingleAction.visibility = View.VISIBLE
                btnCompactSingleAction.text = "Turn Off Torch"
                btnCompactSingleAction.setBackgroundResource(R.drawable.bg_pill_red_rect)

                expandedMusicSeekRow.visibility = View.GONE
                expandedDetailBanner.visibility = View.VISIBLE
                expandedMusicActions.visibility = View.GONE
                expandedCallActions.visibility = View.GONE
                expandedGenericActions.visibility = View.VISIBLE
                btnExpandedOpenApp.text = "Keep On"
                btnExpandedStop.text = "Turn Off Torch"
            }

            is LiveAlertPayload.HotspotAlert -> {
                miniLeftIcon.setImageResource(R.drawable.ic_hotspot)
                compactArtwork.setImageResource(R.drawable.ic_hotspot)
                expandedArtwork.setImageResource(R.drawable.ic_hotspot)

                miniAudioWave.setPlaying(false)
                miniAudioWave.visibility = View.GONE
                miniRightText.visibility = View.VISIBLE
                miniRightText.setTextColor(Color.parseColor("#2DD4BF"))
                miniRightText.text = alert.title

                compactTitle.text = alert.title
                compactSubtitle.text = alert.subtitle
                expandedTitle.text = "Personal Hotspot"
                expandedSubtitle.text = "Wi-Fi Tethering Active"
                expandedDetailBanner.text = alert.subtitle

                compactMusicControls.visibility = View.GONE
                compactCallControls.visibility = View.GONE
                compactGenericControls.visibility = View.GONE
                btnCompactSingleAction.visibility = View.VISIBLE
                btnCompactSingleAction.text = "Hotspot Settings"
                btnCompactSingleAction.setBackgroundResource(R.drawable.bg_pill_chip)

                expandedMusicSeekRow.visibility = View.GONE
                expandedDetailBanner.visibility = View.VISIBLE
                expandedMusicActions.visibility = View.GONE
                expandedCallActions.visibility = View.GONE
                expandedGenericActions.visibility = View.VISIBLE
                btnExpandedOpenApp.text = "Hotspot Settings"
                btnExpandedStop.text = "Dismiss"
            }

            is LiveAlertPayload.ChargingAlert -> {
                miniLeftIcon.setImageResource(R.drawable.ic_bolt)
                compactArtwork.setImageResource(R.drawable.ic_bolt)
                expandedArtwork.setImageResource(R.drawable.ic_bolt)

                miniAudioWave.setPlaying(false)
                miniAudioWave.visibility = View.GONE
                miniRightText.visibility = View.VISIBLE
                miniRightText.setTextColor(Color.parseColor("#00E676"))
                miniRightText.text = "${alert.batteryPct}%"

                compactTitle.text = "${alert.chargingLabel} • ${alert.batteryPct}%"
                compactSubtitle.text = if (alert.isFastCharging) "Fast Charge Active" else "Standard Charge"
                expandedTitle.text = "${alert.chargingLabel} (${alert.batteryPct}%)"
                expandedSubtitle.text = "POCO M4 5G Battery Monitor"
                val tempC = alert.tempTenthsC / 10f
                expandedDetailBanner.text = "Voltage: ${alert.voltageMv} mV  •  Temp: ${"%.1f".format(tempC)}°C"

                compactMusicControls.visibility = View.GONE
                compactCallControls.visibility = View.GONE
                compactGenericControls.visibility = View.VISIBLE
                btnCompactSingleAction.visibility = View.GONE

                expandedMusicSeekRow.visibility = View.GONE
                expandedDetailBanner.visibility = View.VISIBLE
                expandedMusicActions.visibility = View.GONE
                expandedCallActions.visibility = View.GONE
                expandedGenericActions.visibility = View.VISIBLE
                btnExpandedOpenApp.text = "Battery"
                btnExpandedStop.text = "Dismiss"
            }
        }
    }

    private fun applyColorsAndBorders(alert: LiveAlertPayload?) {
        val preset = config.colorPreset
        var accent = preset.accentColor
        var border = preset.borderColor

        if (config.adaptivePalette && alert is LiveAlertPayload.MusicAlert && alert.albumArt != null) {
            val extracted = extractAlbumAccent(alert.albumArt)
            if (extracted != null) {
                accent = extracted
                border = blendWithAlpha(extracted, 210)
            }
        } else if (alert is LiveAlertPayload.CallAlert) {
            accent = Color.parseColor("#00E676")
            if (preset.id == "pure_oled_black" || preset.id == "charcoal") {
                border = Color.parseColor("#0F5132")
            }
        } else if (alert is LiveAlertPayload.NavigationAlert) {
            accent = Color.parseColor("#38BDF8")
            if (preset.id == "pure_oled_black" || preset.id == "charcoal") {
                border = Color.parseColor("#0C4A6E")
            }
        } else if (alert is LiveAlertPayload.TorchAlert) {
            accent = Color.parseColor("#FACC15")
            if (preset.id == "pure_oled_black" || preset.id == "charcoal") {
                border = Color.parseColor("#854D0E")
            }
        } else if (alert is LiveAlertPayload.HotspotAlert) {
            accent = Color.parseColor("#2DD4BF")
            if (preset.id == "pure_oled_black" || preset.id == "charcoal") {
                border = Color.parseColor("#115E59")
            }
        }

        pillBackground.shape = GradientDrawable.RECTANGLE
        pillBackground.setColor(preset.bgColor)
        pillBackground.cornerRadius = animatedRadiusPx
        pillBackground.setStroke(dpToPx(preset.borderWidthDp).roundToInt(), border)

        miniAudioWave.setWaveColor(accent)
        expandedSeekBar.progressTintList = ColorStateList.valueOf(accent)
        expandedSeekBar.thumbTintList = ColorStateList.valueOf(accent)
    }

    private fun extractAlbumAccent(bitmap: Bitmap): Int? {
        val genId = bitmap.generationId
        if (genId == lastPaletteGenId && cachedPaletteAccent != null) {
            return cachedPaletteAccent
        }
        val thumb = Bitmap.createScaledBitmap(bitmap, 48, 48, false)
        val palette = Palette.from(thumb).maximumColorCount(8).generate()
        if (thumb !== bitmap) thumb.recycle()

        val color = palette.getLightVibrantColor(
            palette.getVibrantColor(
                palette.getDominantColor(Color.parseColor("#38BDF8"))
            )
        )
        lastPaletteGenId = genId
        cachedPaletteAccent = color
        return color
    }

    private fun restartTickerIfNeeded(alert: LiveAlertPayload) {
        mainHandler.removeCallbacks(tickerRunnable)
        val needsTick = when (alert) {
            is LiveAlertPayload.CallAlert -> true
            is LiveAlertPayload.TimerAlert -> true
            is LiveAlertPayload.MusicAlert -> alert.isPlaying && currentStage == AlertStage.EXPANDED_CARD
            else -> false
        }
        if (needsTick && currentStage != AlertStage.IDLE) {
            mainHandler.postDelayed(tickerRunnable, 500L)
        }
    }

    private fun updateLiveTickFields(alert: LiveAlertPayload) {
        when (alert) {
            is LiveAlertPayload.CallAlert -> updateCallTimerUi(alert)
            is LiveAlertPayload.TimerAlert -> updateTimerUi(alert)
            is LiveAlertPayload.MusicAlert -> updateMusicProgressUi(alert)
            else -> Unit
        }
    }

    private fun updateCallTimerUi(call: LiveAlertPayload.CallAlert) {
        val formatted = if (call.isIncoming) {
            "Incoming"
        } else {
            val sec = ((SystemClock.elapsedRealtime() - call.startTimeElapsedMs) / 1000L).coerceAtLeast(0L)
            formatSeconds(sec)
        }
        miniRightText.text = formatted
        compactSubtitle.text = "${call.statusText} • $formatted"
        expandedDetailBanner.text = "${call.statusText}  •  Duration $formatted"
    }

    private fun updateTimerUi(timer: LiveAlertPayload.TimerAlert) {
        val now = SystemClock.elapsedRealtime()
        val deltaMs = if (timer.isCountdown) {
            (timer.baseElapsedRealtimeMs - now).coerceAtLeast(0L)
        } else {
            (now - timer.baseElapsedRealtimeMs).coerceAtLeast(0L)
        }
        val formatted = formatSeconds(deltaMs / 1000L)
        miniRightText.text = formatted
        compactSubtitle.text = formatted
        expandedDetailBanner.text = if (timer.isCountdown) "Remaining: $formatted" else "Elapsed: $formatted"
    }

    private fun updateMusicProgressUi(music: LiveAlertPayload.MusicAlert) {
        val duration = music.durationMs.coerceAtLeast(0L)
        val livePos = if (music.isPlaying) {
            val elapsed = (SystemClock.elapsedRealtime() - music.positionTimestampMs).coerceAtLeast(0L)
            (music.positionMs + (elapsed * music.playbackSpeed).toLong()).coerceAtMost(
                if (duration > 0L) duration else Long.MAX_VALUE
            )
        } else {
            music.positionMs.coerceAtLeast(0L)
        }
        expandedElapsedText.text = formatMillis(livePos)
        expandedDurationText.text = if (duration > 0L) formatMillis(duration) else "--:--"
        if (!isUserSeeking && duration > 0L) {
            val progress = ((livePos * 1000L) / duration).toInt().coerceIn(0, 1000)
            expandedSeekBar.progress = progress
        }
    }

    private fun openCurrentAlertApp() {
        val alert = currentAlert ?: return
        val pendingIntent = when (alert) {
            is LiveAlertPayload.CallAlert -> alert.contentIntent
            is LiveAlertPayload.NavigationAlert -> alert.contentIntent
            is LiveAlertPayload.TimerAlert -> alert.contentIntent
            is LiveAlertPayload.HotspotAlert -> alert.contentIntent
            else -> null
        }
        if (pendingIntent != null) {
            try {
                pendingIntent.send()
                transitionToStage(AlertStage.MINI_PILL)
                return
            } catch (_: Throwable) {
            }
        }
        when (alert) {
            is LiveAlertPayload.ChargingAlert -> {
                try {
                    context.startActivity(Intent(Intent.ACTION_POWER_USAGE_SUMMARY).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    })
                } catch (_: Throwable) {
                }
            }
            is LiveAlertPayload.HotspotAlert -> {
                AlertStateBus.handleOpenHotspotSettings()
            }
            is LiveAlertPayload.TorchAlert -> {
                transitionToStage(AlertStage.MINI_PILL)
                return
            }
            is LiveAlertPayload.MusicAlert -> AlertStateBus.actionDelegate?.onOpenPackage(alert.packageName)
            is LiveAlertPayload.CallAlert -> AlertStateBus.actionDelegate?.onOpenPackage(alert.packageName)
            is LiveAlertPayload.NavigationAlert -> AlertStateBus.actionDelegate?.onOpenPackage(alert.packageName)
            is LiveAlertPayload.TimerAlert -> AlertStateBus.actionDelegate?.onOpenPackage(alert.packageName)
        }
        transitionToStage(AlertStage.MINI_PILL)
    }

    private fun formatMillis(ms: Long): String = formatSeconds(ms / 1000L)

    private fun formatSeconds(totalSec: Long): String {
        val hrs = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hrs > 0L) {
            "%d:%02d:%02d".format(hrs, mins, secs)
        } else {
            "%02d:%02d".format(mins, secs)
        }
    }

    private fun blendWithAlpha(color: Int, alpha: Int): Int {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
    }

    private fun dpToPx(dp: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        dp,
        context.resources.displayMetrics
    )
}
