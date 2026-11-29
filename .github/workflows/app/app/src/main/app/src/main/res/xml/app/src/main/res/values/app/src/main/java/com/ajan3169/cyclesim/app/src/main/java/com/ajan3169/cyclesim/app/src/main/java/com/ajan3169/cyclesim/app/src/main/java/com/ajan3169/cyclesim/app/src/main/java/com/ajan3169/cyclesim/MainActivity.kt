package com.ajan3169.cyclesim

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : Activity() {

    private lateinit var tvStatus: TextView
    private lateinit var tvLogs: TextView

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val mpManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            HogAccessibilityService.pendingProjection = mpManager.getMediaProjection(result.resultCode, result.data!!)
            HogAccessibilityService.log("MediaProjection izni alındı.")
        } else {
            HogAccessibilityService.log("MediaProjection izni verilmedi.")
        }
        refreshUi()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 40, 32, 32)
        }

        val title = TextView(this).apply {
            text = "HogCycleSim Kontrol Merkezi"
            textSize = 20f
            setPadding(0, 0, 0, 16)
        }

        tvStatus = TextView(this).apply {
            textSize = 14f
            setPadding(0, 0, 0, 20)
        }

        val btnAccessibility = Button(this).apply {
            text = "1. Erişilebilirlik Servisini Aç"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val btnOverlay = Button(this).apply {
            text = "2. Pencere Üstü Gösterim İzni"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                } else {
                    HogAccessibilityService.log("Overlay izni zaten aktif.")
                    refreshUi()
                }
            }
        }

        val btnProjection = Button(this).apply {
            text = "3. Ekran Yakalama İzni İste"
            setOnClickListener {
                val mpManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projectionLauncher.launch(mpManager.createScreenCaptureIntent())
            }
        }

        val btnResetLearning = Button(this).apply {
            text = "Öğrenme Ağırlıklarını Sıfırla"
            setOnClickListener {
                HogAccessibilityService.instance?.resetLearningData()
                refreshUi()
            }
        }

        tvLogs = TextView(this).apply {
            textSize = 12f
        }

        val scroll = ScrollView(this).apply {
            setPadding(0, 20, 0, 0)
            addView(tvLogs)
        }

        root.addView(title)
        root.addView(tvStatus)
        root.addView(btnAccessibility)
        root.addView(btnOverlay)
        root.addView(btnProjection)
        root.addView(btnResetLearning)
        root.addView(scroll)

        setContentView(root)
        HogAccessibilityService.onLogUpdated = { refreshUi() }
        refreshUi()
    }

    override fun onResume() {
        super.onResume()
        refreshUi()
    }

    private fun refreshUi() {
        val accActive = HogAccessibilityService.instance != null
        val overlayActive = Settings.canDrawOverlays(this)
        val projReady = HogAccessibilityService.pendingProjection != null

        tvStatus.text = """
            Erişilebilirlik: ${if (accActive) "AKTİF" else "KAPALI"}
            Overlay İzni: ${if (overlayActive) "AKTİF" else "KAPALI"}
            MediaProjection: ${if (projReady) "HAZIR" else "BEKLENİYOR"}
        """.trimIndent()

        tvLogs.text = synchronized(HogAccessibilityService.logs) {
            if (HogAccessibilityService.logs.isEmpty()) {
                "Henüz kayıt yok."
            } else {
                HogAccessibilityService.logs.joinToString("\n")
            }
        }
    }
}
