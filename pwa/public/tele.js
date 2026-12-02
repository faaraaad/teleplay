const { TelegramClient, Api, StringSession } = TG;
// state: idle | api | connecting | phone | code | password | ready | offline
const T = { client: null, state: "idle", err: "", me: null, chats: [], ents: new Map(), loading: false, resolve: null, onChange: () => {} };
const setT = (state, err = "") => { T.state = state; T.err = err; T.onChange(); };
const ask = (state) => new Promise((res) => { T.resolve = res; setT(state); });
T.submit = (v) => { const r = T.resolve; T.resolve = null; T.err = ""; r?.(v); };

async function startTele() {
  const { apiId, apiHash } = S.settings;
  if (!apiId || !apiHash) return setT("api");
  setT("connecting");
  try { await T.client?.disconnect(); } catch {}
  const client = (T.client = new TelegramClient(new StringSession(localStorage.session || ""), +apiId, apiHash, { connectionRetries: 5, useWSS: true, deviceModel: "TelePlay Web", appVersion: "1.0" }));
  try {
    await client.start({
      phoneNumber: () => ask("phone"), phoneCode: () => ask("code"), password: () => ask("password"),
      onError: (e) => { setT(T.state, e.errorMessage || e.message); return false; },
    });
  } catch (e) {
    if (T.client !== client) return; // superseded by a restart
    return setT(localStorage.session ? "offline" : "phone", e.message);
  }
  if (T.client !== client) return;
  localStorage.session = client.session.save();
  T.me = await client.getMe();
  setT("ready");
  loadChats();
}
async function teleReset(clearApi) {
  if (clearApi) await saveSettings({ apiId: 0, apiHash: "" });
  localStorage.removeItem("session"); T.resolve = null; T.me = null; T.chats = [];
  startTele();
}
async function teleLogout() {
  try { await T.client.invoke(new Api.auth.LogOut()); } catch {}
  await teleReset(false);
}

async function loadChats() {
  T.loading = true; T.onChange();
  try {
    const ds = await T.client.getDialogs({ limit: 400 });
    T.chats = ds.filter((d) => d.isChannel || d.isGroup).map((d) => {
      const id = String(d.id), e = d.entity;
      T.ents.set(id, e);
      return { chatId: id, title: d.title || "", kind: e.className === "Chat" ? "BASIC_GROUP" : e.megagroup ? "SUPERGROUP" : "CHANNEL", e };
    });
  } catch (e) { T.err = e.message; }
  T.loading = false; T.onChange();
  for (const c of T.chats) { // chat photos, cached in IndexedDB
    if (PHOTO.has(c.chatId)) continue;
    try {
      const b = await T.client.downloadProfilePhoto(c.e, { isBig: false });
      if (b?.length) { const blob = new Blob([b], { type: "image/jpeg" }); await dbPut("blobs", { k: "p" + c.chatId, blob }); PHOTO.set(c.chatId, URL.createObjectURL(blob)); document.querySelectorAll(`[data-photo="${c.chatId}"]`).forEach((el) => (el.innerHTML = `<img src="${PHOTO.get(c.chatId)}">`)); }
    } catch {}
  }
}

const audioOf = (m, chat) => {
  const d = m.document; if (!d) return null;
  const a = d.attributes.find((x) => x instanceof Api.DocumentAttributeAudio);
  const f = d.attributes.find((x) => x instanceof Api.DocumentAttributeFilename)?.fileName || "";
  const title = a?.title || f.replace(/\.[^.]+$/, "") || "Audio", artist = a?.performer || "";
  return { chatId: chat.chatId, chatTitle: chat.title, messageId: m.id, uniqueId: String(d.id), displayName: f || [artist, title].filter(Boolean).join(" - ") || "Audio", title, artist, fileName: f, mimeType: d.mimeType || "audio/mpeg", durationSec: a?.duration || 0, fileSize: Number(d.size) || 0 };
};
async function scanChat(chat, onCount, minId = 0) {
  const out = [];
  for await (const m of T.client.iterMessages(T.ents.get(chat.chatId), { filter: new Api.InputMessagesFilterMusic(), limit: 100000, minId })) {
    const a = audioOf(m, chat); if (a) { out.push(a); onCount?.(out.length); }
  }
  return out.map((a) => ({ ...a, alreadyInLibrary: !!trackByKey(keyOf(a)) }));
}
async function getMessage(t) {
  if (T.state !== "ready" && !T.ents.size) throw new Error("Not connected to Telegram");
  if (!T.ents.has(t.chatId)) await loadChats();
  const e = T.ents.get(t.chatId); if (!e) throw new Error("You no longer have access to this chat");
  const [m] = await T.client.getMessages(e, { ids: [t.messageId] });
  if (!m?.document) throw new Error("The song was deleted from Telegram");
  return m;
}
const inflight = new Map();
function fetchAudio(t, onProgress) {
  if (!inflight.has(t.id)) inflight.set(t.id, (async () => {
    const m = await getMessage(t);
    const buf = await T.client.downloadMedia(m, { progressCallback: (d, tot) => onProgress?.(Number(d) / Number(tot) || 0) });
    return new Blob([buf], { type: t.mimeType || "audio/mpeg" });
  })().finally(() => inflight.delete(t.id)));
  return inflight.get(t.id);
}
async function fetchArt(t) {
  if (ART.has(t.id) || t.source !== "TELEGRAM" || T.state !== "ready") return;
  try {
    const m = await getMessage(t);
    const b = await T.client.downloadMedia(m, { thumb: 0 });
    if (!b?.length) return;
    const blob = new Blob([b], { type: "image/jpeg" });
    await dbPut("blobs", { k: "i" + t.id, blob }); ART.set(t.id, URL.createObjectURL(blob));
    t.artworkPath = "idb"; await saveTrack(t); window.render?.();
  } catch {}
}
