(function () {
  "use strict";

  var REPO = "Hackedghost64/movie-app";
  var API_URL = "https://api.github.com/repos/" + REPO + "/releases";
  var PAGES_IPK_URL = "./downloads/Screenplay-webOS-TV.ipk";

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

  function formatBytes(bytes) {
    var n = Number(bytes || 0);
    if (!n) return "—";
    if (n >= 1024 * 1024) return (n / (1024 * 1024)).toFixed(1) + " MB";
    if (n >= 1024) return Math.round(n / 1024) + " KB";
    return n + " B";
  }

  function formatDate(iso) {
    if (!iso) return "";
    var d = new Date(iso);
    if (isNaN(d.getTime())) return iso;
    return d.toLocaleDateString(undefined, { year: "numeric", month: "short", day: "numeric" });
  }

  var toastTimer = null;
  function showToast(msg) {
    var el = $("#toast");
    el.textContent = msg;
    el.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () {
      el.hidden = true;
    }, 2200);
  }

  function detectPlatform() {
    var ua = (navigator.userAgent || "").toLowerCase();
    if (ua.indexOf("web0s") !== -1 || ua.indexOf("webos") !== -1 || ua.indexOf("netcast") !== -1) {
      return { id: "webos", label: "LG webOS Smart TV (.ipk)" };
    }
    if (ua.indexOf("android") !== -1) {
      if (ua.indexOf("tv") !== -1 || ua.indexOf("aft") !== -1 || ua.indexOf("bravia") !== -1 || ua.indexOf("shield") !== -1) {
        return { id: "android-tv", label: "Android TV / Google TV (.apk)" };
      }
      return { id: "android-mobile", label: "Android Mobile (.apk)" };
    }
    if (ua.indexOf("linux") !== -1 || ua.indexOf("macintosh") !== -1) {
      return { id: "cli", label: "Terminal CLI or LG webOS IPK" };
    }
    return null;
  }

  function applyPlatformHighlight() {
    var det = detectPlatform();
    if (!det) return;
    var card = $('.dl-card[data-platform="' + det.id + '"]');
    if (card) {
      card.classList.add("is-recommended");
      var badge = $(".rec-badge", card);
      if (badge) badge.hidden = false;
    }
    var hint = $("#detected-hint");
    if (hint) {
      hint.textContent = "Detected device: " + det.label + " highlighted below.";
      hint.hidden = false;
    }
    activateGuideTab(det.id);
  }

  function activateGuideTab(id) {
    var btns = $$(".tab-btn[data-guide]");
    var panels = $$(".guide-panel");
    var matched = false;
    for (var i = 0; i < btns.length; i++) {
      var active = btns[i].getAttribute("data-guide") === id;
      if (active) matched = true;
      btns[i].classList.toggle("is-active", active);
      btns[i].setAttribute("aria-selected", active ? "true" : "false");
    }
    if (!matched) return;
    for (var p = 0; p < panels.length; p++) {
      var isTarget = panels[p].id === "guide-" + id;
      panels[p].hidden = !isTarget;
      panels[p].classList.toggle("is-active", isTarget);
    }
  }

  function findAsset(releases, matcher) {
    for (var i = 0; i < releases.length; i++) {
      var rel = releases[i];
      var assets = rel.assets || [];
      for (var j = 0; j < assets.length; j++) {
        if (matcher(assets[j].name || "")) {
          return { release: rel, asset: assets[j] };
        }
      }
    }
    return null;
  }

  function renderFallbackArchive() {
    var list = $("#releases-list");
    list.innerHTML =
      '<article class="release-card">' +
      '<div class="release-header">' +
      '<div class="release-title-row"><h3>Latest Release</h3><span class="pill pill-signal">Direct Links</span></div>' +
      '<span class="release-date">GitHub API unavailable</span>' +
      "</div>" +
      '<div class="assets-row">' +
      '<a class="asset-pill" href="https://github.com/' + REPO + '/releases/latest/download/Screenplay-Mobile-Release.apk">↓ Screenplay-Mobile-Release.apk</a>' +
      '<a class="asset-pill" href="https://github.com/' + REPO + '/releases/latest/download/Screenplay-TV-Release.apk">↓ Screenplay-TV-Release.apk</a>' +
      '<a class="asset-pill" href="' + PAGES_IPK_URL + '" download="Screenplay-webOS-TV.ipk">↓ Screenplay-webOS-TV.ipk <small>Pages Mirror</small></a>' +
      "</div>" +
      "</article>";
  }

  function renderArchive(releases) {
    var list = $("#releases-list");
    if (!releases || !releases.length) {
      renderFallbackArchive();
      return;
    }

    var html = "";
    for (var i = 0; i < releases.length; i++) {
      var rel = releases[i];
      var assets = rel.assets || [];
      var tag = rel.tag_name || rel.name || "release";
      var isPre = Boolean(rel.prerelease);
      var assetsHtml = "";
      for (var j = 0; j < assets.length; j++) {
        var a = assets[j];
        assetsHtml +=
          '<a class="asset-pill" href="' + esc(a.browser_download_url) + '">' +
          "↓ " + esc(a.name) +
          " <small>" + esc(formatBytes(a.size)) +
          (typeof a.download_count === "number" ? " · " + a.download_count + " dl" : "") +
          "</small></a>";
      }
      if (!assetsHtml) {
        assetsHtml = '<span class="release-date">No binary assets attached</span>';
      }

      var notesHtml = "";
      if (rel.body && String(rel.body).trim()) {
        notesHtml =
          '<details class="release-notes"><summary>Release Notes</summary><pre>' +
          esc(String(rel.body).trim()) +
          "</pre></details>";
      }

      html +=
        '<article class="release-card">' +
        '<div class="release-header">' +
        '<div class="release-title-row">' +
        "<h3>" + esc(rel.name || tag) + "</h3>" +
        '<span class="pill ' + (isPre ? "pill-gold" : "pill-signal") + '">' + esc(tag) + "</span>" +
        (isPre ? '<span class="pill">Pre-release</span>' : i === 0 ? '<span class="pill pill-success">Latest</span>' : "") +
        "</div>" +
        '<span class="release-date">' + esc(formatDate(rel.published_at)) + "</span>" +
        "</div>" +
        '<div class="assets-row">' + assetsHtml + "</div>" +
        notesHtml +
        "</article>";
    }
    list.innerHTML = html;
  }

  function hydrateReleases(releases) {
    var stable = releases.filter(function (r) {
      return !r.prerelease;
    });
    var preferred = stable.length ? stable.concat(releases.filter(function (r) { return r.prerelease; })) : releases;
    if (preferred[0] && preferred[0].tag_name) {
      $("#hero-version").textContent = preferred[0].tag_name;
    }

    var mobileHit = findAsset(preferred, function (n) {
      return /Screenplay-Mobile.*\.apk$/i.test(n);
    });
    if (mobileHit) {
      $("#meta-mobile-name").textContent = mobileHit.asset.name;
      $("#meta-mobile-ver").textContent = mobileHit.release.tag_name;
      $("#meta-mobile-size").textContent = formatBytes(mobileHit.asset.size);
      $("#btn-dl-mobile").href = mobileHit.asset.browser_download_url;
    }

    var tvHit = findAsset(preferred, function (n) {
      return /Screenplay-TV.*\.apk$/i.test(n);
    });
    if (tvHit) {
      $("#meta-tv-name").textContent = tvHit.asset.name;
      $("#meta-tv-ver").textContent = tvHit.release.tag_name;
      $("#meta-tv-size").textContent = formatBytes(tvHit.asset.size);
      $("#btn-dl-tv").href = tvHit.asset.browser_download_url;
    }

    var ipkHit = findAsset(preferred, function (n) {
      return /\.ipk$/i.test(n);
    });
    if (ipkHit) {
      $("#meta-ipk-name").textContent = ipkHit.asset.name;
      $("#meta-ipk-ver").textContent = ipkHit.release.tag_name;
      $("#meta-ipk-size").textContent = formatBytes(ipkHit.asset.size);
      $("#btn-dl-ipk").href = ipkHit.asset.browser_download_url;
    } else {
      // Fall back to the Pages-hosted IPK built directly by deploy-web.yml
      $("#btn-dl-ipk").href = PAGES_IPK_URL;
      fetch(PAGES_IPK_URL, { method: "HEAD" })
        .then(function (r) {
          if (r.ok) {
            var len = r.headers.get("content-length");
            if (len) $("#meta-ipk-size").textContent = formatBytes(len);
          }
        })
        .catch(function () {});
    }

    $("#sync-status").textContent = "Synced live · " + releases.length + " releases";
    renderArchive(releases);
  }

  function bindUi() {
    var tabs = $$(".tab-btn[data-guide]");
    for (var i = 0; i < tabs.length; i++) {
      tabs[i].addEventListener("click", function () {
        activateGuideTab(this.getAttribute("data-guide"));
      });
    }

    var copyBtns = $$("[data-copy-target]");
    for (var c = 0; c < copyBtns.length; c++) {
      copyBtns[c].addEventListener("click", function () {
        var el = document.getElementById(this.getAttribute("data-copy-target"));
        if (!el) return;
        var text = el.textContent;
        if (navigator.clipboard && navigator.clipboard.writeText) {
          navigator.clipboard
            .writeText(text)
            .then(function () {
              showToast("Copied command");
            })
            .catch(function () {
              showToast("Select & copy manually");
            });
        } else {
          showToast("Select & copy manually");
        }
      });
    }
  }

  function loadReleases() {
    fetch(API_URL, { headers: { Accept: "application/vnd.github+json" } })
      .then(function (resp) {
        if (!resp.ok) throw new Error("HTTP " + resp.status);
        return resp.json();
      })
      .then(function (data) {
        if (!Array.isArray(data)) throw new Error("Unexpected response");
        hydrateReleases(data);
      })
      .catch(function () {
        $("#sync-status").textContent = "Showing direct release links";
        renderFallbackArchive();
      });
  }

  bindUi();
  applyPlatformHighlight();
  loadReleases();
})();
