"use strict";
const SB = "https://pznpibrlcbjpcoxagxns.supabase.co";
const KEY = "sb_publishable_PdsDUQ0Sy5if_s3p5EKbJA_E_HDfTwN";
const LOCK_MS = 5 * 60 * 1000, CLIP_MS = 30 * 1000;
const enc = new TextEncoder(), dec = new TextDecoder();
const $ = (h) => { const t = document.createElement("template"); t.innerHTML = h.trim(); return t.content.firstChild; };
const esc = (s) => String(s ?? "").replace(/[&<>"']/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const root = document.getElementById("root");

// ---------------------------------------------------------------- state
let S = {
  email: localStorage.getItem("mv_email") || "",
  // The sync token lives only for this browser tab (sessionStorage), never in shared localStorage.
  refresh: sessionStorage.getItem("mv_refresh") || "",
  access: "", exp: 0, uid: sessionStorage.getItem("mv_uid") || "",
  blob: null, version: null,          // last downloaded cloud copy
  dek: null,                          // CryptoKey (memory only)
  entries: [], tomb: {},
  tab: "vault", q: "", sel: null, lastAct: Date.now(), dirty: false, syncing: false, syncErr: "",
};

// ---------------------------------------------------------------- helpers
const b64 = (buf) => { let s = ""; new Uint8Array(buf).forEach(b => s += String.fromCharCode(b)); return btoa(s); };
const unb64 = (s) => Uint8Array.from(atob(s.replace(/\s/g, "")), c => c.charCodeAt(0));
function toast(t) { const n = $(`<div class="toast">${esc(t)}</div>`); document.body.append(n); setTimeout(() => n.remove(), 2200); }
const hostOf = (u) => { if (!u || u.startsWith("android://")) return ""; try { return new URL(u.includes("://") ? u : "https://" + u).hostname.replace(/^www\./, ""); } catch { return ""; } };
const title = (e) => e.title || hostOf(e.url) || e.pkg || e.username || "ללא שם";
const COLORS = ["#2BB3A3", "#6E8BFF", "#E5484D", "#F5A524", "#B06EFF", "#30A46C", "#FF7AB6", "#4CC3FF"];
function hash(s) { let h = 0; for (const c of s.toLowerCase()) h = (h * 31 + c.charCodeAt(0)) | 0; return Math.abs(h); }
function avatar(name, size = 40) { const c = COLORS[hash(name) % 8]; return `<div class="av" style="width:${size}px;height:${size}px;background:${c}38;color:${c}">${esc((name.trim()[0] || "?").toUpperCase())}</div>`; }

// ---------------------------------------------------------------- crypto (same format as the Android app)
async function pbkdf2(secret, salt, iter) {
  const k = await crypto.subtle.importKey("raw", enc.encode(secret), "PBKDF2", false, ["deriveBits"]);
  return new Uint8Array(await crypto.subtle.deriveBits({ name: "PBKDF2", hash: "SHA-256", salt, iterations: iter }, k, 256));
}
async function gcmOpen(rawKey, iv, ct, aad) {
  const k = rawKey instanceof CryptoKey ? rawKey : await crypto.subtle.importKey("raw", rawKey, "AES-GCM", false, ["decrypt"]);
  return new Uint8Array(await crypto.subtle.decrypt({ name: "AES-GCM", iv, additionalData: enc.encode(aad), tagLength: 128 }, k, ct));
}
async function gcmSeal(key, plain, aad) {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = await crypto.subtle.encrypt({ name: "AES-GCM", iv, additionalData: enc.encode(aad), tagLength: 128 }, key, plain);
  return { iv: b64(iv), ct: b64(ct) };
}
const normCode = (s) => s.toUpperCase().replace(/[^A-Z0-9]/g, "").replace(/O/g, "0").replace(/[IL]/g, "1");
async function unwrapBlob(o, secret) {
  const tryOpen = async (salt, iter, iv, ct, pw) => {
    try { const kek = await pbkdf2(pw, unb64(salt), iter); return await gcmOpen(kek, unb64(iv), unb64(ct), "dek"); } catch { return null; }
  };
  let raw = await tryOpen(o.salt, o.iter, o.wIv, o.wCt, secret);
  if (!raw && o.rCt) raw = await tryOpen(o.rSalt, o.rIter, o.rIv, o.rCt, normCode(secret));
  if (!raw) return null;
  const key = await crypto.subtle.importKey("raw", raw, "AES-GCM", false, ["encrypt", "decrypt"]);
  raw.fill(0);
  return key;
}
async function openBlob(o, key) {
  const plain = await gcmOpen(key, unb64(o.iv), unb64(o.ct), "backup");
  const j = JSON.parse(dec.decode(plain));
  return { entries: j.entries || [], tomb: j.deleted || {} };
}
async function sealBlob() {
  const payload = enc.encode(JSON.stringify({ entries: S.entries, deleted: S.tomb }));
  const s = await gcmSeal(S.dek, payload, "backup");
  return Object.assign({}, S.blob, { iv: s.iv, ct: s.ct, count: S.entries.length, created: Date.now() });
}

// ---------------------------------------------------------------- supabase
async function api(method, path, body, auth) {
  const h = { apikey: KEY, "Content-Type": "application/json", Authorization: "Bearer " + (auth ? await token() : KEY) };
  const r = await fetch(SB + path, { method, headers: h, body: body ? JSON.stringify(body) : undefined });
  const text = await r.text(); let j = null; try { j = text ? JSON.parse(text) : null; } catch { }
  if (!r.ok) {
    const m = (j && (j.msg || j.message || j.error_description)) || "";
    if (r.status === 429 || /rate/i.test(m)) throw new Error("נשלחו יותר מדי מיילים. נסה שוב בעוד כמה דקות");
    if (/expired|invalid/i.test(m)) throw new Error("הקוד שגוי או שפג תוקפו");
    throw new Error("שגיאה " + r.status + (m ? ": " + m : ""));
  }
  return j;
}
function storeSession(j) {
  S.access = j.access_token; S.refresh = j.refresh_token; S.exp = Date.now() + (j.expires_in || 3600) * 1000 - 60000;
  if (j.user && j.user.id) S.uid = j.user.id;
  sessionStorage.setItem("mv_refresh", S.refresh); sessionStorage.setItem("mv_uid", S.uid);
}
async function token() {
  if (S.access && Date.now() < S.exp) return S.access;
  const r = await fetch(SB + "/auth/v1/token?grant_type=refresh_token", { method: "POST", headers: { apikey: KEY, "Content-Type": "application/json" }, body: JSON.stringify({ refresh_token: S.refresh }) });
  if (!r.ok) { logout(); throw new Error("החיבור פג – התחבר מחדש"); }
  storeSession(await r.json()); return S.access;
}
async function fetchRemote() {
  const rows = await api("GET", "/rest/v1/vault_sync?select=blob,version&user_id=eq." + S.uid, null, true);
  if (!rows || !rows.length) return null;
  return { blob: JSON.parse(rows[0].blob), version: rows[0].version };
}
function logout() {
  sessionStorage.removeItem("mv_refresh"); sessionStorage.removeItem("mv_uid");
  S.refresh = ""; S.access = ""; S.uid = ""; lock(); renderLogin();
}

// ---------------------------------------------------------------- merge + sync (same rules as the app)
function merge(a, b) {
  const tomb = Object.assign({}, a.tomb);
  for (const [k, v] of Object.entries(b.tomb)) if (v > (tomb[k] || 0)) tomb[k] = v;
  const byId = new Map();
  for (const e of [...a.entries, ...b.entries]) { const c = byId.get(e.id); if (!c || e.updated > c.updated) byId.set(e.id, e); }
  const cutoff = Date.now() - 180 * 86400000;
  for (const k of Object.keys(tomb)) if (tomb[k] < cutoff) delete tomb[k];
  return { entries: [...byId.values()].filter(e => (tomb[e.id] ?? -1) < e.updated), tomb };
}
let syncTimer = null;
function scheduleSync() { S.dirty = true; clearTimeout(syncTimer); syncTimer = setTimeout(syncNow, 800); renderSync(); }
async function syncNow() {
  if (!S.dek || S.syncing) return;
  S.syncing = true; S.syncErr = ""; renderSync();
  try {
    for (let i = 0; i < 4; i++) {
      if (S.dirty) {
        const blob = await sealBlob();
        const v = await api("POST", "/rest/v1/rpc/vault_push", { p_blob: JSON.stringify(blob), p_expected: S.version, p_device: "אתר – " + navigator.platform }, true);
        if (v !== null && v !== undefined) { S.version = v; S.blob = blob; S.dirty = false; break; }
      }
      const r = await fetchRemote();
      if (!r) { S.version = null; S.dirty = true; continue; }
      const rd = await openBlob(r.blob, S.dek);
      const m = merge({ entries: S.entries, tomb: S.tomb }, rd);
      S.entries = m.entries; S.tomb = m.tomb; S.version = r.version;
      if ((r.blob.kUpdated || 0) >= (S.blob.kUpdated || 0)) S.blob = r.blob;
      if (!S.dirty) break;
    }
    if (S.dirty) throw new Error("הסנכרון נכשל – נסה שוב");
  } catch (e) { S.syncErr = e.message; }
  S.syncing = false; render();
}

// ---------------------------------------------------------------- TOTP
function base32(s) {
  const A = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"; s = s.toUpperCase().replace(/[\s=-]/g, "");
  let bits = 0, val = 0; const out = [];
  for (const c of s) { const i = A.indexOf(c); if (i < 0) return null; val = (val << 5) | i; bits += 5; if (bits >= 8) { out.push((val >>> (bits - 8)) & 255); bits -= 8; } }
  return out.length ? new Uint8Array(out) : null;
}
function totpParams(s) {
  s = (s || "").trim(); if (!s) return null;
  if (/^otpauth:\/\//i.test(s)) {
    try {
      const u = new URL(s); const q = u.searchParams; const sec = base32(q.get("secret") || ""); if (!sec) return null;
      const alg = (q.get("algorithm") || "SHA1").toUpperCase();
      return { secret: sec, digits: +q.get("digits") || 6, period: +q.get("period") || 30, hash: alg === "SHA256" ? "SHA-256" : alg === "SHA512" ? "SHA-512" : "SHA-1" };
    } catch { return null; }
  }
  const sec = base32(s); return sec ? { secret: sec, digits: 6, period: 30, hash: "SHA-1" } : null;
}
async function totp(p, now = Date.now()) {
  let ctr = Math.floor(now / 1000 / p.period); const msg = new Uint8Array(8);
  for (let i = 7; i >= 0; i--) { msg[i] = ctr & 255; ctr = Math.floor(ctr / 256); }
  const k = await crypto.subtle.importKey("raw", p.secret, { name: "HMAC", hash: p.hash }, false, ["sign"]);
  const h = new Uint8Array(await crypto.subtle.sign("HMAC", k, msg)); const o = h[h.length - 1] & 15;
  const bin = ((h[o] & 127) << 24) | (h[o + 1] << 16) | (h[o + 2] << 8) | h[o + 3];
  return String(bin % 10 ** p.digits).padStart(p.digits, "0");
}

// ---------------------------------------------------------------- password tools
function gen(len, o) {
  const sets = [o.upper && "ABCDEFGHJKMNPQRSTUVWXYZ" + (o.amb ? "" : "ILO"), o.lower && "abcdefghijkmnpqrstuvwxyz" + (o.amb ? "" : "lo"),
    o.digits && "23456789" + (o.amb ? "" : "01"), o.symbols && "!@#$%^&*()-_=+[]{};:,.?/"].filter(Boolean);
  if (!sets.length) sets.push("abcdefghijkmnpqrstuvwxyz");
  const all = sets.join(""); const rnd = (n) => { const a = new Uint32Array(1); let x; do { crypto.getRandomValues(a); x = a[0]; } while (x >= 4294967296 - (4294967296 % n)); return x % n; };
  const out = sets.map(s => s[rnd(s.length)]); while (out.length < len) out.push(all[rnd(all.length)]);
  for (let i = out.length - 1; i > 0; i--) { const j = rnd(i + 1); [out[i], out[j]] = [out[j], out[i]]; }
  return out.join("");
}
function bits(pw) {
  if (!pw) return 0; let pool = 0;
  if (/[a-z]/.test(pw)) pool += 26; if (/[A-Z]/.test(pw)) pool += 26; if (/\d/.test(pw)) pool += 10;
  if (/[^A-Za-z0-9\u0080-￿]/.test(pw)) pool += 33; if (/[\u0080-￿]/.test(pw)) pool += 40;
  let b = pw.length * Math.log2(Math.max(pool, 2)); const u = new Set(pw).size;
  if (u <= 2) b = Math.min(b, 8); else if (u < pw.length / 2) b *= .6;
  if (/password|passw0rd|qwerty|123456|111111|abc123|admin|welcome|letmein|iloveyou|shalom|israel|1q2w3e|asdf|zxcv/i.test(pw)) b = Math.min(b, 24);
  if (/^\d+$/.test(pw)) b = Math.min(b, pw.length * 3.32);
  return b;
}
const score = (pw) => { const b = bits(pw); return b < 28 ? 0 : b < 40 ? 1 : b < 60 ? 2 : b < 80 ? 3 : 4; };
const LABELS = ["חלשה מאוד", "חלשה", "בינונית", "חזקה", "חזקה מאוד"], SC = ["#E5484D", "#F06A3C", "#F5A524", "#7CC46A", "#30A46C"];
const strength = (pw) => { if (!pw) return ""; const s = score(pw); return `<div class="bar">${[0, 1, 2, 3, 4].map(i => `<i style="background:${i <= s ? SC[s] : ""}"></i>`).join("")}</div><div style="color:${SC[s]};font-size:12px;margin-top:4px">חוזק: ${LABELS[s]} · ${Math.round(bits(pw))} ביט</div>`; };

// ---------------------------------------------------------------- clipboard
let clipTimer = null;
async function copy(text, label) {
  try { await navigator.clipboard.writeText(text); toast(label + " הועתק · יימחק בעוד 30 שניות"); } catch { toast("ההעתקה נכשלה"); return; }
  clearTimeout(clipTimer); clipTimer = setTimeout(() => navigator.clipboard.writeText("").catch(() => { }), CLIP_MS);
}

// ---------------------------------------------------------------- lock
function lock() { S.dek = null; S.entries = []; S.tomb = {}; S.blob = null; S.sel = null; S.version = null; S.dirty = false; }
["mousemove", "keydown", "click", "scroll", "touchstart"].forEach(ev => addEventListener(ev, () => S.lastAct = Date.now(), { passive: true }));
setInterval(() => { if (S.dek && Date.now() - S.lastAct > LOCK_MS && !S.dirty) { lock(); renderUnlock("ננעל אחרי 5 דקות בלי פעילות"); } }, 5000);

// ---------------------------------------------------------------- screens
const LOGO = `<div class="logo"><svg width="40" height="40" viewBox="0 0 108 108"><path fill="#2BB3A3" fill-rule="evenodd" d="M54,20 L80,30 L80,52 C80,70 68,83 54,89 C40,83 28,70 28,52 L28,30 Z M54,42 C49.6,42 46,45.6 46,50 C46,53 47.6,55.5 50,56.9 L48.3,68 L59.7,68 L58,56.9 C60.4,55.5 62,53 62,50 C62,45.6 58.4,42 54,42 Z"/></svg></div>`;

const SITE = location.origin + location.pathname;
function renderLogin(msg = "") {
  let sent = false;
  root.innerHTML = `<div class="center"><div class="box">${LOGO}<h1>הכספת שלי</h1><p class="muted">התחברות לחשבון הסנכרון. נשלח אליך קישור כניסה במייל.</p>
    <div id="step"></div><div class="err" id="err">${esc(msg)}</div>
    <p class="muted" style="font-size:12px;margin-top:18px">הכל מפוענח רק בדפדפן הזה. השרת רואה רק מידע מוצפן.</p></div></div>`;
  const step = document.getElementById("step"), err = document.getElementById("err");
  const draw = () => {
    step.innerHTML = !sent
      ? `<input id="em" class="ltr" type="email" placeholder="מייל" value="${esc(S.email)}" autocomplete="email"><button id="go">שלח קישור כניסה</button>`
      : `<p>📧 שלחנו מייל ל-<span class="ltr">${esc(S.email)}</span><br><span class="muted">(נושא: "Your sign-in link", בדוק גם בספאם)</span></p><p class="muted">פתח אותו <b>במחשב הזה</b> ולחץ על <b>Sign in</b> – האתר ייפתח מחובר.</p><button class="link" id="back">שינוי מייל / שליחה מחדש</button>`;
    if (sent) { document.getElementById("back").onclick = () => { sent = false; draw(); }; return; }
    const go = document.getElementById("go"), inp = document.getElementById("em");
    inp.focus(); inp.onkeydown = (e) => { if (e.key === "Enter") go.click(); };
    go.onclick = async () => {
      go.disabled = true; err.textContent = "";
      try {
        S.email = inp.value.trim(); if (!S.email.includes("@")) throw new Error("כתובת מייל לא תקינה");
        localStorage.setItem("mv_email", S.email);
        localStorage.setItem("mv_link_req", String(Date.now()));
        await api("POST", "/auth/v1/otp?redirect_to=" + encodeURIComponent(SITE), { email: S.email, create_user: false });
        sent = true; draw(); return;
      } catch (e) {
        err.textContent = /signups not allowed|not found/i.test(e.message) ? "אין חשבון עם המייל הזה. הפעל קודם סנכרון באפליקציה בטלפון." : e.message;
      }
      go.disabled = false;
    };
  };
  draw();
}

/** Coming back from the email link: #access_token=…&refresh_token=… */
function takeLinkLogin() {
  const h = new URLSearchParams(location.hash.slice(1) || location.search.slice(1));
  if (!h.get("access_token") && !h.get("error_description")) return null;
  history.replaceState(null, "", SITE);
  if (h.get("error_description")) return /expired|invalid/i.test(h.get("error_description")) ? "הקישור כבר שומש או שפג תוקפו – שלח קישור חדש" : h.get("error_description");
  try {
    const claims = JSON.parse(atob(h.get("access_token").split(".")[1].replace(/-/g, "+").replace(/_/g, "/")));
    // a link nobody asked for from this browser, or for another address → ask before using it
    const asked = Date.now() - (+localStorage.getItem("mv_link_req") || 0) < 2 * 3600 * 1000;
    const same = (claims.email || "").toLowerCase() === (localStorage.getItem("mv_email") || "").toLowerCase();
    localStorage.removeItem("mv_link_req");
    if ((!asked || !same) && !confirm(`להתחבר לחשבון ${claims.email || "לא ידוע"}?\n\n` +
        (!asked ? "לא ביקשת קישור כניסה מהדפדפן הזה בשעתיים האחרונות." : "זה לא המייל שהקלדת.") + "\nאם לא אתה לחצת על הקישור – בחר ביטול."))
      return "החיבור בוטל";
    storeSession({ access_token: h.get("access_token"), refresh_token: h.get("refresh_token"), expires_in: +h.get("expires_in") || 3600, user: { id: claims.sub } });
    if (claims.email) { S.email = claims.email; localStorage.setItem("mv_email", S.email); }
    return "";
  } catch { return "הקישור לא תקין"; }
}

async function loadRemote() {
  root.innerHTML = `<div class="center"><div class="box">${LOGO}<p class="muted">טוען…</p></div></div>`;
  try {
    const r = await fetchRemote();
    if (!r) { root.innerHTML = `<div class="center"><div class="box">${LOGO}<h1>אין עדיין כספת בחשבון</h1><p class="muted">באפליקציה בטלפון: הגדרות ← סנכרון בין מכשירים ← הפעלת סנכרון.</p><button id="re">בדוק שוב</button><button class="ghost" id="lo">התנתקות</button></div></div>`;
      document.getElementById("re").onclick = loadRemote; document.getElementById("lo").onclick = logout; return; }
    S.blob = r.blob; S.version = r.version; renderUnlock();
  } catch (e) { renderLogin(e.message); }
}

function renderUnlock(msg = "") {
  root.innerHTML = `<div class="center"><div class="box">${LOGO}<h1>הכספת נעולה</h1><p class="muted ltr" style="text-align:center">${esc(S.email)}</p>
    <input id="pw" type="password" placeholder="סיסמה ראשית או קוד שחזור" autocomplete="current-password"><button id="go">פתיחה</button>
    <div class="err" id="err">${esc(msg)}</div><button class="link" id="lo">התנתקות מהחשבון</button></div></div>`;
  const pw = document.getElementById("pw"), go = document.getElementById("go"), err = document.getElementById("err");
  pw.focus(); pw.onkeydown = (e) => { if (e.key === "Enter") go.click(); };
  document.getElementById("lo").onclick = logout;
  go.onclick = async () => {
    if (!pw.value) return; go.disabled = true; go.textContent = "פותח…"; err.textContent = "";
    try {
      if (!S.blob) { const r = await fetchRemote(); S.blob = r.blob; S.version = r.version; }
      const key = await unwrapBlob(S.blob, pw.value);
      if (!key) throw new Error("הסיסמה או קוד השחזור לא נכונים");
      pw.value = "";
      const d = await openBlob(S.blob, key);
      S.dek = key; S.entries = d.entries; S.tomb = d.tomb; S.lastAct = Date.now(); S.tab = "vault";
      render();
    } catch (e) { err.textContent = e.message; go.disabled = false; go.textContent = "פתיחה"; }
  };
}

// ---------------------------------------------------------------- main UI
let codeTicker = null;
function render() {
  if (!S.dek) return renderUnlock();
  clearInterval(codeTicker);
  root.innerHTML = `<div class="app ${S.sel || S.tab === "gen" ? "detail" : ""}" id="app"><div class="side">
    <div class="top"><h2>הכספת שלי</h2><button class="icon" id="add" title="הוספה">＋ הוספה</button><button class="icon" id="lk" title="נעילה">🔒</button></div>
    <div class="tabs">${[["vault", "סיסמאות"], ["codes", "קודי 2FA"], ["gen", "מחולל"]].map(([k, t]) => `<button class="tab ${S.tab === k ? "on" : ""}" data-tab="${k}">${t}</button>`).join("")}</div>
    ${S.tab === "gen" ? "" : `<div class="search"><input id="q" placeholder="🔍 חיפוש…" value="${esc(S.q)}"></div>`}
    <div class="list" id="list"></div><div class="sync" id="sync"></div></div><div class="main" id="main"></div></div>`;
  document.getElementById("lk").onclick = () => { lock(); renderUnlock(); };
  document.getElementById("add").onclick = () => editDialog(null);
  root.querySelectorAll("[data-tab]").forEach(b => b.onclick = () => { S.tab = b.dataset.tab; S.sel = null; render(); });
  const q = document.getElementById("q");
  if (q) q.oninput = () => { S.q = q.value; drawList(); };
  drawList(); drawMain(); renderSync();
}

function filtered() {
  const q = S.q.trim().toLowerCase();
  return S.entries.filter(e => (S.tab !== "codes" || e.totp) && (!q || [e.title, e.username, e.url, e.pkg, e.notes].some(x => (x || "").toLowerCase().includes(q))))
    .sort((a, b) => (b.fav ? 1 : 0) - (a.fav ? 1 : 0) || title(a).localeCompare(title(b), "he"));
}

function drawList() {
  const list = document.getElementById("list");
  if (S.tab === "gen") { list.innerHTML = ""; return; }
  const items = filtered();
  list.innerHTML = items.length ? "" : `<p class="muted" style="padding:16px">${S.entries.length ? "לא נמצאו תוצאות" : "הכספת ריקה"}</p>`;
  for (const e of items) {
    const row = $(`<div class="row ${S.sel === e.id ? "sel" : ""}">${avatar(title(e))}<div class="grow"><div class="t ell">${esc(title(e))}${e.fav ? ' <span style="color:var(--warn)">★</span>' : ""}${e.totp ? ' <span style="color:var(--accent)">⏱</span>' : ""}</div><div class="u ell ltr">${esc(e.username)}</div></div>${e.password ? `<button class="icon" title="העתק סיסמה">⧉</button>` : ""}</div>`);
    row.onclick = () => { S.sel = e.id; render(); };
    const b = row.querySelector("button"); if (b) b.onclick = (ev) => { ev.stopPropagation(); copy(e.password, "הסיסמה"); };
    list.append(row);
  }
}

function field(label, value, { secret = false, mono = false, link = false } = {}) {
  const id = "f" + Math.random().toString(36).slice(2);
  const shown = secret ? "••••••••••••" : esc(value);
  return `<div class="field"><div class="grow"><div class="k">${label}</div><div class="v ltr ${mono || secret ? "mono" : ""}" id="${id}">${shown}</div></div>
    ${secret ? `<button class="icon" data-reveal="${id}">👁</button>` : ""}${link ? `<button class="icon" data-open="${esc(value)}">↗</button>` : ""}<button class="icon" data-copy="${id}">⧉</button></div>`;
}

function drawMain() {
  const main = document.getElementById("main");
  if (S.tab === "gen") return drawGen(main);
  const e = S.entries.find(x => x.id === S.sel);
  if (!e) { main.innerHTML = `<div class="empty">${S.tab === "codes" ? "קודי האימות מתעדכנים כל 30 שניות. בחר חשבון." : "בחר רשומה מהרשימה"}</div>`; return; }
  const vals = {};
  main.innerHTML = `<button class="icon" id="back" style="margin-bottom:8px">→ חזרה</button>
    <div style="display:flex;align-items:center;gap:14px;margin-bottom:16px">${avatar(title(e), 56)}<div class="grow"><div style="font-size:21px;font-weight:700">${esc(title(e))}</div><div class="muted ltr">${esc(hostOf(e.url))}</div></div>
    <button class="icon" id="fav" title="מועדף" style="font-size:20px;color:${e.fav ? "var(--warn)" : ""}">${e.fav ? "★" : "☆"}</button><button class="icon" id="ed">✎ עריכה</button><button class="icon" id="del" style="color:var(--danger)">🗑</button></div>
    <div class="card">${e.username ? field("שם משתמש", e.username) : ""}${e.password ? field("סיסמה", e.password, { secret: true }) + strength(e.password) : ""}${!e.username && !e.password ? '<span class="muted">אין שם משתמש או סיסמה</span>' : ""}</div>
    ${e.totp ? `<div class="card"><div class="k muted" style="font-size:12px">קוד אימות (2FA)</div><div style="display:flex;align-items:center;gap:12px"><div class="code grow" id="code">------</div><div class="ring" id="ring"><i id="left"></i></div><button class="icon" id="cc">⧉</button></div></div>` : ""}
    ${e.url || e.pkg ? `<div class="card">${e.url ? field("אתר", e.url, { link: true }) : ""}${e.pkg ? field("אפליקציה", e.pkg, { mono: true }) : ""}</div>` : ""}
    ${e.notes ? `<div class="card"><div class="muted" style="font-size:12px">הערות</div><div style="white-space:pre-wrap">${esc(e.notes)}</div></div>` : ""}
    ${(e.history || []).length ? `<div class="card"><div class="muted" style="font-size:12px;margin-bottom:4px">סיסמאות קודמות</div>${e.history.map(h => field("עד " + new Date(h.t).toLocaleDateString("he-IL"), h.p, { secret: true })).join("")}</div>` : ""}
    <p class="muted" style="font-size:12px">נוצר ${new Date(e.created).toLocaleDateString("he-IL")} · עודכן ${new Date(e.updated).toLocaleDateString("he-IL")}</p>`;
  // values for copy / reveal
  main.querySelectorAll(".field").forEach(f => { const v = f.querySelector(".v"); vals[v.id] = null; });
  const raw = [];
  if (e.username) raw.push(e.username); if (e.password) raw.push(e.password); if (e.url) raw.push(e.url); if (e.pkg) raw.push(e.pkg);
  (e.history || []).forEach(h => raw.push(h.p));
  main.querySelectorAll(".field .v").forEach((v, i) => vals[v.id] = raw[i]);
  main.querySelectorAll("[data-copy]").forEach(b => b.onclick = () => copy(vals[b.dataset.copy], b.closest(".field").querySelector(".k").textContent));
  main.querySelectorAll("[data-reveal]").forEach(b => b.onclick = () => { const v = document.getElementById(b.dataset.reveal); const hidden = v.textContent.startsWith("•"); v.textContent = hidden ? vals[b.dataset.reveal] : "••••••••••••"; });
  main.querySelectorAll("[data-open]").forEach(b => b.onclick = () => { const u = b.dataset.open; window.open(u.includes("://") ? u : "https://" + u, "_blank", "noopener,noreferrer"); });
  document.getElementById("back").onclick = () => { S.sel = null; render(); };
  document.getElementById("ed").onclick = () => editDialog(e);
  document.getElementById("fav").onclick = () => { upsert(Object.assign({}, e, { fav: !e.fav, updated: Date.now() })); };
  document.getElementById("del").onclick = () => confirmDialog(`למחוק את "${title(e)}"?`, "המחיקה תגיע גם לטלפון.", "מחק", () => {
    S.entries = S.entries.filter(x => x.id !== e.id); S.tomb[e.id] = Date.now(); S.sel = null; render(); scheduleSync();
  });
  if (e.totp) {
    const p = totpParams(e.totp);
    const tick = async () => {
      const c = document.getElementById("code"); if (!c || !p) { if (c) c.textContent = "קוד לא תקין"; return; }
      const code = await totp(p); const left = p.period - Math.floor(Date.now() / 1000) % p.period;
      c.textContent = code.length === 6 ? code.slice(0, 3) + " " + code.slice(3) : code; c.style.color = left <= 5 ? "var(--danger)" : "";
      const col = left <= 5 ? "#E5484D" : "#2BB3A3"; document.getElementById("ring").style.background = `conic-gradient(${col} 0 ${left / p.period * 100}%, #2A3C5C 0)`;
      document.getElementById("left").textContent = left; c.dataset.code = code;
    };
    tick(); codeTicker = setInterval(tick, 1000);
    document.getElementById("cc").onclick = () => copy(document.getElementById("code").dataset.code, "הקוד");
  }
}

let genOpts = { len: 20, upper: true, lower: true, digits: true, symbols: true, amb: true };
function drawGen(main) {
  const pw = gen(genOpts.len, genOpts);
  main.innerHTML = `<div style="max-width:560px"><h2 style="margin-top:0">מחולל סיסמאות</h2><div class="card"><div class="gen">${esc(pw)}</div>${strength(pw)}
    <div class="actions"><button id="gc">העתק</button><button class="ghost" id="gr">חדשה</button></div></div>
    <div class="card"><label>אורך: <b id="ln">${genOpts.len}</b> תווים</label><input type="range" min="8" max="64" value="${genOpts.len}" id="len" style="padding:0">
    ${[["upper", "אותיות גדולות A-Z"], ["lower", "אותיות קטנות a-z"], ["digits", "ספרות 0-9"], ["symbols", "סימנים !@#$"], ["amb", "בלי תווים מבלבלים (l, 1, O, 0)"]].map(([k, t]) => `<label class="chk" style="color:var(--text);font-size:15px"><input type="checkbox" data-o="${k}" ${genOpts[k] ? "checked" : ""}> ${t}</label>`).join("")}</div></div>`;
  document.getElementById("gc").onclick = () => copy(pw, "הסיסמה");
  document.getElementById("gr").onclick = () => drawGen(main);
  const len = document.getElementById("len"); len.oninput = () => { genOpts.len = +len.value; drawGen(main); };
  main.querySelectorAll("[data-o]").forEach(c => c.onchange = () => { genOpts[c.dataset.o] = c.checked; drawGen(main); });
}

function renderSync() {
  const n = document.getElementById("sync"); if (!n) return;
  n.innerHTML = S.syncing ? "⟳ מסנכרן…" : S.syncErr ? `<span style="color:var(--warn)">⚠ ${esc(S.syncErr)}</span> <button class="link" id="rs">נסה שוב</button>` : S.dirty ? "ממתין לסנכרון…" : `☁ מסונכרן · <span class="ltr">${esc(S.email)}</span> · <button class="link" id="rs" style="padding:0">רענון</button> · <button class="link" id="lo" style="padding:0">התנתקות</button>`;
  const rs = document.getElementById("rs"); if (rs) rs.onclick = () => { S.syncErr = ""; syncNow(); };
  const lo = document.getElementById("lo"); if (lo) lo.onclick = logout;
}

function upsert(e) {
  const i = S.entries.findIndex(x => x.id === e.id);
  if (i >= 0) S.entries[i] = e; else S.entries.push(e);
  S.sel = e.id; render(); scheduleSync();
}

function confirmDialog(t, sub, ok, fn) {
  const d = $(`<div class="overlay"><div class="dialog" style="max-width:420px"><h3>${esc(t)}</h3><p class="muted">${esc(sub)}</p><div class="actions"><button class="danger" id="ok">${esc(ok)}</button><button class="ghost" id="no">ביטול</button></div></div></div>`);
  document.body.append(d); d.querySelector("#no").onclick = () => d.remove(); d.querySelector("#ok").onclick = () => { d.remove(); fn(); };
}

function editDialog(e) {
  const isNew = !e; e = e || {};
  const d = $(`<div class="overlay"><div class="dialog"><h3>${isNew ? "רשומה חדשה" : "עריכה"}</h3>
    <label>שם (למשל: בנק הפועלים)</label><input id="t" value="${esc(e.title)}">
    <label>שם משתמש / אימייל</label><input id="u" class="ltr" value="${esc(e.username)}" autocomplete="off">
    <label>סיסמה</label><div style="display:flex;gap:6px"><input id="p" class="ltr mono" type="password" value="${esc(e.password)}" autocomplete="new-password"><button class="ghost" id="sh" type="button">👁</button><button class="ghost" id="g" type="button" title="צור סיסמה">🎲</button></div><div id="st"></div>
    <label>כתובת אתר</label><input id="w" class="ltr" value="${esc(e.url)}">
    <label>מפתח 2FA (Base32 או קישור otpauth)</label><input id="o" class="ltr mono" value="${esc(e.totp)}">
    <label>הערות</label><textarea id="n" rows="3">${esc(e.notes)}</textarea>
    <div class="err" id="err"></div><div class="actions"><button id="sv">שמירה</button><button class="ghost" id="cn">ביטול</button></div></div></div>`);
  document.body.append(d);
  const g = (id) => d.querySelector("#" + id);
  const st = () => g("st").innerHTML = strength(g("p").value); st(); g("p").oninput = st;
  g("sh").onclick = () => g("p").type = g("p").type === "password" ? "text" : "password";
  g("g").onclick = () => { g("p").value = gen(20, { upper: true, lower: true, digits: true, symbols: true, amb: true }); g("p").type = "text"; st(); };
  g("cn").onclick = () => d.remove();
  g("t").focus();
  g("sv").onclick = () => {
    const t = g("t").value.trim(), u = g("u").value.trim(), p = g("p").value, w = g("w").value.trim(), o = g("o").value.trim(), n = g("n").value;
    if (!t && !w && !u) { g("err").textContent = "צריך לפחות שם, אתר או שם משתמש"; return; }
    if (o && !totpParams(o)) { g("err").textContent = "מפתח ה-2FA לא תקין"; return; }
    const now = Date.now();
    let history = e.history || [];
    if (!isNew && e.password && e.password !== p) history = [{ p: e.password, t: now }, ...history].slice(0, 10);
    const out = Object.assign({}, e, { id: e.id || crypto.randomUUID(), title: t, username: u, password: p, url: w, notes: n, totp: o,
      pkg: e.pkg || "", fav: !!e.fav, created: e.created || now, updated: now, history });
    d.remove(); upsert(out);
  };
}

// ---------------------------------------------------------------- start
if (!crypto.subtle) root.innerHTML = `<div class="center"><div class="box"><h1>הדפדפן לא נתמך</h1><p class="muted">יש לפתוח את האתר בכתובת https.</p></div></div>`;
else {
  localStorage.removeItem("mv_refresh"); localStorage.removeItem("mv_uid"); // old versions kept it here
  const r = takeLinkLogin();
  if (r) renderLogin(r); else if (S.refresh) loadRemote(); else renderLogin();
}
addEventListener("beforeunload", (ev) => { if (S.dirty) { ev.preventDefault(); ev.returnValue = ""; } });
