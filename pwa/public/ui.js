// ---------- helpers
const $ = (s, r = document) => r.querySelector(s);
const ic = (n, c = "") => `<svg viewBox="0 0 24 24" class="${c}">${ICONS[n] || ""}</svg>`;
const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const fmtDur = (s) => { s = Math.max(0, Math.floor(s || 0)); const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), r = String(s % 60).padStart(2, "0"); return h ? `${h}:${String(m).padStart(2, "0")}:${r}` : `${m}:${r}`; };
const fmtSize = (b) => !b ? "" : b >= 1048576 ? (b / 1048576).toFixed(1) + " MB" : b >= 1024 ? Math.round(b / 1024) + " KB" : b + " B";
let toastT;
function toast(m) { let e = $("#toast"); if (!e) { e = document.createElement("div"); e.id = "toast"; document.body.append(e); } e.textContent = m; e.style.display = "block"; clearTimeout(toastT); toastT = setTimeout(() => (e.style.display = "none"), 2500); }
const GRAD = [["#23293A", "#10131C"], ["#2C2338", "#14101B"], ["#1D3232", "#0E191A"], ["#362420", "#181110"], ["#1E2D3D", "#0E151E"], ["#332128", "#171014"]];
const hash = (s) => { let h = 0; for (const c of String(s)) h = (Math.imul(31, h) + c.charCodeAt(0)) | 0; return Math.abs(h); };
function art(t, size = 50, r = 10, extra = "") {
  const g = GRAD[hash(t.displayName) % GRAD.length], u = ART.get(t.id);
  return `<div class="art" style="width:${size}px;height:${size}px;border-radius:${r}px;background:linear-gradient(135deg,${g[0]},${g[1]})">${ic("music_note")}${u ? `<img src="${u}">` : ""}${extra}</div>`;
}
const onDevice = (t) => t.source === "LOCAL" || t.downloadStatus === "DOWNLOADED";
const badge = (t) => !onDevice(t) && (t.downloadStatus === "DOWNLOADING" || DL.has(t.id)) ? `<i class="ring" title="Downloading"></i>` : onDevice(t) ? ic("download_done", "ok") : ic("cloud_queue");
const tName = (t) => t.title || t.displayName;
const tSub = (t) => t.artist || t.chatTitle || "TelePlay";

// ---------- state
const U = { tab: "library", q: "", filter: "ALL", chan: null, sort: "RECENT", pd: null, pdQ: null, notesQ: null, settings: false, np: false, queue: false, queueQ: null, chat: null, chatQ: null, tgQ: null, scan: null, picker: null, status: null, working: null };
const CTX = {}, H = {}, DROP = {};
let mfn = [];

// ---------- modal / menu (kept outside the render cycle so typed text survives)
function modal(html, sheet) { $("#modal").innerHTML = `<div class="scrim ${sheet ? "sheet" : ""}" data-a="scrim"><div class="dlg">${html}</div></div>`; }
function closeModal() { $("#modal").innerHTML = ""; mfn = []; }
function dialog(title, body, actions = [{ l: "Close" }]) {
  mfn = actions;
  modal(`<h3>${esc(title)}</h3>${body}<div class="acts">${actions.map((a, i) => `<button class="btn tx ${a.cls || ""}" data-a="mb" data-i="${i}">${esc(a.l)}</button>`).join("")}</div>`);
}
const confirmDlg = (title, msg, label, fn) => dialog(title, `<p>${esc(msg)}</p>`, [{ l: "Cancel" }, { l: label, cls: "err", fn }]);
function menu(btn, items) {
  closeMenu();
  const r = btn.getBoundingClientRect(), m = document.createElement("div");
  m.className = "menu"; m.id = "menu"; mfn = items;
  m.innerHTML = items.map((it, i) => `<button class="${it.d ? "d" : ""}" data-a="mi" data-i="${i}">${ic(it.i)}${esc(it.l)}</button>`).join("");
  document.body.append(m);
  m.style.top = Math.min(r.bottom, innerHeight - m.offsetHeight - 8) + "px"; m.style.right = Math.max(8, innerWidth - r.right) + "px";
}
const closeMenu = () => $("#menu")?.remove();

// ---------- track list pieces
function trackRow(t, ctx, i, o = {}) {
  const cur = curTrack()?.id === t.id;
  return `<div class="track ${cur ? "cur" : ""}" data-a="playctx" data-c="${ctx}" data-i="${i}" ${o.drag ? 'data-r="1"' : ""}>
    ${art(t, 50, 10, cur ? `<div class="eq">${ic("play_arrow")}</div>` : "")}
    <div class="tx"><div class="t1">${esc(tName(t))}</div><div class="t2" data-dl="${t.id}">${badge(t)}<span>${esc(o.sub ?? libSub(t))}</span></div></div>
    ${o.trail || ""}</div>`;
}
const libSub = (t) => [t.artist, t.chatTitle, t.durationSec > 0 ? fmtDur(t.durationSec) : ""].filter(Boolean).join(" · ") || (t.source === "LOCAL" ? "Device" : "Telegram");
const ib = (icon, a, extra = "", cls = "") => `<button class="ib ${cls}" data-a="${a}" ${extra} aria-label="${icon}">${ic(icon)}</button>`;
const header = (title, sub, actions = "") => `<div class="hdr"><div><h1>${esc(title)}</h1>${sub ? `<div class="sub">${esc(sub)}</div>` : ""}</div>${actions}</div>`;
const searchBox = (id, v, ph) => `<div class="search">${ic("search")}<input id="${id}" data-in="${id}" value="${esc(v)}" placeholder="${esc(ph)}" autocomplete="off">${v ? `<button class="ib sm" data-a="clr" data-id="${id}">${ic("close")}</button>` : ""}</div>`;
const empty = (icon, title, msg, extra = "") => `<div class="empty"><div class="ci">${ic(icon)}</div><b>${esc(title)}</b><p>${esc(msg)}</p>${extra}</div>`;
const playShuffle = (c) => `<div class="row2" style="margin-bottom:8px"><button class="btn" data-a="playall" data-c="${c}">${ic("play_arrow")}Play</button><button class="btn tn" data-a="shufall" data-c="${c}">${ic("shuffle")}Shuffle</button></div>`;
const noteBtn = (t) => t.note?.trim() ? `<button class="ib sm pri" data-a="note" data-id="${t.id}">${ic("edit_note")}</button>` : "";
const qBtn = (t) => `<button class="ib mu" data-a="enq" data-id="${t.id}">${ic("playlist_add")}</button>`;
const moreBtn = (t, kind = "lib") => `<button class="ib mu sm" data-a="tmenu" data-id="${t.id}" data-k="${kind}">${ic("more_vert")}</button>`;

