package com.elkhatep.aiplayer

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var accBadge: TextView
    private lateinit var overlayBadge: TextView
    private lateinit var scenariosCountTv: TextView

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(this, FloatingOverlayService::class.java).apply {
                putExtra("RESULT_CODE", result.resultCode)
                putExtra("DATA_INTENT", result.data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            moveTaskToBack(true)
        } else {
            Toast.makeText(this, "⚠️ يلزم السماح بتصوير الشاشة لتشغيل الرؤية البصرية", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#070B14"))
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(36, 48, 36, 48)
        }

        val versionPill = TextView(this).apply {
            text = "⚡ AI VISION ENGINE v3.0"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#00E5FF"))
            setPadding(24, 8, 24, 8)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1400E5FF"))
                setStroke(1, Color.parseColor("#4400E5FF"))
                cornerRadius = 50f
            }
        }

        val title = TextView(this).apply {
            text = "Smart AutoClicker Pro"
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 16, 0, 6)
        }

        val subtitle = TextView(this).apply {
            text = "محرك الإدراك البصري الهرمي وقواعد IF / ELSE للألعاب الحية"
            textSize = 13f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 32)
        }

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 24, 28, 24)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F172A"))
                setStroke(2, Color.parseColor("#1E293B"))
                cornerRadius = 28f
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 28 }
        }

        val statusHeader = TextView(this).apply {
            text = "🛡️ حالة جاهزية النظام"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 18)
        }
        statusCard.addView(statusHeader)

        val accRow = buildPermissionRow("خدمة النقر الذكي (Accessibility)", "مطلوبة لتنفيذ اللمسات") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        accBadge = accRow.second
        statusCard.addView(accRow.first)

        statusCard.addView(createDivider())

        val ovRow = buildPermissionRow("الظهور فوق الألعاب (Overlay)", "مطلوبة لعرض الشريط العائم") {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else {
                Toast.makeText(this, "✅ الصلاحية مفعّلة بالفعل", Toast.LENGTH_SHORT).show()
            }
        }
        overlayBadge = ovRow.second
        statusCard.addView(ovRow.first)

        statusCard.addView(createDivider())

        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 10, 0, 4)
        }
        val statsLabel = TextView(this).apply {
            text = "📂 السيناريوهات المحفوظة"
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        scenariosCountTv = TextView(this).apply {
            text = "0 سيناريو"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FFAB00"))
        }
        statsRow.addView(statsLabel)
        statsRow.addView(scenariosCountTv)
        statusCard.addView(statsRow)

        val btnLaunch = TextView(this).apply {
            text = "🚀 تشغيل لوحة التحكم العائمة"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#041014"))
            gravity = Gravity.CENTER
            setPadding(32, 28, 32, 28)
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#00E676"), Color.parseColor("#00E5FF"))
            ).apply {
                cornerRadius = 32f
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 24 }
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "فعّل صلاحية الظهور فوق التطبيقات أولاً", Toast.LENGTH_SHORT).show()
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    return@setOnClickListener
                }
                if (GameAccessibilityService.instance == null) {
                    Toast.makeText(this@MainActivity, "فعّل خدمة إمكانية الوصول أولاً", Toast.LENGTH_SHORT).show()
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    return@setOnClickListener
                }
                val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projectionLauncher.launch(mgr.createScreenCaptureIntent())
            }
        }

        val tipsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 20, 24, 20)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0B1324"))
                setStroke(1, Color.parseColor("#1E293B"))
                cornerRadius = 24f
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        tipsCard.addView(TextView(this).apply {
            text = "💡 دليل الاستخدام السريع:\n• اضغط (🌳 الشجرة) لبناء لقطاتك الهرمية.\n• استخدم (+فرع) للخطوات التابعة و (+ELSE) للبدائل.\n• يمكنك تصغير الشريط العائم إلى أيقونة صغيرة أثناء اللعب."
            textSize = 12f
            setLineSpacing(6f, 1.15f)
            setTextColor(Color.parseColor("#94A3B8"))
        })

        root.addView(versionPill)
        root.addView(title)
        root.addView(subtitle)
        root.addView(statusCard)
        root.addView(btnLaunch)
        root.addView(tipsCard)

        scroll.addView(root)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        updateSystemStatus()
    }

    private fun updateSystemStatus() {
        val isAccOn = GameAccessibilityService.instance != null
        styleBadge(accBadge, isAccOn)

        val isOverlayOn = Settings.canDrawOverlays(this)
        styleBadge(overlayBadge, isOverlayOn)

        val count = VisionEngine(this).getAllScenarios().size
        scenariosCountTv.text = "$count سيناريو محفوظ"
    }

    private fun styleBadge(tv: TextView, active: Boolean) {
        if (active) {
            tv.text = "✔ مفعّل"
            tv.setTextColor(Color.parseColor("#00E676"))
            tv.background = GradientDrawable().apply {
                setColor(Color.parseColor("#1A00E676"))
                setStroke(1, Color.parseColor("#5500E676"))
                cornerRadius = 30f
            }
        } else {
            tv.text = "✕ اضغط للتفعيل"
            tv.setTextColor(Color.parseColor("#FF5252"))
            tv.background = GradientDrawable().apply {
                setColor(Color.parseColor("#1AFF5252"))
                setStroke(1, Color.parseColor("#55FF5252"))
                cornerRadius = 30f
            }
        }
    }

    private fun buildPermissionRow(title: String, desc: String, onClick: () -> Unit): Pair<LinearLayout, TextView> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 8, 0, 8)
            setOnClickListener { onClick() }
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(TextView(this).apply {
            text = title
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        })
        textCol.addView(TextView(this).apply {
            text = desc
            textSize = 11f
            setTextColor(Color.parseColor("#64748B"))
        })

        val badge = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(18, 8, 18, 8)
        }

        row.addView(textCol)
        row.addView(badge)
        return Pair(row, badge)
    }

    private fun createDivider(): View {
        return View(this).apply {
            setBackgroundColor(Color.parseColor("#1E293B"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                topMargin = 10
                bottomMargin = 10
            }
        }
    }
}\n