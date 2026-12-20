// Resolve only on a native request, in the document owning the fullscreen video.
function fullscreenVideo() {
  const root = document.fullscreenElement;
  if (!root || root.matches("iframe,frame")) return null;
  const videos = root.matches("video") ? [root] : Array.from(root.querySelectorAll("video"));
  const area = v => v.clientWidth * v.clientHeight;
  return videos.filter(v => v.readyState && area(v) > 0 && !v.ended)
    .sort((a, b) => Number(a.paused) - Number(b.paused) || area(b) - area(a))[0];
}

function resolveVideo() {
  const video = fullscreenVideo();
  if (!video || video.mediaKeys || video.srcObject) return null;
  const https = value => {
    try {
      const url = new URL(value);
      if (url.protocol !== "https:" || url.username || url.password) return null;
      url.hash = "";
      return url.href.length <= 8192 ? url.href : null;
    } catch { return null; }
  };
  const direct = https(video.currentSrc);
  if (direct) return direct;
  if (!video.currentSrc.startsWith("blob:")) return null;
  const manifests = performance.getEntriesByType("resource")
    .map(r => https(r.name)).filter(url => url && /\.(m3u8|mpd)(\?|$)/i.test(url));
  const distinct = [...new Set(manifests)];
  // Multiple manifests can include ads or other players. Prefer the embed extractor then.
  return distinct.length === 1 ? distinct[0] : https(location.href);
}

const loopOverrides = new WeakMap();

function toggleLoop(video) {
  const restore = loopOverrides.get(video);
  if (restore) {
    restore();
    return;
  }
  const original = video.loop;
  const reset = () => {
    video.removeEventListener("emptied", reset);
    video.removeEventListener("loadstart", reset);
    loopOverrides.delete(video);
    video.loop = original;
  };
  loopOverrides.set(video, reset);
  video.addEventListener("emptied", reset);
  video.addEventListener("loadstart", reset);
  video.loop = !original;
}

function connect() {
  const port = browser.runtime.connectNative("cinemaDownload");
  port.onMessage.addListener(({request, action = "source"}) => {
    if (action === "loopState" || action === "toggleLoop") {
      const video = fullscreenVideo();
      if (!video || video.srcObject || !Number.isFinite(video.duration) || video.duration <= 0) return;
      if (action === "toggleLoop") toggleLoop(video);
      port.postMessage({request, loop: video.loop});
      return;
    }
    if (action !== "source") return;
    const source = resolveVideo();
    if (source) port.postMessage({request, source});
  });
}
connect();
window.addEventListener("pageshow", e => { if (e.persisted) connect(); });
