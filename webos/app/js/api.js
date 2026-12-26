(function () {
  "use strict";
  var SP = (window.Screenplay = window.Screenplay || {});

  var BLOCKED_SUBSTRINGS = [
    "erotic", "aiadult", "18+", "hentai", "porn", "nsfw", "onlyfans", "softcore",
    "creampie", "bareback", "pegging", "femdom", "futa", "nudist",
    "brazzers", "pornhub", "xvideos", "xnxx",
    "سكس", "نيك", "محارم", "طيز", "ميلف", "母狗", "调教", "无码",
  ];
  var BLOCKED_WORD_RE = /\b(sex|xxx|xx|nude|ecchi|uncensored|adult|erotic|milf|anal|orgy|sluts?|pussy|cock|dick|fuck(?:ed|ing)?|bbc)\b/i;

  function isDecoyUrl(url) {
    if (!url) return true;
    var u = String(url).toLowerCase();
    var pats = [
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
    ];
    for (var i = 0; i < pats.length; i++) {
      if (u.indexOf(pats[i]) !== -1) return true;
    }
    return false;
  }

  function isBlocked(obj, title, genre, desc, subjectType) {
    var st = Number(subjectType);
    if (st === 5 || st === 6 || st === 7 || st === 9) return true;
    if (obj.restrictKid === 1 || obj.restrictKid === true || String(obj.restrictKid) === "1") return true;
    if (Number(obj.isAdult) === 1 || obj.adult === true) return true;
    var rl = String(obj.restrictLevel || "").toLowerCase();
    if (rl.indexOf("18") !== -1 || rl.indexOf("adult") !== -1 || rl.indexOf("nsfw") !== -1 || rl.indexOf("r18") !== -1) {
      return true;
    }
    var combined = (title + " " + genre + " " + (obj.corner || "") + " " + desc).toLowerCase();
    for (var i = 0; i < BLOCKED_SUBSTRINGS.length; i++) {
      if (combined.indexOf(BLOCKED_SUBSTRINGS[i]) !== -1) return true;
    }
    return BLOCKED_WORD_RE.test(combined);
  }

  function normalizeSubject(obj) {
    if (!obj || typeof obj !== "object") return null;
    var subjectId = String(obj.subjectId || obj.id || "").trim();
    var title = String(obj.title || obj.name || "").trim();
    if (!subjectId || !title) return null;
    var subjectType = Number(obj.subjectType || 1);
    var genre = String(obj.genre || "");
    var description = String(obj.description || obj.desc || "");
    if (isBlocked(obj, title, genre, description, subjectType)) return null;

    var coverUrl = "";
    if (obj.cover && typeof obj.cover === "object" && obj.cover.url) coverUrl = obj.cover.url;
    else if (obj.coverUrl) coverUrl = obj.coverUrl;
    else if (typeof obj.cover === "string" && obj.cover.indexOf("http") === 0) coverUrl = obj.cover;

    var backdropUrl = coverUrl;
    if (obj.stills && typeof obj.stills === "object" && obj.stills.url) backdropUrl = obj.stills.url;
    else if (obj.backdropUrl) backdropUrl = obj.backdropUrl;

    var releaseDate = String(obj.releaseDate || "");
    var releaseYear = releaseDate.length >= 4 ? releaseDate.slice(0, 4) : String(obj.releaseYear || "");
    var scoreNum = Number(obj.score || 0);
    var rating = String(obj.imdbRate || obj.imdbRatingValue || "") || (scoreNum > 0 ? scoreNum.toFixed(1) : "");
    var durSec = Number(obj.durationSeconds || obj.duration || 0);

    return {
      subjectId: subjectId,
      title: title,
      coverUrl: coverUrl,
      backdropUrl: backdropUrl,
      subjectType: subjectType,
      isSeries: subjectType === 2 || subjectType === 7,
      releaseYear: releaseYear,
      rating: rating,
      genre: genre,
      description: description,
      durationMinutes: durSec > 0 ? Math.floor(durSec / 60) : 0,
      hasResource: obj.hasResource !== false,
    };
  }

  function gwFetch(path, timeoutMs) {
    var base = SP.bridge.getBaseUrl().replace(/\/+$/, "");
    var ms = timeoutMs || 18000;
    return new Promise(function (resolve, reject) {
      var xhr = new XMLHttpRequest();
      xhr.open("GET", base + path, true);
      xhr.timeout = ms;
      xhr.setRequestHeader("Accept", "application/json");
      xhr.onreadystatechange = function () {
        if (xhr.readyState !== 4) return;
        if (xhr.status === 0) {
          reject(new Error("Local webOS service unreachable"));
          return;
        }
        var data = {};
        try {
          data = xhr.responseText ? JSON.parse(xhr.responseText) : {};
        } catch (e) {
          reject(new Error("Invalid JSON (HTTP " + xhr.status + ")"));
          return;
        }
        if (xhr.status < 200 || xhr.status >= 300) {
          var errMsg = (data && data.error && data.error.message) || "HTTP " + xhr.status;
          reject(new Error(errMsg));
          return;
        }
        resolve(data);
      };
      xhr.ontimeout = function () {
        reject(new Error("Request timed out"));
      };
      xhr.onerror = function () {
        reject(new Error("Network error reaching local service"));
      };
      xhr.send();
    });
  }

  function buildMediaProxyUrl(rawUrl) {
    if (!rawUrl) return "";
    return SP.bridge.getBaseUrl().replace(/\/+$/, "") + "/proxy/media?url=" + encodeURIComponent(rawUrl);
  }

  function parseHomeFeed(root) {
    var data = (root && root.data) || root || {};
    var list = data.items || data.operatingList || [];
    var sections = [];
    var hero = null;
    for (var i = 0; i < list.length; i++) {
      var op = list[i];
      var title = String(op.title || "Featured");
      if (/coming soon|upcoming/i.test(title)) continue;
      var seen = {};
      var items = [];
      function addUnique(subj) {
        if (subj && subj.hasResource && !seen[subj.subjectId]) {
          seen[subj.subjectId] = true;
          items.push(subj);
        }
      }
      var banners = (op.banner && (op.banner.banners || op.banner.items)) || [];
      for (var b = 0; b < banners.length; b++) {
        var bn = banners[b];
        var bs = normalizeSubject(bn.subject || bn);
        if (bs) {
          if (bn.image && bn.image.url) bs.backdropUrl = bn.image.url;
          if (!hero) hero = bs;
          addUnique(bs);
        }
      }
      var subjects = op.subjects || [];
      for (var s = 0; s < subjects.length; s++) {
        var ss = normalizeSubject(subjects[s]);
        if (ss) {
          if (!hero) hero = ss;
          addUnique(ss);
        }
      }
      var rTabs = (op.rankingListData && op.rankingListData.items) || [];
      for (var r = 0; r < rTabs.length; r++) {
        var rSubjs = rTabs[r].subjects || [];
        for (var rs = 0; rs < rSubjs.length; rs++) {
          var rr = normalizeSubject(rSubjs[rs]);
          if (rr) {
            if (!hero) hero = rr;
            addUnique(rr);
          }
        }
      }
      if (items.length) {
        sections.push({ title: op.type === "BANNER" ? "SPOTLIGHT REEL" : title, items: items });
      }
    }
    return { hero: hero, sections: sections };
  }

  function parseRankFeed(root) {
    var data = (root && root.data) || root || {};
    var hot = data.hot || [];
    var sections = [];
    var hero = null;
    for (var i = 0; i < hot.length; i++) {
      var cat = hot[i];
      var arr = cat.items || [];
      var items = [];
      for (var j = 0; j < arr.length; j++) {
        var s = normalizeSubject(arr[j]);
        if (s) items.push(s);
      }
      if (items.length) {
        if (!hero) hero = items[0];
        sections.push({ title: cat.name || "Trending", items: items });
      }
    }
    return { hero: hero, sections: sections };
  }

  function checkHealth() {
    return gwFetch("/health", 5000);
  }

  function getHomeFeed() {
    return gwFetch("/discover/tabs?tab_id=1&version=0")
      .then(function (json) {
        var parsed = parseHomeFeed(json);
        if (parsed.hero || parsed.sections.length) return parsed;
        throw new Error("Empty feed");
      })
      .catch(function () {
        return gwFetch("/search/rank").then(parseRankFeed);
      });
  }

  function getTrendingSuggestions() {
    return gwFetch("/search/rank").then(function (json) {
      var feed = parseRankFeed(json);
      var seen = {};
      var out = [];
      for (var i = 0; i < feed.sections.length; i++) {
        var items = feed.sections[i].items;
        for (var j = 0; j < items.length; j++) {
          if (!seen[items[j].subjectId]) {
            seen[items[j].subjectId] = true;
            out.push(items[j]);
          }
        }
      }
      return out;
    });
  }

  function searchTitles(keyword, typeFilter) {
    var qs = "q=" + encodeURIComponent(keyword) + "&page=1&per_page=20";
    if (typeFilter === 1 || typeFilter === 2) qs += "&type=" + String(typeFilter);
    return gwFetch("/search?" + qs).then(function (json) {
      var results = (json && json.data && json.data.results) || [];
      var out = [];
      var seen = {};
      for (var i = 0; i < results.length; i++) {
        var subjs = results[i].subjects || [];
        for (var j = 0; j < subjs.length; j++) {
          var item = normalizeSubject(subjs[j]);
          if (item && (item.subjectType === 1 || item.subjectType === 2) && !seen[item.subjectId]) {
            seen[item.subjectId] = true;
            out.push(item);
          }
        }
      }
      return out;
    });
  }

  function getTitleDetail(subjectId) {
    return gwFetch("/titles/" + encodeURIComponent(subjectId)).then(function (json) {
      var data = (json && json.data) || json || {};
      return normalizeSubject(data.subject || data);
    });
  }

  function getSeasons(subjectId) {
    return gwFetch("/titles/" + encodeURIComponent(subjectId) + "/seasons").then(function (json) {
      var arr = (json && json.data && json.data.seasons) || [];
      var seasons = [];
      for (var i = 0; i < arr.length; i++) {
        var s = arr[i];
        var seNum = Number(s.se || s.season || i + 1);
        var maxEp = Number(s.maxEp || s.maxEpisode || s.episodeCount || 0);
        var eps = [];
        if (Array.isArray(s.episodes) && s.episodes.length) {
          for (var j = 0; j < s.episodes.length; j++) {
            var e = s.episodes[j];
            var epNum = Number(e.ep || e.episode || j + 1);
            eps.push({
              season: seNum,
              episode: epNum,
              title: e.title || "Episode " + epNum,
              durationMinutes: Math.floor(Number(e.duration || 0) / 60),
            });
          }
        } else {
          for (var k = 1; k <= maxEp; k++) {
            eps.push({ season: seNum, episode: k, title: "Episode " + k, durationMinutes: 0 });
          }
        }
        if (seNum > 0 && eps.length > 0) {
          seasons.push({ seasonNumber: seNum, episodeCount: eps.length, episodes: eps });
        }
      }
      seasons.sort(function (a, b) {
        return a.seasonNumber - b.seasonNumber;
      });
      if (seasons.length > 0) {
        var s0 = seasons[0];
        var allGeneric = true;
        for (var g = 0; g < s0.episodes.length; g++) {
          if (s0.episodes[g].title !== "Episode " + s0.episodes[g].episode) {
            allGeneric = false;
            break;
          }
        }
        if (allGeneric) {
          return gwFetch(
            "/titles/" + encodeURIComponent(subjectId) + "/episodes?season=" + s0.seasonNumber + "&start=1&end=100"
          )
            .then(function (epJson) {
              var epArr = (epJson && epJson.data && epJson.data.episodes) || [];
              if (epArr.length) {
                var hydrated = [];
                for (var idx = 0; idx < epArr.length; idx++) {
                  var epObj = epArr[idx];
                  var num = Number(epObj.ep || epObj.episode || idx + 1);
                  hydrated.push({
                    season: s0.seasonNumber,
                    episode: num,
                    title: epObj.title || "Episode " + num,
                    durationMinutes: Math.floor(Number(epObj.duration || 0) / 60),
                  });
                }
                hydrated.sort(function (a, b) {
                  return a.episode - b.episode;
                });
                s0.episodes = hydrated;
                s0.episodeCount = hydrated.length;
              }
              return seasons;
            })
            .catch(function () {
              return seasons;
            });
        }
      }
      return seasons;
    });
  }

  function getStreams(subjectId, season, episode) {
    return gwFetch(
      "/titles/" + encodeURIComponent(subjectId) + "/stream?season=" + (season || 0) + "&episode=" + (episode || 0)
    ).then(function (json) {
      var list = [];
      if (json.selected) list.push(json.selected);
      if (Array.isArray(json.alternatives)) {
        for (var a = 0; a < json.alternatives.length; a++) list.push(json.alternatives[a]);
      }
      var seen = {};
      var out = [];
      for (var i = 0; i < list.length; i++) {
        var st = list[i];
        if (!st || !st.url || isDecoyUrl(st.url) || seen[st.url]) continue;
        seen[st.url] = true;
        var res = st.max_resolution || (Array.isArray(st.resolutions) ? st.resolutions[0] : "AUTO");
        var resStr = String(res);
        out.push({
          url: st.url,
          proxyUrl: buildMediaProxyUrl(st.url),
          kind: String(st.kind || "mp4").toUpperCase(),
          resolution: resStr.charAt(resStr.length - 1).toLowerCase() === "p" ? resStr : resStr + "p",
          sizeMb: st.size_mb || null,
        });
      }
      return out;
    });
  }

  function getSubtitles(subjectId, season, episode) {
    return gwFetch(
      "/titles/" + encodeURIComponent(subjectId) + "/subtitles?season=" + (season || 1) + "&episode=" + (episode || 1)
    )
      .then(function (json) {
        return (json.subtitles || []).filter(function (s) {
          return s && s.url;
        });
      })
      .catch(function () {
        return [];
      });
  }

  function loadSubtitleAsVttBlobUrl(srtUrl) {
    return new Promise(function (resolve, reject) {
      var xhr = new XMLHttpRequest();
      xhr.open("GET", buildMediaProxyUrl(srtUrl), true);
      xhr.timeout = 12000;
      xhr.onreadystatechange = function () {
        if (xhr.readyState !== 4) return;
        if (xhr.status < 200 || xhr.status >= 300) {
          reject(new Error("Subtitle HTTP " + xhr.status));
          return;
        }
        var vtt =
          "WEBVTT\n\n" +
          String(xhr.responseText || "")
            .replace(/\r+/g, "")
            .replace(/(\d{2}:\d{2}:\d{2}),(\d{3})/g, "$1.$2")
            .trim();
        resolve(URL.createObjectURL(new Blob([vtt], { type: "text/vtt" })));
      };
      xhr.onerror = function () {
        reject(new Error("Subtitle fetch failed"));
      };
      xhr.send();
    });
  }

  SP.api = {
    checkHealth: checkHealth,
    getHomeFeed: getHomeFeed,
    getTrendingSuggestions: getTrendingSuggestions,
    searchTitles: searchTitles,
    getTitleDetail: getTitleDetail,
    getSeasons: getSeasons,
    getStreams: getStreams,
    getSubtitles: getSubtitles,
    loadSubtitleAsVttBlobUrl: loadSubtitleAsVttBlobUrl,
    buildMediaProxyUrl: buildMediaProxyUrl,
  };
})();
