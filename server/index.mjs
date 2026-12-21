import http from "node:http";
import { URL } from "node:url";
import { timingSafeEqual } from "node:crypto";
import { readFileSync } from "node:fs";

const config = Object.freeze({
  host: process.env.HOST || "127.0.0.1",
  port: boundedInt(process.env.PORT, 8787, 1, 65535),
  maxTtsChars: boundedInt(process.env.MAX_TTS_CHARS_PER_REQUEST, 4000, 100, 10000),
  ttsPerMinute: boundedInt(process.env.TTS_REQUESTS_PER_MINUTE, 8, 1, 120),
  ttsCharsPerDay: boundedInt(process.env.TTS_CHARACTERS_PER_DAY, 30000, 1000, 1000000),
  searchPerMinute: boundedInt(process.env.SEARCH_REQUESTS_PER_MINUTE, 30, 1, 600),
  maxSearchResults: boundedInt(process.env.MAX_SEARCH_RESULTS, 8, 1, 20),
  maxTextBytes: boundedInt(process.env.MAX_TEXT_BYTES, 65536, 1024, 1048576),
});

function loadVoicePresets() {
  const file = process.env.VOICE_PRESETS_FILE;
  if (!file) return [];
  const entries = JSON.parse(readFileSync(file, "utf8"));
  if (!Array.isArray(entries)) throw new Error("VOICE_PRESETS_FILE must contain a JSON array.");
  const ids = new Set();
  return entries.map((entry) => {
    const id = String(entry.id || "");
    const voiceId = String(entry.voiceId || "");
    if (!/^[a-z0-9][a-z0-9_-]{1,39}$/i.test(id) || !/^[\w-]{2,80}$/.test(voiceId) || ids.has(id)) {
      throw new Error("Each voice preset needs a unique id and valid voiceId.");
    }
    ids.add(id);
    const bounded = (value, fallback) => Number.isFinite(value) && value >= 0 && value <= 1 ? value : fallback;
    return {
      id,
      name: String(entry.name || "Voice preset").slice(0, 80),
      voiceId,
      modelId: String(entry.modelId || process.env.ELEVENLABS_MODEL_ID || "eleven_multilingual_v2").slice(0, 80),
      language: String(entry.language || "").slice(0, 32),
      stability: bounded(entry.stability, 0.45),
      similarityBoost: bounded(entry.similarityBoost, 0.8),
      style: bounded(entry.style, 0.25),
    };
  });
}

