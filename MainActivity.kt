package com.mkvip.manikbrowser

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.view.View
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class MainActivity : AppCompatActivity() {

    private lateinit var webViews: List<WebView>
    private lateinit var paneContainers: List<LinearLayout>
    private lateinit var row1: LinearLayout
    private lateinit var row2: LinearLayout
    private lateinit var btnExt: Button
    private lateinit var btnEndOne: Button
    private lateinit var boosterJs: String

    private val borderColors = listOf("#06B6D4", "#8B5CF6", "#10B981", "#FACC15")
    private val defaultBorder = "#CBD5E1"
    private val messengerUrl = "https://www.messenger.com/login"

    private var selectedIndex = 3
    private var expandedIndex = -1

    // Real-time DSP & Call Mic state synced across all 4 WebViews
    private var micOn = true
    private var micBoostPercent = 100
    private var audioBoostPercent = 100
    private var speakerBoostPercent = 100
    private var bassDb = 0
    private var loopAudio = false
    private var monitorAudio = true
    private var applyAll4 = true

    private var lastAudioName: String? = null
    private var lastAudioDataUrl: String? = null
    private var loadedZipName: String? = null
    private var loadedZipScripts = mutableListOf<String>()

    private val audioPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            handleAudioUri(uri)
        }
    }

    private val zipPicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            handleZipUri(uri)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        requestAudioPermissions()
        boosterJs = assets.open("mk_booster.js").bufferedReader().use { it.readText() }

        row1 = findViewById(R.id.row1)
        row2 = findViewById(R.id.row2)
        btnExt = findViewById(R.id.btnExt)
        btnEndOne = findViewById(R.id.btnEndOne)

        paneContainers = listOf(
            findViewById(R.id.pane1),
            findViewById(R.id.pane2),
            findViewById(R.id.pane3),
            findViewById(R.id.pane4)
        )

        webViews = listOf(
            findViewById(R.id.web1),
            findViewById(R.id.web2),
            findViewById(R.id.web3),
            findViewById(R.id.web4)
        )

        val multiProfileSupported = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        val docStartSupported = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        val statusText = findViewById<TextView>(R.id.profileStatus)
        if (!multiProfileSupported) {
            statusText.text = "Update Android System WebView for 4 logins"
        }

        val loginIds = listOf(R.id.login1, R.id.login2, R.id.login3, R.id.login4)
        val reloadIds = listOf(R.id.reload1, R.id.reload2, R.id.reload3, R.id.reload4)
        val expandIds = listOf(R.id.expand1, R.id.expand2, R.id.expand3, R.id.expand4)

        webViews.forEachIndexed { idx, wv ->
            if (multiProfileSupported) {
                val profileName = "mk_account_${idx + 1}"
                ProfileStore.getInstance().getOrCreateProfile(profileName)
                WebViewCompat.setProfile(wv, profileName)
                val profileCookies = ProfileStore.getInstance().getProfile(profileName)?.cookieManager
                profileCookies?.setAcceptCookie(true)
                profileCookies?.setAcceptThirdPartyCookies(wv, true)
            } else {
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
            }

            // CRITICAL: Inject getUserMedia call mic hook BEFORE Messenger scripts start
            if (docStartSupported) {
                WebViewCompat.addDocumentStartJavaScript(wv, boosterJs, setOf("*"))
            }

            wv.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                cacheMode = WebSettings.LOAD_DEFAULT
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
                // Desktop Site Mode ON automatically (Messenger web calls + chats)
                userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
            }

            wv.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.evaluateJavascript(boosterJs, null)
                    syncBoosterParamsOn(view)
                    loadedZipScripts.forEach { script ->
                        view?.evaluateJavascript(script, null)
                    }
                }
            }

            wv.webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest?) {
                    runOnUiThread {
                        request?.grant(request.resources)
                    }
                }
            }

            wv.setOnTouchListener { _, _ ->
                selectPane(idx)
                false
            }

            findViewById<TextView>(loginIds[idx]).setOnClickListener {
                selectPane(idx)
                wv.loadUrl(messengerUrl)
                Toast.makeText(this, "Account #${idx + 1}: Loading Messenger Login", Toast.LENGTH_SHORT).show()
            }

            findViewById<TextView>(reloadIds[idx]).setOnClickListener {
                selectPane(idx)
                wv.reload()
            }

            findViewById<TextView>(expandIds[idx]).setOnClickListener {
                toggleExpandPane(idx)
            }

            wv.loadUrl(messengerUrl)
        }

        selectPane(3)

        findViewById<Button>(R.id.btnAudio).setOnClickListener {
            audioPicker.launch("audio/*")
        }

        btnExt.setOnClickListener {
            showBoosterExtDialog()
        }

        findViewById<Button>(R.id.btnAllCall).setOnClickListener {
            playCurrentAudioToTargets()
        }

        findViewById<Button>(R.id.btnPickUp).setOnClickListener {
            syncAllBoosterParams()
            Toast.makeText(
                this,
                "Synced: Mic $micBoostPercent% · Audio $audioBoostPercent% · Bass ${if (bassDb >= 0) "+" else ""}$bassDb dB",
                Toast.LENGTH_SHORT
            ).show()
        }

        btnEndOne.setOnClickListener {
            webViews[selectedIndex].evaluateJavascript(
                "window.__mkStopInjectedAudio && window.__mkStopInjectedAudio();",
                null
            )
            Toast.makeText(this, "Stopped audio on Account #${selectedIndex + 1}", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnEndAll).setOnClickListener {
            webViews.forEach {
                it.evaluateJavascript("window.__mkStopInjectedAudio && window.__mkStopInjectedAudio();", null)
            }
            Toast.makeText(this, "Stopped audio on all 4 accounts", Toast.LENGTH_SHORT).show()
        }

        val btnMic = findViewById<Button>(R.id.btnMic)
        btnMic.setOnClickListener {
            micOn = !micOn
            syncAllBoosterParams()
            btnMic.text = if (micOn) "Mic ON" else "Mic OFF"
            Toast.makeText(
                this,
                if (micOn) "Live mic voice ON (boosted $micBoostPercent%)" else "Real mic muted (audio files still play in call)",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun selectPane(idx: Int) {
        selectedIndex = idx
        btnEndOne.text = "End #${idx + 1}"
        paneContainers.forEachIndexed { i, container ->
            val colorHex = if (i == idx) borderColors[i] else defaultBorder
            container.setBackgroundColor(Color.parseColor(colorHex))
        }
    }

    private fun toggleExpandPane(idx: Int) {
        if (expandedIndex == idx) {
            expandedIndex = -1
            row1.visibility = View.VISIBLE
            row2.visibility = View.VISIBLE
            paneContainers.forEach { it.visibility = View.VISIBLE }
        } else {
            expandedIndex = idx
            selectPane(idx)
            row1.visibility = if (idx < 2) View.VISIBLE else View.GONE
            row2.visibility = if (idx >= 2) View.VISIBLE else View.GONE
            paneContainers.forEachIndexed { i, container ->
                container.visibility = if (i == idx) View.VISIBLE else View.GONE
            }
        }
    }

    private fun targetWebViews(): List<WebView> {
        return if (applyAll4) webViews else listOf(webViews[selectedIndex])
    }

    private fun syncBoosterParamsOn(wv: WebView?) {
        wv ?: return
        val js = "window.__mkSetMicBoost && window.__mkSetMicBoost($micBoostPercent);" +
            "window.__mkSetAudioBoost && window.__mkSetAudioBoost($audioBoostPercent);" +
            "window.__mkSetSpeakerBoost && window.__mkSetSpeakerBoost($speakerBoostPercent);" +
            "window.__mkSetBassDb && window.__mkSetBassDb($bassDb);" +
            "window.__mkSetMicMuted && window.__mkSetMicMuted(${!micOn});" +
            "window.__mkSetMonitorAudio && window.__mkSetMonitorAudio($monitorAudio);"
        wv.evaluateJavascript(js, null)
    }

    private fun syncAllBoosterParams() {
        btnExt.text = "Ext $micBoostPercent%"
        webViews.forEach { wv ->
            wv.evaluateJavascript(boosterJs, null)
            syncBoosterParamsOn(wv)
        }
    }

    private fun playCurrentAudioToTargets() {
        val dataUrl = lastAudioDataUrl
        val targets = targetWebViews()
        syncAllBoosterParams()
        if (dataUrl != null) {
            val safeUrl = dataUrl.replace("'", "")
            targets.forEach {
                it.evaluateJavascript(
                    "window.__mkPlayAudioDataUrl && window.__mkPlayAudioDataUrl('$safeUrl', $loopAudio);",
                    null
                )
            }
            val label = lastAudioName ?: "audio"
            val scope = if (applyAll4) "all 4 calls" else "Account #${selectedIndex + 1}"
            Toast.makeText(this, "Playing $label in $scope", Toast.LENGTH_SHORT).show()
        } else {
            targets.forEach {
                it.evaluateJavascript("window.__mkPlayTestChime && window.__mkPlayTestChime();", null)
            }
            Toast.makeText(this, "Test chime sent! Tap Audio or Load ZIP to play MP3/WAV", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleAudioUri(uri: Uri) {
        try {
            val mime = contentResolver.getType(uri) ?: "audio/mpeg"
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return
            if (bytes.size > 12 * 1024 * 1024) {
                Toast.makeText(this, "File too large (max 12 MB)", Toast.LENGTH_SHORT).show()
                return
            }
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            lastAudioDataUrl = "data:$mime;base64,$b64"
            lastAudioName = uri.lastPathSegment?.substringAfterLast('/') ?: "Audio Track"
            playCurrentAudioToTargets()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not read audio file", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleZipUri(uri: Uri) {
        try {
            val input = contentResolver.openInputStream(uri) ?: return
            val zipName = uri.lastPathSegment?.substringAfterLast('/') ?: "Extension.zip"
            var foundAudioName: String? = null
            var foundAudioMime = "audio/mpeg"
            var foundAudioBytes: ByteArray? = null
            val scripts = mutableListOf<String>()

            ZipInputStream(input).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    if (!entry.isDirectory && !name.startsWith("__MACOSX/")) {
                        val lower = name.lowercase()
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(4096)
                        var len = zis.read(buf)
                        var total = 0
                        while (len > 0 && total < 12 * 1024 * 1024) {
                            out.write(buf, 0, len)
                            total += len
                            len = zis.read(buf)
                        }
                        val data = out.toByteArray()

                        if (foundAudioBytes == null && (lower.endsWith(".mp3") || lower.endsWith(".wav") || lower.endsWith(".ogg") || lower.endsWith(".m4a"))) {
                            foundAudioName = name.substringAfterLast('/')
                            foundAudioBytes = data
                            foundAudioMime = when {
                                lower.endsWith(".wav") -> "audio/wav"
                                lower.endsWith(".ogg") -> "audio/ogg"
                                lower.endsWith(".m4a") -> "audio/mp4"
                                else -> "audio/mpeg"
                            }
                        } else if ((lower.endsWith("content.js") || lower.endsWith("inject.js")) && data.size <= 250_000) {
                            scripts.add(String(data, Charsets.UTF_8))
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            loadedZipName = zipName
            if (scripts.isNotEmpty()) {
                loadedZipScripts = scripts
                webViews.forEach { wv ->
                    scripts.forEach { s -> wv.evaluateJavascript(s, null) }
                }
            }

            if (foundAudioBytes != null) {
                val b64 = Base64.encodeToString(foundAudioBytes, Base64.NO_WRAP)
                lastAudioDataUrl = "data:$foundAudioMime;base64,$b64"
                lastAudioName = foundAudioName
                playCurrentAudioToTargets()
                Toast.makeText(this, "ZIP Loaded: $zipName (audio playing!)", Toast.LENGTH_SHORT).show()
            } else if (scripts.isNotEmpty()) {
                Toast.makeText(this, "ZIP Loaded: $zipName (${scripts.size} script(s) active)", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Loaded $zipName (no MP3/WAV or content.js found)", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Invalid ZIP file", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showBoosterExtDialog() {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad)
            setBackgroundColor(Color.WHITE)
        }
        scroll.addView(root)

        val info = TextView(this).apply {
            val loadedLabel = lastAudioName ?: "None (tap Pick Audio or ZIP)"
            text = "Call Mic Hook: Active (getUserMedia)\nAudio Loaded: $loadedLabel" +
                (if (loadedZipName != null) "\nZIP Loaded: $loadedZipName" else "")
            setTextColor(Color.parseColor("#0E7490"))
            textSize = 12f
            setPadding(0, 0, 0, 14)
        }
        root.addView(info)

        fun addSlider(label: String, max: Int, value: Int, formatVal: (Int) -> String, onChange: (Int) -> Unit) {
            val tv = TextView(this).apply {
                text = "$label: ${formatVal(value)}"
                setTextColor(Color.parseColor("#0F172A"))
                textSize = 13f
            }
            val sb = SeekBar(this).apply {
                this.max = max
                progress = value.coerceIn(0, max)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                        tv.text = "$label: ${formatVal(p)}"
                        if (fromUser) {
                            onChange(p)
                            syncAllBoosterParams()
                        }
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                })
            }
            root.addView(tv)
            root.addView(sb)
        }

        addSlider("Outgoing Call Mic Boost", 600, micBoostPercent, { "$it%" }) {
            micBoostPercent = it
        }
        addSlider("Injected Audio Boost", 600, audioBoostPercent, { "$it%" }) {
            audioBoostPercent = it
        }
        addSlider("Incoming Speaker Boost", 600, speakerBoostPercent, { "$it%" }) {
            speakerBoostPercent = it
        }
        addSlider("Bass Boost (Call Mic)", 30, bassDb + 12, {
            val db = it - 12
            if (db >= 0) "+$db dB" else "$db dB"
        }) {
            bassDb = it - 12
        }

        val cbAll4 = CheckBox(this).apply {
            text = "Apply Audio & Play to ALL 4 IDs"
            isChecked = applyAll4
            setTextColor(Color.parseColor("#0F172A"))
            setOnCheckedChangeListener { _, checked -> applyAll4 = checked }
        }
        root.addView(cbAll4)

        val cbLoop = CheckBox(this).apply {
            text = "Loop Audio in Call"
            isChecked = loopAudio
            setTextColor(Color.parseColor("#0F172A"))
            setOnCheckedChangeListener { _, checked -> loopAudio = checked }
        }
        root.addView(cbLoop)

        val cbMonitor = CheckBox(this).apply {
            text = "Hear Audio in My Speakers"
            isChecked = monitorAudio
            setTextColor(Color.parseColor("#0F172A"))
            setOnCheckedChangeListener { _, checked ->
                monitorAudio = checked
                syncAllBoosterParams()
            }
        }
        root.addView(cbMonitor)

        val btnRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 14, 0, 0)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("MK Call Mic Booster & ZIP")
            .setView(scroll)
            .setNegativeButton("Close", null)
            .create()

        val pickAudioBtn = Button(this).apply {
            text = "Pick Audio"
            isAllCaps = false
            setBackgroundColor(Color.parseColor("#10B981"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 8, 0)
            }
            setOnClickListener {
                dialog.dismiss()
                audioPicker.launch("audio/*")
            }
        }
        val pickZipBtn = Button(this).apply {
            text = "Load ZIP"
            isAllCaps = false
            setBackgroundColor(Color.parseColor("#06B6D4"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(8, 0, 0, 0)
            }
            setOnClickListener {
                dialog.dismiss()
                zipPicker.launch("*/*")
            }
        }
        btnRow1.addView(pickAudioBtn)
        btnRow1.addView(pickZipBtn)
        root.addView(btnRow1)

        val btnRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 10, 0, 0)
        }
        val playBtn = Button(this).apply {
            text = "Play Now"
            isAllCaps = false
            setBackgroundColor(Color.parseColor("#0891B2"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(0, 0, 8, 0)
            }
            setOnClickListener {
                playCurrentAudioToTargets()
            }
        }
        val stopBtn = Button(this).apply {
            text = "Stop All"
            isAllCaps = false
            setBackgroundColor(Color.parseColor("#F43F5E"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(8, 0, 0, 0)
            }
            setOnClickListener {
                webViews.forEach {
                    it.evaluateJavascript("window.__mkStopInjectedAudio && window.__mkStopInjectedAudio();", null)
                }
                Toast.makeText(this@MainActivity, "Stopped audio on all 4", Toast.LENGTH_SHORT).show()
            }
        }
        btnRow2.addView(playBtn)
        btnRow2.addView(stopBtn)
        root.addView(btnRow2)

        dialog.show()
    }

    private fun requestAudioPermissions() {
        val needed = arrayOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.MODIFY_AUDIO_SETTINGS,
            Manifest.permission.CAMERA
        ).filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 101)
        }
    }
}
