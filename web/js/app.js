import {
  checkHealth,
  getDownloadResources,
  getHomeFeed,
  getSeasons,
  getStreams,
  getSubtitles,
  getTitleDetail,
  getTrendingSuggestions,
  loadSubtitleAsVttBlobUrl,
  searchTitles,
} from "./api.js";
import { fuzzyFilterAndRank, recommend, shouldShowInContinueWatching } from "./recommender.js";
import {
  getFeedback,
  getFeedbackMap,
  getGatewayConfig,
  getLatestProgressForSubject,
  getProgress,
  getWatchHistory,
  getWatchlist,
  isInWatchlist,
  removeProgress,
  saveGatewayConfig,
  saveProgress,
  toggleFeedback,
  toggleWatchlist,
} from "./storage.js";

const KEYPAD_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890".split("");
const NOISE_SECTIONS = ["spotlight", "short tv", "short drama", "free premium", "watch on tv", "get free", "promo"];
const ASPECT_MODES = [
  { label: "Fit", cls: "" },
  { label: "Crop", cls: "is-cover" },
  { label: "Fill", cls: "is-fill" },
];
const SPEEDS = [0.5, 0.75, 1, 1.25, 1.5, 2];

const state = {
  tab: "home",
  prevTab: "home",
  homeFeed: null,
  homeLoading: false,
  homeError: null,
  suggestions: [],
  catalogMap: new Map(),
  spotlightTimer: null,
  activeSpotlight: null,
  detail: { subject: null, seasons: [], selectedSeasonIdx: 0 },
  search: { query: "", filter: null, results: [], loading: false, error: null, timer: null },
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
    hudTimer: null,
    seekAccum: 0,
    seekDir: 1,
    seekTimer: null,
    upNextTimer: null,
    upNextCount: null,
    upNextDismissed: false,
    persistTick: 0,
    drawerOpen: null,
    failedUrls: new Set(),
  },
  gatewayOk: null,
};

const $ = (sel, root = document) => root.querySelector(sel);
const $$ = (sel, root = document) => Array.from(root.querySelectorAll(sel));

function esc(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function fmtTime(sec) {
  const s = Math.max(0, Math.floor(sec || 0));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const rem = s % 60;
  const pad = (n) => String(n).padStart(2, "0");
  return h > 0 ? `${h}:${pad(m)}:${pad(rem)}` : `${pad(m)}:${pad(rem)}`;
}

let toastTimer = null;
function showToast(msg) {
  const el = $("#toast");
  el.textContent = msg;
  el.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => {
    el.hidden = true;
  }, 2800);
}

function indexSubjects(items = []) {
  for (const it of items) {
    if (!it?.subjectId) continue;
    const prev = state.catalogMap.get(it.subjectId);
    state.catalogMap.set(it.subjectId, prev ? { ...prev, ...it, coverUrl: it.coverUrl || prev.coverUrl, backdropUrl: it.backdropUrl || prev.backdropUrl, description: it.description || prev.description, genre: it.genre || prev.genre } : it);
  }
}

function setGatewayDot(status) {
  state.gatewayOk = status;
  const dot = $("#rail-status-dot");
  dot.classList.remove("is-ok", "is-err");
  if (status === true) dot.classList.add("is-ok");
  else if (status === false) dot.classList.add("is-err");
}

function setActiveView(viewId) {
  for (const v of ["view-feed", "view-search", "view-library", "view-detail"]) {
    const el = document.getElementById(v);
    const active = v === viewId;
    el.hidden = !active;
    el.classList.toggle("is-active", active);
  }
}

function updateRailActive(tab) {
  for (const btn of $$(".rail-btn[data-tab]")) {
    btn.classList.toggle("is-active", btn.dataset.tab === tab);
  }
}

function navigateTab(tab) {
  if (tab === "detail") return;
  state.tab = tab;
  updateRailActive(tab);
  window.scrollTo({ top: 0, behavior: "instant" });
  if (tab === "search") {
    setActiveView("view-search");
    renderSearchView();
    ensureSuggestions();
  } else if (tab === "library") {
    setActiveView("view-library");
    renderLibraryView();
  } else {
    setActiveView("view-feed");
    renderFeedView();
    if (!state.homeFeed && !state.homeLoading) loadHomeFeed();
  }
}

// ── Gateway Loading & Onboarding ──────────────────────────────────────────
async function loadHomeFeed(force = false) {
  const cfg = getGatewayConfig();
  if (!cfg.url) {
    state.homeLoading = false;
    state.homeError = null;
    setGatewayDot(null);
    if (["home", "movies", "series"].includes(state.tab)) renderFeedView();
    return;
  }
  if (state.homeLoading && !force) return;
  state.homeLoading = true;
  state.homeError = null;
  if (["home", "movies", "series"].includes(state.tab)) renderFeedView();
  try {
    const feed = await getHomeFeed();
    state.homeFeed = feed;
    setGatewayDot(true);
    const all = [];
    if (feed.hero) all.push(feed.hero);
    for (const s of feed.sections) all.push(...s.items);
    indexSubjects(all);
  } catch (err) {
    state.homeError = err.message || "Unable to reach Screenplay gateway";
    setGatewayDot(false);
  } finally {
    state.homeLoading = false;
    if (["home", "movies", "series"].includes(state.tab)) renderFeedView();
  }
}

async function ensureSuggestions() {
  if (state.suggestions.length || !getGatewayConfig().url) return;
  try {
    const list = await getTrendingSuggestions();
    state.suggestions = list;
    indexSubjects(list);
    if (state.tab === "search" && !state.search.query.trim()) renderSearchResults();
  } catch {
    // non-fatal
  }
}

// ── Feed Curation (Home / Movies / TV Shows) ──────────────────────────────
function getActiveFilter() {
  if (state.tab === "movies") return "FILMS";
  if (state.tab === "series") return "SERIES";
  return "ALL";
}

function getCleanPool() {
  return (state.homeFeed?.sections || [])
    .filter((s) => s.items.length && !NOISE_SECTIONS.some((k) => s.title.toLowerCase().includes(k)))
    .flatMap((s) => s.items)
    .filter((it, idx, arr) => arr.findIndex((x) => x.subjectId === it.subjectId) === idx);
}

