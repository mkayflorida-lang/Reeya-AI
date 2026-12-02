package ai.reeya.companion

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Color

class MainActivity : Activity() {
    private lateinit var status: TextView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(9, 9, 20)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 42, 28, 28); setBackgroundColor(Color.rgb(9, 9, 20)) }
        root.addView(TextView(this).apply { text = "Reeya AI"; textSize = 30f; setTextColor(Color.WHITE) })
        root.addView(TextView(this).apply { text = "Your device. Your permissions. Your choice."; textSize = 14f; setTextColor(Color.LTGRAY); setPadding(0, 8, 0, 24) })
        status = TextView(this).apply { textSize = 14f; setTextColor(Color.WHITE); setPadding(0, 12, 0, 18) }; root.addView(status)
        action(root, "Allow camera when needed") { requestPermissions(arrayOf(Manifest.permission.CAMERA), 101) }
        action(root, "Allow microphone when needed") { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 102) }
        if (Build.VERSION.SDK_INT >= 33) action(root, "Allow notifications") { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 103) }
        action(root, "Review app permissions") { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        action(root, "Notification access settings") { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        root.addView(TextView(this).apply { text = "Special access is controlled by Android Settings. Reeya does not silently record, read notifications, or control other apps. Grant only the access you choose; revoke it at any time."; textSize = 13f; setTextColor(Color.LTGRAY); setPadding(0, 20, 0, 0) })
        setContentView(root); refreshStatus()
    }
    private fun action(root: LinearLayout, label: String, run: () -> Unit) { root.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { run() } }) }
    private fun refreshStatus() {
        val camera = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val notif = Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        status.text = "Permission status\nCamera: " + if (camera) "Allowed" else "Not allowed" + "\nMicrophone: " + if (mic) "Allowed" else "Not allowed" + "\nNotifications: " + if (notif) "Allowed" else "Not allowed"
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) { super.onRequestPermissionsResult(requestCode, permissions, grantResults); refreshStatus() }
}
