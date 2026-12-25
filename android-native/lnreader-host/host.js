// Runs LNReader's plugins in QuickJS. EbookScripts.kt evaluates scripts/host.js, then this, then the plugin.
import "core-js/web/url";
import "core-js/web/url-search-params";
import { gcm } from "@noble/ciphers/aes.js";
import { bytesToUtf8, utf8ToBytes } from "@noble/ciphers/utils.js";
import { load } from "cheerio";
import dayjs from "dayjs";
import { Parser } from "htmlparser2";

// ---- What plugins expect from a browser ----

class Headers {
  constructor(init) {
    this.map = {};
    if (init instanceof Headers) Object.assign(this.map, init.map);
    else if (Array.isArray(init)) init.forEach(([k, v]) => this.set(k, v));
    else for (const k in init || {}) if (init[k] != null) this.set(k, init[k]);
  }
  get(name) { return this.map[String(name).toLowerCase()] ?? null; }
  has(name) { return String(name).toLowerCase() in this.map; }
  set(name, value) { this.map[String(name).toLowerCase()] = String(value); }
  append(name, value) { const had = this.get(name); this.set(name, had == null ? value : `${had}, ${value}`); }
  delete(name) { delete this.map[String(name).toLowerCase()]; }
  forEach(fn) { for (const k in this.map) fn(this.map[k], k, this); }
  entries() { return Object.entries(this.map)[Symbol.iterator](); }
  [Symbol.iterator]() { return this.entries(); }
}

class FormData {
  constructor() { this.parts = []; }
  append(name, value) { this.parts.push([String(name), String(value)]); }
  set(name, value) { this.delete(name); this.append(name, value); }
  delete(name) { this.parts = this.parts.filter((p) => p[0] !== name); }
  get(name) { return this.parts.find((p) => p[0] === name)?.[1] ?? null; }
  has(name) { return this.parts.some((p) => p[0] === name); }
  entries() { return this.parts[Symbol.iterator](); }
  forEach(fn) { this.parts.forEach(([k, v]) => fn(v, k, this)); }
  [Symbol.iterator]() { return this.entries(); }
}

// noble's utf8ToBytes and bytesToUtf8 are made of these two, so these can't be made of them.
class TextEncoder {
  encode(text) {
    const out = [];
    for (const letter of String(text ?? "")) {
      let c = letter.codePointAt(0);
      if (c >= 0xd800 && c <= 0xdfff) c = 0xfffd;
      if (c < 0x80) out.push(c);
      else if (c < 0x800) out.push(0xc0 | (c >> 6), 0x80 | (c & 63));
      else if (c < 0x10000) out.push(0xe0 | (c >> 12), 0x80 | ((c >> 6) & 63), 0x80 | (c & 63));
      else out.push(0xf0 | (c >> 18), 0x80 | ((c >> 12) & 63), 0x80 | ((c >> 6) & 63), 0x80 | (c & 63));
    }
    return Uint8Array.from(out);
  }
}
class TextDecoder {
  decode(input) {
    if (!input) return "";
    const bytes = ArrayBuffer.isView(input) ? new Uint8Array(input.buffer, input.byteOffset, input.byteLength) : new Uint8Array(input);
    const out = [];
    let part = "";
    let i = bytes[0] === 0xef && bytes[1] === 0xbb && bytes[2] === 0xbf ? 3 : 0;
    while (i < bytes.length) {
      const b = bytes[i++];
      const more = b < 0x80 ? 0 : b >= 0xc2 && b < 0xe0 ? 1 : b >= 0xe0 && b < 0xf0 ? 2 : b >= 0xf0 && b < 0xf5 ? 3 : -1;
      let c = more < 0 ? 0xfffd : more === 0 ? b : b & (0x3f >> more);
      for (let k = 0; k < more; k++) {
        if ((bytes[i] & 0xc0) !== 0x80) { c = 0xfffd; break; }
        c = (c << 6) | (bytes[i++] & 63);
      }
      part += String.fromCodePoint(c > 0x10ffff ? 0xfffd : c);
      if (part.length > 4096) { out.push(part); part = ""; }
    }
    return out.join("") + part;
  }
}