function curateSections(filter) {
  const cleanPool = getCleanPool();
  const scoped = filter === "FILMS" ? cleanPool.filter((i) => !i.isSeries) : filter === "SERIES" ? cleanPool.filter((i) => i.isSeries) : cleanPool;
  const seen = new Set();
  const takeUnique = (items, limit = 16) => {
    const out = [];
    for (const it of items) {
      if (!seen.has(it.subjectId)) {
        seen.add(it.subjectId);
        out.push(it);
        if (out.length >= limit) break;
      }
    }
    return out;
  };
  const hasGenre = (item, ...kws) => {
    const g = (item.genre || "").toLowerCase();
    return kws.some((k) => g.includes(k));
  };
  const byRating = (list) => [...list].sort((a, b) => (Number(b.rating) || 0) - (Number(a.rating) || 0));

  const rec = recommend({
    candidates: scoped,
    watchHistory: getWatchHistory(),
    watchlist: getWatchlist(),
    feedbackMap: getFeedbackMap(),
    limit: 14,
  });

  const sections = [];
  if (rec) {
    const fresh = takeUnique(rec.items, 14);
    if (fresh.length) sections.push({ title: rec.sectionTitle, items: fresh });
  }
  if (filter === "FILMS") {
    const top = takeUnique(byRating(scoped), 10);
    if (top.length) sections.push({ title: "Top 10 Movies", items: top, isTop10: true });
    const act = takeUnique(scoped.filter((i) => hasGenre(i, "action", "thriller", "crime", "adventure")));
    if (act.length >= 3) sections.push({ title: "Action & Thriller", items: act });
    const drama = takeUnique(scoped.filter((i) => hasGenre(i, "drama", "sci-fi", "comedy", "mystery", "fantasy")));
    if (drama.length >= 3) sections.push({ title: "Drama, Sci-Fi & More", items: drama });
    const rest = takeUnique(scoped, 20);
    if (rest.length) sections.push({ title: "All Movies", items: rest });
  } else if (filter === "SERIES") {
    const top = takeUnique(byRating(scoped), 10);
    if (top.length) sections.push({ title: "Top 10 TV Series", items: top, isTop10: true });
    const binge = takeUnique(scoped, 16);
    if (binge.length) sections.push({ title: "Binge-Worthy Series", items: binge });
    const crime = takeUnique(scoped.filter((i) => hasGenre(i, "crime", "drama", "thriller", "sci-fi", "mystery")));
    if (crime.length >= 3) sections.push({ title: "Crime, Drama & Sci-Fi", items: crime });
  } else {
    const top = takeUnique(byRating(cleanPool), 10);
    if (top.length >= 4) sections.push({ title: "Top 10 Tonight", items: top, isTop10: true });
    const series = takeUnique(cleanPool.filter((i) => i.isSeries), 16);
    if (series.length) sections.push({ title: "Binge-Worthy Series", items: series });
    const movies = takeUnique(cleanPool.filter((i) => !i.isSeries), 16);
    if (movies.length) sections.push({ title: "Trending Movies", items: movies });
    const act = takeUnique(cleanPool.filter((i) => hasGenre(i, "action", "thriller", "crime", "adventure")));
    if (act.length >= 4) sections.push({ title: "Action & Thriller", items: act });
    const drama = takeUnique(cleanPool.filter((i) => hasGenre(i, "drama", "sci-fi", "comedy", "fantasy", "romance")));
    if (drama.length >= 4) sections.push({ title: "Drama, Sci-Fi & More", items: drama });
  }
  return sections;
}

function posterCardHtml(item, { rank = null, showType = true } = {}) {
  const badge = rank
    ? `<span class="poster-top-badge is-rank">#${rank}</span>`
    : showType
      ? `<span class="poster-top-badge ${item.isSeries ? "is-series" : ""}">${item.isSeries ? "SERIES" : "FILM"}</span>`
      : "";
  return `
    <button type="button" class="poster-card" data-open-detail="${esc(item.subjectId)}" aria-label="${esc(item.title)}">
      ${item.coverUrl || item.backdropUrl ? `<img src="${esc(item.coverUrl || item.backdropUrl)}" alt="${esc(item.title)}" loading="lazy" />` : ""}
      ${badge}
      <div class="poster-meta">
        <div class="poster-title">${esc(item.title)}</div>
        <div class="poster-sub">
          ${item.rating ? `<span class="rate">★ ${esc(item.rating)}</span>` : ""}
          ${item.releaseYear ? `<span>${esc(item.releaseYear)}</span>` : ""}
        </div>
      </div>
    </button>`;
}

function cwCardHtml(p) {
  const pct = p.durationMs > 0 ? Math.min(100, Math.round((p.positionMs / p.durationMs) * 100)) : 0;
  const remMin = p.durationMs > p.positionMs ? Math.floor((p.durationMs - p.positionMs) / 60000) : 0;
  const label = p.season > 0 || p.episode > 0 ? `S${p.season} · E${p.episode}${remMin ? ` • ${remMin}m left` : ""}` : remMin ? `${remMin}m left` : "Resume";
  return `
    <div class="cw-card" role="button" tabindex="0" data-resume-key="${esc(p.key)}" aria-label="Resume ${esc(p.title)}">
      ${p.coverUrl ? `<img src="${esc(p.coverUrl)}" alt="${esc(p.title)}" loading="lazy" />` : ""}
      <div class="cw-scrim"></div>
      <button type="button" class="cw-remove" data-remove-cw="${esc(p.key)}" aria-label="Remove ${esc(p.title)}">×</button>
      <div class="cw-play" aria-hidden="true">▶</div>
      <div class="cw-footer">
        <div class="cw-info">
          <div class="cw-title">${esc(p.title)}</div>
          <div class="cw-meta">${esc(label)}</div>
        </div>
        <div class="cw-bar"><div class="cw-bar-fill" style="width:${pct}%"></div></div>
      </div>
    </div>`;
}

function renderSpotlightHtml(item, filter) {
  const saved = isInWatchlist(item.subjectId);
  const stageLabel = item.isSeries ? "TV SERIES" : filter === "FILMS" ? "MOVIES" : filter === "SERIES" ? "TV SHOWS" : "FEATURED";
  return `
    <div class="spotlight" id="spotlight-stage">
      ${item.backdropUrl || item.coverUrl ? `<img class="spotlight-art" src="${esc(item.backdropUrl || item.coverUrl)}" alt="" />` : ""}
      <div class="spotlight-scrim-h"></div>
      <div class="spotlight-scrim-v"></div>
      <div class="spotlight-content">
        <div class="badge-row">
          <span class="tech-badge is-signal">${stageLabel}</span>
          ${item.rating ? `<span class="tech-badge is-gold-outline">★ ${esc(item.rating)}</span>` : ""}
          ${item.releaseYear ? `<span class="tech-badge">${esc(item.releaseYear)}</span>` : ""}
          <span class="tech-badge">1080P HD</span>
        </div>
        <h1 class="spotlight-title">${esc(item.title)}</h1>
        ${item.description ? `<p class="spotlight-desc">${esc(item.description)}</p>` : ""}
        <div class="btn-row">
          <button type="button" class="hero-btn is-primary" data-play-subject="${esc(item.subjectId)}">▶ Play</button>
          <button type="button" class="hero-btn" data-open-detail="${esc(item.subjectId)}">ⓘ More Info</button>
          <button type="button" class="hero-btn ${saved ? "is-success" : ""}" data-toggle-list="${esc(item.subjectId)}">
            ${saved ? "✓ In My List" : "+ My List"}
          </button>
        </div>
      </div>
    </div>`;
}

