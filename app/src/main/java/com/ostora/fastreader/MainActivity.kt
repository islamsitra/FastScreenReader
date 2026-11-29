package com.ostora.fastreader

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(50, 80, 50, 50)
        }

        val title = TextView(this).apply {
            text = "قارئ الشاشة الخفيف (الأيقونة العائمة)\n\nخطوات التشغيل:"
            textSize = 18f
            setPadding(0, 0, 0, 40)
        }

        val btnOverlay = Button(this).apply {
            text = "1. تفعيل الظهور فوق التطبيقات"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                } else {
                    Toast.makeText(this@MainActivity, "مفعّل بالفعل!", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val btnAccessibility = Button(this).apply {
            text = "2. تفعيل خدمة قراءة الشاشة"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val btnMic = Button(this).apply {
            text = "3. تفعيل إذن الميكروفون (للكتابة بالصوت)"
            setOnClickListener {
                androidx.core.app.ActivityCompat.requestPermissions(
                    this@MainActivity,
                    arrayOf(android.Manifest.permission.RECORD_AUDIO),
                    100
                )
            }
        }

        val guide = TextView(this).apply {
            text = "\nطريقة الاستخدام:\n- بعد التفعيل ستظهر أيقونتان عائمتان جنب بعض.\n- اسحبهما لأي مكان على الشاشة.\n- الأيقونة الزرقاء: اضغط عليها لتقرأ الشاشة أو أي نص تلمسه، واضغط مرة أخرى للإيقاف.\n- أيقونة الميكروفون: اضغط عليها واتكلم، وهيتكتب كلامك في خانة الكتابة المفتوحة من غير كيبورد."
            textSize = 14f
            setPadding(0, 40, 0, 0)
        }

        layout.addView(title)
        layout.addView(btnOverlay)
        layout.addView(btnAccessibility)
        layout.addView(btnMic)
        layout.addView(guide)
        setContentView(layout)

        // اطلب إذن الميكروفون تلقائياً أول تشغيل عشان الكتابة بالصوت تشتغل
        if (androidx.core.content.ContextCompat.checkSelfPermission(
                this, android.Manifest.permission.RECORD_AUDIO
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            androidx.core.app.ActivityCompat.requestPermissions(
                this,
                arrayOf(android.Manifest.permission.RECORD_AUDIO),
                100
            )
        }
    }
}
