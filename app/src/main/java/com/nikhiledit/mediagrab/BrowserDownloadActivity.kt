package com.nikhiledit.mediagrab

import android.annotation.SuppressLint
import android.media.MediaScannerConnection
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Clean in-app browser for public Frame.io V4 (next.frame.io) & other JS-rendered share pages.
 * User taps the official Download button on the page -> DownloadListener hands the signed URL
 * straight to OkHttp and saves directly to Downloads/NikhilMedia with live progress.
 */
class BrowserDownloadActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var statusView: TextView
    private lateinit var progressBar: ProgressBar
    private var downloading = false

    private val http = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    private val outputDir: File
        get() {
            val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            return File(base, "NikhilMedia").apply { mkdirs() }
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val targetUrl = intent.getStringExtra("url").orEmpty()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF09090B.toInt())
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF16161B.toInt())
            setPadding(24, 18, 24, 18)
        }

        val backBtn = Button(this).apply {
            text = "Close"
            isAllCaps = false
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0xFF27272A.toInt())
            setOnClickListener { finish() }
        }

        statusView = TextView(this).apply {
            text = "Tap the page's Download button to save into Downloads/NikhilMedia"
            setTextColor(0xFFE4E4E7.toInt())
            textSize = 12f
            setPadding(24, 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        topBar.addView(backBtn)
        topBar.addView(statusView)

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 12
            )
        }

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            setBackgroundColor(0xFF09090B.toInt())
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    return false
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (!downloading) progressBar.progress = newProgress
                }
            }
            setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
                if (!downloading) {
                    val fileName = URLUtil.guessFileName(url, contentDisposition, mimetype)
                        .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    startStreamDownload(url, userAgent, fileName, contentLength)
                } else {
                    Toast.makeText(this@BrowserDownloadActivity, "Download already in progress...", Toast.LENGTH_SHORT).show()
                }
            }
        }

        root.addView(topBar)
        root.addView(progressBar)
        root.addView(webView)
        setContentView(root)

        if (targetUrl.startsWith("http://") || targetUrl.startsWith("https://")) {
            webView.loadUrl(targetUrl)
        } else {
            statusView.text = "Invalid URL"
        }
    }

    private fun startStreamDownload(url: String, userAgent: String, fileName: String, expectedLen: Long) {
        downloading = true
        runOnUiThread {
            progressBar.progress = 2
            statusView.text = "Saving $fileName..."
            Toast.makeText(this, "Downloading $fileName to NikhilMedia!", Toast.LENGTH_SHORT).show()
        }
        val cookieHeader = CookieManager.getInstance().getCookie(url).orEmpty()

        Thread {
            try {
                val rb = Request.Builder().url(url)
                if (userAgent.isNotBlank()) rb.header("User-Agent", userAgent)
                if (cookieHeader.isNotBlank()) rb.header("Cookie", cookieHeader)
                http.newCall(rb.build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw RuntimeException("HTTP ${resp.code}")
                    val body = resp.body ?: throw RuntimeException("Empty body")
                    val total = if (body.contentLength() > 0) body.contentLength() else expectedLen
                    val outFile = File(outputDir, fileName)
                    var readTotal = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(outFile).use { output ->
                            val buf = ByteArray(32 * 1024)
                            var n: Int
                            while (input.read(buf).also { n = it } != -1) {
                                output.write(buf, 0, n)
                                readTotal += n
                                if (total > 0) {
                                    val pct = ((readTotal * 100) / total).toInt().coerceIn(0, 100)
                                    runOnUiThread {
                                        progressBar.progress = pct
                                        statusView.text = "Saving $fileName — $pct%"
                                    }
                                }
                            }
                        }
                    }
                    MediaScannerConnection.scanFile(this, arrayOf(outFile.absolutePath), null, null)
                    runOnUiThread {
                        progressBar.progress = 100
                        statusView.text = "Saved: Downloads/NikhilMedia/$fileName"
                        Toast.makeText(this, "Saved to Downloads/NikhilMedia!", Toast.LENGTH_LONG).show()
                        downloading = false
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusView.text = "Download error: ${e.message}"
                    downloading = false
                }
            }
        }.start()
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }
}
