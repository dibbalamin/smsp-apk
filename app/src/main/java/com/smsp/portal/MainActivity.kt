package com.smsp.portal

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.webkit.*
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences(SchoolSetupActivity.PREFS_NAME, Context.MODE_PRIVATE)
        val baseUrl = (prefs.getString(SchoolSetupActivity.KEY_BASE_URL, SchoolSetupActivity.DEFAULT_BASE_URL)
            ?: SchoolSetupActivity.DEFAULT_BASE_URL).trimEnd('/')
        val schoolId = prefs.getInt(SchoolSetupActivity.KEY_SCHOOL_ID, 0)

        webView = WebView(this)
        setContentView(webView)

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            userAgentString = "$userAgentString SMSPApp/1.0"
        }

        webView.webChromeClient = WebChromeClient()

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.contains("select_school.php") && url.contains("switch=1")) {
                    val intent = Intent(this@MainActivity, SchoolSetupActivity::class.java).apply {
                        putExtra("switch_school", true)
                    }
                    startActivity(intent)
                    finish()
                    return true
                }
                return false
            }
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            val dmRequest = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mimeType)
                addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url))
                addRequestHeader("User-Agent", userAgent)
                setTitle(URLUtil.guessFileName(url, contentDisposition, mimeType))
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    URLUtil.guessFileName(url, contentDisposition, mimeType)
                )
            }
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(dmRequest)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })

        webView.loadUrl("$baseUrl/login.php?school_id=$schoolId")
        syncDomainConfig(baseUrl, schoolId)
    }

    private fun syncDomainConfig(currentBaseUrl: String, schoolId: Int) {
        thread {
            try {
                val conn = (URL("$currentBaseUrl/app_config.php?school_id=$schoolId").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                    instanceFollowRedirects = true
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val newBase = JSONObject(body).optString("base_url", "").trimEnd('/')
                if (newBase.startsWith("http") && newBase != currentBaseUrl) {
                    getSharedPreferences(SchoolSetupActivity.PREFS_NAME, Context.MODE_PRIVATE)
                        .edit()
                        .putString(SchoolSetupActivity.KEY_BASE_URL, newBase)
                        .apply()
                    runOnUiThread {
                        webView.loadUrl("$newBase/login.php?school_id=$schoolId")
                    }
                }
            } catch (_: Exception) {
            }
        }
    }
}
