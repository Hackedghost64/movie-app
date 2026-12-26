(function () {
  "use strict";
  var SP = (window.Screenplay = window.Screenplay || {});

  var KEYS = {
    watchlist: "screenplay_tv_watchlist_v1",
    progress: "screenplay_tv_progress_v1",
    feedback: "screenplay_tv_feedback_v1",
  };

  function readJson(key, fallback) {
    try {
      var raw = window.localStorage.getItem(key);
      return raw ? JSON.parse(raw) : fallback;
    } catch (e) {
      return fallback;
    }
  }

  function writeJson(key, val) {
    try {
      window.localStorage.setItem(key, JSON.stringify(val));
    } catch (e) {
      // ignore quota errors
    }
  }

  function getWatchlist() {
    var list = readJson(KEYS.watchlist, []);
    return Array.isArray(list) ? list : [];
  }

  function isInWatchlist(subjectId) {
    var id = String(subjectId);
    var list = getWatchlist();
    for (var i = 0; i < list.length; i++) {
      if (list[i].subjectId === id) return true;
    }
    return false;
  }

  function toggleWatchlist(item) {
    var id = String(item.subjectId);
    var list = getWatchlist();
    for (var i = 0; i < list.length; i++) {
      if (list[i].subjectId === id) {
        list.splice(i, 1);
        writeJson(KEYS.watchlist, list);
        return false;
      }
    }
    list.unshift({
      subjectId: id,
      title: item.title || "Untitled",
      coverUrl: item.coverUrl || "",
      backdropUrl: item.backdropUrl || item.coverUrl || "",
      subjectType: item.subjectType || 1,
      isSeries: Boolean(item.isSeries),
      releaseYear: item.releaseYear || "",
      rating: item.rating || "",
      genre: item.genre || "",
      description: item.description || "",
      addedAt: Date.now(),
    });
    writeJson(KEYS.watchlist, list.slice(0, 200));
    return true;
  }

  function makeProgressKey(subjectId, season, episode) {
    return String(subjectId) + ":" + String(season || 0) + ":" + String(episode || 0);
  }

  function getWatchHistory() {
    var map = readJson(KEYS.progress, {});
    var out = [];
    var keys = Object.keys(map);
    for (var i = 0; i < keys.length; i++) {
      out.push(map[keys[i]]);
    }
    out.sort(function (a, b) {
      return (b.updatedAt || 0) - (a.updatedAt || 0);
    });
    return out;
  }

  function getProgress(subjectId, season, episode) {
    var map = readJson(KEYS.progress, {});
    return map[makeProgressKey(subjectId, season, episode)] || null;
  }

  function getLatestProgressForSubject(subjectId) {
    var id = String(subjectId);
    var hist = getWatchHistory();
    for (var i = 0; i < hist.length; i++) {
      if (hist[i].subjectId === id) return hist[i];
    }
    return null;
  }

  function saveProgress(entry) {
    if (!entry || !entry.subjectId || entry.positionSec <= 0) return;
    if (entry.durationSec > 0 && entry.durationSec <= 45) return;
    var map = readJson(KEYS.progress, {});
    var key = makeProgressKey(entry.subjectId, entry.season, entry.episode);
    map[key] = {
      key: key,
      subjectId: String(entry.subjectId),
      title: entry.title || "Screenplay",
      coverUrl: entry.coverUrl || "",
      subjectType: entry.subjectType || 1,
      season: Number(entry.season) || 0,
      episode: Number(entry.episode) || 0,
      positionMs: Math.round(entry.positionSec * 1000),
      durationMs: Math.round(Math.max(entry.durationSec || 0, entry.positionSec) * 1000),
      updatedAt: Date.now(),
    };
    writeJson(KEYS.progress, map);
  }

  function removeProgress(key) {
    var map = readJson(KEYS.progress, {});
    delete map[key];
    writeJson(KEYS.progress, map);
  }

  function getFeedbackMap() {
    return readJson(KEYS.feedback, {});
  }

  function getFeedback(subjectId) {
    return getFeedbackMap()[String(subjectId)] || 0;
  }

  function toggleFeedback(subjectId, sentiment) {
    var target = sentiment || 2;
    var map = getFeedbackMap();
    var id = String(subjectId);
    if (map[id] === target) delete map[id];
    else map[id] = target;
    writeJson(KEYS.feedback, map);
    return map[id] || 0;
  }

  SP.storage = {
    getWatchlist: getWatchlist,
    isInWatchlist: isInWatchlist,
    toggleWatchlist: toggleWatchlist,
    makeProgressKey: makeProgressKey,
    getWatchHistory: getWatchHistory,
    getProgress: getProgress,
    getLatestProgressForSubject: getLatestProgressForSubject,
    saveProgress: saveProgress,
    removeProgress: removeProgress,
    getFeedbackMap: getFeedbackMap,
    getFeedback: getFeedback,
    toggleFeedback: toggleFeedback,
  };
})();
