import { getGatewayConfig } from "./storage.js";

const BLOCKED_SUBSTRINGS = [
  "erotic", "aiadult", "18+", "hentai", "porn", "nsfw", "onlyfans", "softcore",
  "creampie", "bareback", "pegging", "femdom", "futa", "nudist",
  "brazzers", "pornhub", "xvideos", "xnxx",
  "سكس", "نيك", "محارم", "طيز", "ميلف", "母狗", "调教", "无码",
];

const BLOCKED_WORD_RE = /\b(sex|xxx|xx|nude|ecchi|uncensored|adult|erotic|milf|anal|orgy|sluts?|pussy|cock|dick|fuck(?:ed|ing)?|bbc)\b/i;

export function isDecoyUrl(url) {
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
  ].some((pat) => u.includes(pat));
}

function isBlockedAdultOrSpam(obj, title, genre, description, subjectType) {
  if ([5, 6, 7, 9].includes(Number(subjectType))) return true;
  if (obj.restrictKid === 1 || obj.restrictKid === true || String(obj.restrictKid) === "1") return true;
  if (Number(obj.isAdult) === 1 || obj.adult === true) return true;
  const restrictLevel = String(obj.restrictLevel || "").toLowerCase();
  if (["18", "adult", "nsfw", "r18"].some((t) => restrictLevel.includes(t))) return true;
  const combined = `${title} ${genre} ${obj.corner || ""} ${description}`.toLowerCase();
  if (BLOCKED_SUBSTRINGS.some((s) => combined.includes(s))) return true;
  return BLOCKED_WORD_RE.test(combined);
}

export function normalizeSubject(obj) {
  if (!obj || typeof obj !== "object") return null;
  const subjectId = String(obj.subjectId || obj.id || "").trim();
  const title = String(obj.title || obj.name || "").trim();
  if (!subjectId || !title) return null;

  const subjectType = Number(obj.subjectType || 1);
  const genre = String(obj.genre || "");
  const description = String(obj.description || obj.desc || "");
  if (isBlockedAdultOrSpam(obj, title, genre, description, subjectType)) return null;

  const coverUrl =
    (obj.cover && typeof obj.cover === "object" ? obj.cover.url : "") ||
    obj.coverUrl ||
    (typeof obj.cover === "string" && obj.cover.startsWith("http") ? obj.cover : "") ||
    "";
  const backdropUrl =
    (obj.stills && typeof obj.stills === "object" ? obj.stills.url : "") ||
    obj.backdropUrl ||
    coverUrl;

  const releaseDate = String(obj.releaseDate || "");
  const releaseYear = releaseDate.length >= 4 ? releaseDate.slice(0, 4) : String(obj.releaseYear || "");
  const scoreNum = Number(obj.score || 0);
  const rating =
    String(obj.imdbRate || obj.imdbRatingValue || "") ||
    (scoreNum > 0 ? scoreNum.toFixed(1) : "");

  const durationSec = Number(obj.durationSeconds || obj.duration || 0);
  return {
    subjectId,
    title,
    coverUrl,
    backdropUrl,
    subjectType,
    isSeries: subjectType === 2 || subjectType === 7,
    releaseYear,
    rating,
    genre,
    description,
    durationMinutes: durationSec > 0 ? Math.floor(durationSec / 60) : 0,
    hasResource: obj.hasResource !== false,
  };
}

function buildHeaders() {
  const { apiKey } = getGatewayConfig();
  const headers = { Accept: "application/json" };
  if (apiKey) headers["X-API-Key"] = apiKey;
  return headers;
}

async function gwFetch(path, { overrideUrl, overrideKey, timeoutMs = 18000 } = {}) {
  const cfg = getGatewayConfig();
  const baseUrl = (overrideUrl !== undefined ? overrideUrl : cfg.url).replace(/\/+$/, "");
  if (!baseUrl) {
    throw new Error("No Screenplay Gateway URL configured. Open Gateway settings to connect.");
  }
  const headers = { Accept: "application/json" };
  const key = overrideKey !== undefined ? overrideKey : cfg.apiKey;
  if (key) headers["X-API-Key"] = key;

  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const resp = await fetch(`${baseUrl}${path}`, {
      headers,
      signal: ctrl.signal,
    });
    const text = await resp.text();
    let json = {};
    try {
      json = text ? JSON.parse(text) : {};
    } catch {
      throw new Error(`Invalid JSON response (HTTP ${resp.status})`);
    }
    if (!resp.ok) {
      const msg = json?.error?.message || `HTTP ${resp.status}`;
      throw new Error(msg);
    }
    return json;
  } catch (err) {
    if (err.name === "AbortError") throw new Error("Gateway request timed out");
    throw err;
  } finally {
    clearTimeout(timer);
  }
}

