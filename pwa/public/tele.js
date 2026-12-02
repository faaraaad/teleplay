const { TelegramClient, Api, StringSession } = TG;
// state: idle | connecting | phone | code | password | ready | offline
const T = { client: null, state: "idle", err: "", me: null, chats: [], ents: new Map(), loading: false, resolve: null, onChange: () => {} };
const setT = (state, err = "") => { T.state = state; T.err = err; T.onChange(); };
const ask = (state) => new Promise((res) => { T.resolve = res; setT(state); });
T.submit = (v) => { const r = T.resolve; T.resolve = null; T.err = ""; r?.(v); };

// The Telegram app credentials live in the Cloudflare worker; fetched once, then cached on the device.
const CFG_TOKEN = "9d3b1ab6fddfcea8a56def29944b9c2483ec9a47c50a9bc9"; // shortcut: shared token only stops casual scraping, rotate TG_TOKEN if it leaks
async function getConfig() {
  try { const c = JSON.parse(localStorage.tgcfg || "null"); if (c?.apiId && c?.apiHash) return c; } catch {}
  try {
    const r = await fetch("/api/tg-config", { headers: { "X-TP-Token": CFG_TOKEN } });
    if (!r.ok) throw new Error(r.status);
    const c = await r.json(); localStorage.tgcfg = JSON.stringify(c); return c;
  } catch { return null; }
}
async function startTele() {
  const cfg = await getConfig(); const { apiId, apiHash } = cfg || {};
  setT("connecting");
  if (!apiId || !apiHash) return setT("offline", "Can't reach the TelePlay server to get Telegram access.");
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
async function teleReset() {
  localStorage.removeItem("session"); T.resolve = null; T.me = null; T.chats = [];
  startTele();
}
async function teleLogout() {
  try { await T.client.invoke(new Api.auth.LogOut()); } catch {}
  await teleReset();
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

// Joins a public @name / t.me/name or a private invite link (t.me/+hash, t.me/joinchat/hash).
async function joinChat(input) {
  const raw = input.trim();
  const inv = raw.match(/(?:t(?:elegram)?\.me\/\+|joinchat\/|^\+)([\w-]{10,})/i);
  const v = raw.replace(/^https?:\/\//i, "").replace(/^(www\.)?(t|telegram)\.me\//i, "").replace(/^@/, "").split(/[/?#]/)[0];
  if (!v) throw new Error("Enter a channel or group name or link");
  if (T.state !== "ready") throw new Error("Sign in to Telegram first");
  let title;
  try {
    if (inv) { const r = await T.client.invoke(new Api.messages.ImportChatInvite({ hash: inv[1] })); title = r.chats?.[0]?.title; }
    else { const e = await T.client.getEntity(v); await T.client.invoke(new Api.channels.JoinChannel({ channel: e })); title = e.title; }
  } catch (e) {
    const m = e.errorMessage || e.message;
    if (m === "USER_ALREADY_PARTICIPANT") throw new Error("You are already a member");
    throw new Error({ INVITE_HASH_EXPIRED: "This invite link has expired", INVITE_HASH_INVALID: "This invite link is not valid", USERNAME_NOT_OCCUPIED: "No channel or group with that name", USERNAME_INVALID: "That is not a valid name", CHANNELS_TOO_MUCH: "You have joined too many channels", USER_BANNED_IN_CHANNEL: "You are banned from this chat" }[m] || m);
  }
  await loadChats();
  return title || v;
}
