(function () {
  const DEFAULT_RULES = {
    blockKeywords: [
      "bet", "slot", "casino", "xx88", "789", "kubet", "fun88",
      "taixiu", "nohu", "xocdia", "baccarat", "nha cai", "quay hu", "ban ca"
    ],
    adSelectors: [
      "[id*='ads']", "[class*='ads']", "[id*='banner']", "[class*='banner']",
      "[id*='popup']", "[class*='popup']", "[id*='floating']", "[class*='floating']",
      "iframe[src*='bet']", "iframe[src*='casino']", "iframe[src*='slot']"
    ],
    closeButtonSelectors: [
      "[aria-label*='close' i]", "[title*='close' i]",
      "[class*='close-btn']", "[class*='btn-close']", ".close"
    ]
  };

  const RULES = window.__CHO_PHIM_RULES__ || DEFAULT_RULES;

  function normalizeText(str) {
    return (str || "")
      .toLowerCase()
      .normalize("NFD")
      .replace(/[\u0300-\u036f]/g, "")
      .replace(/đ/g, "d");
  }

  function hasBlockedKeyword(el) {
    if (!el || !RULES.blockKeywords || !RULES.blockKeywords.length) return false;
    const raw = [
      el.innerText || "",
      el.getAttribute("href") || "",
      el.getAttribute("src") || "",
      el.getAttribute("alt") || "",
      el.id || "",
      typeof el.className === "string" ? el.className : ""
    ].join(" ");
    const norm = normalizeText(raw);
    return RULES.blockKeywords.some((kw) => norm.includes(normalizeText(kw)));
  }

  function isPlayerRelated(el) {
    if (!el) return false;
    if (el.tagName === "VIDEO" || el.querySelector("video")) return true;
    const blob = normalizeText((el.id || "") + " " + (typeof el.className === "string" ? el.className : ""));
    return blob.includes("player") || blob.includes("jwplayer") || blob.includes("artplayer") || blob.includes("video-js");
  }

  function tryClickCloseButtons() {
    if (!RULES.closeButtonSelectors) return;
    RULES.closeButtonSelectors.forEach((selector) => {
      document.querySelectorAll(selector).forEach((btn) => {
        if (isPlayerRelated(btn.closest("div, section, aside"))) return;
        const rect = btn.getBoundingClientRect();
        if (rect.width > 0 && rect.height > 0 && rect.width < 120 && rect.height < 120) {
          try {
            btn.click();
          } catch (_) {}
        }
      });
    });

    // Click small 'x' / '×' buttons inside fixed/floating overlays
    document.querySelectorAll("button, a, span, div").forEach((el) => {
      const txt = (el.innerText || "").trim();
      if (txt === "×" || txt === "x" || txt === "X") {
        const host = el.closest("[style*='fixed'], [class*='popup'], [class*='modal'], [class*='banner']");
        if (host && !isPlayerRelated(host)) {
          const r = el.getBoundingClientRect();
          if (r.width > 0 && r.height > 0 && r.width <= 64 && r.height <= 64) {
            try {
              el.click();
            } catch (_) {}
          }
        }
      }
    });
  }

  function hideAds() {
    tryClickCloseButtons();

    if (RULES.adSelectors) {
      RULES.adSelectors.forEach((selector) => {
        document.querySelectorAll(selector).forEach((el) => {
          if (isPlayerRelated(el)) return;
          if (hasBlockedKeyword(el) || el.tagName === "IFRAME") {
            el.style.setProperty("display", "none", "important");
            el.style.setProperty("visibility", "hidden", "important");
            el.style.setProperty("pointer-events", "none", "important");
          }
        });
      });
    }

    // Scan links/banners containing gambling keywords
    document.querySelectorAll("a, ins, aside, [style*='position: fixed'], [style*='z-index']").forEach((el) => {
      if (isPlayerRelated(el)) return;
      if (hasBlockedKeyword(el)) {
        const target = el.tagName === "A" ? el.closest("div, li, aside") || el : el;
        target.style.setProperty("display", "none", "important");
        target.style.setProperty("visibility", "hidden", "important");
      }
    });
  }

  // Block window.open popups
  const originalOpen = window.open;
  window.open = function (url, name, specs) {
    const u = normalizeText(url || "");
    if (RULES.blockKeywords.some((kw) => u.includes(normalizeText(kw)))) {
      return null;
    }
    if (url) {
      window.location.href = url;
    }
    return null;
  };

  hideAds();
  setInterval(hideAds, 1500);

  const observer = new MutationObserver(() => {
    hideAds();
  });
  if (document.documentElement) {
    observer.observe(document.documentElement, { childList: true, subtree: true });
  }
})();
