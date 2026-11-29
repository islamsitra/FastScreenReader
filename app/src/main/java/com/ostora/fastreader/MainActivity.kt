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

        val guide = TextView(this).apply {
            text = "\nطريقة الاستخدام:\n- بعد التفعيل ستظهر أيقونة زرقاء عائمة.\n- اسحبها لأي مكان على الشاشة.\n- اضغط عليها ضغطة واحدة لتتحول للأخضر وتقرأ الشاشة أو أي نص تلمسه.\n- اضغط مرة أخرى لإيقاف القراءة."
            textSize = 14f
            setPadding(0, 40, 0, 0)
        }

        layout.addView(title)
        layout.addView(btnOverlay)
        layout.addView(btnAccessibility)
        layout.addView(guide)
        setContentView(layout)
    }
}