function renderFeedView() {
  const root = $("#view-feed");
  const cfg = getGatewayConfig();

  if (!cfg.url) {
    root.innerHTML = `
      <div class="center-state">
        <div class="state-card">
          <img src="./assets/logo.png" alt="Screenplay" />
          <h1>Connect Screenplay Gateway</h1>
          <p>
            This website is hosted statically on GitHub Pages. Point it to your running <code>screenplay-gateway</code> server so it can sign requests, bypass CORS, and Range-proxy video streams with the required upstream headers.
          </p>
          <div class="btn-row">
            <button type="button" class="hero-btn is-primary" id="onboard-open-settings">Configure Gateway</button>
            <button type="button" class="hero-btn" id="onboard-use-local">Try localhost:8399</button>
          </div>
        </div>
      </div>`;
    $("#onboard-open-settings").onclick = openSettingsDialog;
    $("#onboard-use-local").onclick = () => {
      saveGatewayConfig("http://localhost:8399", "");
      loadHomeFeed(true);
    };
    return;
  }

  if (state.homeLoading && !state.homeFeed) {
    root.innerHTML = `
      <div class="center-state">
        <div class="state-card">
          <div class="spinner"></div>
          <h2>Loading Screenplay Catalog…</h2>
          <p>Connecting to ${esc(cfg.url)}</p>
        </div>
      </div>`;
    return;
  }

  if (!state.homeFeed && state.homeError) {
    root.innerHTML = `
      <div class="center-state">
        <div class="state-card">
          <h2>Unable to Reach Gateway</h2>
          <p>${esc(state.homeError)}</p>
          <div class="btn-row">
            <button type="button" class="hero-btn is-primary" id="feed-retry-btn">Retry Connection</button>
            <button type="button" class="hero-btn" id="feed-cfg-btn">Gateway Settings</button>
          </div>
        </div>
      </div>`;
    $("#feed-retry-btn").onclick = () => loadHomeFeed(true);
    $("#feed-cfg-btn").onclick = openSettingsDialog;
    return;
  }

  const filter = getActiveFilter();
  const sections = curateSections(filter);
  const hero =
    (state.activeSpotlight && (filter === "ALL" || (filter === "FILMS" && !state.activeSpotlight.isSeries) || (filter === "SERIES" && state.activeSpotlight.isSeries))
      ? state.activeSpotlight
      : null) ||
    sections[0]?.items[0] ||
    state.homeFeed?.hero;
  state.activeSpotlight = hero;

  const continueItems = filter === "ALL" ? getWatchHistory().filter(shouldShowInContinueWatching) : [];

  let lanesHtml = "";
  if (continueItems.length) {
    lanesHtml += `
      <div class="lane">
        <div class="lane-header">
          <h2>Continue Watching</h2>
          <span class="lane-badge">${continueItems.length}</span>
        </div>
        <div class="lane-row">${continueItems.map(cwCardHtml).join("")}</div>
      </div>`;
  }
  for (const sec of sections) {
    lanesHtml += `
      <div class="lane">
        <div class="lane-header">
          <h2>${esc(sec.title)}</h2>
          ${sec.isTop10 ? `<span class="lane-badge">TOP 10</span>` : ""}
        </div>
        <div class="lane-row">
          ${sec.items.map((it, idx) => posterCardHtml(it, { rank: sec.isTop10 ? idx + 1 : null, showType: !sec.isTop10 })).join("")}
        </div>
      </div>`;
  }

  root.innerHTML = `${hero ? renderSpotlightHtml(hero, filter) : ""}<div class="swimlanes">${lanesHtml}</div>`;
  bindCommonCardEvents(root, { updateSpotlight: true });
}

function bindCommonCardEvents(root, { updateSpotlight = false } = {}) {
  for (const btn of $$("[data-open-detail]", root)) {
    btn.addEventListener("click", () => openDetail(btn.dataset.openDetail));
    if (updateSpotlight) {
      const swap = () => {
        const item = state.catalogMap.get(btn.dataset.openDetail);
        if (!item) return;
        clearTimeout(state.spotlightTimer);
        state.spotlightTimer = setTimeout(() => {
          state.activeSpotlight = item;
          const stage = $("#spotlight-stage");
          if (stage) {
            const tmp = document.createElement("div");
            tmp.innerHTML = renderSpotlightHtml(item, getActiveFilter());
            const next = tmp.firstElementChild;
            stage.replaceWith(next);
            bindSpotlightActions(next);
          }
        }, 120);
      };
      btn.addEventListener("focus", swap);
      btn.addEventListener("mouseenter", swap);
    }
  }
  bindSpotlightActions(root);

  for (const card of $$("[data-resume-key]", root)) {
    const resume = () => {
      const prog = getWatchHistory().find((p) => p.key === card.dataset.resumeKey);
      if (prog) {
        openPlayer({
          subjectId: prog.subjectId,
          title: prog.title,
          coverUrl: prog.coverUrl,
          subjectType: prog.subjectType,
          season: prog.season,
          episode: prog.episode,
        });
      }
    };
    card.addEventListener("click", (e) => {
      if (e.target.closest("[data-remove-cw]")) return;
      resume();
    });
    card.addEventListener("keydown", (e) => {
      if (e.key === "Enter" || e.key === " ") {
        e.preventDefault();
        resume();
      }
    });
  }

  for (const rem of $$("[data-remove-cw]", root)) {
    rem.addEventListener("click", (e) => {
      e.stopPropagation();
      removeProgress(rem.dataset.removeCw);
      showToast("Removed from Continue Watching");
      if (state.tab === "library") renderLibraryView();
      else renderFeedView();
    });
  }
}

function bindSpotlightActions(root) {
  for (const btn of $$("[data-play-subject]", root)) {
    btn.addEventListener("click", () => {
      const item = state.catalogMap.get(btn.dataset.playSubject);
      if (!item) return;
      const latest = getLatestProgressForSubject(item.subjectId);
      const season = latest?.season ?? (item.isSeries ? 1 : 0);
      const episode = latest?.episode ?? (item.isSeries ? 1 : 0);
      openPlayer({
        subjectId: item.subjectId,
        title: item.title,
        coverUrl: item.coverUrl,
        subjectType: item.subjectType,
        season,
        episode,
      });
    });
  }
  for (const btn of $$("[data-toggle-list]", root)) {
    btn.addEventListener("click", () => {
      const item = state.catalogMap.get(btn.dataset.toggleList);
      if (!item) return;
      const added = toggleWatchlist(item);
      btn.classList.toggle("is-success", added);
      btn.textContent = added ? "✓ In My List" : "+ My List";
      showToast(added ? `Added "${item.title}" to My List` : `Removed "${item.title}"`);
    });
  }
}

