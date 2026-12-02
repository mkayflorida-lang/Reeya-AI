package ai.reeya.companion

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
        setContentView(root)
        refreshStatus()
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
    }
}