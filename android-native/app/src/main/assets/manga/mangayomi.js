// Runs Mangayomi's JavaScript extensions, as Harbor PC does. Evaluated after scripts/host.js.

// ---- dom (Harbor PC: src/lib/manga/sources/mangayomi/prelude/dom.ts) ----
var __hyVOID = { area:1, base:1, br:1, col:1, embed:1, hr:1, img:1, input:1, link:1, meta:1, param:1, source:1, track:1, wbr:1 };
var __hyRAW = { script:1, style:1, textarea:1, title:1 };
var __hyENT = { amp:"&", lt:"<", gt:">", quot:"\"", apos:"'", nbsp:" ", "#39":"'" };

function __hyDecode(s) {
  if (s.indexOf("&") < 0) return s;
  return s.replace(/&(#x?[0-9a-fA-F]+|[a-zA-Z][a-zA-Z0-9]*);/g, function (m, e) {
    if (e.charAt(0) === "#") {
      var hex = e.charAt(1) === "x" || e.charAt(1) === "X";
      var code = hex ? parseInt(e.slice(2), 16) : parseInt(e.slice(1), 10);
      return isFinite(code) ? String.fromCharCode(code) : m;
    }
    return __hyENT[e] != null ? __hyENT[e] : m;
  });
}

function __hyIndexCI(hay, needle, from) {
  return hay.toLowerCase().indexOf(needle.toLowerCase(), from);
}

function __hyParseTag(raw) {
  var m = /^([a-zA-Z][a-zA-Z0-9:_-]*)/.exec(raw);
  if (!m) return null;
  var tag = m[1].toLowerCase();
  var rest = raw.slice(m[0].length);
  var attrs = {};
  var re = /([^\s"'>\/=]+)\s*(=\s*("([^"]*)"|'([^']*)'|[^\s"'>]+))?/g;
  var a;
  while ((a = re.exec(rest))) {
    if (!a[1]) continue;
    var name = a[1].toLowerCase();
    var val = "";
    if (a[4] != null) val = a[4];
    else if (a[5] != null) val = a[5];
    else if (a[2]) val = a[2].replace(/^=\s*/, "");
    attrs[name] = __hyDecode(val);
  }
  return { t: tag, a: attrs, c: [] };
}

function __hyPushText(stack, text) {
  if (!text) return;
  var top = stack[stack.length - 1];
  top.c.push({ x: __hyDecode(text) });
}

function __hyCloseTag(stack, tag) {
  for (var j = stack.length - 1; j > 0; j--) {
    if (stack[j].t === tag) { stack.length = j; return; }
  }
}

function __hyParse(html) {
  html = String(html);
  var root = { t: "#root", a: {}, c: [] };
  var stack = [root];
  var i = 0, n = html.length;
  while (i < n) {
    var lt = html.indexOf("<", i);
    if (lt < 0) { __hyPushText(stack, html.slice(i)); break; }
    if (lt > i) __hyPushText(stack, html.slice(i, lt));
    if (html.substr(lt, 4) === "<!--") {
      var ce = html.indexOf("-->", lt + 4);
      i = ce < 0 ? n : ce + 3;
      continue;
    }
    if (html.charAt(lt + 1) === "!" || html.charAt(lt + 1) === "?") {
      var de = html.indexOf(">", lt);
      i = de < 0 ? n : de + 1;
      continue;
    }
    var gt = html.indexOf(">", lt);
    if (gt < 0) { __hyPushText(stack, html.slice(lt)); break; }
    var body = html.slice(lt + 1, gt);
    i = gt + 1;
    if (body.charAt(0) === "/") {
      __hyCloseTag(stack, body.slice(1).trim().toLowerCase());
      continue;
    }
    var selfClose = body.charAt(body.length - 1) === "/";
    if (selfClose) body = body.slice(0, -1);
    var node = __hyParseTag(body);
    if (!node) continue;
    node.p = stack[stack.length - 1];
    stack[stack.length - 1].c.push(node);
    if (__hyVOID[node.t] || selfClose) continue;
    if (__hyRAW[node.t]) {
      var closer = "</" + node.t;
      var idx = __hyIndexCI(html, closer, i);
      var inner = html.slice(i, idx < 0 ? n : idx);
      if (inner) node.c.push({ x: inner });
      if (idx < 0) { i = n; }
      else { var g2 = html.indexOf(">", idx); i = g2 < 0 ? n : g2 + 1; }
      continue;
    }
    stack.push(node);
  }
  return root;
}

function __hyIsEl(node) { return node != null && typeof node === "object" && typeof node.t === "string"; }
function __hyKids(node) { return __hyIsEl(node) && Array.isArray(node.c) ? node.c : []; }

function __hyClassList(node) {
  var cls = node.a && node.a["class"];
  if (!cls) return [];
  return String(cls).split(/\s+/).filter(Boolean);
}

function __hyText(node) {
  if (!__hyIsEl(node)) return typeof node.x === "string" ? node.x : "";
  var kids = __hyKids(node), s = "";
  for (var i = 0; i < kids.length; i++) s += __hyText(kids[i]);
  return s;
}

function __hyDesc(node, out) {
  var kids = __hyKids(node);
  for (var i = 0; i < kids.length; i++) {
    var k = kids[i];
    if (__hyIsEl(k)) { out.push(k); __hyDesc(k, out); }
  }
  return out;
}

function __hyElKids(node) {
  var kids = __hyKids(node), out = [];
  for (var i = 0; i < kids.length; i++) if (__hyIsEl(kids[i])) out.push(kids[i]);
  return out;
}

