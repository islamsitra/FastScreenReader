package com.ostora.fastreader

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageButton
import java.util.Locale
import kotlin.math.abs

class ReaderAccessibilityService : AccessibilityService(), TextToSpeech.OnInitListener {

    private lateinit var windowManager: WindowManager
    private lateinit var floatingIcon: ImageButton
    private var tts: TextToSpeech? = null
    private var isReadingMode = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        tts = TextToSpeech(this, this)
        setupFloatingIcon()
    }

    private fun createCircleDrawable(colorHex: String): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(colorHex))
            setStroke(4, Color.WHITE)
        }
    }

    private fun setupFloatingIcon() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        floatingIcon = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_btn_speak_now)
            background = createCircleDrawable("#DD1E88E5")
            setPadding(30, 30, 30, 30)
            elevation = 20f
        }

        // استخدام نوع نافذة متوافق تماماً مع خدمات الوصول لضمان الظهور الفوري
        val WINDOW_TYPE = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WINDOW_TYPE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 50
            y = 400
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        floatingIcon.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).toInt()
                    params.y = initialY + (event.rawY - initialTouchY).toInt()
                    try {
                        windowManager.updateViewLayout(floatingIcon, params)
                    } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val diffX = abs(event.rawX - initialTouchX)
                    val diffY = abs(event.rawY - initialTouchY)
                    if (diffX < 12 && diffY < 12) {
                        toggleReadingMode()
                    }
                    true
                }
                else -> false
            }
        }

        try {
            windowManager.addView(floatingIcon, params)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun toggleReadingMode() {
        isReadingMode = !isReadingMode
        if (isReadingMode) {
            floatingIcon.background = createCircleDrawable("#DD43A047")
            readAllScreenText()
        } else {
            floatingIcon.background = createCircleDrawable("#DD1E88E5")
            tts?.stop()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!isReadingMode || event == null) return
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val source = event.source ?: return
            val textToRead = extractText(source)
            if (textToRead.isNotEmpty()) {
                speak(textToRead)
            }
        }
    }

    private fun readAllScreenText() {
        val rootNode = rootInActiveWindow ?: return
        val fullText = extractText(rootNode)
        if (fullText.isNotEmpty()) {
            speak(fullText)
        } else {
            speak("لا يوجد نص مقروء في هذه الشاشة")
        }
    }

    private fun extractText(node: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        if (!node.text.isNullOrEmpty()) {
            sb.append(node.text).append(". ")
        } else if (!node.contentDescription.isNullOrEmpty()) {
            sb.append(node.contentDescription).append(". ")
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i)
            if (child != null) {
                sb.append(extractText(child))
            }
        }
        return sb.toString().trim()
    }

    private fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val res = tts?.setLanguage(Locale("ar"))
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.language = Locale.getDefault()
            }
            tts?.setSpeechRate(1.15f)
        }
    }

    override fun onInterrupt() {
        tts?.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::floatingIcon.isInitialized) {
            try {
                windowManager.removeView(floatingIcon)
            } catch (_: Exception) {}
        }
        tts?.shutdown()
    }
}
