(function () {
  "use strict";
  var SP = (window.Screenplay = window.Screenplay || {});

  var COMPLETED_THRESHOLD = 0.85;
  var CONTINUE_HIDE_THRESHOLD = 0.92;
  var ABANDON_MAX_RATIO = 0.1;
  var ABANDON_MIN_MS = 15000;

  function shouldShowInContinueWatching(progress) {
    if (!progress || progress.positionMs <= 0) return false;
    if (progress.durationMs <= 0) return true;
    return progress.positionMs / progress.durationMs < CONTINUE_HIDE_THRESHOLD;
  }

  function bumpGenres(map, subject, weight) {
    if (!subject || !subject.genre) return;
    var parts = String(subject.genre).split(",");
    for (var i = 0; i < parts.length; i++) {
      var k = parts[i].trim().toLowerCase();
      if (k) map[k] = (map[k] || 0) + weight;
    }
  }

  function recommend(opts) {
    var candidates = opts.candidates || [];
    var watchHistory = opts.watchHistory || [];
    var watchlist = opts.watchlist || [];
    var feedbackMap = opts.feedbackMap || {};
    var limit = opts.limit || 14;
    var fbKeys = Object.keys(feedbackMap);
    if (!candidates.length) return null;
    if (!watchHistory.length && !watchlist.length && !fbKeys.length) return null;

    var byId = {};
    for (var i = 0; i < candidates.length; i++) {
      byId[candidates[i].subjectId] = candidates[i];
    }

    var genreScores = {};
    var movieAffinity = 0;
    var seriesAffinity = 0;
    var completedIds = {};
    var dislikedIds = {};
    var latestCompleted = null;
    var latestLovedTitle = null;

    for (var h = 0; h < watchHistory.length; h++) {
      var entry = watchHistory[h];
      var ratio = entry.durationMs > 0 ? Math.min(1, Math.max(0, entry.positionMs / entry.durationMs)) : 0;
      var weight = 0.4;
      if (ratio >= COMPLETED_THRESHOLD) {
        completedIds[entry.subjectId] = true;
        if (!latestCompleted || entry.updatedAt > latestCompleted.updatedAt) latestCompleted = entry;
        weight = 3.0;
      } else if (ratio >= 0.15) {
        weight = 1.2;
      } else if (entry.durationMs > 0 && ratio < ABANDON_MAX_RATIO && entry.positionMs >= ABANDON_MIN_MS) {
        weight = -0.8;
      }
      var isSer = entry.subjectType === 2 || entry.subjectType === 7 || entry.season > 0 || entry.episode > 0;
      if (isSer) seriesAffinity += weight;
      else movieAffinity += weight;
      bumpGenres(genreScores, byId[entry.subjectId], weight);
    }

    for (var w = 0; w < watchlist.length; w++) {
      var wl = watchlist[w];
      if (wl.subjectType === 2 || wl.subjectType === 7) seriesAffinity += 1.5;
      else movieAffinity += 1.5;
      bumpGenres(genreScores, byId[wl.subjectId] || wl, 1.8);
    }

    for (var f = 0; f < fbKeys.length; f++) {
      var sid = fbKeys[f];
      var sent = feedbackMap[sid];
      var subj = byId[sid];
      var fw = 0;
      if (sent === 2) {
        if (!latestLovedTitle && subj) latestLovedTitle = subj.title;
        dislikedIds[sid] = true;
        fw = 4.0;
      } else if (sent === 1) {
        fw = 2.0;
      } else if (sent === -1) {
        dislikedIds[sid] = true;
        fw = -3.5;
      }
      if (fw && subj) {
        if (subj.isSeries) seriesAffinity += fw * 0.5;
        else movieAffinity += fw * 0.5;
        bumpGenres(genreScores, subj, fw);
      }
    }

    if (Object.keys(genreScores).length === 0 && movieAffinity === 0 && seriesAffinity === 0) return null;

    var seen = {};
    var scored = [];
    for (var c = 0; c < candidates.length; c++) {
      var item = candidates[c];
      if (seen[item.subjectId] || completedIds[item.subjectId] || dislikedIds[item.subjectId]) continue;
      seen[item.subjectId] = true;
      var gScore = 0;
      var gs = String(item.genre || "").split(",");
      for (var gi = 0; gi < gs.length; gi++) {
        var gk = gs[gi].trim().toLowerCase();
        if (gk) gScore += genreScores[gk] || 0;
      }
      var formatBonus =
        (!item.isSeries && movieAffinity > seriesAffinity) || (item.isSeries && seriesAffinity > movieAffinity)
          ? 0.8
          : 0;
      var ratingScore = (Number(item.rating) || 6.0) * 0.35;
      scored.push({ item: item, score: gScore + formatBonus + ratingScore });
    }
    scored.sort(function (a, b) {
      return b.score - a.score;
    });
    if (!scored.length) return null;
    var items = scored.slice(0, limit).map(function (x) {
      return x.item;
    });
    var title = latestLovedTitle
      ? "Because You Loved " + latestLovedTitle
      : latestCompleted
      ? "Because You Finished " + latestCompleted.title
      : "Picked For You";
    return { sectionTitle: title, items: items };
  }

  function normalizeText(text) {
    return String(text || "").toLowerCase().trim();
  }

  function tokenize(text) {
    return normalizeText(text)
      .split(/[^a-z0-9]+/)
      .filter(function (x) {
        return x.length > 0;
      });
  }

  function fuzzyFilterAndRank(pool, query) {
    var tokens = tokenize(query);
    if (!tokens.length) return pool;
    var qNorm = normalizeText(query);
    var qCompact = qNorm.replace(/[^a-z0-9]/g, "");

    var scored = [];
    for (var i = 0; i < pool.length; i++) {
      var item = pool[i];
      var tNorm = normalizeText(item.title);
      var tCompact = tNorm.replace(/[^a-z0-9]/g, "");
      var words = tokenize(tNorm + " " + (item.genre || "") + " " + (item.releaseYear || ""));
      var score = 0;
      if (tNorm === qNorm) score += 220;
      else if (tNorm.indexOf(qNorm) === 0) score += 135;
      else if (tNorm.indexOf(qNorm) !== -1) score += 90;
      if (qCompact.length >= 3) {
        if (tCompact === qCompact) score += 190;
        else if (tCompact.indexOf(qCompact) === 0) score += 135;
        else if (tCompact.indexOf(qCompact) !== -1) score += 95;
      }
      var matched = 0;
      for (var t = 0; t < tokens.length; t++) {
        var tok = tokens[t];
        var best = 0;
        for (var w = 0; w < words.length; w++) {
          var wd = words[w];
          if (wd === tok) best = Math.max(best, 65);
          else if (wd.indexOf(tok) === 0) best = Math.max(best, 48);
          else if (wd.indexOf(tok) !== -1) best = Math.max(best, 35);
        }
        if (best > 0) {
          matched++;
          score += best;
        }
      }
      var need = tokens.length === 1 ? 1 : Math.ceil(tokens.length * 0.6);
      if (matched < need) continue;
      if (matched === tokens.length && tokens.length > 1) score += 55;
      scored.push({ item: item, score: score });
    }
    scored.sort(function (a, b) {
      if (b.score !== a.score) return b.score - a.score;
      return a.item.title.localeCompare(b.item.title);
    });
    return scored.map(function (x) {
      return x.item;
    });
  }

  SP.recommender = {
    shouldShowInContinueWatching: shouldShowInContinueWatching,
    recommend: recommend,
    fuzzyFilterAndRank: fuzzyFilterAndRank,
  };
})();
