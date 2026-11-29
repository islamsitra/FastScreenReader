package com.ostora.fastreader

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageButton
import android.widget.LinearLayout
import java.util.Locale
import kotlin.math.abs

class ReaderAccessibilityService : AccessibilityService(), TextToSpeech.OnInitListener {

    private lateinit var windowManager: WindowManager
    private lateinit var readerIcon: ImageButton
    private lateinit var micIcon: ImageButton
    private lateinit var containerLayout: LinearLayout
    
    private var tts: TextToSpeech? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var isReadingMode = false
    private var isListening = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        tts = TextToSpeech(this, this)
        setupFloatingIcons()
    }

    private fun createCircleDrawable(colorHex: String): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(colorHex))
            setStroke(3, Color.WHITE)
        }
    }

    private fun setupFloatingIcons() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        // حاوية تضم الأيقونتين مع بعض عشان يكونوا جنب بعض بشكل شيك وخفيف
        containerLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(5, 5, 5, 5)
        }

        // 1. أيقونة قارئ الشاشة
        readerIcon = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_btn_speak_now)
            background = createCircleDrawable("#DD1E88E5") // أزرق افتراضي
            setPadding(24, 24, 24, 24)
            elevation = 10f
        }

        // 2. أيقونة الميكروفون (الكتابة بالصوت بدون كيبورد)
        micIcon = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_menu_mic)
            background = createCircleDrawable("#DD607D8B") // رمادي هادئ
            setPadding(24, 24, 24, 24)
            elevation = 10f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = 15 }
        }

        containerLayout.addView(readerIcon)
        containerLayout.addView(micIcon)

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
            x = 40
            y = 350
        }

        // تحريك الحاوية كلها على الشاشة باللمس
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        containerLayout.setOnTouchListener { _, event ->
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
                        windowManager.updateViewLayout(containerLayout, params)
                    } catch (_: Exception) {}
                    true
                }
                else -> false
            }
        }

        // أحداث الضغط على أيقونة القراءة
        readerIcon.setOnClickListener {
            toggleReadingMode()
        }

        // أحداث الضغط على أيقونة الميكروفون
        micIcon.setOnClickListener {
            toggleSpeechToText()
        }

        try {
            windowManager.addView(containerLayout, params)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun toggleReadingMode() {
        isReadingMode = !isReadingMode
        if (isReadingMode) {
            readerIcon.background = createCircleDrawable("#DD43A047") // أخضر (شغال)
            readAllScreenText()
        } else {
            readerIcon.background = createCircleDrawable("#DD1E88E5") // أزرق (متوقف)
            tts?.stop()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!isReadingMode || event == null) return
        // قراءة فورية للنص عند لمس أو النقر على أي عنصر (مثل رسالة واتساب)
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            val source = event.source ?: return
            val textToRead = extractText(source)
            if (textToRead.isNotEmpty() && textToRead.length > 2) {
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
            speak("جاهز للقراءة، المس أي نص")
        }
    }

    private fun extractText(node: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        if (!node.text.isNullOrEmpty()) {
            sb.append(node.text).append(" ")
        } else if (!node.contentDescription.isNullOrEmpty()) {
            sb.append(node.contentDescription).append(" ")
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

    // نظام تحويل الصوت إلى كتابة بدون إظهار الكيبورد
    private fun toggleSpeechToText() {
        if (isListening) {
            speechRecognizer?.stopListening()
            micIcon.background = createCircleDrawable("#DD607D8B")
            isListening = false
            return
        }

        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListening = true
                    micIcon.background = createCircleDrawable("#DDE91E63") // بمبي / أحمر أثناء التسجيل
                    speak("تفضل، اسمعك...")
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    micIcon.background = createCircleDrawable("#DD607D8B")
                    isListening = false
                }
                override fun onError(error: Int) {
                    micIcon.background = createCircleDrawable("#DD607D8B")
                    isListening = false
                }
                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!matches.isNullOrEmpty()) {
                        val spokenText = matches[0]
                        injectTextIntoFocusedNode(spokenText)
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG") // باللهجة المصرية والعربية
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // إدخال النص المكتوب صوتياً في خانة الكتابة الحالية مباشرة بدون فتح الكيبورد
    private fun injectTextIntoFocusedNode(text: String) {
        val rootNode = rootInActiveWindow ?: return
        val node = findEditableNode(rootNode)
        if (node != null) {
            val arguments = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
            speak("تمت الكتابة")
        } else {
            speak("لم أجد خانة كتابة نشطة")
        }
    }

    private fun findEditableNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val editable = findEditableNode(child)
            if (editable != null) return editable
        }
        return null
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val res = tts?.setLanguage(Locale("ar"))
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.language = Locale.getDefault()
            }
            tts?.setSpeechRate(1.2f) // سرعة ممتازة وخفيفة
        }
    }

    override fun onInterrupt() {
        tts?.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::containerLayout.isInitialized) {
            try {
                windowManager.removeView(containerLayout)
            } catch (_: Exception) {}
        }
        speechRecognizer?.destroy()
        tts?.shutdown()
    }
}
