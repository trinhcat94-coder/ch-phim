package com.chophim.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.*
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream

class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private var siteHost: String? = null
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null

    private val adHosts = listOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "adservice.google.com", "popads.net", "propellerads.com",
        "exoclick.com", "juicyads.com", "adsterra.com", "onclickads.net",
        "popcash.net", "hilltopads.net", "clickadu.com", "histats.com"
    )

    private val badWords = listOf(
        "qq88", "789bet", "f8bet", "11bet", "fc88", "hi88", "jun88", "kubet",
        "new88", "8xbet", "78win", "sunwin", "shbet", "m88", "w88", "fb88",
        "188bet", "okvip", "go88", "rikvip", "nhacai", "casino"
    )

    private fun isAd(host: String?) =
        host != null && (adHosts.any { host == it || host.endsWith(".$it") } ||
                badWords.any { host.contains(it) })

    private fun isShortener(host: String?) =
        host != null && (host == "u.gy" || host.endsWith(".u.gy") ||
                host == "u2l.io" || host.endsWith(".u2l.io"))

    // Dọn banner: xóa link-ảnh trỏ ra ngoài trang + popup nổi chứa nó
    private val cleaner = """
(function(){
  if (window.__adBlockOn) return;
  window.__adBlockOn = true;
  var me = location.hostname.replace(/^www\./,'');
  function hostOf(u){ try { return new URL(u, location.href).hostname; } catch(e){ return ''; } }
  function ext(h){
    h = (h||'').replace(/^www\./,'');
    return h !== '' && h !== me && !h.endsWith('.'+me) && !me.endsWith('.'+h);
  }
  function hasVisual(a){
    if (a.querySelector('img,picture,video,canvas')) return true;
    var bg = getComputedStyle(a).backgroundImage;
    return !!bg && bg !== 'none';
  }
  function allExt(root){
    var l = root.querySelectorAll('a[href]');
    for (var i=0;i<l.length;i++){ if (!ext(hostOf(l[i].href))) return false; }
    return true;
  }
  function kill(a){
    var el = a, fixed = null;
    for (var i=0; i<8 && el && el !== document.body; i++){
      var p = getComputedStyle(el).position;
      if (p === 'fixed' || p === 'sticky') fixed = el;
      el = el.parentElement;
    }
    if (fixed && allExt(fixed) && (fixed.innerText||'').trim().length < 40){
      fixed.remove(); return;
    }
    var n = a;
    for (var j=0; j<3; j++){
      var par = n.parentElement;
      if (!par || par === document.body) break;
      if (par.children.length === 1 && (par.innerText||'').trim() === '') n = par; else break;
    }
    n.remove();
  }
  function scan(){
    var as = document.querySelectorAll('a[href]');
    for (var i=0;i<as.length;i++){
      var a = as[i];
      if (/^https?:/i.test(a.href) && ext(hostOf(a.href)) && hasVisual(a)) kill(a);
    }
  }
  scan();
  new MutationObserver(function(){
    clearTimeout(window.__adT);
    window.__adT = setTimeout(scan, 150);
  }).observe(document.documentElement, {childList:true, subtree:true});
  setInterval(scan, 1500);
})();
"""

    // Tự bấm "Skip" và tua nhanh video quảng cáo (chạy cả trong iframe)
    private val skipper = """
(function(){
  if (window.__skipOn) return;
  window.__skipOn = true;
  var skipRe = /^\s*(skip( ad| ads| intro)?|bỏ qua( quảng cáo)?|skip ad in \d+.*)\s*${'$'}/i;
  var adBox = '[class*="jw-flag-ads"], .ima-ad-container, .video-ads, [class*="preroll"], [class*="vast"], [id*="preroll"], [class*="ad-playing"], [class*="advert"]';
  function visible(e){ var r = e.getBoundingClientRect(); return r.width > 0 && r.height > 0; }
  function tick(){
    var els = document.querySelectorAll('button, a, [role="button"], [class*="skip"], [id*="skip"]');
    for (var i = 0; i < els.length; i++){
      var e = els[i];
      var t = (e.innerText || '').trim();
      if (t.length > 0 && t.length < 30 && skipRe.test(t) && visible(e)) e.click();
    }
    var sk = document.querySelectorAll('.ytp-ad-skip-button, .videoAdUiSkipButton, .jw-skip, .vast-skip-button, .ima-skip-button');
    for (var k = 0; k < sk.length; k++) sk[k].click();
    var vs = document.querySelectorAll('video');
    for (var j = 0; j < vs.length; j++){
      var v = vs[j];
      if (v.closest(adBox) && isFinite(v.duration) && v.duration > 0 && v.duration < 180){
        v.muted = true;
        v.playbackRate = 16;
        try { v.currentTime = v.duration; } catch(e){}
      }
    }
  }
  setInterval(tick, 500);
})();
"""

    // Giả vờ trang luôn đang hiển thị, để trình phát không tự dừng khi app ra nền
    private val keepAlive = """
(function(){
  try {
    Object.defineProperty(document, 'hidden', { get: function(){ return false; }, configurable: true });
    Object.defineProperty(document, 'visibilityState', { get: function(){ return 'visible'; }, configurable: true });
    document.addEventListener('visibilitychange', function(e){ e.stopImmediatePropagation(); }, true);
    window.addEventListener('blur', function(e){ e.stopImmediatePropagation(); }, true);
  } catch(e) {}
})();
"""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        setContentView(web)

        // Android 13+: xin quyền hiện thông báo (cho thông báo chạy nền)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1
            )
        }

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
            userAgentString = userAgentString
                .replace("; wv", "")
                .replace("Version/4.0 ", "")
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                v: WebView?, d: Boolean, u: Boolean, m: android.os.Message?
            ) = false

            override fun onShowCustomView(view: View, cb: CustomViewCallback) {
                if (customView != null) { cb.onCustomViewHidden(); return }
                customView = view
                customCallback = cb
                (window.decorView as FrameLayout).addView(
                    view, FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                )
                bars(false)
                // Vào fullscreen: xoay ngang
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }

            override fun onHideCustomView() {
                customView?.let { (window.decorView as FrameLayout).removeView(it) }
                customView = null
                customCallback?.onCustomViewHidden()
                customCallback = null
                bars(true)
                // Thoát fullscreen: trả về chế độ xoay bình thường
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView, req: WebResourceRequest
            ): WebResourceResponse? =
                if (isAd(req.url.host))
                    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                else null

            override fun shouldOverrideUrlLoading(
                view: WebView, req: WebResourceRequest
            ): Boolean {
                val scheme = req.url.scheme ?: return true
                if (scheme != "http" && scheme != "https") return true
                val host = req.url.host ?: return true
                if (isAd(host)) return true
                if (isShortener(host)) return false
                val site = siteHost ?: return false
                return !(host == site || host.endsWith(".$site"))
            }

            override fun onPageFinished(view: WebView, url: String?) {
                val h = Uri.parse(url).host
                if (siteHost == null && h != null && !isShortener(h)) siteHost = h
                if (h != null && !isShortener(h)) view.evaluateJavascript(cleaner, null)
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customView != null -> web.webChromeClient?.onHideCustomView()
                    web.canGoBack() -> web.goBack()
                    else -> finish()
                }
            }
        })

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, skipper, setOf("*"))
            WebViewCompat.addDocumentStartJavaScript(web, keepAlive, setOf("*"))
        }

        web.loadUrl("https://u.gy/chophim")
    }

    // ---- Chạy nền + popup thu nhỏ ----

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        startBackground()
        if (customView != null) enterPip()
    }

    override fun onStart() {
        super.onStart()
        web.onResume()
        stopBackground()
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean, newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        // Người dùng bấm X đóng popup: dừng phát hẳn
        if (!isInPictureInPictureMode && lifecycle.currentState == Lifecycle.State.CREATED) {
            web.evaluateJavascript(
                "document.querySelectorAll('video,audio').forEach(function(m){m.pause();});", null
            )
            web.onPause()
            stopBackground()
        }
    }

    override fun onDestroy() {
        stopBackground()
        super.onDestroy()
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT >= 26 &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            try {
                enterPictureInPictureMode(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .build()
                )
            } catch (e: Exception) { }
        }
    }

    private fun startBackground() {
        try {
            ContextCompat.startForegroundService(this, Intent(this, PlaybackService::class.java))
        } catch (e: Exception) { }
    }

    private fun stopBackground() {
        try { stopService(Intent(this, PlaybackService::class.java)) } catch (e: Exception) { }
    }

    private fun bars(show: Boolean) {
        // Cho phép vẽ lấn vào vùng tai thỏ / camera khi fullscreen
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode =
                if (show) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
                else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        val c = WindowInsetsControllerCompat(window, window.decorView)
        WindowCompat.setDecorFitsSystemWindows(window, show)
        if (show) c.show(WindowInsetsCompat.Type.systemBars())
        else {
            c.hide(WindowInsetsCompat.Type.systemBars())
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
