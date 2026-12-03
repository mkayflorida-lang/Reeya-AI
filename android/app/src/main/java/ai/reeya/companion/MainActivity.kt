package ai.reeya.companion

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.graphics.drawable.ColorDrawable
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.UUID
import android.speech.SpeechRecognizer
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.provider.MediaStore
import android.util.Base64
import java.util.Locale
import org.json.JSONObject

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val heartbeatHandler = Handler(Looper.getMainLooper())
    private val heartbeatRunnable = object : Runnable { override fun run() { worker.execute { try { serverRequest("POST", "/cloud/devices/heartbeat/" + deviceId) } catch (_: Exception) {} }; heartbeatHandler.postDelayed(this, 30000L) } }
    private val prefs by lazy { getSharedPreferences("reeya_local", MODE_PRIVATE) }
    private val serverBaseUrl = "https://reeya-ai-1.onrender.com"
    private val deviceId by lazy { prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("device_id", it).apply() } }
    private val profileKey by lazy { prefs.getString("cloud_profile_key", null) ?: (UUID.randomUUID().toString() + UUID.randomUUID().toString()).also { prefs.edit().putString("cloud_profile_key", it).apply() } }
    private val chatHistory = mutableListOf<JSONObject>()
    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var voiceReady = false
    private var pendingUploadProjectId: String? = null
    private var pendingImageDataUrl: String? = null
    private var selectedMode: String = "assistant"
    private lateinit var pageHost: FrameLayout
    private lateinit var pageTitle: TextView
    private lateinit var navButtons: List<TextView>
    private var currentPage = "Home"
    private var chatView: TextView? = null
    private var messageInput: EditText? = null
    private var sendButton: Button? = null

    private val bg = Color.rgb(5, 6, 15)
    // Translucent surfaces create the glass effect without making text unreadable.
    private val panel = Color.argb(148, 31, 28, 55)
    private val purple = Color.rgb(164, 116, 255)
    private val cyan = Color.rgb(65, 218, 245)
    private val muted = Color.rgb(164, 166, 190)
    private val white = Color.WHITE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.decorView.systemUiVisibility = 0
        tts = TextToSpeech(this) { status -> if(status == TextToSpeech.SUCCESS) configureFemaleVoice() }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(8, 7, 22), Color.rgb(13, 10, 30), Color.rgb(4, 10, 22))
            )
        }
        root.addView(buildHeader())
        pageTitle = label("AI Chat", 21f, white, true).apply {
            setPadding(0, dp(18), 0, dp(12))
        }
        pageTitle.visibility = View.GONE
        root.addView(pageTitle)
        pageHost = FrameLayout(this)
        root.addView(pageHost, LinearLayout.LayoutParams(-1, 0, 1f))
        buildNavigation() // Keep selection state for the drawer; navigation now lives in the side menu.
        setContentView(root)
        showPage("Home")
    }

    private fun buildHeader(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val menu = TextView(this).apply {
            text = "☰"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(white)
            background = rounded(Color.argb(130, 35, 31, 59), 14, Color.argb(150, 164, 116, 255), 1)
            setOnClickListener { openSideMenu() }
        }
        row.addView(menu, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(10) })
        val mark = logoMark()
        row.addView(mark, LinearLayout.LayoutParams(dp(48), dp(48)))
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        brand.addView(label("REEYA AI", 17f, white, true))
        brand.addView(label("YOUR PERSONAL AI COMPANION", 9f, muted, false))
        row.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        val privacy = TextView(this).apply {
            text = "●  CLOUD AI"
            textSize = 9f
            setTextColor(Color.rgb(135, 225, 177))
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = rounded(Color.argb(105, 35, 115, 93), 20, Color.argb(110, 105, 240, 190), 1)
        }
        row.addView(privacy)
        return row
    }

    private fun buildNavigation(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = rounded(Color.argb(150, 35, 32, 57), 24, Color.argb(105, 168, 137, 255), 1)
            setPadding(dp(4), dp(7), dp(4), dp(7))
        }
        val names = listOf("Home", "Devices", "Projects", "Memory", "Settings")
        navButtons = names.map { name ->
            TextView(this).apply {
                text = navLabel(name)
                gravity = Gravity.CENTER
                textSize = 9f
                setPadding(dp(2), dp(9), dp(2), dp(9))
                setOnClickListener { showPage(name) }
                bar.addView(this, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }
        return bar
    }


    private fun openSideMenu() {
        val dialog = Dialog(this)
        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(16), dp(18))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(17, 14, 35), Color.rgb(9, 12, 27))
            ).apply { cornerRadius = dp(22).toFloat(); setStroke(dp(1), Color.argb(150, 151, 112, 255)) }
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(logoMark(), LinearLayout.LayoutParams(dp(44), dp(44)))
        val name = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(11), 0, 0, 0) }
        name.addView(label("REEYA AI", 17f, white, true))
        name.addView(label("YOUR PERSONAL AI", 9f, muted, false))
        top.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(TextView(this).apply {
            text = "×"; textSize = 27f; gravity = Gravity.CENTER; setTextColor(muted)
            setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(dp(38), dp(44)))
        menu.addView(top)
        menu.addView(actionButton("＋   New chat") {
            chatHistory.clear()
            showPage("Chat")
            dialog.dismiss()
        }.apply { setPadding(dp(14), dp(13), dp(14), dp(13)) },
            LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(22); bottomMargin = dp(16) })
        menu.addView(section("YOUR WORKSPACE"))
        val scroller = ScrollView(this)
        val items = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun addItem(symbol: String, title: String, subtitle: String = "", action: () -> Unit) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(8), dp(12))
                background = if (currentPage == title) rounded(Color.argb(115, 100, 70, 157), 14, Color.argb(100, 174, 143, 255), 1) else rounded(Color.argb(45, 255, 255, 255), 14, Color.TRANSPARENT, 0)
                isClickable = true; isFocusable = true
                setOnClickListener { action(); dialog.dismiss() }
            }
            item.addView(label(symbol, 19f, cyan, true), LinearLayout.LayoutParams(dp(34), -2))
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(label(title, 14f, white, true))
            if (subtitle.isNotBlank()) texts.addView(label(subtitle, 10f, muted, false).apply { setPadding(0, dp(2), 0, 0) })
            item.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            items.addView(item, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        }
        addItem("✧", "AI Chat", "Talk with Reeya") { selectedMode = "assistant"; showPage("Chat") }
        addItem("▣", "Projects", "Your work and files") { showPage("Projects") }
        addItem("◇", "Memory", "What Reeya remembers") { showPage("Memory") }
        addItem("▦", "Device Hub", "Paired devices and controls") { showPage("Devices") }
        addItem("◎", "Research", "Explore and investigate") { selectedMode = "research"; showPage("Chat") }
        addItem("◈", "Vision", "Understand images") { selectedMode = "vision"; showPage("Chat") }
        addItem("⌘", "Coding", "Build and debug") { selectedMode = "coding"; showPage("Chat") }
        addItem("✦", "Creator Studio", "Create and develop ideas") { selectedMode = "creator"; showPage("Chat") }
        addItem("▤", "Multiscreen workspace", "Shared workspace view") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(serverBaseUrl + "/web/workspace.html")))
        }
        scroller.addView(items)
        menu.addView(scroller, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        menu.addView(View(this).apply { setBackgroundColor(Color.argb(70, 180, 160, 220)) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(10); bottomMargin = dp(12) })
        addItem("⚙", "Settings", "Profile and connection") { showPage("Settings") }
        menu.addView(label("CLOUD SERVER", 9f, muted, true).apply { setPadding(dp(4), dp(16), 0, dp(4)) })
        menu.addView(label("●  reeya-ai-1.onrender.com", 10f, Color.rgb(135, 225, 177), false).apply { setPadding(dp(4), dp(4), 0, 0) })
        dialog.setContentView(menu)
        dialog.setCancelable(true)
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(dp(310), -1)
            setGravity(Gravity.START)
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { dimAmount = 0.58f }
        }
    }

    private fun navLabel(name: String) = when (name) {
        "Home" -> "✧\nHome"
        "Devices" -> "▦\nDevices"
        "Projects" -> "▣\nProjects"
        "Memory" -> "◇\nMemory"
        else -> "⚙\nSettings"
    }

    private fun showPage(name: String) {
        currentPage = name
        pageTitle.text = when(name) {
            "Home" -> "Reeya"
            "Chat" -> "Conversation"
            "Devices" -> "Device Hub"
            "Projects" -> "Your Projects"
            "Memory" -> "Reeya Memory"
            else -> "Settings"
        }
        navButtons.forEachIndexed { i, button ->
            val selected = listOf("Home", "Devices", "Projects", "Memory", "Settings")[i] == name
            button.setTextColor(if(selected) Color.rgb(207, 185, 255) else muted)
            button.background = if(selected) rounded(Color.argb(190, 90, 57, 145), 15, Color.argb(145, 194, 162, 255), 1) else null
        }
        chatView = null
        messageInput = null
        sendButton = null
        pageHost.removeAllViews()
        val page = when(name) {
            "Home" -> homePage()
            "Chat" -> chatPage()
            "Devices" -> devicesPage()
            "Projects" -> projectsPage()
            "Memory" -> memoryPage()
            else -> settingsPage()
        }
        pageHost.addView(page, FrameLayout.LayoutParams(-1, -1))
    }

    private fun homePage(): View {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(8), dp(4), dp(18))
        }
        content.addView(label("YOUR AI. YOUR WORLD.", 10f, cyan, true).apply {
            letterSpacing = 0.18f
            gravity = Gravity.CENTER
        })
        content.addView(label("I'm Reeya.", 30f, white, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(3))
        })
        content.addView(label("I'm here. What shall we do today?", 13f, muted, false).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8))
        })
        val orb = ReeyaOrbView()
        content.addView(orb, LinearLayout.LayoutParams(dp(228), dp(228)).apply {
            gravity = Gravity.CENTER
            topMargin = dp(4)
            bottomMargin = dp(8)
        })
        content.addView(label("READY WHEN YOU ARE", 9f, Color.rgb(151, 213, 231), true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.2f
            setPadding(0, 0, 0, dp(16))
        })
        val talk = actionButton("✦   Talk to Reeya") { showPage("Chat") }
        content.addView(talk, LinearLayout.LayoutParams(-1, dp(54)).apply {
            leftMargin = dp(10); rightMargin = dp(10)
        })
        content.addView(label("I can help you think, create, research and take action.", 12f, muted, false).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
        })
        content.addView(section("WHAT WOULD YOU LIKE ME TO DO?"))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row1.addView(homeAction("⌘", "Connect devices", "Control your device network") { showPage("Devices") }, LinearLayout.LayoutParams(0, dp(112), 1f).apply { rightMargin = dp(5) })
        row1.addView(homeAction("◇", "Continue a project", "Pick up where you left off") { showPage("Projects") }, LinearLayout.LayoutParams(0, dp(112), 1f).apply { leftMargin = dp(5) })
        actions.addView(row1)
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row2.addView(homeAction("✧", "Remember this", "Manage Reeya's memory") { showPage("Memory") }, LinearLayout.LayoutParams(0, dp(112), 1f).apply { rightMargin = dp(5) })
        row2.addView(homeAction("⚙", "Personalise Reeya", "Privacy and preferences") { showPage("Settings") }, LinearLayout.LayoutParams(0, dp(112), 1f).apply { leftMargin = dp(5) })
        actions.addView(row2)
        content.addView(actions)
        scroll.addView(content)
        outer.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return outer
    }

    private fun homeAction(symbol: String, title: String, subtitle: String, action: () -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(10), dp(12))
            background = rounded(Color.argb(92, 29, 35, 61), 18, Color.argb(120, 80, 196, 229), 1)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
            addView(label(symbol, 20f, cyan, true))
            addView(label(title, 13f, white, true).apply { setPadding(0, dp(5), 0, dp(3)) })
            addView(label(subtitle, 10f, muted, false))
        }

    private inner class ReeyaOrbView : View(this@MainActivity) {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val bounds = android.graphics.RectF()
        private val animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 3600L
            repeatCount = android.animation.ValueAnimator.INFINITE
            addUpdateListener { invalidate() }
        }
        init { animator.start() }
        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val t = (animator.animatedValue as? Float) ?: 0f
            val pulse = 1f + 0.025f * kotlin.math.sin(t * Math.PI * 2).toFloat()
            val radius = width.coerceAtMost(height) * 0.34f * pulse
            paint.style = android.graphics.Paint.Style.FILL
            paint.shader = android.graphics.RadialGradient(cx, cy, radius * 1.55f,
                intArrayOf(Color.argb(70, 91, 69, 255), Color.argb(25, 44, 191, 238), Color.TRANSPARENT),
                null, android.graphics.Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, radius * 1.55f, paint)
            paint.shader = null
            paint.style = android.graphics.Paint.Style.STROKE
            paint.strokeWidth = dp(1).toFloat()
            paint.color = Color.argb(190, 102, 216, 248)
            canvas.save()
            canvas.rotate(t * 360f, cx, cy)
            bounds.set(cx - radius * 1.23f, cy - radius * 0.72f, cx + radius * 1.23f, cy + radius * 0.72f)
            canvas.drawOval(bounds, paint)
            paint.color = Color.argb(170, 177, 126, 255)
            bounds.set(cx - radius * 0.82f, cy - radius * 1.18f, cx + radius * 0.82f, cy + radius * 1.18f)
            canvas.drawOval(bounds, paint)
            canvas.restore()
            paint.style = android.graphics.Paint.Style.FILL
            paint.shader = android.graphics.RadialGradient(cx - radius * .25f, cy - radius * .3f, radius * 1.2f,
                intArrayOf(Color.rgb(166, 127, 255), Color.rgb(62, 108, 185), Color.rgb(8, 20, 42)),
                null, android.graphics.Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, radius, paint)
            paint.shader = null
            paint.style = android.graphics.Paint.Style.STROKE
            paint.strokeWidth = dp(1).toFloat()
            paint.color = Color.argb(210, 193, 169, 255)
            canvas.drawCircle(cx, cy, radius, paint)
            paint.style = android.graphics.Paint.Style.FILL
            paint.color = Color.WHITE
            paint.textAlign = android.graphics.Paint.Align.CENTER
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            paint.textSize = radius * .82f
            paint.setShadowLayer(dp(12).toFloat(), 0f, 0f, purple)
            canvas.drawText("R", cx, cy + radius * .29f, paint)
            paint.clearShadowLayer()
            paint.color = cyan
            canvas.drawCircle(cx + radius * .85f, cy - radius * .72f, dp(4).toFloat(), paint)
        }
        override fun onDetachedFromWindow() {
            animator.cancel()
            super.onDetachedFromWindow()
        }
    }

    private fun chatPage(): View {
        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this)
        chatView = TextView(this).apply {
            text = "REEYA\\nHello. I'm Reeya. Connect to my cloud brain and let's get started."
            textSize = 14f; setTextColor(white)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = rounded(panel, 17, Color.argb(105, 174, 143, 255), 1)
        }
        scroll.addView(chatView)
        outer.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        loadChatHistory()
        val composer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        messageInput = EditText(this).apply {
            hint = "Talk to Reeya…"; textSize = 13f; setTextColor(white); setHintTextColor(Color.GRAY)
            maxLines = 3; setPadding(dp(12), dp(9), dp(12), dp(9))
            background = rounded(panel, 16, Color.argb(105, 111, 201, 239), 1)
        }
        composer.addView(messageInput, LinearLayout.LayoutParams(0, -2, 1f))
        composer.addView(Button(this).apply { text = "＋"; isAllCaps = false; setOnClickListener { chooseFile(null) } })
        composer.addView(Button(this).apply { text = "🎙"; isAllCaps = false; setOnClickListener { startVoiceInput() } })
        sendButton = Button(this).apply { text = "Send"; isAllCaps = false; setOnClickListener { sendMessage() } }
        composer.addView(sendButton)
        outer.addView(composer)
        val modes = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf("Chat" to "assistant", "Research" to "research", "Code" to "coding", "Creator" to "creator", "Plan" to "planner", "Vision" to "vision").forEach { pair ->
            modes.addView(TextView(this).apply {
                text = pair.first; textSize = 10f
                setTextColor(if(selectedMode == pair.second) cyan else muted)
                setPadding(dp(6), dp(8), dp(6), dp(8))
                setOnClickListener { selectedMode = pair.second; showPage("Chat") }
            })
        }
        outer.addView(modes)
        outer.addView(label("SERVER-POWERED AI  ·  VOICE ENABLED", 9f, cyan, true))
        return outer
    }

    private fun devicesPage(): View {
        val body = pageScroll()
        body.addView(hero("REEYA DEVICE NETWORK", "Register this device and pair additional Reeya clients using your private profile key."))
        body.addView(section("THIS DEVICE"))
        val local = card()
        local.addView(label("●  This Android phone", 16f, white, true))
        local.addView(label("Primary device · Reeya app", 12f, muted, false).apply { setPadding(0, dp(6), 0, dp(12)) })
        val runtime = Runtime.getRuntime()
        val used = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
        val max = runtime.maxMemory() / (1024 * 1024)
        local.addView(metricLine("App memory in use", "$used MB"))
        local.addView(metricLine("App memory limit", "$max MB"))
        body.addView(local)
        body.addView(section("MULTI-DEVICE WORKSPACE"))
        val coming = card()
        coming.addView(label("Reeya online coordination", 15f, white, true))
        coming.addView(label("Server: " + serverBaseUrl + "\nReeya AI runs on the cloud server. This phone provides the holographic interface, voice and approved device controls.", 12f, muted, false).apply { setPadding(0, dp(8), 0, dp(12)) })
        coming.addView(actionButton("Connect this device to Reeya server") { connectToReeyaServer() })
        coming.addView(actionButton("Refresh connected devices") { refreshReeyaPool() })
        coming.addView(actionButton("Open multiscreen workspace") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(serverBaseUrl + "/web/workspace.html")))
        })
        body.addView(coming)
        body.addView(section("THIS PHONE · APPROVED CONTROLS"))
        val controls=card()
        controls.addView(actionButton("Open an installed app") { showInstalledApps() })
        controls.addView(actionButton("Open Android Settings") { startActivity(Intent(Settings.ACTION_SETTINGS)) })
        controls.addView(actionButton("Open this app's permission settings") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:"+packageName)))
        })
        controls.addView(actionButton("Notification access settings") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) })
        controls.addView(actionButton("Open camera") { startActivity(Intent(MediaStore.ACTION_IMAGE_CAPTURE)) })
        controls.addView(actionButton("View contacts (permission required)") { showContacts() })
        controls.addView(actionButton("View upcoming calendar (permission required)") { showCalendarEvents() })
        controls.addView(actionButton("Power and system-control limits") {
            AlertDialog.Builder(this).setTitle("Android system controls")
                .setMessage("Reeya can open supported settings and apps with your approval. Android does not let an ordinary app silently power off, restart, or turn on a fully powered-off phone.")
                .setPositiveButton("OK",null).show()
        })
        body.addView(controls)
        return wrap(body)
    }

    private fun showContacts() {
        if(checkSelfPermission(android.Manifest.permission.READ_CONTACTS)!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS),404); return
        }
        try {
            val rows=mutableListOf<String>()
            contentResolver.query(android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER),
                null,null,android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME+" ASC")?.use { cursor ->
                val nameCol=cursor.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberCol=cursor.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER)
                while(cursor.moveToNext() && rows.size<100) rows.add(cursor.getString(nameCol).orEmpty()+" · "+cursor.getString(numberCol).orEmpty())
            }
            AlertDialog.Builder(this).setTitle("Contacts")
                .setMessage(if(rows.isEmpty()) "No contacts found." else rows.joinToString("\\n"))
                .setPositiveButton("Close",null).show()
        } catch(e:Exception) { Toast.makeText(this,"Could not read contacts: ${e.message}",Toast.LENGTH_LONG).show() }
    }

    private fun showCalendarEvents() {
        if(checkSelfPermission(android.Manifest.permission.READ_CALENDAR)!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.READ_CALENDAR),405); return
        }
        try {
            val begin=System.currentTimeMillis()
            val finish=begin+7L*24*60*60*1000
            val uri=android.provider.CalendarContract.Instances.CONTENT_URI.buildUpon()
                .appendPath(begin.toString()).appendPath(finish.toString()).build()
            val rows=mutableListOf<String>()
            contentResolver.query(uri,arrayOf(android.provider.CalendarContract.Instances.TITLE,android.provider.CalendarContract.Instances.BEGIN),
                null,null,android.provider.CalendarContract.Instances.BEGIN+" ASC")?.use { cursor ->
                val titleCol=cursor.getColumnIndex(android.provider.CalendarContract.Instances.TITLE)
                val beginCol=cursor.getColumnIndex(android.provider.CalendarContract.Instances.BEGIN)
                while(cursor.moveToNext() && rows.size<50) {
                    val whenText=java.text.DateFormat.getDateTimeInstance().format(java.util.Date(cursor.getLong(beginCol)))
                    rows.add(whenText+" · "+cursor.getString(titleCol).orEmpty())
                }
            }
            AlertDialog.Builder(this).setTitle("Upcoming calendar events")
                .setMessage(if(rows.isEmpty()) "No events found in the next 7 days." else rows.joinToString("\\n"))
                .setPositiveButton("Close",null).show()
        } catch(e:Exception) { Toast.makeText(this,"Could not read calendar: ${e.message}",Toast.LENGTH_LONG).show() }
    }

    private fun showInstalledApps() {
        val intent=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps=packageManager.queryIntentActivities(intent,0).sortedBy { it.loadLabel(packageManager).toString().lowercase() }
        val labels=apps.map { it.loadLabel(packageManager).toString() }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Open an app").setItems(labels) { _,which ->
            val info=apps[which].activityInfo
            val launch=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(info.packageName,info.name)
            try { startActivity(launch) } catch(e:Exception) { Toast.makeText(this,"Could not open app: ${e.message}",Toast.LENGTH_LONG).show() }
        }.setNegativeButton("Cancel",null).show()
    }

    private fun connectToReeyaServer() {
        Toast.makeText(this, "Connecting this device to Reeya Cloud…", Toast.LENGTH_SHORT).show()
        worker.execute {
            try {
                serverRequest("GET", "/health")
                val payload = JSONObject()
                    .put("device_id", deviceId)
                    .put("name", android.os.Build.MODEL.ifBlank { "Android device" })
                    .put("device_type", "android")
                    .put("capabilities", org.json.JSONArray(listOf("chat", "voice", "files", "projects", "screen")))
                    .put("display_mode", "workspace")
                    .put("cpu_cores", Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
                serverRequest("POST", "/cloud/devices/register", payload)
                val list = serverRequest("GET", "/cloud/devices")
                runOnUiThread { AlertDialog.Builder(this).setTitle("Connected to Reeya Cloud")
                    .setMessage("This device is registered. Devices online: " + list.optInt("online_devices", 0) + ".")
                    .setPositiveButton("OK", null).show() }
            } catch (e: Exception) {
                runOnUiThread { AlertDialog.Builder(this).setTitle("Connection failed")
                    .setMessage(e.message ?: "Could not reach Reeya server.")
                    .setPositiveButton("OK", null).show() }
            }
        }
    }

    private fun refreshReeyaPool() {
        worker.execute {
            try {
                val response = serverRequest("GET", "/cloud/devices")
                val devices = response.optJSONArray("devices") ?: org.json.JSONArray()
                val lines = (0 until devices.length()).map { i ->
                    val d = devices.getJSONObject(i)
                    d.optString("name", "Device") + " — " + if (d.optBoolean("online")) "online" else "offline"
                }
                runOnUiThread { AlertDialog.Builder(this).setTitle("Reeya device network")
                    .setMessage(if (lines.isEmpty()) "No paired devices yet. Register this device and use your profile pairing key on other Reeya clients." else lines.joinToString("\n"))
                    .setPositiveButton("OK", null).show() }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Server unavailable: " + e.message, Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun serverRequest(method: String, path: String, body: JSONObject? = null, readTimeoutMs: Int = 30000): JSONObject {
        val connection = (URL(serverBaseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method; connectTimeout = 15000; readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
            setRequestProperty("X-Reeya-Profile", profileKey)
            if (body != null) { doOutput = true; setRequestProperty("Content-Type", "application/json; charset=utf-8") }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("HTTP " + code + ": " + response)
            return if (response.isBlank()) JSONObject() else JSONObject(response)
        } finally { connection.disconnect() }
    }
    private fun projectsPage(): View {
        val body=pageScroll()
        body.addView(hero("YOUR WORK, IN ONE PLACE","Projects live in Reeya Cloud and are available to your paired devices."))
        body.addView(actionButton("+ New cloud project") { createProject() })
        body.addView(actionButton("Refresh projects") { loadProjects() })
        body.addView(section("CLOUD PROJECTS"))
        body.addView(card().apply { addView(label("Loading projects…",13f,muted,false)) })
        loadProjects()
        return wrap(body)
    }

    private fun loadProjects() {
        worker.execute {
            try {
                val arr=serverRequest("GET","/cloud/projects").optJSONArray("projects") ?: org.json.JSONArray()
                runOnUiThread {
                    if(currentPage!="Projects") return@runOnUiThread
                    pageHost.removeAllViews()
                    val body=pageScroll()
                    body.addView(hero("YOUR CLOUD PROJECTS","Your work is stored in Reeya Cloud."))
                    body.addView(actionButton("+ New cloud project") { createProject() })
                    val list=card()
                    if(arr.length()==0) list.addView(label("No projects yet. Create your first project.",13f,muted,false))
                    for(i in 0 until arr.length()) {
                        val p=arr.getJSONObject(i); val id=p.optString("id"); val name=p.optString("name")
                        list.addView(label(name,15f,white,true))
                        list.addView(label(p.optString("description"),11f,muted,false))
                        list.addView(actionButton("Open and edit") { openProject(id,name,p.optString("content")) })
                        list.addView(divider())
                    }
                    body.addView(list); pageHost.addView(wrap(body))
                }
            } catch(e:Exception) { runOnUiThread { Toast.makeText(this,"Cloud projects: ${e.message}",Toast.LENGTH_LONG).show() } }
        }
    }

    private fun openProject(id:String,name:String,content:String) {
        val body=pageScroll(); body.addView(hero(name,"Project notes and working content"))
        val editor=EditText(this).apply { setText(content); minLines=8; setTextColor(white); setHintTextColor(Color.GRAY); hint="Add project notes…"; setPadding(dp(12),dp(12),dp(12),dp(12)); background=rounded(panel,15,Color.argb(100,165,132,255),1) }
        body.addView(editor)
        body.addView(actionButton("Attach file to this project") { chooseFile(id) })
        body.addView(actionButton("View project files") { showProjectFiles(id) })
        body.addView(actionButton("Save to cloud") {
            val payload=JSONObject().put("name",name).put("description","").put("content",editor.text.toString())
            worker.execute { try { serverRequest("PUT","/cloud/projects/$id",payload); runOnUiThread { Toast.makeText(this,"Project saved",Toast.LENGTH_SHORT).show() } } catch(e:Exception) { runOnUiThread { Toast.makeText(this,e.message,Toast.LENGTH_LONG).show() } } }
        })
        body.addView(actionButton("Back to projects") { showPage("Projects") })
        pageHost.removeAllViews(); pageHost.addView(wrap(body))
    }

    private fun memoryPage(): View {
        val body=pageScroll()
        body.addView(hero("YOUR MEMORY, YOUR CONTROL","Reeya uses these cloud memories as context when answering you."))
        val editor=EditText(this).apply { hint="Something Reeya should remember…"; minLines=2; setTextColor(white); setHintTextColor(Color.GRAY); setPadding(dp(12),dp(12),dp(12),dp(12)); background=rounded(panel,15,Color.argb(100,165,132,255),1) }
        body.addView(editor)
        body.addView(actionButton("Save memory to Reeya") {
            val value=editor.text.toString().trim()
            if(value.isNotEmpty()) worker.execute { try { serverRequest("POST","/cloud/memory",JSONObject().put("content",value).put("category","personal")); runOnUiThread { showPage("Memory") } } catch(e:Exception) { runOnUiThread { Toast.makeText(this,"Memory save failed: ${e.message}",Toast.LENGTH_LONG).show() } } }
        })
        body.addView(section("SAVED CLOUD MEMORIES"))
        body.addView(card().apply { addView(label("Loading…",13f,muted,false)) })
        loadMemories()
        return wrap(body)
    }

    private fun loadMemories() {
        worker.execute {
            try {
                val arr=serverRequest("GET","/cloud/memory").optJSONArray("memories") ?: org.json.JSONArray()
                runOnUiThread {
                    if(currentPage!="Memory") return@runOnUiThread
                    pageHost.removeAllViews(); val body=pageScroll()
                    body.addView(hero("YOUR MEMORY, YOUR CONTROL","Reeya reads these memories when relevant."))
                    val list=card()
                    if(arr.length()==0) list.addView(label("Nothing saved yet.",13f,muted,false))
                    for(i in 0 until arr.length()) {
                        val item=arr.getJSONObject(i); val id=item.optString("id")
                        list.addView(label(item.optString("content"),13f,white,false))
                        list.addView(actionButton("Delete memory") { worker.execute { try { serverRequest("DELETE","/cloud/memory/$id"); runOnUiThread { loadMemories() } } catch(e:Exception) { runOnUiThread { Toast.makeText(this,e.message,Toast.LENGTH_LONG).show() } } } })
                        list.addView(divider())
                    }
                    body.addView(list); pageHost.addView(wrap(body))
                }
            } catch(e:Exception) { runOnUiThread { Toast.makeText(this,"Cloud memory: ${e.message}",Toast.LENGTH_LONG).show() } }
        }
    }

    private fun settingsPage(): View {
        val body=pageScroll()
        body.addView(hero("MAKE REEYA YOURS","Cloud-powered AI. This phone is the interface and controller."))
        body.addView(section("SERVER"))
        val server=card()
        server.addView(settingRow("Reeya server",serverBaseUrl))
        server.addView(actionButton("Check AI and service status") {
            worker.execute { try {
                val status=serverRequest("GET","/cloud/status")
                runOnUiThread { AlertDialog.Builder(this).setTitle("Reeya Cloud")
                    .setMessage("Server: online\nAI configured: "+status.optBoolean("ai_configured")+"\nModel: "+status.optString("ai_model","Not configured")+"\nResearch configured: "+status.optBoolean("research_configured"))
                    .setPositiveButton("OK",null).show() }
            } catch(e:Exception) { runOnUiThread { Toast.makeText(this,"Server check failed: ${e.message}",Toast.LENGTH_LONG).show() } } }
        })
        body.addView(server)
        body.addView(section("VOICE"))
        body.addView(card().apply {
            addView(settingRow("Voice input","Speech recognition; microphone permission required"))
            addView(divider())
            addView(settingRow("Spoken replies","Selects a female-labelled English voice when available"))
        })
        body.addView(section("DEVICE PAIRING"))
        body.addView(card().apply {
            addView(label("Share this profile key with another Reeya client to join the same private workspace.",12f,muted,false))
            addView(actionButton("Show / copy pairing key") {
                val key=profileKey
                val clip=android.content.ClipData.newPlainText("Reeya pairing key",key)
                (this@MainActivity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(clip)
                AlertDialog.Builder(this@MainActivity).setTitle("Reeya pairing key")
                    .setMessage(key+"\n\nCopied to clipboard. Treat this key like a password.")
                    .setPositiveButton("OK",null).show()
            })
            addView(actionButton("Use an existing pairing key") {
                val input=EditText(this@MainActivity).apply { hint="Paste pairing key"; setTextColor(white); setHintTextColor(Color.GRAY) }
                AlertDialog.Builder(this@MainActivity).setTitle("Join an existing Reeya profile").setView(input)
                    .setNegativeButton("Cancel",null).setPositiveButton("Save") { _,_ ->
                        val value=input.text.toString().trim()
                        if(value.length>=32) {
                            prefs.edit().putString("cloud_profile_key",value).apply()
                            Toast.makeText(this@MainActivity,"Pairing key saved. Restart Reeya to apply it.",Toast.LENGTH_LONG).show()
                        } else Toast.makeText(this@MainActivity,"Pairing key must be at least 32 characters.",Toast.LENGTH_LONG).show()
                    }.show()
            })
        })
        body.addView(section("PRIVACY"))
        body.addView(card().apply {
            addView(settingRow("AI processing","Server-powered through your configured AI provider"))
            addView(divider())
            addView(settingRow("Memory and projects","Stored on Reeya server; persistent disk required"))
            addView(divider())
            addView(settingRow("Permissions","Requested when supported features need them"))
        })
        return wrap(body)
    }

    private fun createProject() {
        val field=EditText(this).apply { hint="Project name"; setTextColor(white); setHintTextColor(Color.GRAY) }
        AlertDialog.Builder(this).setTitle("New cloud project").setView(field)
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Create") { _,_ ->
                val name=field.text.toString().trim()
                if(name.isNotEmpty()) worker.execute { try {
                    serverRequest("POST","/cloud/projects",JSONObject().put("name",name).put("description","").put("content",""))
                    runOnUiThread { showPage("Projects") }
                } catch(e:Exception) { runOnUiThread { Toast.makeText(this,"Create failed: ${e.message}",Toast.LENGTH_LONG).show() } } }
            }.show()
    }

    private fun pageScroll(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, 0, 0, dp(14))
    }

    private fun wrap(body: View): View = ScrollView(this).apply { addView(body) }

    private fun hero(title: String, description: String): View = card().apply {
        addView(label(title, 15f, white, true))
        addView(label(description, 12f, muted, false).apply { setPadding(0, dp(8), 0, 0) })
    }

    private fun section(text: String): View = label(text, 10f, Color.rgb(177, 151, 244), true).apply {
        setPadding(dp(2), dp(18), 0, dp(8))
    }

    private fun metricLine(name: String, value: String): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(5), 0, dp(5)) }
        row.addView(label(name, 12f, muted, false), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(label(value, 12f, white, true))
        return row
    }

    private fun settingRow(title: String, value: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(9), 0, dp(9))
        addView(label(title, 14f, white, true))
        addView(label(value, 11f, muted, false).apply { setPadding(0, dp(4), 0, 0) })
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(15), dp(15), dp(15), dp(15))
        background = rounded(panel, 18, Color.argb(125, 166, 135, 255), 1)
    }

    private fun label(text: String, size: Float, color: Int, bold: Boolean): TextView = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if(bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun actionButton(text: String, action: () -> Unit): Button = Button(this).apply {
        this.text = text
        isAllCaps = false
        setTextColor(Color.WHITE)
        backgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(91, 61, 153))
        setOnClickListener { action() }
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(Color.rgb(43, 44, 62))
        layoutParams = LinearLayout.LayoutParams(-1, dp(1))
    }

    private fun rounded(color: Int, radius: Int, stroke: Int? = null, strokeWidth: Int = 1): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if(stroke != null) setStroke(dp(strokeWidth), stroke)
        }

    // Custom orbital monogram: layered rings, a luminous R and a cyan orbit point.
    private fun logoMark(): View {
        val frame = FrameLayout(this)
        val outer = View(this).apply {
            background = rounded(Color.argb(105, 72, 42, 130), 20, Color.argb(220, 164, 116, 255), 1)
        }
        frame.addView(outer, FrameLayout.LayoutParams(-1, -1))
        val ring = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(1), Color.argb(210, 74, 210, 244))
            }
            rotation = -28f
        }
        val ringParams = FrameLayout.LayoutParams(dp(39), dp(24), Gravity.CENTER)
        frame.addView(ring, ringParams)
        val letter = TextView(this).apply {
            text = "R"
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(239, 225, 255))
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(dp(8).toFloat(), 0f, 0f, Color.rgb(154, 105, 255))
        }
        frame.addView(letter, FrameLayout.LayoutParams(-1, -1))
        val star = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(cyan)
            }
            elevation = dp(5).toFloat()
        }
        val starParams = FrameLayout.LayoutParams(dp(7), dp(7), Gravity.TOP or Gravity.END)
        starParams.setMargins(0, dp(7), dp(7), 0)
        frame.addView(star, starParams)
        return frame
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun loadChatHistory() {
        worker.execute {
            try {
                val arr=serverRequest("GET","/cloud/chat/history").optJSONArray("messages") ?: org.json.JSONArray()
                val lines=StringBuilder("REEYA\\nYour conversation continues here.")
                chatHistory.clear()
                for(i in 0 until arr.length()) {
                    val item=arr.getJSONObject(i)
                    val role=item.optString("role")
                    val content=item.optString("content")
                    chatHistory.add(JSONObject().put("role",role).put("content",content))
                    lines.append("\\n\\n").append(if(role=="user") "YOU: " else "REEYA: ").append(content)
                }
                runOnUiThread { if(currentPage=="Chat") chatView?.text=lines.toString() }
            } catch(_:Exception) { }
        }
    }

    private fun showProjectFiles(projectId:String) {
        worker.execute {
            try {
                val arr=serverRequest("GET","/cloud/files?project_id=$projectId").optJSONArray("files") ?: org.json.JSONArray()
                runOnUiThread {
                    val list=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(18),dp(12),dp(18),dp(12)) }
                    list.addView(label("PROJECT FILES",12f,cyan,true))
                    if(arr.length()==0) list.addView(label("No files attached to this project yet.",13f,muted,false))
                    for(i in 0 until arr.length()) {
                        val file=arr.getJSONObject(i)
                        val id=file.optString("id"); val filename=file.optString("filename")
                        list.addView(label(filename,14f,white,true))
                        list.addView(label((file.optLong("size")/1024).toString()+" KB",10f,muted,false))
                        list.addView(actionButton("Download file") { downloadCloudFile(id,filename) })
                    }
                    AlertDialog.Builder(this).setTitle("Project files").setView(list)
                        .setPositiveButton("Close",null).show()
                }
            } catch(e:Exception) { runOnUiThread { Toast.makeText(this,"Files unavailable: ${e.message}",Toast.LENGTH_LONG).show() } }
        }
    }

    private fun downloadCloudFile(fileId:String,filename:String) {
        try {
            val request=android.app.DownloadManager.Request(Uri.parse(serverBaseUrl+"/cloud/files/"+fileId+"/download"))
                .setTitle(filename).setDescription("Downloading from Reeya Cloud")
                .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS,filename)
                .addRequestHeader("X-Reeya-Profile",profileKey)
            val manager=getSystemService(DOWNLOAD_SERVICE) as android.app.DownloadManager
            manager.enqueue(request)
            Toast.makeText(this,"Download started. Check Downloads.",Toast.LENGTH_LONG).show()
        } catch(e:Exception) { Toast.makeText(this,"Download failed: ${e.message}",Toast.LENGTH_LONG).show() }
    }

    private fun chooseFile(projectId: String?) {
        pendingUploadProjectId = projectId
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        startActivityForResult(intent, 402)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 402 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            worker.execute { uploadSelectedFile(uri) }
        }
    }

    private fun uploadSelectedFile(uri: Uri) {
        try {
            val mime = contentResolver.getType(uri) ?: "application/octet-stream"
            val name = contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            } ?: "upload.bin"
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Could not read file")
            if (bytes.size > 25 * 1024 * 1024) error("Files are limited to 25 MB")
            if (mime.startsWith("image/")) pendingImageDataUrl = "data:$mime;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
            val boundary = "ReeyaBoundary" + UUID.randomUUID().toString().replace("-", "")
            val suffix = pendingUploadProjectId?.let { "?project_id=$it" } ?: ""
            val connection = (URL(serverBaseUrl + "/cloud/files" + suffix).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 20000
                readTimeout = 60000
                setRequestProperty("X-Reeya-Profile", profileKey)
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }
            connection.outputStream.use { output ->
                output.write("--$boundary\r\n".toByteArray())
                output.write("Content-Disposition: form-data; name=\"file\"; filename=\"$name\"\r\n".toByteArray())
                output.write("Content-Type: $mime\r\n\r\n".toByteArray())
                output.write(bytes)
                output.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            connection.disconnect()
            if (code !in 200..299) error("Upload HTTP $code: $response")
            pendingUploadProjectId = null
            runOnUiThread {
                Toast.makeText(this, "Uploaded $name to Reeya Cloud", Toast.LENGTH_LONG).show()
                if (mime.startsWith("image/")) messageInput?.setText("Please analyse the image I just attached.")
            }
        } catch (e: Exception) {
            runOnUiThread { Toast.makeText(this, "File upload failed: \${e.message}", Toast.LENGTH_LONG).show() }
        }
    }

    private fun sendMessage() {
        val prompt = messageInput?.text?.toString()?.trim().orEmpty()
        if(prompt.isEmpty()) return
        messageInput?.setText("")
        chatView?.append("\\n\\nYOU: $prompt\\n\\nREEYA: Thinking…")
        sendButton?.isEnabled = false
        worker.execute {
            try {
                val history = org.json.JSONArray()
                chatHistory.takeLast(24).forEach { history.put(it) }
                val payload = JSONObject().put("message", prompt).put("conversation", history).put("mode", selectedMode)
                pendingImageDataUrl?.let { payload.put("image_data_url", it) }
                pendingImageDataUrl = null
                val response = serverRequest("POST", "/cloud/chat", payload, 180000)
                val answer = response.optString("reply", "I couldn't create a response.")
                chatHistory.add(JSONObject().put("role","user").put("content",prompt))
                chatHistory.add(JSONObject().put("role","assistant").put("content",answer))
                runOnUiThread {
                    chatView?.append("\\n\\nREEYA: $answer")
                    sendButton?.isEnabled = true
                    if(voiceReady) tts?.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "reeya_reply")
                }
            } catch(e: Exception) {
                runOnUiThread {
                    chatView?.append("\\n\\nSERVER ERROR: ${e.message}")
                    sendButton?.isEnabled = true
                }
            }
        }
    }

    private fun configureFemaleVoice() {
        val engine = tts ?: return
        val voices = engine.voices ?: emptySet<Voice>()
        val preferred = voices.firstOrNull { it.locale.language == "en" && it.name.contains("female", true) }
            ?: voices.firstOrNull { it.locale.language == "en" && (it.name.contains("samantha", true) || it.name.contains("woman", true)) }
            ?: voices.firstOrNull { it.locale.language == "en" }
        if(preferred != null) engine.voice = preferred
        engine.setPitch(1.08f); engine.setSpeechRate(0.96f); voiceReady = true
    }

    private fun startVoiceInput() {
        if(!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Speech recognition is not available on this device.", Toast.LENGTH_LONG).show(); return
        }
        if(checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 401); return
        }
        try {
            if(speechRecognizer == null) speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer?.setRecognitionListener(object : android.speech.RecognitionListener {
                override fun onReadyForSpeech(params: android.os.Bundle?) { runOnUiThread { Toast.makeText(this@MainActivity,"Listening…",Toast.LENGTH_SHORT).show() } }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) { runOnUiThread { Toast.makeText(this@MainActivity,"Voice input ended. Try again.",Toast.LENGTH_SHORT).show() } }
                override fun onResults(results: android.os.Bundle?) {
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    runOnUiThread { messageInput?.setText(spoken.orEmpty()); if(!spoken.isNullOrBlank()) sendMessage() }
                }
                override fun onPartialResults(partialResults: android.os.Bundle?) {}
                override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            }
            speechRecognizer?.startListening(intent)
        } catch(e: Exception) {
            Toast.makeText(this, "Could not start voice input: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        heartbeatHandler.removeCallbacks(heartbeatRunnable)
        heartbeatHandler.post(heartbeatRunnable)
    }

    override fun onPause() {
        heartbeatHandler.removeCallbacks(heartbeatRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        heartbeatHandler.removeCallbacks(heartbeatRunnable)
        try { speechRecognizer?.destroy() } catch(_: Exception) {}
        try { tts?.stop(); tts?.shutdown() } catch(_: Exception) {}
        worker.shutdown()
        super.onDestroy()
    }
}
