/**
 * Screenplay Standalone Edge Gateway (Cloudflare Worker, zero dependencies).
 *
 * Implements the exact same REST API as `wrapper/moviebox_wrapper/main.py`:
 *   GET /health
 *   GET /discover/tabs?tab_id=1&version=0
 *   GET /search/rank
 *   GET /search?q=...&page=1&per_page=20&type=1|2
 *   GET /titles/{subjectId}
 *   GET /titles/{subjectId}/seasons
 *   GET /titles/{subjectId}/episodes?season=1&start=1&end=100
 *   GET /titles/{subjectId}/stream?season=0&episode=0
 *   GET /titles/{subjectId}/download?season=0&episode=0
 *   GET /titles/{subjectId}/subtitles?season=1&episode=1
 *   GET /proxy/media?url=...   (Range-aware relay with Referer: https://officialmoviebox.com/)
 *
 * Deploy free to Cloudflare Workers:
 *   cd worker && npx wrangler deploy
 */

const GATEWAY_SECRET_B64 = "76iRl07s0xSN9jqmEWAt79EBJZulIQIsV64FZr2O";
const MOBILE_HOST = "https://api6.aoneroom.com";
const MOBILE_HOST_PARAM = "api6.aoneroom.com";
const H5_HOSTS = ["https://officialmoviebox.com", "https://h5-api.aoneroom.com"];
const APP_PACKAGE = "com.community.oneroom";
const APP_VERSION = "4.0.05.1217.03";
const APP_VERSION_CODE = 50020142;
const MOBILE_UA = `MovieBox/${APP_VERSION} (Android 14; Pixel 8 Pro)`;
const DESKTOP_UA =
  "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/126.0.0.0 Safari/537.36";

const MEDIA_ALLOW_SUFFIXES = [
  "aoneroom.com",
  "aliyuncs.com",
  "akamaized.net",
  "cloudcdn.net",
  "hakunaymatata.com",
  "cloudfront.net",
];

const BASE62_ALPHABET =
  "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";

const FORWARD_MEDIA_HEADERS = [
  "content-range",
  "content-length",
  "accept-ranges",
  "content-type",
  "etag",
  "last-modified",
];

// ── Minimal Pure-JS MD5 + HMAC-MD5 (for upstream x-tr-signature v2) ─────────
function md5Bytes(inputBytes) {
  const s = [
    7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
    5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
    4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
    6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21,
  ];
  const K = new Uint32Array(64);
  for (let i = 0; i < 64; i++) {
    K[i] = Math.floor(Math.abs(Math.sin(i + 1)) * 0x100000000) >>> 0;
  }

  const origLen = inputBytes.length;
  const padLen = ((56 - ((origLen + 1) % 64)) + 64) % 64;
  const totalLen = origLen + 1 + padLen + 8;
  const buf = new Uint8Array(totalLen);
  buf.set(inputBytes, 0);
  buf[origLen] = 0x80;
  const bitLen = BigInt(origLen) * 8n;
  const view = new DataView(buf.buffer);
  view.setUint32(totalLen - 8, Number(bitLen & 0xffffffffn), true);
  view.setUint32(totalLen - 4, Number((bitLen >> 32n) & 0xffffffffn), true);

  let a0 = 0x67452301;
  let b0 = 0xefcdab89;
  let c0 = 0x98badcfe;
  let d0 = 0x10325476;

  for (let off = 0; off < totalLen; off += 64) {
    const M = new Uint32Array(16);
    for (let j = 0; j < 16; j++) M[j] = view.getUint32(off + j * 4, true);
    let A = a0, B = b0, C = c0, D = d0;
    for (let i = 0; i < 64; i++) {
      let F, g;
      if (i < 16) {
        F = (B & C) | (~B & D);
        g = i;
      } else if (i < 32) {
        F = (D & B) | (~D & C);
        g = (5 * i + 1) % 16;
      } else if (i < 48) {
        F = B ^ C ^ D;
        g = (3 * i + 5) % 16;
      } else {
        F = C ^ (B | ~D);
        g = (7 * i) % 16;
      }
      F = (F + A + K[i] + M[g]) >>> 0;
      A = D;
      D = C;
      C = B;
      B = (B + ((F << s[i]) | (F >>> (32 - s[i])))) >>> 0;
    }
    a0 = (a0 + A) >>> 0;
    b0 = (b0 + B) >>> 0;
    c0 = (c0 + C) >>> 0;
    d0 = (d0 + D) >>> 0;
  }

  const out = new Uint8Array(16);
  const ov = new DataView(out.buffer);
  ov.setUint32(0, a0, true);
  ov.setUint32(4, b0, true);
  ov.setUint32(8, c0, true);
  ov.setUint32(12, d0, true);
  return out;
}

