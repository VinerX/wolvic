// Test only DOM metadata and mocked extension messages.
const assert = require("node:assert/strict");
const vm = require("node:vm");
const fs = require("node:fs");
const path = require("node:path");
const js = fs.readFileSync(path.join(__dirname,
  "../../app/src/gecko/assets/extensions/cinema_download/source.js"), "utf8");
const video = {currentSrc: "https://cdn.invalid/movie.mp4", readyState: 3,
  clientWidth: 640, clientHeight: 360};
let onRequest, response;
const root = {matches: () => false, querySelectorAll: () => [video]};
const doc = {fullscreenElement: root};
const entries = [];
const port = {onMessage: {addListener: f => onRequest = f}, postMessage: m => response = m};
vm.runInNewContext(js, {
  browser: {runtime: {connectNative: () => port}}, window: {addEventListener() {}},
  document: doc, location: {href: "https://embed.invalid/watch"}, URL,
  performance: {getEntriesByType: () => entries}
});
function resolve() {
  response = null;
  onRequest({request: 7});
  if (response) assert.equal(response.request, 7);
  return response?.source;
}
assert.equal(response, undefined);
assert.equal(resolve(), video.currentSrc);
video.mediaKeys = {};
assert.equal(resolve(), undefined);
video.mediaKeys = null;
video.currentSrc = "blob:https://embed.invalid/id";
entries.push({name: "https://cdn.invalid/index.m3u8?x=5"});
assert.equal(resolve(), entries[0].name);
entries.push({name: "https://cdn.invalid/audio.mpd"});
assert.equal(resolve(), "https://embed.invalid/watch");
doc.fullscreenElement = {matches: () => true};
assert.equal(resolve(), undefined);
doc.fullscreenElement = null;
assert.equal(resolve(), undefined);
const events = new Map();
video.addEventListener = (name, fn) => events.set(name, fn);
video.removeEventListener = name => events.delete(name);
video.loop = false;
video.duration = 90;
function loop(action = "toggleLoop") {
  response = undefined;
  onRequest({request: 8, action});
  if (response) {
    assert.equal(response.request, 8);
    assert.deepEqual(Object.keys(response).sort(), ["loop", "request"]);
  }
  return response?.loop;
}
assert.equal(loop(), undefined);
doc.fullscreenElement = {matches: () => true};
assert.equal(loop(), undefined);
doc.fullscreenElement = root;
assert.equal(loop("loopState"), false);
assert.equal(loop(), true);
assert.equal(loop("loopState"), true);
assert.equal(resolve(), "https://embed.invalid/watch");
assert.equal(loop(), false);
assert.equal(events.size, 0);
assert.equal(loop(), true);
events.get("emptied")();
assert.equal(video.loop, false);
assert.equal(events.size, 0);
video.loop = true;
assert.equal(loop(), false);
events.get("loadstart")();
assert.equal(video.loop, true);
video.duration = Infinity;
assert.equal(loop(), undefined);
assert.equal(video.loop, true);
console.log("Fullscreen metadata and loop checks passed");
