const KEYS = {
  gatewayUrl: "screenplay_gateway_url",
  apiKey: "screenplay_api_key",
  watchlist: "screenplay_watchlist_v1",
  progress: "screenplay_progress_v1",
  feedback: "screenplay_feedback_v1",
};

function readJson(key, fallback) {
  try {
    const raw = localStorage.getItem(key);
    return raw ? JSON.parse(raw) : fallback;
  } catch {
    return fallback;
  }
}

function writeJson(key, value) {
  try {
    localStorage.setItem(key, JSON.stringify(value));
  } catch {
    // ignore quota errors
  }
}

export function normalizeGatewayUrl(raw) {
  if (!raw) return "";
  return String(raw).trim().replace(/\/+$/, "");
}

export function getGatewayConfig() {
  const params = new URLSearchParams(window.location.search);
  const queryGw = normalizeGatewayUrl(params.get("gateway"));
  if (queryGw) {
    localStorage.setItem(KEYS.gatewayUrl, queryGw);
  }
  const injected = window.__SCREENPLAY_CONFIG__ || {};
  const url =
    queryGw ||
    normalizeGatewayUrl(localStorage.getItem(KEYS.gatewayUrl)) ||
    normalizeGatewayUrl(injected.gatewayUrl);
  const apiKey =
    (params.get("key") || "").trim() ||
    (localStorage.getItem(KEYS.apiKey) || "").trim() ||
    (injected.apiKey || "").trim();
  return { url, apiKey };
}

export function saveGatewayConfig(url, apiKey) {
  const cleanUrl = normalizeGatewayUrl(url);
  if (cleanUrl) localStorage.setItem(KEYS.gatewayUrl, cleanUrl);
  else localStorage.removeItem(KEYS.gatewayUrl);

  const cleanKey = (apiKey || "").trim();
  if (cleanKey) localStorage.setItem(KEYS.apiKey, cleanKey);
  else localStorage.removeItem(KEYS.apiKey);
}

export function getWatchlist() {
  const list = readJson(KEYS.watchlist, []);
  return Array.isArray(list) ? list : [];
}

export function isInWatchlist(subjectId) {
  return getWatchlist().some((it) => it.subjectId === String(subjectId));
}

export function toggleWatchlist(item) {
  const list = getWatchlist();
  const idx = list.findIndex((it) => it.subjectId === String(item.subjectId));
  if (idx >= 0) {
    list.splice(idx, 1);
    writeJson(KEYS.watchlist, list);
    return false;
  }
  list.unshift({
    subjectId: String(item.subjectId),
    title: item.title || "Untitled",
    coverUrl: item.coverUrl || "",
    backdropUrl: item.backdropUrl || item.coverUrl || "",
    subjectType: item.subjectType || 1,
    releaseYear: item.releaseYear || "",
    rating: item.rating || "",
    genre: item.genre || "",
    description: item.description || "",
    addedAt: Date.now(),
  });
  writeJson(KEYS.watchlist, list.slice(0, 200));
  return true;
}

export function makeProgressKey(subjectId, season = 0, episode = 0) {
  return `${subjectId}:${season || 0}:${episode || 0}`;
}

export function getWatchHistory() {
  const map = readJson(KEYS.progress, {});
  return Object.values(map).sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0));
}

export function getProgress(subjectId, season = 0, episode = 0) {
  const map = readJson(KEYS.progress, {});
  return map[makeProgressKey(subjectId, season, episode)] || null;
}

export function getLatestProgressForSubject(subjectId) {
  return getWatchHistory().find((p) => p.subjectId === String(subjectId)) || null;
}

export function saveProgress({
  subjectId,
  title,
  coverUrl,
  subjectType,
  season = 0,
  episode = 0,
  positionSec = 0,
  durationSec = 0,
}) {
  if (!subjectId || positionSec <= 0) return;
  if (durationSec > 0 && durationSec <= 45) return; // never persist short decoys
  const map = readJson(KEYS.progress, {});
  const key = makeProgressKey(subjectId, season, episode);
  map[key] = {
    key,
    subjectId: String(subjectId),
    title: title || "Screenplay",
    coverUrl: coverUrl || "",
    subjectType: subjectType || 1,
    season: Number(season) || 0,
    episode: Number(episode) || 0,
    positionMs: Math.round(positionSec * 1000),
    durationMs: Math.round(Math.max(durationSec, positionSec) * 1000),
    updatedAt: Date.now(),
  };
  writeJson(KEYS.progress, map);
}

export function removeProgress(key) {
  const map = readJson(KEYS.progress, {});
  delete map[key];
  writeJson(KEYS.progress, map);
}

export function getFeedbackMap() {
  return readJson(KEYS.feedback, {});
}

export function getFeedback(subjectId) {
  return getFeedbackMap()[String(subjectId)] || 0;
}

export function toggleFeedback(subjectId, targetSentiment = 2) {
  const map = getFeedbackMap();
  const id = String(subjectId);
  if (map[id] === targetSentiment) {
    delete map[id];
  } else {
    map[id] = targetSentiment;
  }
  writeJson(KEYS.feedback, map);
  return map[id] || 0;
}