// ---------- screens: library
const SORTS = { RECENT: "Recently Added", TITLE: "Title A–Z", ARTIST: "Artist A–Z", DURATION: "Duration" };
const FILTERS = { ALL: "All", DOWNLOADED: "Offline", STREAM: "Cloud", LOCAL: "Device" };
function viewLibrary() {
  const ch = [...new Set(S.tracks.map((t) => t.chatTitle).filter(Boolean))].sort();
  let l = S.tracks.filter((t) => {
    const f = U.filter, ok = f === "ALL" || (f === "DOWNLOADED" ? t.downloadStatus === "DOWNLOADED" : f === "STREAM" ? t.source === "TELEGRAM" && t.downloadStatus !== "DOWNLOADED" : t.source === "LOCAL");
    return ok && (!U.chan || t.chatTitle === U.chan) && trackMatches(t, U.q);
  });
  const key = { RECENT: (t) => -t.addedAt, TITLE: (t) => t.title.toLowerCase(), ARTIST: (t) => t.artist.toLowerCase() || "zzz", DURATION: (t) => -t.durationSec }[U.sort];
  l = l.sort((a, b) => (key(a) > key(b) ? 1 : key(a) < key(b) ? -1 : 0));
  CTX.lib = l.map((t) => t.id);
  const body = !l.length
    ? empty("music_note", S.tracks.length ? "Nothing found" : "No music yet", S.tracks.length ? "Try another search or filter." : "Import from Telegram or add audio files from this device.",
        S.tracks.length ? "" : `<div class="row2"><button class="btn" data-a="tab" data-t="telegram">Open Telegram</button><button class="btn ol" data-a="addfiles">Add Files</button></div>`)
    : playShuffle("lib") + l.map((t, i) => trackRow(t, "lib", i, { trail: noteBtn(t) + qBtn(t) + moreBtn(t) })).join("");
  return header("Library", `${S.tracks.length} songs`, ib("sort", "sortmenu") + ib("settings", "settings")) +
    searchBox("q", U.q, "Title, artist, channel, file, note") +
    `<div class="chips">${Object.entries(FILTERS).map(([k, v]) => `<button class="chip ${U.filter === k && !U.chan ? "on" : ""}" data-a="filter" data-k="${k}">${v}</button>`).join("")}${ch.map((c) => `<button class="chip ${U.chan === c ? "on" : ""}" data-a="chan" data-c="${esc(c)}">${esc(c)}</button>`).join("")}</div>` + body;
}
function trackMenu(btn, t, kind) {
  const items = [
    { l: "Add to Playlist", i: "library_add", fn: () => addToPlaylistDlg(t) },
    { l: t.note?.trim() ? "Edit Note" : "Add Note", i: "edit_note", fn: () => noteDlg(t) },
    { l: t.isFavorite ? "Remove from Favorites" : "Favorite", i: t.isFavorite ? "favorite" : "favorite_border", fn: () => toggleFav(t) },
  ];
  if (t.source === "TELEGRAM") items.push(t.downloadStatus !== "DOWNLOADED" ? { l: "Download Offline", i: "cloud_download", fn: () => downloadTrack(t) } : { l: "Remove local file", i: "delete_outline", fn: () => removeLocalFile(t) });
  if (onDevice(t)) items.push({ l: "Save file", i: "cloud_download", fn: () => saveToDevice(t) });
  if (kind === "pl") items.push({ l: "Remove from playlist", i: "remove_circle_outline", fn: () => removeFromPlaylist(U.pd.id, t.id).then(render) });
  items.push({ l: "Remove from Library", i: "delete_outline", d: 1, fn: () => confirmDlg("Remove from library?", `"${t.displayName}" and its note will be removed.`, "Remove", async () => { purgeTrack(t.id); await deleteTrack(t); render(); }) });
  menu(btn, items);
}
async function toggleFav(t) { t.isFavorite = !t.isFavorite; await saveTrack(t); render(); }
function noteDlg(t) {
  mfn = [];
  modal(`<h3>Song Note</h3><p>${esc(tName(t))}</p><label class="fld"><textarea id="nt" rows="7" placeholder="Write a note, memory, or lyrics…">${esc(t.note)}</textarea></label>
    <div class="acts">${t.note?.trim() ? `<button class="btn tx err" data-a="notedel" data-id="${t.id}">Delete</button>` : ""}<button class="btn tx" data-a="close">Cancel</button><button class="btn tx" data-a="notesave" data-id="${t.id}">Save</button></div>`);
}
function addToPlaylistDlg(t) {
  modal(`<h3>Add to Playlist</h3><p>${esc(t.displayName)}</p><label class="fld"><input id="npn" placeholder="" data-a="" oninput="$('#npc').style.display=this.value.trim()?'flex':'none'"><span>New playlist</span></label>
    <button id="npc" class="btn w" style="display:none;margin-bottom:8px" data-a="plnewadd" data-id="${t.id}">Create &amp; Add</button>
    ${S.playlists.map((p) => `<div class="item" style="padding:10px 6px" data-a="pladd" data-p="${p.id}" data-id="${t.id}"><div class="tx"><div class="t1" style="font-size:15px">${esc(p.name)}</div></div><span class="sub">${S.plt.filter((x) => x.playlistId === p.id).length}</span></div>`).join("")}
    <div class="acts"><button class="btn tx" data-a="close">Close</button></div>`);
}

// ---------- screens: playlists
const collection = (k, id) => k === "fav" ? S.tracks.filter((t) => t.isFavorite).sort((a, b) => b.addedAt - a.addedAt)
  : k === "recent" ? S.tracks.filter((t) => t.lastPlayedAt > 0).sort((a, b) => b.lastPlayedAt - a.lastPlayedAt).slice(0, 50) : plTracks(id);
function viewPlaylists() {
  const row = (icn, title, sub, a, data, menuBtn = "") => `<div class="item" data-a="${a}" ${data}><div class="ico">${ic(icn)}</div><div class="tx"><div class="t1">${esc(title)}</div><div class="sub">${esc(sub)}</div></div>${menuBtn}</div>`;
  const pls = [...S.playlists].sort((a, b) => b.createdAt - a.createdAt);
  return header("Playlists", "", ib("add", "plnew", "", "pri") + ib("settings", "settings")) +
    row("favorite", "Favorites", `${collection("fav").length} songs`, "pd", 'data-k="fav"') + row("history", "Recently Played", `${collection("recent").length} songs`, "pd", 'data-k="recent"') +
    `<div class="pad"></div>` + (pls.length ? pls.map((p) => row("playlist_play", p.name, `${S.plt.filter((x) => x.playlistId === p.id).length} songs`, "pd", `data-k="pl" data-id="${p.id}"`, `<button class="ib mu" data-a="plmenu" data-id="${p.id}">${ic("more_vert")}</button>`)).join("")
      : empty("playlist_play", "No playlists yet", "Group your songs the way you like.", `<button class="btn" data-a="plnew">New playlist</button>`));
}
function pdPage() {
  const { k, id } = U.pd, p = S.playlists.find((x) => x.id === id);
  if (k === "pl" && !p) { U.pd = null; return ""; }
  const title = k === "fav" ? "Favorites" : k === "recent" ? "Recently Played" : p.name;
  let l = collection(k, id); const all = l.length;
  if (U.pdQ) l = l.filter((t) => trackMatches(t, U.pdQ));
  CTX.pd = l.map((t) => t.id);
  const drag = k === "pl" && !U.pdQ;
  const body = !l.length ? (all ? empty("search", "Nothing found", "Try another search.") : empty("playlist_play", "No tracks yet", k === "fav" ? "Songs you favorite appear here." : k === "recent" ? "Songs you play appear here." : "Pick songs from your library.", k === "pl" ? `<button class="btn" data-a="pick">Add songs</button>` : ""))
    : playShuffle("pd") + `<div data-drop="pd">${l.map((t, i) => trackRow(t, "pd", i, { drag, sub: tSub(t), trail: noteBtn(t) + qBtn(t) + (k === "pl" ? `<button class="ib mu sm" data-a="plrm" data-id="${t.id}">${ic("remove_circle_outline")}</button>` : "") + (drag ? `<span class="ib drag sm">${ic("more_vert")}</span>` : "") })).join("")}</div>`;
  return `<div class="page" id="pd"><div class="top">${ib("arrow_back", "pdback")}<div><h2 class="hd2">${esc(title)}</h2><div class="sub">${all} songs</div></div>${k === "pl" ? ib("add", "pick") : ""}${ib(U.pdQ == null ? "search" : "close", "pdsearch")}</div>
    <div class="body" data-sc="pd">${U.pdQ != null ? searchBox("pdq", U.pdQ, "Title, artist, channel, file, note") : ""}${body}</div></div>`;
}
DROP.pd = async (from, to) => { const ids = CTX.pd.slice(); const [x] = ids.splice(from, 1); ids.splice(to, 0, x); await reorderPlaylist(U.pd.id, ids); render(); };

