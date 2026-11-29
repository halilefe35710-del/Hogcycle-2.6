package com.ajan3169.cyclesim

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Path
import android.graphics.PixelFormat
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HogAccessibilityService : AccessibilityService() {

    companion object {
        var instance: HogAccessibilityService? = null
        var pendingProjection: MediaProjection? = null
        val logs = mutableListOf<String>()
        var onLogUpdated: (() -> Unit)? = null

        fun log(msg: String) {
            val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            val line = "[$stamp] $msg"
            synchronized(logs) {
                logs.add(0, line)
                if (logs.size > 80) logs.removeLast()
            }
            Handler(Looper.getMainLooper()).post { onLogUpdated?.invoke() }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val engine = CycleEngine()
    private lateinit var calibrationConfig: CalibrationConfig
    private lateinit var learner: AdaptiveLearner
    private var calibrationData: CalibrationData? = null

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var tvStatus: TextView? = null
    private var tvLearn: TextView? = null

    private var isRunning = false
    private var isPaused = false

    private val loopRunnable = object : Runnable {
        override fun run() {
            if (isRunning && !isPaused) {
                stepSimulation()
            }
            handler.postDelayed(this, 450L)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        calibrationConfig = CalibrationConfig(this)
        learner = AdaptiveLearner(this)
        calibrationData = calibrationConfig.load()
        showOverlay()
        handler.post(loopRunnable)
        log("Servis bağlandı ve yüzen panel açıldı.")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        isRunning = false
        log("Servis kesildi, durduruldu.")
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacks(loopRunnable)
        removeOverlay()
        instance = null
        super.onDestroy()
    }

    fun startSession() {
        calibrationData = calibrationConfig.load()
        isRunning = true
        isPaused = false
        updateOverlayText()
        log("Oturum BAŞLATILDI.")
    }

    fun pauseOrResumeSession() {
        if (!isRunning) return
        isPaused = !isPaused
        updateOverlayText()
        log(if (isPaused) "Oturum DURAKLATILDI." else "Oturum DEVAM EDİYOR.")
    }

    fun stopSession() {
        if (isRunning) {
            learner.finalizePendingMove(engine.threat, engine.elixir)
        }
        isRunning = false
        isPaused = false
        updateOverlayText()
        log("Oturum DURDURULDU.")
    }

    fun resetLearningData() {
        learner.resetLearning()
        updateOverlayText()
        log("Öğrenme ağırlıkları sıfırlandı.")
    }

    private fun stepSimulation() {
        val cal = calibrationData ?: calibrationConfig.load()
        val hasExternalElixir = false // İleride ekran karesi bağlandığında true yapılır
        engine.tickTime(0.45f, useInternalRegen = !hasExternalElixir)
        learner.observeTick(engine.threat, engine.elixir)

        // Öğrenilmiş eşik farkını hücum eşiğine uygula
        val rawDecision = engine.evaluateNextMove()
        val adjustedDecision = rawDecision?.let { decision ->
            if (decision.state == BotState.COUNTER_PUSH) {
                val baseThresh = if (engine.elapsedSec >= 180f) 5.5f else 7.0f
                val effectiveThresh = (baseThresh + learner.getPushThresholdOffset()).coerceIn(4.5f, 8.5f)
                if (engine.elixir < effectiveThresh) null else decision
            } else {
                decision
            }
        }

        if (adjustedDecision != null) {
            val threatBefore = engine.threat
            val elixirBefore = engine.elixir
            engine.commitPlay(adjustedDecision)
            learner.recordMove(adjustedDecision, threatBefore, elixirBefore)

            val slotPt = cal.slots[adjustedDecision.slotIndex]
            val zonePt = cal.zones[adjustedDecision.zoneKey] ?: NormPoint(0.50f, 0.55f)
            dispatchTapSequence(slotPt, zonePt)

            val zScore = String.format("%.2f", learner.getZoneScore(adjustedDecision.zoneKey))
            log("${adjustedDecision.reason} [BölgeSkor:$zScore] | İksir:${String.format("%.1f", engine.elixir)}")
        }
        updateOverlayText()
    }

    private fun dispatchTapSequence(slot: NormPoint, target: NormPoint) {
        val dm = resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels

        val sX = (slot.x * w).coerceIn(1f, w - 2f)
        val sY = (slot.y * h).coerceIn(1f, h - 2f)
        val tX = (target.x * w).coerceIn(1f, w - 2f)
        val tY = (target.y * h).coerceIn(1f, h - 2f)

        val tapSlot = GestureDescription.StrokeDescription(
            Path().apply { moveTo(sX, sY) },
            0L,
            60L
        )
        dispatchGesture(GestureDescription.Builder().addStroke(tapSlot).build(), null, null)

        handler.postDelayed({
            if (!isRunning || isPaused) return@postDelayed
            val tapTarget = GestureDescription.StrokeDescription(
                Path().apply { moveTo(tX, tY) },
                0L,
                60L
            )
            dispatchGesture(GestureDescription.Builder().addStroke(tapTarget).build(), null, null)
        }, 90L)
    }

    @SuppressLint("InflateParams")
    private fun showOverlay() {
        if (overlayView != null) return
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 180
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xDD14161F.toInt())
            setPadding(20, 16, 20, 16)
        }

        val statusView = TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 12f
        }
        tvStatus = statusView

        val learnView = TextView(this).apply {
            setTextColor(0xFFA5D6A7.toInt())
            textSize = 11f
            setPadding(0, 4, 0, 8)
        }
        tvLearn = learnView

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val btnStart = Button(this).apply {
            text = "Start"
            setOnClickListener { startSession() }
        }
        val btnPause = Button(this).apply {
            text = "Pause"
            setOnClickListener { pauseOrResumeSession() }
        }
        val btnStop = Button(this).apply {
            text = "Stop"
            setOnClickListener { stopSession() }
        }

        btnRow.addView(btnStart)
        btnRow.addView(btnPause)
        btnRow.addView(btnStop)
        container.addView(statusView)
        container.addView(learnView)
        container.addView(btnRow)

        overlayView = container
        updateOverlayText()
        windowManager?.addView(overlayView, params)
    }

    private fun updateOverlayText() {
        val stateLabel = when {
            !isRunning -> "STOPPED"
            isPaused -> "PAUSED"
            else -> "RUNNING (${engine.currentState.name})"
        }
        tvStatus?.text = "$stateLabel | İksir: ${String.format("%.1f", engine.elixir)} | Son: ${engine.lastPlayedId ?: "-"}"
        if (::learner.isInitialized) {
            tvLearn?.text = learner.getSummaryText()
        }
    }

    private fun removeOverlay() {
        overlayView?.let {
            windowManager?.removeView(it)
            overlayView = null
        }
    }
}