// ── Search View ───────────────────────────────────────────────────────────
function renderSearchView() {
  const root = $("#view-search");
  if (!root.dataset.mounted) {
    root.dataset.mounted = "1";
    root.innerHTML = `
      <div class="search-layout">
        <div class="search-sidebar">
          <h1>Search</h1>
          <input type="search" id="search-input" class="search-input" placeholder="Search movies, series, anime…" value="${esc(state.search.query)}" autocomplete="off" />
          <div class="key-actions">
            <button type="button" class="key-btn" data-key=" ">SPACE</button>
            <button type="button" class="key-btn" data-key="DEL">DEL</button>
            <button type="button" class="key-btn" data-key="CLR">CLR</button>
          </div>
          <div class="keypad-grid">
            ${KEYPAD_CHARS.map((ch) => `<button type="button" class="key-btn" data-key="${ch.toLowerCase()}">${ch}</button>`).join("")}
          </div>
          <div class="pill-row">
            <button type="button" class="pill-btn ${state.search.filter === null ? "is-active" : ""}" data-sfilter="all">All</button>
            <button type="button" class="pill-btn ${state.search.filter === 1 ? "is-active" : ""}" data-sfilter="1">Movies</button>
            <button type="button" class="pill-btn ${state.search.filter === 2 ? "is-active" : ""}" data-sfilter="2">TV Shows</button>
          </div>
        </div>
        <div id="search-results-col"></div>
      </div>`;

    const input = $("#search-input", root);
    input.addEventListener("input", () => {
      state.search.query = input.value;
      triggerSearch();
    });
    for (const key of $$("[data-key]", root)) {
      key.addEventListener("click", () => {
        const k = key.dataset.key;
        if (k === "DEL") input.value = input.value.slice(0, -1);
        else if (k === "CLR") input.value = "";
        else input.value += k;
        state.search.query = input.value;
        triggerSearch();
      });
    }
    for (const pill of $$("[data-sfilter]", root)) {
      pill.addEventListener("click", () => {
        const val = pill.dataset.sfilter;
        state.search.filter = val === "all" ? null : Number(val);
        for (const p of $$("[data-sfilter]", root)) p.classList.toggle("is-active", p === pill);
        triggerSearch();
      });
    }
  }
  renderSearchResults();
}

function getSearchPool() {
  const all = [...state.catalogMap.values(), ...state.suggestions];
  const seen = new Set();
  return all.filter((it) => {
    if (!it?.subjectId || seen.has(it.subjectId)) return false;
    seen.add(it.subjectId);
    if (state.search.filter === 1) return !it.isSeries;
    if (state.search.filter === 2) return it.isSeries;
    return true;
  });
}

function triggerSearch() {
  const q = state.search.query.trim();
  clearTimeout(state.search.timer);
  if (!q) {
    state.search.results = [];
    state.search.loading = false;
    state.search.error = null;
    renderSearchResults();
    return;
  }
  const instant = fuzzyFilterAndRank(getSearchPool(), q);
  state.search.results = instant;
  state.search.loading = instant.length === 0;
  state.search.error = null;
  renderSearchResults();

  if (!getGatewayConfig().url) return;
  state.search.timer = setTimeout(async () => {
    try {
      const remote = await searchTitles(q, { type: state.search.filter });
      indexSubjects(remote);
      const merged = [...remote, ...instant].filter((it, idx, arr) => arr.findIndex((x) => x.subjectId === it.subjectId) === idx);
      state.search.results = fuzzyFilterAndRank(merged, q);
    } catch (err) {
      state.search.error = err.message;
    } finally {
      state.search.loading = false;
      if (state.tab === "search") renderSearchResults();
    }
  }, 260);
}

function renderSearchResults() {
  const col = $("#search-results-col");
  if (!col) return;
  const q = state.search.query.trim();
  const list = q ? state.search.results : getSearchPool();
  const head = q ? `Results for "${esc(q)}"` : "Popular & Recommended";

  let body = "";
  if (state.search.loading && !list.length) {
    body = `<div class="center-state"><div class="spinner"></div></div>`;
  } else if (!getGatewayConfig().url && !list.length) {
    body = `<div class="center-state"><div class="state-card"><h2>Gateway Not Connected</h2><p>Connect your <code>screenplay-gateway</code> to search live titles.</p><button type="button" class="hero-btn is-primary" id="search-cfg-btn">Configure Gateway</button></div></div>`;
  } else if (!list.length) {
    body = `<div class="center-state"><p style="color:var(--slate)">${state.search.error ? esc(state.search.error) : q ? `No titles matched "${esc(q)}"` : "Loading recommendations…"}</p></div>`;
  } else {
    body = `<div class="poster-grid">${list.map((it) => posterCardHtml(it)).join("")}</div>`;
  }

  col.innerHTML = `
    <div class="search-results-head">
      <h2>${head}</h2>
      ${list.length ? `<span>${list.length} titles</span>` : ""}
    </div>
    ${body}`;

  const cfgBtn = $("#search-cfg-btn", col);
  if (cfgBtn) cfgBtn.onclick = openSettingsDialog;
  bindCommonCardEvents(col);
}

// ── Library View (My List & Vault) ────────────────────────────────────────
function renderLibraryView() {
  const root = $("#view-library");
  const continueItems = getWatchHistory().filter(shouldShowInContinueWatching);
  const watchlist = getWatchlist();
  indexSubjects(watchlist);

  if (!continueItems.length && !watchlist.length) {
    root.innerHTML = `
      <div class="center-state">
        <div class="state-card">
          <img src="./assets/logo.png" alt="Screenplay" />
          <h2>Your Vault is Empty</h2>
          <p>Add films to My List or start watching to save your progress right in this browser.</p>
          <button type="button" class="hero-btn is-primary" id="lib-browse-btn">Browse Catalog</button>
        </div>
      </div>`;
    $("#lib-browse-btn").onclick = () => navigateTab("home");
    return;
  }

  let html = `<div class="library-header"><h1>My List &amp; Vault</h1></div><div class="swimlanes">`;
  if (continueItems.length) {
    html += `
      <div class="lane">
        <div class="lane-header"><h2>Continue Watching</h2><span class="lane-badge">${continueItems.length}</span></div>
        <div class="lane-row">${continueItems.map(cwCardHtml).join("")}</div>
      </div>`;
  }
  if (watchlist.length) {
    html += `
      <div class="lane">
        <div class="lane-header"><h2>My List</h2><span class="lane-badge">${watchlist.length}</span></div>
        <div class="lane-row" style="flex-wrap:wrap;overflow:visible">${watchlist.map((it) => posterCardHtml(it)).join("")}</div>
      </div>`;
  }
  html += `</div>`;
  root.innerHTML = html;
  bindCommonCardEvents(root);
}

// ── Detail View ───────────────────────────────────────────────────────────
async function openDetail(subjectId) {
  if (state.tab !== "detail") state.prevTab = state.tab;
  state.tab = "detail";
  setActiveView("view-detail");
  window.scrollTo({ top: 0, behavior: "instant" });

  const initial = state.catalogMap.get(String(subjectId)) || { subjectId: String(subjectId), title: "Loading…", coverUrl: "", backdropUrl: "", subjectType: 1 };
  state.detail = { subject: initial, seasons: [], selectedSeasonIdx: 0 };
  renderDetailView();

  try {
    const detail = await getTitleDetail(subjectId);
    if (detail) {
      indexSubjects([detail]);
      state.detail.subject = detail;
    }
    if (state.detail.subject?.isSeries) {
      const seasons = await getSeasons(subjectId);
      state.detail.seasons = seasons;
      const latest = getLatestProgressForSubject(subjectId);
      if (latest) {
        const idx = seasons.findIndex((s) => s.seasonNumber === latest.season);
        if (idx >= 0) state.detail.selectedSeasonIdx = idx;
      }
    }
    if (state.tab === "detail") renderDetailView();
  } catch (err) {
    showToast(err.message || "Failed to load title details");
  }
}

