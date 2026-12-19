package com.example.chophim

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject

class AdGuardWebViewClient(
    private val context: Context,
    private val onTargetHostResolved: (String) -> Unit
) : WebViewClient() {

    private var allowedHost: String? = null
    private var cachedBundleScript: String? = null

    private val defaultBlockedKeywords = listOf(
        "bet", "slot", "casino", "xx88", "789", "kubet", "fun88",
        "taixiu", "nohu", "xocdia", "baccarat", "nha cai", "quay hu",
        "ban ca", "popunder"
    )

    private val blockedKeywords: List<String> by lazy {
        loadKeywordsFromRules() ?: defaultBlockedKeywords
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        url?.let { rawUrl ->
            Uri.parse(rawUrl).host?.lowercase()?.let { host ->
                if (allowedHost == null && !host.contains("u.gy")) {
                    allowedHost = host
                    onTargetHostResolved(host)
                }
            }
        }
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        view?.evaluateJavascript(getOrBuildBundleScript(), null)
    }

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val targetUri = request?.url ?: return false
        val host = targetUri.host?.lowercase() ?: return false
        val fullUrl = targetUri.toString().lowercase()

        if (blockedKeywords.any { keyword -> fullUrl.contains(keyword.lowercase()) }) {
            return true
        }

        val isAllowedHost = host.contains("u.gy") ||
            (allowedHost != null && (host == allowedHost || host.endsWith(".${allowedHost}")))

        return !isAllowedHost
    }

    private fun loadKeywordsFromRules(): List<String>? {
        return try {
            val rawJson = readAssetText("rules.json")
            val jsonObj = JSONObject(rawJson)
            val arr = jsonObj.optJSONArray("blockKeywords") ?: return null
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i, "").trim()
                    if (item.isNotEmpty()) add(item)
                }
            }.ifEmpty { null }
        } catch (_: Exception) {
            null
        }
    }

    private fun getOrBuildBundleScript(): String {
        cachedBundleScript?.let { return it }

        val rulesJson = try {
            JSONObject(readAssetText("rules.json")).toString()
        } catch (_: Exception) {
            "{}"
        }
        val adScript = readAssetText("ad_blocker.js")
        val bridgeScript = readAssetText("player_bridge.js")

        val bundle = """
            (function() {
                try {
                    window.__CHO_PHIM_RULES__ = $rulesJson;
                } catch (_) {}
                if (!window.__choPhimInjected) {
                    window.__choPhimInjected = true;
                    try {
                        $adScript
                    } catch (_) {}
                    try {
                        $bridgeScript
                    } catch (_) {}
                }
            })();
        """.trimIndent()

        cachedBundleScript = bundle
        return bundle
    }

    private fun readAssetText(fileName: String): String {
        return context.assets.open(fileName).bufferedReader().use { it.readText() }
    }
}