function __hyParseAttr(inner) {
  inner = String(inner).trim();
  var ci = false;
  var fm = /^([\s\S]*\S)\s+[iI]$/.exec(inner);
  if (fm && /[=~^$*|]/.test(fm[1])) { inner = fm[1]; ci = true; }
  var ops = ["*=", "^=", "$=", "~=", "|=", "="];
  for (var k = 0; k < ops.length; k++) {
    var op = ops[k], idx = inner.indexOf(op);
    if (idx >= 0) {
      var name = inner.slice(0, idx).trim();
      var val = inner.slice(idx + op.length).trim().replace(/^["']|["']$/g, "");
      return { name: name.toLowerCase(), op: op, value: val, ci: ci };
    }
  }
  return { name: inner.trim().toLowerCase(), op: null, value: null, ci: ci };
}

function __hyCompound(sel) {
  var out = { tag: null, id: null, classes: [], attrs: [] };
  var i = 0, word = /[A-Za-z0-9_-]/;
  while (i < sel.length) {
    var ch = sel.charAt(i);
    if (ch === "*") { i++; continue; }
    if (ch === "#") {
      i++; var id = "";
      while (i < sel.length && word.test(sel.charAt(i))) id += sel.charAt(i++);
      if (id) out.id = id;
      continue;
    }
    if (ch === ".") {
      i++; var cl = "";
      while (i < sel.length && word.test(sel.charAt(i))) cl += sel.charAt(i++);
      if (cl) out.classes.push(cl);
      continue;
    }
    if (ch === "[") {
      var end = sel.indexOf("]", i);
      if (end < 0) break;
      out.attrs.push(__hyParseAttr(sel.slice(i + 1, end)));
      i = end + 1;
      continue;
    }
    if (ch === ":") {
      i++;
      if (sel.charAt(i) === ":") i++;
      var pn = "";
      while (i < sel.length && word.test(sel.charAt(i))) pn += sel.charAt(i++);
      var parg = null;
      if (sel.charAt(i) === "(") {
        var pd = 1; i++; var ps = i;
        while (i < sel.length && pd > 0) {
          var pc = sel.charAt(i);
          if (pc === "(") pd++;
          else if (pc === ")") pd--;
          if (pd > 0) i++;
        }
        parg = sel.slice(ps, i);
        i++;
      }
      pn = pn.toLowerCase();
      if (pn === "has" && parg != null) (out.has = out.has || []).push(parg);
      else if (pn === "not" && parg != null) (out.not = out.not || []).push(parg);
      else if (pn === "contains" && parg != null) (out.contains = out.contains || []).push(__hyPseudoText(parg));
      else if (pn === "containsown" && parg != null) (out.containsOwn = out.containsOwn || []).push(__hyPseudoText(parg));
      else if ((pn === "matches" || pn === "matchesown") && parg != null) (out.matches = out.matches || []).push(parg);
      else if (pn === "first-child") __hyPos(out).firstChild = true;
      else if (pn === "last-child") __hyPos(out).lastChild = true;
      else if (pn === "only-child") __hyPos(out).onlyChild = true;
      else if (pn === "empty") __hyPos(out).empty = true;
      else if (pn === "first-of-type") __hyPos(out).firstOfType = true;
      else if (pn === "last-of-type") __hyPos(out).lastOfType = true;
      else if (pn === "nth-child" && parg != null) __hyPos(out).nthChild = parg;
      else if (pn === "nth-last-child" && parg != null) __hyPos(out).nthLastChild = parg;
      else if (pn === "nth-of-type" && parg != null) __hyPos(out).nthOfType = parg;
      else if (pn === "eq" && parg != null) __hyPos(out).eq = parg;
      else if (pn === "gt" && parg != null) __hyPos(out).gt = parg;
      else if (pn === "lt" && parg != null) __hyPos(out).lt = parg;
      continue;
    }
    if (word.test(ch)) {
      var t = "";
      while (i < sel.length && word.test(sel.charAt(i))) t += sel.charAt(i++);
      out.tag = t.toLowerCase();
      continue;
    }
    i++;
  }
  return out;
}

function __hySibs(node, adjacentOnly) {
  var parent = node.p;
  if (!parent) return [];
  var kids = __hyElKids(parent);
  var idx = kids.indexOf(node);
  if (idx < 0) return [];
  return adjacentOnly ? (idx + 1 < kids.length ? [kids[idx + 1]] : []) : kids.slice(idx + 1);
}

function __hySibEl(node, dir) {
  var parent = node.p;
  if (!parent) return null;
  var kids = __hyElKids(parent);
  var idx = kids.indexOf(node);
  if (idx < 0) return null;
  var j = idx + dir;
  return (j >= 0 && j < kids.length) ? kids[j] : null;
}

function __hyOwnText(node) {
  var kids = __hyKids(node), s = "";
  for (var i = 0; i < kids.length; i++) if (!__hyIsEl(kids[i])) s += (kids[i].x || "");
  return s.replace(/\s+/g, " ").trim();
}

function __hyPseudoText(s) {
  s = String(s).trim();
  if (s.length >= 2) {
    var q = s.charAt(0);
    if ((q === '"' || q === "'") && s.charAt(s.length - 1) === q) s = s.slice(1, -1);
  }
  return __hyDecode(s);
}

function __hySafeRe(src) {
  try { return new RegExp(String(src)); } catch (e) { return null; }
}

function __hyInt(v) {
  var n = parseInt(v, 10);
  return isFinite(n) ? n : 0;
}

function __hyNth(expr, pos) {
  expr = String(expr).trim().toLowerCase().replace(/\s+/g, "");
  if (expr === "odd") return (pos % 2) === 1;
  if (expr === "even") return (pos % 2) === 0;
  if (/^[+-]?\d+$/.test(expr)) return pos === parseInt(expr, 10);
  var m = /^([+-]?\d*)n([+-]\d+)?$/.exec(expr);
  if (!m) return false;
  var a = (m[1] === "" || m[1] === "+") ? 1 : (m[1] === "-" ? -1 : parseInt(m[1], 10));
  var b = m[2] ? parseInt(m[2], 10) : 0;
  if (a === 0) return pos === b;
  var k = (pos - b) / a;
  return k >= 0 && k === Math.floor(k);
}

function __hyPos(out) { return out.pos || (out.pos = {}); }

function __hyMatchPos(node, pos) {
  var parent = node.p;
  if (!parent) return false;
  var kids = __hyElKids(parent);
  var idx = kids.indexOf(node);
  if (idx < 0) return false;
  var pos1 = idx + 1;
  if (pos.firstChild && idx !== 0) return false;
  if (pos.lastChild && idx !== kids.length - 1) return false;
  if (pos.onlyChild && kids.length !== 1) return false;
  if (pos.empty) { if (__hyElKids(node).length || __hyText(node).replace(/\s+/g, "") !== "") return false; }
  if (pos.eq != null && idx !== __hyInt(pos.eq)) return false;
  if (pos.gt != null && !(idx > __hyInt(pos.gt))) return false;
  if (pos.lt != null && !(idx < __hyInt(pos.lt))) return false;
  if (pos.nthChild != null && !__hyNth(pos.nthChild, pos1)) return false;
  if (pos.nthLastChild != null && !__hyNth(pos.nthLastChild, kids.length - idx)) return false;
  if (pos.firstOfType || pos.lastOfType || pos.nthOfType != null) {
    var same = [];
    for (var i = 0; i < kids.length; i++) if (kids[i].t === node.t) same.push(kids[i]);
    var ti = same.indexOf(node);
    if (pos.firstOfType && ti !== 0) return false;
    if (pos.lastOfType && ti !== same.length - 1) return false;
    if (pos.nthOfType != null && !__hyNth(pos.nthOfType, ti + 1)) return false;
  }
  return true;
}

function __hyGroup(group) {
  var steps = [], comb = "descendant", buf = "";
  var i = 0, n = group.length, bracket = 0, paren = 0, quote = null;
  function flush() {
    if (buf) { steps.push({ sel: __hyCompound(buf), comb: comb }); comb = "descendant"; buf = ""; }
  }
  while (i < n) {
    var ch = group.charAt(i);
    if (quote) { buf += ch; if (ch === quote) quote = null; i++; continue; }
    if (ch === '"' || ch === "'") { quote = ch; buf += ch; i++; continue; }
    if (ch === "[") { bracket++; buf += ch; i++; continue; }
    if (ch === "]") { if (bracket > 0) bracket--; buf += ch; i++; continue; }
    if (ch === "(") { paren++; buf += ch; i++; continue; }
    if (ch === ")") { if (paren > 0) paren--; buf += ch; i++; continue; }
    if (bracket > 0 || paren > 0) { buf += ch; i++; continue; }
    if (ch === " " || ch === "\t" || ch === "\n" || ch === "\r" || ch === "\f") { flush(); i++; continue; }
    if (ch === ">" || ch === "+" || ch === "~") { flush(); comb = ch === ">" ? "child" : (ch === "+" ? "adjacent" : "sibling"); i++; continue; }
    buf += ch; i++;
  }
  flush();
  return steps;
}

function __hyMatch(node, s) {
  if (!__hyIsEl(node)) return false;
  if (s.tag && s.tag !== "*" && node.t !== s.tag) return false;
  if (s.id && (!node.a || node.a.id !== s.id)) return false;
  if (s.classes.length) {
    var cls = __hyClassList(node);
    for (var i = 0; i < s.classes.length; i++) if (cls.indexOf(s.classes[i]) < 0) return false;
  }
  for (var j = 0; j < s.attrs.length; j++) {
    var a = s.attrs[j];
    var av = node.a ? node.a[a.name] : undefined;
    if (av == null) return false;
    av = String(av);
    if (a.op === null) continue;
    var cav = av, cval = a.value == null ? "" : String(a.value);
    if (a.ci) { cav = av.toLowerCase(); cval = cval.toLowerCase(); }
    if (a.op === "=" && cav !== cval) return false;
    if (a.op === "*=" && cav.indexOf(cval) < 0) return false;
    if (a.op === "^=" && cav.slice(0, cval.length) !== cval) return false;
    if (a.op === "$=" && cav.slice(cav.length - cval.length) !== cval) return false;
    if (a.op === "~=" && cav.split(/\s+/).indexOf(cval) < 0) return false;
    if (a.op === "|=" && cav !== cval && cav.slice(0, cval.length + 1) !== cval + "-") return false;
  }
  if (s.has) {
    for (var h = 0; h < s.has.length; h++) if (!__hyQuery(node, s.has[h], true).length) return false;
  }
  if (s.not) {
    for (var n2 = 0; n2 < s.not.length; n2++) if (__hyMatch(node, __hyCompound(s.not[n2]))) return false;
  }
  if (s.contains) {
    var _ct = __hyText(node).toLowerCase();
    for (var _ci = 0; _ci < s.contains.length; _ci++) if (_ct.indexOf(String(s.contains[_ci]).toLowerCase()) < 0) return false;
  }
  if (s.containsOwn) {
    var _cot = __hyOwnText(node).toLowerCase();
    for (var _oi = 0; _oi < s.containsOwn.length; _oi++) if (_cot.indexOf(String(s.containsOwn[_oi]).toLowerCase()) < 0) return false;
  }
  if (s.matches) {
    var _mt = __hyText(node);
    for (var _mi = 0; _mi < s.matches.length; _mi++) { var _rx = __hySafeRe(s.matches[_mi]); if (_rx && !_rx.test(_mt)) return false; }
  }
  if (s.pos && !__hyMatchPos(node, s.pos)) return false;
  return true;
}

function __hyDedupe(arr) {
  var out = [];
  for (var i = 0; i < arr.length; i++) if (out.indexOf(arr[i]) < 0) out.push(arr[i]);
  return out;
}

function __hySteps(root, steps) {
  var current = [root];
  for (var s = 0; s < steps.length; s++) {
    var step = steps[s], next = [];
    for (var c = 0; c < current.length; c++) {
      var pool = step.comb === "child" ? __hyElKids(current[c])
        : step.comb === "adjacent" ? __hySibs(current[c], true)
        : step.comb === "sibling" ? __hySibs(current[c], false)
        : __hyDesc(current[c], []);
      for (var p = 0; p < pool.length; p++) if (__hyMatch(pool[p], step.sel)) next.push(pool[p]);
    }
    current = __hyDedupe(next);
    if (!current.length) break;
  }
  return current;
}

function __hyQuery(root, selector, first) {
  var groups = String(selector).split(",");
  var results = [];
  for (var g = 0; g < groups.length; g++) {
    var group = groups[g].trim();
    if (!group) continue;
    var steps = __hyGroup(group);
    if (!steps.length) continue;
    var matched = __hySteps(root, steps);
    for (var m = 0; m < matched.length; m++) results.push(matched[m]);
    if (first && results.length) break;
  }
  results = __hyDedupe(results);
  return first ? results.slice(0, 1) : results;
}

// Mangayomi's getHref and getSrc find the first one in the element's HTML: a card gives its link's, and a picture
// that loads later gives its data-src.
function __hyFirstAttr(node, name) {
  var all = [node].concat(__hyDesc(node, []));
  for (var i = 0; i < all.length; i++) {
    for (var key in all[i].a || {}) if (key.slice(-name.length) === name && all[i].a[key]) return String(all[i].a[key]);
  }
  return "";
}

// The HTML of a node again: novels are read from it.
function __hyEscape(text) { return String(text).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;"); }
function __hyInner(node) {
  return __hyKids(node).map(function (k) {
    return __hyIsEl(k) ? __hyOuter(k) : __hyRAW[node.t] ? k.x || "" : __hyEscape(k.x || "");
  }).join("");
}
function __hyOuter(node) {
  if (!node.t || node.t === "#root") return __hyInner(node);
  var open = "<" + node.t;
  for (var key in node.a || {}) open += " " + key + '="' + __hyEscape(node.a[key] == null ? "" : node.a[key]).replace(/"/g, "&quot;") + '"';
  return open + ">" + (__hyVOID[node.t] ? "" : __hyInner(node) + "</" + node.t + ">");
}

function DomElement(node) { this._node = node; }
// Mangayomi never answers null: what isn't on the page is an empty element, and scripts read .text from it unchecked.
function __hyEl(node) { return new DomElement(node || { t: "", a: {}, c: [], p: null }); }
Object.defineProperty(DomElement.prototype, "text", {
  get: function () { return __hyText(this._node).replace(/\s+/g, " ").trim(); },
});
Object.defineProperty(DomElement.prototype, "ownText", {
  get: function () {
    var kids = __hyKids(this._node), s = "";
    for (var i = 0; i < kids.length; i++) if (!__hyIsEl(kids[i])) s += (kids[i].x || "");
    return s.replace(/\s+/g, " ").trim();
  },
});
Object.defineProperty(DomElement.prototype, "innerHtml", {
  get: function () { return __hyInner(this._node); },
});
Object.defineProperty(DomElement.prototype, "outerHtml", {
  get: function () { return __hyOuter(this._node); },
});
Object.defineProperty(DomElement.prototype, "localName", {
  get: function () { return this._node.t; },
});
Object.defineProperty(DomElement.prototype, "getImg", {
  get: function () { return __hyFirstAttr(this._node, "img"); },
});
Object.defineProperty(DomElement.prototype, "className", {
  get: function () { return this.attr("class"); },
});
Object.defineProperty(DomElement.prototype, "getHref", {
  get: function () { return __hyFirstAttr(this._node, "href"); },
});
Object.defineProperty(DomElement.prototype, "getSrc", {
  get: function () { return __hyFirstAttr(this._node, "src"); },
});
Object.defineProperty(DomElement.prototype, "getDataSrc", {
  get: function () { return __hyFirstAttr(this._node, "data-src"); },
});
DomElement.prototype.attr = function (name) {
  var v = this._node.a ? this._node.a[String(name).toLowerCase()] : undefined;
  return v == null ? "" : String(v);
};
DomElement.prototype.attrOrNull = function (name) {
  var v = this._node.a ? this._node.a[String(name).toLowerCase()] : undefined;
  return v == null ? null : String(v);
};
DomElement.prototype.getAttribute = DomElement.prototype.attrOrNull;
DomElement.prototype.hasClass = function (c) { return __hyClassList(this._node).indexOf(String(c)) >= 0; };
DomElement.prototype.selectFirst = function (sel) {
  var r = __hyQuery(this._node, sel, true);
  return __hyEl(r[0]);
};
DomElement.prototype.select = function (sel) {
  return __hyQuery(this._node, sel, false).map(function (n) { return new DomElement(n); });
};
DomElement.prototype.querySelector = DomElement.prototype.selectFirst;
DomElement.prototype.querySelectorAll = DomElement.prototype.select;
DomElement.prototype.getElementsByClassName = function (names) { return this.select("." + String(names).trim().split(/\s+/).join(".")); };
DomElement.prototype.getElementsByTagName = function (name) { return this.select(String(name)); };
DomElement.prototype.hasAttr = function (name) {
  return !!(this._node.a && Object.prototype.hasOwnProperty.call(this._node.a, String(name).toLowerCase()));
};
Object.defineProperty(DomElement.prototype, "tagName", {
  get: function () { return this._node.t; },
});
Object.defineProperty(DomElement.prototype, "id", {
  get: function () { return this.attr("id"); },
});
Object.defineProperty(DomElement.prototype, "val", {
  get: function () { return this.attr("value"); },
});
Object.defineProperty(DomElement.prototype, "children", {
  get: function () { return __hyElKids(this._node).map(function (n) { return new DomElement(n); }); },
});
Object.defineProperty(DomElement.prototype, "nextElementSibling", {
  get: function () { var n = __hySibEl(this._node, 1); return __hyEl(n); },
});
Object.defineProperty(DomElement.prototype, "previousElementSibling", {
  get: function () { var n = __hySibEl(this._node, -1); return __hyEl(n); },
});
Object.defineProperty(DomElement.prototype, "parent", {
  get: function () { var p = this._node.p; return __hyEl(p && __hyIsEl(p) && p.t !== "#root" ? p : null); },
});
Object.defineProperty(DomElement.prototype, "firstElementChild", {
  get: function () { var k = __hyElKids(this._node); return __hyEl(k[0]); },
});
Object.defineProperty(DomElement.prototype, "lastElementChild", {
  get: function () { var k = __hyElKids(this._node); return __hyEl(k[k.length - 1]); },
});
DomElement.prototype.siblingElements = function () {
  var self = this._node, p = self.p, out = [];
  if (!p) return out;
  var kids = __hyElKids(p);
  for (var i = 0; i < kids.length; i++) if (kids[i] !== self) out.push(new DomElement(kids[i]));
  return out;
};

function Document(html) {
  this._root = typeof html === "object" && html && html.t ? html : __hyParse(html);
}
Document.prototype.selectFirst = function (sel) {
  var r = __hyQuery(this._root, sel, true);
  return __hyEl(r[0]);
};
Document.prototype.select = function (sel) {
  return __hyQuery(this._root, sel, false).map(function (n) { return new DomElement(n); });
};
Object.defineProperty(Document.prototype, "text", {
  get: function () { return __hyText(this._root).replace(/\s+/g, " ").trim(); },
});
Document.prototype.querySelector = Document.prototype.selectFirst;
Document.prototype.querySelectorAll = Document.prototype.select;
Document.prototype.getElementsByClassName = DomElement.prototype.getElementsByClassName;
Document.prototype.getElementsByTagName = DomElement.prototype.getElementsByTagName;
Document.prototype.getElementById = function (id) {
  return __hyEl(__hyDesc(this._root, []).filter(function (n) { return n.a && n.a.id === String(id); })[0]);
};
Object.defineProperty(Document.prototype, "outerHtml", {
  get: function () { return __hyOuter(this._root); },
});
Object.defineProperty(Document.prototype, "children", {
  get: function () { return __hyElKids(this._root).map(function (n) { return new DomElement(n); }); },
});
// A page without the tag itself is all body.
Object.defineProperty(Document.prototype, "body", {
  get: function () { return new DomElement(__hyQuery(this._root, "body", true)[0] || this._root); },
});
Object.defineProperty(Document.prototype, "head", {
  get: function () { return this.selectFirst("head"); },
});
Object.defineProperty(Document.prototype, "documentElement", {
  get: function () { return new DomElement(__hyQuery(this._root, "html", true)[0] || this._root); },
});
var DomTree = Document;

// ---- crypto (Harbor PC: src/lib/manga/sources/mangayomi/prelude/crypto.ts) ----
function __hyMd5(input) {
  function rol(x, c) { return (x << c) | (x >>> (32 - c)); }
  function add(a, b) { return (a + b) & 0xffffffff; }
  function toBytes(str) {
    var utf8 = unescape(encodeURIComponent(str)), out = [];
    for (var i = 0; i < utf8.length; i++) out.push(utf8.charCodeAt(i) & 0xff);
    return out;
  }
  var bytes = Array.isArray(input) ? input.slice() : toBytes(String(input));
  var origLen = bytes.length * 8;
  bytes.push(0x80);
  while (bytes.length % 64 !== 56) bytes.push(0);
  var __lenLo = origLen >>> 0, __lenHi = Math.floor(origLen / 4294967296);
  for (var l = 0; l < 4; l++) bytes.push((__lenLo >>> (8 * l)) & 0xff);
  for (var lh = 0; lh < 4; lh++) bytes.push((__lenHi >>> (8 * lh)) & 0xff);
  var S = [7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
    5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
    4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
    6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21];
  var K = [];
  for (var ki = 0; ki < 64; ki++) K[ki] = Math.floor(Math.abs(Math.sin(ki + 1)) * 4294967296) & 0xffffffff;
  var a0 = 0x67452301, b0 = 0xefcdab89, c0 = 0x98badcfe, d0 = 0x10325476;
  for (var off = 0; off < bytes.length; off += 64) {
    var M = [];
    for (var m = 0; m < 16; m++) {
      M[m] = bytes[off + m * 4] | (bytes[off + m * 4 + 1] << 8) |
        (bytes[off + m * 4 + 2] << 16) | (bytes[off + m * 4 + 3] << 24);
    }
    var A = a0, B = b0, C = c0, D = d0;
    for (var t = 0; t < 64; t++) {
      var F, gIdx;
      if (t < 16) { F = (B & C) | (~B & D); gIdx = t; }
      else if (t < 32) { F = (D & B) | (~D & C); gIdx = (5 * t + 1) % 16; }
      else if (t < 48) { F = B ^ C ^ D; gIdx = (3 * t + 5) % 16; }
      else { F = C ^ (B | ~D); gIdx = (7 * t) % 16; }
      F = add(add(add(F, A), K[t]), M[gIdx]);
      A = D; D = C; C = B; B = add(B, rol(F, S[t]));
    }
    a0 = add(a0, A); b0 = add(b0, B); c0 = add(c0, C); d0 = add(d0, D);
  }
  function hex(v) {
    var s = "";
    for (var i = 0; i < 4; i++) s += ("0" + ((v >>> (i * 8)) & 0xff).toString(16)).slice(-2);
    return s;
  }
  return hex(a0) + hex(b0) + hex(c0) + hex(d0);
}

function __hyMd5Bytes(bytes) {
  var hex = __hyMd5(bytes), out = [];
  for (var i = 0; i < hex.length; i += 2) out.push(parseInt(hex.substr(i, 2), 16));
  return out;
}

function __hyEvpKdf(pass, salt, keyLen, ivLen) {
  var passBytes = [], utf8 = unescape(encodeURIComponent(String(pass)));
  for (var i = 0; i < utf8.length; i++) passBytes.push(utf8.charCodeAt(i) & 0xff);
  var derived = [], block = [];
  while (derived.length < keyLen + ivLen) {
    var input = block.concat(passBytes).concat(salt);
    block = __hyMd5Bytes(input);
    derived = derived.concat(block);
  }
  return { key: derived.slice(0, keyLen), iv: derived.slice(keyLen, keyLen + ivLen) };
}

function __hyU8(arr) { return new Uint8Array(arr); }
function __hyB64ToBytes(b64) {
  var bin = atob(String(b64)), out = new Uint8Array(bin.length);
  for (var i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}
function __hyBytesToB64(bytes) {
  var bin = "";
  for (var i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
  return btoa(bin);
}

function cryptoHandler(text, iv, secretKeyString, encrypt) {
  var keyBytes = typeof secretKeyString === "string" ? __hyUtf8Bytes(secretKeyString) : __hyToArr(secretKeyString);
  var ivBytes = typeof iv === "string" ? __hyUtf8Bytes(iv) : __hyToArr(iv);
  if (encrypt) {
    var ct = __hyAesCrypt(true, __hyUtf8Bytes(String(text)), keyBytes, ivBytes, "CBC", "Pkcs7");
    return __hyBytesToB64(ct);
  }
  var pt = __hyAesCrypt(false, __hyB64ToBytes(String(text)), keyBytes, ivBytes, "CBC", "Pkcs7");
  return __hyBytesToUtf8(pt);
}

function decryptAESCryptoJS(encrypted, passphrase) {
  var data = __hyB64ToBytes(encrypted);
  if (String.fromCharCode(data[0], data[1], data[2], data[3], data[4], data[5], data[6], data[7]) !== "Salted__") {
    return Promise.reject(new Error("unsupported ciphertext"));
  }
  var salt = Array.prototype.slice.call(data.slice(8, 16));
  var body = data.slice(16);
  var kdf = __hyEvpKdf(passphrase, salt, 32, 16);
  return crypto.subtle.importKey("raw", __hyU8(kdf.key), { name: "AES-CBC" }, false, ["decrypt"]).then(function (key) {
    return crypto.subtle.decrypt({ name: "AES-CBC", iv: __hyU8(kdf.iv) }, key, body).then(function (buf) {
      return new TextDecoder().decode(buf);
    });
  });
}

function encryptAESCryptoJS(plainText, passphrase) {
  var salt = crypto.getRandomValues(new Uint8Array(8));
  var kdf = __hyEvpKdf(passphrase, Array.prototype.slice.call(salt), 32, 16);
  return crypto.subtle.importKey("raw", __hyU8(kdf.key), { name: "AES-CBC" }, false, ["encrypt"]).then(function (key) {
    return crypto.subtle.encrypt({ name: "AES-CBC", iv: __hyU8(kdf.iv) }, key, new TextEncoder().encode(String(plainText))).then(function (buf) {
      var body = new Uint8Array(buf), head = [83, 97, 108, 116, 101, 100, 95, 95];
      var full = head.concat(Array.prototype.slice.call(salt)).concat(Array.prototype.slice.call(body));
      return __hyBytesToB64(full);
    });
  });
}

function unpackJs(code) {
  var m = /\}\s*\(\s*'(.*?)'\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*'(.*?)'\s*\.split\('\|'\)/s.exec(String(code));
  if (!m) return String(code);
  var payload = m[1], radix = parseInt(m[2], 10), count = parseInt(m[3], 10);
  var dict = m[4].split("|");
  function enc(n) {
    var s = n < radix ? "" : enc(Math.floor(n / radix));
    n = n % radix;
    return s + (n > 35 ? String.fromCharCode(n + 29) : n.toString(36));
  }
  var map = {};
  for (var i = count - 1; i >= 0; i--) { var k = enc(i); map[k] = dict[i] && dict[i].length ? dict[i] : k; }
  return payload.replace(/\b\w+\b/g, function (w) { return map[w] != null ? map[w] : w; })
    .replace(/\\'/g, "'").replace(/\\\\/g, "\\");
}

function deobfuscateJsPassword(inputString) {
  var parts = String(inputString).split(/[^0-9]+/).filter(Boolean), out = "";
  for (var i = 0; i < parts.length; i++) {
    var code = parseInt(parts[i], 10);
    if (isFinite(code) && code > 0) out += String.fromCharCode(code);
  }
  return out;
}

function __hyToArr(x) {
  if (x == null) return [];
  if (Array.isArray(x)) return x.slice();
  if (x instanceof Uint8Array) return Array.prototype.slice.call(x);
  if (x.__hyBytes) return x.__hyBytes.slice();
  if (typeof x === "string") return __hyUtf8Bytes(x);
  if (typeof x.length === "number") return Array.prototype.slice.call(x);
  return [];
}
function __hyUtf8Bytes(str) {
  var u = unescape(encodeURIComponent(String(str))), out = [];
  for (var i = 0; i < u.length; i++) out.push(u.charCodeAt(i) & 0xff);
  return out;
}
function __hyBytesToUtf8(bytes) {
  var a = __hyToArr(bytes), s = "";
  for (var i = 0; i < a.length; i++) s += String.fromCharCode(a[i] & 0xff);
  try { return decodeURIComponent(escape(s)); } catch (e) { return s; }
}
function __hyLatin1Bytes(str) {
  var s = String(str), out = [];
  for (var i = 0; i < s.length; i++) out.push(s.charCodeAt(i) & 0xff);
  return out;
}
function __hyBytesToLatin1(bytes) {
  var a = __hyToArr(bytes), s = "";
  for (var i = 0; i < a.length; i++) s += String.fromCharCode(a[i] & 0xff);
  return s;
}
function __hyBytesToHex(bytes) {
  var a = __hyToArr(bytes), s = "";
  for (var i = 0; i < a.length; i++) { var h = (a[i] & 0xff).toString(16); s += h.length < 2 ? "0" + h : h; }
  return s;
}
function __hyHexToBytes(hex) {
  var s = String(hex).replace(/[^0-9a-fA-F]/g, ""), out = [];
  for (var i = 0; i + 2 <= s.length; i += 2) out.push(parseInt(s.substr(i, 2), 16));
  return out;
}
function __hyB64UrlToBytes(str) {
  var s = String(str).replace(/-/g, "+").replace(/_/g, "/");
  while (s.length % 4) s += "=";
  return Array.prototype.slice.call(__hyB64ToBytes(s));
}
function __hyBytesToB64Url(bytes) {
  return __hyBytesToB64(bytes).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}
function __hyWordsToBytes(words) {
  var out = [];
  for (var i = 0; i < words.length; i++) {
    var w = words[i];
    out.push((w >>> 24) & 0xff, (w >>> 16) & 0xff, (w >>> 8) & 0xff, w & 0xff);
  }
  return out;
}
function __hyWordsToBytesN(words, sigBytes) {
  var all = __hyWordsToBytes(words);
  return all.slice(0, typeof sigBytes === "number" ? sigBytes : all.length);
}
function __hyBytesToWords(bytesIn) {
  var b = __hyToArr(bytesIn), words = [];
  for (var i = 0; i < b.length; i += 4) {
    words.push((((b[i] || 0) << 24) | ((b[i + 1] || 0) << 16) | ((b[i + 2] || 0) << 8) | (b[i + 3] || 0)) >>> 0);
  }
  return words;
}
function __hyRandBytes(n) {
  var out = new Array(n), i;
  if (typeof crypto !== "undefined" && crypto.getRandomValues) {
    var u = new Uint8Array(n); crypto.getRandomValues(u);
    for (i = 0; i < n; i++) out[i] = u[i];
  } else { for (i = 0; i < n; i++) out[i] = Math.floor(Math.random() * 256); }
  return out;
}

var __hyAes = null;
function __hyAesTables() {
  if (__hyAes) return __hyAes;
  var sbox = new Array(256), inv = new Array(256);
  var logt = new Array(256), expt = new Array(256);
  var x = 1, i;
  for (i = 0; i < 255; i++) {
    expt[i] = x; logt[x] = i;
    var xt = (x << 1) ^ ((x & 0x80) ? 0x11b : 0);
    x = (x ^ xt) & 0xff;
  }
  function rotl8(v, n) { return ((v << n) | (v >>> (8 - n))) & 0xff; }
  function inverse(a) { return a === 0 ? 0 : expt[(255 - logt[a]) % 255]; }
  for (i = 0; i < 256; i++) {
    var b = inverse(i);
    var s = (b ^ rotl8(b, 1) ^ rotl8(b, 2) ^ rotl8(b, 3) ^ rotl8(b, 4) ^ 0x63) & 0xff;
    sbox[i] = s; inv[s] = i;
  }
  function mul(a, c) { return (a === 0 || c === 0) ? 0 : expt[(logt[a] + logt[c]) % 255]; }
  __hyAes = { sbox: sbox, inv: inv, mul: mul };
  return __hyAes;
}

var __hyRcon = [0x00, 0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40, 0x80, 0x1b, 0x36, 0x6c, 0xd8, 0xab, 0x4d];
function __hyKeyExpand(key) {
  var sbox = __hyAesTables().sbox;
  var Nk = key.length >>> 2, Nr = Nk + 6, w = [], i;
  for (i = 0; i < Nk; i++) {
    w[i] = ((key[4 * i] << 24) | (key[4 * i + 1] << 16) | (key[4 * i + 2] << 8) | key[4 * i + 3]) >>> 0;
  }
  for (i = Nk; i < 4 * (Nr + 1); i++) {
    var t = w[i - 1];
    if (i % Nk === 0) {
      t = ((t << 8) | (t >>> 24)) >>> 0;
      t = ((sbox[(t >>> 24) & 0xff] << 24) | (sbox[(t >>> 16) & 0xff] << 16) | (sbox[(t >>> 8) & 0xff] << 8) | sbox[t & 0xff]) >>> 0;
      t = (t ^ (__hyRcon[i / Nk] << 24)) >>> 0;
    } else if (Nk > 6 && (i % Nk) === 4) {
      t = ((sbox[(t >>> 24) & 0xff] << 24) | (sbox[(t >>> 16) & 0xff] << 16) | (sbox[(t >>> 8) & 0xff] << 8) | sbox[t & 0xff]) >>> 0;
    }
    w[i] = (w[i - Nk] ^ t) >>> 0;
  }
  return { w: w, Nr: Nr };
}
function __hyAddRK(s, w, round) {
  for (var c = 0; c < 4; c++) {
    var word = w[round * 4 + c];
    s[4 * c] ^= (word >>> 24) & 0xff;
    s[4 * c + 1] ^= (word >>> 16) & 0xff;
    s[4 * c + 2] ^= (word >>> 8) & 0xff;
    s[4 * c + 3] ^= word & 0xff;
  }
}
function __hySub(s, sbox) { for (var i = 0; i < 16; i++) s[i] = sbox[s[i]]; }
function __hyInvSub(s, inv) { for (var i = 0; i < 16; i++) s[i] = inv[s[i]]; }
function __hyShift(s) {
  var t;
  t = s[1]; s[1] = s[5]; s[5] = s[9]; s[9] = s[13]; s[13] = t;
  t = s[2]; s[2] = s[10]; s[10] = t; t = s[6]; s[6] = s[14]; s[14] = t;
  t = s[15]; s[15] = s[11]; s[11] = s[7]; s[7] = s[3]; s[3] = t;
}
function __hyInvShift(s) {
  var t;
  t = s[13]; s[13] = s[9]; s[9] = s[5]; s[5] = s[1]; s[1] = t;
  t = s[2]; s[2] = s[10]; s[10] = t; t = s[6]; s[6] = s[14]; s[14] = t;
  t = s[3]; s[3] = s[7]; s[7] = s[11]; s[11] = s[15]; s[15] = t;
}
function __hyMix(s, mul) {
  for (var c = 0; c < 4; c++) {
    var i = 4 * c, a0 = s[i], a1 = s[i + 1], a2 = s[i + 2], a3 = s[i + 3];
    s[i] = mul(a0, 2) ^ mul(a1, 3) ^ a2 ^ a3;
    s[i + 1] = a0 ^ mul(a1, 2) ^ mul(a2, 3) ^ a3;
    s[i + 2] = a0 ^ a1 ^ mul(a2, 2) ^ mul(a3, 3);
    s[i + 3] = mul(a0, 3) ^ a1 ^ a2 ^ mul(a3, 2);
  }
}
function __hyInvMix(s, mul) {
  for (var c = 0; c < 4; c++) {
    var i = 4 * c, a0 = s[i], a1 = s[i + 1], a2 = s[i + 2], a3 = s[i + 3];
    s[i] = mul(a0, 14) ^ mul(a1, 11) ^ mul(a2, 13) ^ mul(a3, 9);
    s[i + 1] = mul(a0, 9) ^ mul(a1, 14) ^ mul(a2, 11) ^ mul(a3, 13);
    s[i + 2] = mul(a0, 13) ^ mul(a1, 9) ^ mul(a2, 14) ^ mul(a3, 11);
    s[i + 3] = mul(a0, 11) ^ mul(a1, 13) ^ mul(a2, 9) ^ mul(a3, 14);
  }
}
function __hyAesEncBlock(inb, ks) {
  var T = __hyAesTables(), w = ks.w, Nr = ks.Nr, s = inb.slice(0, 16), round;
  __hyAddRK(s, w, 0);
  for (round = 1; round < Nr; round++) { __hySub(s, T.sbox); __hyShift(s); __hyMix(s, T.mul); __hyAddRK(s, w, round); }
  __hySub(s, T.sbox); __hyShift(s); __hyAddRK(s, w, Nr);
  return s;
}
function __hyAesDecBlock(inb, ks) {
  var T = __hyAesTables(), w = ks.w, Nr = ks.Nr, s = inb.slice(0, 16), round;
  __hyAddRK(s, w, Nr);
  for (round = Nr - 1; round >= 1; round--) { __hyInvShift(s); __hyInvSub(s, T.inv); __hyAddRK(s, w, round); __hyInvMix(s, T.mul); }
  __hyInvShift(s); __hyInvSub(s, T.inv); __hyAddRK(s, w, 0);
  return s;
}
function __hyPkcs7Pad(bytes) {
  var pad = 16 - (bytes.length % 16); if (pad === 0) pad = 16;
  var out = bytes.slice();
  for (var i = 0; i < pad; i++) out.push(pad);
  return out;
}
function __hyPkcs7Unpad(bytes) {
  if (!bytes.length) return bytes;
  var pad = bytes[bytes.length - 1];
  if (pad < 1 || pad > 16 || pad > bytes.length) return bytes;
  for (var i = bytes.length - pad; i < bytes.length; i++) if (bytes[i] !== pad) return bytes;
  return bytes.slice(0, bytes.length - pad);
}
function __hyZeroPad(bytes) {
  var out = bytes.slice();
  while (out.length % 16 !== 0) out.push(0);
  return out;
}
function __hyZeroUnpad(bytes) {
  var end = bytes.length;
  while (end > 0 && bytes[end - 1] === 0) end--;
  return bytes.slice(0, end);
}
function __hyAesCrypt(encrypt, dataBytes, keyBytes, ivBytes, mode, pad) {
  var ks = __hyKeyExpand(__hyToArr(keyBytes));
  var data = __hyToArr(dataBytes);
  var iv = ivBytes ? __hyToArr(ivBytes) : [0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0];
  var ecb = mode === "ECB";
  var out = [], i, j, block, prev = iv.slice(0, 16);
  while (prev.length < 16) prev.push(0);
  if (encrypt) {
    var src = pad === "NoPadding" || pad === "ZeroPadding" ? __hyZeroPad(data) : __hyPkcs7Pad(data);
    for (i = 0; i < src.length; i += 16) {
      block = src.slice(i, i + 16);
      if (!ecb) for (j = 0; j < 16; j++) block[j] ^= prev[j];
      var enc = __hyAesEncBlock(block, ks);
      for (j = 0; j < 16; j++) out.push(enc[j]);
      prev = enc;
    }
    return out;
  }
  for (i = 0; i + 16 <= data.length; i += 16) {
    block = data.slice(i, i + 16);
    var dec = __hyAesDecBlock(block, ks);
    if (!ecb) { for (j = 0; j < 16; j++) dec[j] ^= prev[j]; prev = block; }
    for (j = 0; j < 16; j++) out.push(dec[j]);
  }
  if (pad === "NoPadding") return out;
  if (pad === "ZeroPadding") return __hyZeroUnpad(out);
  return __hyPkcs7Unpad(out);
}

function __hySha1Bytes(msgBytes) {
  var bytes = __hyToArr(msgBytes), ml = bytes.length * 8, i;
  bytes.push(0x80);
  while (bytes.length % 64 !== 56) bytes.push(0);
  var hi = Math.floor(ml / 4294967296);
  bytes.push((hi >>> 24) & 0xff, (hi >>> 16) & 0xff, (hi >>> 8) & 0xff, hi & 0xff);
  bytes.push((ml >>> 24) & 0xff, (ml >>> 16) & 0xff, (ml >>> 8) & 0xff, ml & 0xff);
  var h0 = 0x67452301, h1 = 0xEFCDAB89, h2 = 0x98BADCFE, h3 = 0x10325476, h4 = 0xC3D2E1F0;
  var w = new Array(80), off;
  for (off = 0; off < bytes.length; off += 64) {
    for (i = 0; i < 16; i++) w[i] = ((bytes[off + i * 4] << 24) | (bytes[off + i * 4 + 1] << 16) | (bytes[off + i * 4 + 2] << 8) | bytes[off + i * 4 + 3]) >>> 0;
    for (i = 16; i < 80; i++) { var v = w[i - 3] ^ w[i - 8] ^ w[i - 14] ^ w[i - 16]; w[i] = ((v << 1) | (v >>> 31)) >>> 0; }
    var a = h0, b = h1, c = h2, d = h3, e = h4, f, k;
    for (i = 0; i < 80; i++) {
      if (i < 20) { f = (b & c) | ((~b) & d); k = 0x5A827999; }
      else if (i < 40) { f = b ^ c ^ d; k = 0x6ED9EBA1; }
      else if (i < 60) { f = (b & c) | (b & d) | (c & d); k = 0x8F1BBCDC; }
      else { f = b ^ c ^ d; k = 0xCA62C1D6; }
      var tmp = ((((a << 5) | (a >>> 27)) >>> 0) + f + e + k + w[i]) >>> 0;
      e = d; d = c; c = ((b << 30) | (b >>> 2)) >>> 0; b = a; a = tmp;
    }
    h0 = (h0 + a) >>> 0; h1 = (h1 + b) >>> 0; h2 = (h2 + c) >>> 0; h3 = (h3 + d) >>> 0; h4 = (h4 + e) >>> 0;
  }
  return __hyWordsToBytes([h0, h1, h2, h3, h4]);
}
function __hyRor(v, n) { return ((v >>> n) | (v << (32 - n))) >>> 0; }
var __hySha256K = [
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
  0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
  0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
  0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
  0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
  0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
  0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
];
function __hySha256Bytes(msgBytes) {
  var bytes = __hyToArr(msgBytes), ml = bytes.length * 8, i;
  bytes.push(0x80);
  while (bytes.length % 64 !== 56) bytes.push(0);
  var hi = Math.floor(ml / 4294967296);
  bytes.push((hi >>> 24) & 0xff, (hi >>> 16) & 0xff, (hi >>> 8) & 0xff, hi & 0xff);
  bytes.push((ml >>> 24) & 0xff, (ml >>> 16) & 0xff, (ml >>> 8) & 0xff, ml & 0xff);
  var h = [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19];
  var w = new Array(64), K = __hySha256K, off;
  for (off = 0; off < bytes.length; off += 64) {
    for (i = 0; i < 16; i++) w[i] = ((bytes[off + i * 4] << 24) | (bytes[off + i * 4 + 1] << 16) | (bytes[off + i * 4 + 2] << 8) | bytes[off + i * 4 + 3]) >>> 0;
    for (i = 16; i < 64; i++) {
      var s0 = __hyRor(w[i - 15], 7) ^ __hyRor(w[i - 15], 18) ^ (w[i - 15] >>> 3);
      var s1 = __hyRor(w[i - 2], 17) ^ __hyRor(w[i - 2], 19) ^ (w[i - 2] >>> 10);
      w[i] = (((w[i - 16] + s0) >>> 0) + ((w[i - 7] + s1) >>> 0)) >>> 0;
    }
    var a = h[0], b = h[1], c = h[2], d = h[3], e = h[4], f = h[5], g = h[6], hh = h[7];
    for (i = 0; i < 64; i++) {
      var S1 = __hyRor(e, 6) ^ __hyRor(e, 11) ^ __hyRor(e, 25);
      var ch = (e & f) ^ ((~e) & g);
      var t1 = (((hh + S1) >>> 0) + ((ch + K[i]) >>> 0) + w[i]) >>> 0;
      var S0 = __hyRor(a, 2) ^ __hyRor(a, 13) ^ __hyRor(a, 22);
      var maj = (a & b) ^ (a & c) ^ (b & c);
      var t2 = (S0 + maj) >>> 0;
      hh = g; g = f; f = e; e = (d + t1) >>> 0; d = c; c = b; b = a; a = (t1 + t2) >>> 0;
    }
    h[0] = (h[0] + a) >>> 0; h[1] = (h[1] + b) >>> 0; h[2] = (h[2] + c) >>> 0; h[3] = (h[3] + d) >>> 0;
    h[4] = (h[4] + e) >>> 0; h[5] = (h[5] + f) >>> 0; h[6] = (h[6] + g) >>> 0; h[7] = (h[7] + hh) >>> 0;
  }
  return __hyWordsToBytes(h);
}
function __hyHmac(hashBytesFn, blockSize, keyBytes, msgBytes) {
  var key = __hyToArr(keyBytes);
  if (key.length > blockSize) key = hashBytesFn(key);
  while (key.length < blockSize) key.push(0);
  var ipad = [], opad = [], i;
  for (i = 0; i < blockSize; i++) { ipad.push(key[i] ^ 0x36); opad.push(key[i] ^ 0x5c); }
  var inner = hashBytesFn(ipad.concat(__hyToArr(msgBytes)));
  return hashBytesFn(opad.concat(inner));
}

function __hyMsgBytes(m) {
  if (m == null) return [];
  if (typeof m === "string") return __hyUtf8Bytes(m);
  if (m.__hyBytes) return m.__hyBytes.slice();
  if (m.words && typeof m.sigBytes === "number") return __hyWordsToBytesN(m.words, m.sigBytes);
  return __hyToArr(m);
}
function __hyWAtoBytes(x) {
  if (x == null) return [];
  if (x.__hyBytes) return x.__hyBytes.slice();
  if (x.ciphertext) return __hyWAtoBytes(x.ciphertext);
  if (x.words && typeof x.sigBytes === "number") return __hyWordsToBytesN(x.words, x.sigBytes);
  if (x instanceof Uint8Array) return Array.prototype.slice.call(x);
  if (Array.isArray(x)) return x.slice();
  if (typeof x === "string") return __hyUtf8Bytes(x);
  return __hyToArr(x);
}
function __hyCipherInputBytes(message) {
  if (message == null) return [];
  if (message.ciphertext) return __hyWAtoBytes(message.ciphertext);
  if (message.__hyBytes) return message.__hyBytes.slice();
  if (message.words && typeof message.sigBytes === "number") return __hyWordsToBytesN(message.words, message.sigBytes);
  if (typeof message === "string") return Array.prototype.slice.call(__hyB64ToBytes(message));
  return __hyToArr(message);
}
function __hyIsSalted(b) {
  return b.length >= 8 && b[0] === 0x53 && b[1] === 0x61 && b[2] === 0x6c && b[3] === 0x74 && b[4] === 0x65 && b[5] === 0x64 && b[6] === 0x5f && b[7] === 0x5f;
}
function __hyWA(bytesIn) {
  var bytes = __hyToArr(bytesIn);
  var wa = { __hyBytes: bytes, sigBytes: bytes.length, words: __hyBytesToWords(bytes) };
  wa.toString = function (enc) {
    if (enc && enc.stringify) return enc.stringify(this);
    return __hyBytesToHex(this.__hyBytes);
  };
  wa.concat = function (other) {
    this.__hyBytes = this.__hyBytes.concat(__hyWAtoBytes(other));
    this.sigBytes = this.__hyBytes.length;
    this.words = __hyBytesToWords(this.__hyBytes);
    return this;
  };
  wa.clone = function () { return __hyWA(this.__hyBytes.slice()); };
  return wa;
}
function __hyWACreate(a, sig) {
  if (a == null) return __hyWA([]);
  if (a instanceof Uint8Array) return __hyWA(Array.prototype.slice.call(a));
  if (typeof ArrayBuffer !== "undefined" && a instanceof ArrayBuffer) return __hyWA(Array.prototype.slice.call(new Uint8Array(a)));
  if (a.__hyBytes) return __hyWA(a.__hyBytes.slice());
  if (Array.isArray(a)) {
    var sb = typeof sig === "number" ? sig : a.length * 4;
    return __hyWA(__hyWordsToBytesN(a, sb));
  }
  return __hyWA(__hyToArr(a));
}
function __hyCipherParams(ctBytes, salt) {
  var cp = { ciphertext: __hyWA(ctBytes), salt: salt ? __hyWA(salt) : undefined };
  cp.toString = function () {
    var ct = __hyWAtoBytes(this.ciphertext);
    if (this.salt) {
      var full = [0x53, 0x61, 0x6c, 0x74, 0x65, 0x64, 0x5f, 0x5f].concat(__hyWAtoBytes(this.salt)).concat(ct);
      return __hyBytesToB64(full);
    }
    return __hyBytesToB64(ct);
  };
  return cp;
}
function __hyCryptoJsCipher(encrypt, message, key, cfg) {
  cfg = cfg || {};
  var mode = cfg.mode && cfg.mode.__hyMode ? cfg.mode.__hyMode : "CBC";
  var pad = cfg.padding && cfg.padding.__hyPad ? cfg.padding.__hyPad : "Pkcs7";
  if (typeof key === "string") {
    if (encrypt) {
      var salt = __hyRandBytes(8);
      var kdf = __hyEvpKdf(key, salt, 32, 16);
      var ct = __hyAesCrypt(true, __hyMsgBytes(message), kdf.key, kdf.iv, "CBC", pad);
      return __hyCipherParams(ct, salt);
    }
    var data = __hyCipherInputBytes(message), csalt = null, body = data;
    if (message && message.salt) { csalt = __hyWAtoBytes(message.salt); }
    else if (__hyIsSalted(data)) { csalt = data.slice(8, 16); body = data.slice(16); }
    var kdf2 = __hyEvpKdf(key, csalt || [], 32, 16);
    return __hyWA(__hyAesCrypt(false, body, kdf2.key, kdf2.iv, "CBC", pad));
  }
  var keyBytes = __hyWAtoBytes(key);
  var ivBytes = cfg.iv ? __hyWAtoBytes(cfg.iv) : null;
  if (encrypt) {
    return __hyCipherParams(__hyAesCrypt(true, __hyMsgBytes(message), keyBytes, ivBytes, mode, pad), null);
  }
  return __hyWA(__hyAesCrypt(false, __hyCipherInputBytes(message), keyBytes, ivBytes, mode, pad));
}

var __hyEncHex = { parse: function (str) { return __hyWA(__hyHexToBytes(str)); }, stringify: function (wa) { return __hyBytesToHex(__hyWAtoBytes(wa)); } };
var __hyEncUtf8 = { parse: function (str) { return __hyWA(__hyUtf8Bytes(str)); }, stringify: function (wa) { return __hyBytesToUtf8(__hyWAtoBytes(wa)); } };
var __hyEncLatin1 = { parse: function (str) { return __hyWA(__hyLatin1Bytes(str)); }, stringify: function (wa) { return __hyBytesToLatin1(__hyWAtoBytes(wa)); } };
var __hyEncB64 = { parse: function (str) { return __hyWA(Array.prototype.slice.call(__hyB64ToBytes(str))); }, stringify: function (wa) { return __hyBytesToB64(__hyWAtoBytes(wa)); } };
var __hyEncB64url = { parse: function (str) { return __hyWA(__hyB64UrlToBytes(str)); }, stringify: function (wa) { return __hyBytesToB64Url(__hyWAtoBytes(wa)); } };

var CryptoJS = {
  lib: {
    WordArray: { create: function (a, sig) { return __hyWACreate(a, sig); } },
    CipherParams: { create: function (o) { o = o || {}; return __hyCipherParams(__hyWAtoBytes(o.ciphertext || []), o.salt ? __hyWAtoBytes(o.salt) : null); } }
  },
  enc: { Hex: __hyEncHex, Utf8: __hyEncUtf8, Latin1: __hyEncLatin1, Base64: __hyEncB64, Base64url: __hyEncB64url },
  mode: { CBC: { __hyMode: "CBC" }, ECB: { __hyMode: "ECB" } },
  pad: { Pkcs7: { __hyPad: "Pkcs7" }, NoPadding: { __hyPad: "NoPadding" }, ZeroPadding: { __hyPad: "ZeroPadding" } },
  AES: {
    encrypt: function (message, key, cfg) { return __hyCryptoJsCipher(true, message, key, cfg); },
    decrypt: function (ciphertext, key, cfg) { return __hyCryptoJsCipher(false, ciphertext, key, cfg); }
  },
  MD5: function (m) { return __hyWA(__hyMd5Bytes(__hyMsgBytes(m))); },
  SHA1: function (m) { return __hyWA(__hySha1Bytes(__hyMsgBytes(m))); },
  SHA256: function (m) { return __hyWA(__hySha256Bytes(__hyMsgBytes(m))); },
  HmacMD5: function (m, k) { return __hyWA(__hyHmac(__hyMd5Bytes, 64, __hyMsgBytes(k), __hyMsgBytes(m))); },
  HmacSHA1: function (m, k) { return __hyWA(__hyHmac(__hySha1Bytes, 64, __hyMsgBytes(k), __hyMsgBytes(m))); },
  HmacSHA256: function (m, k) { return __hyWA(__hyHmac(__hySha256Bytes, 64, __hyMsgBytes(k), __hyMsgBytes(m))); }
};

function __hySha256Hex(input) { return __hyBytesToHex(__hySha256Bytes(__hyMsgBytes(input))); }
function __hySha1Hex(input) { return __hyBytesToHex(__hySha1Bytes(__hyMsgBytes(input))); }

// ---- runtime (Harbor PC: src/lib/manga/sources/mangayomi/prelude/runtime.ts) ----
function __hyEncodeBody(body, headers) {
  if (body == null) return undefined;
  if (typeof body === "string") return body;
  var ct = "";
  if (headers) for (var h in headers) if (h.toLowerCase() === "content-type") ct = String(headers[h]).toLowerCase();
  if (ct.indexOf("json") >= 0) return JSON.stringify(body);
  if (typeof body === "object") {
    var parts = [];
    for (var k in body) if (Object.prototype.hasOwnProperty.call(body, k)) {
      parts.push(encodeURIComponent(k) + "=" + encodeURIComponent(String(body[k])));
    }
    return parts.join("&");
  }
  return String(body);
}

function __hyReq(method, url, headers, body) {
  var h = headers;
  if (h && typeof h === "object" && h.headers && typeof h.headers === "object") {
    if (body == null && h.body != null) body = h.body;
    if (body == null && h.data != null) body = h.data;
    h = h.headers;
  }
  var opts = { method: method, headers: h || {}, responseType: "text" };
  var enc = __hyEncodeBody(body, h);
  if (enc != null) opts.body = enc;
  return harbor.http(String(url), opts).then(function (res) {
    return {
      body: res.body,
      statusCode: res.status,
      status: res.status,
      hasError: !res.ok,
      headers: res.headers || {},
      request: { url: String(url) },
    };
  });
}

function Client() {}
Client.prototype.get = function (url, headers) { return __hyReq("GET", url, headers, null); };
Client.prototype.head = function (url, headers) { return __hyReq("HEAD", url, headers, null); };
Client.prototype.post = function (url, headers, body) { return __hyReq("POST", url, headers, body); };
Client.prototype.put = function (url, headers, body) { return __hyReq("PUT", url, headers, body); };
Client.prototype.patch = function (url, headers, body) { return __hyReq("PATCH", url, headers, body); };
Client.prototype.delete = function (url, headers, body) { return __hyReq("DELETE", url, headers, body); };
Client.prototype.request = function (opts) {
  opts = opts || {};
  var rbody = opts.body != null ? opts.body : opts.data;
  return __hyReq(opts.method || "GET", opts.url, opts.headers, rbody);
};

function __hyBefore(s, d) { var i = String(s).indexOf(d); return i < 0 ? String(s) : String(s).slice(0, i); }
function __hyAfter(s, d) { var i = String(s).indexOf(d); return i < 0 ? String(s) : String(s).slice(i + d.length); }
function __hyBeforeLast(s, d) { var i = String(s).lastIndexOf(d); return i < 0 ? String(s) : String(s).slice(0, i); }
function __hyAfterLast(s, d) { var i = String(s).lastIndexOf(d); return i < 0 ? String(s) : String(s).slice(i + d.length); }
function __hyBetween(s, a, b) { return __hyBefore(__hyAfter(s, a), b); }

var MBridge = {
  parseHtml: function (html) { return new Document(html); },
  substringBefore: __hyBefore,
  substringAfter: __hyAfter,
  substringBeforeLast: __hyBeforeLast,
  substringAfterLast: __hyAfterLast,
  substringBetween: __hyBetween,
  trim: function (s) { return String(s).trim(); },
};

var __hyPrefStore = Object.create(null);

function __hyPrefDefault(p) {
  var spec = p.listPreference || p.multiSelectListPreference || p.editTextPreference ||
    p.switchPreferenceCompat || p.checkBoxPreference;
  if (!spec) return undefined;
  if (p.listPreference) {
    var ev = spec.entryValues || [];
    var idx = spec.valueIndex != null ? spec.valueIndex : 0;
    if (ev[idx] != null) return ev[idx];
    return spec.value != null ? spec.value : spec.defaultValue;
  }
  if (p.multiSelectListPreference) {
    if (spec.values != null) return spec.values;
    return spec.defaultValue != null ? spec.defaultValue : [];
  }
  return spec.value != null ? spec.value : spec.defaultValue;
}

function __hyInitPrefs(ext) {
  var prefs = [];
  try { prefs = ext && ext.getSourcePreferences ? ext.getSourcePreferences() : []; } catch (e) { prefs = []; }
  if (!Array.isArray(prefs)) return;
  for (var i = 0; i < prefs.length; i++) {
    var p = prefs[i];
    if (!p || !p.key) continue;
    if (__hyPrefStore[p.key] === undefined) __hyPrefStore[p.key] = __hyPrefDefault(p);
  }
}

// The extension's preferences as the fields Harbor's settings window draws.
function __hySettings(ext) {
  var prefs = [];
  try { prefs = ext.getSourcePreferences(); } catch (e) { prefs = []; }
  if (!Array.isArray(prefs)) return [];
  var out = [];
  for (var i = 0; i < prefs.length; i++) {
    var p = prefs[i];
    if (!p || !p.key) continue;
    var spec = p.listPreference || p.multiSelectListPreference || p.editTextPreference || p.switchPreferenceCompat || p.checkBoxPreference;
    if (!spec) continue;
    var field = { key: p.key, label: spec.title || p.key, description: spec.summary || "", defaultValue: __hyPrefDefault(p) };
    field.type = p.listPreference ? "select" : p.multiSelectListPreference ? "multi" : p.editTextPreference ? "text" : "toggle";
    if (p.listPreference || p.multiSelectListPreference) {
      var names = spec.entries || [];
      field.options = (spec.entryValues || []).map(function (v, k) { return { value: String(v), label: String(names[k] != null ? names[k] : v) }; });
    }
    out.push(field);
  }
  return out;
}

function SharedPreferences() {}
SharedPreferences.prototype.get = function (key, def) {
  var v = __hyPrefStore[key];
  return v === undefined || v === null ? (def !== undefined ? def : v) : v;
};
SharedPreferences.prototype.getString = function (key, def) {
  var v = __hyPrefStore[key];
  return v == null ? (def != null ? def : "") : String(v);
};
SharedPreferences.prototype.getInt = function (key, def) {
  var n = parseInt(__hyPrefStore[key]);
  return isNaN(n) ? (def != null ? def : 0) : n;
};
SharedPreferences.prototype.getLong = SharedPreferences.prototype.getInt;
SharedPreferences.prototype.getDouble = function (key, def) {
  var n = parseFloat(__hyPrefStore[key]);
  return isNaN(n) ? (def != null ? def : 0) : n;
};
SharedPreferences.prototype.getBool = function (key, def) {
  var v = __hyPrefStore[key];
  return v == null ? (def != null ? def : false) : (v === true || v === "true");
};
SharedPreferences.prototype.getFloat = SharedPreferences.prototype.getDouble;
SharedPreferences.prototype.getBoolean = SharedPreferences.prototype.getBool;
SharedPreferences.prototype.getStringSet = function (key, def) {
  var v = __hyPrefStore[key];
  return Array.isArray(v) ? v : (def != null ? def : []);
};
SharedPreferences.prototype.getStringList = SharedPreferences.prototype.getStringSet;
SharedPreferences.prototype.set = function (key, value) { __hyPrefStore[key] = value; };
SharedPreferences.prototype.setString = SharedPreferences.prototype.set;
SharedPreferences.prototype.setInt = SharedPreferences.prototype.set;
SharedPreferences.prototype.setLong = SharedPreferences.prototype.set;
SharedPreferences.prototype.setDouble = SharedPreferences.prototype.set;
SharedPreferences.prototype.setBool = SharedPreferences.prototype.set;
SharedPreferences.prototype.setStringSet = SharedPreferences.prototype.set;
SharedPreferences.prototype.setStringList = SharedPreferences.prototype.set;
SharedPreferences.prototype.setFloat = SharedPreferences.prototype.set;
SharedPreferences.prototype.setBoolean = SharedPreferences.prototype.set;

var __HY_IMG_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";

function PageUrl(url, headers) { this.url = String(url); this.headers = headers || {}; }

function MProvider(source) { this.source = source || {}; this.client = new Client(); }
MProvider.prototype.getHeaders = function () {
  var base = "";
  try { base = this.getBaseUrl ? String(this.getBaseUrl() || "") : ""; } catch (e) { base = ""; }
  if (!base && this.source && this.source.baseUrl) base = String(this.source.baseUrl);
  var out = { "User-Agent": __HY_IMG_UA };
  if (/^https?:\/\//i.test(base)) out.Referer = base.replace(/\/+$/, "") + "/";
  return out;
};
MProvider.prototype.getFilterList = function () { return []; };
MProvider.prototype.getSourcePreferences = function () { return []; };
MProvider.prototype.getBaseUrl = function () { return this.source && this.source.baseUrl; };
MProvider.prototype.substringBefore = function (s, d) { return __hyBefore(s, d); };
MProvider.prototype.substringAfter = function (s, d) { return __hyAfter(s, d); };
MProvider.prototype.substringBeforeLast = function (s, d) { return __hyBeforeLast(s, d); };
MProvider.prototype.substringAfterLast = function (s, d) { return __hyAfterLast(s, d); };
MProvider.prototype.substringBetween = function (s, a, b) { return __hyBetween(s, a, b); };
MProvider.prototype.getPreference = function (key, def) {
  var v = __hyPrefStore[key];
  return v === undefined || v === null ? (def !== undefined ? def : v) : v;
};
MProvider.prototype.getPreferenceValue = MProvider.prototype.getPreference;

function __hyStatus(v) {
  if (typeof v === "number") {
    return ["ongoing", "completed", "hiatus", "cancelled", "completed", ""][v] || "";
  }
  return typeof v === "string" ? v.toLowerCase() : undefined;
}

function __hyCover(c) {
  if (c == null) return undefined;
  c = String(c);
  if (!c) return undefined;
  if (c.indexOf("//") === 0) return "https:" + c;
  return c;
}

function __hyItem(o) {
  if (!o || typeof o !== "object") return null;
  var id = o.link || o.url;
  var title = o.name || o.title;
  if (!id || !title) return null;
  var cover = o.imageUrl || o.cover || o.thumbnailUrl || o.coverUrl || o.image;
  return { id: String(id), title: String(title), cover: __hyCover(cover) };
}

function __hyToList(res) {
  var arr = [];
  if (Array.isArray(res)) arr = res;
  else if (res && typeof res === "object") {
    if (Array.isArray(res.list)) arr = res.list;
    else if (Array.isArray(res.manga)) arr = res.manga;
    else if (Array.isArray(res.mangas)) arr = res.mangas;
    else if (Array.isArray(res.mangaList)) arr = res.mangaList;
    else if (Array.isArray(res.results)) arr = res.results;
  }
  var out = [];
  for (var i = 0; i < arr.length; i++) { var m = __hyItem(arr[i]); if (m) out.push(m); }
  return out;
}

// A cover loads as the script's own requests do: some sites refuse any other.
function __hyWithHeaders(list, ext) {
  var headers = __hySourceHeaders(ext);
  for (var i = 0; i < list.length; i++) if (list[i].cover) list[i].headers = headers;
  return list;
}

function __hyChapterNumber(name) {
  var m = /(?:chapter|ch|episode|ep)[\s._-]*([0-9]+(?:\.[0-9]+)?)/i.exec(String(name || ""));
  if (m) return m[1];
  var g = /([0-9]+(?:\.[0-9]+)?)\s*$/.exec(String(name || "").trim());
  return g ? g[1] : null;
}

function __hyToChapters(mmanga, lang) {
  var arr = mmanga && (mmanga.chapters || mmanga.episodes);
  if (!Array.isArray(arr)) return [];
  var out = [];
  for (var i = 0; i < arr.length; i++) {
    var ch = arr[i];
    if (!ch || typeof ch !== "object") continue;
    var cu = ch.url || ch.link;
    if (!cu) continue;
    var cname = ch.name != null ? ch.name : ch.title;
    var grp = ch.scanlator != null ? ch.scanlator : ch.scanlators;
    var when = ch.dateUpload != null ? ch.dateUpload : ch.date;
    out.push({
      id: String(cu),
      chapter: __hyChapterNumber(cname),
      title: cname ? String(cname) : undefined,
      pages: 0,
      language: lang || "en",
      group: grp != null && grp !== "" ? String(grp) : undefined,
      publishAt: when != null ? String(when) : undefined,
    });
  }
  return out;
}

function __hyHeaderMap(src, into) {
  var out = into || {};
  if (!src || typeof src !== "object") return out;
  for (var k in src) {
    if (!Object.prototype.hasOwnProperty.call(src, k)) continue;
    var v = src[k];
    if (typeof v === "string" || typeof v === "number") out[String(k)] = String(v);
  }
  return out;
}

function __hySourceHeaders(ext) {
  var h;
  try {
    h = ext && typeof ext.getHeaders === "function" ? ext.getHeaders(ext.source && ext.source.baseUrl) : null;
  } catch (e) { h = null; }
  return __hyHeaderMap(h);
}

function __hyToPages(res, ext) {
  var arr;
  if (Array.isArray(res)) arr = res;
  else if (res && typeof res === "object") {
    arr = Array.isArray(res.pages) ? res.pages : Array.isArray(res.list) ? res.list : [res];
  } else arr = [];
  var base = __hySourceHeaders(ext);
  var out = [];
  for (var i = 0; i < arr.length; i++) {
    var it = arr[i];
    var u = typeof it === "string" ? it : it && (it.url || it.imageUrl || it.src || it.img || it.image);
    if (!u) continue;
    var headers = __hyHeaderMap(base);
    if (it && typeof it === "object") __hyHeaderMap(it.headers, headers);
    out.push({ url: String(u), headers: headers });
  }
  return out;
}

// The states Mangayomi fills in for filters that name none.
function __hyFilterStates(list) {
  for (var i = 0; i < list.length; i++) {
    var f = list[i];
    if (!f || typeof f !== "object") continue;
    if (Array.isArray(f.state)) { __hyFilterStates(f.state); continue; }
    if (f.state != null) continue;
    var type = String(f.type_name || "");
    if (type === "SelectFilter" || type === "TriState") f.state = 0;
    else if (type === "CheckBox") f.state = false;
    else if (type === "TextFilter") f.state = "";
    else if (type === "SortFilter") f.state = { index: 0, ascending: false };
    else if (type === "GroupFilter") f.state = [];
  }
}

// Without a choice, the extension's filters as they start: Mangayomi always passes them, and scripts index into them.
function __hyFilters(ext, tagId) {
  var fl;
  try { fl = ext.getFilterList(); } catch (e) { return []; }
  if (!Array.isArray(fl)) return [];
  __hyFilterStates(fl);
  var m = /^(\d+):(\d+)$/.exec(String(tagId || ""));
  if (!m) return fl;
  var f = fl[+m[1]], vi = +m[2];
  if (!f) return fl;
  try {
    if (Array.isArray(f.state)) {
      for (var k = 0; k < f.state.length; k++) {
        if (f.state[k] && typeof f.state[k] === "object") f.state[k].state = k === vi;
      }
    } else { f.state = vi; }
  } catch (e2) {}
  return fl;
}

function __hyTags(ext) {
  var fl;
  try { fl = ext.getFilterList(); } catch (e) { return []; }
  if (!Array.isArray(fl)) return [];
  var out = [];
  for (var i = 0; i < fl.length && out.length < 400; i++) {
    var f = fl[i];
    var name = (f && (f.name || f.title)) || "Filter";
    var values = f && (f.values || f.state);
    if (!Array.isArray(values)) continue;
    for (var j = 0; j < values.length; j++) {
      var v = values[j];
      var label = typeof v === "string" ? v : v && (v.name || v.type || v.value);
      if (!label) continue;
      out.push({ id: i + ":" + j, name: String(label), group: String(name) });
    }
  }
  return out;
}

function __hyAdapt(ext, source) {
  __hyInitPrefs(ext);
  if (source && source.userAgent) __HY_IMG_UA = source.userAgent;
  for (var key in (source && source.settings) || {}) __hyPrefStore[key] = source.settings[key];
  var pageSize = source && source.pageSize ? source.pageSize : 48;
  var lang = source && source.lang ? source.lang : "en";
  var cache = Object.create(null);
  function page(offset) { return Math.floor((Number(offset) || 0) / pageSize) + 1; }
  function detailOf(id) {
    if (cache[id]) return Promise.resolve(cache[id]);
    var d = typeof ext.getDetail === "function" ? ext.getDetail(id)
      : typeof ext.getMangaDetail === "function" ? ext.getMangaDetail(id)
      : {};
    return Promise.resolve(d).then(function (r) { cache[id] = r || {}; return cache[id]; });
  }
  var provider = {
    id: String(source.id),
    name: String(source.name),
    popular: function (offset, tagId) {
      var p;
      if (tagId) p = ext.search("", page(offset), __hyFilters(ext, tagId));
      else if (typeof ext.getPopular === "function") p = ext.getPopular(page(offset));
      else if (typeof ext.getLatestUpdates === "function") p = ext.getLatestUpdates(page(offset));
      else p = [];
      return Promise.resolve(p).then(__hyToList).then(function (l) { return __hyWithHeaders(l, ext); });
    },
    search: function (query, offset, tagId) {
      return Promise.resolve(ext.search(String(query || ""), page(offset), __hyFilters(ext, tagId))).then(__hyToList).then(function (l) { return __hyWithHeaders(l, ext); });
    },
    latest: function (offset) {
      var p = typeof ext.getLatestUpdates === "function" ? ext.getLatestUpdates(page(offset)) : [];
      return Promise.resolve(p).then(__hyToList).then(function (l) { return __hyWithHeaders(l, ext); });
    },
    detail: function (id) {
      return detailOf(String(id)).then(function (d) {
        var base = __hyItem({ url: id, name: d.name || d.title, imageUrl: d.imageUrl || d.cover || d.thumbnailUrl });
        // Scripts may leave the name out: the list the title came from has it.
        if (!base) base = { id: String(id), title: "", cover: __hyCover(d.imageUrl || d.cover || d.thumbnailUrl) };
        base.description = d.description ? String(d.description) : undefined;
        var au = d.author != null && d.author !== "" ? d.author : d.artist;
        base.author = au != null && au !== "" ? String(au) : undefined;
        base.status = __hyStatus(d.status);
        if (d.year != null && isFinite(Number(d.year))) base.year = Number(d.year);
        if (d.altTitle) base.altTitle = String(d.altTitle);
        if (d.lastChapter != null && d.lastChapter !== "") base.lastChapter = String(d.lastChapter);
        if (d.contentRating) base.contentRating = String(d.contentRating);
        return __hyWithHeaders([base], ext)[0];
      });
    },
    chapters: function (id) {
      return detailOf(String(id)).then(function (d) { return __hyToChapters(d, lang); });
    },
    pageUrls: function (chapterId) {
      return Promise.resolve(ext.getPageList(String(chapterId))).then(function (r) {
        return __hyToPages(r, ext);
      });
    },
    settings: function () { return __hySettings(ext); },
    // A novel's page holds its details and its chapters: both come from one request.
    novel: function (id) {
      return provider.detail(id).then(function (base) {
        return detailOf(String(id)).then(function (d) {
          var genre = d.genre || d.genres;
          base.genres = Array.isArray(genre) ? genre.map(String) : [];
          return { detail: base, chapters: __hyToChapters(d, lang) };
        });
      });
    },
    content: function (id, name) {
      return Promise.resolve(ext.getHtmlContent(String(name || ""), String(id))).then(function (html) {
        return { html: String(html || ""), base: String(id), headers: __hySourceHeaders(ext) };
      });
    },
  };
  var hasFilters = false;
  try { hasFilters = Array.isArray(ext.getFilterList()) && ext.getFilterList().length > 0; } catch (e) { hasFilters = false; }
  if (hasFilters) provider.tags = function () { return Promise.resolve(__hyTags(ext)); };
  return provider;
}

// ---- Run after the extension's own script ----
function __hyStart(Ext, source) {
  if (!Ext) throw new Error("mangayomi source defines no DefaultExtension class");
  var inst = new Ext(source);
  inst.source = source;
  if (!inst.client) inst.client = new Client();
  harbor.register(__hyAdapt(inst, source));
}
