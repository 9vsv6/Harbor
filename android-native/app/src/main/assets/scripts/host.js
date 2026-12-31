// What the app gives every script it runs in QuickJS: requests, timers, base64 and the call itself.
// QuickJsSession.kt evaluates this first.

// ---- What the app gives the scripts: requests and timers, answered by __hyAnswer ----
var __hyPending = Object.create(null);
var __hySeq = 0;
var __hyResult = null;
var __hyProvider = null;

function __hyAsk(start) {
  return new Promise(function (resolve, reject) {
    var id = String(++__hySeq);
    __hyPending[id] = { resolve: resolve, reject: reject };
    start(id);
  });
}
function __hyAnswer(id, json) {
  var p = __hyPending[id];
  if (!p) return;
  delete __hyPending[id];
  var v = JSON.parse(json);
  if (v && v.error != null) p.reject(new Error(v.error));
  else p.resolve(v);
}
var harbor = {
  register: function (p) { __hyProvider = p; },
  http: function (url, opts) {
    return __hyAsk(function (id) { __hyHttp(id, String(url), JSON.stringify(opts || {})); });
  },
};
var __hyTimers = Object.create(null);
var __hyTimerSeq = 0;
function setTimeout(fn, ms) {
  var t = ++__hyTimerSeq;
  __hyTimers[t] = true;
  __hyAsk(function (id) { __hyWait(id, Math.max(0, Number(ms) || 0)); }).then(function () {
    if (!__hyTimers[t]) return;
    delete __hyTimers[t];
    fn();
  });
  return t;
}
function clearTimeout(t) { delete __hyTimers[t]; }
var console = { log: function () {}, info: function () {}, warn: function () {}, error: function () {}, debug: function () {} };

var __hyB64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
function atob(s) {
  s = String(s).replace(/[\s=]/g, "");
  var out = "", bits = 0, n = 0;
  for (var i = 0; i < s.length; i++) {
    var v = __hyB64.indexOf(s.charAt(i));
    if (v < 0) throw new Error("Invalid base64");
    bits = (bits << 6) | v;
    n += 6;
    if (n >= 8) { n -= 8; out += String.fromCharCode((bits >> n) & 255); }
  }
  return out;
}
function btoa(s) {
  s = String(s);
  var out = "";
  for (var i = 0; i < s.length; i += 3) {
    var a = s.charCodeAt(i), b = s.charCodeAt(i + 1), c = s.charCodeAt(i + 2);
    out += __hyB64.charAt(a >> 2) + __hyB64.charAt(((a & 3) << 4) | (b >> 4)) +
      (i + 1 < s.length ? __hyB64.charAt(((b & 15) << 2) | (c >> 6)) : "=") +
      (i + 2 < s.length ? __hyB64.charAt(c & 63) : "=");
  }
  return out;
}

/** The app reads __hyResult. Half of a character pair can't cross to it as text, so pairs go escaped. */
function __hyDone(o) {
  __hyResult = JSON.stringify(o).replace(/[\ud800-\udfff]/g, function (c) { return "\\u" + c.charCodeAt(0).toString(16); });
}
function __hyCall(method, args) {
  __hyResult = null;
  Promise.resolve().then(function () {
    // Harbor asks for "pages" before "pageUrls": one that is missing has no answer, not an error.
    if (typeof __hyProvider[method] !== "function") return null;
    return __hyProvider[method].apply(__hyProvider, args);
  }).then(
    function (v) { __hyDone({ value: v === undefined ? null : v }); },
    function (e) { __hyDone({ error: String((e && e.message) || e) }); }
  );
}