const voicePresets = loadVoicePresets();
const rateBuckets = new Map();
const dailySpeech = new Map();
const JSON_HEADERS = { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" };

export function boundedInt(value, fallback, min, max) {
  const parsed = Number.parseInt(value ?? "", 10);
  return Number.isInteger(parsed) && parsed >= min && parsed <= max ? parsed : fallback;
}

export function cleanText(value) {
  return String(value ?? "")
    .replace(/<[^>]*>/g, " ")
    .replace(/&amp;/g, "&")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&quot;/g, '"')
    .replace(/&#39;/g, "'")
    .replace(/\s+/g, " ")
    .trim();
}

export function rebuildAbstract(index) {
  if (!index || typeof index !== "object") return "";
  const words = [];
  for (const [word, offsets] of Object.entries(index)) {
    if (!Array.isArray(offsets)) continue;
    for (const offset of offsets) {
      if (Number.isInteger(offset) && offset >= 0) words[offset] = word;
    }
  }
  return words.filter(Boolean).join(" ");
}

export function normalizeQuery(value) {
  const query = String(value ?? "").replace(/\s+/g, " ").trim();
  if (query.length < 2) throw Object.assign(new Error("Enter at least two characters to search."), { status: 400 });
  if (query.length > 300) throw Object.assign(new Error("Search queries must be 300 characters or fewer."), { status: 400 });
  return query;
}

function consumeLimit(key, limit) {
  const now = Date.now();
  const bucket = rateBuckets.get(key);
  if (!bucket || now - bucket.started >= 60_000) {
    rateBuckets.set(key, { started: now, count: 1 });
    return true;
  }
  if (bucket.count >= limit) return false;
  bucket.count += 1;
  return true;
}

async function bodyJson(request, maxBytes) {
  let size = 0;
  const chunks = [];
  for await (const chunk of request) {
    size += chunk.length;
    if (size > maxBytes) throw Object.assign(new Error("Request body is too large."), { status: 413 });
    chunks.push(chunk);
  }
  try {
    return JSON.parse(Buffer.concat(chunks).toString("utf8"));
  } catch {
    throw Object.assign(new Error("Request body must be valid JSON."), { status: 400 });
  }
}

function send(response, status, value) {
  response.writeHead(status, JSON_HEADERS);
  response.end(JSON.stringify(value));
}

function clientAddress(request) {
  return request.socket.remoteAddress || "unknown";
}

function authorized(request) {
  const expected = process.env.READER_API_TOKEN || "";
  const supplied = (request.headers.authorization || "").replace(/^Bearer\s+/i, "");
  if (!expected) {
    const address = clientAddress(request);
    return address === "127.0.0.1" || address === "::1" || address === "::ffff:127.0.0.1";
  }
  const left = Buffer.from(expected);
  const right = Buffer.from(supplied);
  return left.length === right.length && timingSafeEqual(left, right);
}

function consumeDailySpeech(address, characters) {
  const day = Math.floor(Date.now() / 86_400_000);
  const current = dailySpeech.get(address);
  const used = current?.day === day ? current.characters : 0;
  if (used + characters > config.ttsCharsPerDay) return false;
  dailySpeech.set(address, { day, characters: used + characters });
  return true;
}

function jsonResponseError(response, status, message) {
  send(response, status, { error: message });
}

async function providerJson(url, options = {}) {
  const response = await fetch(url, {
    ...options,
    signal: AbortSignal.timeout(12_000),
    headers: { accept: "application/json", ...options.headers },
  });
  if (!response.ok) throw new Error(`Provider returned HTTP ${response.status}.`);
  return response.json();
}

function authorList(authors) {
  return (authors || []).map((author) =>
    typeof author === "string" ? author : author.name || [author.given, author.family].filter(Boolean).join(" "),
  ).filter(Boolean).join(", ");
}

function normalizeWork(item, source) {
  return {
    title: cleanText(Array.isArray(item.title) ? item.title[0] : item.title),
    authors: authorList(item.author || item.authorships?.map((row) => row.author) || item.authors),
    published: String(item.published || item.year || item.publication_year || item.created?.["date-parts"]?.[0]?.[0] || ""),
    abstract: cleanText(item.abstract || item.abstractText || rebuildAbstract(item.abstract_inverted_index)),
    url: item.url || item.URL || item.doi || item.open_access?.oa_url || "",
    doi: item.DOI || item.externalIds?.DOI || "",
    source,
  };
}

async function crossrefSearch(query, limit) {
  const url = new URL("https://api.crossref.org/works");
  url.searchParams.set("query.bibliographic", query);
  url.searchParams.set("rows", String(limit));
  const data = await providerJson(url, { headers: { "user-agent": "SourceReaderAI/0.1" } });
  return (data.message?.items || []).map((item) => normalizeWork(item, "Crossref"));
}

async function openAlexSearch(query, limit) {
  const url = new URL("https://api.openalex.org/works");
  url.searchParams.set("search", query);
  url.searchParams.set("per-page", String(limit));
  const data = await providerJson(url);
  return (data.results || []).map((item) => normalizeWork({
    title: item.title,
    authorships: item.authorships,
    publication_year: item.publication_year,
    abstract_inverted_index: item.abstract_inverted_index,
    url: item.primary_location?.landing_page_url || item.doi,
    doi: item.doi,
  }, "OpenAlex"));
}

async function semanticScholarSearch(query, limit) {
  const url = new URL("https://api.semanticscholar.org/graph/v1/paper/search");
  url.searchParams.set("query", query);
  url.searchParams.set("limit", String(limit));
  url.searchParams.set("fields", "title,authors,year,abstract,url,externalIds");
  const headers = process.env.SEMANTIC_SCHOLAR_API_KEY
    ? { "x-api-key": process.env.SEMANTIC_SCHOLAR_API_KEY }
    : {};
  const data = await providerJson(url, { headers });
  return (data.data || []).map((item) => normalizeWork(item, "Semantic Scholar"));
}

export function parseArxiv(xml) {
  const entries = xml.match(/<entry\b[\s\S]*?<\/entry>/gi) || [];
  return entries.map((entry) => {
    const tag = (name) => cleanText(entry.match(new RegExp(`<${name}\\b[^>]*>([\\s\\S]*?)<\\/${name}>`, "i"))?.[1]);
    const link = entry.match(/<link\b[^>]*\brel=["']alternate["'][^>]*\bhref=["']([^"']+)/i)?.[1]
      || entry.match(/<id>([^<]+)/i)?.[1] || "";
    return {
      title: tag("title"),
      authors: (entry.match(/<author\b[\s\S]*?<\/author>/gi) || [])
        .map((author) => cleanText(author.match(/<name>([\s\S]*?)<\/name>/i)?.[1])).filter(Boolean).join(", "),
      published: tag("published").slice(0, 4),
      abstract: tag("summary"),
      url: link,
      doi: "",
      source: "arXiv",
    };
  });
}

async function arxivSearch(query, limit) {
  const url = new URL("https://export.arxiv.org/api/query");
  url.searchParams.set("search_query", `all:${query}`);
  url.searchParams.set("start", "0");
  url.searchParams.set("max_results", String(limit));
  const response = await fetch(url, { signal: AbortSignal.timeout(12_000) });
  if (!response.ok) throw new Error(`arXiv returned HTTP ${response.status}.`);
  return parseArxiv(await response.text());
}

async function googleScholarSearch(query, limit) {
  if (!process.env.SERPAPI_KEY) return [];
  const url = new URL("https://serpapi.com/search.json");
  url.searchParams.set("engine", "google_scholar");
  url.searchParams.set("q", query);
  url.searchParams.set("num", String(limit));
  url.searchParams.set("api_key", process.env.SERPAPI_KEY);
  const data = await providerJson(url);
  return (data.organic_results || []).map((item) => ({
    title: cleanText(item.title),
    authors: cleanText(item.publication_info?.summary || ""),
    published: String(item.year || ""),
    abstract: cleanText(item.snippet),
    url: item.link || "",
    doi: "",
    source: "Google Scholar",
  }));
}

async function webSearch(query, limit) {
  if (!process.env.TAVILY_API_KEY) return [];
  const data = await providerJson("https://api.tavily.com/search", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ api_key: process.env.TAVILY_API_KEY, query, max_results: limit }),
  });
  return (data.results || []).map((item) => ({
    title: cleanText(item.title),
    authors: "",
    published: "",
    abstract: cleanText(item.content),
    url: item.url || "",
    doi: "",
    source: "Web",
  }));
}

async function searchAll(query, limit) {
  const providers = [
    ["Crossref", () => crossrefSearch(query, limit)],
    ["OpenAlex", () => openAlexSearch(query, limit)],
    ["Semantic Scholar", () => semanticScholarSearch(query, limit)],
    ["arXiv", () => arxivSearch(query, limit)],
    ["Google Scholar", () => googleScholarSearch(query, limit)],
    ["Web", () => webSearch(query, limit)],
  ];
  const settled = await Promise.allSettled(providers.map(([, search]) => search()));
  const results = [];
  const warnings = [];
  settled.forEach((result, index) => {
    if (result.status === "fulfilled") results.push(...result.value);
    else warnings.push(`${providers[index][0]}: ${result.reason?.message || "search unavailable"}`);
  });
  results.push({
    title: "Open Google Scholar search results",
    authors: "",
    published: "",
    abstract: "Google Scholar's public search page. Open it to browse results; structured results require SERPAPI_KEY.",
    url: `https://scholar.google.com/scholar?q=${encodeURIComponent(query)}`,
    doi: "",
    source: "Google Scholar",
  });
  const unique = new Map();
  for (const item of results) {
    if (!item.title) continue;
    const key = item.doi || item.url || `${item.title}|${item.source}`;
    if (!unique.has(key)) unique.set(key, item);
  }
  return { results: [...unique.values()].slice(0, limit * providers.length), warnings };
}

async function listElevenLabsVoices() {
  const key = process.env.ELEVENLABS_API_KEY;
  if (!key) throw Object.assign(new Error("Cloud voices are not configured on this server."), { status: 503 });
  return providerJson("https://api.elevenlabs.io/v1/voices", { headers: { "xi-api-key": key } });
}

async function synthesizeElevenLabs(body, maxChars) {
  const key = process.env.ELEVENLABS_API_KEY;
  if (!key) throw Object.assign(new Error("Cloud voices are not configured on this server."), { status: 503 });
  const text = String(body.text || "").trim();
  const preset = body.presetId ? voicePresets.find((item) => item.id === body.presetId) : null;
  if (body.presetId && !preset) throw Object.assign(new Error("That voice preset is not configured on the server."), { status: 400 });
  const voiceId = String(preset?.voiceId || body.voiceId || process.env.ELEVENLABS_DEFAULT_VOICE_ID || "");
  const modelId = String(preset?.modelId || process.env.ELEVENLABS_MODEL_ID || "eleven_multilingual_v2");
  if (!text) throw Object.assign(new Error("Text is required."), { status: 400 });
  if (text.length > maxChars) throw Object.assign(new Error(`Text exceeds the ${maxChars} character limit.`), { status: 413 });
  if (!/^[\w-]{2,80}$/.test(voiceId)) throw Object.assign(new Error("A valid voiceId is required."), { status: 400 });
  const url = new URL(`https://api.elevenlabs.io/v1/text-to-speech/${encodeURIComponent(voiceId)}/with-timestamps`);
  url.searchParams.set("output_format", "mp3_44100_128");
  const response = await fetch(url, {
    method: "POST",
    signal: AbortSignal.timeout(45_000),
    headers: {
      accept: "application/json",
      "content-type": "application/json",
      "xi-api-key": key,
    },
    body: JSON.stringify({
      text,
      model_id: modelId,
      apply_text_normalization: "auto",
      voice_settings: {
        stability: preset?.stability ?? 0.45,
        similarity_boost: preset?.similarityBoost ?? 0.8,
        style: preset?.style ?? 0.25,
        use_speaker_boost: true,
      },
    }),
  });
  if (!response.ok) {
    const message = (await response.text()).slice(0, 500);
    throw Object.assign(new Error(`ElevenLabs returned HTTP ${response.status}: ${message}`), { status: response.status });
  }
  const output = await response.json();
  if (typeof output.audio_base64 !== "string" || !output.audio_base64) {
    throw new Error("ElevenLabs returned no audio.");
  }
  return {
    audio_base64: output.audio_base64,
    alignment: output.alignment || output.normalized_alignment || null,
    content_type: "audio/mpeg",
  };
}

export function createServer() {
  return http.createServer(async (request, response) => {
    const url = new URL(request.url || "/", `http://${request.headers.host || "localhost"}`);
    try {
      if (request.method === "GET" && url.pathname === "/health") {
        return send(response, 200, { ok: true });
      }
      if (!authorized(request)) return jsonResponseError(response, 401, "A valid Reader API bearer token is required.");
      if (request.method === "GET" && url.pathname === "/api/voices") {
        const voices = await listElevenLabsVoices();
        return send(response, 200, { voices: voices.voices || [], presets: voicePresets });
      }
      if (request.method === "GET" && url.pathname === "/api/search") {
        if (!consumeLimit(`${clientAddress(request)}:search`, config.searchPerMinute)) {
          return jsonResponseError(response, 429, "Search rate limit reached. Try again in a minute.");
        }
        const query = normalizeQuery(url.searchParams.get("q"));
        const limit = boundedInt(url.searchParams.get("limit"), config.maxSearchResults, 1, config.maxSearchResults);
        const data = await searchAll(query, limit);
        return send(response, 200, data);
      }
      if (request.method === "POST" && url.pathname === "/api/tts") {
        if (!consumeLimit(`${clientAddress(request)}:tts`, config.ttsPerMinute)) {
          return jsonResponseError(response, 429, "Cloud narration rate limit reached. Use the on-device voice or retry later.");
        }
        const body = await bodyJson(request, config.maxTextBytes);
        const text = String(body.text || "").trim();
        if (!text) return jsonResponseError(response, 400, "Text is required.");
        if (text.length > config.maxTtsChars) {
          return jsonResponseError(response, 413, `Text exceeds the ${config.maxTtsChars} character limit.`);
        }
        if (!process.env.ELEVENLABS_API_KEY) {
          return jsonResponseError(response, 503, "Cloud voices are not configured on this server.");
        }
        const characterCount = text.length;
        if (!consumeDailySpeech(clientAddress(request), characterCount)) {
          return jsonResponseError(response, 429, "Daily cloud narration character quota reached. Use the on-device voice or retry tomorrow.");
        }
        const result = await synthesizeElevenLabs(body, config.maxTtsChars);
        return send(response, 200, result);
      }
      return jsonResponseError(response, 404, "Route not found.");
    } catch (error) {
      const status = Number.isInteger(error?.status) ? error.status : 502;
      return jsonResponseError(response, status, error?.message || "The provider request failed.");
    }
  });
}

if (import.meta.url === `file://${process.argv[1]}`) {
  if (!["127.0.0.1", "localhost", "::1"].includes(config.host) && !process.env.READER_API_TOKEN) {
    throw new Error("Set READER_API_TOKEN before binding the Reader API to a non-loopback interface.");
  }
  const server = createServer();
  server.listen(config.port, config.host, () => {
    console.log(`Source Reader API listening on http://${config.host}:${config.port}`);
  });
  for (const signal of ["SIGINT", "SIGTERM"]) {
    process.on(signal, () => server.close(() => process.exit(0)));
  }
}
