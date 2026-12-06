# MovieBox Upstream API — Point-to-Point Protocol Reference

This document records the exact, live-verified protocol used across **MovieBox Mobile BFF** (`api6.aoneroom.com`, `i-api.aoneroom.com`) and **MovieBox Web/H5 BFF** (`officialmoviebox.com`, `h5-api.aoneroom.com`), including request signing, ECDH encrypted stream negotiation, response schemas, decoy behavior, and 18+ content classification fields.

---

## 1. Hosts & Surfaces

| Surface | Primary Hosts | Purpose |
| :--- | :--- | :--- |
| Mobile BFF (`/wefeed-mobile-bff/*`) | `api6.aoneroom.com`, `i-api.aoneroom.com` | Search, catalog metadata, seasons/episodes, rankings, home tabs, anonymous device registration. (`/play-info` and `/resource` currently inject update-decoy MP4s for third-party/legacy clients.) |
| Web/H5 BFF (`/wefeed-h5api-bff/*`) | `officialmoviebox.com`, `h5-api.aoneroom.com` | Encrypted `play/v2` media stream resolution (360p–2160p MP4), direct download + `.srt` captions, web search/suggest/trending. |
| Media CDNs | `bcdnxw5.hakunaymatata.com`, `bcdnw.hakunaymatata.com`, `sacdn.hakunaymatata.com`, `cacdn.hakunaymatata.com`, `pbcdn.aoneroom.com`, `pbcdnw.aoneroom.com` | Query-signed MP4 (`?sign=...&t=...`), CloudFront cookie-signed HLS/DASH, subtitle `.srt`, cover posters. |
| Decoy CDN (Block) | `macdn.aoneroom.com/other/*` | 23s, `824,720` byte HEVC/H.264 promo loop (*"This version will be discontinued soon · OLD APP PACKAGE · VERSION LEGACY"*). |

---

## 2. Mobile BFF Authentication & Signing (`/wefeed-mobile-bff/*`)

### 2.1 Headers
- `accept`: `application/json, text/plain, */*`
- `user-agent`: `MovieBox/<version_name> (Android 14; Pixel 8 Pro)` (latest official APK observed via `/app/check-update`: `4.0.04.1127.03`, `versionCode: 50020139`, `package: com.community.oneroom`)
- `x-tr-app`: `com.community.oneroom`
- `x-tr-version`: `<version_name>`
- `x-tr-device`: `<32-hex device_id>`
- `x-tr-region`: `US` (or ISO country code)
- `X-Client-Status`: `1`
- `X-Client-Info`: compact JSON (`separators=(",",":")`) with `package_name`, `version_name`, `version_code`, `os`, `os_version`, `device_id`, `install_store`, `brand`, `model`, `system_language`, `net`, `region`, `timezone`, `sp_code`.
- Guest / Authenticated token:
  - Before session token exists: `x-client-token` and `token` = `<ts_ms>,<md5(reverse(ts_ms))>`
  - After `POST /user-api/visitor-login` or server `X-User` response header: `Authorization: Bearer <jwt>` (and remove `x-client-token` / `token` to avoid stale token precedence).

### 2.2 `x-tr-signature` (HMAC-MD5 v2)
- Secret: `base64_decode("76iRl07s0xSN9jqmEWAt79EBJZulIQIsV64FZr2O")`
- **Critical JSON Content-Type rule**: POST requests with a body MUST use `content-type: application/json` (NO `; charset=utf-8`), otherwise the canonical string mismatches the wire header and upstream returns `HTTP 407 Signature invalid`.
- Canonical string (`\n`-joined, 7 lines):
  1. `METHOD` (`GET` / `POST`)
  2. `accept` header value
  3. `content-type` header value (`""` for empty-body GET)
  4. `content-length` decimal string (`""` if no body)
  5. `timestamp_ms`
  6. `md5_hex(body[:102400])` (`""` if no body)
  7. `path` or `path?sorted_query` where query pairs are decoded, duplicate keys last-wins, sorted ascending by key, and joined raw as `k=v` (without re-encoding)
- Output header: `x-tr-signature: <timestamp_ms>|2|<base64(HMAC-MD5(secret, canonical))>`
- Clock drift recovery: if upstream returns `HTTP 500` with body `code == "GW.4410"`, parse server time `JSON.parse(body.errorMsg).time`, compute `server_time - local_ms`, and retry once.

