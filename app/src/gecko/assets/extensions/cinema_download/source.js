// Resolve only on a native request, in the document owning the fullscreen video.
function fullscreenVideo(includeEnded = false) {
  let root = document.fullscreenElement;
  while (root?.shadowRoot?.fullscreenElement) root = root.shadowRoot.fullscreenElement;
  if (!root || root.matches("iframe,frame")) return null;
  const videos = [];
  function collect(node) {
    if (node.matches?.("video")) videos.push(node);
    else {
      videos.push(...node.querySelectorAll("video"));
      if (node.shadowRoot) collect(node.shadowRoot);
      for (const child of node.querySelectorAll("*")) {
        if (child.shadowRoot) collect(child.shadowRoot);
      }
    }
  }
  collect(root);
  const area = v => v.clientWidth * v.clientHeight;
  return videos.filter(v => v.readyState && area(v) > 0 && (includeEnded || !v.ended))
    .sort((a, b) => Number(a.paused) - Number(b.paused) || area(b) - area(a))[0];
}

function resolveVideo() {
  const video = fullscreenVideo(true);
  if (!video || video.mediaKeys || video.srcObject) return null;
  const https = value => {
    try {
      const url = new URL(value);
      if (url.protocol !== "https:" || url.username || url.password) return null;
      url.hash = "";
      return url.href.length <= 8192 ? url.href : null;
    } catch { return null; }
  };
  const direct = https(video.currentSrc || video.src);
  if (direct) return direct;
  if (!video.currentSrc?.startsWith("blob:")) return null;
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

let channel;
let retry;
let failures = 0;

function connect() {
  if (channel) return;
  clearTimeout(retry);
  const port = browser.runtime.connectNative("cinemaDownload");
  channel = port;
  port.onDisconnect.addListener(() => {
    if (channel !== port) return;
    channel = null;
    if (!document.hidden && failures < 5) retry = setTimeout(connect, 250 * 2 ** failures++);
  });
  port.onMessage.addListener(({request, action = "source"}) => {
    failures = 0;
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
function resume() {
  failures = 0;
  if (!document.hidden) connect();
}

window.addEventListener("pagehide", () => {
  clearTimeout(retry);
  const previous = channel;
  channel = null;
  previous?.disconnect();
});
window.addEventListener("pageshow", resume);
document.addEventListener("visibilitychange", resume);
document.addEventListener("fullscreenchange", resume);