function renderDetailView() {
  const root = $("#view-detail");
  const item = state.detail.subject;
  if (!item) return;

  const seasons = state.detail.seasons;
  const curSeason = seasons[state.detail.selectedSeasonIdx] || null;
  const latest = getLatestProgressForSubject(item.subjectId);
  const saved = isInWatchlist(item.subjectId);
  const sentiment = getFeedback(item.subjectId);

  const targetSe = item.isSeries ? (latest?.season > 0 ? latest.season : curSeason?.seasonNumber || 1) : 0;
  const targetEp = item.isSeries ? (latest?.episode > 0 ? latest.episode : 1) : 0;
  const playLabel = item.isSeries && latest?.season > 0
    ? `▶ Resume S${latest.season} E${latest.episode}`
    : item.isSeries
      ? `▶ Play S${curSeason?.seasonNumber || 1} E1`
      : latest && latest.positionMs > 5000
        ? "▶ Resume Film"
        : "▶ Play Film";

  const related = getCleanPool()
    .filter((c) => c.subjectId !== item.subjectId && c.isSeries === item.isSeries)
    .slice(0, 12);

  let episodesHtml = "";
  if (item.isSeries && seasons.length) {
    episodesHtml = `
      <div class="episodes-section">
        <div class="episodes-head">
          <h2>Episodes</h2>
          <div class="pill-row">
            ${seasons
              .map(
                (s, idx) =>
                  `<button type="button" class="pill-btn ${idx === state.detail.selectedSeasonIdx ? "is-active" : ""}" data-season-idx="${idx}">Season ${s.seasonNumber}</button>`
              )
              .join("")}
          </div>
        </div>
        <div class="ep-row">
          ${(curSeason?.episodes || [])
            .map(
              (ep) => `
            <button type="button" class="ep-card" data-play-ep="${ep.season}:${ep.episode}">
              ${item.backdropUrl || item.coverUrl ? `<img src="${esc(item.backdropUrl || item.coverUrl)}" alt="" loading="lazy" />` : ""}
              <div class="ep-scrim"></div>
              <span class="ep-badge">E${ep.episode}</span>
              <div class="ep-meta">
                <div class="ep-title">${esc(ep.title || `Episode ${ep.episode}`)}</div>
                ${ep.durationMinutes > 0 ? `<div class="ep-dur">${ep.durationMinutes} min</div>` : ""}
              </div>
            </button>`
            )
            .join("")}
        </div>
      </div>`;
  }

  root.innerHTML = `
    <div class="detail-hero">
      ${item.backdropUrl || item.coverUrl ? `<img class="detail-backdrop" src="${esc(item.backdropUrl || item.coverUrl)}" alt="" />` : ""}
      <div class="detail-scrim"></div>
      <div class="detail-inner">
        <button type="button" class="hero-btn" id="detail-back-btn">← Back</button>
        <div class="detail-body">
          ${item.coverUrl || item.backdropUrl ? `<img class="detail-poster" src="${esc(item.coverUrl || item.backdropUrl)}" alt="${esc(item.title)}" />` : ""}
          <div class="detail-info">
            <div class="badge-row">
              <span class="tech-badge is-signal">${item.isSeries ? "TV SERIES" : "MOVIE"}</span>
              ${item.rating ? `<span class="tech-badge is-gold-outline">★ ${esc(item.rating)}</span>` : ""}
              ${item.releaseYear ? `<span class="tech-badge">${esc(item.releaseYear)}</span>` : ""}
              ${item.durationMinutes > 0 ? `<span class="tech-badge">${item.durationMinutes}m</span>` : ""}
              ${seasons.length ? `<span class="tech-badge">${seasons.length} Seasons</span>` : ""}
              <span class="tech-badge">1080P HD</span>
            </div>
            <h1>${esc(item.title)}</h1>
            ${item.genre ? `<div class="detail-genre">${esc(item.genre)}</div>` : ""}
            ${item.description ? `<p class="detail-desc">${esc(item.description)}</p>` : ""}
            <div class="btn-row">
              <button type="button" class="hero-btn is-primary" id="detail-play-btn">${playLabel}</button>
              <button type="button" class="hero-btn ${saved ? "is-success" : ""}" id="detail-list-btn">${saved ? "✓ In My List" : "+ My List"}</button>
              <button type="button" class="hero-btn ${sentiment === 2 ? "is-gold" : ""}" id="detail-love-btn">${sentiment === 2 ? "♥ Loved" : "♡ Love"}</button>
              <button type="button" class="hero-btn" id="detail-dl-btn">↓ Downloads</button>
            </div>
            <div id="detail-dl-area"></div>
          </div>
        </div>
      </div>
    </div>
    ${episodesHtml}
    ${
      related.length
        ? `<div class="swimlanes"><div class="lane"><div class="lane-header"><h2>More Like This</h2></div><div class="lane-row">${related.map((r) => posterCardHtml(r)).join("")}</div></div></div>`
        : ""
    }`;

  $("#detail-back-btn", root).onclick = () => navigateTab(state.prevTab || "home");
  $("#detail-play-btn", root).onclick = () =>
    openPlayer({
      subjectId: item.subjectId,
      title: item.title,
      coverUrl: item.coverUrl,
      subjectType: item.subjectType,
      season: targetSe,
      episode: targetEp,
    });
  $("#detail-list-btn", root).onclick = (e) => {
    const added = toggleWatchlist(item);
    e.currentTarget.classList.toggle("is-success", added);
    e.currentTarget.textContent = added ? "✓ In My List" : "+ My List";
  };
  $("#detail-love-btn", root).onclick = (e) => {
    const next = toggleFeedback(item.subjectId, 2);
    e.currentTarget.classList.toggle("is-gold", next === 2);
    e.currentTarget.textContent = next === 2 ? "♥ Loved" : "♡ Love";
  };
  $("#detail-dl-btn", root).onclick = async () => {
    const area = $("#detail-dl-area", root);
    area.innerHTML = `<div class="detail-notice">Fetching unlocked download links…</div>`;
    try {
      const resources = await getDownloadResources(item.subjectId, targetSe, targetEp);
      if (!resources.length) {
        area.innerHTML = `<div class="detail-notice">No downloadable streams found.</div>`;
        return;
      }
      area.innerHTML = `<div class="download-list">${resources
        .map(
          (r) =>
            `<a class="dl-chip" href="${esc(r.proxyUrl)}" target="_blank" rel="noopener">↓ ${esc(r.resolution)}${r.sizeMb ? ` · ${r.sizeMb} MB` : ""}</a>`
        )
        .join("")}</div>`;
    } catch (err) {
      area.innerHTML = `<div class="detail-notice">Error: ${esc(err.message)}</div>`;
    }
  };

  for (const pill of $$("[data-season-idx]", root)) {
    pill.onclick = () => {
      state.detail.selectedSeasonIdx = Number(pill.dataset.seasonIdx);
      renderDetailView();
    };
  }
  for (const epBtn of $$("[data-play-ep]", root)) {
    epBtn.onclick = () => {
      const [se, ep] = epBtn.dataset.playEp.split(":").map(Number);
      openPlayer({
        subjectId: item.subjectId,
        title: item.title,
        coverUrl: item.coverUrl,
        subjectType: item.subjectType,
        season: se,
        episode: ep,
      });
    };
  }
  bindCommonCardEvents(root);
}

