package ai.reeya.companion

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.widget.EditText
import android.widget.ScrollView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.graphics.Color
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var status: TextView
    private val fileRequest = 201
    private val photoRequest = 202
    private lateinit var apiInput: EditText
    private val telemetryHandler = Handler(Looper.getMainLooper())
    private val telemetryLoop = object : Runnable { override fun run() { reportResources(); telemetryHandler.postDelayed(this, 10000) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(9, 9, 20)
        window.navigationBarColor = Color.rgb(9, 9, 20)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 34, 24, 24)
            setBackgroundColor(Color.rgb(9, 9, 20))
        }
        root.addView(TextView(this).apply {
            text = "Reeya AI"
            textSize = 30f
            setTextColor(Color.WHITE)
        })
        root.addView(TextView(this).apply {
            text = "Your personal assistant. You decide what Reeya can access."
            textSize = 14f
            setTextColor(Color.LTGRAY)
            setPadding(0, 8, 0, 22)
        })
        status = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(0, 8, 0, 16)
        }
        root.addView(status)

        section(root, "DEVICE & FILES")
        action(root, "Choose a file or document") { chooseFile() }
        action(root, "Choose photos or videos") { choosePhotos() }
        action(root, "Open an installed app") { showLaunchableApps() }
        action(root, "Open Android settings") { openSettings(Settings.ACTION_SETTINGS) }

        section(root, "DEVICE SETTINGS")
        action(root, "Wi-Fi settings") { openSettings(Settings.ACTION_WIFI_SETTINGS) }
        action(root, "Bluetooth settings") { openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) }
        action(root, "Display settings") { openSettings(Settings.ACTION_DISPLAY_SETTINGS) }
        action(root, "Sound settings") { openSettings(Settings.ACTION_SOUND_SETTINGS) }
        action(root, "Location settings") { openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS) }
        action(root, "Battery settings") { openSettings(Settings.ACTION_BATTERY_SAVER_SETTINGS) }
        action(root, "Accessibility settings") { openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        action(root, "Security settings") { openSettings(Settings.ACTION_SECURITY_SETTINGS) }
        action(root, "Power off / restart options") { showPowerOptions() }

        section(root, "PERMISSIONS")
        action(root, "Allow camera") { requestPermissions(arrayOf(Manifest.permission.CAMERA), 101) }
        action(root, "Allow microphone") { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 102) }
        if (Build.VERSION.SDK_INT >= 33) {
            action(root, "Allow notifications") { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 103) }
        }
        action(root, "Allow contacts access") { requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 104) }
        action(root, "Allow calendar access") {
            requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), 105)
        }
        action(root, "Notification access settings") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        action(root, "Review Reeya app permissions") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }

        root.addView(TextView(this).apply {
            text = "\nReeya only accesses files you select and permissions you grant. Notification access and accessibility are special Android settings. Android does not allow apps to freely read another app's private data. You can revoke permissions at any time."
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(0, 16, 0, 8)
        })
        section(root, "DISTRIBUTED DEVICE NETWORK")
        root.addView(TextView(this).apply {
            text = "Connect this phone, tablet, TV or TV box to your Reeya network. Each device joins separately and can contribute its own available processing capacity."
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(0, 4, 0, 10)
        })
        apiInput = EditText(this).apply {
            hint = "Reeya server URL, e.g. http://192.168.1.10:8000"
            setSingleLine(true)
            setText(getSharedPreferences("reeya", MODE_PRIVATE).getString("api", ""))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setPadding(14, 10, 14, 10)
            setBackgroundColor(Color.rgb(27, 25, 42))
        }
        root.addView(apiInput)
        action(root, "Connect this device to Reeya") { registerDevice() }
        action(root, "Refresh device resource report") { reportResources() }
        setContentView(ScrollView(this).apply { addView(root) })
        refreshStatus()
    }


    private fun deviceType(): String {
        return when {
            packageManager.hasSystemFeature("android.software.leanback") -> if (packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)) "android-tv-box" else "android-tv"
            resources.configuration.smallestScreenWidthDp >= 600 -> "android-tablet"
            else -> "android-phone"
        }
    }
    private fun deviceId(): String {
        val prefs = getSharedPreferences("reeya", MODE_PRIVATE)
        val existing = prefs.getString("device_id", null)
        if (existing != null) return existing
        val id = "android-" + java.util.UUID.randomUUID().toString()
        prefs.edit().putString("device_id", id).apply()
        return id
    }
    private fun resourceReport(): JSONObject {
        val manager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(memory)
        val battery = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val power = registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        val charging = power?.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1) in listOf(android.os.BatteryManager.BATTERY_STATUS_CHARGING, android.os.BatteryManager.BATTERY_STATUS_FULL)
        val thermal = if (Build.VERSION.SDK_INT >= 29) {
            when ((getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).currentThermalStatus) {
                0 -> "nominal"; 1 -> "fair"; 2 -> "serious"; 3, 4, 5, 6 -> "critical"; else -> "unknown"
            }
        } else "unknown"
        return JSONObject().apply {
            put("cpu_cores", Runtime.getRuntime().availableProcessors())
            put("memory_gb", (memory.totalMem.toDouble() / (1024.0 * 1024.0 * 1024.0) * 10).toInt() / 10.0)
            put("available_memory_gb", (memory.availMem.toDouble() / (1024.0 * 1024.0 * 1024.0) * 10).toInt() / 10.0)
            if (level in 0..100) put("battery_percent", level)
            put("charging", charging)
            put("max_concurrent_tasks", 1)
            put("allow_heavy_tasks", false)
            put("thermal_state", thermal)
        }
    }
    private fun registerDevice() {
        val base = apiInput.text.toString().trim().trimEnd('/')
        if (base.isBlank()) {
            Toast.makeText(this, "Enter the Reeya server URL first.", Toast.LENGTH_LONG).show()
            return
        }
        getSharedPreferences("reeya", MODE_PRIVATE).edit().putString("api", base).apply()
        val id = deviceId()
        val report = resourceReport()
        val body = JSONObject().apply {
            put("device_id", id)
            put("name", Build.MANUFACTURER + " " + Build.MODEL)
            put("device_type", deviceType())
            put("capabilities", org.json.JSONArray(listOf("android-native-worker", "resource-telemetry", "workspace-display")))
            put("display_mode", "workspace")
            put("cpu_cores", report.getInt("cpu_cores"))
            put("memory_gb", report.getDouble("memory_gb"))
            if (report.has("battery_percent")) put("battery_percent", report.getInt("battery_percent"))
            put("charging", report.getBoolean("charging"))
            put("max_concurrent_tasks", 1)
            put("allow_heavy_tasks", false)
            put("thermal_state", report.getString("thermal_state"))
        }
        Thread {
            try {
                val connection = (URL(base + "/workspace/register").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 8000; readTimeout = 8000
                    doOutput = true; setRequestProperty("Content-Type", "application/json")
                }
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                connection.disconnect()
                val message = if (code in 200..299) "This " + deviceType() + " is connected to your Reeya device network." else "Reeya server returned HTTP " + code + ". Check the server URL."
                runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); status.text = message }
                if (code in 200..299) reportResources()
            } catch (error: Exception) {
                runOnUiThread { Toast.makeText(this, "Could not connect: " + error.message, Toast.LENGTH_LONG).show() }
            }
        }.start()
    }
    private fun reportResources() {
        val base = getSharedPreferences("reeya", MODE_PRIVATE).getString("api", "") ?: ""
        if (base.isBlank()) return
        Thread {
            try {
                val id = java.net.URLEncoder.encode(deviceId(), "UTF-8")
                val connection = (URL(base.trimEnd('/') + "/workspace/telemetry/" + id).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 8000; readTimeout = 8000
                    doOutput = true; setRequestProperty("Content-Type", "application/json")
                }
                connection.outputStream.use { it.write(resourceReport().toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                connection.disconnect()
                runOnUiThread { if (code in 200..299) Toast.makeText(this, "Device resources reported to Reeya.", Toast.LENGTH_SHORT).show() }
            } catch (_: Exception) { }
        }.start()
    }

    private fun openSettings(action: String) {
        try {
            startActivity(Intent(action))
        } catch (_: Exception) {
            Toast.makeText(this, "This settings page is not available on this device.", Toast.LENGTH_LONG).show()
        }
    }

    private fun showPowerOptions() {
        AlertDialog.Builder(this)
            .setTitle("Phone power controls")
            .setMessage("Android does not let ordinary apps switch the phone fully off or power it back on. To turn off or restart, use your phone's physical power button or manufacturer-provided power menu. To turn it on again, press the physical power button. Reeya cannot bypass this system restriction.")
            .setPositiveButton("OK", null)
            .show()
    }

    private fun section(root: LinearLayout, label: String) {
        root.addView(TextView(this).apply {
            text = label
            textSize = 11f
            setTextColor(Color.rgb(177, 145, 255))
            setPadding(0, 18, 0, 8)
        })
    }

    private fun action(root: LinearLayout, label: String, run: () -> Unit) {
        root.addView(Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { run() }
        })
    }

    private fun chooseFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, fileRequest)
    }

    private fun choosePhotos() {
        val intent = if (Build.VERSION.SDK_INT >= 33) {
            Intent("android.provider.action.PICK_IMAGES").apply { type = "image/*" }
        } else {
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
        }
        startActivityForResult(intent, photoRequest)
    }

    @Suppress("DEPRECATION")
    private fun showLaunchableApps() {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(intent, 0)
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }
        if (apps.isEmpty()) {
            Toast.makeText(this, "No launchable apps were found.", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = apps.map { it.loadLabel(packageManager).toString() }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Open an app")
            .setItems(labels) { _, which ->
                val launch = packageManager.getLaunchIntentForPackage(apps[which].activityInfo.packageName)
                if (launch != null) startActivity(launch)
                else Toast.makeText(this, "Android could not open that app.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    @Deprecated("Activity result API retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK && data?.data != null) {
            val uri = data.data!!
            if (requestCode == fileRequest || requestCode == photoRequest) {
                try {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: SecurityException) { }
                Toast.makeText(this, "Selected item is ready for Reeya to use.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun refreshStatus() {
        fun allowed(permission: String) =
            checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        val camera = allowed(Manifest.permission.CAMERA)
        val mic = allowed(Manifest.permission.RECORD_AUDIO)
        val contacts = allowed(Manifest.permission.READ_CONTACTS)
        val calendar = allowed(Manifest.permission.READ_CALENDAR)
        val notifications = Build.VERSION.SDK_INT < 33 || allowed(Manifest.permission.POST_NOTIFICATIONS)
        status.text = "ACCESS STATUS\nCamera: ${if (camera) "Allowed" else "Off"}\nMicrophone: ${if (mic) "Allowed" else "Off"}\nNotifications: ${if (notifications) "Allowed" else "Off"}\nContacts: ${if (contacts) "Allowed" else "Off"}\nCalendar: ${if (calendar) "Allowed" else "Off"}"
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) refreshStatus()
        telemetryHandler.removeCallbacks(telemetryLoop)
        telemetryHandler.post(telemetryLoop)
    }

    override fun onPause() {
        telemetryHandler.removeCallbacks(telemetryLoop)
        super.onPause()
    }
}