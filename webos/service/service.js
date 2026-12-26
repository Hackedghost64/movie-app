/**
 * Screenplay Local Gateway & Range Media Proxy for LG webOS TV.
 *
 * Strict Node 8+ compatible (ES2017/CommonJS, zero external dependencies).
 * Uses only Node built-in modules: http, https, crypto, url, querystring, zlib.
 * Runs inside the webOS .ipk as `com.kinobox.screenplay.service`, or standalone
 * via `node webos/service/service.js --standalone [--port 18399]`.
 */
"use strict";

var http = require("http");
var https = require("https");
var crypto = require("crypto");
var urlMod = require("url");
var querystring = require("querystring");
var zlib = require("zlib");

var SERVICE_ID = "com.kinobox.screenplay.service";
var DEFAULT_PORT = 18399;

var GATEWAY_SECRET_B64 = "76iRl07s0xSN9jqmEWAt79EBJZulIQIsV64FZr2O";
var GATEWAY_SECRET_BUF = Buffer.from(GATEWAY_SECRET_B64, "base64");
var MOBILE_HOST = "https://api6.aoneroom.com";
var MOBILE_HOST_PARAM = "api6.aoneroom.com";
var H5_HOSTS = ["https://officialmoviebox.com", "https://h5-api.aoneroom.com"];
var APP_PACKAGE = "com.community.oneroom";
var APP_VERSION = "4.0.05.1217.03";
var APP_VERSION_CODE = 50020142;
var MOBILE_UA = "MovieBox/" + APP_VERSION + " (Android 14; Pixel 8 Pro)";
var DESKTOP_UA =
  "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/126.0.0.0 Safari/537.36";

var BASE62_ALPHABET =
  "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";

var MEDIA_ALLOW_SUFFIXES = [
  "aoneroom.com",
  "aliyuncs.com",
  "akamaized.net",
  "cloudcdn.net",
  "hakunaymatata.com",
  "cloudfront.net",
];

var SCRAPER_NON_CDN_HOSTS = [
  "fzmovies.",
  "vegamovies.",
  "pikahd.",
  "mkvcinemas.",
  "1tamilmv.",
  "onetamilmv.",
  "mlwbd.",
  "ailok.pe",
];

var FORWARD_MEDIA_HEADERS = [
  "content-range",
  "content-length",
  "accept-ranges",
  "content-type",
  "etag",
  "last-modified",
];

var cachedVisitorToken = "";
var cachedDeviceId = "";
var h5Sessions = {};

// ── Pure Crypto & Encoding Helpers (Node 8+ compatible) ─────────────────────

function md5Hex(input) {
  var buf = Buffer.isBuffer(input) ? input : Buffer.from(String(input), "utf8");
  return crypto.createHash("md5").update(buf).digest("hex");
}

function hmacMd5Base64(secretBuf, message) {
  var buf = Buffer.isBuffer(message) ? message : Buffer.from(String(message), "utf8");
  return crypto.createHmac("md5", secretBuf).update(buf).digest("base64");
}