// ── Cinema Video Player ───────────────────────────────────────────────────
function getEpisodeNeighbors() {
  const p = state.player;
  const isSeries = p.subjectType === 2 || p.subjectType === 7 || p.season > 0 || p.episode > 0;
  if (!isSeries) return { prev: null, next: null };
  if (p.seasons.length) {
    const sIdx = p.seasons.findIndex((s) => s.seasonNumber === Math.max(1, p.season));
    if (sIdx >= 0) {
      const cur = p.seasons[sIdx];
      const nextIn = cur.episodes.find((e) => e.episode > p.episode);
      const prevIn = [...cur.episodes].reverse().find((e) => e.episode < p.episode);
      const nextSeason = p.seasons[sIdx + 1];
      const prevSeason = p.seasons[sIdx - 1];
      return {
        next: nextIn ? [cur.seasonNumber, nextIn.episode] : nextSeason?.episodes[0] ? [nextSeason.seasonNumber, nextSeason.episodes[0].episode] : null,
        prev: prevIn ? [cur.seasonNumber, prevIn.episode] : prevSeason?.episodes?.length ? [prevSeason.seasonNumber, prevSeason.episodes[prevSeason.episodes.length - 1].episode] : null,
      };
    }
  }
  return {
    prev: p.episode > 1 ? [Math.max(1, p.season), p.episode - 1] : null,
    next: p.episode > 0 ? [Math.max(1, p.season), p.episode + 1] : null,
  };
}

function showPlayerHud() {
  $("#player-hud").classList.remove("is-hidden");
  clearTimeout(state.player.hudTimer);
  const video = $("#video-el");
  if (!video.paused && !state.player.drawerOpen) {
    state.player.hudTimer = setTimeout(() => {
      $("#player-hud").classList.add("is-hidden");
    }, 4500);
  }
}

function updatePlayerChrome() {
  const p = state.player;
  const video = $("#video-el");
  const isSeries = p.subjectType === 2 || p.subjectType === 7 || p.season > 0 || p.episode > 0;
  $("#player-title").textContent = p.title;
  $("#player-subtitle").textContent = isSeries && p.season > 0 ? `Season ${p.season} · Episode ${p.episode}` : "";
  $("#player-episodes-btn").hidden = !isSeries;
  const { prev, next } = getEpisodeNeighbors();
  $("#player-prev-btn").hidden = !prev;
  $("#player-next-btn").hidden = !next;
  const curStream = p.streams[p.selectedStreamIdx];
  $("#player-res-badge").textContent = curStream ? curStream.resolution : "AUTO";
  $("#player-quality-btn").textContent = curStream ? curStream.resolution : "Quality";
  $("#player-speed-btn").textContent = `${video.playbackRate}x`;
  $("#player-aspect-btn").textContent = ASPECT_MODES[p.aspectIdx].label;
  $("#player-play-icon").innerHTML = video.paused
    ? `<path d="M8 5v14l11-7z"/>`
    : `<path d="M6 19h4V5H6v14zm8-14v14h4V5h-4z"/>`;
}

async function openPlayer({ subjectId, title, coverUrl, subjectType = 1, season = 0, episode = 0 }) {
  const p = state.player;
  p.open = true;
  p.subjectId = String(subjectId);
  p.title = title || "Screenplay";
  p.coverUrl = coverUrl || "";
  p.subjectType = subjectType;
  p.season = Number(season) || 0;
  p.episode = Number(episode) || 0;
  p.streams = [];
  p.selectedStreamIdx = 0;
  p.subtitles = [];
  p.failedUrls = new Set();
  p.upNextDismissed = false;
  cancelUpNext();
  closeDrawer();

  $("#player-overlay").hidden = false;
  $("#player-error").hidden = true;
  $("#player-spinner").hidden = false;
  $("#player-spinner-label").textContent = "Resolving encrypted stream…";
  showPlayerHud();
  updatePlayerChrome();

  const isSeries = p.subjectType === 2 || p.subjectType === 7 || p.season > 0 || p.episode > 0;
  if (isSeries) {
    getSeasons(p.subjectId)
      .then((s) => {
        if (state.player.open && state.player.subjectId === String(subjectId)) {
          state.player.seasons = s;
          updatePlayerChrome();
        }
      })
      .catch(() => {});
  }

  try {
    const [streams, subs] = await Promise.all([
      getStreams(p.subjectId, p.season, p.episode),
      getSubtitles(p.subjectId, p.season || 1, p.episode || 1),
    ]);
    if (!p.open) return;
    p.streams = streams;
    p.subtitles = subs;
    if (!streams.length) {
      throw new Error("No playable streams returned by gateway for this episode.");
    }
    const saved = getProgress(p.subjectId, p.season, p.episode);
    const resumeSec = saved && saved.positionMs > 4000 ? saved.positionMs / 1000 : 0;
    loadStreamAt(0, resumeSec);
  } catch (err) {
    $("#player-spinner").hidden = true;
    $("#player-error").hidden = false;
    $("#player-error-msg").textContent = err.message || "Failed to load stream";
  }
}

function loadStreamAt(index, seekSec = 0) {
  const p = state.player;
  const video = $("#video-el");
  const st = p.streams[index];
  if (!st) return;
  p.selectedStreamIdx = index;
  $("#player-error").hidden = true;
  $("#player-spinner").hidden = false;
  $("#player-spinner-label").textContent = `Loading ${st.resolution} stream…`;
  video.src = st.proxyUrl;
  video.load();
  const onReady = () => {
    video.removeEventListener("loadedmetadata", onReady);
    if (seekSec > 0 && video.duration > seekSec + 2) {
      video.currentTime = seekSec;
    }
    video.play().catch(() => {});
  };
  video.addEventListener("loadedmetadata", onReady);
  updatePlayerChrome();
}

