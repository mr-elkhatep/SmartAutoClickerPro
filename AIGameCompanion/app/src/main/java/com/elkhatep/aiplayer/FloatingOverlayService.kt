package com.elkhatep.aiplayer

import android.app.*
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.*
import android.widget.*

class FloatingOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var controlBar: LinearLayout
    private lateinit var expandedContainer: LinearLayout
    private lateinit var collapsedBubble: TextView
    private lateinit var statusDot: View
    private lateinit var screenGrabber: ScreenGrabber
    private lateinit var visionEngine: VisionEngine

    private var cropOverlay: View? = null
    private var modalOverlay: View? = null
    private val handler = Handler(Looper.getMainLooper())

    private var isRunning = false
    private var isCollapsed = false
    private var activeScenario: VisionEngine.VisionScenario? = null
    private var copiedShotClipboard: VisionEngine.HierarchicalShot? = null
    private var scenarioChipRef: TextView? = null
    private var playChipRef: TextView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotification()
        val resultCode = intent?.getIntExtra("RESULT_CODE", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val dataIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra("DATA_INTENT", Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra("DATA_INTENT")
        }

        if (resultCode == Activity.RESULT_OK && dataIntent != null) {
            screenGrabber.startProjection(resultCode, dataIntent)
            Toast.makeText(this, "👁️ بث الرؤية الحية جاهز!", Toast.LENGTH_SHORT).show()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundNotification() {
        val channelId = "smart_autoclicker_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Smart AutoClicker Vision", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
                .setContentTitle("Smart AutoClicker Pro")
                .setContentText("لوحة التحكم العائمة نشطة")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this).setContentTitle("Smart AutoClicker Pro").build()
        }
        startForeground(101, notification)
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        screenGrabber = ScreenGrabber(this)
        visionEngine = VisionEngine(this)
        activeScenario = visionEngine.getAllScenarios().firstOrNull()

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

        controlBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12, 8, 12, 8)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F00B1120"))
                cornerRadius = 60f
                setStroke(2, Color.parseColor("#5500E5FF"))
            }
        }

        collapsedBubble = TextView(this).apply {
            text = "👁️"
            textSize = 18f
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(16, 10, 16, 10)
            setOnClickListener { toggleCollapse(false) }
        }

        expandedContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        statusDot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(14, 14).apply { marginStart = 6; marginEnd = 8 }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#64748B"))
            }
        }

        val btnScenarios = createChip(getScenarioLabel(), "#1E293B", "#FFAB00") {
            if (!isRunning) showScenariosManagerModal(overlayType)
        }
        scenarioChipRef = btnScenarios

        val btnTree = createChip("🌳 الشجرة", "#1E293B", "#00E5FF") {
            if (isRunning) return@createChip
            val scn = activeScenario
            if (scn == null) {
                showCreateScenarioModal(overlayType, openTreeAfter = true)
            } else {
                showHierarchyTreeModal(scn, overlayType)
            }
        }

        val btnPlay = createChip("▶ تشغيل", "#00E676", "#041014") {
            if (!isRunning) {
                val scn = activeScenario
                if (scn == null || scn.rootShots.isEmpty()) {
                    Toast.makeText(this, "أضف لقطات هرمية في (🌳 الشجرة) أولاً!", Toast.LENGTH_SHORT).show()
                    return@createChip
                }
                isRunning = true
                updateRadarColor("#00E676")
                playChipRef?.let { styleChip(it, "⏸ إيقاف", "#FF5252", "#FFFFFF") }
                runHierarchyLoop(scn, overlayType)
            } else {
                isRunning = false
                updateRadarColor("#64748B")
                playChipRef?.let { styleChip(it, "▶ تشغيل", "#00E676", "#041014") }
            }
        }
        playChipRef = btnPlay

        val btnMinimize = createChip("—", "#1E293B", "#94A3B8") {
            toggleCollapse(true)
        }

        val btnClose = createChip("✕", "#2A151D", "#FF5252") {
            isRunning = false
            removeCrop()
            removeModal()
            screenGrabber.stopProjection()
            stopSelf()
        }

        expandedContainer.addView(statusDot)
        expandedContainer.addView(btnScenarios)
        expandedContainer.addView(btnTree)
        expandedContainer.addView(btnPlay)
        expandedContainer.addView(btnMinimize)
        expandedContainer.addView(btnClose)

        controlBar.addView(collapsedBubble)
        controlBar.addView(expandedContainer)

        val barParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 16; y = 80 }

        controlBar.setOnTouchListener(object : View.OnTouchListener {
            var initX = 0; var initY = 0; var touchX = 0f; var touchY = 0f; var moved = false
            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initX = barParams.x; initY = barParams.y
                        touchX = event.rawX; touchY = event.rawY
                        moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - touchX).toInt()
                        val dy = (event.rawY - touchY).toInt()
                        if (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8) moved = true
                        barParams.x = initX + dx
                        barParams.y = initY + dy
                        windowManager.updateViewLayout(controlBar, barParams)
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved && isCollapsed) toggleCollapse(false)
                        return true
                    }
                }
                return false
            }
        })

        windowManager.addView(controlBar, barParams)
    }

    private fun toggleCollapse(collapse: Boolean) {
        isCollapsed = collapse
        if (collapse) {
            expandedContainer.visibility = View.GONE
            collapsedBubble.visibility = View.VISIBLE
            collapsedBubble.text = if (isRunning) "⚡" else "👁️"
        } else {
            collapsedBubble.visibility = View.GONE
            expandedContainer.visibility = View.VISIBLE
        }
    }

    private fun updateRadarColor(hex: String) {
        handler.post {
            (statusDot.background as? GradientDrawable)?.setColor(Color.parseColor(hex))
        }
    }

    private fun getScenarioLabel(): String {
        val scn = activeScenario ?: return "📂 السيناريو"
        val shortName = if (scn.name.length > 8) scn.name.take(8) + ".." else scn.name
        return "📂 $shortName"
    }

    private fun runHierarchyLoop(scenario: VisionEngine.VisionScenario, overlayType: Int) {
        if (!isRunning) return

        val frame = screenGrabber.grabFrame()
        if (frame == null) {
            handler.postDelayed({ runHierarchyLoop(scenario, overlayType) }, 140)
            return
        }

        val result = visionEngine.evaluateHierarchy(frame, scenario.rootShots)
        frame.recycle()

        if (result != null && result.matchedShot != null) {
            val pct = (result.confidence * 100).toInt()
            val isElse = result.pathLabel.contains("ELSE")
            updateRadarColor(if (isElse) "#FFAB00" else "#00E5FF")
            handler.post {
                if (!isCollapsed) playChipRef?.text = "⏸ [${result.pathLabel}] $pct%"
            }
            showTapPulse(result.point.x, result.point.y, !isElse, overlayType)

            GameAccessibilityService.instance?.performTap(result.point.x, result.point.y) {
                handler.postDelayed({ runHierarchyLoop(scenario, overlayType) }, 240)
            }
        } else {
            updateRadarColor("#00E676")
            handler.post {
                if (!isCollapsed) playChipRef?.text = "⏸ مسح الهرم..."
            }
            handler.postDelayed({ runHierarchyLoop(scenario, overlayType) }, 140)
        }
    }

    private fun showHierarchyTreeModal(scn: VisionEngine.VisionScenario, overlayType: Int) {
        removeModal()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 22, 24, 22)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F70B1120"))
                cornerRadius = 30f
                setStroke(2, Color.parseColor("#00E5FF"))
            }
        }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply {
            text = "🌳 ${scn.name}"
            textSize = 14.5f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        if (copiedShotClipboard != null) {
            val btnPasteRoot = createChip("📥 لصق بالأصل", "#FFAB00", "#041014") {
                val clip = copiedShotClipboard ?: return@createChip
                scn.rootShots.add(visionEngine.deepCloneShot(clip))
                visionEngine.saveScenario(scn)
                showHierarchyTreeModal(scn, overlayType)
            }
            header.addView(btnPasteRoot)
        }

        val btnAddRoot = createChip("+ لقطة أم", "#00E676", "#041014") {
            removeModal()
            captureShotIntoList(scn, scn.rootShots, "🎯 ضع علامة + في منتصف اللقطة الأم", overlayType)
        }

        val btnX = createChip("✕", "#1E293B", "#94A3B8") { removeModal() }
        header.addView(title); header.addView(btnAddRoot); header.addView(btnX)
        card.addView(header)

        val scroll = ScrollView(this).apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 520) }
        val treeContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 16, 0, 0) }

        if (scn.rootShots.isEmpty()) {
            treeContainer.addView(TextView(this).apply {
                text = "الشجرة الهرمية فارغة حالياً\n\nاضغط (+ لقطة أم) في الأعلى لالتقاط أول مستوى، ثم أضف تحته فروعاً تابعة (+فرع) أو بدائل (+ELSE)."
                textSize = 12.5f
                setTextColor(Color.parseColor("#94A3B8"))
                gravity = Gravity.CENTER
                setPadding(24, 48, 24, 48)
            })
        } else {
            renderShotsRecursively(treeContainer, scn, scn.rootShots, depth = 0, branchTag = "ROOT", overlayType = overlayType)
        }

        scroll.addView(treeContainer)
        card.addView(scroll)

        val params = WindowManager.LayoutParams(
            700, WindowManager.LayoutParams.WRAP_CONTENT, overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }

        modalOverlay = card
        windowManager.addView(card, params)
    }

    private fun renderShotsRecursively(
        container: LinearLayout,
        scn: VisionEngine.VisionScenario,
        list: MutableList<VisionEngine.HierarchicalShot>,
        depth: Int,
        branchTag: String,
        overlayType: Int
    ) {
        list.forEachIndexed { idx, shot ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(12, 10, 12, 10)
                background = GradientDrawable().apply {
                    setColor(
                        when (branchTag) {
                            "ELSE" -> Color.parseColor("#241914")
                            "CHILD" -> Color.parseColor("#132238")
                            else -> Color.parseColor("#182234")
                        }
                    )
                    setStroke(
                        1,
                        when (branchTag) {
                            "ELSE" -> Color.parseColor("#FFAB00")
                            "CHILD" -> Color.parseColor("#00E5FF")
                            else -> Color.parseColor("#334155")
                        }
                    )
                    cornerRadius = 16f
                }
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = depth * 26
                    bottomMargin = 8
                }
            }

            if (depth > 0) {
                row.addView(TextView(this).apply {
                    text = "└─ "
                    textSize = 13f
                    setTextColor(if (branchTag == "ELSE") Color.parseColor("#FFAB00") else Color.parseColor("#00E5FF"))
                })
            }

            val thumb = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(54, 54)
                scaleType = ImageView.ScaleType.CENTER_CROP
                visionEngine.base64ToBitmap(shot.targetBase64)?.let { setImageBitmap(it) }
            }
            row.addView(thumb)

            val badgeText = when (branchTag) {
                "ELSE" -> " ELSE #${idx + 1}"
                "CHILD" -> " فرع #${idx + 1}"
                else -> " أصل #${idx + 1}"
            }

            val lbl = TextView(this).apply {
                text = badgeText
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (branchTag == "ELSE") Color.parseColor("#FFAB00") else Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(lbl)

            val btnAddChild = createMiniChip("+فرع", "#0B1120", "#00E5FF") {
                removeModal()
                captureShotIntoList(scn, shot.children, "↳ التقط اللقطة الفرعية", overlayType)
            }

            val btnAddElse = createMiniChip("+ELSE", "#0B1120", "#FFAB00") {
                removeModal()
                captureShotIntoList(scn, shot.elseChildren, "🔀 التقط اللقطة البديلة (ELSE)", overlayType)
            }

            val btnCopy = createMiniChip("📋", "#0B1120", "#00E676") {
                copiedShotClipboard = visionEngine.deepCloneShot(shot)
                Toast.makeText(this, "📋 تم نسخ اللقطة بكل فروعها!", Toast.LENGTH_SHORT).show()
                showHierarchyTreeModal(scn, overlayType)
            }

            if (copiedShotClipboard != null) {
                val btnPasteChild = createMiniChip("📥", "#FFAB00", "#041014") {
                    val clip = copiedShotClipboard ?: return@createMiniChip
                    shot.children.add(visionEngine.deepCloneShot(clip))
                    visionEngine.saveScenario(scn)
                    showHierarchyTreeModal(scn, overlayType)
                }
                row.addView(btnPasteChild)
            }

            val btnDel = createMiniChip("🗑", "#2A151D", "#FF5252") {
                list.removeAt(idx)
                visionEngine.saveScenario(scn)
                showHierarchyTreeModal(scn, overlayType)
            }

            row.addView(btnAddChild)
            row.addView(btnAddElse)
            row.addView(btnCopy)
            row.addView(btnDel)
            container.addView(row)

            if (shot.children.isNotEmpty()) {
                renderShotsRecursively(container, scn, shot.children, depth + 1, "CHILD", overlayType)
            }
            if (shot.elseChildren.isNotEmpty()) {
                renderShotsRecursively(container, scn, shot.elseChildren, depth + 1, "ELSE", overlayType)
            }
        }
    }

    private fun captureShotIntoList(
        scn: VisionEngine.VisionScenario,
        targetList: MutableList<VisionEngine.HierarchicalShot>,
        promptText: String,
        overlayType: Int
    ) {
        if (!screenGrabber.isReady) {
            Toast.makeText(this, "⚠️ فعّل تصوير الشاشة من التطبيق أولاً", Toast.LENGTH_SHORT).show()
            return
        }
        showTargetCropper(overlayType, promptText) { bmp ->
            val b64 = visionEngine.bitmapToBase64(bmp)
            bmp.recycle()
            targetList.add(VisionEngine.HierarchicalShot("shot_${System.nanoTime()}", "لقطة", b64))
            visionEngine.saveScenario(scn)
            showHierarchyTreeModal(scn, overlayType)
        }
    }

    private fun showCreateScenarioModal(overlayType: Int, openTreeAfter: Boolean = false) {
        removeModal()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 28, 32, 28)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F70B1120"))
                cornerRadius = 28f
                setStroke(2, Color.parseColor("#00E5FF"))
            }
        }

        val title = TextView(this).apply {
            text = "✨ إنشاء سيناريو هرمي جديد"
            textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 16)
        }

        val input = EditText(this).apply {
            setText("سيناريو #${visionEngine.getAllScenarios().size + 1}")
            setTextColor(Color.WHITE)
            setPadding(20, 16, 20, 16)
            background = GradientDrawable().apply { setColor(Color.parseColor("#1E293B")); cornerRadius = 18f }
        }

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(0, 20, 0, 0) }
        val btnCancel = createChip("إلغاء", "#1E293B", "#94A3B8") { removeModal() }
        val btnCreate = createChip("✔ إنشاء", "#00E676", "#041014") {
            val name = input.text.toString().trim().ifEmpty { "سيناريو جديد" }
            val created = visionEngine.createNewScenario(name)
            activeScenario = created
            scenarioChipRef?.text = getScenarioLabel()
            removeModal()
            if (openTreeAfter) showHierarchyTreeModal(created, overlayType)
        }

        row.addView(btnCancel); row.addView(btnCreate)
        card.addView(title); card.addView(input); card.addView(row)

        val params = WindowManager.LayoutParams(
            620, WindowManager.LayoutParams.WRAP_CONTENT, overlayType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }

        modalOverlay = card
        windowManager.addView(card, params)
    }

    private fun showScenariosManagerModal(overlayType: Int) {
        removeModal()
        val list = visionEngine.getAllScenarios()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(26, 22, 26, 22)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F70B1120"))
                cornerRadius = 30f
                setStroke(2, Color.parseColor("#00E5FF"))
            }
        }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply {
            text = "📂 السيناريوهات (${list.size})"
            textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnNew = createChip("+ جديد", "#00E5FF", "#041014") { showCreateScenarioModal(overlayType, openTreeAfter = true) }
        val btnX = createChip("✕", "#1E293B", "#94A3B8") { removeModal() }
        header.addView(title); header.addView(btnNew); header.addView(btnX)
        card.addView(header)

        val scroll = ScrollView(this).apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 460) }
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 16, 0, 0) }

        if (list.isEmpty()) {
            container.addView(TextView(this).apply {
                text = "لا توجد سيناريوهات.\nاضغط (+ جديد) لإنشاء أول سيناريو هرمي."
                setTextColor(Color.parseColor("#94A3B8")); gravity = Gravity.CENTER; setPadding(16, 36, 16, 36)
            })
        } else {
            for (scn in list) {
                val isSelected = scn.id == activeScenario?.id
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(16, 14, 16, 14)
                    background = GradientDrawable().apply {
                        setColor(if (isSelected) Color.parseColor("#132D46") else Color.parseColor("#182234"))
                        if (isSelected) setStroke(2, Color.parseColor("#00E676"))
                        cornerRadius = 18f
                    }
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 10 }
                }

                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        activeScenario = scn
                        scenarioChipRef?.text = getScenarioLabel()
                        showScenariosManagerModal(overlayType)
                    }
                }
                col.addView(TextView(this).apply {
                    text = (if (isSelected) "✔ " else "") + scn.name
                    textSize = 13.5f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
                })
                col.addView(TextView(this).apply {
                    text = "${scn.rootShots.size} لقطات أصلية"
                    textSize = 11f; setTextColor(Color.parseColor("#00E5FF"))
                })

                val btnTreeOpen = createChip("🌳", "#0B1120", "#00E5FF") {
                    activeScenario = scn
                    scenarioChipRef?.text = getScenarioLabel()
                    showHierarchyTreeModal(scn, overlayType)
                }

                val btnClone = createChip("📑", "#0B1120", "#FFAB00") {
                    val clonedRoots = scn.rootShots.map { visionEngine.deepCloneShot(it) }.toMutableList()
                    val clonedScn = VisionEngine.VisionScenario("scn_${System.currentTimeMillis()}", "${scn.name} (نسخة)", clonedRoots)
                    visionEngine.saveScenario(clonedScn)
                    activeScenario = clonedScn
                    scenarioChipRef?.text = getScenarioLabel()
                    showScenariosManagerModal(overlayType)
                }

                val btnDel = createChip("🗑", "#2A151D", "#FF5252") {
                    visionEngine.deleteScenario(scn.id)
                    activeScenario = visionEngine.getAllScenarios().firstOrNull()
                    scenarioChipRef?.text = getScenarioLabel()
                    showScenariosManagerModal(overlayType)
                }

                row.addView(col); row.addView(btnTreeOpen); row.addView(btnClone); row.addView(btnDel)
                container.addView(row)
            }
        }

        scroll.addView(container)
        card.addView(scroll)

        val params = WindowManager.LayoutParams(
            680, WindowManager.LayoutParams.WRAP_CONTENT, overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }

        modalOverlay = card
        windowManager.addView(card, params)
    }

    private fun showTargetCropper(overlayType: Int, hintText: String, onCaptured: (Bitmap) -> Unit) {
        removeCrop()
        var boxW = 130
        var boxH = 130

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val banner = TextView(this).apply {
            text = hintText
            textSize = 11.5f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE)
            setPadding(18, 8, 18, 8)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E60B1120"))
                setStroke(1, Color.parseColor("#00E5FF"))
                cornerRadius = 20f
            }
        }

        val frameBox = object : View(this) {
            private val paint = Paint().apply {
                color = Color.parseColor("#8800E676")
                strokeWidth = 2f
                style = Paint.Style.STROKE
            }
            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                val cx = width / 2f
                val cy = height / 2f
                canvas.drawLine(cx - 18f, cy, cx + 18f, cy, paint)
                canvas.drawLine(cx, cy - 18f, cx, cy + 18f, paint)
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(boxW, boxH).apply { topMargin = 8; bottomMargin = 8 }
            background = GradientDrawable().apply {
                setColor(Color.argb(24, 0, 229, 255))
                setStroke(4, Color.parseColor("#00E5FF"))
                cornerRadius = 16f
            }
        }

        val actionsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        val btnSize = createChip("⤢ حجم", "#1E293B", "#00E5FF") {
            boxW = if (boxW >= 220) 90 else boxW + 45
            boxH = boxW
            frameBox.layoutParams = LinearLayout.LayoutParams(boxW, boxH).apply { topMargin = 8; bottomMargin = 8 }
            frameBox.invalidate()
        }

        val btnOk = createChip("✔ التقط", "#00E676", "#041014") {
            val loc = IntArray(2)
            frameBox.getLocationOnScreen(loc)
            val cropX = loc[0]
            val cropY = loc[1]

            container.visibility = View.INVISIBLE
            handler.postDelayed({
                val full = screenGrabber.grabFrame()
                removeCrop()
                if (full != null) {
                    val safeX = cropX.coerceIn(0, (full.width - boxW).coerceAtLeast(0))
                    val safeY = cropY.coerceIn(0, (full.height - boxH).coerceAtLeast(0))
                    val w = boxW.coerceAtMost(full.width - safeX)
                    val h = boxH.coerceAtMost(full.height - safeY)
                    val cropped = Bitmap.createBitmap(full, safeX, safeY, w, h)
                    full.recycle()
                    onCaptured(cropped)
                }
            }, 60)
        }

        val btnCancel = createChip("✕", "#2A151D", "#FF5252") { removeCrop() }

        actionsRow.addView(btnSize); actionsRow.addView(btnOk); actionsRow.addView(btnCancel)
        container.addView(banner); container.addView(frameBox); container.addView(actionsRow)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 220; y = 420 }

        container.setOnTouchListener(object : View.OnTouchListener {
            var initX = 0; var initY = 0; var touchX = 0f; var touchY = 0f
            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> { initX = params.x; initY = params.y; touchX = event.rawX; touchY = event.rawY; return true }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = initX + (event.rawX - touchX).toInt()
                        params.y = initY + (event.rawY - touchY).toInt()
                        windowManager.updateViewLayout(container, params)
                        return true
                    }
                }
                return false
            }
        })

        cropOverlay = container
        windowManager.addView(container, params)
    }

    private fun showTapPulse(x: Float, y: Float, isPrimaryIf: Boolean, overlayType: Int) {
        handler.post {
            try {
                val dot = View(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(if (isPrimaryIf) Color.argb(150, 0, 230, 118) else Color.argb(150, 255, 171, 0))
                        setStroke(4, Color.WHITE)
                    }
                }
                val params = WindowManager.LayoutParams(
                    46, 46, overlayType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT
                ).apply { gravity = Gravity.TOP or Gravity.START; this.x = (x - 23).toInt(); this.y = (y - 23).toInt() }
                windowManager.addView(dot, params)
                handler.postDelayed({ try { windowManager.removeView(dot) } catch (_: Exception) {} }, 220)
            } catch (_: Exception) {}
        }
    }

    private fun createChip(label: String, bgHex: String, txtHex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            textSize = 11.5f; typeface = Typeface.DEFAULT_BOLD; setPadding(16, 10, 16, 10)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = 5 }
            styleChip(this, label, bgHex, txtHex)
            setOnClickListener { onClick() }
        }
    }

    private fun createMiniChip(label: String, bgHex: String, txtHex: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            textSize = 10f; typeface = Typeface.DEFAULT_BOLD; setPadding(10, 6, 10, 6)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = 4 }
            styleChip(this, label, bgHex, txtHex)
            setOnClickListener { onClick() }
        }
    }

    private fun styleChip(v: TextView, label: String, bgHex: String, txtHex: String) {
        v.text = label
        v.setTextColor(Color.parseColor(txtHex))
        v.background = GradientDrawable().apply { setColor(Color.parseColor(bgHex)); cornerRadius = 40f }
    }

    private fun removeCrop() { cropOverlay?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }; cropOverlay = null }
    private fun removeModal() { modalOverlay?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }; modalOverlay = null }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        removeCrop()
        removeModal()
        screenGrabber.stopProjection()
        if (::controlBar.isInitialized) windowManager.removeView(controlBar)
    }
}\n