(function () {
  "use strict";
  var SP = (window.Screenplay = window.Screenplay || {});

  var KEYPAD_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890".split("");
  var NOISE_SECTIONS = ["spotlight", "short tv", "short drama", "free premium", "watch on tv", "get free", "promo"];
  var ASPECT_MODES = [
    { label: "Fit", cls: "" },
    { label: "Crop", cls: "is-cover" },
    { label: "Fill", cls: "is-fill" },
  ];
  var SPEEDS = [0.5, 0.75, 1, 1.25, 1.5, 2];

  var state = {
    tab: "home",
    prevTab: "home",
    homeFeed: null,
    homeLoading: true,
    homeError: null,
    suggestions: [],
    catalogMap: {},
    activeSpotlight: null,
    spotlightTimer: null,
    detail: { subject: null, seasons: [], selectedSeasonIdx: 0 },
    search: { query: "", filter: null, results: [], loading: false, error: null, timer: null },
    cwTarget: null,
    player: {
      open: false,
      subjectId: "",
      title: "",
      coverUrl: "",
      subjectType: 1,
      season: 0,
      episode: 0,
      seasons: [],
      streams: [],
      selectedStreamIdx: 0,
      subtitles: [],
      activeSubUrl: null,
      aspectIdx: 0,
      hudVisible: true,
      hudTimer: null,
      seekAccum: 0,
      seekDir: 1,
      seekTimer: null,
      upNextTimer: null,
      upNextCount: 0,
      upNextDismissed: false,
      persistTick: 0,
      drawerOpen: null,
      failedUrls: {},
    },
  };

  function $(sel, root) {
    return (root || document).querySelector(sel);
  }

  function $$(sel, root) {
    return Array.prototype.slice.call((root || document).querySelectorAll(sel));
  }

  function esc(str) {
    return String(str === undefined || str === null ? "" : str)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;");
  }

  function fmtTime(sec) {
    var s = Math.max(0, Math.floor(sec || 0));
    var h = Math.floor(s / 3600);
    var m = Math.floor((s % 3600) / 60);
    var r = s % 60;
    function pad(n) {
      return n < 10 ? "0" + n : String(n);
    }
    return h > 0 ? h + ":" + pad(m) + ":" + pad(r) : pad(m) + ":" + pad(r);
  }

  var toastTimer = null;
  function showToast(msg) {
    var el = $("#toast");
    el.textContent = msg;
    el.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () {
      el.hidden = true;
    }, 2600);
  }

  function indexSubjects(items) {
    if (!items) return;
    for (var i = 0; i < items.length; i++) {
      var it = items[i];
      if (!it || !it.subjectId) continue;
      var prev = state.catalogMap[it.subjectId];
      if (!prev) {
        state.catalogMap[it.subjectId] = it;
      } else {
        state.catalogMap[it.subjectId] = Object.assign({}, prev, it, {
          coverUrl: it.coverUrl || prev.coverUrl,
          backdropUrl: it.backdropUrl || prev.backdropUrl,
          description: it.description || prev.description,
          genre: it.genre || prev.genre,
        });
      }
    }
  }

  function setActiveView(viewId) {
    var ids = ["view-feed", "view-search", "view-library", "view-detail"];
    for (var i = 0; i < ids.length; i++) {
      var el = document.getElementById(ids[i]);
      var active = ids[i] === viewId;
      el.hidden = !active;
      if (active) el.classList.add("is-active");
      else el.classList.remove("is-active");
    }
  }

  function updateRailActive(tab) {
    var btns = $$(".rail-btn[data-tab]");
    for (var i = 0; i < btns.length; i++) {
      if (btns[i].getAttribute("data-tab") === tab) btns[i].classList.add("is-active");
      else btns[i].classList.remove("is-active");
    }
  }

  function navigateTab(tab, focusContent) {
    if (tab === "detail") return;
    state.tab = tab;
    updateRailActive(tab);
    var main = $("#main-content");
    if (main) main.scrollTop = 0;
    if (tab === "search") {
      setActiveView("view-search");
      renderSearchView();
      ensureSuggestions();
      if (focusContent !== false) SP.nav.focusFirst($("#view-search"));
    } else if (tab === "library") {
      setActiveView("view-library");
      renderLibraryView();
      if (focusContent !== false) SP.nav.focusFirst($("#view-library"));
    } else {
      setActiveView("view-feed");
      renderFeedView();
      if (focusContent !== false) SP.nav.focusFirst($("#view-feed .swimlanes") || $("#view-feed"));
    }
  }

  function loadHomeFeed() {
    state.homeLoading = true;
    state.homeError = null;
    if (state.tab === "home" || state.tab === "movies" || state.tab === "series") renderFeedView();
    SP.api
      .getHomeFeed()
      .then(function (feed) {
        state.homeFeed = feed;
        state.homeLoading = false;
        var all = [];
        if (feed.hero) all.push(feed.hero);
        for (var i = 0; i < feed.sections.length; i++) {
          all = all.concat(feed.sections[i].items);
        }
        indexSubjects(all);
        if (state.tab === "home" || state.tab === "movies" || state.tab === "series") {
          renderFeedView();
          SP.nav.focusFirst($("#view-feed .swimlanes") || $("#view-feed"));
        }
      })
      .catch(function (err) {
        state.homeLoading = false;
        state.homeError = err && err.message ? err.message : "Failed to load catalog";
        if (state.tab === "home" || state.tab === "movies" || state.tab === "series") {
          renderFeedView();
          SP.nav.focusFirst($("#view-feed"));
        }
      });
  }

  function ensureSuggestions() {
    if (state.suggestions.length) return;
    SP.api
      .getTrendingSuggestions()
      .then(function (list) {
        state.suggestions = list;
        indexSubjects(list);
        if (state.tab === "search" && !state.search.query.trim()) renderSearchResults();
      })
      .catch(function () {});
  }

  function getActiveFilter() {
    if (state.tab === "movies") return "FILMS";
    if (state.tab === "series") return "SERIES";
    return "ALL";
  }

  function getCleanPool() {
    var sections = (state.homeFeed && state.homeFeed.sections) || [];
    var seen = {};
    var out = [];
    for (var i = 0; i < sections.length; i++) {
      var sec = sections[i];
      var lower = sec.title.toLowerCase();
      var skip = false;
      for (var n = 0; n < NOISE_SECTIONS.length; n++) {
        if (lower.indexOf(NOISE_SECTIONS[n]) !== -1) {
          skip = true;
          break;
        }
      }
      if (skip) continue;
      for (var j = 0; j < sec.items.length; j++) {
        var it = sec.items[j];
        if (!seen[it.subjectId]) {
          seen[it.subjectId] = true;
          out.push(it);
        }
      }
    }
    return out;
  }

  function curateSections(filter) {
    var cleanPool = getCleanPool();
    var scoped = cleanPool.filter(function (i) {
      if (filter === "FILMS") return !i.isSeries;
      if (filter === "SERIES") return i.isSeries;
      return true;
    });
    var seen = {};
    function takeUnique(items, limit) {
      var max = limit || 16;
      var out = [];
      for (var i = 0; i < items.length; i++) {
        if (!seen[items[i].subjectId]) {
          seen[items[i].subjectId] = true;
          out.push(items[i]);
          if (out.length >= max) break;
        }
      }
      return out;
    }
    function byRating(list) {
      return list.slice().sort(function (a, b) {
        return (Number(b.rating) || 0) - (Number(a.rating) || 0);
      });
    }
    function hasGenre(item, kws) {
      var g = String(item.genre || "").toLowerCase();
      for (var i = 0; i < kws.length; i++) {
        if (g.indexOf(kws[i]) !== -1) return true;
      }
      return false;
    }

    var rec = SP.recommender.recommend({
      candidates: scoped,
      watchHistory: SP.storage.getWatchHistory(),
      watchlist: SP.storage.getWatchlist(),
      feedbackMap: SP.storage.getFeedbackMap(),
      limit: 14,
    });
    var sections = [];
    if (rec) {
      var fresh = takeUnique(rec.items, 14);
      if (fresh.length) sections.push({ title: rec.sectionTitle, items: fresh });
    }
    if (filter === "FILMS") {
      var topM = takeUnique(byRating(scoped), 10);
      if (topM.length) sections.push({ title: "Top 10 Movies", items: topM, isTop10: true });
      var actM = takeUnique(
        scoped.filter(function (i) {
          return hasGenre(i, ["action", "thriller", "crime", "adventure"]);
        })
      );
      if (actM.length >= 3) sections.push({ title: "Action & Thriller", items: actM });
      var drM = takeUnique(
        scoped.filter(function (i) {
          return hasGenre(i, ["drama", "sci-fi", "comedy", "mystery", "fantasy"]);
        })
      );
      if (drM.length >= 3) sections.push({ title: "Drama, Sci-Fi & More", items: drM });
      var allM = takeUnique(scoped, 20);
      if (allM.length) sections.push({ title: "All Movies", items: allM });
    } else if (filter === "SERIES") {
      var topS = takeUnique(byRating(scoped), 10);
      if (topS.length) sections.push({ title: "Top 10 TV Series", items: topS, isTop10: true });
      var binge = takeUnique(scoped, 16);
      if (binge.length) sections.push({ title: "Binge-Worthy Series", items: binge });
      var crS = takeUnique(
        scoped.filter(function (i) {
          return hasGenre(i, ["crime", "drama", "thriller", "sci-fi", "mystery"]);
        })
      );
      if (crS.length >= 3) sections.push({ title: "Crime, Drama & Sci-Fi", items: crS });
    } else {
      var topAll = takeUnique(byRating(cleanPool), 10);
      if (topAll.length >= 4) sections.push({ title: "Top 10 Tonight", items: topAll, isTop10: true });
      var ser = takeUnique(
        cleanPool.filter(function (i) {
          return i.isSeries;
        }),
        16
      );
      if (ser.length) sections.push({ title: "Binge-Worthy Series", items: ser });
      var mov = takeUnique(
        cleanPool.filter(function (i) {
          return !i.isSeries;
        }),
        16
      );
      if (mov.length) sections.push({ title: "Trending Movies", items: mov });
      var act = takeUnique(
        cleanPool.filter(function (i) {
          return hasGenre(i, ["action", "thriller", "crime", "adventure"]);
        })
      );
      if (act.length >= 4) sections.push({ title: "Action & Thriller", items: act });
      var dr = takeUnique(
        cleanPool.filter(function (i) {
          return hasGenre(i, ["drama", "sci-fi", "comedy", "fantasy", "romance"]);
        })
      );
      if (dr.length >= 4) sections.push({ title: "Drama, Sci-Fi & More", items: dr });
    }
    return sections;
  }

  function posterCardHtml(item, rank, showType) {
    var badge = rank
      ? '<span class="poster-top-badge is-rank">#' + rank + "</span>"
      : showType !== false
      ? '<span class="poster-top-badge ' + (item.isSeries ? "is-series" : "") + '">' + (item.isSeries ? "SERIES" : "FILM") + "</span>"
      : "";
    var img = item.coverUrl || item.backdropUrl;
    return (
      '<button type="button" class="poster-card focusable" data-open-detail="' + esc(item.subjectId) + '">' +
      (img ? '<img src="' + esc(img) + '" alt="' + esc(item.title) + '" />' : "") +
      badge +
      '<div class="poster-meta"><div class="poster-title">' + esc(item.title) + '</div><div class="poster-sub">' +
      (item.rating ? '<span class="rate">★ ' + esc(item.rating) + "</span>" : "") +
      (item.releaseYear ? "<span>" + esc(item.releaseYear) + "</span>" : "") +
      "</div></div></button>"
    );
  }

  function cwCardHtml(p) {
    var pct = p.durationMs > 0 ? Math.min(100, Math.round((p.positionMs / p.durationMs) * 100)) : 0;
    var remMin = p.durationMs > p.positionMs ? Math.floor((p.durationMs - p.positionMs) / 60000) : 0;
    var meta =
      p.season > 0 || p.episode > 0
        ? "S" + p.season + " · E" + p.episode + (remMin ? " • " + remMin + "m left" : "")
        : remMin
        ? remMin + "m left"
        : "Resume";
    return (
      '<button type="button" class="cw-card focusable" data-resume-key="' + esc(p.key) + '">' +
      (p.coverUrl ? '<img src="' + esc(p.coverUrl) + '" alt="' + esc(p.title) + '" />' : "") +
      '<div class="cw-scrim"></div><div class="cw-play">▶</div>' +
      '<div class="cw-footer"><div class="cw-info"><div class="cw-title">' + esc(p.title) + '</div><div class="cw-meta">' + esc(meta) + "</div></div>" +
      '<div class="cw-bar"><div class="cw-bar-fill" style="width:' + pct + '%"></div></div></div></button>'
    );
  }

  function spotlightHtml(item, filter) {
    var saved = SP.storage.isInWatchlist(item.subjectId);
    var stageLabel = item.isSeries ? "TV SERIES" : filter === "FILMS" ? "MOVIES" : filter === "SERIES" ? "TV SHOWS" : "FEATURED";
    var art = item.backdropUrl || item.coverUrl;
    return (
      '<div class="spotlight" id="spotlight-stage">' +
      (art ? '<img class="spotlight-art" src="' + esc(art) + '" alt="" />' : "") +
      '<div class="spotlight-scrim-h"></div><div class="spotlight-scrim-v"></div>' +
      '<div class="spotlight-content">' +
      '<div class="badge-row"><span class="tech-badge is-signal">' + stageLabel + "</span>" +
      (item.rating ? '<span class="tech-badge">★ ' + esc(item.rating) + "</span>" : "") +
      (item.releaseYear ? '<span class="tech-badge">' + esc(item.releaseYear) + "</span>" : "") +
      '<span class="tech-badge">1080P HD</span></div>' +
      '<h1 class="spotlight-title">' + esc(item.title) + "</h1>" +
      (item.description ? '<p class="spotlight-desc">' + esc(item.description) + "</p>" : "") +
      '<div class="btn-row">' +
      '<button type="button" class="hero-btn is-primary focusable" data-play-subject="' + esc(item.subjectId) + '">▶ Play</button>' +
      '<button type="button" class="hero-btn focusable" data-open-detail="' + esc(item.subjectId) + '">ⓘ More Info</button>' +
      '<button type="button" class="hero-btn focusable ' + (saved ? "is-success" : "") + '" data-toggle-list="' + esc(item.subjectId) + '">' + (saved ? "✓ In My List" : "+ My List") + "</button>" +
      "</div></div></div>"
    );
  }

  function renderFeedView() {
    var root = $("#view-feed");
    if (state.homeLoading && !state.homeFeed) {
      root.innerHTML =
        '<div class="center-state"><div class="state-card"><div class="spinner"></div><h2>Loading Screenplay Catalog...</h2><p>Connecting to local webOS service</p></div></div>';
      return;
    }
    if (!state.homeFeed && state.homeError) {
      root.innerHTML =
        '<div class="center-state"><div class="state-card"><h2>Connection Error</h2><p>' +
        esc(state.homeError) +
        '</p><button type="button" class="hero-btn is-primary focusable" id="feed-retry-btn">Retry</button></div></div>';
      $("#feed-retry-btn").onclick = loadHomeFeed;
      return;
    }

    var filter = getActiveFilter();
    var sections = curateSections(filter);
    var hero =
      (state.activeSpotlight && (filter === "ALL" || (filter === "FILMS" && !state.activeSpotlight.isSeries) || (filter === "SERIES" && state.activeSpotlight.isSeries))
        ? state.activeSpotlight
        : null) ||
      (sections[0] && sections[0].items[0]) ||
      (state.homeFeed && state.homeFeed.hero);
    state.activeSpotlight = hero;

    var continueItems =
      filter === "ALL"
        ? SP.storage.getWatchHistory().filter(SP.recommender.shouldShowInContinueWatching)
        : [];

    var html = hero ? spotlightHtml(hero, filter) : "";
    html += '<div class="swimlanes">';
    if (continueItems.length) {
      html +=
        '<div class="lane"><div class="lane-header"><h2>Continue Watching</h2><span class="lane-badge">' +
        continueItems.length +
        '</span></div><div class="lane-row">' +
        continueItems.map(cwCardHtml).join("") +
        "</div></div>";
    }
    for (var i = 0; i < sections.length; i++) {
      var sec = sections[i];
      var row = "";
      for (var j = 0; j < sec.items.length; j++) {
        row += posterCardHtml(sec.items[j], sec.isTop10 ? j + 1 : null, !sec.isTop10);
      }
      html +=
        '<div class="lane"><div class="lane-header"><h2>' +
        esc(sec.title) +
        "</h2>" +
        (sec.isTop10 ? '<span class="lane-badge">TOP 10</span>' : "") +
        '</div><div class="lane-row">' +
        row +
        "</div></div>";
    }
    html += "</div>";
    root.innerHTML = html;
    bindCardEvents(root, true);
  }

  function bindSpotlightButtons(root) {
    var playBtns = $$("[data-play-subject]", root);
    for (var i = 0; i < playBtns.length; i++) {
      playBtns[i].onclick = function () {
        var item = state.catalogMap[this.getAttribute("data-play-subject")];
        if (!item) return;
        var latest = SP.storage.getLatestProgressForSubject(item.subjectId);
        openPlayer({
          subjectId: item.subjectId,
          title: item.title,
          coverUrl: item.coverUrl,
          subjectType: item.subjectType,
          season: latest ? latest.season : item.isSeries ? 1 : 0,
          episode: latest ? latest.episode : item.isSeries ? 1 : 0,
        });
      };
    }
    var listBtns = $$("[data-toggle-list]", root);
    for (var j = 0; j < listBtns.length; j++) {
      listBtns[j].onclick = function () {
        var item = state.catalogMap[this.getAttribute("data-toggle-list")];
        if (!item) return;
        var added = SP.storage.toggleWatchlist(item);
        if (added) this.classList.add("is-success");
        else this.classList.remove("is-success");
        this.textContent = added ? "✓ In My List" : "+ My List";
        showToast(added ? "Added to My List" : "Removed from My List");
      };
    }
  }

  function bindCardEvents(root, updateSpotlight) {
    var detailBtns = $$("[data-open-detail]", root);
    for (var i = 0; i < detailBtns.length; i++) {
      (function (btn) {
        btn.onclick = function () {
          openDetail(btn.getAttribute("data-open-detail"));
        };
        if (updateSpotlight) {
          btn.addEventListener("sp:focus", function () {
            var item = state.catalogMap[btn.getAttribute("data-open-detail")];
            if (!item) return;
            clearTimeout(state.spotlightTimer);
            state.spotlightTimer = setTimeout(function () {
              state.activeSpotlight = item;
              var stage = $("#spotlight-stage");
              if (stage) {
                var tmp = document.createElement("div");
                tmp.innerHTML = spotlightHtml(item, getActiveFilter());
                var next = tmp.firstElementChild;
                stage.parentNode.replaceChild(next, stage);
                bindSpotlightButtons(next);
              }
            }, 120);
          });
        }
      })(detailBtns[i]);
    }
    bindSpotlightButtons(root);

    var cwBtns = $$("[data-resume-key]", root);
    for (var c = 0; c < cwBtns.length; c++) {
      (function (btn) {
        btn.onclick = function () {
          var key = btn.getAttribute("data-resume-key");
          var hist = SP.storage.getWatchHistory();
          for (var h = 0; h < hist.length; h++) {
            if (hist[h].key === key) {
              openPlayer(hist[h]);
              return;
            }
          }
        };
      })(cwBtns[c]);
    }
  }

  function openCwModal(key) {
    var hist = SP.storage.getWatchHistory();
    var target = null;
    for (var i = 0; i < hist.length; i++) {
      if (hist[i].key === key) {
        target = hist[i];
        break;
      }
    }
    if (!target) return;
    state.cwTarget = target;
    $("#cw-modal-title").textContent = target.title;
    $("#cw-modal-sub").textContent = target.season > 0 ? "Season " + target.season + " • Episode " + target.episode : "Continue Watching";
    $("#cw-modal").hidden = false;
    SP.nav.setFocus($("#cw-modal-remove"), false);
  }

  function closeCwModal() {
    state.cwTarget = null;
    $("#cw-modal").hidden = true;
    SP.nav.focusFirst($("#view-feed .swimlanes") || $("#view-library"));
  }

  // ── Search View ───────────────────────────────────────────────────────────
  function renderSearchView() {
    var root = $("#view-search");
    if (!root.getAttribute("data-mounted")) {
      root.setAttribute("data-mounted", "1");
      var keysHtml = "";
      for (var i = 0; i < KEYPAD_CHARS.length; i++) {
        var ch = KEYPAD_CHARS[i];
        keysHtml += '<button type="button" class="key-btn focusable" data-key="' + ch.toLowerCase() + '">' + ch + "</button>";
      }
      root.innerHTML =
        '<div class="search-layout"><div class="search-sidebar"><h1>Search</h1>' +
        '<input type="text" id="search-input" class="search-input focusable" placeholder="Type with remote or keyboard" value="' + esc(state.search.query) + '" />' +
        '<div class="key-actions">' +
        '<button type="button" class="key-btn focusable" data-key=" ">SPACE</button>' +
        '<button type="button" class="key-btn focusable" data-key="DEL">DEL</button>' +
        '<button type="button" class="key-btn focusable" data-key="CLR">CLR</button></div>' +
        '<div class="keypad-grid">' + keysHtml + "</div>" +
        '<div class="pill-row">' +
        '<button type="button" class="pill-btn focusable is-active" data-sfilter="all">All</button>' +
        '<button type="button" class="pill-btn focusable" data-sfilter="1">Movies</button>' +
        '<button type="button" class="pill-btn focusable" data-sfilter="2">TV Shows</button></div></div>' +
        '<div id="search-results-col" class="search-results-col"></div></div>';

      var input = $("#search-input", root);
      input.oninput = function () {
        state.search.query = input.value;
        triggerSearch();
      };
      var kBtns = $$("[data-key]", root);
      for (var k = 0; k < kBtns.length; k++) {
        kBtns[k].onclick = function () {
          var key = this.getAttribute("data-key");
          if (key === "DEL") input.value = input.value.slice(0, -1);
          else if (key === "CLR") input.value = "";
          else input.value += key;
          state.search.query = input.value;
          triggerSearch();
        };
      }
      var fBtns = $$("[data-sfilter]", root);
      for (var f = 0; f < fBtns.length; f++) {
        fBtns[f].onclick = function () {
          var v = this.getAttribute("data-sfilter");
          state.search.filter = v === "all" ? null : Number(v);
          for (var p = 0; p < fBtns.length; p++) fBtns[p].classList.remove("is-active");
          this.classList.add("is-active");
          triggerSearch();
        };
      }
    }
    renderSearchResults();
  }

  function getSearchPool() {
    var keys = Object.keys(state.catalogMap);
    var pool = [];
    var seen = {};
    for (var i = 0; i < keys.length; i++) {
      var it = state.catalogMap[keys[i]];
      if (it && !seen[it.subjectId]) {
        seen[it.subjectId] = true;
        pool.push(it);
      }
    }
    for (var j = 0; j < state.suggestions.length; j++) {
      var s = state.suggestions[j];
      if (s && !seen[s.subjectId]) {
        seen[s.subjectId] = true;
        pool.push(s);
      }
    }
    return pool.filter(function (item) {
      if (state.search.filter === 1) return !item.isSeries;
      if (state.search.filter === 2) return item.isSeries;
      return true;
    });
  }

  function triggerSearch() {
    var q = state.search.query.trim();
    clearTimeout(state.search.timer);
    if (!q) {
      state.search.results = [];
      state.search.loading = false;
      state.search.error = null;
      renderSearchResults();
      return;
    }
    var instant = SP.recommender.fuzzyFilterAndRank(getSearchPool(), q);
    state.search.results = instant;
    state.search.loading = instant.length === 0;
    state.search.error = null;
    renderSearchResults();

    state.search.timer = setTimeout(function () {
      SP.api
        .searchTitles(q, state.search.filter)
        .then(function (remote) {
          indexSubjects(remote);
          var seen = {};
          var merged = [];
          var both = remote.concat(instant);
          for (var i = 0; i < both.length; i++) {
            if (!seen[both[i].subjectId]) {
              seen[both[i].subjectId] = true;
              merged.push(both[i]);
            }
          }
          state.search.results = SP.recommender.fuzzyFilterAndRank(merged, q);
          state.search.loading = false;
          if (state.tab === "search") renderSearchResults();
        })
        .catch(function (err) {
          state.search.error = err.message;
          state.search.loading = false;
          if (state.tab === "search") renderSearchResults();
        });
    }, 260);
  }

  function renderSearchResults() {
    var col = $("#search-results-col");
    if (!col) return;
    var q = state.search.query.trim();
    var list = q ? state.search.results : getSearchPool();
    var html =
      '<div class="search-results-head"><h2>' +
      (q ? 'Results for "' + esc(q) + '"' : "Popular & Recommended") +
      "</h2>" +
      (list.length ? "<span>" + list.length + " titles</span>" : "") +
      "</div>";
    if (state.search.loading && !list.length) {
      html += '<div class="spinner" style="margin-top:80px"></div>';
    } else if (!list.length) {
      html += '<p style="color:#9498a3;font-size:18px">' + (state.search.error ? esc(state.search.error) : q ? 'No titles matched "' + esc(q) + '"' : "Loading recommendations...") + "</p>";
    } else {
      html += '<div class="poster-grid">';
      for (var i = 0; i < list.length; i++) html += posterCardHtml(list[i], null, true);
      html += "</div>";
    }
    col.innerHTML = html;
    bindCardEvents(col, false);
  }

  // ── Library View ──────────────────────────────────────────────────────────
  function renderLibraryView() {
    var root = $("#view-library");
    var cw = SP.storage.getWatchHistory().filter(SP.recommender.shouldShowInContinueWatching);
    var wl = SP.storage.getWatchlist();
    indexSubjects(wl);
    if (!cw.length && !wl.length) {
      root.innerHTML =
        '<div class="center-state"><div class="state-card"><h2>Your TV Vault is Empty</h2><p>Add films to My List or start watching titles to pick up right where you left off.</p>' +
        '<button type="button" class="hero-btn is-primary focusable" id="lib-browse-btn">Browse Catalog</button></div></div>';
      $("#lib-browse-btn").onclick = function () {
        navigateTab("home");
      };
      return;
    }
    var html = '<div class="library-header"><h1>My List &amp; Vault</h1></div><div class="swimlanes">';
    if (cw.length) {
      html +=
        '<div class="lane"><div class="lane-header"><h2>Continue Watching</h2><span class="lane-badge">' +
        cw.length +
        '</span></div><div class="lane-row">' +
        cw.map(cwCardHtml).join("") +
        "</div></div>";
    }
    if (wl.length) {
      html +=
        '<div class="lane"><div class="lane-header"><h2>My List</h2><span class="lane-badge">' +
        wl.length +
        '</span></div><div class="lane-row" style="flex-wrap:wrap">' +
        wl
          .map(function (it) {
            return posterCardHtml(it, null, true);
          })
          .join("") +
        "</div></div>";
    }
    html += "</div>";
    root.innerHTML = html;
    bindCardEvents(root, false);
  }

  // ── Detail View ───────────────────────────────────────────────────────────
  function openDetail(subjectId) {
    if (state.tab !== "detail") state.prevTab = state.tab;
    state.tab = "detail";
    setActiveView("view-detail");
    $("#main-content").scrollTop = 0;

    var initial = state.catalogMap[String(subjectId)] || {
      subjectId: String(subjectId),
      title: "Loading...",
      coverUrl: "",
      backdropUrl: "",
      subjectType: 1,
    };
    state.detail = { subject: initial, seasons: [], selectedSeasonIdx: 0 };
    renderDetailView();
    SP.nav.setFocus($("#detail-play-btn"), false);

    SP.api
      .getTitleDetail(subjectId)
      .then(function (detail) {
        if (detail) {
          indexSubjects([detail]);
          state.detail.subject = detail;
        }
        if (state.detail.subject && state.detail.subject.isSeries) {
          return SP.api.getSeasons(subjectId).then(function (seasons) {
            state.detail.seasons = seasons;
            var latest = SP.storage.getLatestProgressForSubject(subjectId);
            if (latest) {
              for (var i = 0; i < seasons.length; i++) {
                if (seasons[i].seasonNumber === latest.season) {
                  state.detail.selectedSeasonIdx = i;
                  break;
                }
              }
            }
          });
        }
      })
      .then(function () {
        if (state.tab === "detail") {
          renderDetailView();
          SP.nav.setFocus($("#detail-play-btn"), false);
        }
      })
      .catch(function (err) {
        showToast(err && err.message ? err.message : "Failed to load details");
      });
  }

  function renderDetailView() {
    var root = $("#view-detail");
    var item = state.detail.subject;
    if (!item) return;
    var seasons = state.detail.seasons;
    var curSeason = seasons[state.detail.selectedSeasonIdx] || null;
    var latest = SP.storage.getLatestProgressForSubject(item.subjectId);
    var saved = SP.storage.isInWatchlist(item.subjectId);
    var sentiment = SP.storage.getFeedback(item.subjectId);

    var targetSe = item.isSeries ? (latest && latest.season > 0 ? latest.season : curSeason ? curSeason.seasonNumber : 1) : 0;
    var targetEp = item.isSeries ? (latest && latest.episode > 0 ? latest.episode : 1) : 0;
    var playLabel =
      item.isSeries && latest && latest.season > 0
        ? "▶ Resume S" + latest.season + " E" + latest.episode
        : item.isSeries
        ? "▶ Play S" + (curSeason ? curSeason.seasonNumber : 1) + " E1"
        : latest && latest.positionMs > 5000
        ? "▶ Resume Film"
        : "▶ Play Film";

    var related = getCleanPool()
      .filter(function (c) {
        return c.subjectId !== item.subjectId && c.isSeries === item.isSeries;
      })
      .slice(0, 12);

    var epHtml = "";
    if (item.isSeries && seasons.length) {
      var pills = "";
      for (var s = 0; s < seasons.length; s++) {
        pills +=
          '<button type="button" class="pill-btn focusable ' +
          (s === state.detail.selectedSeasonIdx ? "is-active" : "") +
          '" data-season-idx="' + s + '">Season ' + seasons[s].seasonNumber + "</button>";
      }
      var eps = curSeason ? curSeason.episodes : [];
      var epCards = "";
      for (var e = 0; e < eps.length; e++) {
        var ep = eps[e];
        var img = item.backdropUrl || item.coverUrl;
        epCards +=
          '<button type="button" class="ep-card focusable" data-play-ep="' + ep.season + ":" + ep.episode + '">' +
          (img ? '<img src="' + esc(img) + '" alt="" />' : "") +
          '<div class="ep-scrim"></div><span class="ep-badge">E' + ep.episode + '</span><div class="ep-meta"><div class="ep-title">' +
          esc(ep.title || "Episode " + ep.episode) + "</div>" +
          (ep.durationMinutes > 0 ? '<div class="ep-dur">' + ep.durationMinutes + " min</div>" : "") +
          "</div></button>";
      }
      epHtml =
        '<div class="episodes-section"><div class="episodes-head"><h2>Episodes</h2><div class="pill-row">' +
        pills +
        '</div></div><div class="ep-row">' +
        epCards +
        "</div></div>";
    }

    var art = item.backdropUrl || item.coverUrl;
    var poster = item.coverUrl || item.backdropUrl;
    root.innerHTML =
      '<div class="detail-hero">' +
      (art ? '<img class="detail-backdrop" src="' + esc(art) + '" alt="" />' : "") +
      '<div class="detail-scrim"></div><div class="detail-inner">' +
      '<button type="button" class="hero-btn focusable" id="detail-back-btn">← Back</button>' +
      '<div class="detail-body">' +
      (poster ? '<img class="detail-poster" src="' + esc(poster) + '" alt="' + esc(item.title) + '" />' : "") +
      '<div class="detail-info"><div class="badge-row">' +
      '<span class="tech-badge is-signal">' + (item.isSeries ? "TV SERIES" : "MOVIE") + "</span>" +
      (item.rating ? '<span class="tech-badge">★ ' + esc(item.rating) + "</span>" : "") +
      (item.releaseYear ? '<span class="tech-badge">' + esc(item.releaseYear) + "</span>" : "") +
      (item.durationMinutes > 0 ? '<span class="tech-badge">' + item.durationMinutes + "m</span>" : "") +
      '<span class="tech-badge">1080P HD</span></div>' +
      "<h1>" + esc(item.title) + "</h1>" +
      (item.genre ? '<div class="detail-genre">' + esc(item.genre) + "</div>" : "") +
      (item.description ? '<p class="detail-desc">' + esc(item.description) + "</p>" : "") +
      '<div class="btn-row">' +
      '<button type="button" class="hero-btn is-primary focusable" id="detail-play-btn">' + playLabel + "</button>" +
      '<button type="button" class="hero-btn focusable ' + (saved ? "is-success" : "") + '" id="detail-list-btn">' + (saved ? "✓ In My List" : "+ My List") + "</button>" +
      '<button type="button" class="hero-btn focusable ' + (sentiment === 2 ? "is-gold" : "") + '" id="detail-love-btn">' + (sentiment === 2 ? "♥ Loved" : "♡ Love") + "</button>" +
      "</div></div></div></div></div>" +
      epHtml +
      (related.length
        ? '<div class="swimlanes"><div class="lane"><div class="lane-header"><h2>More Like This</h2></div><div class="lane-row">' +
          related
            .map(function (r) {
              return posterCardHtml(r, null, true);
            })
            .join("") +
          "</div></div></div>"
        : "");

    $("#detail-back-btn", root).onclick = function () {
      navigateTab(state.prevTab || "home");
    };
    $("#detail-play-btn", root).onclick = function () {
      openPlayer({
        subjectId: item.subjectId,
        title: item.title,
        coverUrl: item.coverUrl,
        subjectType: item.subjectType,
        season: targetSe,
        episode: targetEp,
      });
    };
    $("#detail-list-btn", root).onclick = function () {
      var added = SP.storage.toggleWatchlist(item);
      if (added) this.classList.add("is-success");
      else this.classList.remove("is-success");
      this.textContent = added ? "✓ In My List" : "+ My List";
    };
    $("#detail-love-btn", root).onclick = function () {
      var next = SP.storage.toggleFeedback(item.subjectId, 2);
      if (next === 2) this.classList.add("is-gold");
      else this.classList.remove("is-gold");
      this.textContent = next === 2 ? "♥ Loved" : "♡ Love";
    };

    var pillsEl = $$("[data-season-idx]", root);
    for (var pi = 0; pi < pillsEl.length; pi++) {
      pillsEl[pi].onclick = function () {
        state.detail.selectedSeasonIdx = Number(this.getAttribute("data-season-idx"));
        renderDetailView();
      };
    }
    var epBtns = $$("[data-play-ep]", root);
    for (var ei = 0; ei < epBtns.length; ei++) {
      epBtns[ei].onclick = function () {
        var pair = this.getAttribute("data-play-ep").split(":");
        openPlayer({
          subjectId: item.subjectId,
          title: item.title,
          coverUrl: item.coverUrl,
          subjectType: item.subjectType,
          season: Number(pair[0]),
          episode: Number(pair[1]),
        });
      };
    }
    bindCardEvents(root, false);
  }

  // ── Fullscreen TV Video Player ────────────────────────────────────────────
  function getNeighbors() {
    var p = state.player;
    var isSer = p.subjectType === 2 || p.subjectType === 7 || p.season > 0 || p.episode > 0;
    if (!isSer) return { prev: null, next: null };
    if (p.seasons.length) {
      var sIdx = -1;
      for (var i = 0; i < p.seasons.length; i++) {
        if (p.seasons[i].seasonNumber === Math.max(1, p.season)) {
          sIdx = i;
          break;
        }
      }
      if (sIdx >= 0) {
        var cur = p.seasons[sIdx];
        var nextIn = null;
        var prevIn = null;
        for (var j = 0; j < cur.episodes.length; j++) {
          if (cur.episodes[j].episode > p.episode && !nextIn) nextIn = cur.episodes[j];
          if (cur.episodes[j].episode < p.episode) prevIn = cur.episodes[j];
        }
        var nextS = p.seasons[sIdx + 1];
        var prevS = p.seasons[sIdx - 1];
        return {
          next: nextIn ? [cur.seasonNumber, nextIn.episode] : nextS && nextS.episodes[0] ? [nextS.seasonNumber, nextS.episodes[0].episode] : null,
          prev: prevIn ? [cur.seasonNumber, prevIn.episode] : prevS && prevS.episodes.length ? [prevS.seasonNumber, prevS.episodes[prevS.episodes.length - 1].episode] : null,
        };
      }
    }
    return {
      prev: p.episode > 1 ? [Math.max(1, p.season), p.episode - 1] : null,
      next: p.episode > 0 ? [Math.max(1, p.season), p.episode + 1] : null,
    };
  }

  function showHud(focusPlay) {
    state.player.hudVisible = true;
    $("#player-hud").classList.remove("is-hidden");
    clearTimeout(state.player.hudTimer);
    var video = $("#video-el");
    if (focusPlay) SP.nav.setFocus($("#player-play-btn"), false);
    if (!video.paused && !state.player.drawerOpen) {
      state.player.hudTimer = setTimeout(hideHud, 5000);
    }
  }

  function hideHud() {
    state.player.hudVisible = false;
    $("#player-hud").classList.add("is-hidden");
  }

  function updatePlayerChrome() {
    var p = state.player;
    var video = $("#video-el");
    var isSer = p.subjectType === 2 || p.subjectType === 7 || p.season > 0 || p.episode > 0;
    $("#player-title").textContent = p.title;
    $("#player-subtitle").textContent = isSer && p.season > 0 ? "Season " + p.season + " · Episode " + p.episode : "";
    $("#player-episodes-btn").hidden = !isSer;
    var nb = getNeighbors();
    $("#player-prev-btn").hidden = !nb.prev;
    $("#player-next-btn").hidden = !nb.next;
    var cur = p.streams[p.selectedStreamIdx];
    $("#player-res-badge").textContent = cur ? cur.resolution : "AUTO";
    $("#player-quality-btn").textContent = cur ? cur.resolution : "Quality";
    $("#player-speed-btn").textContent = video.playbackRate + "x";
    $("#player-aspect-btn").textContent = ASPECT_MODES[p.aspectIdx].label;
    $("#player-play-icon").innerHTML = video.paused
      ? '<path d="M8 5v14l11-7z"/>'
      : '<path d="M6 19h4V5H6v14zm8-14v14h4V5h-4z"/>';
  }

  function openPlayer(opts) {
    var p = state.player;
    p.open = true;
    p.subjectId = String(opts.subjectId);
    p.title = opts.title || "Screenplay";
    p.coverUrl = opts.coverUrl || "";
    p.subjectType = opts.subjectType || 1;
    p.season = Number(opts.season) || 0;
    p.episode = Number(opts.episode) || 0;
    p.streams = [];
    p.selectedStreamIdx = 0;
    p.subtitles = [];
    p.failedUrls = {};
    p.upNextDismissed = false;
    cancelUpNext();
    closeDrawer();

    $("#player-overlay").hidden = false;
    $("#player-error").hidden = true;
    $("#player-spinner").hidden = false;
    $("#player-spinner-label").textContent = "Resolving encrypted stream...";
    showHud(true);
    updatePlayerChrome();

    var isSer = p.subjectType === 2 || p.subjectType === 7 || p.season > 0 || p.episode > 0;
    if (isSer) {
      SP.api
        .getSeasons(p.subjectId)
        .then(function (s) {
          if (state.player.open && state.player.subjectId === String(opts.subjectId)) {
            state.player.seasons = s;
            updatePlayerChrome();
          }
        })
        .catch(function () {});
    }

    Promise.all([
      SP.api.getStreams(p.subjectId, p.season, p.episode),
      SP.api.getSubtitles(p.subjectId, p.season || 1, p.episode || 1),
    ])
      .then(function (pair) {
        if (!p.open) return;
        p.streams = pair[0];
        p.subtitles = pair[1];
        if (!p.streams.length) {
          throw new Error("No playable streams available for this title.");
        }
        var saved = SP.storage.getProgress(p.subjectId, p.season, p.episode);
        var resumeSec = saved && saved.positionMs > 4000 ? saved.positionMs / 1000 : 0;
        loadStreamAt(0, resumeSec);
      })
      .catch(function (err) {
        $("#player-spinner").hidden = true;
        $("#player-error").hidden = false;
        $("#player-error-msg").textContent = err && err.message ? err.message : "Failed to load stream";
        SP.nav.setFocus($("#player-retry-btn"), false);
      });
  }

  function loadStreamAt(idx, seekSec) {
    var p = state.player;
    var video = $("#video-el");
    var st = p.streams[idx];
    if (!st) return;
    p.selectedStreamIdx = idx;
    $("#player-error").hidden = true;
    $("#player-spinner").hidden = false;
    $("#player-spinner-label").textContent = "Loading " + st.resolution + " stream...";
    video.src = st.proxyUrl;
    video.load();
    function onReady() {
      video.removeEventListener("loadedmetadata", onReady);
      if (seekSec > 0 && video.duration > seekSec + 2) {
        video.currentTime = seekSec;
      }
      var playPromise = video.play();
      if (playPromise && typeof playPromise.catch === "function") playPromise.catch(function () {});
    }
    video.addEventListener("loadedmetadata", onReady);
    updatePlayerChrome();
  }

  function persistCurrentProgress() {
    var p = state.player;
    var video = $("#video-el");
    if (!p.open || !video.currentTime) return;
    SP.storage.saveProgress({
      subjectId: p.subjectId,
      title: p.title,
      coverUrl: p.coverUrl,
      subjectType: p.subjectType,
      season: p.season,
      episode: p.episode,
      positionSec: video.currentTime,
      durationSec: video.duration || 0,
    });
  }

  function closePlayer() {
    persistCurrentProgress();
    cancelUpNext();
    closeDrawer();
    var video = $("#video-el");
    video.pause();
    video.removeAttribute("src");
    var tracks = $$("track", video);
    for (var i = 0; i < tracks.length; i++) tracks[i].parentNode.removeChild(tracks[i]);
    if (state.player.activeSubUrl) {
      URL.revokeObjectURL(state.player.activeSubUrl);
      state.player.activeSubUrl = null;
    }
    state.player.open = false;
    $("#player-overlay").hidden = true;
    if (state.tab === "library") renderLibraryView();
    else if (state.tab === "home" || state.tab === "movies" || state.tab === "series") renderFeedView();
    SP.nav.focusFirst(document.getElementById(state.tab === "detail" ? "view-detail" : state.tab === "library" ? "view-library" : "view-feed"));
  }

  function seekBy(deltaSec) {
    var video = $("#video-el");
    if (!video.duration) return;
    video.currentTime = Math.max(0, Math.min(video.duration, video.currentTime + deltaSec));
    var dir = deltaSec >= 0 ? 1 : -1;
    state.player.seekAccum = dir === state.player.seekDir ? state.player.seekAccum + deltaSec : deltaSec;
    state.player.seekDir = dir;
    $("#seek-badge-text").textContent =
      (state.player.seekAccum >= 0 ? "+" : "") + state.player.seekAccum + "s · " + fmtTime(video.currentTime);
    $("#player-seek-badge").hidden = false;
    clearTimeout(state.player.seekTimer);
    state.player.seekTimer = setTimeout(function () {
      $("#player-seek-badge").hidden = true;
      state.player.seekAccum = 0;
    }, 950);
  }

  function startUpNext(seconds) {
    var nb = getNeighbors();
    if (!nb.next || state.player.upNextDismissed || state.player.upNextTimer) return;
    state.player.upNextCount = seconds;
    $("#up-next-title").textContent = state.player.title + " · S" + nb.next[0] + " E" + nb.next[1];
    $("#up-next-label").textContent = "UP NEXT IN " + seconds + "S";
    $("#up-next-card").hidden = false;
    state.player.upNextTimer = setInterval(function () {
      state.player.upNextCount -= 1;
      if (state.player.upNextCount <= 0) {
        cancelUpNext();
        switchEpisode(nb.next[0], nb.next[1]);
      } else {
        $("#up-next-label").textContent = "UP NEXT IN " + state.player.upNextCount + "S";
      }
    }, 1000);
  }

  function cancelUpNext() {
    clearInterval(state.player.upNextTimer);
    state.player.upNextTimer = null;
    $("#up-next-card").hidden = true;
  }

  function switchEpisode(se, ep) {
    persistCurrentProgress();
    openPlayer({
      subjectId: state.player.subjectId,
      title: state.player.title,
      coverUrl: state.player.coverUrl,
      subjectType: state.player.subjectType,
      season: se,
      episode: ep,
    });
  }

  function openDrawer(kind) {
    state.player.drawerOpen = kind;
    var drawer = $("#player-drawer");
    var title = $("#drawer-title");
    var body = $("#drawer-body");
    drawer.hidden = false;
    clearTimeout(state.player.hudTimer);

    if (kind === "episodes") {
      title.textContent = "Episodes";
      var sIdx = 0;
      for (var i = 0; i < state.player.seasons.length; i++) {
        if (state.player.seasons[i].seasonNumber === state.player.season) {
          sIdx = i;
          break;
        }
      }
      var curS = state.player.seasons[sIdx];
      var eps = curS ? curS.episodes : [];
      body.innerHTML = eps.length
        ? eps
            .map(function (e) {
              var active = e.season === state.player.season && e.episode === state.player.episode;
              return (
                '<button type="button" class="drawer-item focusable ' + (active ? "is-active" : "") + '" data-dw-ep="' + e.season + ":" + e.episode + '">' +
                "<span><strong>E" + e.episode + "</strong> · " + esc(e.title) + "</span>" +
                "<small>" + (e.durationMinutes ? e.durationMinutes + "m" : "") + "</small></button>"
              );
            })
            .join("")
        : '<p style="color:#9498a3">No episodes loaded.</p>';
      var epBtns = $$("[data-dw-ep]", body);
      for (var j = 0; j < epBtns.length; j++) {
        epBtns[j].onclick = function () {
          var pair = this.getAttribute("data-dw-ep").split(":");
          switchEpisode(Number(pair[0]), Number(pair[1]));
        };
      }
    } else if (kind === "quality") {
      title.textContent = "Stream Quality";
      body.innerHTML = state.player.streams
        .map(function (st, idx) {
          return (
            '<button type="button" class="drawer-item focusable ' + (idx === state.player.selectedStreamIdx ? "is-active" : "") + '" data-dw-q="' + idx + '">' +
            "<span><strong>" + esc(st.resolution) + "</strong> · " + esc(st.kind) + "</span>" +
            "<small>" + (st.sizeMb ? st.sizeMb + " MB" : "") + "</small></button>"
          );
        })
        .join("");
      var qBtns = $$("[data-dw-q]", body);
      for (var q = 0; q < qBtns.length; q++) {
        qBtns[q].onclick = function () {
          var pos = $("#video-el").currentTime || 0;
          closeDrawer();
          loadStreamAt(Number(this.getAttribute("data-dw-q")), pos);
        };
      }
    } else if (kind === "speed") {
      title.textContent = "Playback Speed";
      var curSpd = $("#video-el").playbackRate;
      body.innerHTML = SPEEDS.map(function (sp) {
        return (
          '<button type="button" class="drawer-item focusable ' + (Math.abs(sp - curSpd) < 0.01 ? "is-active" : "") + '" data-dw-spd="' + sp + '">' +
          "<span>" + (sp === 1 ? "1.0x (Normal)" : sp + "x") + "</span></button>"
        );
      }).join("");
      var sBtns = $$("[data-dw-spd]", body);
      for (var sb = 0; sb < sBtns.length; sb++) {
        sBtns[sb].onclick = function () {
          $("#video-el").playbackRate = Number(this.getAttribute("data-dw-spd"));
          updatePlayerChrome();
          closeDrawer();
        };
      }
    } else if (kind === "subs") {
      title.textContent = "Subtitles";
      body.innerHTML =
        '<button type="button" class="drawer-item focusable" data-dw-sub="off"><span>Off</span></button>' +
        state.player.subtitles
          .map(function (s, idx) {
            return (
              '<button type="button" class="drawer-item focusable" data-dw-sub="' + idx + '"><span>' +
              esc(s.lanName || s.language || "Track " + (idx + 1)) +
              "</span><small>SRT→VTT</small></button>"
            );
          })
          .join("");
      var subBtns = $$("[data-dw-sub]", body);
      for (var si = 0; si < subBtns.length; si++) {
        subBtns[si].onclick = function () {
          var video = $("#video-el");
          var oldTracks = $$("track", video);
          for (var t = 0; t < oldTracks.length; t++) oldTracks[t].parentNode.removeChild(oldTracks[t]);
          if (state.player.activeSubUrl) {
            URL.revokeObjectURL(state.player.activeSubUrl);
            state.player.activeSubUrl = null;
          }
          var val = this.getAttribute("data-dw-sub");
          if (val !== "off") {
            var sub = state.player.subtitles[Number(val)];
            SP.api
              .loadSubtitleAsVttBlobUrl(sub.url)
              .then(function (vttUrl) {
                state.player.activeSubUrl = vttUrl;
                var tr = document.createElement("track");
                tr.kind = "subtitles";
                tr.label = sub.lanName || sub.language || "Subtitle";
                tr.src = vttUrl;
                tr.default = true;
                video.appendChild(tr);
                if (video.textTracks[0]) video.textTracks[0].mode = "showing";
                showToast("Loaded " + tr.label + " subtitles");
              })
              .catch(function (err) {
                showToast("Subtitle error: " + err.message);
              });
          }
          closeDrawer();
        };
      }
    }
    SP.nav.focusFirst(drawer);
  }

  function closeDrawer() {
    state.player.drawerOpen = null;
    $("#player-drawer").hidden = true;
    if (state.player.open) SP.nav.setFocus($("#player-play-btn"), false);
  }

  function bindPlayerControls() {
    var video = $("#video-el");
    $("#player-back-btn").onclick = closePlayer;
    $("#player-err-back-btn").onclick = closePlayer;
    $("#player-retry-btn").onclick = function () {
      openPlayer(state.player);
    };
    $("#player-play-btn").onclick = function () {
      if (video.paused) {
        var pp = video.play();
        if (pp && typeof pp.catch === "function") pp.catch(function () {});
      } else {
        video.pause();
      }
      showHud(false);
    };
    $("#player-rew-btn").onclick = function () {
      seekBy(-10);
      showHud(false);
    };
    $("#player-fwd-btn").onclick = function () {
      seekBy(10);
      showHud(false);
    };
    $("#player-prev-btn").onclick = function () {
      var nb = getNeighbors();
      if (nb.prev) switchEpisode(nb.prev[0], nb.prev[1]);
    };
    $("#player-next-btn").onclick = function () {
      var nb = getNeighbors();
      if (nb.next) switchEpisode(nb.next[0], nb.next[1]);
    };
    $("#player-episodes-btn").onclick = function () {
      openDrawer("episodes");
    };
    $("#player-quality-btn").onclick = function () {
      openDrawer("quality");
    };
    $("#player-subs-btn").onclick = function () {
      openDrawer("subs");
    };
    $("#player-speed-btn").onclick = function () {
      openDrawer("speed");
    };
    $("#player-aspect-btn").onclick = function () {
      state.player.aspectIdx = (state.player.aspectIdx + 1) % ASPECT_MODES.length;
      video.className = "video-el " + ASPECT_MODES[state.player.aspectIdx].cls;
      updatePlayerChrome();
    };
    $("#drawer-close-btn").onclick = closeDrawer;
    $("#up-next-play-btn").onclick = function () {
      var nb = getNeighbors();
      cancelUpNext();
      if (nb.next) switchEpisode(nb.next[0], nb.next[1]);
    };
    $("#up-next-cancel-btn").onclick = function () {
      state.player.upNextDismissed = true;
      cancelUpNext();
    };

    video.addEventListener("playing", function () {
      $("#player-spinner").hidden = true;
      updatePlayerChrome();
      showHud(false);
    });
    video.addEventListener("pause", function () {
      updatePlayerChrome();
      persistCurrentProgress();
      showHud(false);
    });
    video.addEventListener("waiting", function () {
      $("#player-spinner").hidden = false;
    });
    video.addEventListener("timeupdate", function () {
      var cur = video.currentTime || 0;
      var dur = video.duration || 0;
      $("#player-time-cur").textContent = fmtTime(cur);
      $("#player-time-rem").textContent = "-" + fmtTime(Math.max(0, dur - cur));
      if (dur > 0) {
        $("#player-scrubber-fill").style.width = Math.min(100, (cur / dur) * 100) + "%";
        var end = new Date(Date.now() + (dur - cur) * 1000);
        var badge = $("#player-ends-badge");
        badge.textContent = "Ends at " + end.toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
        badge.hidden = false;
      }
      if (Date.now() - state.player.persistTick > 3000) {
        state.player.persistTick = Date.now();
        persistCurrentProgress();
      }
      if (dur > 60 && cur >= dur - 12 && !state.player.upNextDismissed) {
        startUpNext(10);
      }
    });
    video.addEventListener("ended", function () {
      persistCurrentProgress();
      startUpNext(5);
    });
    video.addEventListener("error", function () {
      var cur = state.player.streams[state.player.selectedStreamIdx];
      if (cur) state.player.failedUrls[cur.url] = true;
      var nextIdx = -1;
      for (var i = 0; i < state.player.streams.length; i++) {
        if (!state.player.failedUrls[state.player.streams[i].url]) {
          nextIdx = i;
          break;
        }
      }
      if (nextIdx >= 0) {
        loadStreamAt(nextIdx, video.currentTime || 0);
        return;
      }
      $("#player-spinner").hidden = true;
      $("#player-error").hidden = false;
      $("#player-error-msg").textContent = "Playback failed on all available streams.";
      SP.nav.setFocus($("#player-retry-btn"), false);
    });
  }

  // ── LG webOS Remote Key Handler ───────────────────────────────────────────
  function handleTvKey(kc, e, focusedEl, isTextInput) {
    var isBack = kc === 461 || kc === 27 || (kc === 8 && !isTextInput);

    // Continue Watching modal open
    if (!$("#cw-modal").hidden) {
      if (isBack) {
        e.preventDefault();
        closeCwModal();
        return true;
      }
      return false;
    }

    // Video player open
    if (state.player.open) {
      var video = $("#video-el");
      if (kc === 415) {
        e.preventDefault();
        video.play();
        showHud(false);
        return true;
      }
      if (kc === 19) {
        e.preventDefault();
        video.pause();
        showHud(false);
        return true;
      }
      if (kc === 413) {
        e.preventDefault();
        closePlayer();
        return true;
      }
      if (kc === 417) {
        e.preventDefault();
        seekBy(10);
        return true;
      }
      if (kc === 412) {
        e.preventDefault();
        seekBy(-10);
        return true;
      }
      if (kc === 457) {
        e.preventDefault();
        var isSer = state.player.subjectType === 2 || state.player.season > 0;
        if (isSer) openDrawer("episodes");
        else showHud(true);
        return true;
      }
      if (state.player.drawerOpen) {
        if (isBack) {
          e.preventDefault();
          closeDrawer();
          return true;
        }
        return false;
      }
      if (!state.player.hudVisible) {
        if (kc === 37) {
          e.preventDefault();
          seekBy(-10);
          return true;
        }
        if (kc === 39) {
          e.preventDefault();
          seekBy(10);
          return true;
        }
        if (kc === 13 || kc === 38 || kc === 40) {
          e.preventDefault();
          showHud(true);
          return true;
        }
        if (isBack) {
          e.preventDefault();
          closePlayer();
          return true;
        }
        return false;
      }
      if (focusedEl && focusedEl.id === "player-scrubber-wrap") {
        if (kc === 37) {
          e.preventDefault();
          seekBy(-10);
          return true;
        }
        if (kc === 39) {
          e.preventDefault();
          seekBy(10);
          return true;
        }
      }
      if (isBack) {
        e.preventDefault();
        hideHud();
        return true;
      }
      showHud(false);
      return false;
    }

    // Info key opens Continue Watching options modal if focused on CW card
    if (kc === 457 && focusedEl && focusedEl.getAttribute("data-resume-key")) {
      e.preventDefault();
      openCwModal(focusedEl.getAttribute("data-resume-key"));
      return true;
    }

    // Back key navigation outside player
    if (isBack) {
      e.preventDefault();
      if (state.tab === "detail") {
        navigateTab(state.prevTab || "home");
      } else if (state.tab !== "home") {
        navigateTab("home");
      } else {
        SP.bridge.platformBack();
      }
      return true;
    }

    return false;
  }

  function boot() {
    var railBtns = $$(".rail-btn[data-tab]");
    for (var i = 0; i < railBtns.length; i++) {
      railBtns[i].onclick = function () {
        navigateTab(this.getAttribute("data-tab"));
      };
    }

    $("#cw-modal-remove").onclick = function () {
      if (state.cwTarget) {
        SP.storage.removeProgress(state.cwTarget.key);
        showToast("Removed from Continue Watching");
      }
      closeCwModal();
      if (state.tab === "library") renderLibraryView();
      else renderFeedView();
    };
    $("#cw-modal-info").onclick = function () {
      var id = state.cwTarget ? state.cwTarget.subjectId : null;
      closeCwModal();
      if (id) openDetail(id);
    };
    $("#cw-modal-cancel").onclick = closeCwModal;

    bindPlayerControls();
    SP.nav.init(handleTvKey);

    setTimeout(function () {
      var splash = $("#splash");
      if (splash) {
        splash.classList.add("is-leaving");
        setTimeout(function () {
          if (splash.parentNode) splash.parentNode.removeChild(splash);
        }, 300);
      }
    }, 800);

    SP.bridge.startService(function (ok) {
      var dot = $("#service-dot");
      var lbl = $("#service-label");
      if (ok) {
        dot.classList.add("is-ok");
        lbl.textContent = "Service Ready";
      } else {
        dot.classList.add("is-err");
        lbl.textContent = "Fallback Port";
      }
      loadHomeFeed();
    });
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", boot);
  } else {
    boot();
  }
})();