class AbortController {
  constructor() {
    const listeners = [];
    this.signal = {
      aborted: false,
      addEventListener: (_, fn) => { listeners.push(fn); },
      removeEventListener: (_, fn) => { const i = listeners.indexOf(fn); if (i >= 0) listeners.splice(i, 1); },
    };
    this.abort = () => {
      if (this.signal.aborted) return;
      this.signal.aborted = true;
      listeners.slice().forEach((fn) => fn({ type: "abort" }));
    };
  }
}

class Response {
  constructor(answer) {
    this.status = answer.status;
    this.ok = answer.ok;
    this.statusText = "";
    this.url = answer.url;
    this.headers = new Headers(answer.headers);
    this.body_ = answer.body;
    this.bytes_ = answer.bytes;
  }
  async text() { return this.body_; }
  async json() { return JSON.parse(this.body_); }
  async arrayBuffer() { return (this.bytes_ ? Uint8Array.from(atob(this.bytes_), (c) => c.charCodeAt(0)) : utf8ToBytes(this.body_)).buffer; }
  clone() { return this; }
}

/** OkHttp writes these itself; a plugin's own would break compression or the connection. */
const OWN = ["accept-encoding", "connection", "host", "content-length"];

async function fetchApi(url, init, charset) {
  const headers = new Headers({ accept: "*/*", "accept-language": "*", "sec-fetch-mode": "cors", "cache-control": "max-age=0" });
  new Headers(init?.headers).forEach((v, k) => headers.set(k, v));
  OWN.forEach((k) => headers.delete(k));
  const options = { method: init?.method || "GET", headers: headers.map, bytes: true, maxMb: 32 };
  let body = init?.body;
  if (body instanceof FormData) {
    const edge = "----HarborForm" + Math.random().toString(36).slice(2);
    body = body.parts.map(([k, v]) => `--${edge}\r\nContent-Disposition: form-data; name="${k}"\r\n\r\n${v}\r\n`).join("") + `--${edge}--\r\n`;
    headers.set("content-type", "multipart/form-data; boundary=" + edge);
  } else if (body instanceof ArrayBuffer || ArrayBuffer.isView(body)) {
    const bytes = body instanceof ArrayBuffer ? new Uint8Array(body) : new Uint8Array(body.buffer, body.byteOffset, body.byteLength);
    options.bodyBase64 = btoa(Array.from(bytes, (b) => String.fromCharCode(b)).join(""));
    body = null;
  } else if (body != null && typeof body !== "string") {
    if (body instanceof URLSearchParams && !headers.has("content-type")) headers.set("content-type", "application/x-www-form-urlencoded;charset=UTF-8");
    body = String(body);
  }
  if (body != null) options.body = body;
  if (charset) options.charset = charset;
  return new Response(await harbor.http(String(url), options));
}

async function fetchText(url, init, charset) {
  try {
    const res = await fetchApi(url, init, charset);
    return res.ok ? await res.text() : "";
  } catch {
    return "";
  }
}

const unsupported = (what) => async () => { throw new Error(`Harbor can't run this plugin: it needs ${what}`); };

Object.assign(globalThis, {
  Headers, FormData, TextEncoder, TextDecoder, AbortController, Response,
  fetch: (url, init) => fetchApi(url, init),
  setInterval: () => 0,
  clearInterval: () => {},
});

// ---- LNReader's own modules (src/plugins/helpers and types) ----

const NovelStatus = {
  Unknown: "Unknown", Ongoing: "Ongoing", Completed: "Completed", Licensed: "Licensed",
  PublishingFinished: "Publishing Finished", Cancelled: "Cancelled", OnHiatus: "On Hiatus", STUB: "STUB", Inactive: "Inactive",
};
const FilterTypes = {
  TextInput: "Text", Picker: "Picker", CheckboxGroup: "Checkbox", Switch: "Switch",
  ExcludableCheckboxGroup: "XCheckbox", MultiText: "MultiText",
};
const PluginError = {
  Captcha: "The site asks for a check that Harbor could not pass.",
  Cloudflare: "Cloudflare is blocking requests. Try again later.",
  RateLimited: "Too many requests (429). Please try again later.",
  NotFound: "Content not found (404), it may have been removed from this source.",
  NovelNotFound: "Novel not found (404), it may have been removed from this source.",
  ChapterNotFound: "Chapter not found (404), it may have been removed from this source.",
  AuthRequired: "This source needs you to sign in on its site.",
  EmptyContent: "No readable content was found.",
  InvalidResponse: "Invalid response from source.",
  NetworkError: "Could not reach the site.",
};
const STATUS = {
  401: PluginError.AuthRequired, 403: PluginError.Cloudflare, 404: PluginError.NotFound,
  429: PluginError.RateLimited, 503: PluginError.Cloudflare,
};
const CHALLENGES = [
  "bot verification", "you are being redirected...", "un instant...", "one moment...", "just a moment...",
  "redirecting...", "attention required! | cloudflare",
];

