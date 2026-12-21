package com.nikhiledit.mediagrab

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

class MainActivity : AppCompatActivity() {

    private lateinit var urlInput: EditText
    private lateinit var platformBadge: TextView
    private lateinit var qualityGroup: RadioGroup
    private lateinit var downloadBtn: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var statusText: TextView
    private lateinit var cookiesInfo: TextView

    private val http = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private val cookiesFile: File
        get() = File(filesDir, "cookies.txt")

    private val outputDir: File
        get() {
            val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            return File(base, "NikhilMedia").apply { mkdirs() }
        }

    private val pickCookies = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(cookiesFile).use { output -> input.copyTo(output) }
                }
                cookiesInfo.text = "cookies.txt imported! IG Stories/Highlights enabled."
                Toast.makeText(this, "cookies.txt imported", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        urlInput = findViewById(R.id.urlInput)
        platformBadge = findViewById(R.id.platformBadge)
        qualityGroup = findViewById(R.id.qualityGroup)
        downloadBtn = findViewById(R.id.downloadBtn)
        progressBar = findViewById(R.id.progressBar)
        statusText = findViewById(R.id.statusText)
        cookiesInfo = findViewById(R.id.cookiesInfo)

        if (cookiesFile.exists() && cookiesFile.length() > 0) {
            cookiesInfo.text = "cookies.txt active (ready for IG Stories/Highlights)."
        }

        urlInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                platformBadge.text = detectPlatform(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        findViewById<Button>(R.id.pasteBtn).setOnClickListener {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cb.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
            if (clip.isNotEmpty()) {
                urlInput.setText(extractUrl(clip))
            } else {
                Toast.makeText(this, "Clipboard is empty", Toast.LENGTH_SHORT).show()
            }
        }

        downloadBtn.setOnClickListener {
            val rawUrl = extractUrl(urlInput.text.toString().trim())
            if (!rawUrl.startsWith("http://") && !rawUrl.startsWith("https://")) {
                Toast.makeText(this, "Paste a valid http/https link", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            startDownload(rawUrl)
        }

        findViewById<Button>(R.id.cookiesBtn).setOnClickListener {
            pickCookies.launch(arrayOf("text/*", "*/*"))
        }

        findViewById<Button>(R.id.updateBtn).setOnClickListener {
            statusText.text = "Updating yt-dlp engine..."
            Thread {
                try {
                    YoutubeDL.getInstance().init(applicationContext)
                    val res = YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE)
                    runOnUiThread { statusText.text = "Engine status: ${res?.name ?: "UP TO DATE"}" }
                } catch (e: Exception) {
                    runOnUiThread { statusText.text = "Update error: ${e.message}" }
                }
            }.start()
        }

        handleShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val extracted = extractUrl(shared)
            if (extracted.startsWith("http")) {
                urlInput.setText(extracted)
                statusText.text = "Link received! Tap Download Now."
            }
        }
    }

    private fun extractUrl(text: String): String {
        val m = Pattern.compile("https?://\\S+").matcher(text)
        return if (m.find()) m.group() else text
    }

    private fun detectPlatform(url: String): String {
        val u = url.lowercase()
        return when {
            u.contains("youtu.be") || u.contains("youtube.com") -> "YouTube"
            u.contains("instagram.com") -> "Instagram"
            u.contains("drive.google.com") -> "Google Drive"
            u.contains("frame.io") || u.contains("f.io") -> "Frame.io"
            u.startsWith("http") -> "Direct Link"
            else -> "Auto Detect"
        }
    }

    private fun extractDriveId(url: String): String? {
        val patterns = listOf(
            Pattern.compile("/file/d/([a-zA-Z0-9_-]+)"),
            Pattern.compile("[?&]id=([a-zA-Z0-9_-]+)")
        )
        for (p in patterns) {
            val m = p.matcher(url)
            if (m.find()) return m.group(1)
        }
        return null
    }

    private fun startDownload(url: String) {
        val platform = detectPlatform(url)
        val mode = when (qualityGroup.checkedRadioButtonId) {
            R.id.opt720 -> "720"
            R.id.optAudio -> "audio"
            R.id.optFile -> "file"
            else -> "best"
        }

        downloadBtn.isEnabled = false
        progressBar.progress = 2
        statusText.text = "Starting $platform download..."

        Thread {
            try {
                if (platform == "Frame.io") {
                    runOnUiThread {
                        downloadBtn.isEnabled = true
                        progressBar.progress = 0
                        statusText.text = "Opening Frame.io — tap its Download button to save to NikhilMedia!"
                        startActivity(Intent(this, BrowserDownloadActivity::class.java).putExtra("url", url))
                    }
                    return@Thread
                } else if (platform == "Google Drive") {
                    val fileId = extractDriveId(url)
                        ?: throw IllegalArgumentException("Use a single Drive file link (Anyone with link).")
                    downloadDirectHttp("https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t", "gdrive_$fileId.mp4")
                } else if (mode == "file" && platform == "Direct Link") {
                    val fallbackName = url.substringAfterLast('/').substringBefore('?').ifBlank { "file_${System.currentTimeMillis()}" }
                    downloadDirectHttp(url, fallbackName)
                } else {
                    downloadWithYtDlp(url, mode, platform)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    downloadBtn.isEnabled = true
                    statusText.text = "Error: ${e.message ?: "Download failed"}"
                }
            }
        }.start()
    }

    private fun downloadDirectHttp(url: String, defaultName: String) {
        val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw RuntimeException("HTTP ${resp.code} (check link permissions)")
            val body = resp.body ?: throw RuntimeException("Empty response")
            val disp = resp.header("Content-Disposition").orEmpty()
            val fnameMatch = Pattern.compile("filename=\"?([^\";]+)\"?").matcher(disp)
            val rawName = if (fnameMatch.find()) fnameMatch.group(1)!! else defaultName
            val safeName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val outFile = File(outputDir, safeName)
            val total = body.contentLength()
            var readTotal = 0L

            body.byteStream().use { input ->
                FileOutputStream(outFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    var n: Int
                    while (input.read(buf).also { n = it } != -1) {
                        output.write(buf, 0, n)
                        readTotal += n
                        if (total > 0) {
                            val pct = ((readTotal * 100) / total).toInt().coerceIn(0, 100)
                            runOnUiThread {
                                progressBar.progress = pct
                                statusText.text = "Downloading $safeName — $pct%"
                            }
                        }
                    }
                }
            }
            MediaScannerConnection.scanFile(this, arrayOf(outFile.absolutePath), null, null)
            runOnUiThread {
                progressBar.progress = 100
                downloadBtn.isEnabled = true
                statusText.text = "Saved: Downloads/NikhilMedia/$safeName"
                Toast.makeText(this, "Download Complete!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun downloadWithYtDlp(url: String, mode: String, platform: String) {
        YoutubeDL.getInstance().init(applicationContext)
        FFmpeg.getInstance().init(applicationContext)

        val request = YoutubeDLRequest(url)
        request.addOption("--no-playlist")
        request.addOption("--concurrent-fragments", 4)
        request.addOption("-o", "${outputDir.absolutePath}/%(title).70s [%(id)s].%(ext)s")

        if (cookiesFile.exists() && cookiesFile.length() > 0) {
            request.addOption("--cookies", cookiesFile.absolutePath)
        }

        when (mode) {
            "audio" -> {
                request.addOption("-x")
                request.addOption("--audio-format", "mp3")
                request.addOption("--audio-quality", "0")
            }
            "720" -> {
                request.addOption("-f", "bv*[height<=720][ext=mp4]+ba[ext=m4a]/b[height<=720]/b")
                request.addOption("--merge-output-format", "mp4")
            }
            else -> {
                request.addOption("-f", "bv*[ext=mp4]+ba[ext=m4a]/bv*+ba/b")
                request.addOption("--merge-output-format", "mp4")
            }
        }

        YoutubeDL.getInstance().execute(request) { progress, eta, line ->
            runOnUiThread {
                if (progress >= 0) progressBar.progress = progress.toInt().coerceIn(0, 100)
                statusText.text = if (line.isNotBlank()) line.take(120) else "$platform ${progress.toInt()}% (ETA ${eta}s)"
            }
        }

        val files = outputDir.listFiles()?.map { it.absolutePath }?.toTypedArray() ?: emptyArray()
        if (files.isNotEmpty()) {
            MediaScannerConnection.scanFile(this, files, null, null)
        }
        runOnUiThread {
            progressBar.progress = 100
            downloadBtn.isEnabled = true
            statusText.text = "Saved to Downloads/NikhilMedia!"
            Toast.makeText(this, "Download Complete!", Toast.LENGTH_SHORT).show()
        }
    }
}
