package ai.reeya.companion

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.os.StatFs
import android.view.ViewGroup
import android.widget.*
import com.google.ai.edge.litertlm.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val model by lazy { File(File(filesDir, "models"), "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm") }
    private val modelUrl = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm"
    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private lateinit var status: TextView
    private lateinit var chat: TextView
    private lateinit var input: EditText
    private lateinit var loadButton: Button
    private lateinit var sendButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(8, 9, 18)
        window.navigationBarColor = Color.rgb(8, 9, 18)

        val root = LinearLayout(this).apply {
            orientation = 1
            setPadding(20, 24, 20, 18)
            setBackgroundColor(Color.rgb(8, 9, 18))
        }
        val header = LinearLayout(this).apply { orientation = 0; gravity = android.view.Gravity.CENTER_VERTICAL }
        val logo = TextView(this).apply {
            text = "R"; textSize = 23f; gravity = android.view.Gravity.CENTER
            setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD)
            setBackgroundColor(Color.rgb(112, 82, 210))
        }
        header.addView(logo, LinearLayout.LayoutParams(50, 50))
        val brand = LinearLayout(this).apply { orientation = 1; setPadding(13, 0, 0, 0) }
        brand.addView(TextView(this).apply { text = "REEYA"; textSize = 21f; setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD) })
        brand.addView(TextView(this).apply { text = "PERSONAL AI COMPANION"; textSize = 9f; setTextColor(Color.rgb(165, 157, 194)) })
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(this).apply {
            text = "● PRIVATE"; textSize = 10f; setTextColor(Color.rgb(143, 230, 185))
            setPadding(11, 8, 11, 8); setBackgroundColor(Color.rgb(24, 52, 43))
        })
        root.addView(header)

        val page = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = 1; setPadding(0, 25, 0, 12) }
        content.addView(TextView(this).apply {
            text = "Your space. Your intelligence."
            textSize = 25f; setTextColor(Color.WHITE); setTypeface(null, android.graphics.Typeface.BOLD)
        })
        content.addView(TextView(this).apply {
            text = "A private assistant that runs on your device."
            textSize = 13f; setTextColor(Color.rgb(166, 168, 190)); setPadding(0, 7, 0, 19)
        })
        val welcome = LinearLayout(this).apply {
            orientation = 1; setPadding(18, 19, 18, 19)
            setBackgroundColor(Color.rgb(35, 29, 64))
        }
        welcome.addView(TextView(this).apply {
            text = "✦  HELLO, I'M REEYA"; textSize = 17f; setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        welcome.addView(TextView(this).apply {
            text = "Ask questions, explore ideas and plan your next move. Your conversations stay on this phone."
            textSize = 13f; setTextColor(Color.rgb(218, 212, 240)); setPadding(0, 11, 0, 0)
        })
        content.addView(welcome)
        content.addView(TextView(this).apply {
            text = "LOCAL AI ENGINE"; textSize = 10f; setTextColor(Color.rgb(174, 154, 230))
            setPadding(0, 23, 0, 9)
        })
        val modelCard = LinearLayout(this).apply {
            orientation = 1; setPadding(15, 15, 15, 15)
            setBackgroundColor(Color.rgb(20, 22, 38))
        }
        modelCard.addView(TextView(this).apply {
            text = "Qwen 3 · 0.6B"; textSize = 16f; setTextColor(Color.WHITE)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        status = TextView(this).apply {
            setTextColor(Color.rgb(169, 171, 193)); textSize = 12f; setPadding(0, 10, 0, 12)
        }
        modelCard.addView(status)
        loadButton = Button(this).apply {
            isAllCaps = false
            text = if (model.exists()) "Load local AI" else "Download model · ~330 MB"
            setOnClickListener { if (model.exists()) loadModel() else downloadModel() }
        }
        modelCard.addView(loadButton)
        content.addView(modelCard)
        content.addView(TextView(this).apply {
            text = "CONVERSATION"; textSize = 10f; setTextColor(Color.rgb(174, 154, 230))
            setPadding(0, 23, 0, 9)
        })
        chat = TextView(this).apply {
            text = "REEYA\nHi! I'm here. Download and load my local model once, then we can chat offline."
            textSize = 14f; setTextColor(Color.WHITE); setPadding(15, 15, 15, 15)
            setBackgroundColor(Color.rgb(20, 22, 38))
        }
        content.addView(chat, LinearLayout.LayoutParams(-1, 280))
        content.addView(TextView(this).apply {
            text = "DEVICE-LOCAL INFERENCE  ·  NO CLOUD CHAT API"
            textSize = 9f; setTextColor(Color.rgb(125, 128, 151)); setPadding(2, 13, 2, 8)
        })
        page.addView(content)
        root.addView(page, LinearLayout.LayoutParams(-1, 0, 1f))

        input = EditText(this).apply {
            hint = "Message Reeya…"; textSize = 14f; setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY); minLines = 1; maxLines = 4; setPadding(13, 10, 13, 10)
        }
        root.addView(input)
        sendButton = Button(this).apply {
            text = "Send"; isAllCaps = false; isEnabled = false
            setOnClickListener { sendMessage() }
        }
        root.addView(sendButton)
        setContentView(root)
        status.text = modelStatus()
        if (model.exists()) loadButton.text = "Load local AI"
    }

    private fun modelStatus(): String = if(model.exists() && model.length()>200_000_000L)
        "Model stored locally (${model.length()/1_000_000} MB). Tap Load to start."
    else "No model installed. Download once over Wi-Fi; chat inference stays on this phone."

    private fun downloadModel() {
        if(StatFs(filesDir.absolutePath).availableBytes < 800_000_000L) { status.text="Free at least 800 MB of storage first."; return }
        loadButton.isEnabled=false
        status.text="Downloading model… Keep Reeya open."
        worker.execute {
            val temp=File(model.parentFile!!, model.name+".part")
            try {
                temp.parentFile?.mkdirs()
                val c=(URL(modelUrl).openConnection() as HttpURLConnection).apply { connectTimeout=20000; readTimeout=60000; instanceFollowRedirects=true; setRequestProperty("User-Agent","ReeyaAI") }
                c.connect()
                if(c.responseCode !in 200..299) error("Download HTTP ${c.responseCode}")
                val total=c.contentLengthLong
                c.inputStream.use { src -> temp.outputStream().use { dst ->
                    val b=ByteArray(1024*1024); var n:Long=0
                    while(true) { val count=src.read(b); if(count<0) break; dst.write(b,0,count); n+=count
                        if(total>0 && n%(8L*1024*1024)<b.size) { val pct=(n*100/total).toInt(); runOnUiThread { status.text="Downloading local model… $pct%" } }
                    }
                } }
                c.disconnect()
                if(temp.length()<200_000_000L) error("Incomplete model download")
                if(model.exists()) model.delete()
                if(!temp.renameTo(model)) error("Could not save model file")
                runOnUiThread { status.text="Model saved on this phone. Load it to begin."; loadButton.text="Load local AI model"; loadButton.isEnabled=true }
            } catch(e:Exception) { temp.delete(); runOnUiThread { status.text="Download failed: ${e.message}"; loadButton.isEnabled=true } }
        }
    }

    private fun loadModel() {
        loadButton.isEnabled=false; sendButton.isEnabled=false
        status.text="Loading model into phone memory…"
        worker.execute {
            try {
                val e=Engine(EngineConfig(modelPath=model.absolutePath, backend=Backend.CPU(), cacheDir=cacheDir.absolutePath))
                e.initialize()
                val c=e.createConversation(ConversationConfig(systemInstruction=Contents.of("You are Reeya, a warm, intelligent, supportive personal AI assistant. Be honest, helpful and practical. You run locally on the user's device.")))
                engine=e; conversation=c
                runOnUiThread { status.text="Reeya is ready — running locally on this phone. Chat works offline."; loadButton.text="AI model loaded"; loadButton.isEnabled=true; sendButton.isEnabled=true }
            } catch(e:Exception) {
                runOnUiThread { status.text="Could not load model: ${e.message}. The device may not have enough free RAM or compatible hardware."; loadButton.isEnabled=true }
            }
        }
    }

    private fun sendMessage() {
        val prompt=input.text.toString().trim()
        val c=conversation
        if(prompt.isEmpty()) return
        if(c==null) { status.text="Download and load the local model first."; return }
        input.setText(""); chat.append("\n\nYou: $prompt\n\nReeya is thinking…")
        sendButton.isEnabled=false
        worker.execute {
            try {
                val answer=c.sendMessage(prompt).toString()
                runOnUiThread { chat.append("\n\nReeya: $answer"); sendButton.isEnabled=true }
            } catch(e:Exception) { runOnUiThread { chat.append("\n\nLocal AI error: ${e.message}"); sendButton.isEnabled=true } }
        }
    }

    override fun onDestroy() {
        worker.execute { try { conversation?.close() } catch(_:Exception){}; try { engine?.close() } catch(_:Exception){} }
        worker.shutdown()
        super.onDestroy()
    }
}