---

## 3. Web/H5 BFF Encrypted Playback (`/wefeed-h5api-bff/*`)

The live Web player replaces unencrypted `play-info` (which now returns `macdn.aoneroom.com/other/.../80da5272...mp4` decoys on mobile BFF) with ECDH + HKDF + HMAC-SHA256 + AES-256-GCM over `/wefeed-h5api-bff/subject/play/v2`.

### 3.1 Step 1 — Ephemeral ECDH Session Negotiation
- **Endpoint**: `POST https://officialmoviebox.com/wefeed-h5api-bff/play/crypto/session`
  - **Headers**: `Accept: application/json`, `Content-Type: application/json`, `Origin: https://officialmoviebox.com`, `Referer: https://officialmoviebox.com/`
    - Note: Calling this on `moviebox01.com` / `movieboxwatch.com` returns `403 SITE_MISMATCH`. `officialmoviebox.com` and `h5-api.aoneroom.com` (with matching `site`) succeed.
  - **Request Body**:
    ```json
    {"v": 1, "client_public_key": "<base64url_no_pad(65-byte X9.62 uncompressed P-256 point)>"}
    ```
  - **Response (`200 OK`)**:
    ```json
    {
      "code": 0,
      "message": "ok",
      "mode": "encrypted",
      "crypto": {
        "status": "ok",
        "v": 1,
        "kid": "<16-byte base64url key id>",
        "site": "officialmoviebox.com",
        "server_public_key": "<base64url 65-byte uncompressed P-256 point>",
        "salt": "<32-byte base64url salt>",
        "expires_at": "1796567027",
        "server_time": "1796565227"
      }
    }
    ```
    *(If server ever returns `mode: "plaintext"`, skip encryption/HMAC headers and read plaintext JSON directly.)*

### 3.2 Step 2 — Key Derivation (HKDF-SHA256)
- Compute 32-byte ECDH shared secret on `P-256` (`secp256r1`) from client private key and `server_public_key`.
- Derive two 32-byte keys with `HKDF(SHA-256, salt=b64u_dec(salt), length=32)`:
  - `aes_key`: `info = utf8(JSON(["wefeed-play", 1, kid, site]))` *(compact JSON, no spaces)*
  - `sign_key`: `info = utf8(JSON(["wefeed-play-sign", 1, kid, site]))`

### 3.3 Step 3 — Required Browser Fingerprint Header (`X-Play-Fingerprint`)
- **Critical**: Without `X-Play-Fingerprint`, `/subject/play/v2` and `/subject/download` succeed (`code: 0`) but return empty `{"streams": [], "hasResource": false}`!
- Value: `base64url_no_pad(utf8(compact_json))`:
  ```json
  {
    "v": 1,
    "d": {
      "c": ["<b64url sha256>", true],
      "g": ["Google Inc. (NVIDIA)", "ANGLE (...)"],
      "h": 8, "m": 8, "s": [1920, 1080], "t": "America/New_York",
      "l": ["en-US", "en"],
      "a": {"b": [["Chromium", "126"], ["Google Chrome", "126"]], "m": false, "p": "Linux"},
      "p": "Linux x86_64", "w": false
    },
    "url": "https://officialmoviebox.com/detail/<detailPath>",
    "pId": "ssr-movieboxId"
  }
  ```

### 3.4 Step 4 — Signed `GET /wefeed-h5api-bff/subject/play/v2`
- **Query Params** (all required):
  - `subjectId`: `<id>`
  - `se`: season (`0` for movies, `1+` for series)
  - `ep`: episode (`0` for movies, `1+` for series)
  - `detailPath`: slug from search `detailUrl` after `/detail/` (e.g. `blue-box-hindi-0enb9E1woE2`) — **if omitted or wrong slug, returns `streams: [], hasResource: false`!**
  - `streamSignType`: `"1"`
- **HMAC-SHA256 Canonical Message (`wefeed-play-sign-v1`)**:
  - Prefix bytes: `b"wefeed-play-sign-v1"`
  - `uint32_be(len(sorted_query_pairs))`
  - For each `(k, v)` sorted lexicographically by decoded `k`:
    - `uint32_be(len(utf8(k))) + utf8(k) + uint32_be(len(utf8(v))) + utf8(v)`
  - Followed by 4 length-prefixed strings (`uint32_be(len) + utf8`):
    1. `kid`
    2. `requestId` (`b64u_enc(16 random bytes)`)
    3. `"1"` (`X-Play-Sign-Version`)
    4. `timestamp_sec` (`server_time` / `Date.now() + offset` in seconds as string)
