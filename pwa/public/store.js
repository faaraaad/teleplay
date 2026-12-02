// Same tables and column names as the Android app's Room database, so backups are interchangeable.
const ART = new Map(), PHOTO = new Map(); // object URLs of cached artwork / chat photos
const DEF = { prefetchCount: 1, themeMode: "DARK", playbackSpeed: 1, apiId: 0, apiHash: "" };
const S = { tracks: [], playlists: [], plt: [], synced: [], settings: { ...DEF } };
const STORES = { tracks: "id", playlists: "id", plt: ["playlistId", "trackId"], synced: "chatId", blobs: "k", kv: "k" };
let _db;

const idb = () => _db ||= new Promise((res, rej) => {
  const r = indexedDB.open("teleplay", 1);
  r.onupgradeneeded = () => {
    for (const [n, k] of Object.entries(STORES)) r.result.createObjectStore(n, { keyPath: k, autoIncrement: n === "tracks" || n === "playlists" });
  };
  r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error);
});
const req = (r) => new Promise((res, rej) => { r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error); });
const st = async (n, m = "readonly") => (await idb()).transaction(n, m).objectStore(n);
const dbAll = async (n) => req((await st(n)).getAll());
const dbGet = async (n, k) => req((await st(n)).get(k));
const dbPut = async (n, v) => req((await st(n, "readwrite")).put(v));
const dbDel = async (n, k) => req((await st(n, "readwrite")).delete(k));
const dbClear = async (n) => req((await st(n, "readwrite")).clear());

async function loadStore() {
  for (const n of ["tracks", "playlists", "plt", "synced"]) S[n] = await dbAll(n);
  S.settings = { ...DEF, ...((await dbGet("kv", "settings"))?.v || {}) };
}
async function loadImages() {
  const os = await st("blobs");
  for (const [m, p] of [[ART, "i"], [PHOTO, "p"]]) for (const r of await req(os.getAll(IDBKeyRange.bound(p, p + "\uffff")))) m.set(p === "i" ? +r.k.slice(1) : r.k.slice(1), URL.createObjectURL(r.blob));
}
const saveSettings = (p) => { Object.assign(S.settings, p); return dbPut("kv", { k: "settings", v: S.settings }); };

// --- tracks
const keyOf = (t) => t.chatId + ":" + t.messageId;
const trackById = (id) => S.tracks.find((t) => t.id === id);
const trackByKey = (k) => S.tracks.find((t) => t.source === "TELEGRAM" && keyOf(t) === k);
async function addTrack(t) {
  const row = { id: undefined, telegramUniqueId: null, telegramRemoteId: null, telegramFileId: 0, chatId: 0, chatTitle: "", messageId: 0, artist: "", fileName: "", mimeType: "audio/mpeg", durationSec: 0, fileSize: 0, source: "TELEGRAM", downloadStatus: "STREAM_ONLY", localUri: null, artworkPath: null, isFavorite: false, note: "", noteUpdatedAt: 0, addedAt: Date.now(), lastPlayedAt: 0, playCount: 0, ...t };
  if (row.id === undefined) delete row.id;
  row.id = await dbPut("tracks", row);
  S.tracks.push(row);
  return row;
}
const saveTrack = (t) => dbPut("tracks", t);
async function deleteTrack(t) {
  const refs = S.plt.filter((x) => x.trackId === t.id);
  S.tracks = S.tracks.filter((x) => x.id !== t.id);
  S.plt = S.plt.filter((x) => x.trackId !== t.id);
  await dbDel("tracks", t.id); await dbDel("blobs", "a" + t.id); await dbDel("blobs", "i" + t.id);
  for (const x of refs) await dbDel("plt", [x.playlistId, x.trackId]);
  ART.delete(t.id);
}

// --- playlists
const plTracks = (pid) => S.plt.filter((x) => x.playlistId === pid).sort((a, b) => a.position - b.position || a.addedAt - b.addedAt).map((x) => trackById(x.trackId)).filter(Boolean);
async function createPlaylist(name) {
  const p = { name, createdAt: Date.now() }; p.id = await dbPut("playlists", p); S.playlists.push(p); return p;
}
async function addToPlaylist(pid, tid) {
  if (S.plt.some((x) => x.playlistId === pid && x.trackId === tid)) return false;
  const pos = Math.max(-1, ...S.plt.filter((x) => x.playlistId === pid).map((x) => x.position)) + 1;
  const x = { playlistId: pid, trackId: tid, position: pos, addedAt: Date.now() };
  S.plt.push(x); await dbPut("plt", x); return true;
}
async function removeFromPlaylist(pid, tid) {
  S.plt = S.plt.filter((x) => !(x.playlistId === pid && x.trackId === tid)); await dbDel("plt", [pid, tid]);
}
async function reorderPlaylist(pid, ids) {
  for (const [i, tid] of ids.entries()) { const x = S.plt.find((r) => r.playlistId === pid && r.trackId === tid); if (x && x.position !== i) { x.position = i; await dbPut("plt", x); } }
}
async function deletePlaylist(pid) {
  S.playlists = S.playlists.filter((p) => p.id !== pid); await dbDel("playlists", pid);
  for (const x of S.plt.filter((x) => x.playlistId === pid)) await dbDel("plt", [pid, x.trackId]);
  S.plt = S.plt.filter((x) => x.playlistId !== pid);
}
const renamePlaylist = (p, name) => { p.name = name; return dbPut("playlists", p); };
const putSynced = async (c) => { S.synced = [...S.synced.filter((x) => x.chatId !== c.chatId), c]; await dbPut("synced", c); };