export function buildMediaProxyUrl(rawUrl) {
  if (!rawUrl) return "";
  const { url, apiKey } = getGatewayConfig();
  if (!url) return rawUrl;
  const qs = new URLSearchParams({ url: rawUrl });
  if (apiKey) qs.set("api_key", apiKey);
  return `${url}/proxy/media?${qs.toString()}`;
}

export async function checkHealth(overrideUrl, overrideKey) {
  const start = performance.now();
  const data = await gwFetch("/health", { overrideUrl, overrideKey, timeoutMs: 8000 });
  return { ...data, latencyMs: Math.round(performance.now() - start) };
}

function parseHomeFeed(root) {
  const data = root?.data || root || {};
  const list = data.items || data.operatingList || [];
  const sections = [];
  let hero = null;

  for (const op of list) {
    const title = String(op.title || "Featured");
    if (/coming soon|upcoming/i.test(title)) continue;
    const seen = new Set();
    const items = [];
    const addUnique = (item) => {
      if (item && item.hasResource && !seen.has(item.subjectId)) {
        seen.add(item.subjectId);
        items.push(item);
      }
    };

    const banners = op.banner?.banners || op.banner?.items || [];
    for (const b of banners) {
      const subj = normalizeSubject(b.subject || b);
      if (subj) {
        if (b.image?.url) subj.backdropUrl = b.image.url;
        if (!hero) hero = subj;
        addUnique(subj);
      }
    }

    for (const s of op.subjects || []) {
      const subj = normalizeSubject(s);
      if (subj) {
        if (!hero) hero = subj;
        addUnique(subj);
      }
    }

    for (const tab of op.rankingListData?.items || []) {
      for (const s of tab.subjects || []) {
        const subj = normalizeSubject(s);
        if (subj) {
          if (!hero) hero = subj;
          addUnique(subj);
        }
      }
    }

    if (items.length) {
      sections.push({
        title: op.type === "BANNER" ? "SPOTLIGHT REEL" : title,
        items,
      });
    }
  }
  return { hero, sections };
}

function parseRankFeed(root) {
  const data = root?.data || root || {};
  const sections = [];
  let hero = null;
  for (const cat of data.hot || []) {
    const items = (cat.items || []).map(normalizeSubject).filter(Boolean);
    if (items.length) {
      if (!hero) hero = items[0];
      sections.push({ title: cat.name || "Trending", items });
    }
  }
  return { hero, sections };
}

export async function getHomeFeed() {
  try {
    const tabJson = await gwFetch("/discover/tabs?tab_id=1&version=0");
    const parsed = parseHomeFeed(tabJson);
    if (parsed.hero || parsed.sections.length) return parsed;
  } catch {
    // fallback to search/rank
  }
  const rankJson = await gwFetch("/search/rank");
  return parseRankFeed(rankJson);
}

export async function getTrendingSuggestions() {
  const rankJson = await gwFetch("/search/rank");
  const feed = parseRankFeed(rankJson);
  const seen = new Set();
  return feed.sections
    .flatMap((s) => s.items)
    .filter((it) => {
      if (seen.has(it.subjectId)) return false;
      seen.add(it.subjectId);
      return true;
    });
}

export async function searchTitles(keyword, { type = null, page = 1 } = {}) {
  const qs = new URLSearchParams({ q: keyword, page: String(page), per_page: "20" });
  if (type === 1 || type === 2) qs.set("type", String(type));
  const json = await gwFetch(`/search?${qs.toString()}`);

  const resultsNode = json?.data?.results || [];
  const rawSubjects = [];
  const seen = new Set();
  for (const sec of resultsNode) {
    for (const s of sec.subjects || []) {
      const subj = normalizeSubject(s);
      if (subj && (subj.subjectType === 1 || subj.subjectType === 2) && !seen.has(subj.subjectId)) {
        seen.add(subj.subjectId);
        rawSubjects.push(subj);
      }
    }
  }
  if (rawSubjects.length) return rawSubjects;

  // Fallback to normalized array if upstream shape changed
  const norm = json?.normalized?.items || json?.normalized || [];
  if (Array.isArray(norm)) {
    return norm
      .map((n) =>
        normalizeSubject({
          subjectId: n.id || n.subjectId,
          title: n.title,
          coverUrl: n.cover || n.coverUrl,
          subjectType: n.type === "tv" || n.subjectType === 2 ? 2 : 1,
          releaseDate: n.year || n.releaseDate,
          rating: n.rating || n.imdbRate,
          genre: n.genre,
          description: n.description,
        })
      )
      .filter(Boolean);
  }
  return [];
}

export async function getTitleDetail(subjectId) {
  const json = await gwFetch(`/titles/${encodeURIComponent(subjectId)}`);
  const data = json?.data || json || {};
  return normalizeSubject(data.subject || data);
}