function bytesToHex(bytes) {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

function bytesToB64(bytes) {
  let bin = "";
  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
  return btoa(bin);
}

function b64ToBytes(b64) {
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

function b64uEnc(bytes) {
  return bytesToB64(bytes).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function b64uDec(str) {
  const s = str.replace(/-/g, "+").replace(/_/g, "/");
  const pad = s.length % 4 === 0 ? "" : "=".repeat(4 - (s.length % 4));
  return b64ToBytes(s + pad);
}

function hmacMd5(keyBytes, msgBytes) {
  let key = keyBytes;
  if (key.length > 64) key = md5Bytes(key);
  const block = new Uint8Array(64);
  block.set(key, 0);
  const ipad = new Uint8Array(64);
  const opad = new Uint8Array(64);
  for (let i = 0; i < 64; i++) {
    ipad[i] = block[i] ^ 0x36;
    opad[i] = block[i] ^ 0x5c;
  }
  const inner = new Uint8Array(64 + msgBytes.length);
  inner.set(ipad, 0);
  inner.set(msgBytes, 64);
  const innerHash = md5Bytes(inner);
  const outer = new Uint8Array(64 + 16);
  outer.set(opad, 0);
  outer.set(innerHash, 64);
  return md5Bytes(outer);
}

const enc = new TextEncoder();
const dec = new TextDecoder();
const SECRET_BYTES = b64ToBytes(GATEWAY_SECRET_B64);

// ── Mobile BFF Client & Signing ─────────────────────────────────────────────
let cachedVisitorToken = "";
let cachedDeviceId = "";

function getDeviceId() {
  if (!cachedDeviceId) {
    cachedDeviceId = crypto.randomUUID().replace(/-/g, "");
  }
  return cachedDeviceId;
}

function generateClientToken(tsMs = Date.now()) {
  const s = String(tsMs);
  const rev = s.split("").reverse().join("");
  return `${s},${bytesToHex(md5Bytes(enc.encode(rev)))}`;
}

function generateClientInfo(deviceId) {
  return JSON.stringify({
    package_name: APP_PACKAGE,
    version_name: APP_VERSION,
    version_code: APP_VERSION_CODE,
    os: "android",
    os_version: "14",
    device_id: deviceId,
    install_store: "google_play",
    brand: "Google",
    model: "Pixel 8 Pro",
    system_language: "en",
    net: "WIFI",
    region: "US",
    timezone: "America/New_York",
    sp_code: "0",
  });
}

function canonicalQuery(params) {
  const sorted = Object.entries(params)
    .map(([k, v]) => [String(k), String(v)])
    .sort((a, b) => (a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : 0));
  return sorted
    .map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v)}`)
    .join("&");
}

function signMobileRequest(method, path, queryStr, headers, bodyBytes, tsMs = Date.now()) {
  const accept = headers.accept || "*/*";
  const ct = headers["content-type"] || "";
  const cl = bodyBytes && bodyBytes.length ? String(bodyBytes.length) : "";
  const bodyMd5 =
    bodyBytes && bodyBytes.length
      ? bytesToHex(md5Bytes(bodyBytes.slice(0, 102400)))
      : "";
  const fullPath = queryStr ? `${path}?${queryStr}` : path;
  const canonical = [method.toUpperCase(), accept, ct, cl, String(tsMs), bodyMd5, fullPath].join("\n");
  const sig = bytesToB64(hmacMd5(SECRET_BYTES, enc.encode(canonical)));
  return `${tsMs}|2|${sig}`;
}

async function mobileRequestRaw(method, path, params = {}, jsonBody = null) {
  const deviceId = getDeviceId();
  const clientToken = generateClientToken();
  const headers = {
    accept: "application/json, text/plain, */*",
    "User-Agent": MOBILE_UA,
    "X-Client-Info": generateClientInfo(deviceId),
    "X-Client-Status": "1",
    "X-Play-Mode": "2",
    "X-M-Version": APP_VERSION,
    Referer: `${MOBILE_HOST}/`,
    "x-tr-app": APP_PACKAGE,
    "x-tr-version": APP_VERSION,
    "x-tr-device": deviceId,
    "x-tr-region": "US",
  };
  if (cachedVisitorToken) {
    headers.Authorization = `Bearer ${cachedVisitorToken}`;
  } else {
    headers["X-Client-Token"] = clientToken;
    headers["x-client-token"] = clientToken;
    headers.token = clientToken;
  }

  let bodyBytes = null;
  if (jsonBody !== null) {
    bodyBytes = enc.encode(JSON.stringify(jsonBody));
    headers["content-type"] = "application/json";
    headers["content-length"] = String(bodyBytes.length);
  }

  const merged = { ...params };
  if (!("host" in merged)) merged.host = MOBILE_HOST_PARAM;
  const queryStr = canonicalQuery(merged);
  headers["x-tr-signature"] = signMobileRequest(method, path, queryStr, headers, bodyBytes);

  const url = `${MOBILE_HOST}${path}${queryStr ? `?${queryStr}` : ""}`;
  const resp = await fetch(url, {
    method: method.toUpperCase(),
    headers,
    body: bodyBytes || undefined,
  });

  const xUser = resp.headers.get("x-user");
  if (xUser) {
    try {
      const u = JSON.parse(xUser);
      if (u.token) cachedVisitorToken = u.token;
    } catch {
      // ignore
    }
  }
  const text = await resp.text();
  let data = {};
  try {
    data = text ? JSON.parse(text) : {};
  } catch {
    data = { raw: text };
  }
  return { status: resp.status, ok: resp.ok, data };
}

async function bootstrapVisitor(force = false) {
  if (cachedVisitorToken && !force) return;
  if (force) cachedVisitorToken = "";
  const r = await mobileRequestRaw("POST", "/wefeed-mobile-bff/user-api/visitor-login", {}, {
    deviceModel: "Pixel 8 Pro",
  });
  const token = r.data?.data?.token;
  if (token) cachedVisitorToken = token;
}

async function mobileRequest(method, path, params = {}, jsonBody = null) {
  if (method.toUpperCase() === "POST" && !cachedVisitorToken) {
    await bootstrapVisitor(false);
  }
  let res = await mobileRequestRaw(method, path, params, jsonBody);
  const code = Number(res.data?.code || 0);
  const msg = String(res.data?.message || "").toLowerCase();
  if (
    res.status === 401 ||
    res.status === 441 ||
    code === 401 ||
    code === 441 ||
    msg.includes("miss token") ||
    msg.includes("unauthorized")
  ) {
    await bootstrapVisitor(true);
    res = await mobileRequestRaw(method, path, params, jsonBody);
  }
  return res.data;
}

// ── Deterministic Base62 detailPath + H5 Encrypted Play/v2 (WebCrypto) ──────
function encodeSubjectIdToDetailPath(subjectId) {
  const raw = String(subjectId || "").trim();
  if (!raw || !/^\d+$/.test(raw)) return "";
  let n = BigInt(raw);
  if (n <= 0n) return "";
  let out = "";
  while (n > 0n) {
    out += BASE62_ALPHABET[Number(n % 62n)];
    n /= 62n;
  }
  return `video-${out}`;
}

function isDecoyUrl(url) {
  if (!url) return true;
  const u = String(url).toLowerCase();
  return [
    "b164fbfb4347792950bdfbfb563d39d9",
    "80da52722ee7de7a4303290af6783424",
    "macdn.aoneroom.com",
    "aoneroom.com/other",
    "/other/",
    "/upgrade/",
    "/notice/",
    "dummy",
    "decoy",
    "update_app",
    "app_update",
  ].some((p) => u.includes(p));
}

function isShortDecoy(url, durationSec, sizeBytes) {
  if (!url || isDecoyUrl(url)) return true;
  const u = String(url).toLowerCase();
  if (!u.includes(".mp4") && !u.includes(".mkv")) return false;
  if (Number(sizeBytes) === 824720) return true;
  if (durationSec > 0 && durationSec <= 45) return true;
  if (sizeBytes > 0 && sizeBytes <= 5_000_000) return true;
  return false;
}

async function hkdfSha256(ikmBytes, saltBytes, infoBytes) {
  const key = await crypto.subtle.importKey("raw", ikmBytes, "HKDF", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits(
    { name: "HKDF", hash: "SHA-256", salt: saltBytes, info: infoBytes },
    key,
    256
  );
  return new Uint8Array(bits);
}

async function buildFingerprint(baseUrl, detailPath) {
  const hash = new Uint8Array(
    await crypto.subtle.digest("SHA-256", enc.encode("Screenplay-Fingerprint-2026"))
  );
  const fp = {
    v: 1,
    d: {
      c: [b64uEnc(hash), true],
      g: [
        "Google Inc. (NVIDIA)",
        "ANGLE (NVIDIA, NVIDIA GeForce GTX 1080 Direct3D11 vs_5_0 ps_5_0)",
      ],
      h: 8,
      m: 8,
      s: [1920, 1080],
      t: "America/New_York",
      l: ["en-US", "en"],
      a: {
        b: [
          ["Chromium", "126"],
          ["Google Chrome", "126"],
        ],
        m: false,
        p: "Linux",
      },
      p: "Linux x86_64",
      w: false,
    },
    url: detailPath ? `${baseUrl}/detail/${detailPath}` : `${baseUrl}/`,
    pId: "ssr-movieboxId",
  };
  return b64uEnc(enc.encode(JSON.stringify(fp)));
}

function u32be(n) {
  const b = new Uint8Array(4);
  new DataView(b.buffer).setUint32(0, n, false);
  return b;
}

function concatBytes(parts) {
  const total = parts.reduce((acc, p) => acc + p.length, 0);
  const out = new Uint8Array(total);
  let off = 0;
  for (const p of parts) {
    out.set(p, off);
    off += p.length;
  }
  return out;
}

function buildPlaySignMessage(params, kid, reqId, tsSec) {
  const sorted = Object.entries(params).sort((a, b) => (a[0] < b[0] ? -1 : a[0] > b[0] ? 1 : 0));
  const parts = [enc.encode("wefeed-play-sign-v1"), u32be(sorted.length)];
  const lp = (s) => {
    const b = enc.encode(String(s));
    parts.push(u32be(b.length), b);
  };
  for (const [k, v] of sorted) {
    lp(k);
    lp(v);
  }
  lp(kid);
  lp(reqId);
  lp("1");
  lp(tsSec);
  return concatBytes(parts);
}

async function h5PlayV2(baseUrl, subjectId, season, episode, detailPath) {
  const kp = await crypto.subtle.generateKey({ name: "ECDH", namedCurve: "P-256" }, true, [
    "deriveBits",
  ]);
  const clientPubRaw = new Uint8Array(await crypto.subtle.exportKey("raw", kp.publicKey));

  const sessResp = await fetch(`${baseUrl}/wefeed-h5api-bff/play/crypto/session`, {
    method: "POST",
    headers: {
      Accept: "application/json",
      "Content-Type": "application/json",
      Origin: baseUrl,
      Referer: `${baseUrl}/`,
      "User-Agent": DESKTOP_UA,
    },
    body: JSON.stringify({ v: 1, client_public_key: b64uEnc(clientPubRaw) }),
  });
  if (!sessResp.ok) return null;
  const sessJson = await sessResp.json();
  if (sessJson.code !== 0) return null;

  const fp = await buildFingerprint(baseUrl, detailPath);
  const params = {
    subjectId: String(subjectId),
    se: String(season),
    ep: String(episode),
    detailPath,
    streamSignType: "1",
  };
  const qs = new URLSearchParams(params).toString();
  const headers = {
    Accept: "application/json",
    Origin: baseUrl,
    Referer: `${baseUrl}/detail/${detailPath}`,
    "User-Agent": DESKTOP_UA,
    "X-Client-Info": '{"timezone":"America/New_York"}',
    "X-Request-Lang": "en",
    "X-No-High-Risk-Restrict": "0",
    "X-Play-Fingerprint": fp,
  };

  if (sessJson.mode === "plaintext") {
    const r = await fetch(`${baseUrl}/wefeed-h5api-bff/subject/play/v2?${qs}`, { headers });
    return r.ok ? r.json() : null;
  }

  const c = sessJson.crypto;
  const srvPubBytes = b64uDec(c.server_public_key);
  const srvPubKey = await crypto.subtle.importKey(
    "raw",
    srvPubBytes,
    { name: "ECDH", namedCurve: "P-256" },
    false,
    []
  );
  const shared = new Uint8Array(
    await crypto.subtle.deriveBits({ name: "ECDH", public: srvPubKey }, kp.privateKey, 256)
  );
  const salt = b64uDec(c.salt);
  const aesKeyBytes = await hkdfSha256(
    shared,
    salt,
    enc.encode(JSON.stringify(["wefeed-play", 1, c.kid, c.site]))
  );
  const signKeyBytes = await hkdfSha256(
    shared,
    salt,
    enc.encode(JSON.stringify(["wefeed-play-sign", 1, c.kid, c.site]))
  );

  const reqId = b64uEnc(crypto.getRandomValues(new Uint8Array(16)));
  const tsSec = String(Number(c.server_time || Math.floor(Date.now() / 1000)));
  const signKey = await crypto.subtle.importKey(
    "raw",
    signKeyBytes,
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const sig = new Uint8Array(
    await crypto.subtle.sign("HMAC", signKey, buildPlaySignMessage(params, c.kid, reqId, tsSec))
  );

  headers["X-Play-Key-Id"] = c.kid;
  headers["X-Play-Request-Id"] = reqId;
  headers["X-Play-Sign-Version"] = "1";
  headers["X-Play-Timestamp"] = tsSec;
  headers["X-Play-Signature"] = b64uEnc(sig);

  const playResp = await fetch(`${baseUrl}/wefeed-h5api-bff/subject/play/v2?${qs}`, { headers });
  if (!playResp.ok) return null;
  const env = await playResp.json();
  if (env.code !== 0 || !env.data?.iv || !env.data?.ciphertext) return null;

  const aesKey = await crypto.subtle.importKey("raw", aesKeyBytes, "AES-GCM", false, ["decrypt"]);
  const aad = enc.encode(JSON.stringify([1, c.kid, c.site, reqId]));
  const plain = await crypto.subtle.decrypt(
    { name: "AES-GCM", iv: b64uDec(env.data.iv), additionalData: aad, tagLength: 128 },
    aesKey,
    b64uDec(env.data.ciphertext)
  );
  return { code: 0, data: JSON.parse(dec.decode(plain)) };
}

async function h5Download(baseUrl, subjectId, season, episode, detailPath) {
  const fp = await buildFingerprint(baseUrl, detailPath);
  const qs = new URLSearchParams({
    subjectId: String(subjectId),
    se: String(season),
    ep: String(episode),
    detailPath,
  }).toString();
  const r = await fetch(`${baseUrl}/wefeed-h5api-bff/subject/download?${qs}`, {
    headers: {
      Accept: "application/json",
      Origin: baseUrl,
      Referer: `${baseUrl}/detail/${detailPath}`,
      "User-Agent": DESKTOP_UA,
      "X-Client-Info": '{"timezone":"America/New_York"}',
      "X-Request-Lang": "en",
      "X-No-High-Risk-Restrict": "0",
      "X-Play-Fingerprint": fp,
    },
  });
  return r.ok ? r.json() : null;
}

function normalizeStreamsFromH5(payload) {
  const list = payload?.data?.streams || [];
  const out = [];
  const seen = new Set();
  for (const s of list) {
    const url = s.url || "";
    const dur = Number(s.duration || 0);
    const size = Number(s.size || 0);
    if (!url || isShortDecoy(url, dur, size) || seen.has(url)) continue;
    seen.add(url);
    const res = String(s.resolutions || s.resolution || "720").split(",")[0].trim();
    const resLabel = res.endsWith("p") ? res : `${res}p`;
    out.push({
      url,
      kind: String(s.format || (url.includes(".m3u8") ? "hls" : "mp4")).toLowerCase(),
      resolutions: [res.replace(/p$/i, "")],
      max_resolution: resLabel,
      size_mb: size > 0 ? Math.round((size / 1e6) * 10) / 10 : null,
      cookie: s.signCookie || null,
      bypassed_decoy: false,
    });
  }
  out.sort(
    (a, b) =>
      (parseInt(String(b.max_resolution).replace(/\D/g, ""), 10) || 0) -
      (parseInt(String(a.max_resolution).replace(/\D/g, ""), 10) || 0)
  );
  return out;
}

async function resolveStreams(subjectId, season, episode) {
  const dp = encodeSubjectIdToDetailPath(subjectId);
  const attempts =
    season === 0
      ? [
          [0, 0],
          [1, 1],
        ]
      : episode === 0
        ? [
            [season, 1],
            [season, 0],
          ]
        : [
            [season, episode],
            ...(season === 1 && episode === 1 ? [[0, 0]] : []),
          ];

  for (const host of H5_HOSTS) {
    for (const [se, ep] of attempts) {
      try {
        const res = await h5PlayV2(host, subjectId, se, ep, dp);
        const streams = normalizeStreamsFromH5(res);
        if (streams.length) return streams;
      } catch {
        // try next
      }
    }
  }
  return [];
}

// ── CORS & HTTP Helpers ─────────────────────────────────────────────────────
function corsHeaders(env) {
  return {
    "Access-Control-Allow-Origin": env?.ALLOW_ORIGIN || "*",
    "Access-Control-Allow-Methods": "GET, POST, DELETE, OPTIONS",
    "Access-Control-Allow-Headers": "*",
    "Access-Control-Expose-Headers":
      "Content-Range, Accept-Ranges, Content-Length, X-Wrapper-State",
  };
}

function jsonResp(body, status = 200, env) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json", ...corsHeaders(env) },
  });
}

function isAllowedMediaHost(urlStr) {
  try {
    const u = new URL(urlStr);
    if (u.protocol !== "https:" && u.protocol !== "http:") return false;
    const h = u.hostname.toLowerCase();
    return MEDIA_ALLOW_SUFFIXES.some((s) => h === s || h.endsWith(`.${s}`));
  } catch {
    return false;
  }
}

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: corsHeaders(env) });
    }

    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";
    const sp = url.searchParams;

    try {
      if (path === "/" || path === "/health") {
        return jsonResp(
          {
            ok: true,
            wrapper_state: "HEALTHY",
            protocol_version: "worker-v1.2",
            mode: "edge-proxy",
          },
          200,
          env
        );
      }

      if (path === "/discover/tabs") {
        const data = await mobileRequest("GET", "/wefeed-mobile-bff/tab-operating", {
          tabId: sp.get("tab_id") || "1",
          version: sp.get("version") || "0",
        });
        return jsonResp(data, 200, env);
      }

      if (path === "/search/rank") {
        const data = await mobileRequest("GET", "/wefeed-mobile-bff/subject-api/search-rank/v2");
        return jsonResp(data, 200, env);
      }

      if (path === "/search") {
        const q = (sp.get("q") || "").trim();
        if (!q) return jsonResp({ ok: false, error: { code: "BAD_REQUEST", message: "q required" } }, 400, env);
        const type = sp.get("type");
        const tabId = type === "1" ? "Movie" : type === "2" ? "TV" : "MovieTV";
        const body = {
          page: Number(sp.get("page") || 1),
          perPage: Math.min(Number(sp.get("per_page") || 20), 20),
          keyword: q,
          tabId,
        };
        if (type === "1" || type === "2") body.subjectType = Number(type);
        const data = await mobileRequest("POST", "/wefeed-mobile-bff/subject-api/search/v2", {}, body);
        return jsonResp(data, 200, env);
      }

      if (path === "/proxy/media") {
        const target = sp.get("url") || "";
        if (!isAllowedMediaHost(target)) {
          return jsonResp({ ok: false, error: { code: "FORBIDDEN", message: "media host not allowed" } }, 403, env);
        }
        const upstreamHeaders = { Referer: "https://officialmoviebox.com/" };
        const rng = request.headers.get("range");
        if (rng) upstreamHeaders.Range = rng;
        const upstream = await fetch(target, { headers: upstreamHeaders });
        const respHeaders = new Headers(corsHeaders(env));
        for (const h of FORWARD_MEDIA_HEADERS) {
          const v = upstream.headers.get(h);
          if (v) respHeaders.set(h, v);
        }
        return new Response(upstream.body, {
          status: upstream.status,
          headers: respHeaders,
        });
      }

      const titleMatch = path.match(/^\/titles\/([^/]+)(?:\/(seasons|episodes|stream|download|subtitles))?$/);
      if (titleMatch) {
        const subjectId = decodeURIComponent(titleMatch[1]);
        const sub = titleMatch[2] || "";
        const season = Number(sp.get("season") ?? sp.get("se") ?? 0);
        const episode = Number(sp.get("episode") ?? sp.get("ep") ?? 0);

        if (!sub) {
          const data = await mobileRequest("GET", "/wefeed-mobile-bff/subject-api/get", {
            subjectId,
          });
          return jsonResp(data, 200, env);
        }
        if (sub === "seasons") {
          const data = await mobileRequest("GET", "/wefeed-mobile-bff/subject-api/season-info", {
            subjectId,
          });
          return jsonResp(data, 200, env);
        }
        if (sub === "episodes") {
          const data = await mobileRequest("GET", "/wefeed-mobile-bff/subject-api/season-info", {
            subjectId,
            se: season || 1,
            startPosition: sp.get("start") || "1",
            endPosition: sp.get("end") || "100",
            pagerMode: "1",
          });
          return jsonResp(data, 200, env);
        }
        if (sub === "stream") {
          const streams = await resolveStreams(subjectId, season, episode);
          if (!streams.length) {
            return jsonResp(
              { ok: false, error: { code: "NO_STREAMS_FOUND", message: "No playable streams found" } },
              404,
              env
            );
          }
          return jsonResp({ ok: true, selected: streams[0], alternatives: streams }, 200, env);
        }
        if (sub === "download") {
          const dp = encodeSubjectIdToDetailPath(subjectId);
          const streams = await resolveStreams(subjectId, season, episode);
          let all = streams.map((s) => ({
            resolution: s.max_resolution,
            size_mb: s.size_mb,
            signed_url: s.url,
          }));
          if (!all.length) {
            for (const host of H5_HOSTS) {
              const dl = await h5Download(host, subjectId, season, episode, dp);
              const items = (dl?.data?.downloads || []).filter((d) => d.url && !isDecoyUrl(d.url));
              if (items.length) {
                all = items.map((d) => ({
                  resolution: `${d.resolution || 480}p`,
                  size_mb: d.size ? Math.round((Number(d.size) / 1e6) * 10) / 10 : null,
                  signed_url: d.url,
                }));
                break;
              }
            }
          }
          return jsonResp({ ok: true, selected: all[0] || null, count: all.length, all }, 200, env);
        }
        if (sub === "subtitles") {
          const dp = encodeSubjectIdToDetailPath(subjectId);
          for (const host of H5_HOSTS) {
            try {
              const dl = await h5Download(host, subjectId, season || 1, episode || 1, dp);
              const captions = dl?.data?.captions || [];
              if (captions.length) {
                return jsonResp({ ok: true, subtitles: captions }, 200, env);
              }
            } catch {
              // continue
            }
          }
          return jsonResp({ ok: true, subtitles: [] }, 200, env);
        }
      }

      return jsonResp({ ok: false, error: { code: "NOT_FOUND", message: `Unknown route: ${path}` } }, 404, env);
    } catch (err) {
      return jsonResp(
        { ok: false, error: { code: "EDGE_ERROR", message: err?.message || String(err) } },
        502,
        env
      );
    }
  },
};