function songPicker(title, initial, onDone) {
  U.picker = { title, sel: new Set(initial), q: "", onDone }; render();
}
function pickerPage() {
  const K = U.picker, shown = S.tracks.filter((t) => trackMatches(t, K.q)).sort((a, b) => b.addedAt - a.addedAt);
  CTX.pk = shown.map((t) => t.id);
  const all = shown.length && shown.every((t) => K.sel.has(t.id));
  return `<div class="page" style="z-index:35"><div class="top">${ib("arrow_back", "pkclose")}<div><h2 class="hd2">${esc(K.title)}</h2><div class="sub">${K.sel.size} selected</div></div><button class="btn tx" data-a="pkdone">Done</button></div>
    <div class="body" data-sc="pk" style="padding-top:0">${searchBox("pkq", K.q, "Title, artist, channel, file, note")}<div class="chips"><button class="chip ${all ? "on" : ""}" data-a="pkall">Select all (${shown.length})</button></div>
    ${shown.map((t) => `<div class="track" data-a="pktog" data-id="${t.id}"><input type="checkbox" class="chk" ${K.sel.has(t.id) ? "checked" : ""} style="pointer-events:none">${art(t, 42, 8)}<div class="tx"><div class="t1">${esc(tName(t))}</div><div class="t2"><span>${esc(tSub(t))}</span></div></div></div>`).join("") || empty("music_note", "No songs", "Your library is empty.")}</div></div>`;
}
function playlistNameDlg(p) {
  modal(`<h3>${p ? "Rename Playlist" : "New Playlist"}</h3><label class="fld"><input id="pln" value="${esc(p?.name || "")}" autocomplete="off"><span>Name</span></label>
    <div class="acts">${p ? "" : `<button class="btn tx" data-a="plchoose">Choose songs</button>`}<button class="btn tx" data-a="close">Cancel</button>${p ? `<button class="btn tx" data-a="plrename" data-id="${p.id}">Save</button>` : `<button class="btn tx" data-a="plcreate">Create</button>`}</div>`);
  setTimeout(() => $("#pln")?.focus(), 50);
}

// ---------- screens: notes
function viewNotes() {
  const l = S.tracks.filter((t) => t.note?.trim() && trackMatches(t, U.notesQ || "")).sort((a, b) => b.noteUpdatedAt - a.noteUpdatedAt || b.addedAt - a.addedAt);
  CTX.notes = l.map((t) => t.id);
  return header("Notes", "", ib(U.notesQ == null ? "search" : "close", "notessearch")) + (U.notesQ != null ? searchBox("nq", U.notesQ, "Search notes or songs") : "") +
    (l.length ? l.map((t, i) => `<div class="track" data-a="note" data-id="${t.id}">${art(t, 50, 10)}<div class="tx"><div class="t1">${esc(tName(t))}</div><div class="t2"><span>${esc(tSub(t))}</span></div><div class="note">${esc(t.note)}</div></div><button class="ib mu" data-a="playctx" data-c="notes" data-i="${i}">${ic("play_arrow")}</button></div>`).join("")
      : empty("edit_note", U.notesQ ? "Nothing found" : "No notes yet", U.notesQ ? "Try another search." : "Add a note from a song's menu or the player."));
}