export async function getSeasons(subjectId) {
  const json = await gwFetch(`/titles/${encodeURIComponent(subjectId)}/seasons`);
  const arr = json?.data?.seasons || [];
  const seasons = arr
    .map((s, idx) => {
      const seasonNumber = Number(s.se || s.season || idx + 1);
      const maxEp = Number(s.maxEp || s.maxEpisode || s.episodeCount || 0);
      const eps = Array.isArray(s.episodes) && s.episodes.length
        ? s.episodes.map((e, j) => ({
            season: seasonNumber,
            episode: Number(e.ep || e.episode || j + 1),
            title: e.title || `Episode ${e.ep || e.episode || j + 1}`,
            durationMinutes: Math.floor(Number(e.duration || 0) / 60),
          }))
        : Array.from({ length: maxEp }, (_, j) => ({
            season: seasonNumber,
            episode: j + 1,
            title: `Episode ${j + 1}`,
            durationMinutes: 0,
          }));
      return { seasonNumber, episodeCount: eps.length, episodes: eps };
    })
    .filter((s) => s.seasonNumber > 0 && s.episodeCount > 0)
    .sort((a, b) => a.seasonNumber - b.seasonNumber);

  // Hydrate episode titles for Season 1 if missing
  if (seasons.length && seasons[0].episodes.every((e) => e.title === `Episode ${e.episode}`)) {
    try {
      const epJson = await gwFetch(
        `/titles/${encodeURIComponent(subjectId)}/episodes?season=${seasons[0].seasonNumber}&start=1&end=100`
      );
      const epArr = epJson?.data?.episodes || [];
      if (epArr.length) {
        seasons[0].episodes = epArr
          .map((e, j) => ({
            season: seasons[0].seasonNumber,
            episode: Number(e.ep || e.episode || j + 1),
            title: e.title || `Episode ${e.ep || e.episode || j + 1}`,
            durationMinutes: Math.floor(Number(e.duration || 0) / 60),
          }))
          .sort((a, b) => a.episode - b.episode);
        seasons[0].episodeCount = seasons[0].episodes.length;
      }
    } catch {
      // keep numbered placeholders
    }
  }
  return seasons;
}

export async function getStreams(subjectId, season = 0, episode = 0) {
  const qs = new URLSearchParams({ season: String(season), episode: String(episode) });
  const json = await gwFetch(`/titles/${encodeURIComponent(subjectId)}/stream?${qs.toString()}`);
  const rawList = [];
  if (json.selected) rawList.push(json.selected);
  if (Array.isArray(json.alternatives)) rawList.push(...json.alternatives);

  const seen = new Set();
  const clean = [];
  for (const st of rawList) {
    if (!st?.url || isDecoyUrl(st.url) || seen.has(st.url)) continue;
    seen.add(st.url);
    const res = st.max_resolution || (Array.isArray(st.resolutions) ? st.resolutions[0] : "AUTO");
    clean.push({
      url: st.url,
      proxyUrl: buildMediaProxyUrl(st.url),
      kind: String(st.kind || "mp4").toUpperCase(),
      resolution: String(res).endsWith("p") ? String(res) : `${res}p`,
      sizeMb: st.size_mb || null,
    });
  }
  return clean;
}

export async function getDownloadResources(subjectId, season = 0, episode = 0) {
  const qs = new URLSearchParams({ season: String(season), episode: String(episode) });
  const json = await gwFetch(`/titles/${encodeURIComponent(subjectId)}/download?${qs.toString()}`);
  return (json.all || [])
    .filter((r) => r.signed_url && !isDecoyUrl(r.signed_url))
    .map((r) => ({
      resolution: r.resolution || "HD",
      sizeMb: r.size_mb || null,
      url: r.signed_url,
      proxyUrl: buildMediaProxyUrl(r.signed_url),
    }));
}

export async function getSubtitles(subjectId, season = 1, episode = 1) {
  try {
    const qs = new URLSearchParams({ season: String(season), episode: String(episode) });
    const json = await gwFetch(`/titles/${encodeURIComponent(subjectId)}/subtitles?${qs.toString()}`);
    return (json.subtitles || []).filter((s) => s.url);
  } catch {
    return [];
  }
}

export async function loadSubtitleAsVttBlobUrl(srtUrl) {
  const resp = await fetch(buildMediaProxyUrl(srtUrl), { headers: buildHeaders() });
  if (!resp.ok) throw new Error(`Subtitle fetch HTTP ${resp.status}`);
  const srtText = await resp.text();
  const vtt =
    "WEBVTT\n\n" +
    srtText
      .replace(/\r+/g, "")
      .replace(/(\d{2}:\d{2}:\d{2}),(\d{3})/g, "$1.$2")
      .trim();
  return URL.createObjectURL(new Blob([vtt], { type: "text/vtt" }));
}
