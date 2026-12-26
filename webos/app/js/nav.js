(function () {
  "use strict";
  var SP = (window.Screenplay = window.Screenplay || {});

  var currentEl = null;
  var customKeyHandler = null;

  function isVisible(el) {
    if (!el || el.hidden || el.disabled) return false;
    var node = el;
    while (node && node !== document.body) {
      if (node.hidden) return false;
      node = node.parentElement;
    }
    var r = el.getBoundingClientRect();
    return r.width > 0 && r.height > 0;
  }

  function getScopeRoot() {
    var modal = document.getElementById("cw-modal");
    if (modal && !modal.hidden) return modal;
    var drawer = document.getElementById("player-drawer");
    if (drawer && !drawer.hidden) return drawer;
    var player = document.getElementById("player-overlay");
    if (player && !player.hidden) return player;
    return document.body;
  }

  function getFocusables(root) {
    var scope = root || getScopeRoot();
    var all = scope.querySelectorAll(".focusable");
    var out = [];
    for (var i = 0; i < all.length; i++) {
      if (isVisible(all[i])) out.push(all[i]);
    }
    return out;
  }

  function updateRailExpansion() {
    var rail = document.getElementById("nav-rail");
    if (!rail) return;
    var inRail = currentEl && rail.contains(currentEl);
    if (inRail) rail.classList.add("is-expanded");
    else rail.classList.remove("is-expanded");
  }

  function setFocus(el, shouldScroll) {
    if (!el || !isVisible(el)) return false;
    if (currentEl && currentEl !== el) {
      currentEl.classList.remove("is-focused");
    }
    currentEl = el;
    el.classList.add("is-focused");
    if (typeof el.focus === "function" && document.activeElement !== el) {
      try {
        el.focus();
      } catch (e) {
        // ignore
      }
    }
    if (shouldScroll !== false && typeof el.scrollIntoView === "function") {
      try {
        el.scrollIntoView({ block: "nearest", inline: "nearest" });
      } catch (e) {
        el.scrollIntoView(false);
      }
    }
    updateRailExpansion();
    var ev;
    try {
      ev = new CustomEvent("sp:focus", { bubbles: true });
    } catch (e) {
      ev = document.createEvent("Event");
      ev.initEvent("sp:focus", true, true);
    }
    el.dispatchEvent(ev);
    return true;
  }

  function move(dir) {
    var list = getFocusables();
    if (!list.length) return;
    if (!currentEl || !isVisible(currentEl) || list.indexOf(currentEl) === -1) {
      setFocus(list[0]);
      return;
    }

    var cr = currentEl.getBoundingClientRect();
    var cx = cr.left + cr.width / 2;
    var cy = cr.top + cr.height / 2;
    var best = null;
    var bestScore = Infinity;

    for (var i = 0; i < list.length; i++) {
      var cand = list[i];
      if (cand === currentEl) continue;
      var r = cand.getBoundingClientRect();
      var x = r.left + r.width / 2;
      var y = r.top + r.height / 2;
      var dx = x - cx;
      var dy = y - cy;

      if (dir === "left" && dx >= -4) continue;
      if (dir === "right" && dx <= 4) continue;
      if (dir === "up" && dy >= -4) continue;
      if (dir === "down" && dy <= 4) continue;

      var primary = dir === "left" || dir === "right" ? Math.abs(dx) : Math.abs(dy);
      var cross = dir === "left" || dir === "right" ? Math.abs(dy) : Math.abs(dx);
      var score = primary + cross * 2.4;
      if (score < bestScore) {
        bestScore = score;
        best = cand;
      }
    }

    if (best) setFocus(best);
  }

  function bindPointerHover() {
    document.addEventListener("mouseover", function (e) {
      var target = e.target;
      while (target && target !== document.body) {
        if (target.classList && target.classList.contains("focusable") && isVisible(target)) {
          setFocus(target, false);
          return;
        }
        target = target.parentElement;
      }
    });
  }

  function init(onKeyHandler) {
    customKeyHandler = onKeyHandler;
    bindPointerHover();

    document.addEventListener("keydown", function (e) {
      var kc = e.keyCode || e.which;
      var tag = e.target && e.target.tagName ? e.target.tagName.toUpperCase() : "";
      var isTextInput = tag === "INPUT" && (!e.target.type || e.target.type === "text" || e.target.type === "search");

      if (customKeyHandler && customKeyHandler(kc, e, currentEl, isTextInput)) {
        return;
      }

      if (isTextInput && (kc === 37 || kc === 39 || kc === 8)) {
        return;
      }

      if (kc === 37) {
        e.preventDefault();
        move("left");
      } else if (kc === 38) {
        e.preventDefault();
        move("up");
      } else if (kc === 39) {
        e.preventDefault();
        move("right");
      } else if (kc === 40) {
        e.preventDefault();
        move("down");
      } else if (kc === 13) {
        if (currentEl && isVisible(currentEl) && tag !== "INPUT") {
          e.preventDefault();
          currentEl.click();
        }
      }
    });
  }

  function focusFirst(root) {
    var list = getFocusables(root);
    if (list.length) setFocus(list[0], false);
  }

  SP.nav = {
    init: init,
    setFocus: setFocus,
    focusFirst: focusFirst,
    move: move,
    getCurrent: function () {
      return currentEl;
    },
  };
})();