function b64uEnc(buf) {
  return Buffer.from(buf)
    .toString("base64")
    .replace(/\+/g, "-")
    .replace(/\//g, "_")
    .replace(/=+$/, "");
}

function b64uDec(str) {
  var s = String(str || "").replace(/-/g, "+").replace(/_/g, "/");
  var rem = s.length % 4;
  if (rem !== 0) {
    s += "====".slice(rem);
  }
  return Buffer.from(s, "base64");
}

function generateUuidV4Hex() {
  var b = crypto.randomBytes(16);
  b[6] = (b[6] & 0x0f) | 0x40;
  b[8] = (b[8] & 0x3f) | 0x80;
  return b.toString("hex");
}

function getDeviceId() {
  if (!cachedDeviceId) {
    cachedDeviceId = generateUuidV4Hex();
  }
  return cachedDeviceId;
}

function generateClientToken(tsMs) {
  var ts = typeof tsMs === "number" ? tsMs : Date.now();
  var s = String(ts);
  var rev = s.split("").reverse().join("");
  return s + "," + md5Hex(rev);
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

function encodeQueryComponent(value) {
  return encodeURIComponent(String(value))
    .replace(/%20/g, "+")
    .replace(/\*/g, "%2A");
}

function canonicalQueryFromPairs(params) {
  var keys = Object.keys(params || {}).sort();
  var parts = [];
  for (var i = 0; i < keys.length; i++) {
    var k = keys[i];
    var v = params[k];
    if (v === undefined || v === null) continue;
    parts.push(encodeQueryComponent(k) + "=" + encodeQueryComponent(v));
  }
  return parts.join("&");
}

function canonicalQueryFromString(queryString) {
  if (!queryString) return "";
  var parsed = querystring.parse(queryString);
  var flat = {};
  var keys = Object.keys(parsed);
  for (var i = 0; i < keys.length; i++) {
    var k = keys[i];
    var v = parsed[k];
    flat[k] = Array.isArray(v) ? v[v.length - 1] : v;
  }
  return canonicalQueryFromPairs(flat);
}

function signMobileRequest(method, path, queryStr, headers, bodyBuf, tsMs) {
  var ts = typeof tsMs === "number" ? tsMs : Date.now();
  var methodStr = String(method || "GET").toUpperCase();
  var hdrs = headers || {};
  var acceptStr = hdrs.accept || hdrs.Accept || "*/*";
  var contentTypeStr = hdrs["content-type"] || hdrs["Content-Type"] || "";
  var hasBody = bodyBuf && bodyBuf.length > 0;
  var contentLengthStr = hasBody ? String(bodyBuf.length) : "";
  var bodyMd5 = hasBody ? md5Hex(bodyBuf.slice(0, 102400)) : "";
  var canonicalQ = canonicalQueryFromString(queryStr);
  var fullPath = canonicalQ ? path + "?" + canonicalQ : path;

  var canonicalString = [
    methodStr,
    acceptStr,
    contentTypeStr,
    contentLengthStr,
    String(ts),
    bodyMd5,
    fullPath,
  ].join("\n");

  var sigB64 = hmacMd5Base64(GATEWAY_SECRET_BUF, canonicalString);
  return String(ts) + "|2|" + sigB64;
}

/**
 * Pure decimal-string division by 62 (no BigInt needed for Node 8+).
 * Produces little-endian Base62 slug matching MovieBoxApi.kt byte-for-byte.
 */
function encodeSubjectIdToDetailPath(subjectId) {
  var raw = String(subjectId || "").trim();
  if (!raw || !/^\d+$/.test(raw)) return "";
  var cur = raw.replace(/^0+/, "");
  if (!cur) return "";

  var out = "";
  while (cur.length > 0) {
    var rem = 0;
    var quotient = "";
    for (var i = 0; i < cur.length; i++) {
      var val = rem * 10 + (cur.charCodeAt(i) - 48);
      var qDigit = Math.floor(val / 62);
      rem = val % 62;
      if (quotient.length > 0 || qDigit > 0) {
        quotient += String(qDigit);
      }
    }
    out += BASE62_ALPHABET.charAt(rem);
    cur = quotient;
  }
  return "video-" + out;
}

function hkdfSha256(ikm, salt, info) {
  var ikmBuf = Buffer.isBuffer(ikm) ? ikm : Buffer.from(ikm);
  var saltBuf = Buffer.isBuffer(salt) && salt.length > 0 ? salt : Buffer.alloc(32, 0);
  var infoBuf = Buffer.isBuffer(info) ? info : Buffer.from(info);

  var prk = crypto.createHmac("sha256", saltBuf).update(ikmBuf).digest();
  var expand = crypto.createHmac("sha256", prk);
  expand.update(infoBuf);
  expand.update(Buffer.from([1]));
  return expand.digest().slice(0, 32);
}

function u32be(n) {
  var b = Buffer.alloc(4);
  b.writeUInt32BE(n >>> 0, 0);
  return b;
}

function buildPlaySignMessage(params, kid, reqId, tsSec) {
  var keys = Object.keys(params || {}).sort();
  var chunks = [Buffer.from("wefeed-play-sign-v1", "utf8"), u32be(keys.length)];

  function pushStr(str) {
    var b = Buffer.from(String(str), "utf8");
    chunks.push(u32be(b.length));
    chunks.push(b);
  }

  for (var i = 0; i < keys.length; i++) {
    pushStr(keys[i]);
    pushStr(params[keys[i]]);
  }
  pushStr(kid);
  pushStr(reqId);
  pushStr("1");
  pushStr(tsSec);
  return Buffer.concat(chunks);
}

function buildFingerprint(baseUrl, detailPath) {
  var canvasHash = b64uEnc(
    crypto.createHash("sha256").update("Screenplay-Fingerprint-2026", "utf8").digest()
  );
  var cleanBase = String(baseUrl || "").replace(/\/+$/, "");
  var pageUrl = detailPath ? cleanBase + "/detail/" + detailPath : cleanBase + "/";
  var payload = {
    v: 1,
    d: {
      c: [canvasHash, true],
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
    url: pageUrl,
    pId: "ssr-movieboxId",
  };
  return b64uEnc(Buffer.from(JSON.stringify(payload), "utf8"));
}

// ── Decoy & URL Validation Guards ───────────────────────────────────────────

function isDecoyUrl(rawUrl) {
  if (!rawUrl) return true;
  var u = String(rawUrl).toLowerCase();
  var patterns = [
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
    "discontinued",
    "version_legacy",
  ];
  for (var i = 0; i < patterns.length; i++) {
    if (u.indexOf(patterns[i]) !== -1) return true;
  }
  if (u.indexOf("aoneroom.com") !== -1 && (u.slice(-4) === ".mp4" || u.indexOf(".mp4?") !== -1)) {
    return true;
  }
  return false;
}

function isShortDecoyClip(rawUrl, durationSec, sizeBytes) {
  if (!rawUrl) return true;
  if (isDecoyUrl(rawUrl)) return true;
  var u = String(rawUrl).toLowerCase();
  if (u.indexOf(".mp4") === -1 && u.indexOf(".mkv") === -1) return false;
  var sz = Number(sizeBytes) || 0;
  var dur = Number(durationSec) || 0;
  if (sz === 824720) return true;
  if (dur > 0 && dur <= 45) return true;
  if (sz > 0 && sz <= 5000000) return true;
  return false;
}

function isValidMediaUrl(rawUrl) {
  if (!rawUrl || isDecoyUrl(rawUrl)) return false;
  var trimmed = String(rawUrl).trim();
  var lower = trimmed.toLowerCase();
  if (lower.indexOf("http://") !== 0 && lower.indexOf("https://") !== 0) return false;
  if (
    lower.indexOf("ailok.pe") !== -1 ||
    lower.indexOf("/info/") !== -1 ||
    lower.indexOf(".html") !== -1 ||
    lower.indexOf(".htm") !== -1
  ) {
    return false;
  }
  var parsed = urlMod.parse(trimmed);
  var host = (parsed.hostname || "").toLowerCase();
  for (var i = 0; i < SCRAPER_NON_CDN_HOSTS.length; i++) {
    if (host.indexOf(SCRAPER_NON_CDN_HOSTS[i]) !== -1) return false;
  }
  var hasExt =
    lower.indexOf(".mp4") !== -1 ||
    lower.indexOf(".m3u8") !== -1 ||
    lower.indexOf(".mpd") !== -1 ||
    lower.indexOf(".m4s") !== -1 ||
    lower.indexOf(".mkv") !== -1;
  var hasCdn =
    /(\.|^)hakunaymatata\.com$/.test(host) ||
    /(\.|^)akamaized\.net$/.test(host) ||
    /(\.|^)aliyuncs\.com$/.test(host) ||
    /(\.|^)cloudcdn\.net$/.test(host) ||
    /(\.|^)cloudfront\.net$/.test(host) ||
    /(\.|^)moviecdn\.net$/.test(host) ||
    /(\.|^)aoneroom\.com$/.test(host);
  return hasExt || hasCdn;
}

function isAllowedMediaHost(urlStr) {
  try {
    var parsed = urlMod.parse(String(urlStr || ""));
    if (parsed.protocol !== "https:" && parsed.protocol !== "http:") return false;
    var host = (parsed.hostname || "").toLowerCase();
    if (!host) return false;
    for (var i = 0; i < MEDIA_ALLOW_SUFFIXES.length; i++) {
      var s = MEDIA_ALLOW_SUFFIXES[i];
      if (host === s || host.slice(-(s.length + 1)) === "." + s) {
        return true;
      }
    }
    return false;
  } catch (e) {
    return false;
  }
}

function guessMediaKind(rawUrl) {
  var lower = String(rawUrl || "").toLowerCase();
  if (lower.indexOf(".m3u8") !== -1) return "hls";
  if (lower.indexOf(".mpd") !== -1) return "dash";
  return "mp4";
}

function decodeCookieB64(b64, isCloudFront) {
  var s = String(b64 || "").trim();
  if (isCloudFront) {
    s = s.replace(/-/g, "+").replace(/~/g, "/").replace(/_/g, "=");
  } else {
    s = s.replace(/-/g, "+").replace(/~/g, "/").replace(/_/g, "/");
  }
  while (s.length % 4 !== 0) s += "=";
  return Buffer.from(s, "base64").toString("utf8");
}

function extractRealStreamFromCookie(cookie) {
  if (!cookie) return null;
  var parts = String(cookie).split(";");
  for (var i = 0; i < parts.length; i++) {
    var trimmed = parts[i].trim();
    if (trimmed.indexOf("CloudFront-Policy=") === 0) {
      try {
        var decoded = decodeCookieB64(trimmed.slice("CloudFront-Policy=".length), true);
        var match = decoded.match(/"Resource"\s*:\s*"([^"]+)"/);
        if (match) {
          var rawRes = match[1];
          var base = rawRes.charAt(rawRes.length - 1) === "*" ? rawRes.slice(0, -1) : rawRes;
          if (base.indexOf("/hls/") !== -1 || base.indexOf(".m3u8") !== -1) {
            return {
              url: base.slice(-5) === ".m3u8" ? base : base + "local.m3u8",
              kind: "hls",
            };
          }
          if (base.indexOf("/dash/") !== -1 || base.indexOf(".mpd") !== -1) {
            return {
              url: base.slice(-4) === ".mpd" ? base : base + "index_web.mpd",
              kind: "dash",
            };
          }
          return { url: base, kind: guessMediaKind(base) };
        }
      } catch (e) {
        // continue
      }
    }
    if (trimmed.indexOf("Edge-Cache-Cookie") !== -1 || trimmed.indexOf("urlprefix=") !== -1) {
      var subparts = trimmed.indexOf(":") !== -1 ? trimmed.split(":") : [trimmed];
      for (var j = 0; j < subparts.length; j++) {
        var sTrim = subparts[j].trim();
        var idx = sTrim.indexOf("urlprefix=");
        if (idx !== -1) {
          try {
            var prefix = decodeCookieB64(sTrim.slice(idx + "urlprefix=".length), false).trim();
            if (prefix.indexOf("http://") === 0 || prefix.indexOf("https://") === 0) {
              if (prefix.indexOf("/hls/") !== -1 || prefix.indexOf(".m3u8") !== -1) {
                var hlsUrl =
                  prefix.slice(-5) === ".m3u8"
                    ? prefix
                    : prefix.charAt(prefix.length - 1) === "/"
                    ? prefix + "local.m3u8"
                    : prefix + "/local.m3u8";
                return { url: hlsUrl, kind: "hls" };
              }
              if (prefix.indexOf("/dash/") !== -1 || prefix.indexOf(".mpd") !== -1) {
                var dashUrl =
                  prefix.slice(-4) === ".mpd"
                    ? prefix
                    : prefix.charAt(prefix.length - 1) === "/"
                    ? prefix + "index_web.mpd"
                    : prefix + "/index_web.mpd";
                return { url: dashUrl, kind: "dash" };
              }
              return { url: prefix, kind: guessMediaKind(prefix) };
            }
          } catch (e) {
            // continue
          }
        }
      }
    }
  }
  return null;
}

// ── Minimal HTTP/HTTPS Request Client (Node 8+ compatible) ───────────────────

function httpRequestBuffer(opts, bodyBuf, redirectsLeft) {
  var maxRedirects = typeof redirectsLeft === "number" ? redirectsLeft : 5;
  return new Promise(function (resolve, reject) {
    var parsed = urlMod.parse(opts.url);
    var lib = parsed.protocol === "http:" ? http : https;
    var reqOpts = {
      protocol: parsed.protocol,
      hostname: parsed.hostname,
      port: parsed.port || (parsed.protocol === "http:" ? 80 : 443),
      path: parsed.path || "/",
      method: (opts.method || "GET").toUpperCase(),
      headers: Object.assign({}, opts.headers || {}),
      timeout: opts.timeoutMs || 18000,
    };

    var req = lib.request(reqOpts, function (res) {
      var code = res.statusCode || 0;
      if (
        (code === 301 || code === 302 || code === 303 || code === 307 || code === 308) &&
        res.headers.location &&
        maxRedirects > 0
      ) {
        res.resume();
        var nextUrl = urlMod.resolve(opts.url, res.headers.location);
        httpRequestBuffer(
          Object.assign({}, opts, { url: nextUrl }),
          code === 303 ? null : bodyBuf,
          maxRedirects - 1
        ).then(resolve, reject);
        return;
      }

      var chunks = [];
      res.on("data", function (chunk) {
        chunks.push(chunk);
      });
      res.on("end", function () {
        var raw = Buffer.concat(chunks);
        var enc = String(res.headers["content-encoding"] || "").toLowerCase();
        var finish = function (buf) {
          resolve({
            status: code,
            headers: res.headers,
            body: buf,
            text: buf.toString("utf8"),
          });
        };
        if (enc === "gzip") {
          zlib.gunzip(raw, function (err, decoded) {
            finish(err ? raw : decoded);
          });
        } else if (enc === "deflate") {
          zlib.inflate(raw, function (err, decoded) {
            finish(err ? raw : decoded);
          });
        } else {
          finish(raw);
        }
      });
    });

    req.on("timeout", function () {
      req.abort();
      reject(new Error("Upstream request timed out"));
    });
    req.on("error", function (err) {
      reject(err);
    });

    if (bodyBuf && bodyBuf.length > 0) {
      req.write(bodyBuf);
    }
    req.end();
  });
}

// ── Mobile BFF Upstream Client ──────────────────────────────────────────────

function mobileRequestRaw(method, path, params, jsonBody) {
  var deviceId = getDeviceId();
  var clientToken = generateClientToken();
  var headers = {
    accept: "application/json, text/plain, */*",
    "User-Agent": MOBILE_UA,
    "X-Client-Info": generateClientInfo(deviceId),
    "X-Client-Status": "1",
    "X-Play-Mode": "2",
    "X-M-Version": APP_VERSION,
    Referer: MOBILE_HOST + "/",
    "x-tr-app": APP_PACKAGE,
    "x-tr-version": APP_VERSION,
    "x-tr-device": deviceId,
    "x-tr-region": "US",
  };

  if (cachedVisitorToken) {
    headers.Authorization = "Bearer " + cachedVisitorToken;
  } else {
    headers["X-Client-Token"] = clientToken;
    headers["x-client-token"] = clientToken;
    headers.token = clientToken;
  }

  var bodyBuf = null;
  if (jsonBody !== null && jsonBody !== undefined) {
    bodyBuf = Buffer.from(JSON.stringify(jsonBody), "utf8");
    headers["content-type"] = "application/json";
    headers["content-length"] = String(bodyBuf.length);
  }

  var merged = Object.assign({}, params || {});
  if (!Object.prototype.hasOwnProperty.call(merged, "host")) {
    merged.host = MOBILE_HOST_PARAM;
  }
  var queryStr = canonicalQueryFromPairs(merged);
  headers["x-tr-signature"] = signMobileRequest(method, path, queryStr, headers, bodyBuf);

  var fullUrl = MOBILE_HOST + path + (queryStr ? "?" + queryStr : "");
  return httpRequestBuffer(
    { url: fullUrl, method: method, headers: headers, timeoutMs: 18000 },
    bodyBuf
  ).then(function (resp) {
    var xUser = resp.headers["x-user"];
    if (xUser) {
      try {
        var parsedUser = JSON.parse(xUser);
        if (parsedUser && parsedUser.token) {
          cachedVisitorToken = String(parsedUser.token);
        }
      } catch (e) {
        // ignore
      }
    }
    var data = {};
    try {
      data = resp.text ? JSON.parse(resp.text) : {};
    } catch (e) {
      data = { raw: resp.text };
    }
    return { status: resp.status, data: data };
  });
}

function bootstrapVisitor(force) {
  if (cachedVisitorToken && !force) return Promise.resolve();
  if (force) cachedVisitorToken = "";
  return mobileRequestRaw("POST", "/wefeed-mobile-bff/user-api/visitor-login", {}, {
    deviceModel: "Pixel 8 Pro",
  })
    .then(function (res) {
      var token = res.data && res.data.data && res.data.data.token;
      if (token) cachedVisitorToken = String(token);
    })
    .catch(function () {
      // fallback to guest headers
    });
}

function mobileRequest(method, path, params, jsonBody) {
  var upper = String(method || "GET").toUpperCase();
  var pre = upper === "POST" && !cachedVisitorToken ? bootstrapVisitor(false) : Promise.resolve();
  return pre
    .then(function () {
      return mobileRequestRaw(upper, path, params, jsonBody);
    })
    .then(function (res) {
      var code = Number((res.data && res.data.code) || 0);
      var msg = String((res.data && res.data.message) || "").toLowerCase();
      if (
        res.status === 401 ||
        res.status === 441 ||
        code === 401 ||
        code === 441 ||
        msg.indexOf("miss token") !== -1 ||
        msg.indexOf("unauthorized") !== -1
      ) {
        return bootstrapVisitor(true).then(function () {
          return mobileRequestRaw(upper, path, params, jsonBody);
        });
      }
      return res;
    })
    .then(function (res) {
      return res.data;
    });
}

// ── H5 Encrypted Playback Client (ECDH P-256 + HKDF-SHA256 + AES-256-GCM) ──

function sessionUsable(s) {
  if (!s) return false;
  if (s.mode === "plaintext") return true;
  var nowMs = Date.now() + (s.offsetMs || 0);
  return s.expiresAtSec * 1000 > nowMs + 15000;
}

function ensureH5Session(baseUrl, force) {
  var key = baseUrl.replace(/\/+$/, "");
  var existing = h5Sessions[key];
  if (!force && sessionUsable(existing)) {
    return Promise.resolve(existing);
  }

  var ecdh = crypto.createECDH("prime256v1");
  ecdh.generateKeys();
  var clientPub = ecdh.getPublicKey(); // 65-byte uncompressed point
  var bodyBuf = Buffer.from(
    JSON.stringify({ v: 1, client_public_key: b64uEnc(clientPub) }),
    "utf8"
  );

  return httpRequestBuffer(
    {
      url: key + "/wefeed-h5api-bff/play/crypto/session",
      method: "POST",
      headers: {
        Accept: "application/json",
        "Content-Type": "application/json",
        "Content-Length": String(bodyBuf.length),
        Origin: key,
        Referer: key + "/",
        "User-Agent": DESKTOP_UA,
      },
      timeoutMs: 15000,
    },
    bodyBuf
  ).then(function (resp) {
    if (resp.status < 200 || resp.status >= 300) {
      throw new Error("crypto/session HTTP " + resp.status);
    }
    var json = JSON.parse(resp.text || "{}");
    if (json.code !== 0) {
      throw new Error("crypto/session error: " + (json.reason || "unknown"));
    }
    var localMs = Date.now();
    if (json.mode === "plaintext") {
      var ptTime = Number(json.server_time || Math.floor(localMs / 1000));
      var ptSess = {
        mode: "plaintext",
        kid: "",
        site: "",
        aesKey: null,
        signKey: null,
        expiresAtSec: Math.floor(localMs / 1000) + 1800,
        offsetMs: ptTime * 1000 - localMs,
      };
      h5Sessions[key] = ptSess;
      return ptSess;
    }

    var c = json.crypto;
    var srvPub = b64uDec(c.server_public_key);
    var shared = ecdh.computeSecret(srvPub);
    var salt = b64uDec(c.salt);
    var kid = String(c.kid);
    var site = String(c.site);
    var aesKey = hkdfSha256(shared, salt, Buffer.from(JSON.stringify(["wefeed-play", 1, kid, site]), "utf8"));
    var signKey = hkdfSha256(
      shared,
      salt,
      Buffer.from(JSON.stringify(["wefeed-play-sign", 1, kid, site]), "utf8")
    );
    var srvTime = Number(c.server_time || json.server_time || Math.floor(localMs / 1000));
    var expiresAt = Number(c.expires_at) || srvTime + 1800;

    var sess = {
      mode: "encrypted",
      kid: kid,
      site: site,
      aesKey: aesKey,
      signKey: signKey,
      expiresAtSec: expiresAt,
      offsetMs: srvTime * 1000 - localMs,
    };
    h5Sessions[key] = sess;
    return sess;
  });
}

function h5PlayV2Attempt(baseUrl, subjectId, season, episode, detailPath, attempt) {
  var cleanBase = baseUrl.replace(/\/+$/, "");
  var params = {
    subjectId: String(subjectId),
    se: String(season),
    ep: String(episode),
    detailPath: String(detailPath),
    streamSignType: "1",
  };
  var qs = canonicalQueryFromPairs(params);
  var fp = buildFingerprint(cleanBase, detailPath);

  return ensureH5Session(cleanBase, attempt > 0).then(function (sess) {
    var headers = {
      Accept: "application/json",
      Origin: cleanBase,
      Referer: cleanBase + "/detail/" + detailPath,
      "User-Agent": DESKTOP_UA,
      "X-Client-Info": '{"timezone":"America/New_York"}',
      "X-Request-Lang": "en",
      "X-No-High-Risk-Restrict": "0",
      "X-Play-Fingerprint": fp,
    };

    var reqId = "";
    if (sess.mode === "encrypted") {
      reqId = b64uEnc(crypto.randomBytes(16));
      var tsSec = String(Math.floor((Date.now() + sess.offsetMs) / 1000));
      var signMsg = buildPlaySignMessage(params, sess.kid, reqId, tsSec);
      var sig = b64uEnc(crypto.createHmac("sha256", sess.signKey).update(signMsg).digest());
      headers["X-Play-Key-Id"] = sess.kid;
      headers["X-Play-Request-Id"] = reqId;
      headers["X-Play-Sign-Version"] = "1";
      headers["X-Play-Timestamp"] = tsSec;
      headers["X-Play-Signature"] = sig;
    }

    return httpRequestBuffer(
      {
        url: cleanBase + "/wefeed-h5api-bff/subject/play/v2?" + qs,
        method: "GET",
        headers: headers,
        timeoutMs: 18000,
      },
      null
    ).then(function (resp) {
      if (!resp.text) return null;
      var env = JSON.parse(resp.text);
      if (env.code !== 0) {
        var reason = String(env.reason || "");
        if (
          attempt === 0 &&
          (reason === "KEY_MISSING" ||
            reason === "KEY_EXPIRED_OR_NOT_FOUND" ||
            reason === "IP_MISMATCH")
        ) {
          delete h5Sessions[cleanBase];
          return h5PlayV2Attempt(baseUrl, subjectId, season, episode, detailPath, 1);
        }
        return null;
      }
      if (sess.mode === "plaintext") {
        return env;
      }
      if (!env.data || !env.data.iv || !env.data.ciphertext) return null;
      var iv = b64uDec(env.data.iv);
      var ct = b64uDec(env.data.ciphertext);
      if (ct.length < 16) return null;
      var tag = ct.slice(ct.length - 16);
      var encData = ct.slice(0, ct.length - 16);
      var aad = Buffer.from(JSON.stringify([1, sess.kid, sess.site, reqId]), "utf8");
      var decipher = crypto.createDecipheriv("aes-256-gcm", sess.aesKey, iv);
      decipher.setAAD(aad);
      decipher.setAuthTag(tag);
      var plain = Buffer.concat([decipher.update(encData), decipher.final()]);
      return { code: 0, data: JSON.parse(plain.toString("utf8")) };
    });
  });
}

function h5PlayV2(baseUrl, subjectId, season, episode, detailPath) {
  if (!detailPath) return Promise.resolve(null);
  return h5PlayV2Attempt(baseUrl, subjectId, season, episode, detailPath, 0);
}

function h5Download(baseUrl, subjectId, season, episode, detailPath) {
  if (!detailPath) return Promise.resolve(null);
  var cleanBase = baseUrl.replace(/\/+$/, "");
  var qs = canonicalQueryFromPairs({
    subjectId: String(subjectId),
    se: String(season),
    ep: String(episode),
    detailPath: String(detailPath),
  });
  var fp = buildFingerprint(cleanBase, detailPath);
  return httpRequestBuffer(
    {
      url: cleanBase + "/wefeed-h5api-bff/subject/download?" + qs,
      method: "GET",
      headers: {
        Accept: "application/json",
        Origin: cleanBase,
        Referer: cleanBase + "/detail/" + detailPath,
        "User-Agent": DESKTOP_UA,
        "X-Client-Info": '{"timezone":"America/New_York"}',
        "X-Request-Lang": "en",
        "X-No-High-Risk-Restrict": "0",
        "X-Play-Fingerprint": fp,
      },
      timeoutMs: 18000,
    },
    null
  ).then(function (resp) {
    if (resp.status < 200 || resp.status >= 300 || !resp.text) return null;
    try {
      return JSON.parse(resp.text);
    } catch (e) {
      return null;
    }
  });
}

function parseResNumber(res) {
  var m = String(res || "").replace(/[^0-9]/g, "");
  return m ? parseInt(m, 10) : 0;
}

function normalizeResolution(raw) {
  var s = String(raw || "720").trim();
  if (!s) return "720p";
  return /p$/i.test(s) || !/^\d+$/.test(s) ? s : s + "p";
}

function normalizeStreamsPayload(payload) {
  var data = (payload && payload.data) || payload || {};
  var rawStreams = data.streams || [];
  var out = [];
  var seen = {};
  for (var i = 0; i < rawStreams.length; i++) {
    var s = rawStreams[i];
    if (!s) continue;
    var rawUrl = s.url || "";
    var signCookie = s.signCookie || "";
    var cookieTuple = extractRealStreamFromCookie(signCookie);
    var dur = Number(s.duration || 0);
    var sz = Number(s.size || 0);
    var decoy = isDecoyUrl(rawUrl) || isShortDecoyClip(rawUrl, dur, sz);

    var effectiveUrl = "";
    var effectiveKind = "";
    var bypassed = false;
    if (cookieTuple && (decoy || !rawUrl || rawUrl.indexOf("aoneroom.com/other") !== -1)) {
      effectiveUrl = cookieTuple.url;
      effectiveKind = cookieTuple.kind;
      bypassed = true;
    } else if (decoy) {
      continue;
    } else {
      effectiveUrl = rawUrl;
      effectiveKind = String(s.format || guessMediaKind(effectiveUrl)).toLowerCase();
    }

    if (!effectiveUrl || (!isValidMediaUrl(effectiveUrl) && !bypassed) || seen[effectiveUrl]) {
      continue;
    }
    seen[effectiveUrl] = true;
    var firstRes = String(s.resolutions || s.resolution || "720").split(",")[0].trim() || "720";
    out.push({
      url: effectiveUrl,
      kind: effectiveKind,
      resolutions: [firstRes.replace(/p$/i, "")],
      max_resolution: normalizeResolution(firstRes),
      size_mb: sz > 0 ? Math.round((sz / 1e6) * 10) / 10 : null,
      cookie: signCookie || null,
      bypassed_decoy: bypassed,
    });
  }
  out.sort(function (a, b) {
    return parseResNumber(b.max_resolution) - parseResNumber(a.max_resolution);
  });
  return out;
}

function resolveStreams(subjectId, season, episode) {
  var dp = encodeSubjectIdToDetailPath(subjectId);
  var attempts = [];
  if (season === 0) {
    attempts.push([0, 0], [1, episode === 0 ? 1 : episode]);
  } else if (episode === 0) {
    attempts.push([season, 1], [season, 0]);
  } else {
    attempts.push([season, episode]);
    if (season === 1 && episode === 1) attempts.push([0, 0]);
  }

  function tryH5Index(hIdx, aIdx) {
    if (hIdx >= H5_HOSTS.length) return Promise.resolve([]);
    if (aIdx >= attempts.length) return tryH5Index(hIdx + 1, 0);
    var host = H5_HOSTS[hIdx];
    var pair = attempts[aIdx];
    return h5PlayV2(host, subjectId, pair[0], pair[1], dp)
      .then(function (res) {
        var streams = normalizeStreamsPayload(res);
        if (streams.length > 0) return streams;
        return h5Download(host, subjectId, pair[0], pair[1], dp).then(function (dl) {
          var list = (dl && dl.data && dl.data.downloads) || [];
          var mapped = [];
          for (var i = 0; i < list.length; i++) {
            var d = list[i];
            if (!d || !d.url || isShortDecoyClip(d.url, d.duration, d.size)) continue;
            mapped.push({
              url: d.url,
              kind: guessMediaKind(d.url),
              resolutions: [String(d.resolution || "480").replace(/p$/i, "")],
              max_resolution: normalizeResolution(d.resolution || "480"),
              size_mb: d.size ? Math.round((Number(d.size) / 1e6) * 10) / 10 : null,
              cookie: null,
              bypassed_decoy: false,
            });
          }
          mapped.sort(function (a, b) {
            return parseResNumber(b.max_resolution) - parseResNumber(a.max_resolution);
          });
          if (mapped.length > 0) return mapped;
          return tryH5Index(hIdx, aIdx + 1);
        });
      })
      .catch(function () {
        return tryH5Index(hIdx, aIdx + 1);
      });
  }

  return tryH5Index(0, 0).then(function (streams) {
    if (streams.length > 0) return streams;
    return mobileRequest("GET", "/wefeed-mobile-bff/subject-api/play-info", {
      subjectId: subjectId,
      se: season,
      ep: episode,
    })
      .then(function (res) {
        return normalizeStreamsPayload(res);
      })
      .catch(function () {
        return [];
      });
  });
}

// ── Local HTTP Server (127.0.0.1 only) ──────────────────────────────────────

function setCors(res) {
  res.setHeader("Access-Control-Allow-Origin", "*");
  res.setHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS, HEAD");
  res.setHeader("Access-Control-Allow-Headers", "*");
  res.setHeader(
    "Access-Control-Expose-Headers",
    "Content-Range, Accept-Ranges, Content-Length, Content-Type"
  );
}

function sendJson(res, status, obj) {
  setCors(res);
  var body = JSON.stringify(obj);
  res.writeHead(status, {
    "Content-Type": "application/json; charset=utf-8",
    "Content-Length": Buffer.byteLength(body, "utf8"),
  });
  res.end(body);
}

function pipeMediaProxy(targetUrl, clientReq, clientRes, redirectsLeft) {
  if (!isAllowedMediaHost(targetUrl)) {
    sendJson(clientRes, 403, { ok: false, error: { code: "FORBIDDEN", message: "media host not allowed" } });
    return;
  }
  var parsed = urlMod.parse(targetUrl);
  var lib = parsed.protocol === "http:" ? http : https;
  var upstreamHeaders = {
    Referer: "https://officialmoviebox.com/",
    "User-Agent": DESKTOP_UA,
  };
  if (clientReq.headers.range) {
    upstreamHeaders.Range = clientReq.headers.range;
  }

  var upReq = lib.request(
    {
      protocol: parsed.protocol,
      hostname: parsed.hostname,
      port: parsed.port || (parsed.protocol === "http:" ? 80 : 443),
      path: parsed.path || "/",
      method: clientReq.method === "HEAD" ? "HEAD" : "GET",
      headers: upstreamHeaders,
      timeout: 30000,
    },
    function (upRes) {
      var code = upRes.statusCode || 502;
      if (
        (code === 301 || code === 302 || code === 303 || code === 307 || code === 308) &&
        upRes.headers.location &&
        redirectsLeft > 0
      ) {
        upRes.resume();
        var nextUrl = urlMod.resolve(targetUrl, upRes.headers.location);
        pipeMediaProxy(nextUrl, clientReq, clientRes, redirectsLeft - 1);
        return;
      }

      setCors(clientRes);
      var outHeaders = {};
      for (var i = 0; i < FORWARD_MEDIA_HEADERS.length; i++) {
        var h = FORWARD_MEDIA_HEADERS[i];
        if (upRes.headers[h] !== undefined) {
          outHeaders[h] = upRes.headers[h];
        }
      }
      clientRes.writeHead(code, outHeaders);
      if (clientReq.method === "HEAD") {
        upRes.resume();
        clientRes.end();
        return;
      }
      upRes.pipe(clientRes);
    }
  );

  upReq.on("timeout", function () {
    upReq.abort();
    if (!clientRes.headersSent) {
      sendJson(clientRes, 504, { ok: false, error: { code: "TIMEOUT", message: "media upstream timed out" } });
    }
  });
  upReq.on("error", function (err) {
    if (!clientRes.headersSent) {
      sendJson(clientRes, 502, { ok: false, error: { code: "PROXY_ERROR", message: err.message } });
    }
  });
  clientReq.on("close", function () {
    upReq.abort();
  });
  upReq.end();
}

function handleHttpRequest(req, res) {
  if (req.method === "OPTIONS") {
    setCors(res);
    res.writeHead(204);
    res.end();
    return;
  }

  var parsed = urlMod.parse(req.url || "/", true);
  var pathname = (parsed.pathname || "/").replace(/\/+$/, "") || "/";
  var q = parsed.query || {};

  if (pathname === "/" || pathname === "/health") {
    sendJson(res, 200, {
      ok: true,
      wrapper_state: "HEALTHY",
      protocol_version: "webos-v1.2",
      mode: "webos-local-service",
    });
    return;
  }

  if (pathname === "/discover/tabs") {
    mobileRequest("GET", "/wefeed-mobile-bff/tab-operating", {
      tabId: q.tab_id || "1",
      version: q.version || "0",
    })
      .then(function (data) {
        sendJson(res, 200, data);
      })
      .catch(function (err) {
        sendJson(res, 502, { ok: false, error: { code: "UPSTREAM_ERROR", message: err.message } });
      });
    return;
  }

  if (pathname === "/search/rank") {
    mobileRequest("GET", "/wefeed-mobile-bff/subject-api/search-rank/v2", {})
      .then(function (data) {
        sendJson(res, 200, data);
      })
      .catch(function (err) {
        sendJson(res, 502, { ok: false, error: { code: "UPSTREAM_ERROR", message: err.message } });
      });
    return;
  }

  if (pathname === "/search") {
    var kw = String(q.q || "").trim();
    if (!kw) {
      sendJson(res, 400, { ok: false, error: { code: "BAD_REQUEST", message: "q required" } });
      return;
    }
    var typeVal = q.type !== undefined ? String(q.type) : "";
    var tabId = typeVal === "1" ? "Movie" : typeVal === "2" ? "TV" : "MovieTV";
    var body = {
      page: Number(q.page || 1),
      perPage: Math.min(Number(q.per_page || 20), 20),
      keyword: kw,
      tabId: tabId,
    };
    if (typeVal === "1" || typeVal === "2") {
      body.subjectType = Number(typeVal);
    }
    mobileRequest("POST", "/wefeed-mobile-bff/subject-api/search/v2", {}, body)
      .then(function (data) {
        sendJson(res, 200, data);
      })
      .catch(function (err) {
        sendJson(res, 502, { ok: false, error: { code: "UPSTREAM_ERROR", message: err.message } });
      });
    return;
  }

  if (pathname === "/proxy/media") {
    var target = String(q.url || "");
    if (!target) {
      sendJson(res, 400, { ok: false, error: { code: "BAD_REQUEST", message: "url required" } });
      return;
    }
    pipeMediaProxy(target, req, res, 5);
    return;
  }

  var titleMatch = pathname.match(/^\/titles\/([^/]+)(?:\/(seasons|episodes|stream|download|subtitles))?$/);
  if (titleMatch) {
    var subjectId = decodeURIComponent(titleMatch[1]);
    var sub = titleMatch[2] || "";
    var se = Number(q.season !== undefined ? q.season : q.se !== undefined ? q.se : 0);
    var ep = Number(q.episode !== undefined ? q.episode : q.ep !== undefined ? q.ep : 0);

    if (!sub) {
      mobileRequest("GET", "/wefeed-mobile-bff/subject-api/get", { subjectId: subjectId })
        .then(function (data) {
          sendJson(res, 200, data);
        })
        .catch(function (err) {
          sendJson(res, 502, { ok: false, error: { code: "UPSTREAM_ERROR", message: err.message } });
        });
      return;
    }
    if (sub === "seasons") {
      mobileRequest("GET", "/wefeed-mobile-bff/subject-api/season-info", { subjectId: subjectId })
        .then(function (data) {
          sendJson(res, 200, data);
        })
        .catch(function (err) {
          sendJson(res, 502, { ok: false, error: { code: "UPSTREAM_ERROR", message: err.message } });
        });
      return;
    }
    if (sub === "episodes") {
      mobileRequest("GET", "/wefeed-mobile-bff/subject-api/season-info", {
        subjectId: subjectId,
        se: se || 1,
        startPosition: String(q.start || 1),
        endPosition: String(q.end || 100),
        pagerMode: "1",
      })
        .then(function (data) {
          sendJson(res, 200, data);
        })
        .catch(function (err) {
          sendJson(res, 502, { ok: false, error: { code: "UPSTREAM_ERROR", message: err.message } });
        });
      return;
    }
    if (sub === "stream") {
      resolveStreams(subjectId, se, ep)
        .then(function (streams) {
          if (!streams.length) {
            sendJson(res, 404, {
              ok: false,
              error: { code: "NO_STREAMS_FOUND", message: "No playable streams found" },
            });
            return;
          }
          sendJson(res, 200, { ok: true, selected: streams[0], alternatives: streams });
        })
        .catch(function (err) {
          sendJson(res, 502, { ok: false, error: { code: "STREAM_ERROR", message: err.message } });
        });
      return;
    }
    if (sub === "download") {
      var dpDl = encodeSubjectIdToDetailPath(subjectId);
      resolveStreams(subjectId, se, ep)
        .then(function (streams) {
          var all = streams.map(function (s) {
            return {
              resolution: s.max_resolution,
              size_mb: s.size_mb,
              signed_url: s.url,
            };
          });
          if (all.length > 0) {
            sendJson(res, 200, { ok: true, selected: all[0], count: all.length, all: all });
            return;
          }
          return h5Download(H5_HOSTS[0], subjectId, se, ep, dpDl).then(function (dl) {
            var items = ((dl && dl.data && dl.data.downloads) || []).filter(function (d) {
              return d && d.url && !isDecoyUrl(d.url);
            });
            var mapped = items.map(function (d) {
              return {
                resolution: normalizeResolution(d.resolution || "480"),
                size_mb: d.size ? Math.round((Number(d.size) / 1e6) * 10) / 10 : null,
                signed_url: d.url,
              };
            });
            sendJson(res, 200, {
              ok: true,
              selected: mapped[0] || null,
              count: mapped.length,
              all: mapped,
            });
          });
        })
        .catch(function (err) {
          sendJson(res, 502, { ok: false, error: { code: "DOWNLOAD_ERROR", message: err.message } });
        });
      return;
    }
    if (sub === "subtitles") {
      var dpSub = encodeSubjectIdToDetailPath(subjectId);
      var subSe = se || 1;
      var subEp = ep || 1;
      h5Download(H5_HOSTS[0], subjectId, subSe, subEp, dpSub)
        .then(function (dl) {
          var captions = (dl && dl.data && dl.data.captions) || [];
          if (captions.length > 0) {
            sendJson(res, 200, { ok: true, subtitles: captions });
            return;
          }
          return h5Download(H5_HOSTS[1], subjectId, subSe, subEp, dpSub).then(function (dl2) {
            var captions2 = (dl2 && dl2.data && dl2.data.captions) || [];
            sendJson(res, 200, { ok: true, subtitles: captions2 });
          });
        })
        .catch(function () {
          sendJson(res, 200, { ok: true, subtitles: [] });
        });
      return;
    }
  }

  sendJson(res, 404, { ok: false, error: { code: "NOT_FOUND", message: "Unknown route: " + pathname } });
}

var activeServer = null;
var activePort = 0;

function startLocalServer(preferredPort) {
  if (activeServer && activePort) {
    return Promise.resolve({ server: activeServer, port: activePort, baseUrl: "http://127.0.0.1:" + activePort });
  }
  var portToTry = typeof preferredPort === "number" ? preferredPort : DEFAULT_PORT;

  return new Promise(function (resolve, reject) {
    var srv = http.createServer(handleHttpRequest);
    var fellBack = false;

    srv.on("error", function (err) {
      if (!fellBack && portToTry !== 0 && err.code === "EADDRINUSE") {
        fellBack = true;
        srv.listen(0, "127.0.0.1");
      } else {
        reject(err);
      }
    });

    srv.on("listening", function () {
      var addr = srv.address();
      activeServer = srv;
      activePort = addr && addr.port ? addr.port : portToTry;
      resolve({
        server: srv,
        port: activePort,
        baseUrl: "http://127.0.0.1:" + activePort,
      });
    });

    srv.listen(portToTry, "127.0.0.1");
  });
}

function stopLocalServer() {
  if (!activeServer) return;
  try {
    activeServer.close();
  } catch (e) {
    // ignore
  }
  activeServer = null;
  activePort = 0;
}

// ── webOS Luna Service Registration ─────────────────────────────────────────

function initWebOSService() {
  var WebOSService = null;
  try {
    WebOSService = require("webos-service");
  } catch (e) {
    WebOSService = null;
  }
  if (!WebOSService) return;

  var service = new WebOSService(SERVICE_ID);
  var subscriptions = {};
  var keepAliveTimer = null;

  function ensureKeepAlive() {
    if (keepAliveTimer) return;
    keepAliveTimer = setInterval(function () {
      var tokens = Object.keys(subscriptions);
      if (tokens.length === 0) {
        clearInterval(keepAliveTimer);
        keepAliveTimer = null;
        return;
      }
      for (var i = 0; i < tokens.length; i++) {
        try {
          subscriptions[tokens[i]].respond({
            returnValue: true,
            subscribed: true,
            port: activePort,
            baseUrl: "http://127.0.0.1:" + activePort,
            heartbeat: true,
          });
        } catch (e) {
          delete subscriptions[tokens[i]];
        }
      }
    }, 30000);
  }

  var startMethod = service.register("start");
  startMethod.on("request", function (message) {
    startLocalServer(DEFAULT_PORT)
      .then(function (info) {
        if (message.isSubscription) {
          subscriptions[message.uniqueToken] = message;
          ensureKeepAlive();
        }
        message.respond({
          returnValue: true,
          subscribed: Boolean(message.isSubscription),
          port: info.port,
          baseUrl: info.baseUrl,
        });
      })
      .catch(function (err) {
        message.respond({
          returnValue: false,
          errorText: err && err.message ? err.message : "Failed to start local server",
        });
      });
  });

  startMethod.on("cancel", function (message) {
    delete subscriptions[message.uniqueToken];
    if (Object.keys(subscriptions).length === 0) {
      if (keepAliveTimer) {
        clearInterval(keepAliveTimer);
        keepAliveTimer = null;
      }
      stopLocalServer();
    }
  });

  service.register("status", function (message) {
    message.respond({
      returnValue: true,
      running: Boolean(activeServer && activePort),
      port: activePort,
      baseUrl: activePort ? "http://127.0.0.1:" + activePort : "",
    });
  });
}

if (require.main === module) {
  var args = process.argv.slice(2);
  if (args.indexOf("--standalone") !== -1) {
    var pIdx = args.indexOf("--port");
    var cliPort = pIdx !== -1 && args[pIdx + 1] !== undefined ? Number(args[pIdx + 1]) : DEFAULT_PORT;
    startLocalServer(cliPort)
      .then(function (info) {
        console.log("Screenplay webOS service listening on " + info.baseUrl);
      })
      .catch(function (err) {
        console.error("Failed to start:", err);
        process.exit(1);
      });
  } else {
    initWebOSService();
  }
}

module.exports = {
  md5Hex: md5Hex,
  hmacMd5Base64: hmacMd5Base64,
  signMobileRequest: signMobileRequest,
  encodeSubjectIdToDetailPath: encodeSubjectIdToDetailPath,
  hkdfSha256: hkdfSha256,
  buildPlaySignMessage: buildPlaySignMessage,
  isDecoyUrl: isDecoyUrl,
  isShortDecoyClip: isShortDecoyClip,
  isAllowedMediaHost: isAllowedMediaHost,
  startLocalServer: startLocalServer,
  stopLocalServer: stopLocalServer,
};