- **Request Headers**:
  - `Accept: application/json`
  - `Origin: https://officialmoviebox.com`
  - `Referer: https://officialmoviebox.com/detail/<detailPath>`
  - `X-Client-Info: {"timezone":"America/New_York"}`
  - `X-Request-Lang: en`
  - `X-No-High-Risk-Restrict: 0`
  - `X-Play-Fingerprint: <b64url>`
  - `X-Play-Key-Id: <kid>`
  - `X-Play-Request-Id: <requestId>`
  - `X-Play-Sign-Version: 1`
  - `X-Play-Timestamp: <timestamp_sec>`
  - `X-Play-Signature: <b64u_enc(HMAC-SHA256(sign_key, canonical_bytes))>`

### 3.5 Step 5 — AES-256-GCM Response Decryption
- Response envelope:
  ```json
  {"code": 0, "message": "ok", "data": {"v": 1, "kid": "...", "request_id": "...", "iv": "<12-byte b64url>", "ciphertext": "<b64url>"}}
  ```
- Verify `data.v == 1`, `data.kid == kid`, `data.request_id == requestId`.
- `aad = utf8(compact_json([1, kid, site, requestId]))`
- `plaintext = AES-256-GCM-Decrypt(key=aes_key, iv=b64u_dec(iv), ciphertext=b64u_dec(ciphertext), aad=aad)` (128-bit auth tag).
- Decrypted JSON schema:
  ```json
  {
    "streams": [
      {
        "format": "MP4",
        "id": "8574598021311255952",
        "url": "https://bcdnxw5.hakunaymatata.com/resource/...mp4?sign=...&t=...",
        "resolutions": "1080",
        "size": "324115465",
        "duration": 1465,
        "codecName": "h264",
        "signCookie": "",
        "signHeaderKey": "",
        "vipLocked": false
      }
    ],
    "freeNum": 999,
    "limited": false,
    "limitedCode": "",
    "dash": [],
    "hls": [],
    "hasResource": true,
    "vipLocked": false,
    "codecPriority": ["hevc", "h264"],
    "playConfig": {"adFree": false, "maxResolution": 480},
    "shareUnlocked": false
  }
  ```
- **Session retry codes**: If `reason` in `{"KEY_MISSING", "KEY_EXPIRED_OR_NOT_FOUND", "IP_MISMATCH"}`, discard cached ECDH session and re-negotiate `/play/crypto/session`.
- **Media CDN fetch requirement**: CDN URLs (`bcdnxw5.hakunaymatata.com`, `bcdnw.hakunaymatata.com`, `cacdn.hakunaymatata.com`) **strictly require `Referer: https://officialmoviebox.com/`** — requests without `Referer` are rejected with **`HTTP 429 Too Many Requests`**, while requests with `Referer: https://officialmoviebox.com/` return **`HTTP 206 Partial Content`** with `x-oss-cdn-auth: success` and `Range` support.

### 3.6 Download & Captions Endpoint (`GET /wefeed-h5api-bff/subject/download`)
- **Params**: `subjectId`, `se`, `ep`, `detailPath`
- **Headers**: Same `Origin`, `Referer`, `X-Client-Info`, `X-No-High-Risk-Restrict: 0`, and **`X-Play-Fingerprint`**.
- **Response** (`data`):
  - `downloads[]`: `resolution` (`480`, `1080`, ...), `url` (`bcdnw.hakunaymatata.com/...mp4`), `size`, `duration`, `vipLocked` (Note: `1080p` in `/download` may have `url: "", vipLocked: true` even when `/play/v2` returns unlocked `1080p` / `2160p` streams — prefer `/play/v2` for high-resolution URLs and `/download` `captions[]` for subtitles!).
  - `captions[]`: `id`, `lan`, `lanName`, `url` (`https://cacdn.hakunaymatata.com/subtitle/...srt?Policy=...&Signature=...&Key-Pair-Id=...`), `size`, `delay`.

---

## 4. Complete Catalog & Discovery Endpoint Matrix

