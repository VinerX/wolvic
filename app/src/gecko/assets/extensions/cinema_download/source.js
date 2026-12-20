// Resolve only on a native request, in the document owning the fullscreen video.
function resolveVideo() {
  const root = document.fullscreenElement;
  if (!root || root.matches("iframe,frame")) return null;
  const videos = root.matches("video") ? [root] : Array.from(root.querySelectorAll("video"));
  const area = v => v.clientWidth * v.clientHeight;
  const video = videos.filter(v => v.readyState && area(v) > 0 && !v.ended)
    .sort((a, b) => Number(a.paused) - Number(b.paused) || area(b) - area(a))[0];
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

function connect() {
  const port = browser.runtime.connectNative("cinemaDownload");
  port.onMessage.addListener(({request}) => {
    const source = resolveVideo();
    if (source) port.postMessage({request, source});
  });
}
connect();
window.addEventListener("pageshow", e => { if (e.persisted) connect(); });
