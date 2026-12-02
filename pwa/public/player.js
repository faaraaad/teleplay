const au = document.getElementById("au");
const P = { queue: [], order: [], cur: -1, shuffle: false, repeat: "OFF", speed: 1, sleepEnd: 0, playing: false, loadPct: null, ui: () => {}, tick: () => {} };
const DL = new Map(); // trackId -> progress 0..1 while downloading for offline use
const MEM = new Map(); // small in-memory cache of streamed songs, so skipping back does not download again
let srcUrl = null, token = 0, sleepTimer = 0;

const curTrack = () => trackById(P.queue[P.cur]);
const qTracks = () => P.queue.map(trackById).filter(Boolean);
function buildOrder() {
  P.order = P.queue.map((_, i) => i);
  if (P.shuffle) {
    const rest = P.order.filter((i) => i !== P.cur);
    for (let i = rest.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [rest[i], rest[j]] = [rest[j], rest[i]]; }
    P.order = P.cur >= 0 ? [P.cur, ...rest] : rest;
  }
}
const ordPos = () => P.order.indexOf(P.cur);
const nextIdx = (manual) => {
  const p = ordPos() + 1;
  if (p < P.order.length) return P.order[p];
  return P.repeat === "ALL" || (manual && P.repeat === "ONE") ? P.order[0] : -1;
};

async function blobFor(t, onPct) {
  if (t.source === "LOCAL" || t.downloadStatus === "DOWNLOADED") { const r = await dbGet("blobs", "a" + t.id); if (r) return r.blob; }
  if (MEM.has(t.id)) return MEM.get(t.id);
  const b = await fetchAudio(t, onPct);
  MEM.set(t.id, b);
  while (MEM.size > 6) MEM.delete(MEM.keys().next().value);
  return b;
}

async function playIndex(i) {
  const t = trackById(P.queue[i]); if (!t) return;
  const my = ++token;
  P.cur = i; P.loadPct = 0; P.ui();
  try {
    const blob = await blobFor(t, (p) => { if (my === token) { P.loadPct = p; P.tick(); } });
    if (my !== token) return;
    if (srcUrl) URL.revokeObjectURL(srcUrl);
    au.src = srcUrl = URL.createObjectURL(blob);
    au.playbackRate = P.speed;
    P.loadPct = null;
    await au.play();
  } catch (e) {
    if (my !== token) return;
    P.loadPct = null; toast(e.name === "NotAllowedError" ? "Tap play to start" : e.message || "Cannot play this song");
    P.ui(); return;
  }
  t.lastPlayedAt = Date.now(); t.playCount++; saveTrack(t);
  setMedia(t); P.ui();
  fetchArt(t);
  // prefetch the songs after this one
  let p = ordPos();
  for (let n = 0; n < S.settings.prefetchCount; n++) {
    const nt = trackById(P.queue[P.order[++p]]);
    if (nt && T.state === "ready" && nt.source === "TELEGRAM" && nt.downloadStatus !== "DOWNLOADED") blobFor(nt).catch(() => {});
  }
}
function playTracks(list, idx = 0) {
  P.queue = list.map((t) => t.id); P.cur = idx; buildOrder(); playIndex(idx);
}
function addToQueue(t) {
  if (curTrack()?.id === t.id) return false;
  if (P.cur < 0) { playTracks([t]); return true; }
  const c = curTrack().id; P.queue = P.queue.filter((x) => x !== t.id);
  P.cur = P.queue.indexOf(c); P.queue.splice(P.cur + 1, 0, t.id); buildOrder(); P.ui(); return true;
}
function moveQueue(from, to) {
  const c = P.queue[P.cur]; const [x] = P.queue.splice(from, 1); P.queue.splice(to, 0, x);
  P.cur = P.queue.indexOf(c); buildOrder(); P.ui();
}
function removeFromQueue(i) {
  if (i === P.cur) { const n = nextIdx(true); P.queue.splice(i, 1); if (!P.queue.length) return clearQueue(); P.cur = Math.min(n > i ? n - 1 : n < 0 ? i : n, P.queue.length - 1); buildOrder(); return playIndex(P.cur); }
  const c = P.queue[P.cur]; P.queue.splice(i, 1); P.cur = P.queue.indexOf(c); buildOrder(); P.ui();
}
function clearQueue() {
  token++; au.pause(); au.removeAttribute("src"); P.queue = []; P.order = []; P.cur = -1; P.loadPct = null; P.playing = false;
  navigator.mediaSession && (navigator.mediaSession.metadata = null); P.ui();
}
function purgeTrack(id) { // a song left the library
  const c = P.queue[P.cur];
  if (!P.queue.includes(id)) return;
  if (c === id) return removeFromQueue(P.cur);
  P.queue = P.queue.filter((x) => x !== id); P.cur = P.queue.indexOf(c); buildOrder();
}
const togglePlay = () => { if (P.cur < 0) return; au.src ? (au.paused ? au.play() : au.pause()) : playIndex(P.cur); };
function skipNext() { const n = nextIdx(true); if (n >= 0) playIndex(n); else if (P.queue.length) { /* end of queue: stay */ au.currentTime = 0; au.pause(); } }
function skipPrev() {
  if (au.currentTime > 3) { au.currentTime = 0; return; }
  const p = ordPos() - 1;
  if (p >= 0) playIndex(P.order[p]); else if (P.repeat === "ALL") playIndex(P.order[P.order.length - 1]); else au.currentTime = 0;
}
const seekTo = (s) => { if (isFinite(s)) au.currentTime = s; };
const toggleShuffle = () => { P.shuffle = !P.shuffle; buildOrder(); P.ui(); };
const cycleRepeat = () => { P.repeat = { OFF: "ALL", ALL: "ONE", ONE: "OFF" }[P.repeat]; P.ui(); };
const setSpeed = (s) => { P.speed = s; au.playbackRate = s; saveSettings({ playbackSpeed: s }); P.ui(); };
function setSleep(min) {
  clearInterval(sleepTimer); P.sleepEnd = min ? Date.now() + min * 60000 : 0;
  if (min) sleepTimer = setInterval(() => { if (Date.now() >= P.sleepEnd) { au.pause(); P.sleepEnd = 0; clearInterval(sleepTimer); P.ui(); } else P.tick(); }, 1000);
  P.ui();
}

