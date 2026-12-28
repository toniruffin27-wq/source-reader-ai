import test from "node:test";
import assert from "node:assert/strict";
import http from "node:http";
import { boundedInt, createServer, normalizeVoices, upstreamRequest } from "../index.mjs";

const listen = (server) => new Promise((resolve) => server.listen(0, "127.0.0.1", () => resolve(`http://127.0.0.1:${server.address().port}`)));

function withEnv(t, values) {
  const previous = Object.fromEntries(Object.keys(values).map((key) => [key, process.env[key]]));
  Object.assign(process.env, values);
  t.after(() => {
    for (const [key, value] of Object.entries(previous)) {
      if (value === undefined) delete process.env[key];
      else process.env[key] = value;
    }
  });
}

test("boundedInt applies safe bounds and fallback", () => {
  assert.equal(boundedInt("9", 4, 1, 10), 9);
  assert.equal(boundedInt("99", 4, 1, 10), 4);
  assert.equal(boundedInt("NaN", 4, 1, 10), 4);
});

test("normalizeVoices accepts every common catalogue shape", () => {
  const expected = [{ voice_id: "ada", name: "ada", labels: {} }];
  assert.deepEqual(normalizeVoices(["ada"]), expected);
  assert.deepEqual(normalizeVoices({ voices: [{ id: "ada" }] }), expected);
  assert.deepEqual(normalizeVoices({ data: [{ voice_id: "ada" }] }), expected);
  assert.deepEqual(normalizeVoices(null), []);
});

test("upstreamRequest speaks both dialects", () => {
  const request = { text: "Hi", voiceId: "ada", modelId: "tts", speed: 1.2 };
  assert.deepEqual(upstreamRequest("speech", request), { model: "tts", input: "Hi", voice: "ada", response_format: "wav", speed: 1.2 });
  assert.equal(upstreamRequest("aligned", request).voice_id, "ada");
  assert.deepEqual(upstreamRequest("aligned", { ...request, preset: { settings: { temperature: 0.7 } } }).settings, { temperature: 0.7 });
});

test("API requires a bearer token before any voice route", async (t) => {
  withEnv(t, { READER_API_TOKEN: "test-reader-token" });
  const server = createServer();
  const base = await listen(server);
  t.after(() => server.close());
  assert.equal((await fetch(`${base}/api/voices`)).status, 401);
  assert.deepEqual(await (await fetch(`${base}/health`)).json(), { ok: true });
  assert.equal((await fetch(`${base}/unknown`, { headers: { authorization: "Bearer test-reader-token" } })).status, 404);
});

test("speech is proxied with its real content type and upstream errors become 502", async (t) => {
  const seen = [];
  const upstream = http.createServer(async (request, response) => {
    const chunks = [];
    for await (const chunk of request) chunks.push(chunk);
    if (request.url === "/voices") return response.end(JSON.stringify({ voices: ["ada"] }));
    const body = JSON.parse(Buffer.concat(chunks).toString());
    seen.push({ body, authorization: request.headers.authorization });
    if (body.input === "fail") return response.writeHead(401).end();
    response.writeHead(200, { "content-type": "audio/wav" }).end("RIFFdata");
  });
  const upstreamBase = await listen(upstream);
  t.after(() => upstream.close());
  withEnv(t, { OPEN_TTS_ENDPOINT: `${upstreamBase}/speech`, OPEN_TTS_VOICES_ENDPOINT: `${upstreamBase}/voices`, OPEN_TTS_API_KEY: "upstream-secret", OPEN_TTS_DIALECT: "speech" });
  const server = createServer();
  const base = await listen(server);
  t.after(() => server.close());
  const speak = (body) => fetch(`${base}/api/tts`, { method: "POST", body: JSON.stringify(body) });

  assert.equal((await (await fetch(`${base}/api/voices`)).json()).voices[0].voice_id, "ada");
  const spoken = await (await speak({ text: "Hello", voiceId: "ada", speed: 9 })).json();
  assert.equal(Buffer.from(spoken.audio_base64, "base64").toString(), "RIFFdata");
  assert.equal(spoken.content_type, "audio/wav");
  assert.equal(seen[0].body.speed, 2);
  assert.equal(seen[0].authorization, "Bearer upstream-secret");
  const failed = await speak({ text: "fail", voiceId: "ada" });
  assert.equal(failed.status, 502);
  assert.ok(!(await failed.text()).includes("upstream-secret"));
  assert.equal((await speak({ text: "Hello", voiceId: "../etc" })).status, 400);
  assert.equal((await speak({ text: "x".repeat(20_000), voiceId: "ada" })).status, 413);
});