| Endpoint | Method | Key Params / Body | Verified Response Structure |
| :--- | :--- | :--- | :--- |
| `/wefeed-mobile-bff/app/check-update` | `GET` | `versionCode`, `host` | `hasUpdate`, `installPkgUrl`, `installPkgVersionCode`, `forceUpdate`, `appStoreUrl` |
| `/wefeed-mobile-bff/user-api/visitor-login` | `POST` | `{"deviceModel": "Pixel 8 Pro"}` | `data.token` (HS256 JWT ~90d), `data.userId`, `X-User` header |
| `/wefeed-mobile-bff/tab-operating` | `GET` | `tabId` (int `0`..`n`) | `items[]` (`BANNER`, `SUBJECTS_MOVIE`, `SUBJECTS_TV`, `CUSTOM` groups) |
| `/wefeed-mobile-bff/subject-api/bottom-tab` | `GET` | — | `bottomTabs[]` with `subTabs[]` (`tabId` ints, `name`, `displayType`) |
| `/wefeed-mobile-bff/subject-api/filter-items` | `GET` | `tab_id` (int) | `typeList[]` (`subjectType`, genre/country/year filters) |
| `/wefeed-mobile-bff/tab/ranking-list` | `GET` | `tab_id` (int), `page`, `perPage` | `categoryList[]` + ranked subjects |
| `/wefeed-mobile-bff/subject-api/search/v2` | `POST` | `{"page":1,"perPage":20,"keyword":q,"tabId":"MovieTV"}` *(or `""`)* + `host` | `pager`, `results[{topicType:"SUBJECT", subjects:[...]}]` (`tabId="ALL"` returns `[]`) |
| `/wefeed-mobile-bff/subject-api/search-rank/v2` | `GET` | — | `hot[{category, name, items[]}]`, `everyoneSearch[]` |
| `/wefeed-mobile-bff/subject-api/search-suggest` | `GET` | `q` | `items[{word, subject}]`, `keyword` |
| `/wefeed-mobile-bff/subject-api/get` | `GET` | `subjectId`, `host` | Subject metadata, `detailUrl`, `dubs[]`, `staffList[]`, `resourceDetectors[]` |
| `/wefeed-mobile-bff/subject-api/dub-info` | `GET` | `subjectId`, `host` | `dubs[{subjectId, lanName, lanCode, original, type}]` (maps audio dubs to alt `subjectId`) |
| `/wefeed-mobile-bff/subject-api/season-info` | `GET` | `subjectId`, optional `se`, `startPosition`, `endPosition`, `pagerMode`, `host` | `seasons[{se, maxEp, resolutions[]}]` |
| `/wefeed-mobile-bff/subject-api/get-ext-captions` | `GET` | `subjectId`, `se`, `ep`, `resourceId`, `host` | `extCaptions[{id, lan, lanName, url}]` |
| `/wefeed-mobile-bff/subject-api/get-stream-captions` | `GET` | `subjectId`, `se`, `ep`, `streamId`, `host` | `extCaptions[{id, lan, lanName, url}]` |
| `/wefeed-mobile-bff/subject-api/play-info` | `GET` | `subjectId`, `se`, `ep`, `host` | **WARNING**: Serves decoy `80da5272...mp4` (`duration=23`, `size=824720`, `signCookie=""`) for unaccepted clients; historically returned `signCookie` CloudFront/EdgeCache HLS/DASH. |
| `/wefeed-mobile-bff/subject-api/resource` | `GET` | `subjectId`, `se`, `epFrom`, `epTo`, `page`, `perPage`, `resolution`, `host` | **WARNING**: Mirrors `80da5272...mp4` decoy when play-info throttles; real entries use `bcdn.hakunaymatata.com`. |
| `/wefeed-h5api-bff/subject/trending` | `GET` | `page`, `perPage` | `subjectList[]` + issues anonymous `X-User` header & `token` cookie (`atp=3`). |
| `/wefeed-h5api-bff/subject/search` | `POST` | `{"keyword":q,"page":1,"perPage":20,"subjectType":0}` *(requires `Authorization`/`token` cookie from `/trending`)* | `pager`, `items[]` including `detailPath` |
| `/wefeed-h5api-bff/subject/search-suggest` | `POST` | `{"keyword":q,"perPage":10}` | `items[{type, word, subject}]` |
| `/wefeed-h5api-bff/play/crypto/session` | `POST` | `{"v":1,"client_public_key":...}` | ECDH P-256 session keys (`kid`, `site`, `salt`, `server_public_key`, `server_time`, `expires_at`) |
| `/wefeed-h5api-bff/subject/play/v2` | `GET` | `subjectId`, `se`, `ep`, `detailPath`, `streamSignType=1` + HMAC + `X-Play-Fingerprint` | AES-GCM encrypted `streams[]` (360p–2160p real `bcdnxw5.hakunaymatata.com` MP4s) |
| `/wefeed-h5api-bff/subject/download` | `GET` | `subjectId`, `se`, `ep`, `detailPath` + `X-Play-Fingerprint` | `downloads[]` (`480p` free), `captions[]` (`.srt`) |

