package com.granvia536.oddly

import android.app.DownloadManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import org.json.JSONTokener

class ArticleBrowserActivity : ComponentActivity() {
    private lateinit var page: WebView
    private lateinit var save: ImageButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL) ?: run { finish(); return }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(8, 4, 8, 4)
            setBackgroundColor(Color.rgb(20, 23, 26))
        }
        val back = Button(this).apply {
            text = "‹"; textSize = 30f; setTextColor(Color.WHITE); setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Back"
            setOnClickListener { if (page.canGoBack()) page.goBack() else finish() }
        }
        val heading = TextView(this).apply {
            text = "ARTICLE"; setTextColor(Color.WHITE); textSize = 13f
            gravity = Gravity.CENTER_VERTICAL; setPadding(12, 0, 0, 0)
        }
        save = ImageButton(this).apply {
            setImageResource(android.R.drawable.stat_sys_download)
            imageTintList = ColorStateList.valueOf(Color.BLACK)
            scaleType = android.widget.ImageView.ScaleType.CENTER
            setPadding(12, 12, 12, 12)
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Download largest article photo"
            tooltipText = "Download largest article photo"
            setOnClickListener { downloadLargestImage() }
        }
        bar.addView(back, LinearLayout.LayoutParams(52, 52))
        bar.addView(heading, LinearLayout.LayoutParams(0, 52, 1f))
        bar.addView(save, LinearLayout.LayoutParams(56, 56))
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        root.addView(bar, LinearLayout.LayoutParams(-1, 60))
        root.addView(progress, LinearLayout.LayoutParams(-1, 3))
        page = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    save.isEnabled = true
                    save.alpha = 1f
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, value: Int) {
                    progress.progress = value
                    progress.visibility = if (value >= 100) View.GONE else View.VISIBLE
                }
            }
            loadUrl(url)
        }
        save.isEnabled = false
        save.alpha = 0.45f
        root.addView(page, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun downloadLargestImage() {
        val js = """
            (function(){
              const a=[];
              document.querySelectorAll('img').forEach(i=>{
                const u=i.currentSrc||i.src, w=i.naturalWidth||0, h=i.naturalHeight||0;
                if(u&&w>0&&h>0)a.push({u:u,n:w*h});
              });
              document.querySelectorAll('meta[property="og:image"],meta[name="twitter:image"]').forEach(m=>{
                if(m.content)a.push({u:new URL(m.content,location.href).href,n:0});
              });
              a.sort((x,y)=>y.n-x.n);
              return a.length?a[0].u:'';
            })();
        """.trimIndent()
        page.evaluateJavascript(js) { raw ->
            val imageUrl = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
            if (imageUrl.isNullOrBlank()) {
                Toast.makeText(this, "No article image was found on this page.", Toast.LENGTH_LONG).show()
                return@evaluateJavascript
            }
            runCatching {
                val uri = Uri.parse(imageUrl)
                require(uri.scheme == "https" || uri.scheme == "http")
                val request = DownloadManager.Request(uri)
                    .setTitle("Oddly article image")
                    .setDescription("Largest image found on the article page")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_PICTURES, "Oddly/${System.currentTimeMillis()}_article_image")
                CookieManager.getInstance().getCookie(imageUrl)?.let { request.addRequestHeader("Cookie", it) }
                request.addRequestHeader("User-Agent", page.settings.userAgentString)
                (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                Toast.makeText(this, "Downloading the largest image found…", Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(this, "Could not download image: ${it.message ?: "unknown error"}", Toast.LENGTH_LONG).show()
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (::page.isInitialized && page.canGoBack()) page.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        if (::page.isInitialized) page.destroy()
        super.onDestroy()
    }

    companion object { const val EXTRA_URL = "com.granvia536.oddly.ARTICLE_URL" }
}