function persistCurrentProgress() {
  const p = state.player;
  const video = $("#video-el");
  if (!p.open || !video.currentTime) return;
  saveProgress({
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
  const video = $("#video-el");
  video.pause();
  video.removeAttribute("src");
  for (const tr of $$("track", video)) tr.remove();
  if (state.player.activeSubUrl) {
    URL.revokeObjectURL(state.player.activeSubUrl);
    state.player.activeSubUrl = null;
  }
  state.player.open = false;
  $("#player-overlay").hidden = true;
  if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
  if (state.tab === "library") renderLibraryView();
  else if (["home", "movies", "series"].includes(state.tab)) renderFeedView();
}

function seekBy(deltaSec) {
  const video = $("#video-el");
  if (!video.duration) return;
  video.currentTime = Math.max(0, Math.min(video.duration, video.currentTime + deltaSec));
  const dir = deltaSec >= 0 ? 1 : -1;
  state.player.seekAccum = dir === state.player.seekDir ? state.player.seekAccum + deltaSec : deltaSec;
  state.player.seekDir = dir;
  $("#seek-badge-text").textContent = `${state.player.seekAccum >= 0 ? "+" : ""}${state.player.seekAccum}s  ·  ${fmtTime(video.currentTime)}`;
  $("#player-seek-badge").hidden = false;
  clearTimeout(state.player.seekTimer);
  state.player.seekTimer = setTimeout(() => {
    $("#player-seek-badge").hidden = true;
    state.player.seekAccum = 0;
  }, 950);
  showPlayerHud();
}

function startUpNext(seconds = 10) {
  const { next } = getEpisodeNeighbors();
  if (!next || state.player.upNextDismissed || state.player.upNextTimer) return;
  state.player.upNextCount = seconds;
  $("#up-next-title").textContent = `${state.player.title} · S${next[0]} E${next[1]}`;
  $("#up-next-label").textContent = `UP NEXT IN ${seconds}S`;
  $("#up-next-card").hidden = false;
  state.player.upNextTimer = setInterval(() => {
    state.player.upNextCount -= 1;
    if (state.player.upNextCount <= 0) {
      cancelUpNext();
      switchEpisode(next[0], next[1]);
    } else {
      $("#up-next-label").textContent = `UP NEXT IN ${state.player.upNextCount}S`;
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
  const drawer = $("#player-drawer");
  const title = $("#drawer-title");
  const body = $("#drawer-body");
  drawer.hidden = false;
  clearTimeout(state.player.hudTimer);

  if (kind === "episodes") {
    title.textContent = "Episodes";
    const sIdx = Math.max(0, state.player.seasons.findIndex((s) => s.seasonNumber === state.player.season));
    const cur = state.player.seasons[sIdx];
    const eps = cur?.episodes || [];
    body.innerHTML = eps.length
      ? eps
          .map(
            (e) =>
              `<button type="button" class="drawer-item ${e.season === state.player.season && e.episode === state.player.episode ? "is-active" : ""}" data-dw-ep="${e.season}:${e.episode}"><span><strong>E${e.episode}</strong> · ${esc(e.title)}</span><small>${e.durationMinutes ? `${e.durationMinutes}m` : ""}</small></button>`
          )
          .join("")
      : `<p style="color:var(--slate)">No episode list available.</p>`;
    for (const b of $$("[data-dw-ep]", body)) {
      b.onclick = () => {
        const [se, ep] = b.dataset.dwEp.split(":").map(Number);
        switchEpisode(se, ep);
      };
    }
  } else if (kind === "quality") {
    title.textContent = "Stream Quality";
    body.innerHTML = state.player.streams
      .map(
        (st, i) =>
          `<button type="button" class="drawer-item ${i === state.player.selectedStreamIdx ? "is-active" : ""}" data-dw-q="${i}"><span><strong>${esc(st.resolution)}</strong> · ${esc(st.kind)}</span><small>${st.sizeMb ? `${st.sizeMb} MB` : ""}</small></button>`
      )
      .join("");
    for (const b of $$("[data-dw-q]", body)) {
      b.onclick = () => {
        const pos = $("#video-el").currentTime || 0;
        closeDrawer();
        loadStreamAt(Number(b.dataset.dwQ), pos);
      };
    }
  } else if (kind === "speed") {
    title.textContent = "Playback Speed";
    const cur = $("#video-el").playbackRate;
    body.innerHTML = SPEEDS.map(
      (s) =>
        `<button type="button" class="drawer-item ${Math.abs(s - cur) < 0.01 ? "is-active" : ""}" data-dw-spd="${s}"><span>${s === 1 ? "1.0x (Normal)" : `${s}x`}</span></button>`
    ).join("");
    for (const b of $$("[data-dw-spd]", body)) {
      b.onclick = () => {
        $("#video-el").playbackRate = Number(b.dataset.dwSpd);
        updatePlayerChrome();
        closeDrawer();
      };
    }
  } else if (kind === "subs") {
    title.textContent = "Subtitles";
    body.innerHTML =
      `<button type="button" class="drawer-item" data-dw-sub="off"><span>Off</span></button>` +
      state.player.subtitles
        .map((s, i) => `<button type="button" class="drawer-item" data-dw-sub="${i}"><span>${esc(s.lanName || s.language || `Track ${i + 1}`)}</span><small>SRT→VTT</small></button>`)
        .join("");
    for (const b of $$("[data-dw-sub]", body)) {
      b.onclick = async () => {
        const video = $("#video-el");
        for (const tr of $$("track", video)) tr.remove();
        if (state.player.activeSubUrl) {
          URL.revokeObjectURL(state.player.activeSubUrl);
          state.player.activeSubUrl = null;
        }
        if (b.dataset.dwSub !== "off") {
          const sub = state.player.subtitles[Number(b.dataset.dwSub)];
          try {
            const vttUrl = await loadSubtitleAsVttBlobUrl(sub.url);
            state.player.activeSubUrl = vttUrl;
            const track = document.createElement("track");
            track.kind = "subtitles";
            track.label = sub.lanName || sub.language || "Subtitle";
            track.src = vttUrl;
            track.default = true;
            video.appendChild(track);
            if (video.textTracks[0]) video.textTracks[0].mode = "showing";
            showToast(`Loaded ${track.label} subtitles`);
          } catch (err) {
            showToast(`Subtitle error: ${err.message}`);
          }
        }
        closeDrawer();
      };
    }
  }
}

function closeDrawer() {
  state.player.drawerOpen = null;
  $("#player-drawer").hidden = true;
}

// ── Gateway Settings Dialog ───────────────────────────────────────────────
function openSettingsDialog() {
  const cfg = getGatewayConfig();
  $("#input-gateway-url").value = cfg.url;
  $("#input-api-key").value = cfg.apiKey;
  $("#settings-status").hidden = true;
  $("#settings-dialog").showModal();
}

function bindSettings() {
  const dlg = $("#settings-dialog");
  $("#btn-open-settings").onclick = openSettingsDialog;
  $("#settings-close-btn").onclick = () => dlg.close();
  dlg.addEventListener("click", (e) => {
    if (e.target === dlg) dlg.close();
  });

  for (const pre of $$("[data-preset]", dlg)) {
    pre.onclick = () => {
      $("#input-gateway-url").value = pre.dataset.preset;
    };
  }

  $("#btn-copy-share-link").onclick = async () => {
    const url = $("#input-gateway-url").value.trim();
    if (!url) return showToast("Enter a Gateway URL first");
    const share = `${location.origin}${location.pathname}?gateway=${encodeURIComponent(url)}`;
    try {
      await navigator.clipboard.writeText(share);
      showToast("Share link copied to clipboard");
    } catch {
      showToast(share);
    }
  };

  $("#btn-test-gateway").onclick = async () => {
    const statusEl = $("#settings-status");
    const url = $("#input-gateway-url").value.trim();
    const key = $("#input-api-key").value.trim();
    statusEl.hidden = false;
    statusEl.className = "settings-status";
    statusEl.textContent = "Testing connection…";
    try {
      const res = await checkHealth(url, key);
      statusEl.classList.add("is-ok");
      statusEl.textContent = `✓ Connected (${res.latencyMs}ms) · State: ${res.wrapper_state || "OK"} · Protocol v${res.protocol_version || "?"}`;
      setGatewayDot(true);
    } catch (err) {
      statusEl.classList.add("is-err");
      statusEl.textContent = `✗ ${err.message}`;
      setGatewayDot(false);
    }
  };

  $("#settings-form").addEventListener("submit", (e) => {
    e.preventDefault();
    saveGatewayConfig($("#input-gateway-url").value, $("#input-api-key").value);
    dlg.close();
    state.homeFeed = null;
    loadHomeFeed(true);
    showToast("Gateway settings saved");
  });
}

// ── Player Event Wiring ───────────────────────────────────────────────────
function bindPlayer() {
  const video = $("#video-el");
  const scrubber = $("#player-scrubber");

  $("#player-back-btn").onclick = closePlayer;
  $("#player-err-back-btn").onclick = closePlayer;
  $("#player-retry-btn").onclick = () => openPlayer({ ...state.player });
  $("#player-play-btn").onclick = () => {
    if (video.paused) video.play().catch(() => {});
    else video.pause();
    showPlayerHud();
  };
  $("#player-rew-btn").onclick = () => seekBy(-10);
  $("#player-fwd-btn").onclick = () => seekBy(10);
  $("#player-prev-btn").onclick = () => {
    const { prev } = getEpisodeNeighbors();
    if (prev) switchEpisode(prev[0], prev[1]);
  };
  $("#player-next-btn").onclick = () => {
    const { next } = getEpisodeNeighbors();
    if (next) switchEpisode(next[0], next[1]);
  };
  $("#player-episodes-btn").onclick = () => openDrawer("episodes");
  $("#player-quality-btn").onclick = () => openDrawer("quality");
  $("#player-subs-btn").onclick = () => openDrawer("subs");
  $("#player-speed-btn").onclick = () => openDrawer("speed");
  $("#player-aspect-btn").onclick = () => {
    state.player.aspectIdx = (state.player.aspectIdx + 1) % ASPECT_MODES.length;
    video.className = `video-el ${ASPECT_MODES[state.player.aspectIdx].cls}`;
    updatePlayerChrome();
  };
  $("#player-fs-btn").onclick = () => {
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    else $("#player-overlay").requestFullscreen?.().catch(() => {});
  };
  $("#drawer-close-btn").onclick = closeDrawer;
  $("#up-next-play-btn").onclick = () => {
    const { next } = getEpisodeNeighbors();
    cancelUpNext();
    if (next) switchEpisode(next[0], next[1]);
  };
  $("#up-next-cancel-btn").onclick = () => {
    state.player.upNextDismissed = true;
    cancelUpNext();
  };

  video.addEventListener("click", () => {
    const hud = $("#player-hud");
    if (hud.classList.contains("is-hidden")) showPlayerHud();
    else hud.classList.add("is-hidden");
  });
  $("#player-overlay").addEventListener("mousemove", () => {
    if (state.player.open) showPlayerHud();
  });

  video.addEventListener("playing", () => {
    $("#player-spinner").hidden = true;
    updatePlayerChrome();
    showPlayerHud();
  });
  video.addEventListener("pause", () => {
    updatePlayerChrome();
    persistCurrentProgress();
    showPlayerHud();
  });
  video.addEventListener("waiting", () => {
    $("#player-spinner").hidden = false;
  });
  video.addEventListener("timeupdate", () => {
    const cur = video.currentTime || 0;
    const dur = video.duration || 0;
    $("#player-time-cur").textContent = fmtTime(cur);
    $("#player-time-rem").textContent = `-${fmtTime(Math.max(0, dur - cur))}`;
    if (dur > 0) scrubber.value = String(Math.round((cur / dur) * 1000));
    if (dur > 0 && cur < dur) {
      const end = new Date(Date.now() + (dur - cur) * 1000);
      const badge = $("#player-ends-badge");
      badge.textContent = `Ends at ${end.toLocaleTimeString([], { hour: "numeric", minute: "2-digit" })}`;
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
  video.addEventListener("ended", () => {
    persistCurrentProgress();
    startUpNext(5);
  });
  video.addEventListener("error", () => {
    const curStream = state.player.streams[state.player.selectedStreamIdx];
    if (curStream) state.player.failedUrls.add(curStream.url);
    const nextIdx = state.player.streams.findIndex((s) => !state.player.failedUrls.has(s.url));
    if (nextIdx >= 0) {
      loadStreamAt(nextIdx, video.currentTime || 0);
      return;
    }
    $("#player-spinner").hidden = true;
    $("#player-error").hidden = false;
    $("#player-error-msg").textContent = "Playback failed. Verify your gateway supports Range /proxy/media.";
  });

  scrubber.addEventListener("input", () => {
    if (video.duration) {
      video.currentTime = (Number(scrubber.value) / 1000) * video.duration;
    }
    showPlayerHud();
  });

  document.addEventListener("keydown", (e) => {
    if (!state.player.open) return;
    if (e.target.tagName === "INPUT" && e.target.type !== "range") return;
    if (e.key === "Escape" || e.key === "Backspace") {
      e.preventDefault();
      if (state.player.drawerOpen) closeDrawer();
      else closePlayer();
    } else if (e.key === " ") {
      e.preventDefault();
      if (video.paused) video.play().catch(() => {});
      else video.pause();
    } else if (e.key === "ArrowLeft") {
      e.preventDefault();
      seekBy(-10);
    } else if (e.key === "ArrowRight") {
      e.preventDefault();
      seekBy(10);
    } else if (e.key.toLowerCase() === "f") {
      $("#player-fs-btn").click();
    } else if (e.key.toLowerCase() === "m") {
      video.muted = !video.muted;
      showToast(video.muted ? "Muted" : "Unmuted");
    }
  });
}

// ── Boot ──────────────────────────────────────────────────────────────────
function init() {
  for (const btn of $$("[data-tab]")) {
    btn.addEventListener("click", (e) => {
      e.preventDefault();
      navigateTab(btn.dataset.tab);
    });
  }

  bindSettings();
  bindPlayer();

  // Dismiss cold-launch splash smoothly
  setTimeout(() => {
    const splash = $("#splash");
    splash.classList.add("is-leaving");
    setTimeout(() => splash.remove(), 320);
  }, 850);

  loadHomeFeed();
}

init();
