package com.ahmet.agentintelligence

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.os.SystemClock
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.webkit.*
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream

class MainActivity : AppCompatActivity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var rootContainer: FrameLayout
    private lateinit var webContainer: FrameLayout
    private lateinit var chatScrollView: ScrollView
    private lateinit var chatListLayout: LinearLayout
    private lateinit var webView: WebView
    private lateinit var fingerView: TextView
    private lateinit var commandInput: EditText
    private lateinit var statusText: TextView
    private lateinit var modelBadge: TextView
    private lateinit var controlButton: Button
    private lateinit var tabChatBtn: Button
    private lateinit var tabBrowserBtn: Button

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var isAgentRunning = false
    private var isPageLoading = false
    private var lastCommand = ""
    private var lastCommandExecutedByAgent = ""
    private var currentUrl = "https://www.google.com"
    private var browserEnabled = true
    private var errorRecoveryCount = 0
    private val actionHistory = mutableListOf<String>()
    private val chatHistory = mutableListOf<String>()
    private val maxKeys = 14
    private val maxSteps = 800

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = createSecurePrefs()
        browserEnabled = prefs.getBoolean("browser_enabled", true)
        currentUrl = prefs.getString("last_url", "https://www.google.com") ?: "https://www.google.com"
        lastCommand = prefs.getString("last_command", "") ?: ""
        loadPersistentHistories()

        val legacy = prefs.getString("gemini_api_key", "") ?: ""
        if (legacy.isNotBlank() && getApiKeys().isEmpty()) saveApiKeys(listOf(legacy))
        rootContainer = FrameLayout(this)
        setContentView(rootContainer)
        if (getApiKeys().isEmpty()) showApiKeySetupScreen() else showMainScreen()
    }

    override fun onPause() {
        super.onPause()
        saveStateToPrefs()
        CookieManager.getInstance().flush()
    }

    private fun saveStateToPrefs() {
        val chatArr = JSONArray()
        chatHistory.takeLast(60).forEach { chatArr.put(it) }
        val actArr = JSONArray()
        actionHistory.takeLast(40).forEach { actArr.put(it) }
        prefs.edit()
            .putString("last_url", currentUrl)
            .putString("last_command", lastCommand)
            .putString("chat_history_json", chatArr.toString())
            .putString("action_history_json", actArr.toString())
            .apply()
    }

    private fun loadPersistentHistories() {
        try {
            val cArr = JSONArray(prefs.getString("chat_history_json", "[]") ?: "[]")
            chatHistory.clear()
            for (i in 0 until cArr.length()) {
                cArr.optString(i).takeIf { it.isNotBlank() }?.let { chatHistory.add(it) }
            }
            val aArr = JSONArray(prefs.getString("action_history_json", "[]") ?: "[]")
            actionHistory.clear()
            for (i in 0 until aArr.length()) {
                aArr.optString(i).takeIf { it.isNotBlank() }?.let { actionHistory.add(it) }
            }
        } catch (_: Exception) {}
    }

    private fun createSecurePrefs(): SharedPreferences = try {
        val mk = MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            this,
            "ahmet_secure_prefs",
            mk,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        getSharedPreferences("ahmet_prefs_fallback", MODE_PRIVATE)
    }

    private fun getApiKeys(): List<String> = try {
        val arr = JSONArray(prefs.getString("gemini_api_keys_json", "[]") ?: "[]")
        (0 until arr.length()).mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotBlank() } }
    } catch (e: Exception) {
        emptyList()
    }

    private fun getAgentKeys(): List<String> {
        val all = getApiKeys()
        return if (all.size >= 2) all.dropLast(1) else all
    }

    private fun getTranslationKeys(): List<String> {
        val all = getApiKeys()
        return if (all.size >= 2) listOf(all.last()) else all
    }

    private fun formatKeyAllocationBadge(): String {
        val total = getApiKeys().size
        return if (total >= 2) "${total - 1} Ajan + 1 Çeviri" else "$total/14 Anahtar"
    }

    private fun saveApiKeys(keys: List<String>) {
        val arr = JSONArray()
        keys.map { it.trim() }.filter { it.isNotBlank() }.forEach { arr.put(it) }
        prefs.edit().putString("gemini_api_keys_json", arr.toString()).apply()
    }

    private fun validateKeys(rawList: List<String>): Pair<List<String>?, String?> {
        val nonEmpty = rawList.map { it.trim() }.filter { it.isNotBlank() }
        if (nonEmpty.isEmpty()) return Pair(null, "En az 1 ana Gemini API anahtarı girmelisiniz.")
        if (nonEmpty.size != nonEmpty.distinct().size) {
            return Pair(null, "Geçersiz giriş: Aynı API anahtarını birden fazla kutucuğa girdiniz, lütfen farklı bir anahtar girin.")
        }
        return Pair(nonEmpty, null)
    }

    private fun openAiStudioKeyPage() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
        } catch (_: Exception) {}
    }

    private fun openInternalPolicyPage(title: String, bodyHtml: String) {
        val dialogWeb = WebView(this).apply {
            settings.javaScriptEnabled = false
            val html = """
                <!DOCTYPE html>
                <html lang="tr">
                <head>
                    <meta charset="utf-8"/>
                    <meta name="viewport" content="width=device-width, initial-scale=1"/>
                    <style>
                        body { background:#0F172A; color:#E2E8F0; font-family:sans-serif; padding:20px; line-height:1.6; }
                        h2 { color:#38BDF8; margin-top:0; }
                        .box { background:#1E293B; padding:14px; border-radius:10px; margin-top:12px; }
                    </style>
                </head>
                <body>
                    <h2>$title</h2>
                    <div class="box">$bodyHtml</div>
                </body>
                </html>
            """.trimIndent()
            loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
        }
        AlertDialog.Builder(this)
            .setTitle("Dahili Tarayıcı — $title")
            .setView(dialogWeb)
            .setPositiveButton("Kapat", null)
            .show()
    }

    private fun showApiKeySetupScreen() {
        rootContainer.removeAllViews()
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#111827")) }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(48, 64, 48, 64)
        }
        val title = TextView(this).apply {
            text = "Browser by Agent Ahmet v2.9"
            textSize = 23f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "En az 1 anahtar girin (14 adede kadar farklı anahtar). 2+ anahtar girildiğinde son anahtar otomatik olarak yapay zeka sayfa çevirisine, diğerleri ajan görevlerine ayrılır (örn. 3 anahtar = 2 Ajan + 1 Çeviri)."
            textSize = 13f
            setTextColor(Color.parseColor("#9CA3AF"))
            gravity = Gravity.CENTER
            setPadding(0, 16, 0, 24)
        }
        layout.addView(title)
        layout.addView(subtitle)

        val inputs = mutableListOf<EditText>()
        for (i in 1..maxKeys) {
            val et = EditText(this).apply {
                hint = if (i == 1) "1. Ana Gemini API Anahtarı (Zorunlu)" else "$i. Yedek / Çeviri Gemini API Anahtarı (İsteğe Bağlı)"
                setTextColor(Color.WHITE)
                setHintTextColor(Color.parseColor("#6B7280"))
                setBackgroundColor(Color.parseColor("#1F2937"))
                setPadding(24, 22, 24, 22)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 12 }
            }
            inputs.add(et)
            layout.addView(et)
        }
        val errText = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#F87171"))
            visibility = View.GONE
            setPadding(0, 8, 0, 8)
        }
        val saveBtn = Button(this).apply {
            text = "Kaydet ve Devam Et"
            setBackgroundColor(Color.parseColor("#10B981"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 12 }
            setOnClickListener {
                val (valid, err) = validateKeys(inputs.map { it.text.toString() })
                if (err != null) {
                    errText.text = err
                    errText.visibility = View.VISIBLE
                    Toast.makeText(this@MainActivity, err, Toast.LENGTH_LONG).show()
                } else {
                    saveApiKeys(valid!!)
                    showMainScreen()
                }
            }
        }
        val linkText = TextView(this).apply {
            text = "Anahtarınız yok mu? Google AI Studio'dan alın"
            textSize = 14f
            setTextColor(Color.parseColor("#60A5FA"))
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 12)
            setOnClickListener { openAiStudioKeyPage() }
        }

        val legalRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 12)
        }
        val termsLink = TextView(this).apply {
            text = "Hizmet Şartları"
            textSize = 13f
            setTextColor(Color.parseColor("#38BDF8"))
            setPadding(16, 8, 16, 8)
            setOnClickListener {
                openInternalPolicyPage(
                    "Hizmet Şartları",
                    "<p><b>Browser by Agent Ahmet v2.9</b> cihaz içi akıllı tarayıcı ve sohbet asistanıdır.</p>" +
                    "<p>• Bu bağlantı sahte bir web sitesine yönlendirmez; doğrudan uygulama içi dahili tarayıcıda görüntülenir.</p>" +
                    "<p>• Varsayılan kontrol her zaman kullanıcıdadır; ajan yalnızca istenen adımı uygular ve durur.</p>"
                )
            }
        }
        val privacyLink = TextView(this).apply {
            text = "Gizlilik Politikası"
            textSize = 13f
            setTextColor(Color.parseColor("#38BDF8"))
            setPadding(16, 8, 16, 8)
            setOnClickListener {
                openInternalPolicyPage(
                    "Gizlilik Politikası",
                    "<p><b>Browser by Agent Ahmet</b> gizliliğinizi korur:</p>" +
                    "<p>• Girdiğiniz API anahtarları cihazınızda AES-256 ile şifrelenerek saklanır, üçüncü taraf sunuculara gönderilmez.</p>" +
                    "<p>• Güvenlik gereği yalnızca şifre ve gizli anahtar adımları kullanıcıya devredilir.</p>"
                )
            }
        }
        val corpLink = TextView(this).apply {
            text = "Kurumsal Bilgi"
            textSize = 13f
            setTextColor(Color.parseColor("#38BDF8"))
            setPadding(16, 8, 16, 8)
            setOnClickListener {
                openInternalPolicyPage(
                    "Kurumsal Bilgi",
                    "<p><b>Uygulama:</b> Browser by Agent Ahmet (Ahmet Power Agent)</p>" +
                    "<p><b>Sürüm:</b> 2.9.0</p>" +
                    "<p><b>Mimari:</b> Kullanıcı Kontrollü Tarayıcı + Kalıcı Hafızalı Sohbet + Yapay Zeka Sayfa Çevirisi.</p>"
                )
            }
        }
        legalRow.addView(termsLink)
        legalRow.addView(privacyLink)
        legalRow.addView(corpLink)

        layout.addView(errText)
        layout.addView(saveBtn)
        layout.addView(linkText)
        layout.addView(legalRow)
        scroll.addView(layout)
        rootContainer.addView(scroll)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun showMainScreen() {
        rootContainer.removeAllViews()
        val mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F172A"))
        }
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 16, 16, 10)
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#1E293B"))
        }
        val titleView = TextView(this).apply {
            text = "Agent Ahmet v2.9"
            textSize = 15f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        modelBadge = TextView(this).apply {
            text = formatKeyAllocationBadge()
            textSize = 11f
            setTextColor(Color.parseColor("#34D399"))
            setPadding(8, 8, 8, 8)
        }
        val backBtn = Button(this).apply {
            text = "←"
            textSize = 13f
            setOnClickListener {
                if (webView.canGoBack()) webView.goBack()
            }
        }
        val refreshBtn = Button(this).apply {
            text = "↻"
            textSize = 13f
            setOnClickListener {
                switchTab(false)
                webView.reload()
                statusText.text = "Yenileniyor (oturum korunuyor): ${webView.url ?: currentUrl}"
            }
        }
        val translateBtn = Button(this).apply {
            text = "Çevir"
            textSize = 11f
            setOnClickListener { translateCurrentPage() }
        }
        val settingsBtn = Button(this).apply {
            text = "Ayarlar"
            textSize = 11f
            setOnClickListener { showSettingsDialog() }
        }
        topBar.addView(titleView)
        topBar.addView(modelBadge)
        topBar.addView(backBtn)
        topBar.addView(refreshBtn)
        topBar.addView(translateBtn)
        topBar.addView(settingsBtn)

        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#1E293B"))
            setPadding(16, 0, 16, 10)
        }
        tabChatBtn = Button(this).apply {
            text = "💬 Sohbet"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { switchTab(true) }
        }
        tabBrowserBtn = Button(this).apply {
            text = "🌐 Tarayıcı"
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { switchTab(false) }
        }
        tabBar.addView(tabChatBtn)
        tabBar.addView(tabBrowserBtn)

        val cmdBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 10, 16, 10)
            setBackgroundColor(Color.parseColor("#1E293B"))
        }
        commandInput = EditText(this).apply {
            hint = "Sohbet et, site açtır veya tek işlem iste..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#94A3B8"))
            setBackgroundColor(Color.parseColor("#334155"))
            setPadding(24, 18, 24, 18)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val goBtn = Button(this).apply {
            text = "Gönder"
            setOnClickListener {
                errorRecoveryCount = 0
                handleUserInput()
            }
        }
        cmdBar.addView(commandInput)
        cmdBar.addView(goBtn)

        val contentArea = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        chatScrollView = ScrollView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#0F172A"))
        }
        chatListLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        chatScrollView.addView(chatListLayout)

        webContainer = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
        }
        webView = WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            isFocusable = true
            isFocusableInTouchMode = true
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.saveFormData = true
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.setSupportMultipleWindows(true)
            settings.userAgentString = settings.userAgentString
                .replace("; wv", "")
                .replace(Regex("Version/\\d+\\.\\d+\\s*"), "")
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    isPageLoading = true
                    if (!url.isNullOrBlank() && url != "about:blank") {
                        currentUrl = url
                        saveStateToPrefs()
                    }
                }

                override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                    super.doUpdateVisitedHistory(view, url, isReload)
                    if (!url.isNullOrBlank() && url != "about:blank") {
                        currentUrl = url
                        saveStateToPrefs()
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    isPageLoading = false
                    if (!url.isNullOrBlank() && url != "about:blank") {
                        currentUrl = url
                        saveStateToPrefs()
                    }
                    CookieManager.getInstance().flush()
                }

                override fun onReceivedError(v: WebView?, req: WebResourceRequest?, err: WebResourceError?) {
                    if (req?.isForMainFrame == true) {
                        isPageLoading = false
                        handleConnectionFailure(req.url.toString(), err?.description?.toString() ?: "Hata")
                    }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?
                ): Boolean {
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    val tempWeb = WebView(this@MainActivity)
                    tempWeb.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest?): Boolean {
                            val popupUrl = request?.url?.toString()
                            if (!popupUrl.isNullOrBlank()) {
                                webView.loadUrl(popupUrl)
                            }
                            return true
                        }
                    }
                    transport.webView = tempWeb
                    resultMsg.sendToTarget()
                    return true
                }
            }
            loadUrl(currentUrl)
        }
        fingerView = TextView(this).apply {
            text = "👆"
            textSize = 26f
            visibility = View.GONE
        }
        webContainer.addView(webView)
        webContainer.addView(fingerView)
        contentArea.addView(chatScrollView)
        contentArea.addView(webContainer)

        statusText = TextView(this).apply {
            text = "Kontrol sende. (Son site: $currentUrl)"
            textSize = 12f
            setTextColor(Color.parseColor("#E2E8F0"))
            setBackgroundColor(Color.parseColor("#1E293B"))
            setPadding(24, 12, 24, 12)
        }
        controlButton = Button(this).apply {
            text = "Al şu kontrolü bakayım"
            setBackgroundColor(Color.parseColor("#2563EB"))
            setTextColor(Color.WHITE)
            setPadding(24, 24, 24, 24)
            setOnClickListener {
                if (isAgentRunning) stopAgent("Kontrol sana devredildi. Siteyi doğrudan kullanabilirsin.")
                else {
                    switchTab(false)
                    startAgentLoop()
                }
            }
        }
        mainLayout.addView(topBar)
        mainLayout.addView(tabBar)
        mainLayout.addView(cmdBar)
        mainLayout.addView(contentArea)
        mainLayout.addView(statusText)
        mainLayout.addView(controlButton)
        rootContainer.addView(mainLayout)
        switchTab(true)

        if (chatHistory.isEmpty()) {
            appendChatBubble(
                "Agent Ahmet v2.9",
                "Selam! v2.9 hazır. Varsayılan kontrol sende: bir site açtığında klavyeyle rahatça yazabilirsin; benden yalnızca istediğin işlemi yapmamı istediğinde o adımı yapıp hemen dururum.",
                false
            )
        } else {
            chatHistory.takeLast(30).forEach { entry ->
                val isUser = entry.startsWith("Sen:")
                val clean = entry.removePrefix("Sen: ").removePrefix("Agent Ahmet: ")
                appendChatBubble(if (isUser) "Sen" else "Agent Ahmet", clean, isUser)
            }
        }
    }

    private fun switchTab(showChat: Boolean) {
        chatScrollView.visibility = if (showChat) View.VISIBLE else View.GONE
        webContainer.visibility = if (showChat) View.GONE else View.VISIBLE
        tabChatBtn.setBackgroundColor(Color.parseColor(if (showChat) "#2563EB" else "#334155"))
        tabBrowserBtn.setBackgroundColor(Color.parseColor(if (!showChat) "#2563EB" else "#334155"))
        tabChatBtn.setTextColor(Color.WHITE)
        tabBrowserBtn.setTextColor(Color.WHITE)
        if (!showChat) {
            commandInput.clearFocus()
            webView.requestFocus()
        }
    }

    private fun appendChatBubble(sender: String, msg: String, isUser: Boolean) {
        val bubble = TextView(this).apply {
            text = "$sender:\n$msg"
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(28, 20, 28, 20)
            setBackgroundColor(Color.parseColor(if (isUser) "#2563EB" else "#1E293B"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 16 }
        }
        chatListLayout.addView(bubble)
        chatScrollView.post { chatScrollView.fullScroll(View.FOCUS_DOWN) }
    }

    private fun translateCurrentPage() {
        val tKeys = getTranslationKeys()
        if (tKeys.isEmpty()) {
            Toast.makeText(this, "Çeviri için API anahtarı tanımlı değil.", Toast.LENGTH_SHORT).show()
            return
        }
        switchTab(false)
        statusText.text = "Sayfa yapay zeka ile Türkçe'ye çevriliyor..."
        val jsGetTexts = """
            (function(){
                var texts = [];
                var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
                var node;
                while(node = walker.nextNode()){
                    var p = node.parentElement;
                    if(!p) continue;
                    var tag = p.tagName;
                    if(tag==='SCRIPT'||tag==='STYLE'||tag==='NOSCRIPT') continue;
                    var t = node.nodeValue.trim();
                    if(t.length > 2 && texts.length < 80) texts.push(t.slice(0, 250));
                }
                return JSON.stringify(texts);
            })();
        """.trimIndent()
        webView.evaluateJavascript(jsGetTexts) { raw ->
            val jsonArrStr = decodeJsJsonString(raw)
            scope.launch {
                val sys = "Sen web sayfası çeviri motorusun. Verilen metin dizisini doğal, akıcı Türkçe'ye çevir ve aynı sıra ile JSON döndür: {\"translations\": [\"...\"]}"
                val res = withContext(Dispatchers.IO) {
                    GeminiRouter.callWithFallback(tKeys, sys, "Metinler: $jsonArrStr", temperature = 0.2)
                }
                res.onSuccess { r ->
                    val arr = r.json.optJSONArray("translations") ?: JSONArray()
                    val escArr = arr.toString()
                    val jsApply = """
                        (function(){
                            var tr = $escArr;
                            var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null, false);
                            var node; var i = 0;
                            while((node = walker.nextNode()) && i < tr.length){
                                var p = node.parentElement;
                                if(!p) continue;
                                var tag = p.tagName;
                                if(tag==='SCRIPT'||tag==='STYLE'||tag==='NOSCRIPT') continue;
                                if(node.nodeValue.trim().length > 2){
                                    node.nodeValue = tr[i];
                                    i++;
                                }
                            }
                        })();
                    """.trimIndent()
                    webView.evaluateJavascript(jsApply, null)
                    statusText.text = "Sayfa Türkçe'ye çevrildi (Çeviri Anahtarı · ${r.model})."
                }.onFailure { err ->
                    statusText.text = "Çeviri başarısız: ${err.message}"
                }
            }
        }
    }

    private fun handleUserInput() {
        val input = commandInput.text.toString().trim()
        if (input.isBlank()) return
        commandInput.setText("")
        lastCommand = input
        appendChatBubble("Sen", input, true)
        chatHistory.add("Sen: $input")
        saveStateToPrefs()
        if (input.startsWith("http://") || input.startsWith("https://")) {
            if (!browserEnabled) {
                appendChatBubble("Agent Ahmet", "Tarayıcı ayarlardan kapalı.", false)
                return
            }
            switchTab(false)
            if (webView.url != input) {
                currentUrl = input
                webView.loadUrl(input)
            }
            statusText.text = "Açıldı (kontrol sende): $input"
            return
        }
        val keys = getAgentKeys()
        statusText.text = "Agent Ahmet düşünüyor (${keys.size} ajan anahtarı hazır)..."
        scope.launch {
            val sys = """
                Sen 'Browser by Agent Ahmet v2.9' adlı zeki sohbet asistanı ve kullanıcı kontrollü tarayıcı ajanısın.
                VARSAYILAN KURAL: Kontrol kullanıcıdadır!
                - Günlük sohbet, kod yazma, fikir alışverişinde mode='chat' seç.
                - Kullanıcı sadece bir siteye gitmek/açmak isterse ("Google AI Studio'ya git", "X sitesini aç") mode='open_only' seç ve url ver. Ajan kendi kendine başka butonlara basmaz.
                - YALNIZCA kullanıcı açıkça bir tarayıcı işlemi isterse ("şu siteye git ve şu butona bas", "şunu yazıp gönder") mode='browser' seç.
                - Kullanıcı mevcut sayfayı çevirmeni isterse mode='translate' seç.
                JSON döndür: {"mode": "chat"|"open_only"|"browser"|"translate", "reply": "...", "url": "https://..."}
            """.trimIndent()
            val res = withContext(Dispatchers.IO) {
                GeminiRouter.callWithFallback(
                    keys,
                    sys,
                    "Mevcut Tarayıcı URL: $currentUrl\nSohbet Geçmişi:\n${chatHistory.takeLast(30).joinToString("\n")}\n\nSon Mesaj: $input",
                    temperature = 0.7
                )
            }
            res.onSuccess { r ->
                modelBadge.text = formatKeyAllocationBadge()
                val mode = r.json.optString("mode", "chat")
                val reply = r.json.optString("reply", "Hazırım.")
                val url = r.json.optString("url", "")
                chatHistory.add("Agent Ahmet: $reply")
                saveStateToPrefs()
                appendChatBubble("Agent Ahmet (${r.model})", reply, false)
                when {
                    mode == "translate" && browserEnabled -> translateCurrentPage()
                    mode == "open_only" && browserEnabled -> {
                        switchTab(false)
                        if (url.isNotBlank() && webView.url != url) {
                            isPageLoading = true
                            currentUrl = url
                            webView.loadUrl(url)
                        }
                        statusText.text = "Site açıldı (kontrol sende): $currentUrl"
                    }
                    mode == "browser" && browserEnabled -> {
                        switchTab(false)
                        if (url.isNotBlank() && url != currentUrl && webView.url != url) {
                            isPageLoading = true
                            currentUrl = url
                            webView.loadUrl(url)
                            statusText.text = "Pencerenizde açıldı: $url"
                            waitForPageReady()
                        }
                        startAgentLoop()
                    }
                    else -> {
                        switchTab(true)
                        statusText.text = "Yanıtlandı (K${r.keyIndex} · ${r.model})"
                    }
                }
            }.onFailure { err ->
                appendChatBubble("Hata", err.message ?: "Bilinmeyen hata", false)
                statusText.text = "Tüm ajan anahtarları başarısız."
            }
        }
    }

    private fun handleConnectionFailure(failedUrl: String, errorDesc: String) {
        if (errorRecoveryCount >= 1) {
            statusText.text = "Bağlantı hatası ($errorDesc): Mevcut sayfa korunuyor."
            return
        }
        errorRecoveryCount++
        val keys = getAgentKeys()
        if (keys.isEmpty() || lastCommand.isBlank()) return
        statusText.text = "Bağlantı hatası, doğru adres bulunuyor..."
        scope.launch {
            val sys = "Önceki URL ($failedUrl) '$errorDesc' verdi. Komuttaki yazım hatasını düzeltip çalışan resmi URL veya Google arama URL'si ver. JSON: {\"url\":\"https://...\"}"
            val res = withContext(Dispatchers.IO) {
                GeminiRouter.callWithFallback(keys, sys, "Komut: $lastCommand", temperature = 0.2)
            }
            res.onSuccess { r ->
                val fixedUrl = r.json.optString("url", "")
                if (fixedUrl.isNotBlank()) webView.loadUrl(fixedUrl)
            }
        }
    }

    private fun startAgentLoop() {
        if (!browserEnabled) {
            statusText.text = "Tarayıcı ayarlardan kapalı."
            return
        }
        val cmd = commandInput.text.toString().trim().ifBlank { lastCommand }
        if (cmd.isBlank()) {
            statusText.text = "Önce bir komut yazın."
            return
        }
        if (cmd != lastCommandExecutedByAgent) {
            actionHistory.clear()
            lastCommandExecutedByAgent = cmd
        }
        lastCommand = cmd
        saveStateToPrefs()
        isAgentRunning = true
        controlButton.text = "Ulan ver bakalım şu kontrolü bana"
        controlButton.setBackgroundColor(Color.parseColor("#DC2626"))
        runNextStep(cmd, 0)
    }

    private fun stopAgent(msg: String) {
        isAgentRunning = false
        fingerView.visibility = View.GONE
        controlButton.text = "Al şu kontrolü bakayım"
        controlButton.setBackgroundColor(Color.parseColor("#2563EB"))
        statusText.text = msg
        saveStateToPrefs()
        commandInput.clearFocus()
        webView.requestFocus()
    }

    private fun copyToClipboard(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("ahmet_paste", text))
    }

    private fun captureWebViewBase64(): String? = try {
        if (webView.width <= 0 || webView.height <= 0) null else {
            val bmp = Bitmap.createBitmap(webView.width, webView.height, Bitmap.Config.ARGB_8888)
            webView.draw(Canvas(bmp))
            val s = Bitmap.createScaledBitmap(bmp, 720, (bmp.height * 720f / bmp.width).toInt().coerceAtLeast(1), true)
            val out = ByteArrayOutputStream()
            s.compress(Bitmap.CompressFormat.JPEG, 65, out)
            bmp.recycle()
            s.recycle()
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    } catch (e: Exception) {
        null
    }

    private fun moveFingerAndTap(cssX: Float, cssY: Float, onTap: () -> Unit) {
        val d = resources.displayMetrics.density
        val px = (cssX * d).coerceIn(0f, (webView.width - 40).toFloat().coerceAtLeast(0f))
        val py = (cssY * d).coerceIn(0f, (webView.height - 40).toFloat().coerceAtLeast(0f))
        fingerView.visibility = View.VISIBLE
        fingerView.animate().x(px).y(py).setDuration(260).withEndAction {
            fingerView.animate().scaleX(0.75f).scaleY(0.75f).setDuration(80).withEndAction {
                fingerView.animate().scaleX(1f).scaleY(1f).setDuration(80).start()
                onTap()
            }.start()
        }.start()
    }

    private fun dispatchNativeTap(cssX: Float, cssY: Float) {
        val d = resources.displayMetrics.density
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, cssX * d, cssY * d, 0)
        val up = MotionEvent.obtain(t, t + 50, MotionEvent.ACTION_UP, cssX * d, cssY * d, 0)
        webView.dispatchTouchEvent(down)
        webView.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }

    private fun sendCtrlEnter() {
        val t = SystemClock.uptimeMillis()
        val ctrlDown = KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        val enterDown = KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        val enterUp = KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
        val ctrlUp = KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CTRL_LEFT, 0, 0)
        webView.dispatchKeyEvent(ctrlDown)
        webView.dispatchKeyEvent(enterDown)
        webView.dispatchKeyEvent(enterUp)
        webView.dispatchKeyEvent(ctrlUp)
    }

    private suspend fun waitForPageReady(maxWaitMs: Long = 8000L) {
        var elapsed = 0L
        while (isPageLoading && elapsed < maxWaitMs) {
            delay(300)
            elapsed += 300
        }
        delay(800)
    }

    private fun decodeJsJsonString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return "{}"
        return try {
            val parsed = JSONTokener(raw).nextValue()
            if (parsed is String) parsed else raw
        } catch (_: Exception) {
            raw.trim('"')
        }
    }

    private fun runNextStep(cmd: String, step: Int) {
        if (!isAgentRunning) return
        if (step >= maxSteps) {
            stopAgent("Maksimum $maxSteps adım sınırına ulaşıldı.")
            return
        }
        val jsExtract = """
            (function(){
                var list=[]; var idx=1; window.__ahmetEls={};
                var seen = new Set();
                function isInteractive(el){
                    if(!el || !el.tagName) return false;
                    var tag = el.tagName.toUpperCase();
                    if(tag==='A'||tag==='BUTTON'||tag==='INPUT'||tag==='TEXTAREA'||tag==='SELECT'||tag==='IFRAME'||tag==='MS-RUN-BUTTON') return true;
                    var role = (el.getAttribute('role')||'').toLowerCase();
                    if(role==='button'||role==='textbox'||role==='combobox'||role==='tab'||role==='menuitem'||role==='option') return true;
                    if(el.isContentEditable) return true;
                    var ce = el.getAttribute('contenteditable');
                    if(ce==='true'||ce===''||ce==='plaintext-only') return true;
                    return false;
                }
                function walk(root){
                    if(!root) return;
                    var all = root.querySelectorAll('*');
                    for(var i=0; i<all.length; i++){
                        var el = all[i];
                        if(el.shadowRoot) walk(el.shadowRoot);
                        if(seen.has(el) || !isInteractive(el)) continue;
                        seen.add(el);
                        var r = el.getBoundingClientRect();
                        if(r.width>0 && r.height>0 && r.bottom>=-20 && r.top<=window.innerHeight+250){
                            window.__ahmetEls[idx]=el;
                            var lbl=(el.innerText||el.getAttribute('aria-label')||el.getAttribute('placeholder')||el.getAttribute('title')||el.getAttribute('name')||el.tagName).trim().replace(/\s+/g,' ').slice(0,80);
                            var editable = !!(el.isContentEditable || el.tagName==='TEXTAREA' || el.tagName==='INPUT');
                            list.push({id:idx,tag:el.tagName,type:(el.getAttribute('type')||'').toLowerCase(),editable:editable,disabled:!!(el.disabled || el.getAttribute('aria-disabled')==='true'),text:lbl,x:Math.round(r.left+r.width/2),y:Math.round(r.top+r.height/2)});
                            idx++;
                        }
                    }
                }
                walk(document);
                list.sort(function(a,b){
                    var pa = (a.editable || /run|send|gönder|submit/i.test(a.text)) ? 0 : 1;
                    var pb = (b.editable || /run|send|gönder|submit/i.test(b.text)) ? 0 : 1;
                    return pa - pb || a.id - b.id;
                });
                return JSON.stringify({url:location.href,title:document.title,elements:list.slice(0,180),pageText:(document.body?document.body.innerText:'').slice(0,1200)});
            })();
        """.trimIndent()

        webView.evaluateJavascript(jsExtract) { raw ->
            if (!isAgentRunning) return@evaluateJavascript
            val cleaned = decodeJsJsonString(raw)
            val shot = captureWebViewBase64()
            val keys = getAgentKeys()
            val sys = """
                Sen 'Browser by Agent Ahmet v2.9' tam yetkili ama KESİNLİKLE İTAATKAR tarayıcı ajanısın.
                1. KATI KURAL — SADECE İSTENENİ YAP VE HEMEN DUR: Kullanıcı senden ne istediyse (örneğin "şu siteye git ve şu butona bas") YALNIZCA o istenen işlemi yap ve hemen ardından action='done' döndürüp dur! İstenmeyen kayıt ol, giriş yap, hesap aç veya sonraki sayfa adımlarına ASLA kendiliğinden devam etme.
                2. Kod yazma, GitHub, GitHub Pages, kullanıcı adı, e-posta ve komut girme HASSAS DEĞİLDİR; istenirse kendin yap.
                3. YALNIZCA gerçek şifre (password/parola/şifre) veya gerçek API anahtarı (GEMINI_API_KEY/api_key/private_key) alanına gelince action='pause_for_user' döndür ve reason içinde güvenlik nedenini yaz.
                4. Basit CAPTCHA testlerini geçebilirsin (click_at veya click ile).
                5. Bir kutuya metin yazıp hemen göndermek istiyorsan action='paste_and_send' (sadece yazmak için 'type') kullan; varsa gönder/Run butonunun id'sini 'submit_id' olarak ver.
                JSON: {"action":"click"|"click_at"|"type"|"paste_and_send"|"navigate"|"scroll"|"pause_for_user"|"done","id":1,"submit_id":-1,"x":100,"y":200,"text":"...","url":"...","reason":"..."}
            """.trimIndent()
            scope.launch {
                statusText.text = "Adım ${step + 1}/$maxSteps: İnceleniyor..."
                val res = withContext(Dispatchers.IO) {
                    GeminiRouter.callWithFallback(
                        keys,
                        sys,
                        "Ana Komut: $cmd\nMevcut URL: $currentUrl\nÖnceki Adımlar: ${actionHistory.takeLast(20)}\nSohbet Bağlamı: ${chatHistory.takeLast(6)}\nSayfa: $cleaned",
                        shot,
                        temperature = 0.2
                    )
                }
                if (!isAgentRunning) return@launch
                res.onSuccess { r ->
                    modelBadge.text = formatKeyAllocationBadge()
                    val j = r.json
                    val act = j.optString("action", "done")
                    val id = j.optInt("id", -1)
                    val submitId = j.optInt("submit_id", -1)
                    val x = j.optDouble("x", 100.0).toFloat()
                    val y = j.optDouble("y", 100.0).toFloat()
                    val txt = j.optString("text", "")
                    val url = j.optString("url", "")
                    val reason = j.optString("reason", "")
                    actionHistory.add("[$currentUrl] $act($id,$reason)")
                    saveStateToPrefs()
                    when (act) {
                        "click" -> webView.evaluateJavascript("(function(){var e=window.__ahmetEls&&window.__ahmetEls[$id];if(!e)return '0,0';e.scrollIntoView({block:'center',inline:'nearest'});var r=e.getBoundingClientRect();return Math.round(r.left+r.width/2)+','+Math.round(r.top+r.height/2);})();") { c ->
                            val p = c?.trim('"')?.split(",")
                            val cx = p?.getOrNull(0)?.toFloatOrNull() ?: 0f
                            val cy = p?.getOrNull(1)?.toFloatOrNull() ?: 0f
                            val tx = if (cx > 0f) cx else x
                            val ty = if (cy > 0f) cy else y
                            moveFingerAndTap(tx, ty) {
                                if (cx > 0f && cy > 0f) {
                                    dispatchNativeTap(tx, ty)
                                } else {
                                    webView.evaluateJavascript("if(window.__ahmetEls&&window.__ahmetEls[$id])window.__ahmetEls[$id].click();", null)
                                }
                                scope.launch { delay(1800); runNextStep(cmd, step + 1) }
                            }
                        }
                        "click_at" -> moveFingerAndTap(x, y) {
                            dispatchNativeTap(x, y)
                            scope.launch { delay(1800); runNextStep(cmd, step + 1) }
                        }
                        "type", "paste_and_send" -> {
                            copyToClipboard(txt)
                            val esc = JSONObject.quote(txt)
                            webView.evaluateJavascript("(function(){var e=window.__ahmetEls&&window.__ahmetEls[$id];if(!e)return '0,0';e.scrollIntoView({block:'center',inline:'nearest'});var r=e.getBoundingClientRect();return Math.round(r.left+r.width/2)+','+Math.round(r.top+r.height/2);})();") { c ->
                                val p = c?.trim('"')?.split(",")
                                val cx = p?.getOrNull(0)?.toFloatOrNull() ?: x
                                val cy = p?.getOrNull(1)?.toFloatOrNull() ?: y
                                moveFingerAndTap(cx, cy) {
                                    dispatchNativeTap(cx, cy)
                                    scope.launch {
                                        delay(200)
                                        val jsPaste = """
                                            (function(){
                                                var el = window.__ahmetEls && window.__ahmetEls[$id];
                                                if(!el) return 'MISS';
                                                var t=(el.type||'').toLowerCase();
                                                var m=((el.name||'')+' '+(el.id||'')+' '+(el.placeholder||'')+' '+(el.getAttribute('aria-label')||'')).toLowerCase();
                                                if(t==='password'||m.includes('password')||m.includes('sifre')||m.includes('şifre')||m.includes('parola')||m.includes('passcode')||m.includes('api_key')||m.includes('gemini_api_key')||m.includes('private_key')||m.includes('client_secret')) return 'BLOCKED';
                                                el.focus();
                                                if(el.isContentEditable) {
                                                    var range = document.createRange();
                                                    range.selectNodeContents(el);
                                                    var sel = window.getSelection();
                                                    sel.removeAllRanges();
                                                    sel.addRange(range);
                                                    var inserted = false;
                                                    try { inserted = document.execCommand('insertText', false, $esc); } catch(_) {}
                                                    if(!inserted) {
                                                        el.textContent = $esc;
                                                        el.dispatchEvent(new InputEvent('input', {bubbles:true, inputType:'insertText', data:$esc}));
                                                    }
                                                } else {
                                                    var proto = el.tagName === 'TEXTAREA' ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
                                                    var setter = Object.getOwnPropertyDescriptor(proto, 'value')?.set;
                                                    if(setter) setter.call(el, $esc); else el.value = $esc;
                                                    el.dispatchEvent(new InputEvent('input', {bubbles:true, inputType:'insertFromPaste', data:$esc}));
                                                    el.dispatchEvent(new Event('change', {bubbles:true}));
                                                    el.dispatchEvent(new CompositionEvent('compositionend', {bubbles:true, data:$esc}));
                                                }
                                                return 'OK';
                                            })();
                                        """.trimIndent()
                                        webView.evaluateJavascript(jsPaste) { tr ->
                                            if (tr?.contains("BLOCKED") == true) {
                                                val secMsg = "Al bakalım burayı sana devrediyorum. Şu güvenlik nedeniyle ben bu adımı geçemem: Şifre veya API anahtarı gibi gizli kimlik bilgilerini güvenliğiniz için otomatik dolduramam. Doldurduktan sonra 'Al şu kontrolü bakayım' diyebilirsin."
                                                appendChatBubble("Agent Ahmet (Güvenlik Devri)", secMsg, false)
                                                stopAgent(secMsg)
                                            } else if (act == "paste_and_send") {
                                                scope.launch {
                                                    val jsTrySubmit = """
                                                        (function(){
                                                            var btn = ($submitId > 0 && window.__ahmetEls) ? window.__ahmetEls[$submitId] : null;
                                                            if(!btn || btn.tagName==='MS-RUN-BUTTON') {
                                                                if(btn && btn.shadowRoot) btn = btn.shadowRoot.querySelector('button') || btn;
                                                            }
                                                            if(!btn) {
                                                                function findBtn(root){
                                                                    var b = root.querySelector('button[aria-label*="Run"]:not([disabled]), button[aria-label*="Send"]:not([disabled]), button[aria-label*="Gönder"]:not([disabled]), button[type="submit"]:not([disabled])');
                                                                    if(b) return b;
                                                                    var all = root.querySelectorAll('*');
                                                                    for(var i=0;i<all.length;i++){
                                                                        if(all[i].shadowRoot){
                                                                            var r = findBtn(all[i].shadowRoot);
                                                                            if(r) return r;
                                                                        }
                                                                    }
                                                                    return null;
                                                                }
                                                                btn = findBtn(document);
                                                            }
                                                            if(!btn) return 'NO_BTN';
                                                            if(btn.disabled || btn.getAttribute('aria-disabled')==='true') return 'DISABLED';
                                                            btn.click();
                                                            return 'CLICKED';
                                                        })();
                                                    """.trimIndent()
                                                    var submitted = false
                                                    for (attempt in 1..6) {
                                                        delay(250)
                                                        val doneDeferred = CompletableDeferred<String>()
                                                        webView.evaluateJavascript(jsTrySubmit) { sr ->
                                                            doneDeferred.complete(sr ?: "")
                                                        }
                                                        val status = doneDeferred.await()
                                                        if (status.contains("CLICKED")) {
                                                            submitted = true
                                                            break
                                                        }
                                                    }
                                                    if (!submitted) {
                                                        sendCtrlEnter()
                                                        delay(150)
                                                        webView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                                                        webView.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
                                                    }
                                                    delay(2000)
                                                    runNextStep(cmd, step + 1)
                                                }
                                            } else {
                                                scope.launch { delay(1200); runNextStep(cmd, step + 1) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        "navigate" -> {
                            isPageLoading = true
                            currentUrl = url
                            saveStateToPrefs()
                            webView.loadUrl(url)
                            scope.launch {
                                waitForPageReady()
                                runNextStep(cmd, step + 1)
                            }
                        }
                        "scroll" -> {
                            webView.evaluateJavascript(
                                """
                                (function(){
                                    window.scrollBy(0, 550);
                                    var all = document.querySelectorAll('main, div, section');
                                    for(var i=0;i<all.length;i++){
                                        var el=all[i];
                                        if(el.scrollHeight > el.clientHeight + 100 && getComputedStyle(el).overflowY !== 'visible'){
                                            el.scrollTop += 550;
                                            break;
                                        }
                                    }
                                })();
                                """.trimIndent(),
                                null
                            )
                            scope.launch { delay(1200); runNextStep(cmd, step + 1) }
                        }
                        "pause_for_user" -> {
                            val handoverMsg = "Al bakalım burayı sana devrediyorum. Şu güvenlik nedeniyle ben bu adımı geçemem: $reason. İşlemi tamamladıktan sonra 'Al şu kontrolü bakayım' diyebilirsin."
                            appendChatBubble("Agent Ahmet (Güvenlik Devri)", handoverMsg, false)
                            stopAgent(handoverMsg)
                        }
                        else -> stopAgent("İstenen yapıldı, kontrol sende: $reason")
                    }
                }.onFailure {
                    stopAgent("Durduruldu: ${it.message}")
                }
            }
        }
    }

    private fun showSettingsDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }
        val sw = Switch(this).apply {
            text = "Tarayıcıda gezmeyi etkinleştir"
            isChecked = browserEnabled
        }
        val info = TextView(this).apply {
            text = "Kayıtlı Anahtar: ${getApiKeys().size} / $maxKeys (${formatKeyAllocationBadge()})\nKayıtlı Sohbet: ${chatHistory.size} mesaj · Son URL: $currentUrl"
            setPadding(0, 20, 0, 8)
        }
        layout.addView(sw)
        layout.addView(info)
        AlertDialog.Builder(this)
            .setTitle("Ayarlar — Browser by Agent Ahmet v2.9")
            .setView(layout)
            .setPositiveButton("Kaydet") { _, _ ->
                browserEnabled = sw.isChecked
                prefs.edit().putBoolean("browser_enabled", browserEnabled).apply()
            }
            .setNeutralButton("14 Anahtar Yuvasını Yönet") { _, _ -> showManageKeysDialog() }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showManageKeysDialog() {
        val cur = getApiKeys()
        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 20, 36, 20)
        }
        val inputs = mutableListOf<EditText>()
        for (i in 0 until maxKeys) {
            val et = EditText(this).apply {
                setText(cur.getOrNull(i) ?: "")
                hint = if (i == 0) "1. Ana Gemini API Anahtarı (Zorunlu)" else "${i + 1}. Yedek / Çeviri Gemini API Anahtarı"
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            inputs.add(et)
            box.addView(et)
        }
        val link = TextView(this).apply {
            text = "Anahtarınız yok mu? AI Studio'dan alın"
            setTextColor(Color.parseColor("#2563EB"))
            setPadding(0, 16, 0, 8)
            setOnClickListener { openAiStudioKeyPage() }
        }
        box.addView(link)
        scroll.addView(box)
        AlertDialog.Builder(this)
            .setTitle("14 API Anahtarı Yuvası")
            .setView(scroll)
            .setPositiveButton("Hepsini Kaydet") { _, _ ->
                val (valid, err) = validateKeys(inputs.map { it.text.toString() })
                if (err != null) Toast.makeText(this, err, Toast.LENGTH_LONG).show()
                else {
                    saveApiKeys(valid!!)
                    modelBadge.text = formatKeyAllocationBadge()
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        saveStateToPrefs()
        scope.cancel()
    }
}
