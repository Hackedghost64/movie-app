# Screenplay Standalone Edge Gateway (Cloudflare Worker)

Zero-dependency Cloudflare Worker that makes the **GitHub Pages website** (`https://hackedghost64.github.io/movie-app/`) completely **standalone** with no local server required (100,000 free requests/day on Cloudflare's free plan).

## What it handles
- Mobile BFF `x-tr-signature` (HMAC-MD5 v2) signing & visitor login
- Encrypted Web/H5 `play/v2` stream resolution (WebCrypto ECDH P-256 + HKDF-SHA256 + AES-256-GCM + HMAC-SHA256)
- Deterministic little-endian Base62 `detailPath` synthesis & decoy guards
- Range-aware `/proxy/media?url=...` relay attaching `Referer: https://officialmoviebox.com/`
- Full CORS headers for browser & LG webOS TV playback

## 1-Minute Free Deploy
```bash
cd worker
npx wrangler login
npx wrangler deploy
```

Copy the deployed URL (e.g. `https://screenplay-gateway.<your-subdomain>.workers.dev`), then in GitHub open:
**Settings → Secrets and variables → Actions → Variables → New repository variable**
- Name: `SCREENPLAY_GATEWAY_URL`
- Value: `https://screenplay-gateway.<your-subdomain>.workers.dev`

Re-run **Deploy Screenplay Web to GitHub Pages** once, and from then on anyone who opens `https://hackedghost64.github.io/movie-app/` gets an instant, zero-setup streaming website.
