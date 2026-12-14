package com.smsp.portal

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

class SchoolSetupActivity : AppCompatActivity() {

    companion object {
        const val PREFS_NAME = "smsp_app_prefs"
        const val KEY_BASE_URL = "base_url"
        const val KEY_SCHOOL_ID = "school_id"
        const val KEY_SCHOOL_NAME = "school_name"
        const val DEFAULT_BASE_URL = "https://smsp.gt.tc"
    }

    data class SchoolItem(val id: Int, val name: String, val address: String)

    private val allSchools = mutableListOf<SchoolItem>()
    private val filteredSchools = mutableListOf<SchoolItem>()
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var statusText: TextView
    private lateinit var retryBtn: Button
    private lateinit var continueBtn: Button
    private lateinit var loaderWebView: WebView
    private var selectedSchool: SchoolItem? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val switchMode = intent.getBooleanExtra("switch_school", false)
        val savedSchoolId = prefs.getInt(KEY_SCHOOL_ID, 0)

        if (!switchMode && savedSchoolId > 0) {
            openPortal()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F4F7FC"))
            setPadding(48, 72, 48, 48)
        }

        val stepBadge = TextView(this).apply {
            text = "APP SETUP • STEP 1 OF 1"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#1769D2"))
        }

        val title = TextView(this).apply {
            text = "Select Your School"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#10264E"))
            setPadding(0, 8, 0, 8)
        }

        val subtitle = TextView(this).apply {
            text = "Choose your school to finish setting up SMSP on this phone."
            textSize = 14f
            setTextColor(Color.parseColor("#5A6E8C"))
            setPadding(0, 0, 0, 28)
        }

        val searchInput = EditText(this).apply {
            hint = "Search school name..."
            setSingleLine(true)
            setBackgroundColor(Color.WHITE)
            setPadding(32, 28, 32, 28)
        }

        statusText = TextView(this).apply {
            text = "Loading schools from server..."
            textSize = 13f
            setTextColor(Color.parseColor("#64748B"))
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 12)
        }

        retryBtn = Button(this).apply {
            text = "Retry Connection"
            visibility = View.GONE
            setOnClickListener { fetchSchools() }
        }

        val listView = ListView(this).apply {
            choiceMode = ListView.CHOICE_MODE_SINGLE
            setBackgroundColor(Color.WHITE)
        }

        adapter = ArrayAdapter(
            this,
            android.R.layout.simple_list_item_single_choice,
            mutableListOf()
        )
        listView.adapter = adapter

        continueBtn = Button(this).apply {
            text = "Complete Setup & Continue"
            isEnabled = false
            setBackgroundColor(Color.parseColor("#1769D2"))
            setTextColor(Color.WHITE)
            setPadding(24, 28, 24, 28)
            setOnClickListener {
                val chosen = selectedSchool ?: return@setOnClickListener
                prefs.edit()
                    .putInt(KEY_SCHOOL_ID, chosen.id)
                    .putString(KEY_SCHOOL_NAME, chosen.name)
                    .apply()
                openPortal()
            }
        }

        listView.setOnItemClickListener { _, _, position, _ ->
            selectedSchool = filteredSchools.getOrNull(position)
            continueBtn.isEnabled = selectedSchool != null
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterList(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        // Hidden WebView solves host anti-bot JS cookies before reading JSON
        loaderWebView = WebView(this).apply {
            visibility = View.GONE
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
        }
        CookieManager.getInstance().setAcceptCookie(true)

        loaderWebView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                view?.evaluateJavascript("document.body.innerText") { rawResult ->
                    parseSchoolResponse(rawResult)
                }
            }
        }

        val listParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ).apply { setMargins(0, 20, 0, 24) }

        root.addView(stepBadge)
        root.addView(title)
        root.addView(subtitle)
        root.addView(searchInput)
        root.addView(statusText)
        root.addView(retryBtn)
        root.addView(loaderWebView)
        root.addView(listView, listParams)
        root.addView(continueBtn)

        setContentView(root)
        fetchSchools()
    }

    private fun fetchSchools() {
        statusText.visibility = View.VISIBLE
        statusText.text = "Loading schools from server..."
        retryBtn.visibility = View.GONE

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val currentBase = (prefs.getString(KEY_BASE_URL, DEFAULT_BASE_URL)
            ?: DEFAULT_BASE_URL).trimEnd('/')

        loaderWebView.loadUrl("$currentBase/schools_list.php")
    }

    private fun parseSchoolResponse(rawJsString: String?) {
        if (rawJsString == null || rawJsString == "null") return
        try {
            // Unquote JavaScript string returned by evaluateJavascript
            val unquoted = JSONObject("{\"v\":$rawJsString}").getString("v").trim()
            if (!unquoted.startsWith("{")) {
                // Still on anti-bot challenge redirect or HTML error page
                if (unquoted.contains("Fatal error") || unquoted.contains("500") || unquoted.contains("404")) {
                    statusText.visibility = View.VISIBLE
                    statusText.text = "Server error on schools_list.php. Check PHP file."
                    retryBtn.visibility = View.VISIBLE
                }
                return
            }

            val json = JSONObject(unquoted)
            val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val liveBase = json.optString("base_url", "").trimEnd('/')
            if (liveBase.startsWith("http")) {
                prefs.edit().putString(KEY_BASE_URL, liveBase).apply()
            }

            val arr = json.getJSONArray("schools")
            val loaded = mutableListOf<SchoolItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                loaded.add(
                    SchoolItem(
                        id = obj.getInt("id"),
                        name = obj.getString("name"),
                        address = obj.optString("address", "")
                    )
                )
            }

            allSchools.clear()
            allSchools.addAll(loaded)
            statusText.visibility = if (loaded.isEmpty()) View.VISIBLE else View.GONE
            if (loaded.isEmpty()) statusText.text = "No active schools found."
            filterList("")
        } catch (e: Exception) {
            statusText.visibility = View.VISIBLE
            statusText.text = "Could not load school list: ${e.message}"
            retryBtn.visibility = View.VISIBLE
        }
    }

    private fun filterList(query: String) {
        val q = query.trim().lowercase()
        filteredSchools.clear()
        for (s in allSchools) {
            if (q.isEmpty() || s.name.lowercase().contains(q) || s.address.lowercase().contains(q)) {
                filteredSchools.add(s)
            }
        }
        adapter.clear()
        adapter.addAll(filteredSchools.map {
            if (it.address.isNotEmpty()) "${it.name}\n${it.address}" else it.name
        })
        adapter.notifyDataSetChanged()
    }

    private fun openPortal() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