// ---------- screens: telegram
const field = (id, label, o = "") => `<label class="fld"><input id="${id}" ${o} autocomplete="off"><span>${label}</span></label>`;
const kindName = { CHANNEL: "Channel", SUPERGROUP: "Supergroup", BASIC_GROUP: "Group" };
function viewTelegram() {
  const err = T.err ? `<p class="err">${esc(T.err)}</p>` : "";
  const box = (inner) => `<div class="login"><h1>Telegram</h1><p class="sub" style="margin:8px 0 20px">${inner[0]}</p>${inner[1]}${err}</div>`;
  switch (T.state) {
    case "phone": return box(["Sign in with your Telegram account.", field("ph", "Phone Number", 'inputmode="tel" placeholder="+98…" type="tel"') + `<button class="btn w" data-a="phsend">Send Code</button>`]);
    case "code": return box(["Enter the code Telegram sent to your account.", field("cd", "Code", 'inputmode="numeric"') + `<button class="btn w" data-a="cdsend">Verify</button><button class="btn tx w" data-a="tgback">Back / Use Different Phone Number</button>`]);
    case "password": return box(["Two-step verification is on.", field("pw", "2FA Password", 'type="password"') + `<button class="btn w" data-a="pwsend">Unlock Account</button><button class="btn tx w" data-a="tgback">Back / Add Different Account</button>`]);
    case "offline": return box(["Can't reach Telegram. Downloaded songs still play.", `<button class="btn w" data-a="tgretry">Retry</button>`]);
    case "ready": break;
    default: return `<div class="center"><div class="spin"></div>Connecting…</div>`;
  }
  const q = (U.tgQ || "").trim().toLowerCase(), chats = T.chats.filter((c) => !q || c.title.toLowerCase().includes(q));
  const photo = (c) => `<div class="ico rd" data-photo="${c.chatId}" style="overflow:hidden">${PHOTO.has(c.chatId) ? `<img src="${PHOTO.get(c.chatId)}" style="width:100%;height:100%;object-fit:cover">` : ic(c.kind === "CHANNEL" ? "campaign" : "group")}</div>`;
  return header("Telegram", T.me?.firstName || "", ib(U.tgQ == null ? "search" : "close", "tgsearch") + ib("refresh", "tgrefresh") + ib("settings", "settings")) +
    (U.tgQ != null ? searchBox("tgq", U.tgQ, "Search groups & channels") : "") +
    (U.status ? `<div class="msgbox"><span>${esc(U.status)}</span><button class="btn tx" data-a="stok">OK</button></div>` : "") + `<div class="div"></div>` +
    (T.loading && !T.chats.length ? `<div class="center"><div class="spin"></div></div>` : `
    ${S.synced.length ? `<div class="sec">SYNCED</div>` + S.synced.map((c) => `<div class="item" style="cursor:default"><div class="tx"><div class="t1" style="font-size:15px">${esc(c.title)}</div><div class="sub">${c.importedCount} imported</div></div><button class="btn tx" data-a="checknew" data-id="${c.chatId}">${ic("sync")}Check New</button></div><div class="div"></div>`).join("") + `<div class="sec">ALL CHATS (${chats.length})</div>` : ""}
    ${chats.map((c) => `<div class="item" data-a="openchat" data-id="${c.chatId}">${photo(c)}<div class="tx"><div class="t1">${esc(c.title)}</div><div class="sub">${kindName[c.kind]}</div></div></div><div class="div" style="margin-left:62px"></div>`).join("")}`);
}
async function openChat(id) {
  const chat = T.chats.find((c) => c.chatId === id); if (!chat) return;
  U.chat = chat; const sc = (U.scan = { items: [], scanning: true, n: 0, hideNew: false, q: null, sel: new Set() }); render();
  try { sc.items = await scanChat(chat, (n) => { sc.n = n; const e = $("#scn"); if (e) e.textContent = n + " found"; }); } catch (e) { toast(e.message); }
  sc.scanning = false; if (U.scan === sc) render();
}
function chatPage() {
  const K = U.scan, vis = K.items.filter((a) => (!K.hideNew || !a.alreadyInLibrary) && matchesQuery(K.q || "", a.displayName, a.title, a.artist, a.fileName));
  const selectable = vis.filter((a) => !a.alreadyInLibrary), allSel = selectable.length && selectable.every((a) => K.sel.has(a.uniqueId));
  CTX.scan = vis;
  const playing = curTrack()?.telegramUniqueId, isP = P.playing;
  const body = K.scanning ? `<div class="center"><div class="spin"></div>Scanning music…<div class="sub" id="scn">${K.n ? K.n + " found" : ""}</div></div>`
    : !vis.length ? `<div class="center">${K.items.length ? (K.q ? "Nothing matches your search." : "All tracks are already in your library.") : "No music found in this chat."}</div>`
    : vis.map((a, i) => `<div class="track" style="border-radius:0;margin:0;padding:8px 0" ${a.alreadyInLibrary ? "" : `data-a="scsel" data-u="${a.uniqueId}"`}>
        ${a.alreadyInLibrary ? `<span style="margin:0 10px;color:var(--pri)">${ic("check_circle")}</span>` : `<input type="checkbox" class="chk" ${K.sel.has(a.uniqueId) ? "checked" : ""} style="pointer-events:none">`}
        <div class="art" style="width:42px;height:42px;border-radius:8px;background:linear-gradient(135deg,${GRAD[hash(a.displayName) % 6][0]},${GRAD[hash(a.displayName) % 6][1]})">${ic("music_note")}</div>
        <div class="tx"><div class="t1" style="font-size:14px">${esc(a.displayName)}</div><div class="t2"><span>${[a.durationSec > 0 ? fmtDur(a.durationSec) : "", fmtSize(a.fileSize), a.alreadyInLibrary ? "Added" : ""].filter(Boolean).join(" · ")}</span></div></div>
        <button class="ib ${playing === a.uniqueId ? "pri" : "mu"}" data-a="scplay" data-i="${i}">${ic(playing === a.uniqueId && isP ? "pause" : "play_arrow")}</button></div><div class="div"></div>`).join("");
  return `<div class="page"><div class="top">${ib("arrow_back", "chatback")}<div><h2>${esc(U.chat.title)}</h2><div class="sub">${K.scanning ? `Scanning… (${K.n} found)` : `${K.items.length} tracks · ${K.sel.size} selected`}</div></div>${!K.scanning && K.items.length ? ib(K.q == null ? "search" : "close", "scsearch") : ""}</div>
    <div class="body" data-sc="scan" style="padding-bottom:0">${K.q != null ? searchBox("scq", K.q, "Title, artist, file name") : ""}
    ${!K.scanning && K.items.length ? `<div class="chips"><button class="chip ${K.hideNew ? "on" : ""}" data-a="schide">New only</button><button class="chip ${allSel ? "on" : ""}" ${selectable.length ? "" : "disabled"} data-a="scall">Select all new (${selectable.length})</button></div>` : ""}<div class="div"></div>${body}</div>
    ${K.sel.size ? `<div class="row2" style="padding:10px 20px"><button class="btn" data-a="scimport" data-d="0">Add (${K.sel.size})</button><button class="btn tn" data-a="scimport" data-d="1">Download (${K.sel.size})</button></div>` : ""}</div>`;
}
const toRow = (a) => ({ telegramUniqueId: a.uniqueId, chatId: a.chatId, chatTitle: a.chatTitle, messageId: a.messageId, displayName: a.displayName, title: a.title, artist: a.artist, fileName: a.fileName, mimeType: a.mimeType, durationSec: a.durationSec, fileSize: a.fileSize });
async function importItems(items, downloadNow, pid, newName) {
  if (!items.length) return 0;
  if (newName) pid = (await createPlaylist(newName)).id;
  let imported = 0, skipped = 0, maxId = 0;
  for (const a of items) {
    maxId = Math.max(maxId, a.messageId);
    let t = trackByKey(keyOf(a));
    if (t) skipped++; else { t = await addTrack(toRow(a)); imported++; fetchArt(t); }
    if (downloadNow) downloadTrack(t);
    if (pid) await addToPlaylist(pid, t.id);
  }
  const f = items[0], prev = S.synced.find((c) => c.chatId === f.chatId);
  await putSynced({ chatId: f.chatId, title: f.chatTitle, lastSyncedMessageId: Math.max(maxId, prev?.lastSyncedMessageId || 0), lastSyncedAt: Date.now(), importedCount: (prev?.importedCount || 0) + imported });
  toast(`Added ${imported} track${imported === 1 ? "" : "s"}${skipped ? ` (${skipped} skipped)` : ""}${downloadNow && imported ? " · Downloading" : ""}`);
  return imported;
}
async function playDiscovered(a) {
  if (curTrack()?.telegramUniqueId === a.uniqueId) return togglePlay();
  // The player needs a library entry, so playing from a chat adds the song.
  const t = trackByKey(keyOf(a)) || await addTrack(toRow(a));
  playTracks([t]); render();
}
function importDlg(downloadNow) {
  const K = U.scan, items = K.items.filter((a) => K.sel.has(a.uniqueId));
  mfn = [];
  modal(`<h3>Add ${items.length} track${items.length === 1 ? "" : "s"}</h3>
    <label class="item"><input type="radio" name="pm" value="none" checked class="chk">Library only</label>
    <label class="item"><input type="radio" name="pm" value="new" class="chk">Also create new playlist</label>${field("ipn", "Playlist name")}
    ${S.playlists.length ? `<label class="item"><input type="radio" name="pm" value="ex" class="chk">Also add to existing playlist</label><select id="ipe" style="width:100%;padding:12px;border-radius:12px;background:var(--sv);color:var(--fg);border:0;font-size:15px">${S.playlists.map((p) => `<option value="${p.id}">${esc(p.name)} (${S.plt.filter((x) => x.playlistId === p.id).length})</option>`).join("")}</select>` : ""}
    <div class="acts"><button class="btn tx" data-a="close">Cancel</button><button class="btn tx" data-a="doimport" data-d="${downloadNow ? 1 : 0}">${downloadNow ? "Download" : "Add"}</button></div>`);
}

