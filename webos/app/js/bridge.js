(function () {
  "use strict";
  var SP = (window.Screenplay = window.Screenplay || {});
  var SERVICE_URI = "luna://com.kinobox.screenplay.service/start";
  var FALLBACK_URL = "http://127.0.0.1:18399";
  var activeBridge = null;
  var serviceBaseUrl = FALLBACK_URL;

  function startService(callback) {
    var done = false;
    function finish(ok, url) {
      if (done) return;
      done = true;
      serviceBaseUrl = url || FALLBACK_URL;
      callback(ok, serviceBaseUrl);
    }

    if (typeof window.PalmServiceBridge !== "function") {
      finish(false, FALLBACK_URL);
      return;
    }

    var timer = setTimeout(function () {
      finish(false, FALLBACK_URL);
    }, 6000);

    try {
      activeBridge = new window.PalmServiceBridge();
      activeBridge.onservicecallback = function (raw) {
        clearTimeout(timer);
        try {
          var res = JSON.parse(raw || "{}");
          if (res && res.returnValue && res.baseUrl) {
            finish(true, String(res.baseUrl).replace(/\/+$/, ""));
          } else {
            finish(false, FALLBACK_URL);
          }
        } catch (e) {
          finish(false, FALLBACK_URL);
        }
      };
      activeBridge.call(SERVICE_URI, JSON.stringify({ subscribe: true }));
    } catch (e) {
      clearTimeout(timer);
      finish(false, FALLBACK_URL);
    }
  }

  function getBaseUrl() {
    return serviceBaseUrl;
  }

  function platformBack() {
    try {
      if (window.webOS && typeof window.webOS.platformBack === "function") {
        window.webOS.platformBack();
        return;
      }
    } catch (e) {
      // ignore
    }
    try {
      window.close();
    } catch (e) {
      // ignore
    }
  }

  SP.bridge = {
    startService: startService,
    getBaseUrl: getBaseUrl,
    platformBack: platformBack,
  };
})();
