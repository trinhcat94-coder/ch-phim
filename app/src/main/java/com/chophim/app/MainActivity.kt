package com.chophim.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Rational
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.*
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private companion object {
        const val ACTION_PIP = "com.chophim.app.PIP_CMD"
        // ====== ĐỔI LINK TRUY CẬP Ở ĐÂY (chỉ sửa đúng dòng dưới, giữ nguyên dấu ngoặc kép) ======
        const val START_URL = "https://motchill10.app/"
        // ================================================================================
        const val WAIT_HTML = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>" +
            "<body style='background:#111;color:#eee;font-family:sans-serif;padding:24px'>" +
            "<h3>Đang kết nối lại...</h3></body></html>"
    }

    // Đếm số lần tự thử lại khi lần tải trang bị hụt
    private var retryCount = 0
    private var lastErrorAt = 0L

    private lateinit var web: WebView
    private var siteHost: String? = null
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null

    // Fullscreen: lớp phủ vuốt chỉnh âm lượng / độ sáng
    private var fsContainer: GestureLayout? = null
    private var hud: TextView? = null
    private val ui = Handler(Looper.getMainLooper())
    private val hideHud = Runnable { hud?.visibility = View.GONE }
    private var startBrightness = 0.5f
    private var startVolume = 0f
    private var maxVolume = 15
    private val audio by lazy { getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    // Popup: trạng thái phát để đổi icon Phát / Tạm dừng
    private var playing = true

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

    // Điều khiển video từ nút popup: phát/dừng, tập trước/sau (chạy cả trong iframe)
    private val controller = """
(function(){
  if (window.__ctlOn) return;
  window.__ctlOn = true;
  var NEXT_RE = /(tập\s*(tiếp|sau|kế)|tiếp\s*theo|next\s*(ep|episode))/i;
  var PREV_RE = /(tập\s*trước|trước\s*đó|prev(ious)?\s*(ep|episode))/i;
  var BAD_CLS = /swiper|slick|carousel|owl|splide|flickity|slider|pagination/i;

  function main(){
    var vs = document.querySelectorAll('video'), best = null, bs = -1;
    for (var i = 0; i < vs.length; i++){
      var v = vs[i];
      if (!(v.readyState > 0 || v.currentSrc)) continue;
      var s = v.clientWidth * v.clientHeight + (isFinite(v.duration) ? v.duration : 0);
      if (s > bs){ bs = s; best = v; }
    }
    return best;
  }
  function report(){
    var v = main();
    if (!v) return false;
    try { if (window.ChophimBridge) window.ChophimBridge.playState(!v.paused && !v.ended); } catch(e){}
    return true;
  }
  ['play','playing','pause','ended'].forEach(function(t){
    document.addEventListener(t, function(e){ if (e.target === main()) report(); }, true);
  });

  function label(el){
    return ((el.innerText || el.textContent || '') + ' ' + (el.getAttribute('aria-label') || '') + ' ' + (el.getAttribute('title') || '')).trim();
  }
  function findCtl(dir){
    var re = dir > 0 ? NEXT_RE : PREV_RE;
    var els = document.querySelectorAll('a, button, [role="button"]');
    for (var i = 0; i < els.length; i++){
      var e = els[i], t = label(e);
      if (t.length > 0 && t.length < 30 && re.test(t) && !BAD_CLS.test(e.getAttribute('class') || '')) return e;
    }
    var sel = dir > 0 ? '[class*="next-ep" i], [class*="next_ep" i], [class*="nextep" i]' : '[class*="prev-ep" i], [class*="prev_ep" i], [class*="prevep" i]';
    return document.querySelector(sel);
  }
  function stepEpisode(dir){
    var c = findCtl(dir);
    if (c){ c.click(); return true; }
    var act = document.querySelector('[class*="episode" i] .active, [class*="episode" i] .current, [class*="episode" i] [aria-current], [class*="ep-" i] .active, [class*="playlist" i] .active, [class*="playlist" i] .current');
    if (act){
      var el = act;
      for (var i = 0; i < 2 && el; i++){
        var sib = dir > 0 ? el.nextElementSibling : el.previousElementSibling;
        if (sib && sib.tagName === el.tagName){
          var t = sib.matches('a, button, [role="button"]') ? sib : sib.querySelector('a, button, [role="button"]');
          if (t){ t.click(); return true; }
        }
        el = el.parentElement;
      }
    }
    return false;
  }
  function seek(v, d){
    try { v.currentTime = Math.max(0, Math.min(isFinite(v.duration) ? v.duration : 1e9, v.currentTime + d)); } catch(e){}
  }
  function relay(cmd){
    var fr = document.querySelectorAll('iframe');
    for (var i = 0; i < fr.length; i++){
      try { fr[i].contentWindow.postMessage({ __chophim: 1, cmd: cmd }, '*'); } catch(e){}
    }
  }
  function handle(cmd){
    var did = false;
    if (cmd === 'toggle'){
      var v = main();
      if (v){
        if (v.paused){ var p = v.play(); if (p && p.catch) p.catch(function(){}); } else { v.pause(); }
        did = true;
      }
    } else if (cmd === 'report'){
      did = report();
    } else if (cmd === 'next' || cmd === 'prev'){
      var dir = cmd === 'next' ? 1 : -1;
      did = stepEpisode(dir);
      if (!did){ var m = main(); if (m){ seek(m, dir * 10); did = true; } }
    }
    if (!did) relay(cmd);
  }
  window.addEventListener('message', function(e){
    var d = e.data;
    if (d && d.__chophim === 1 && e.source === window.parent) handle(d.cmd);
  });
  window.__chophimCmd = function(cmd){ handle(cmd); };

  // Báo cho app biết chỗ vừa chạm có phải vùng cuộn được (danh sách tập...) hay không
  function scrollable(el){
    var fs = document.fullscreenElement || document.webkitFullscreenElement;
    while (el && el.nodeType === 1 && el !== document.body && el !== document.documentElement){
      var oy = getComputedStyle(el).overflowY;
      if ((oy === 'auto' || oy === 'scroll' || oy === 'overlay') && el.scrollHeight > el.clientHeight + 8) return true;
      if (el === fs) break;
      el = el.parentElement;
    }
    return false;
  }
  document.addEventListener('touchstart', function(e){
    var s = false;
    try { s = scrollable(e.target); } catch(x){}
    try { if (window.ChophimBridge) window.ChophimBridge.touchInfo(s); } catch(x){}
  }, { capture: true, passive: true });
})();
"""

    // Cầu nối: trang báo cho app biết video đang phát hay dừng
    private inner class Bridge {
        @JavascriptInterface
        fun touchInfo(scrollable: Boolean) {
            runOnUiThread { fsContainer?.onPageTouchInfo(scrollable) }
        }

        @JavascriptInterface
        fun playState(p: Boolean) {
            runOnUiThread {
                if (playing != p) {
                    playing = p
                    if (Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode) updatePip()
                }
            }
        }
    }

    // Nhận lệnh từ các nút của popup
    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val cmd = intent?.getStringExtra("cmd") ?: return
            if (cmd == "toggle") {
                playing = !playing
                if (Build.VERSION.SDK_INT >= 26) updatePip()
            }
            sendCmd(cmd)
        }
    }

    private fun sendCmd(cmd: String) {
        web.evaluateJavascript("window.__chophimCmd && window.__chophimCmd('$cmd')", null)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Phím âm lượng cứng luôn chỉnh âm lượng phim
        volumeControlStream = AudioManager.STREAM_MUSIC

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

        ContextCompat.registerReceiver(
            this, pipReceiver, IntentFilter(ACTION_PIP), ContextCompat.RECEIVER_NOT_EXPORTED
        )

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

        // Không gửi header X-Requested-With (tên app) để trang khó nhận ra khung WebView
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(web.settings, emptySet())
        }

        web.addJavascriptInterface(Bridge(), "ChophimBridge")

        web.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                v: WebView?, d: Boolean, u: Boolean, m: android.os.Message?
            ) = false

            override fun onShowCustomView(view: View, cb: CustomViewCallback) {
                if (customView != null) { cb.onCustomViewHidden(); return }
                customView = view
                customCallback = cb

                val container = GestureLayout(this@MainActivity)
                container.addView(
                    view, FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                )
                val h = makeHud()
                container.addView(h)
                hud = h
                container.onGestureStart = { left -> gestureStart(left) }
                container.onGestureMove = { left, frac -> gestureMove(left, frac) }
                container.onGestureEnd = {
                    ui.removeCallbacks(hideHud)
                    ui.postDelayed(hideHud, 700)
                }
                fsContainer = container
                (window.decorView as FrameLayout).addView(
                    container, FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                )
                bars(false)
                // Vào fullscreen: xoay ngang
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }

            override fun onHideCustomView() {
                fsContainer?.let {
                    (window.decorView as FrameLayout).removeView(it)
                    it.removeAllViews()
                }
                fsContainer = null
                hud = null
                ui.removeCallbacks(hideHud)
                customView = null
                customCallback?.onCustomViewHidden()
                customCallback = null
                // Trả độ sáng về mặc định của hệ thống
                setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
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

            override fun onReceivedError(
                view: WebView, request: WebResourceRequest, error: WebResourceError
            ) {
                if (!request.isForMainFrame) return

                // Lỗi liên tục thì đếm lại từ đầu sau 20 giây
                val now = SystemClock.elapsedRealtime()
                if (now - lastErrorAt > 20000) retryCount = 0
                lastErrorAt = now

                if (retryCount < 3) {
                    // Lần tải đầu hay bị hụt: tự thử lại vài lần thay vì hiện lỗi ngay
                    retryCount++
                    val path = request.url.path ?: "/"
                    val target = if (path.isEmpty() || path == "/") START_URL else request.url.toString()
                    view.loadDataWithBaseURL(null, WAIT_HTML, "text/html", "utf-8", null)
                    view.postDelayed({ view.loadUrl(target) }, 1000L * retryCount)
                    return
                }

                // Thử nhiều lần vẫn lỗi: hiện trang lỗi + nút Thử lại, bỏ khóa tên miền cũ
                retryCount = 0
                siteHost = null
                val host = android.text.TextUtils.htmlEncode(request.url.host ?: "")
                val msg = android.text.TextUtils.htmlEncode(error.description.toString())
                val html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>" +
                    "<body style='background:#111;color:#eee;font-family:sans-serif;padding:24px'>" +
                    "<h2>Không tải đ
                