// ---------- settings
let EST = null;
function settingsPage() {
  const row = (t, s, extra = "") => `<div class="item" style="cursor:default"><div class="tx"><div class="t1" style="font-size:15px">${t}</div>${s ? `<div class="sub">${s}</div>` : ""}</div>${extra}</div>`;
  const sec = (t, inner) => `<div class="sec">${t}</div><div class="sc">${inner}</div>`;
  const est = EST;
  return `<div class="page"><div class="top">${ib("arrow_back", "setback")}<h2 class="hd2">Settings</h2></div><div class="body" data-sc="set">
    ${sec("TELEGRAM", row(T.state === "ready" ? esc(T.me?.firstName || "") + (T.me?.phone ? " · +" + esc(T.me.phone) : "") : T.state === "connecting" ? "Connecting…" : "Not signed in", "", T.state === "ready" ? `<button class="btn tx err" data-a="logout">Log out</button>` : ""))}
    ${sec("JOIN A CHANNEL OR GROUP", T.state === "ready" ? `<div style="padding:10px 0"><label class="fld"><input id="jn" placeholder="@name or t.me/link" autocomplete="off" autocapitalize="off"><span>Channel / group</span></label><button class="btn tn w" style="margin-top:10px" data-a="join">Join</button></div>` : row("Sign in to Telegram to join channels."))}
    ${sec("STREAMING & PREFETCH", row("Prefetch ahead", "Songs loaded in the background while one plays") + `<div class="chips" style="padding:0 0 10px">${[1, 2, 3].map((n) => `<button class="chip ${S.settings.prefetchCount === n ? "on" : ""}" data-a="prefetch" data-n="${n}">${n} ${n === 1 ? "track" : "tracks"}</button>`).join("")}</div>`)}
    ${sec("STORAGE", row("Offline songs are kept inside this app" + (est?.usage ? ` (${fmtSize(est.usage)} used)` : ""), "Use “Save file” in a song's menu to copy it to your device.") + `<button class="btn ol w" style="margin-bottom:10px" data-a="addfiles">Add audio files from this device</button>`)}
    ${sec("BACKUP", row("Export or import your library, playlists, notes and Telegram sign-in as one password-protected file.") + `<div class="row2" style="padding-bottom:10px"><button class="btn tn" data-a="bkexport">Export data</button><button class="btn tn" data-a="bkimport">Import data</button></div>`)}
    ${sec("APPEARANCE", `<div class="chips" style="padding:10px 0">${[["DARK", "Dark"], ["LIGHT", "Light"], ["SYSTEM", "System"]].map(([k, v]) => `<button class="chip ${S.settings.themeMode === k ? "on" : ""}" data-a="theme" data-k="${k}">${v}</button>`).join("")}</div>`)}
    </div></div>`;
}
function pwDlg(title, msg, fn, confirmPw) {
  modal(`<h3>${title}</h3><p>${msg}</p>${field("bkp", "Password", 'type="password"')}${confirmPw ? field("bkp2", "Repeat password", 'type="password"') : ""}<div class="acts"><button class="btn tx" data-a="close">Cancel</button><button class="btn tx" data-a="bkgo">Continue</button></div>`);
  mfn = [{ fn }];
}

// ---------- now playing + queue
const ACC = new Map();
async function accent(t) {
  const u = ART.get(t.id); if (!u || ACC.has(t.id)) return;
  const img = new Image(); img.src = u; try { await img.decode(); } catch { return; }
  const c = document.createElement("canvas"); c.width = c.height = 16; const x = c.getContext("2d"); x.drawImage(img, 0, 0, 16, 16);
  const d = x.getImageData(0, 0, 16, 16).data; let best = null, bs = -1;
  for (let i = 0; i < d.length; i += 4) { const [r, g, b] = [d[i], d[i + 1], d[i + 2]], mx = Math.max(r, g, b), mn = Math.min(r, g, b), s = (mx - mn) * (mx > 40 ? 1 : 0); if (s > bs) { bs = s; best = [r, g, b]; } }
  ACC.set(t.id, best || [31, 43, 56]); if (U.np) render();
}
function npPage() {
  const t = curTrack(); if (!t) return "";
  accent(t);
  const a = ACC.get(t.id) || [31, 43, 56], rgba = (o) => `rgba(${a.join(",")},${o})`;
  const dur = au.duration || t.durationSec || 0, pct = dur ? (au.currentTime / dur) * 100 : 0;
  const act = (i, l, on, a2) => `<button class="${on ? "on" : ""}" data-a="${a2}">${ic(i)}<span>${l}</span></button>`;
  return `<div class="page fixed np" style="background:linear-gradient(180deg,${rgba(0.38)} 0%,${rgba(0.1)} 48%,#08090C 100%),#08090C">
    <div class="top">${ib("keyboard_arrow_down", "npclose")}<div><div class="lab">NOW PLAYING</div><div class="lab" style="color:#fff;font-size:13px;letter-spacing:0;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${esc(t.chatTitle)}</div></div><span style="width:40px"></span></div>
    <div class="mid">${art(t, 400, 24).replace('style="width:400px;height:400px', 'style="width:min(100%,38vh,420px);aspect-ratio:1;height:auto')}</div>
    <div class="meta"><div><div class="ti">${esc(tName(t))}</div><div class="ar">${esc(tSub(t))}${P.loadPct != null ? ` · Loading ${Math.round(P.loadPct * 100)}%` : ""}</div></div>
      ${!onDevice(t) ? `<button class="ib" data-a="npdl">${ic(DL.has(t.id) ? "sync" : "cloud_download")}</button>` : `<button class="ib" data-a="npsave">${ic("download_done")}</button>`}
      <button class="ib ${t.note?.trim() ? "on" : ""}" data-a="note" data-id="${t.id}">${ic("edit_note")}</button>
      <button class="ib" style="${t.isFavorite ? "color:#FF453A" : ""}" data-a="npfav">${ic(t.isFavorite ? "favorite" : "favorite_border")}</button></div>
    <div class="seek" id="seek"><div class="tr"><i id="npfill" style="width:${pct}%"></i></div></div>
    <div class="tm"><span id="npcur">${fmtDur(au.currentTime)}</span><span id="npdur">${fmtDur(dur)}</span></div>
    <div class="ctl"><button class="ib" data-a="prev">${ic("skip_previous")}</button><button class="ib pp" data-a="toggle">${ic(P.playing ? "pause" : "play_arrow")}</button><button class="ib" data-a="next">${ic("skip_next")}</button></div>
    <div class="acts4">${act("shuffle", "Shuffle", P.shuffle, "shuf")}${act(P.repeat === "ONE" ? "repeat_one" : "repeat", { OFF: "Repeat", ALL: "Repeat all", ONE: "Repeat one" }[P.repeat], P.repeat !== "OFF", "rep")}${act("speed", P.speed !== 1 ? P.speed + "x" : "Speed", P.speed !== 1, "speed")}${act("bedtime", P.sleepEnd ? fmtDur((P.sleepEnd - Date.now()) / 1000) : "Sleep", P.sleepEnd, "sleep")}${act("queue_music", "Queue", false, "queue")}</div></div>`;
}
function queueSheet() {
  const q = (U.queueQ || "").trim(), ts = P.queue.map((id, i) => [trackById(id), i]).filter(([t]) => t && (!q || trackMatches(t, q)));
  return `<div class="scrim sheet" data-a="qscrim"><div class="dlg" style="min-height:50vh"><div class="top" style="padding:0 0 8px 8px"><div><h2>Queue</h2><div class="sub">${P.queue.length} tracks</div></div>${ib(U.queueQ == null ? "search" : "close", "qsearch")}<button class="btn tx" data-a="qclear">${ic("delete_sweep")}Clear</button></div>
    ${P.shuffle ? `<div class="msgbox"><span>Shuffle is on, so this order is not followed.</span><button class="btn tx" data-a="shuf">Turn off</button></div>` : ""}
    ${U.queueQ != null ? searchBox("qq", U.queueQ, "Search the queue") : ""}
    <div data-drop="queue" data-sc="queue">${ts.map(([t, i]) => `<div class="track ${i === P.cur ? "cur" : ""}" data-a="qjump" data-i="${i}" data-r="1">${art(t, 44, 10)}<div class="tx"><div class="t1">${esc(tName(t))}</div><div class="t2"><span>${esc(tSub(t))}</span></div></div><button class="ib mu sm" data-a="qrm" data-i="${i}">${ic("close")}</button>${q ? "" : `<span class="ib drag sm">${ic("more_vert")}</span>`}</div>`).join("")}</div></div></div>`;
}
DROP.queue = (from, to) => moveQueue(from, to);