---

## 5. Content Classification, 18+ Adult Signals & Decoy Signatures

### 5.1 Subject Types (`subjectType`)
- `1`: Movie
- `2`: TV Series / Anime Series
- `6`: Music Video
- `7`: ShortTV (vertical short dramas; frequently contains `AiAdult` spam such as `"Classmate XX's Mom"`)

### 5.2 Live-Observed 18+ / Porn / NSFW Signals
Upstream search does **not** filter adult content server-side (even with `restrictKid: 1`, `kidMode: 1`, or `X-No-High-Risk-Restrict` set on `search/v2`). Safe filtering MUST inspect these subject fields:
1. **`restrictKid == 1`**: Observed on hentai/adult/erotica even when `genre` reads `"Anime"` or `"Drama"` (e.g. `Sotsugyou XX densha`, `Baka na Imouto ... xx`, `Secret of Beauty`, `Why the Hell are You Here, Teacher!?`, `PASCALSSUBSLUTS`, `ADULT TIME`). All mainstream `TV-14` / `TV-MA` / `R` anime & movies tested (`Blue Box`, `Jujutsu Kaisen`, `Chainsaw Man`, `Deadpool`, `Game of Thrones`, `One Piece`, `Hanu Man`) carry **`restrictKid: 0`**.
2. **`subjectType == 7` (ShortTV)**: Vertical spam & `AiAdult` shorts.
3. **`genre` tokens**: `Adult`, `AiAdult`, `Erotic`, `Hentai`, `Softcore`, `NSFW`, and `Hot` paired with romance/erotica (`Erotic, Hot, Romance`).
4. **Title / description keywords & multi-script porn patterns**:
   - Substrings: `aiadult`, `18+`, `hentai`, `porn`, `nsfw`, `onlyfans`, `softcore`, `creampie`, `bareback`, `pegging`, `femdom`, `futa`, `nudist`, `brazzers`, `pornhub`, `xvideos`, `xnxx`, `jav`
   - Word-boundary regex: `\b(sex|xxx|xx|nude|ecchi|uncensored|adult|erotic|milf|anal|orgy|sluts?|pussy|cock|dick|fuck(?:ed|ing)?|stepsis(?:ter)?|stepmom|stepbro(?:ther)?|bbc)\b`
   - Arabic/CJK porn tokens observed directly in upstream search results: `سكس`, `نيك`, `محارم`, `طيز`, `ميلف`, `母狗`, `调教`, `无码`

### 5.3 Known Decoy & Invalid Stream Patterns (Must Reject)
- Exact known decoy hashes/paths:
  - `b164fbfb4347792950bdfbfb563d39d9` (`/other/2026/09/04/...mp4`)
  - `80da52722ee7de7a4303290af6783424` (`/other/2026/10/10/...mp4`, `23s`, `824,720 bytes`)
  - Any `macdn.aoneroom.com`, `aoneroom.com/other`, `/other/`, `/upgrade/`, `/notice/`, `dummy`, `decoy`, `update_app`, `app_update`
- Heuristic decoy guard: `duration > 0 && duration <= 35 && size_bytes > 0 && size_bytes <= 2_500_000 && aoneroom.com` -> reject unless `signCookie` decodes a real `hakunaymatata.com` / HLS / DASH manifest.
- Non-media harvester guard: Never treat `.jpg`, `.jpeg`, `.png`, `.webp`, `.html`, `.htm`, `detailUrl`, `pbcdn.aoneroom.com/image/`, `ailok.pe/info/`, or `fzmovies.cms` HTML pages as video streams.