// --- search (Arabic and Persian keyboards type different code points for the same letters)
const norm = (s) => String(s || "").toLowerCase().replace(/ي/g, "ی").replace(/ك/g, "ک");
const matchesQuery = (q, ...f) => { const h = f.map(norm).join("\n"); return norm(q).split(/\s+/).every((w) => h.includes(w)); };
const trackMatches = (t, q) => matchesQuery(q, t.displayName, t.title, t.artist, t.fileName, t.chatTitle, t.note);

// --- backup: same encrypted file format as the Android app (TPBK1 + salt + iv + AES-256-GCM)
const MAGIC = new TextEncoder().encode("TPBK1");
async function aesKey(pw, salt) {
  const base = await crypto.subtle.importKey("raw", new TextEncoder().encode(pw), "PBKDF2", false, ["deriveKey"]);
  return crypto.subtle.deriveKey({ name: "PBKDF2", salt, iterations: 210000, hash: "SHA-256" }, base, { name: "AES-GCM", length: 256 }, false, ["encrypt", "decrypt"]);
}
async function exportBackup(pw) {
  const row = (t) => Object.fromEntries(Object.entries(t).filter(([, v]) => v !== null && v !== undefined).map(([k, v]) => [k, typeof v === "boolean" ? +v : v]));
  const data = { version: 1, settings: {}, tables: { tracks: S.tracks.map((t) => row({ ...t, localUri: null, artworkPath: null, downloadStatus: t.source === "LOCAL" ? t.downloadStatus : "STREAM_ONLY" })), playlists: S.playlists, playlist_tracks: S.plt, synced_channels: S.synced } };
  if (S.settings.apiId) Object.assign(data.settings, { api_id: S.settings.apiId, api_hash: S.settings.apiHash });
  if (localStorage.session) data.webSession = localStorage.session;
  const salt = crypto.getRandomValues(new Uint8Array(16)), iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv, additionalData: MAGIC }, await aesKey(pw, salt), new TextEncoder().encode(JSON.stringify(data))));
  return new Blob([MAGIC, salt, iv, ct]);
}
async function importBackup(buf, pw) {
  const d = new Uint8Array(buf), n = MAGIC.length;
  if (d.length <= n + 28 || !MAGIC.every((b, i) => d[i] === b)) throw new Error("This is not a TelePlay backup file.");
  let plain;
  try { plain = await crypto.subtle.decrypt({ name: "AES-GCM", iv: d.slice(n + 16, n + 28), additionalData: MAGIC }, await aesKey(pw, d.slice(n, n + 16)), d.slice(n + 28)); }
  catch { throw new Error("Wrong password, or the file is damaged."); }
  const b = JSON.parse(new TextDecoder().decode(plain));
  if (b.version !== 1) throw new Error("This backup comes from a different app version.");
  const T = b.tables;
  for (const n of ["tracks", "playlists", "plt", "synced", "blobs"]) await dbClear(n);
  const fix = (t) => ({ ...t, isFavorite: !!t.isFavorite, telegramFileId: 0, localUri: null, artworkPath: null, downloadStatus: "STREAM_ONLY" });
  // Device files do not exist here, so local tracks of an Android backup are dropped.
  const tracks = T.tracks.filter((t) => t.source !== "LOCAL").map(fix);
  for (const t of tracks) await dbPut("tracks", t);
  const ids = new Set(tracks.map((t) => t.id));
  for (const p of T.playlists) await dbPut("playlists", p);
  for (const x of T.playlist_tracks.filter((x) => ids.has(x.trackId))) await dbPut("plt", x);
  for (const c of T.synced_channels) await dbPut("synced", c);
  if (b.settings?.api_id > 0 && b.settings.api_hash) await saveSettings({ apiId: b.settings.api_id, apiHash: b.settings.api_hash });
  if (b.webSession) localStorage.session = b.webSession;
  await loadStore();
}