// ---------- render
const TABS = [["library", "Library", "library_music"], ["playlists", "Playlists", "queue_music"], ["notes", "Notes", "edit_note"], ["telegram", "Telegram", "send"]];
const miniHtml = () => { const t = curTrack(); if (!t) return ""; return `<div id="mini" data-a="npopen"><div class="r">${art(t, 44, 10)}<div class="tx"><div class="t1">${esc(tName(t))}</div><div class="t2"><span id="minisub">${P.loadPct != null ? "Loading " + Math.round(P.loadPct * 100) + "%" : esc(tSub(t))}</span></div></div>${ib(P.playing ? "pause" : "play_arrow", "toggle")}${ib("skip_next", "next")}</div><div class="bar"><i id="minifill"></i></div></div>`; };
let overlays = 0;
function render() {
  const app = $("#app"); if (!app) return;
  const f = document.activeElement, fid = f?.id, caret = f?.selectionStart;
  const vals = {}; app.querySelectorAll("input[id],textarea[id]").forEach((e) => { vals[e.id] = e.value; });
  const sc = {}; app.querySelectorAll("[data-sc]").forEach((e) => { sc[e.dataset.sc] = e.scrollTop; });
  const screen = { library: viewLibrary, playlists: viewPlaylists, notes: viewNotes, telegram: viewTelegram }[U.tab]();
  app.innerHTML = `<div id="stage"><div id="main" data-sc="main">${screen}<div class="pad"></div></div>
    ${U.pd ? pdPage() : ""}${U.chat ? chatPage() : ""}${U.settings ? settingsPage() : ""}</div>${miniHtml()}
    <nav>${TABS.map(([k, l, i]) => `<button data-a="tab" data-t="${k}" class="${U.tab === k ? "on" : ""}"><i>${ic(i)}</i>${l}</button>`).join("")}</nav>
    ${U.picker ? pickerPage().replace('class="page"', 'class="page fixed"') : ""}${U.np ? npPage() : ""}${U.queue ? queueSheet() : ""}`;
  for (const [id, v] of Object.entries(vals)) { const e = document.getElementById(id); if (e && e.value !== v) e.value = v; }
  app.querySelectorAll("[data-sc]").forEach((e) => { if (sc[e.dataset.sc]) e.scrollTop = sc[e.dataset.sc]; });
  if (fid) { const e = document.getElementById(fid); if (e) { e.focus(); try { e.setSelectionRange(caret, caret); } catch {} } }
  tick();
  const d = [U.pd, U.chat, U.settings, U.np, U.queue, U.picker].filter(Boolean).length;
  if (d > overlays) for (let i = overlays; i < d; i++) history.pushState({ o: i + 1 }, "");
  overlays = d;
}
function tick() {
  const dur = au.duration || curTrack()?.durationSec || 0, p = dur ? Math.min(100, (au.currentTime / dur) * 100) + "%" : "0";
  const set = (id, fn) => { const e = document.getElementById(id); if (e) fn(e); };
  set("minifill", (e) => (e.style.width = p)); set("npfill", (e) => (e.style.width = p));
  set("npcur", (e) => (e.textContent = fmtDur(au.currentTime))); set("npdur", (e) => (e.textContent = fmtDur(dur)));
  const t = curTrack();
  set("minisub", (e) => (e.textContent = P.loadPct != null ? "Loading " + Math.round(P.loadPct * 100) + "%" : t ? tSub(t) : ""));
  if ("mediaSession" in navigator && dur && isFinite(dur)) try { navigator.mediaSession.setPositionState({ duration: dur, position: Math.min(au.currentTime, dur), playbackRate: au.playbackRate }); } catch {}
}
P.ui = render; P.tick = tick; T.onChange = render; window.render = render;

function closeTop() { // everything that can be closed by the Back button or gesture
  if (U.queue) U.queue = false, U.queueQ = null;
  else if (U.picker) U.picker = null;
  else if (U.np) U.np = false;
  else if (U.settings) U.settings = false;
  else if (U.chat) U.chat = null, U.scan = null;
  else if (U.pd) U.pd = null, U.pdQ = null;
  render();
}
addEventListener("popstate", () => { if ($("#modal").innerHTML) closeModal(); else closeMenu(); closeTop(); });
const back = () => history.back();

// ---------- drag to reorder (touch and mouse)
document.addEventListener("pointerdown", (e) => {
  const h = e.target.closest(".drag"); if (!h) return;
  const row = h.closest(".track"), list = row.parentElement, rows = [...list.querySelectorAll(".track[data-r]")];
  const from = rows.indexOf(row), mids = rows.map((r) => r.offsetTop + r.offsetHeight / 2), y0 = e.clientY; let to = from;
  row.classList.add("dragging"); h.setPointerCapture(e.pointerId); e.preventDefault();
  const mv = (ev) => { const dy = ev.clientY - y0; row.style.transform = `translateY(${dy}px)`; const y = mids[from] + dy; to = mids.reduce((b, m, i) => (Math.abs(m - y) < Math.abs(mids[b] - y) ? i : b), 0); };
  const up = () => { h.removeEventListener("pointermove", mv); h.removeEventListener("pointerup", up); h.removeEventListener("pointercancel", up); row.classList.remove("dragging"); row.style.transform = ""; if (to !== from) DROP[list.dataset.drop]?.(from, to); };
  h.addEventListener("pointermove", mv); h.addEventListener("pointerup", up); h.addEventListener("pointercancel", up);
});
// seek bar
document.addEventListener("pointerdown", (e) => {
  const s = e.target.closest("#seek"); if (!s) return;
  const go = (ev) => { const r = s.getBoundingClientRect(); seekTo(Math.max(0, Math.min(1, (ev.clientX - r.left) / r.width)) * (au.duration || 0)); };
  go(e); s.setPointerCapture(e.pointerId); s.onpointermove = go; s.onpointerup = () => { s.onpointermove = null; };
});

