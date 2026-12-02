package ai.reeya.companion

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.StatFs
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import com.google.ai.edge.litertlm.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.UUID
import org.json.JSONObject

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("reeya_local", MODE_PRIVATE) }
    private val model by lazy { File(File(filesDir, "models"), "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm") }
    private val modelUrl = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm"
    private val serverBaseUrl = "https://reeya-ai.onrender.com"
    private val deviceId by lazy { prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("device_id", it).apply() } }
    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private lateinit var pageHost: FrameLayout
    private lateinit var pageTitle: TextView
    private lateinit var navButtons: List<TextView>
    private var currentPage = "Home"
    private var modelStatusView: TextView? = null
    private var modelButton: Button? = null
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
        root.addView(buildNavigation())
        setContentView(root)
        showPage("Home")
    }

    private fun buildHeader(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val mark = logoMark()
        row.addView(mark, LinearLayout.LayoutParams(dp(54), dp(54)))
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        brand.addView(label("REEYA AI", 17f, white, true))
        brand.addView(label("YOUR PERSONAL AI COMPANION", 9f, muted, false))
        row.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        val privacy = TextView(this).apply {
            text = "●  ON-DEVICE"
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

    private fun navLabel(name: String) = when (name) {
        "Chat" -> "◉\nChat"
        "Devices" -> "▦\nDevices"
        "Projects" -> "▣\nProjects"
        "Memory" -> "◇\nMemory"
        else -> "⚙\nSettings"
    }

    private fun showPage(name: String) {
        currentPage = name
        pageTitle.text = when(name) {
            "Home" -> "Reeya"\n            "Chat" -> "Conversation"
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
        modelStatusView = null
        modelButton = null
        chatView = null
        messageInput = null
        sendButton = null
        pageHost.removeAllViews()
        val page = when(name) {
            "Home" -> homePage()\n            "Chat" -> chatPage()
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
            paint.strokeWidth = dp(1.4).toFloat()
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
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(12)) }
        val welcome = card()
        welcome.addView(label("✦  HELLO, I'M REEYA", 16f, white, true))
        welcome.addView(label("Ask me anything, think through ideas or work on something together. Your AI model runs on this phone.", 13f, muted, false).apply { setPadding(0, dp(9), 0, 0) })
        body.addView(welcome)
        body.addView(section("YOUR LOCAL AI"))
        val modelCard = card()
        modelCard.addView(label("Qwen 3 · 0.6B", 16f, white, true))
        modelStatusView = label(modelStatus(), 12f, muted, false).apply { setPadding(0, dp(8), 0, dp(10)) }
        modelCard.addView(modelStatusView)
        modelButton = actionButton(if(model.exists()) "Load local AI" else "Download model · ~330 MB") {
            if(model.exists()) loadModel() else downloadModel()
        }
        modelCard.addView(modelButton)
        body.addView(modelCard)
        body.addView(section("CONVERSATION"))
        chatView = TextView(this).apply {
            text = "REEYA\nHi! I'm here. Download and load my local model once, then we can chat offline."
            textSize = 13f
            setTextColor(white)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = rounded(panel, 17, Color.argb(105, 174, 143, 255), 1)
        }
        body.addView(chatView)
        body.addView(label("DEVICE-LOCAL INFERENCE  ·  NO CLOUD CHAT API", 9f, muted, false).apply { setPadding(dp(2), dp(12), 0, dp(8)) })
        scroll.addView(body)
        outer.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val composer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        messageInput = EditText(this).apply {
            hint = "Message Reeya…"
            textSize = 13f
            setTextColor(white)
            setHintTextColor(Color.GRAY)
            maxLines = 3
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = rounded(panel, 16, Color.argb(105, 111, 201, 239), 1)
        }
        composer.addView(messageInput, LinearLayout.LayoutParams(0, -2, 1f))
        sendButton = Button(this).apply {
            text = "Send"
            isAllCaps = false
            isEnabled = conversation != null
            setOnClickListener { sendMessage() }
        }
        composer.addView(sendButton)
        outer.addView(composer)
        return outer
    }

    private fun devicesPage(): View {
        val body = pageScroll()
        body.addView(hero("ONE CONNECTED DEVICE", "This phone is Reeya's primary device. Other devices can join your workspace when pairing is implemented."))
        body.addView(section("THIS DEVICE"))
        val local = card()
        local.addView(label("●  This Android phone", 16f, white, true))
        local.addView(label("Primary device · Reeya app", 12f, muted, false).apply { setPadding(0, dp(6), 0, dp(12)) })
        val runtime = Runtime.getRuntime()
        val used = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
        val max = runtime.maxMemory() / (1024 * 1024)
        local.addView(metricLine("App memory in use", "$used MB"))
        local.addView(metricLine("App memory limit", "$max MB"))
        local.addView(metricLine("AI model", if(model.exists()) "Downloaded" else "Not installed"))
        body.addView(local)
        body.addView(section("MULTI-DEVICE WORKSPACE"))
        val coming = card()
        coming.addView(label("Reeya online coordination", 15f, white, true))
        coming.addView(label("Server: " + serverBaseUrl + "\nRegister this phone and check the live device pool. Local AI chat remains on this phone.", 12f, muted, false).apply { setPadding(0, dp(8), 0, dp(12)) })
        coming.addView(actionButton("Connect this device to Reeya server") { connectToReeyaServer() })
        coming.addView(actionButton("Refresh connected devices") { refreshReeyaPool() })
        body.addView(coming)
        return wrap(body)
    }

    private fun connectToReeyaServer() {
        Toast.makeText(this, "Connecting to Reeya server…", Toast.LENGTH_SHORT).show()
        worker.execute {
            try {
                val health = serverRequest("GET", "/health")
                val payload = JSONObject()
                    .put("device_id", deviceId)
                    .put("name", android.os.Build.MODEL.ifBlank { "Android device" })
                    .put("device_type", "android")
                    .put("capabilities", org.json.JSONArray(listOf("local-ai", "chat", "workspace")))
                    .put("display_mode", "workspace")
                    .put("cpu_cores", Runtime.getRuntime().availableProcessors().coerceAtLeast(1))
                    .put("max_concurrent_tasks", 1)
                    .put("allow_heavy_tasks", false)
                serverRequest("POST", "/workspace/register", payload)
                val pool = serverRequest("GET", "/workspace/pool")
                runOnUiThread { AlertDialog.Builder(this).setTitle("Reeya connected")
                    .setMessage("Server is healthy. Devices online: " + pool.optInt("online_devices", 0) + ". This phone is registered.")
                    .setPositiveButton("OK", null).show() }
            } catch (e: Exception) {
                runOnUiThread { AlertDialog.Builder(this).setTitle("Connection failed")
                    .setMessage(e.message ?: "Could not reach Reeya server. Try again shortly.")
                    .setPositiveButton("OK", null).show() }
            }
        }
    }

    private fun refreshReeyaPool() {
        worker.execute {
            try {
                val pool = serverRequest("GET", "/workspace/pool")
                val devices = pool.optJSONArray("devices") ?: org.json.JSONArray()
                val lines = (0 until devices.length()).map { i ->
                    val d = devices.getJSONObject(i)
                    d.optString("name", "Device") + " — " + if (d.optBoolean("online")) "online" else "offline"
                }
                runOnUiThread { AlertDialog.Builder(this).setTitle("Reeya device network")
                    .setMessage(if (lines.isEmpty()) "No devices registered yet." else lines.joinToString("\n"))
                    .setPositiveButton("OK", null).show() }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Server unavailable: " + e.message, Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun serverRequest(method: String, path: String, body: JSONObject? = null): JSONObject {
        val connection = (URL(serverBaseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method; connectTimeout = 15000; readTimeout = 20000
            setRequestProperty("Accept", "application/json")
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
        val body = pageScroll()
        body.addView(hero("YOUR WORK, IN ONE PLACE", "Create spaces for research, plans and conversations. Project names are saved locally on this phone."))
        body.addView(actionButton("+  New project") { createProject() })
        body.addView(section("SAVED PROJECTS"))
        val container = card()
        val projects = prefs.getStringSet("projects", emptySet())?.toList()?.sorted().orEmpty()
        if(projects.isEmpty()) {
            container.addView(label("No projects yet", 15f, white, true))
            container.addView(label("Create your first project to give your work a home.", 12f, muted, false).apply { setPadding(0, dp(6), 0, 0) })
        } else projects.forEach { project ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, dp(8)) }
            val text = label("▣   $project", 14f, white, true)
            row.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            val remove = TextView(this).apply {
                this.text = "Remove"
                textSize = 11f
                setTextColor(Color.rgb(210, 145, 165))
                setPadding(dp(8), dp(6), dp(8), dp(6))
                setOnClickListener { deleteProject(project) }
            }
            row.addView(remove)
            container.addView(row)
            container.addView(divider())
        }
        body.addView(container)
        return wrap(body)
    }

    private fun memoryPage(): View {
        val body = pageScroll()
        body.addView(hero("YOUR MEMORY, YOUR CONTROL", "Save useful notes for Reeya. These entries stay in this app's private storage on this phone."))
        body.addView(section("ADD A MEMORY"))
        val editor = EditText(this).apply {
            hint = "Something Reeya should remember…"
            textSize = 13f
            setTextColor(white)
            setHintTextColor(Color.GRAY)
            minLines = 2
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = rounded(panel, 15, Color.argb(100, 165, 132, 255), 1)
        }
        body.addView(editor)
        body.addView(actionButton("Save memory on this device") {
            val value = editor.text.toString().trim()
            if(value.isNotEmpty()) {
                val items = prefs.getStringSet("memories", emptySet())?.toMutableSet() ?: mutableSetOf()
                items.add(value)
                prefs.edit().putStringSet("memories", items).apply()
                showPage("Memory")
            }
        })
        body.addView(section("SAVED MEMORIES"))
        val saved = card()
        val memories = prefs.getStringSet("memories", emptySet())?.toList().orEmpty()
        if(memories.isEmpty()) saved.addView(label("Nothing saved yet. Add a note above when you want Reeya to keep it.", 12f, muted, false))
        memories.forEach { memory ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, dp(8)) }
            row.addView(label(memory, 13f, white, false))
            row.addView(TextView(this).apply {
                text = "Delete"
                textSize = 11f
                setTextColor(Color.rgb(220, 142, 165))
                setPadding(0, dp(8), 0, 0)
                setOnClickListener {
                    val updated = prefs.getStringSet("memories", emptySet())?.toMutableSet() ?: mutableSetOf()
                    updated.remove(memory)
                    prefs.edit().putStringSet("memories", updated).apply()
                    showPage("Memory")
                }
            })
            saved.addView(row)
            saved.addView(divider())
        }
        body.addView(saved)
        return wrap(body)
    }

    private fun settingsPage(): View {
        val body = pageScroll()
        body.addView(hero("MAKE REEYA YOURS", "Manage privacy, local AI and the app experience."))
        body.addView(section("AI & PRIVACY"))
        val ai = card()
        ai.addView(settingRow("Local AI model", if(model.exists()) "Downloaded on this phone" else "Not downloaded"))
        ai.addView(divider())
        ai.addView(settingRow("Cloud chat", "Off · conversations use the local model"))
        ai.addView(divider())
        ai.addView(settingRow("Memory storage", "Private app storage on this device"))
        body.addView(ai)
        body.addView(section("APP"))
        val app = card()
        app.addView(settingRow("App version", "0.3.0"))
        app.addView(divider())
        app.addView(settingRow("Appearance", "Dark · Electric violet"))
        app.addView(divider())
        app.addView(settingRow("Permissions", "Requested only when a feature needs them"))
        body.addView(app)
        body.addView(section("ABOUT REEYA"))
        val about = card()
        about.addView(label("Reeya AI is designed to keep local AI processing on your device. Device pairing, voice controls and advanced integrations will be added as real permission-based features—not simulated switches.", 12f, muted, false))
        return wrap(body.apply { addView(about) })
    }

    private fun createProject() {
        val field = EditText(this).apply { hint = "Project name"; setTextColor(white); setHintTextColor(Color.GRAY) }
        AlertDialog.Builder(this).setTitle("New project").setView(field)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create") { _, _ ->
                val name = field.text.toString().trim()
                if(name.isNotEmpty()) {
                    val items = prefs.getStringSet("projects", emptySet())?.toMutableSet() ?: mutableSetOf()
                    items.add(name)
                    prefs.edit().putStringSet("projects", items).apply()
                    showPage("Projects")
                }
            }.show()
    }

    private fun deleteProject(name: String) {
        val items = prefs.getStringSet("projects", emptySet())?.toMutableSet() ?: mutableSetOf()
        items.remove(name)
        prefs.edit().putStringSet("projects", items).apply()
        showPage("Projects")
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

    private fun modelStatus(): String = if(model.exists() && model.length() > 200_000_000L)
        "Model stored locally (${model.length()/1_000_000} MB). Tap Load to start."
    else "No model installed. Download once over Wi-Fi; chat inference stays on this phone."

    private fun updateModelStatus(message: String) {
        runOnUiThread { modelStatusView?.text = message }
    }

    private fun downloadModel() {
        if(StatFs(filesDir.absolutePath).availableBytes < 800_000_000L) {
            updateModelStatus("Free at least 800 MB of storage first.")
            return
        }
        runOnUiThread { modelButton?.isEnabled = false; updateModelStatus("Downloading model… Keep Reeya open.") }
        worker.execute {
            val temp = File(model.parentFile!!, model.name + ".part")
            try {
                temp.parentFile?.mkdirs()
                val c = (URL(modelUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000; readTimeout = 60000; instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "ReeyaAI")
                }
                c.connect()
                if(c.responseCode !in 200..299) error("Download HTTP ${c.responseCode}")
                val total = c.contentLengthLong
                c.inputStream.use { src -> temp.outputStream().use { dst ->
                    val buffer = ByteArray(1024 * 1024)
                    var countTotal = 0L
                    while(true) {
                        val count = src.read(buffer)
                        if(count < 0) break
                        dst.write(buffer, 0, count)
                        countTotal += count
                        if(total > 0 && countTotal % (8L * 1024 * 1024) < buffer.size) {
                            val percent = (countTotal * 100 / total).toInt()
                            updateModelStatus("Downloading local model… $percent%")
                        }
                    }
                } }
                c.disconnect()
                if(temp.length() < 200_000_000L) error("Incomplete model download")
                if(model.exists()) model.delete()
                if(!temp.renameTo(model)) error("Could not save model file")
                runOnUiThread {
                    modelStatusView?.text = "Model saved on this phone. Load it to begin."
                    modelButton?.text = "Load local AI model"
                    modelButton?.isEnabled = true
                }
            } catch(e: Exception) {
                temp.delete()
                runOnUiThread {
                    modelStatusView?.text = "Download failed: ${e.message}"
                    modelButton?.isEnabled = true
                }
            }
        }
    }

    private fun loadModel() {
        runOnUiThread {
            modelButton?.isEnabled = false
            sendButton?.isEnabled = false
            updateModelStatus("Loading model into phone memory…")
        }
        worker.execute {
            try {
                val e = Engine(EngineConfig(modelPath = model.absolutePath, backend = Backend.CPU(), cacheDir = cacheDir.absolutePath))
                e.initialize()
                val c = e.createConversation(ConversationConfig(systemInstruction = Contents.of(
                    "You are Reeya, a warm, intelligent, supportive personal AI assistant. Be honest, helpful and practical. You run locally on the user's device."
                )))
                engine = e
                conversation = c
                runOnUiThread {
                    modelStatusView?.text = "Reeya is ready — running locally on this phone. Chat works offline."
                    modelButton?.text = "AI model loaded"
                    modelButton?.isEnabled = true
                    sendButton?.isEnabled = true
                }
            } catch(e: Exception) {
                runOnUiThread {
                    modelStatusView?.text = "Could not load model: ${e.message}. The device may not have enough free RAM or compatible hardware."
                    modelButton?.isEnabled = true
                }
            }
        }
    }

    private fun sendMessage() {
        val prompt = messageInput?.text?.toString()?.trim().orEmpty()
        val activeConversation = conversation
        if(prompt.isEmpty()) return
        if(activeConversation == null) {
            modelStatusView?.text = "Download and load the local model first."
            return
        }
        messageInput?.setText("")
        chatView?.append("\n\nYou: $prompt\n\nReeya is thinking…")
        sendButton?.isEnabled = false
        worker.execute {
            try {
                val answer = activeConversation.sendMessage(prompt).toString()
                runOnUiThread {
                    chatView?.append("\n\nReeya: $answer")
                    sendButton?.isEnabled = true
                }
            } catch(e: Exception) {
                runOnUiThread {
                    chatView?.append("\n\nLocal AI error: ${e.message}")
                    sendButton?.isEnabled = true
                }
            }
        }
    }

    override fun onDestroy() {
        worker.execute {
            try { conversation?.close() } catch(_: Exception) {}
            try { engine?.close() } catch(_: Exception) {}
        }
        worker.shutdown()
        super.onDestroy()
    }
}
