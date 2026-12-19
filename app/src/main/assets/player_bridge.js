(function () {
  const DEFAULT_EP_RULES = {
    prevEpisodeSelectors: [
      "[class*='prev-ep']", "[class*='ep-prev']", "[data-action='prev']",
      "a[title*='tập trước' i]", "button[title*='tập trước' i]"
    ],
    nextEpisodeSelectors: [
      "[class*='next-ep']", "[class*='ep-next']", "[data-action='next']",
      "a[title*='tập kế' i]", "a[title*='tập sau' i]",
      "button[title*='tập kế' i]", "button[title*='tập sau' i]"
    ]
  };

  const RULES = window.__CHO_PHIM_RULES__ || DEFAULT_EP_RULES;
  let boundVideos = new WeakSet();
  let lastPlayingState = null;

  function notifyNativePlayback(playing) {
    if (lastPlayingState === playing) return;
    lastPlayingState = playing;
    if (window.AndroidBridge && typeof window.AndroidBridge.onPlaybackStateChanged === "function") {
      try {
        window.AndroidBridge.onPlaybackStateChanged(Boolean(playing));
      } catch (_) {}
    }
  }

  function getActiveVideo() {
    const videos = Array.from(document.querySelectorAll("video"));
    if (!videos.length) return null;
    return videos.find((v) => !v.paused && !v.ended && v.readyState > 2) || videos[0];
  }

  function attachVideoListeners() {
    document.querySelectorAll("video").forEach((video) => {
      if (boundVideos.has(video)) return;
      boundVideos.add(video);

      const sync = () => notifyNativePlayback(!video.paused && !video.ended);
      video.addEventListener("play", sync);
      video.addEventListener("playing", sync);
      video.addEventListener("pause", sync);
      video.addEventListener("ended", sync);
      sync();
    });
  }

  function clickBySelectors(selectors) {
    if (!selectors || !selectors.length) return false;
    for (const sel of selectors) {
      const el = document.querySelector(sel);
      if (el) {
        el.click();
        return true;
      }
    }
    return false;
  }

  // Fallback: find active episode item and click previous/next sibling or adjacent link
  function stepEpisodeFallback(direction) {
    const candidates = Array.from(
      document.querySelectorAll("[class*='episode'] a, [class*='episode'] button, [class*='ep-item'] a, [class*='ep-item'] button, .list-episode a, .list-episode button")
    );
    if (!candidates.length) return false;

    const activeIdx = candidates.findIndex((el) => {
      const cls = (el.className || "") + " " + (el.parentElement ? el.parentElement.className || "" : "");
      return /active|current|playing|selected/i.test(cls) || el.getAttribute("aria-current") === "true";
    });

    if (activeIdx === -1) return false;
    const targetIdx = activeIdx + direction;
    if (targetIdx >= 0 && targetIdx < candidates.length) {
      candidates[targetIdx].click();
      return true;
    }
    return false;
  }

  window.ChoPhimBridge = {
    togglePlay: function () {
      const video = getActiveVideo();
      if (!video) return false;
      if (video.paused) {
        video.play().catch(() => {});
      } else {
        video.pause();
      }
      return true;
    },
    prevEpisode: function () {
      if (clickBySelectors(RULES.prevEpisodeSelectors)) return true;
      return stepEpisodeFallback(-1);
    },
    nextEpisode: function () {
      if (clickBySelectors(RULES.nextEpisodeSelectors)) return true;
      return stepEpisodeFallback(1);
    }
  };

  attachVideoListeners();
  setInterval(() => {
    attachVideoListeners();
    const v = getActiveVideo();
    if (v) {
      notifyNativePlayback(!v.paused && !v.ended);
    }
  }, 1500);
})();
