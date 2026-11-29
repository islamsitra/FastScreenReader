package com.ostora.fastreader

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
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
    private var isFullReading = false
    private var highlightView: View? = null
    private var interceptorView: View? = null
    private var selectedRect: Rect? = null
    private var pendingActivate = false
    private var downX = 0f
    private var downY = 0f
    private var lastExploreX = 0f
    private var lastExploreY = 0f
    private var lastExploreTime = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        tts = TextToSpeech(this, this)
        // لما القراءة الكاملة تخلص (حتى لو المستخدم خرج من التطبيق) نصفر العلامة
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                if (utteranceId == "read") isFullReading = false
            }
            @Deprecated("deprecated")
            override fun onError(utteranceId: String?) {
                if (utteranceId == "read") isFullReading = false
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId == "read") isFullReading = false
            }
        })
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

        containerLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(8, 8, 8, 8)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 50f
                setColor(Color.parseColor("#33000000")) // خلفية شفافة خفيفة تجمع الأيقونتين
            }
        }

        // أزرق: قارئ الشاشة الفوري
        readerIcon = ImageButton(this).apply {
            setImageResource(android.R.drawable.ic_btn_speak_now)
            background = createCircleDrawable("#DD1E88E5")
            setPadding(24, 24, 24, 24)
            elevation = 12f
        }

        // رمادي هادئ: زر الكتابة الصوتية السريعة بدون كيبورد
        micIcon = ImageButton(this).apply {
            setImageResource(R.drawable.ic_mic)
            background = createCircleDrawable("#DD607D8B")
            setPadding(24, 24, 24, 24)
            elevation = 12f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = 12 }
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
            x = 30
            y = 300
        }

        // تحريك الشريط المزدوج في أي مكان على الشاشة بكل سلاسة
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

        readerIcon.setOnClickListener { toggleReadingMode() }
        micIcon.setOnClickListener { toggleSpeechToText() }

        try {
            windowManager.addView(containerLayout, params)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun overlayWindowType(): Int {
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    // طبقة شفافة تغطي الشاشة في وضع القراءة: لمسة = تحديد أحمر + قراءة، لمسة تانية على نفس العنصر = تفعيل
    private fun addTouchInterceptor() {
        if (interceptorView != null) return
        val v = View(this)
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        v.setOnTouchListener { _, event ->
            handleInterceptorTouch(event)
            true
        }
        try {
            windowManager.addView(v, p)
            interceptorView = v
            // خلي شريط الأيقونات فوق الطبقة الشفافة عشان يفضل شغال
            if (::containerLayout.isInitialized) {
                try {
                    windowManager.removeView(containerLayout)
                } catch (_: Exception) {}
                try {
                    windowManager.addView(containerLayout, containerLayout.layoutParams)
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
    }

    private fun removeTouchInterceptor() {
        interceptorView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {}
        }
        interceptorView = null
    }

    private fun handleInterceptorTouch(event: MotionEvent) {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                lastExploreX = event.rawX
                lastExploreY = event.rawY
                lastExploreTime = event.eventTime
                val sel = selectedRect
                pendingActivate = sel != null && sel.contains(event.rawX.toInt(), event.rawY.toInt())
                if (!pendingActivate) {
                    // أول لمسة على عنصر جديد: تحديد أحمر وقراءة فوراً من غير تفعيل
                    selectAndReadAt(event.rawX.toInt(), event.rawY.toInt())
                }
            }
            MotionEvent.ACTION_MOVE -> {
                // استكشاف بالسحب: اقرأ اللي تحت الإصبع أول بأول
                val dx = abs(event.rawX - lastExploreX)
                val dy = abs(event.rawY - lastExploreY)
                if ((dx > 60 || dy > 60) && event.eventTime - lastExploreTime > 250) {
                    lastExploreX = event.rawX
                    lastExploreY = event.rawY
                    lastExploreTime = event.eventTime
                    pendingActivate = false
                    selectAndReadAt(event.rawX.toInt(), event.rawY.toInt())
                }
            }
            MotionEvent.ACTION_UP -> {
                val moved = abs(event.rawX - downX) + abs(event.rawY - downY)
                if (pendingActivate && moved < 40) {
                    // لمسة تانية على نفس العنصر المحدد: فعّله فعلاً
                    pendingActivate = false
                    selectedRect = null
                    isFullReading = false
                    tts?.stop()
                    removeHighlight()
                    activateNodeAt(event.rawX.toInt(), event.rawY.toInt())
                }
                pendingActivate = false
            }
        }
    }

    private fun selectAndReadAt(x: Int, y: Int) {
        val node = bestNodeAtAcrossWindows(x, y) ?: return
        val text = textOf(node)
        if (text.isEmpty() || text.length <= 1) {
            // عنصر مرسوم من غير أي نص (لعبة مثلا): بلاغ قصير بدل الصمت
            speak("مفيش نص هنا")
            return
        }
        val r = Rect()
        try {
            node.getBoundsInScreen(r)
        } catch (_: Exception) { return }
        selectedRect = r
        showHighlight(node)
        speakFullScreen(text) // يقفل أي قراءة شغالة ويبدأ الجديد
    }

    // دور في كل النوافذ (مش بس النشطة) من الأعلى طبقة للأقل — مهم لتطبيقات زي يوتيوب
    private fun bestNodeAtAcrossWindows(x: Int, y: Int): AccessibilityNodeInfo? {
        val wins = try { windows } catch (_: Exception) { null }
        if (wins != null && wins.isNotEmpty()) {
            val sorted = wins
                .filter { it.type != AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY }
                .sortedByDescending { it.layer }
            // أولاً: أعمق عنصر فيه نص أو وصف في أعلى نافذة تحتوي النقطة
            for (w in sorted) {
                val root = try { w.root } catch (_: Exception) { null } ?: continue
                if (root.packageName == packageName) continue // نتجاهل نوافذ تطبيقنا نفسه
                val hit = bestNodeAt(root, x, y)
                if (hit != null && hasAnyText(hit)) return hit
            }
            // ثانياً: أي عنصر في النقطة (هنلمّ نص الشجرة تحته في textOf)
            for (w in sorted) {
                val root = try { w.root } catch (_: Exception) { null } ?: continue
                if (root.packageName == packageName) continue
                val hit = bestNodeAt(root, x, y)
                if (hit != null) return hit
            }
            return null
        }
        val root = rootInActiveWindow ?: return null
        return bestNodeAt(root, x, y)
    }

    private fun hasAnyText(n: AccessibilityNodeInfo): Boolean {
        if (!n.text.isNullOrEmpty()) return true
        if (!n.contentDescription.isNullOrEmpty()) return true
        if (android.os.Build.VERSION.SDK_INT >= 26 && !n.hintText.isNullOrEmpty()) return true
        if (android.os.Build.VERSION.SDK_INT >= 28 && !n.tooltipText.isNullOrEmpty()) return true
        return false
    }

    // أعمق عنصر في النقطة دي، ولو مفيهوش نص يطلع لأقرب أب فيه نص
    private fun bestNodeAt(root: AccessibilityNodeInfo, x: Int, y: Int): AccessibilityNodeInfo? {
        val deepest = findNodeAt(root, x, y) ?: return null
        var cur: AccessibilityNodeInfo? = deepest
        var steps = 0
        while (cur != null && steps < 6) {
            if (hasAnyText(cur)) return cur
            cur = cur.parent
            steps++
        }
        return deepest
    }

    private fun findNodeAt(node: AccessibilityNodeInfo, x: Int, y: Int): AccessibilityNodeInfo? {
        val rect = Rect()
        try {
            node.getBoundsInScreen(rect)
        } catch (_: Exception) { return null }
        if (!rect.contains(x, y)) return null
        try {
            if (!node.isVisibleToUser) return null
        } catch (_: Exception) {}
        for (i in node.childCount - 1 downTo 0) {
            val child = try { node.getChild(i) } catch (_: Exception) { null } ?: continue
            val hit = findNodeAt(child, x, y)
            if (hit != null) return hit
        }
        return node
    }

    private fun textOf(n: AccessibilityNodeInfo): String {
        if (!n.text.isNullOrEmpty()) return n.text.toString()
        if (!n.contentDescription.isNullOrEmpty()) return n.contentDescription.toString()
        if (android.os.Build.VERSION.SDK_INT >= 26 && !n.hintText.isNullOrEmpty()) return n.hintText.toString()
        if (android.os.Build.VERSION.SDK_INT >= 28 && !n.tooltipText.isNullOrEmpty()) return n.tooltipText.toString()
        // مفيش نص مباشر: لمّ نص الشجرة الصغيرة تحته (عنوان الفيديو وقناة ومدة مثلا)
        return extractTextAndHighlight(n)
    }

    // تفعيل العنصر في النقطة دي: أقرب عنصر قابل للضغط (هو أو أبوه)
    private fun activateNodeAt(x: Int, y: Int) {
        val root = rootInActiveWindow ?: return
        var cur: AccessibilityNodeInfo? = findNodeAt(root, x, y)
        var steps = 0
        while (cur != null && steps < 8) {
            if (cur.isClickable) {
                try {
                    cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                } catch (_: Exception) {}
                return
            }
            cur = cur.parent
            steps++
        }
    }

    // تحديد العنصر الملموس بمستطيل أحمر شفاف فوقه (يفضل ظاهر طول ما هو مختار)
    private fun showHighlight(node: AccessibilityNodeInfo) {
        val rect = Rect()
        try {
            node.getBoundsInScreen(rect)
        } catch (_: Exception) { return }
        if (rect.width() <= 0 || rect.height() <= 0) return
        removeHighlight()
        val v = View(this).apply {
            setBackgroundColor(Color.argb(110, 255, 0, 0)) // مربع أحمر شفاف
        }
        val p = WindowManager.LayoutParams(
            rect.width(),
            rect.height(),
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = rect.left
            y = rect.top
        }
        try {
            windowManager.addView(v, p)
            highlightView = v
        } catch (_: Exception) {}
    }

    private fun removeHighlight() {
        highlightView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {}
        }
        highlightView = null
    }

    private fun toggleReadingMode() {
        isReadingMode = !isReadingMode
        if (isReadingMode) {
            readerIcon.background = createCircleDrawable("#DD43A047") // أخضر شغال
            addTouchInterceptor()
            readActiveScreen()
        } else {
            readerIcon.background = createCircleDrawable("#DD1E88E5")
            isFullReading = false
            selectedRect = null
            pendingActivate = false
            tts?.stop()
            removeTouchInterceptor()
            removeHighlight()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!isReadingMode || event == null) return

        // ضغطة برمجية (اللمسة التانية على نفس العنصر): وقف القراءة واشيل التحديد، التطبيق هيتصرف
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            isFullReading = false
            selectedRect = null
            tts?.stop()
            removeHighlight()
            return
        }

        // أثناء قراءة جارية (حتى في الخلفية) تجاهل باقي الأحداث عشان ما تتقطعش
        if (isFullReading) return

        // التقاط تغييرات المحتوى (رسائل جديدة، شاشة اتفتحت) وقراءتها
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {

            val source = event.source
            if (source != null) {
                val text = extractTextAndHighlight(source)
                if (text.isNotEmpty() && text.length > 1) {
                    speakFullScreen(text)
                }
            }
        }
    }

    private fun readActiveScreen() {
        val wins = try { windows } catch (_: Exception) { null }
        if (wins != null) {
            val sorted = wins
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .sortedByDescending { it.layer }
            for (w in sorted) {
                val root = try { w.root } catch (_: Exception) { null } ?: continue
                if (root.packageName == packageName) continue
                val fullText = extractTextAndHighlight(root)
                if (fullText.isNotEmpty()) {
                    speakFullScreen(fullText)
                    return
                }
            }
        }
        val rootNode = rootInActiveWindow
        if (rootNode != null) {
            val fullText = extractTextAndHighlight(rootNode)
            if (fullText.isNotEmpty()) {
                speakFullScreen(fullText)
            } else {
                speak("لا يوجد نص قابل للقراءة هنا")
            }
        } else {
            speak("لا يوجد نص قابل للقراءة هنا")
        }
    }

    // استخراج النصوص وتوليد محاكاة لتحديد النص المطلوب
    private fun extractTextAndHighlight(node: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        try {
            if (!node.text.isNullOrEmpty()) {
                sb.append(node.text).append(" ")
            } else if (!node.contentDescription.isNullOrEmpty()) {
                sb.append(node.contentDescription).append(" ")
            }

            for (i in 0 until node.childCount) {
                val child = node.getChild(i)
                if (child != null) {
                    sb.append(extractTextAndHighlight(child))
                }
            }
        } catch (_: Exception) {}
        return sb.toString().trim()
    }

    private fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
    }

    // قراءة أي نص (لمسة أو شاشة كاملة) وتستمر في الخلفية لحد ما تخلص حتى لو المستخدم خرج من التطبيق
    private fun speakFullScreen(text: String) {
        isFullReading = true
        val params = Bundle()
        params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "read")
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, "read")
    }

    // زر الكتابة الصوتية الشامل (يعمل في أي مكان بدون ظهور الكيبورد الثقيل)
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
                    micIcon.background = createCircleDrawable("#DDE91E63") // بمبي أثناء الاستماع
                    // بدون أي رد صوتي: يبدأ الاستماع على طول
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
                        injectTextDirectly(matches[0])
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // حقن النص في أي مكان نشط دون فتح الكيبورد لتجنب تهنيج الهواتف الضعيفة
    private fun injectTextDirectly(text: String) {
        val rootNode = rootInActiveWindow ?: return
        val editableNode = findDeepestEditableNode(rootNode)
        if (editableNode != null) {
            val arguments = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            editableNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)
            speak("تمت الكتابة بنجاح")
        } else {
            speak("لم أجد مكان كتابة نشط الآن")
        }
    }

    private fun findDeepestEditableNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findDeepestEditableNode(child)
            if (found != null) return found
        }
        return null
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val res = tts?.setLanguage(Locale("ar"))
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.language = Locale.getDefault()
            }
            tts?.setSpeechRate(1.2f)
        }
    }

    override fun onInterrupt() {
        isFullReading = false
        selectedRect = null
        tts?.stop()
        removeTouchInterceptor()
        removeHighlight()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::containerLayout.isInitialized) {
            try {
                windowManager.removeView(containerLayout)
            } catch (_: Exception) {}
        }
        removeTouchInterceptor()
        removeHighlight()
        speechRecognizer?.destroy()
        tts?.shutdown()
    }
}
