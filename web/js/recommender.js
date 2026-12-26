const COMPLETED_THRESHOLD = 0.85;
const CONTINUE_HIDE_THRESHOLD = 0.92;
const ABANDON_MAX_RATIO = 0.1;
const ABANDON_MIN_MS = 15000;

export function shouldShowInContinueWatching(progress) {
  if (!progress || progress.positionMs <= 0) return false;
  if (progress.durationMs <= 0) return true;
  return progress.positionMs / progress.durationMs < CONTINUE_HIDE_THRESHOLD;
}

export function recommend({ candidates, watchHistory, watchlist, feedbackMap, limit = 14 }) {
  if (!candidates.length) return null;
  const feedbackEntries = Object.entries(feedbackMap || {});
  if (!watchHistory.length && !watchlist.length && !feedbackEntries.length) return null;

  const byId = new Map(candidates.map((c) => [c.subjectId, c]));
  const genreScores = new Map();
  let movieAffinity = 0;
  let seriesAffinity = 0;
  const completedIds = new Set();
  const dislikedIds = new Set();
  let latestCompleted = null;
  let latestLovedTitle = null;

  const bumpGenres = (subject, weight) => {
    if (!subject?.genre) return;
    for (const g of subject.genre.split(",")) {
      const k = g.trim().toLowerCase();
      if (k) genreScores.set(k, (genreScores.get(k) || 0) + weight);
    }
  };

  for (const entry of watchHistory) {
    const ratio = entry.durationMs > 0 ? Math.min(1, Math.max(0, entry.positionMs / entry.durationMs)) : 0;
    let weight = 0.4;
    if (ratio >= COMPLETED_THRESHOLD) {
      completedIds.add(entry.subjectId);
      if (!latestCompleted || entry.updatedAt > latestCompleted.updatedAt) latestCompleted = entry;
      weight = 3.0;
    } else if (ratio >= 0.15) {
      weight = 1.2;
    } else if (entry.durationMs > 0 && ratio < ABANDON_MAX_RATIO && entry.positionMs >= ABANDON_MIN_MS) {
      weight = -0.8;
    }
    const isSeries = entry.subjectType === 2 || entry.subjectType === 7 || entry.season > 0 || entry.episode > 0;
    if (isSeries) seriesAffinity += weight;
    else movieAffinity += weight;
    bumpGenres(byId.get(entry.subjectId), weight);
  }

  for (const wl of watchlist) {
    const isSeries = wl.subjectType === 2 || wl.subjectType === 7;
    if (isSeries) seriesAffinity += 1.5;
    else movieAffinity += 1.5;
    bumpGenres(byId.get(wl.subjectId) || wl, 1.8);
  }

  for (const [sid, sentiment] of feedbackEntries) {
    const subject = byId.get(sid);
    let fbWeight = 0;
    if (sentiment === 2) {
      if (!latestLovedTitle && subject) latestLovedTitle = subject.title;
      dislikedIds.add(sid);
      fbWeight = 4.0;
    } else if (sentiment === 1) {
      fbWeight = 2.0;
    } else if (sentiment === -1) {
      dislikedIds.add(sid);
      fbWeight = -3.5;
    }
    if (fbWeight && subject) {
      if (subject.isSeries) seriesAffinity += fbWeight * 0.5;
      else movieAffinity += fbWeight * 0.5;
      bumpGenres(subject, fbWeight);
    }
  }

  if (!genreScores.size && movieAffinity === 0 && seriesAffinity === 0) return null;

  const seen = new Set();
  const ranked = candidates
    .filter((item) => {
      if (seen.has(item.subjectId)) return false;
      seen.add(item.subjectId);
      return !completedIds.has(item.subjectId) && !dislikedIds.has(item.subjectId);
    })
    .map((item) => {
      let gScore = 0;
      for (const g of (item.genre || "").split(",")) {
        const k = g.trim().toLowerCase();
        if (k) gScore += genreScores.get(k) || 0;
      }
      const formatBonus =
        (!item.isSeries && movieAffinity > seriesAffinity) || (item.isSeries && seriesAffinity > movieAffinity)
          ? 0.8
          : 0;
      const ratingScore = (Number(item.rating) || 6.0) * 0.35;
      return { item, score: gScore + formatBonus + ratingScore };
    })
    .sort((a, b) => b.score - a.score)
    .slice(0, limit)
    .map((x) => x.item);

  if (!ranked.length) return null;
  const sectionTitle = latestLovedTitle
    ? `Because You Loved ${latestLovedTitle}`
    : latestCompleted
      ? `Because You Finished ${latestCompleted.title}`
      : "Picked For You";
  return { sectionTitle, items: ranked };
}

function normalizeText(text) {
  return String(text || "")
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase()
    .trim();
}

function tokenize(text) {
  return normalizeText(text)
    .split(/[^a-z0-9]+/)
    .filter(Boolean);
}

export function fuzzyFilterAndRank(pool, query) {
  const tokens = tokenize(query);
  if (!tokens.length) return pool;
  const qNorm = normalizeText(query);
  const qCompact = qNorm.replace(/[^a-z0-9]/g, "");

  return pool
    .map((item) => {
      const tNorm = normalizeText(item.title);
      const tCompact = tNorm.replace(/[^a-z0-9]/g, "");
      const words = tokenize(`${tNorm} ${item.genre || ""} ${item.releaseYear || ""}`);
      let score = 0;
      if (tNorm === qNorm) score += 220;
      else if (tNorm.startsWith(qNorm)) score += 135;
      else if (tNorm.includes(qNorm)) score += 90;
      if (qCompact.length >= 3) {
        if (tCompact === qCompact) score += 190;
        else if (tCompact.startsWith(qCompact)) score += 135;
        else if (tCompact.includes(qCompact)) score += 95;
      }
      let matched = 0;
      for (const tok of tokens) {
        let best = 0;
        for (const w of words) {
          if (w === tok) best = Math.max(best, 65);
          else if (w.startsWith(tok)) best = Math.max(best, 48);
          else if (w.includes(tok)) best = Math.max(best, 35);
        }
        if (best > 0) {
          matched++;
          score += best;
        }
      }
      if (matched < (tokens.length === 1 ? 1 : Math.ceil(tokens.length * 0.6))) return null;
      if (matched === tokens.length && tokens.length > 1) score += 55;
      return { item, score };
    })
    .filter(Boolean)
    .sort((a, b) => b.score - a.score || a.item.title.localeCompare(b.item.title))
    .map((x) => x.item);
}
