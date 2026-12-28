import http from "node:http";
import { URL } from "node:url";
import { timingSafeEqual } from "node:crypto";
import { readFileSync } from "node:fs";

const config = Object.freeze({
  host: process.env.HOST || "127.0.0.1",
  port: boundedInt(process.env.PORT, 8787, 1, 65535),
  maxTtsChars: boundedInt(process.env.MAX_TTS_CHARS_PER_REQUEST, 4000, 100, 10000),
  ttsPerMinute: boundedInt(process.env.TTS_REQUESTS_PER_MINUTE, 60, 1, 600),
  ttsCharsPerDay: boundedInt(process.env.TTS_CHARACTERS_PER_DAY, 0, 0, 1000000000),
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
    if (!/^[a-z0-9][a-z0-9_-]{1,39}$/i.test(id) || !/^[\w.+-]{1,80}$/.test(voiceId) || ids.has(id)) {
      throw new Error("Each voice preset needs a unique id and valid voiceId.");
    }
    ids.add(id);
    const bounded = (value, fallback) => Number.isFinite(value) && value >= 0 && value <= 1 ? value : fallback;
    return {
      id,
      name: String(entry.name || "Voice preset").slice(0, 80),
      voiceId,
      modelId: String(entry.modelId || process.env.OPEN_TTS_MODEL_ID || "tts").slice(0, 80),
      language: String(entry.language || "").slice(0, 32),
      stability: bounded(entry.stability, 0.45),
      similarityBoost: bounded(entry.similarityBoost, 0.8),
      style: bounded(entry.style, 0.25),
    };
  });
}

const voicePresets = loadVoicePresets();
/** Fixed one-minute windows per client; expired entries are dropped so the map cannot grow without bound. */
const rateBuckets = new Map();
const dailySpeech = new Map();
const JSON_HEADERS = { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" };

export function boundedInt(value, fallback, min, max) {
  const parsed = Number.parseInt(value ?? "", 10);
  return Number.isInteger(parsed) && parsed >= min && parsed <= max ? parsed : fallback;
}

function consumeLimit(key, limit) {
  const now = Date.now();
  if (rateBuckets.size > 1000) for (const [name, value] of rateBuckets) if (now - value.started >= 60_000) rateBuckets.delete(name);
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
  if (config.ttsCharsPerDay === 0) return true;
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

function openHeaders() {
  return process.env.OPEN_TTS_API_KEY ? { authorization: `Bearer ${process.env.OPEN_TTS_API_KEY}` } : {};
}

function notConfigured() {
  return Object.assign(new Error("No open voice endpoint is configured on this server."), { status: 503 });
}

/** Accepts the common catalogue shapes: ["name"], { voices: [...] } and { data: [...] }. */
export function normalizeVoices(payload) {
  const list = Array.isArray(payload) ? payload : payload?.voices || payload?.data || [];
  return list.map((item) => {
    if (typeof item === "string") return { voice_id: item, name: item, labels: {} };
    const id = String(item.voice_id || item.id || item.name || "");
    return { voice_id: id, name: String(item.name || id), labels: item.labels || {} };
  }).filter((voice) => voice.voice_id);
}

async function listOpenVoices() {
  const endpoint = process.env.OPEN_TTS_VOICES_ENDPOINT;
  if (!endpoint) {
    if (voicePresets.length) return [];
    throw notConfigured();
  }
  return normalizeVoices(await providerJson(endpoint, { headers: openHeaders() }));
}

/**
 * Two upstream dialects. "speech" posts to /v1/audio/speech and receives an audio file, which is
 * what most open neural servers offer. "aligned" exchanges JSON and may include character timings.
 */
export function upstreamRequest(dialect, { text, voiceId, modelId, speed, preset }) {
  if (dialect === "speech") return { model: modelId, input: text, voice: voiceId, response_format: "wav", speed };
  return {
    text,
    model_id: modelId,
    voice_id: voiceId,
    speed,
    voice_settings: preset ? { stability: preset.stability, similarity_boost: preset.similarityBoost, style: preset.style } : undefined,
  };
}

async function synthesizeOpenEndpoint(body, text) {
  const endpoint = process.env.OPEN_TTS_ENDPOINT;
  const dialect = process.env.OPEN_TTS_DIALECT === "aligned" ? "aligned" : "speech";
  const preset = body.presetId ? voicePresets.find((item) => item.id === body.presetId) : null;
  if (body.presetId && !preset) throw Object.assign(new Error("That voice preset is not configured on the server."), { status: 400 });
  const voiceId = String(preset?.voiceId || body.voiceId || process.env.OPEN_TTS_DEFAULT_VOICE_ID || "");
  if (!/^[\w.+-]{1,80}$/.test(voiceId)) throw Object.assign(new Error("A valid voiceId is required."), { status: 400 });
  const speed = Number.isFinite(body.speed) ? Math.min(2, Math.max(0.5, body.speed)) : 1;
  const modelId = String(preset?.modelId || process.env.OPEN_TTS_MODEL_ID || "tts");
  const response = await fetch(endpoint, {
    method: "POST",
    signal: AbortSignal.timeout(60_000),
    headers: { "content-type": "application/json", ...openHeaders() },
    body: JSON.stringify(upstreamRequest(dialect, { text, voiceId, modelId, speed, preset })),
  });
  // Upstream failures are the gateway's problem: passing a 401 through would blame the reader's token.
  if (!response.ok) throw new Error(`The voice endpoint replied with HTTP ${response.status}.`);
  if (dialect === "speech") {
    const audio = Buffer.from(await response.arrayBuffer());
    if (!audio.length) throw new Error("The voice endpoint returned no audio.");
    return { audio_base64: audio.toString("base64"), alignment: null, content_type: response.headers.get("content-type") || "audio/wav" };
  }
  const output = await response.json();
  if (typeof output.audio_base64 !== "string" || !output.audio_base64) throw new Error("The voice endpoint returned no audio.");
  return {
    audio_base64: output.audio_base64,
    alignment: output.alignment || output.normalized_alignment || null,
    content_type: output.content_type || "audio/mpeg",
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
        return send(response, 200, { voices: await listOpenVoices(), presets: voicePresets });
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
        if (!process.env.OPEN_TTS_ENDPOINT) {
          throw notConfigured();
        }
        const characterCount = text.length;
        if (!consumeDailySpeech(clientAddress(request), characterCount)) {
          return jsonResponseError(response, 429, "Daily cloud narration character quota reached. Use the on-device voice or retry tomorrow.");
        }
        const result = await synthesizeOpenEndpoint(body, text);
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
    console.log(`Source A.I Reader bridge listening on http://${config.host}:${config.port}`);
  });
  for (const signal of ["SIGINT", "SIGTERM"]) {
    process.on(signal, () => server.close(() => process.exit(0)));
  }
}