function createPluginError(code, options) {
  const error = new Error(options?.message || code);
  error.name = "PluginError";
  error.code = code;
  if (options?.status !== undefined) error.status = options.status;
  if (options?.url) error.url = options.url;
  return error;
}
function httpError(status, message, url) {
  const code = STATUS[status] ?? PluginError.NetworkError;
  return createPluginError(code, { status, url, message: message || (STATUS[status] || !status ? code : `Could not reach the site (${status}).`) });
}
function checkResponse(response, options) {
  if (response.ok || (options?.search && response.status === 404)) return response;
  if (response.status === 404 && options?.notFoundCode) {
    throw createPluginError(options.notFoundCode, { status: 404, message: options.message, url: response.url });
  }
  throw httpError(response.status, options?.message, response.url);
}
/** A site's name without www and its ending, so a move from .com to .net is not a challenge. */
function siteName(url) {
  const parts = (/^https?:\/\/([^/?#]+)/i.exec(url)?.[1] || "").toLowerCase().replace(/^www\./, "").split(".");
  if (parts.length > 1) parts.pop();
  return parts.join(".");
}
function isChallengeHtml(html, asked, answered) {
  if (asked && answered && siteName(asked) && siteName(answered) && siteName(asked) !== siteName(answered)) return true;
  const title = (/<title[^>]*>([^<]*)<\/title>/i.exec(html)?.[1] || "").trim().toLowerCase();
  return CHALLENGES.includes(title) || /\bcloudflare\b/.test(title);
}
function assertNoChallenge(html, asked, answered, message) {
  if (isChallengeHtml(html, asked, answered)) throw createPluginError(PluginError.Captcha, { status: 403, message, url: answered || asked });
}
const isPluginError = (e) => e instanceof Error && Object.values(PluginError).includes(e.code);

function isUrlAbsolute(url) {
  return !!url && (url.startsWith("//") || /^[^/.]*:\/\/.*\./.test(url));
}

/** What the plugin keeps between calls: { key: { value, expires } }. The app holds it and hands it back. */
let kept = {};
const storage = {
  get(key, raw) {
    const item = kept[key];
    if (!item) return undefined;
    if (item.expires && Date.now() > item.expires) { delete kept[key]; return undefined; }
    return raw ? item : item.value;
  },
  set(key, value, expires) { kept[key] = { created: new Date(), value, expires: expires instanceof Date ? expires.getTime() : expires }; },
  delete(key) { delete kept[key]; },
  clearAll() { kept = {}; },
  getAllKeys: () => Object.keys(kept),
};

const modules = {
  htmlparser2: { Parser },
  cheerio: { load },
  dayjs,
  urlencode: { encode: (t) => encodeURIComponent(t), decode: (t) => decodeURIComponent(t) },
  "@libs/novelStatus": { NovelStatus },
  "@libs/pluginError": { PluginError, createPluginError, httpError, checkResponse, isChallengeHtml, assertNoChallenge, isPluginError },
  "@libs/fetch": { fetchApi: (url, init) => fetchApi(url, init), fetchText, fetchProto: unsupported("protobuf"), fetchViaWebview: unsupported("a browser window") },
  "@libs/isAbsoluteUrl": { isUrlAbsolute },
  "@libs/filterInputs": { FilterTypes },
  // Plugins fall back to this picture; Harbor draws its own cover instead.
  "@libs/defaultCover": { defaultCover: "" },
  "@libs/aes": { gcm },
  "@libs/utils": { utf8ToBytes, bytesToUtf8 },
  "@libs/storage": { storage, localStorage: { get: () => undefined }, sessionStorage: { get: () => undefined } },
};

// ---- The plugin, as Harbor's own eBook extensions answer ----

const list = (value) => (Array.isArray(value) ? value : []);
const words = (value) => (Array.isArray(value) ? value : String(value || "").split(",")).map((g) => String(g).trim()).filter(Boolean);

function provider(plugin) {
  const site = String(plugin.site || "");
  const address = (path) => { try { return new URL(path, site).href; } catch { return String(path); } };
  // A User-Agent is Harbor's to send; the rest (a Referer, mostly) is what the site's pictures ask for.
  const pictures = () => new Headers(plugin.imageRequestInit?.headers).map;
  const book = (n) => n?.path && n.name
    ? { id: String(n.path), title: String(n.name).trim(), cover: n.cover ? address(n.cover) : undefined, headers: pictures() } : null;
  const books = (found) => list(found).map(book).filter(Boolean);
  const chapter = (c) => c?.path
    ? { id: String(c.path), title: String(c.name || "").trim(), chapter: c.chapterNumber, volume: c.page && !/^\d+$/.test(c.page) ? String(c.page) : undefined } : null;

  const chapters = (found) => list(found).map(chapter).filter(Boolean);

  return {
    async popular(page) { return books(await plugin.popularNovels(page, { showLatestNovels: false, filters: plugin.filters })); },
    async search(query, page) { return books(await plugin.searchNovels(query, page)); },
    async novel(path) {
      const novel = await plugin.parseNovel(path);
      if (!novel) throw new Error(PluginError.NovelNotFound);
      return {
        detail: {
          ...book({ ...novel, path, name: novel.name || " " }),
          description: novel.summary ? String(novel.summary) : undefined,
          author: words(novel.author).join(", ") || undefined,
          genres: words(novel.genres),
          status: novel.status && novel.status !== NovelStatus.Unknown ? String(novel.status) : undefined,
        },
        chapters: chapters(novel.chapters),
        // Sites with long novels list their chapters on pages, asked for with "pages".
        totalPages: typeof plugin.parsePage === "function" ? Number(novel.totalPages) || 0 : 0,
      };
    },
    async pages(path, from, to) {
      const found = [];
      let next = from;
      const take = async () => {
        while (next <= to) {
          const page = next++;
          found[page - from] = chapters((await plugin.parsePage(path, String(page)))?.chapters);
        }
      };
      await Promise.all([take(), take(), take(), take(), take(), take()]);
      return found.flat();
    },
    async content(path) {
      const html = await plugin.parseChapter(path);
      return { html: String(html || ""), base: plugin.resolveUrl ? address(plugin.resolveUrl(path, false)) : address(path), headers: pictures() };
    },
    settings() {
      return Object.entries(plugin.pluginSettings || {}).flatMap(([key, s]) => {
        const type = { Switch: "toggle", Select: "select", CheckboxGroup: "multi" }[s.type] || "text";
        const defaultValue = type === "toggle" ? !!s.value : type === "multi" ? list(s.value).map(String) : String(s.value ?? "");
        return [{ key, type, label: s.label || key, defaultValue, options: s.options }];
      });
    },
  };
}

globalThis.__lnStart = (code, settings, saved, site) => {
  kept = saved || {};
  for (const key in settings) kept[key] = { value: settings[key] };
  const module = {};
  const plugin = Function("require", "module", `const exports = module.exports = {};\n${code};\nreturn exports.default`)((name) => modules[name], module);
  if (!plugin || typeof plugin.parseNovel !== "function") throw new Error("This is not an LNReader plugin");
  // The address you gave a site that moved; a plugin that won't take it has its requests sent there anyway.
  if (site) try { plugin.site = plugin.site?.endsWith("/") ? site + "/" : site; } catch {}
  harbor.register(provider(plugin));
};
// Escaped as __hyDone does: half of a character pair can't cross to the app as text.
globalThis.__lnKept = () => JSON.stringify(kept).replace(/[\ud800-\udfff]/g, (c) => "\\u" + c.charCodeAt(0).toString(16));