au.onplay = au.onpause = () => { P.playing = !au.paused; if (navigator.mediaSession) navigator.mediaSession.playbackState = au.paused ? "paused" : "playing"; P.ui(); };
au.ontimeupdate = () => P.tick();
au.onended = () => { if (P.repeat === "ONE") { au.currentTime = 0; au.play(); } else { const n = nextIdx(false); if (n >= 0) playIndex(n); else { P.playing = false; P.ui(); } } };
au.onerror = () => { if (au.src) toast("Cannot play this song"); };

function setMedia(t) {
  const ms = navigator.mediaSession; if (!ms) return;
  ms.metadata = new MediaMetadata({ title: t.title || t.displayName, artist: t.artist || t.chatTitle || "TelePlay", artwork: ART.has(t.id) ? [{ src: ART.get(t.id), sizes: "300x300" }] : [{ src: "icon-512.png", sizes: "512x512", type: "image/png" }] });
  for (const [a, f] of [["play", () => au.play()], ["pause", () => au.pause()], ["nexttrack", skipNext], ["previoustrack", skipPrev], ["seekto", (d) => seekTo(d.seekTime)]]) try { ms.setActionHandler(a, f); } catch {}
}

// --- offline downloads and device files
let dlChain = Promise.resolve(); // downloads for offline use run one at a time
function downloadTrack(t) {
  if (t.downloadStatus === "DOWNLOADED" || DL.has(t.id)) return;
  DL.set(t.id, 0); t.downloadStatus = "DOWNLOADING"; saveTrack(t); P.ui();
  dlChain = dlChain.then(async () => {
    try {
      const blob = MEM.get(t.id) || await fetchAudio(t, (p) => { DL.set(t.id, p); P.tick(); });
      await dbPut("blobs", { k: "a" + t.id, blob });
      t.downloadStatus = "DOWNLOADED"; toast("Downloaded: " + tName(t));
    } catch (e) { t.downloadStatus = "STREAM_ONLY"; toast("Download failed: " + e.message); }
    DL.delete(t.id); await saveTrack(t); P.ui();
  });
}
async function removeLocalFile(t) {
  await dbDel("blobs", "a" + t.id); t.downloadStatus = "STREAM_ONLY"; await saveTrack(t); P.ui();
}
async function saveToDevice(t) {
  const r = await dbGet("blobs", "a" + t.id); if (!r) return toast("Download it first");
  const a = document.createElement("a"); a.href = URL.createObjectURL(r.blob); a.download = t.fileName || t.displayName + ".mp3"; a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 60000);
}
async function addLocalFiles(files) {
  let n = 0;
  for (const f of files) {
    if (S.tracks.some((t) => t.source === "LOCAL" && t.fileName === f.name && t.fileSize === f.size)) continue;
    const dur = await new Promise((res) => { const a = new Audio(), u = URL.createObjectURL(f); a.onloadedmetadata = () => { res(Math.round(a.duration) || 0); URL.revokeObjectURL(u); }; a.onerror = () => res(0); a.src = u; });
    const t = await addTrack({ source: "LOCAL", downloadStatus: "DOWNLOADED", displayName: f.name, title: f.name.replace(/\.[^.]+$/, ""), fileName: f.name, mimeType: f.type || "audio/mpeg", fileSize: f.size, durationSec: dur });
    await dbPut("blobs", { k: "a" + t.id, blob: f }); n++;
  }
  return n;
}