// ---------- events
const idOf = (el) => +el.dataset.id, T_ = (el) => trackById(idOf(el));
document.addEventListener("input", (e) => {
  const id = e.target.dataset.in; if (!id) return;
  const v = e.target.value;
  ({ q: () => (U.q = v), pdq: () => (U.pdQ = v), nq: () => (U.notesQ = v), tgq: () => (U.tgQ = v), pkq: () => (U.picker.q = v), scq: () => (U.scan.q = v), qq: () => (U.queueQ = v) })[id]?.(); render();
});
document.addEventListener("click", (e) => {
  const el = e.target.closest("[data-a]"); const menuOpen = $("#menu");
  if (menuOpen && !e.target.closest("#menu")) { closeMenu(); if (!el || el.dataset.a !== "tmenu") { e.stopPropagation(); return; } }
  if (!el) return;
  const a = el.dataset.a;
  if ((a === "scrim" || a === "qscrim") && e.target !== el) return;
  H[a]?.(el, e);
});
const runMfn = (el) => { const f = mfn[+el.dataset.i]; closeModal(); f?.fn?.(); };
Object.assign(H, {
  scrim: closeModal, qscrim: back, close: closeModal, mb: runMfn, mi: (el) => { const f = mfn[+el.dataset.i]; closeMenu(); f.fn(); },
  tab: (el) => { U.tab = el.dataset.t; if (U.pd || U.chat || U.settings) { /* tab switch closes pages */ const n = overlays; U.pd = U.chat = U.settings = null; U.scan = null; overlays = 0; history.go(-n); } render(); },
  filter: (el) => { U.filter = el.dataset.k; U.chan = null; render(); }, chan: (el) => { U.chan = U.chan === el.dataset.c ? null : el.dataset.c; U.filter = "ALL"; render(); },
  clr: (el) => { ({ q: () => (U.q = ""), pdq: () => (U.pdQ = ""), nq: () => (U.notesQ = ""), tgq: () => (U.tgQ = ""), pkq: () => (U.picker.q = ""), scq: () => (U.scan.q = ""), qq: () => (U.queueQ = "") })[el.dataset.id](); render(); },
  sortmenu: (el) => menu(el, Object.entries(SORTS).map(([k, l]) => ({ l, i: U.sort === k ? "check" : "sort", fn: () => { U.sort = k; render(); } }))),
  settings: () => { U.settings = true; navigator.storage?.estimate?.().then((e) => { EST = e; if (U.settings) render(); }); render(); }, setback: back,
  playctx: (el) => { const l = CTX[el.dataset.c].map(trackById).filter(Boolean); playTracks(l, +el.dataset.i); },
  playall: (el) => playTracks(CTX[el.dataset.c].map(trackById).filter(Boolean), 0),
  shufall: (el) => playTracks(CTX[el.dataset.c].map(trackById).filter(Boolean).sort(() => Math.random() - 0.5), 0),
  enq: (el) => toast(addToQueue(T_(el)) ? "Added to queue, plays next" : "Already playing"),
  tmenu: (el) => trackMenu(el, T_(el), U.pd?.k === "pl" ? "pl" : "lib"),
  note: (el) => noteDlg(T_(el)),
  notesave: async (el) => { const t = T_(el); t.note = $("#nt").value.trim(); t.noteUpdatedAt = Date.now(); await saveTrack(t); closeModal(); render(); },
  notedel: async (el) => { const t = T_(el); t.note = ""; await saveTrack(t); closeModal(); render(); },
  notessearch: () => { U.notesQ = U.notesQ == null ? "" : null; render(); if (U.notesQ === "") $("#nq")?.focus(); },
  addfiles: () => { const i = document.createElement("input"); i.type = "file"; i.accept = "audio/*"; i.multiple = true; i.onchange = async () => { const n = await addLocalFiles([...i.files]); toast(n ? `Added ${n} local track${n > 1 ? "s" : ""}` : "Nothing new to add"); render(); }; i.click(); },
  // playlists
  pladd: async (el) => { const ok = await addToPlaylist(+el.dataset.p, idOf(el)); closeModal(); toast(ok ? "Added to playlist" : "Already in playlist"); render(); },
  plnewadd: async (el) => { const p = await createPlaylist($("#npn").value.trim()); await addToPlaylist(p.id, idOf(el)); closeModal(); toast("Added to " + p.name); render(); },
  plnew: () => playlistNameDlg(),
  plcreate: async () => { const n = $("#pln").value.trim(); if (!n) return; await createPlaylist(n); closeModal(); render(); },
  plchoose: () => { const n = $("#pln").value.trim() || "New Playlist"; closeModal(); songPicker("Choose songs", [], async (ids) => { const p = await createPlaylist(n); for (const id of ids) await addToPlaylist(p.id, id); }); },
  plrename: async (el) => { const n = $("#pln").value.trim(); if (n) await renamePlaylist(S.playlists.find((p) => p.id === idOf(el)), n); closeModal(); render(); },
  plmenu: (el) => { const p = S.playlists.find((x) => x.id === idOf(el)); menu(el, [{ l: "Rename", i: "edit", fn: () => playlistNameDlg(p) }, { l: "Delete", i: "delete", d: 1, fn: () => confirmDlg("Delete playlist?", `"${p.name}" will be deleted. Songs stay in your library.`, "Delete", async () => { await deletePlaylist(p.id); render(); }) }]); },
  pd: (el) => { U.pd = { k: el.dataset.k, id: +el.dataset.id || 0 }; U.pdQ = null; render(); }, pdback: back,
  pdsearch: () => { U.pdQ = U.pdQ == null ? "" : null; render(); $("#pdq")?.focus(); },
  plrm: async (el) => { await removeFromPlaylist(U.pd.id, idOf(el)); render(); },
  pick: () => { const id = U.pd.id; songPicker("Add or remove songs", plTracks(id).map((t) => t.id), async (ids) => { const cur = new Set(plTracks(id).map((t) => t.id)); for (const t of cur) if (!ids.includes(t)) await removeFromPlaylist(id, t); for (const t of ids) if (!cur.has(t)) await addToPlaylist(id, t); }); },
  pktog: (el) => { const s = U.picker.sel, id = idOf(el); s.has(id) ? s.delete(id) : s.add(id); render(); },
  pkall: () => { const K = U.picker, ids = CTX.pk; const all = ids.every((i) => K.sel.has(i)); ids.forEach((i) => (all ? K.sel.delete(i) : K.sel.add(i))); render(); },
  pkclose: back, pkdone: async () => { const K = U.picker; await K.onDone([...K.sel]); back(); },
  // player
  npopen: () => { U.np = true; render(); }, npclose: back, toggle: () => togglePlay(), next: () => skipNext(), prev: () => skipPrev(), shuf: toggleShuffle, rep: cycleRepeat,
  npfav: () => toggleFav(curTrack()), npdl: () => downloadTrack(curTrack()), npsave: () => saveToDevice(curTrack()),
  speed: () => dialog("Playback Speed", [0.5, 0.75, 1, 1.25, 1.5, 1.75, 2].map((s) => `<button class="opt ${P.speed === s ? "on" : ""}" data-a="setspeed" data-s="${s}">${s}x</button>`).join("")),
  setspeed: (el) => { closeModal(); setSpeed(+el.dataset.s); },
  sleep: () => dialog("Sleep Timer", [[0, "Off"], [10, "10 min"], [15, "15 min"], [30, "30 min"], [45, "45 min"], [60, "60 min"]].map(([m, l]) => `<button class="opt" data-a="setsleep" data-m="${m}">${l}</button>`).join("")),
  setsleep: (el) => { closeModal(); setSleep(+el.dataset.m); },
  queue: () => { U.queue = true; render(); }, qsearch: () => { U.queueQ = U.queueQ == null ? "" : null; render(); },
  qjump: (el) => playIndex(+el.dataset.i), qrm: (el) => removeFromQueue(+el.dataset.i),
  qclear: () => confirmDlg("Clear queue?", `Playback stops and all ${P.queue.length} tracks leave the queue.`, "Clear", () => { clearQueue(); U.queue = false; U.np = false; overlays = 0; history.go(-1); }),
  // telegram
  phsend: () => { const v = $("#ph").value.trim(); if (v) T.submit(v); }, cdsend: () => { const v = $("#cd").value.trim(); if (v) T.submit(v); }, pwsend: () => T.submit($("#pw").value),
  tgback: () => teleReset(), tgretry: startTele,
  tgsearch: () => { U.tgQ = U.tgQ == null ? "" : null; render(); $("#tgq")?.focus(); }, tgrefresh: loadChats, stok: () => { U.status = null; render(); },
  logout: () => confirmDlg("Log out of Telegram?", "Songs already in your library stay, but cloud songs can't play until you sign in again.", "Log out", teleLogout),
  openchat: (el) => openChat(el.dataset.id), chatback: back,
  scsearch: () => { U.scan.q = U.scan.q == null ? "" : null; render(); $("#scq")?.focus(); }, schide: () => { U.scan.hideNew = !U.scan.hideNew; render(); },
  scsel: (el) => { const s = U.scan.sel, u = el.dataset.u; s.has(u) ? s.delete(u) : s.add(u); render(); },
  scall: () => { const K = U.scan, ids = CTX.scan.filter((a) => !a.alreadyInLibrary).map((a) => a.uniqueId), all = ids.every((i) => K.sel.has(i)); ids.forEach((i) => (all ? K.sel.delete(i) : K.sel.add(i))); render(); },
  scplay: (el) => playDiscovered(CTX.scan[+el.dataset.i]),
  scimport: (el) => importDlg(el.dataset.d === "1"),
  doimport: async (el) => {
    const K = U.scan, mode = document.querySelector("input[name=pm]:checked").value, name = $("#ipn").value.trim(), ex = +($("#ipe")?.value || 0);
    if (mode === "new" && !name) return toast("Enter a playlist name");
    const items = K.items.filter((a) => K.sel.has(a.uniqueId)); closeModal(); U.scan = null;
    await importItems(items, el.dataset.d === "1", mode === "ex" ? ex : null, mode === "new" ? name : null); back();
  },
  checknew: async (el) => {
    const c = S.synced.find((x) => x.chatId === el.dataset.id), chat = T.chats.find((x) => x.chatId === c.chatId);
    if (!chat) return (U.status = "You no longer have access to " + c.title), render();
    U.status = `Checking ${c.title}...`; render();
    try { const fresh = (await scanChat(chat, null, c.lastSyncedMessageId)).filter((a) => !a.alreadyInLibrary); const n = await importItems(fresh, false, null, null); U.status = n ? `Added ${n} new track${n > 1 ? "s" : ""} from ${c.title}` : `No new music in ${c.title}`; }
    catch (e) { U.status = "Check failed: " + e.message; }
    render();
  },
  // settings
  join: async (el) => { const v = $("#jn").value; if (!v.trim()) return; el.disabled = true; try { const t = await joinChat(v); toast("Joined " + t); $("#jn") && ($("#jn").value = ""); } catch (e) { toast(e.message); } el.disabled = false; },
  prefetch: (el) => saveSettings({ prefetchCount: +el.dataset.n }).then(render),
  theme: (el) => saveSettings({ themeMode: el.dataset.k }).then(() => { applyTheme(); render(); }),
  bkexport: () => pwDlg("Protect the backup", "Anyone with this file and its password can use your Telegram account. A forgotten password cannot be recovered.", async (pw, pw2) => {
    if (pw.length < 4 || pw !== pw2) return toast("Passwords must match (4+ characters)");
    const a = document.createElement("a"); a.href = URL.createObjectURL(await exportBackup(pw)); a.download = "teleplay-backup.tpbk"; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 60000);
  }, true),
  bkimport: () => { const i = document.createElement("input"); i.type = "file"; i.onchange = () => pwDlg("Import backup?", "This replaces the library, playlists and notes in this app.", async (pw) => {
    try { await importBackup(await i.files[0].arrayBuffer(), pw); toast("Backup imported"); startTele(); render(); } catch (e) { toast(e.message); }
  }); i.click(); },
  bkgo: () => { const f = mfn[0]?.fn, pw = $("#bkp").value, pw2 = $("#bkp2")?.value; if (!pw) return; closeModal(); f(pw, pw2); },
});
// the password dialogs validate before closing
H.bkgo = () => { const f = mfn[0]?.fn, pw = $("#bkp").value, pw2 = $("#bkp2")?.value; if (!pw) return; if (pw2 !== undefined && (pw.length < 4 || pw !== pw2)) return toast("Passwords must match (4+ characters)"); closeModal(); f(pw, pw2); };

// ---------- start
function applyTheme() {
  const m = S.settings.themeMode, light = m === "LIGHT" || (m === "SYSTEM" && matchMedia("(prefers-color-scheme: light)").matches);
  document.documentElement.classList.toggle("light", light);
  document.querySelector('meta[name=theme-color]').content = light ? "#F8F9FB" : "#08090C";
}
(async function init() {
  const root = document.createElement("div"); root.id = "modal"; document.body.append(root);
  await loadStore(); await loadImages();
  for (const t of S.tracks) if (t.downloadStatus === "DOWNLOADING") { t.downloadStatus = "STREAM_ONLY"; saveTrack(t); } // interrupted by a reload
  P.speed = S.settings.playbackSpeed; applyTheme();
  navigator.storage?.persist?.();
  if ("serviceWorker" in navigator) navigator.serviceWorker.register("sw.js");
  render(); startTele();
})();
