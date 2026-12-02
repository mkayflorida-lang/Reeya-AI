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
        window.statusBarColor = Color.rgb(9,9,20)
        window.navigationBarColor = Color.rgb(9,9,20)
        val root = LinearLayout(this).apply { orientation = 1; setPadding(20,28,20,20); setBackgroundColor(Color.rgb(9,9,20)) }
        root.addView(TextView(this).apply { text="Reeya AI"; textSize=30f; setTextColor(Color.WHITE) })
        root.addView(TextView(this).apply { text="Private, on-device AI. No Reeya server. No Ollama. No cloud chat API."; textSize=14f; setTextColor(Color.LTGRAY) })
        status = TextView(this).apply { setTextColor(Color.rgb(220,210,255)); textSize=14f; setPadding(0,14,0,12) }
        root.addView(status)
        loadButton = Button(this).apply { isAllCaps=false; text=if(model.exists()) "Load local AI model" else "Download local AI model (~330 MB)"; setOnClickListener { if(model.exists()) loadModel() else downloadModel() } }
        root.addView(loadButton)
        chat = TextView(this).apply { text="Reeya: Hello! Download my local model once, then chat with me offline."; textSize=15f; setTextColor(Color.WHITE); setPadding(12,14,12,14); setBackgroundColor(Color.rgb(24,22,38)) }
        root.addView(chat, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 300).apply { topMargin=12; bottomMargin=10 })
        input = EditText(this).apply { hint="Message Reeya…"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); minLines=2; maxLines=4; setPadding(12,12,12,12) }
        root.addView(input)
        sendButton = Button(this).apply { text="Send"; isAllCaps=false; isEnabled=false; setOnClickListener { sendMessage() } }
        root.addView(sendButton)
        root.addView(TextView(this).apply {
            text="Runs on this device's CPU initially. The model is downloaded to private device storage; after download, chat works without internet. Other devices do not pool RAM automatically."
            textSize=12f; setTextColor(Color.LTGRAY); setPadding(0,18,0,8)
        })
        setContentView(ScrollView(this).apply { addView(root) })
        status.text = modelStatus()
        if(model.exists()) loadButton.text="Load local AI model"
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
