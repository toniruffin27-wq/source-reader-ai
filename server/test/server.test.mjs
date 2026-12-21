import test from "node:test";
import assert from "node:assert/strict";
import { boundedInt, cleanText, createServer, normalizeQuery, parseArxiv, rebuildAbstract } from "../index.mjs";

test("boundedInt applies safe bounds and fallback", () => {
  assert.equal(boundedInt("9", 4, 1, 10), 9);
  assert.equal(boundedInt("99", 4, 1, 10), 4);
  assert.equal(boundedInt("NaN", 4, 1, 10), 4);
});

test("normalizeQuery rejects blank, short, and oversized input", () => {
  assert.throws(() => normalizeQuery("  "), /two characters/);
  assert.throws(() => normalizeQuery("a"), /two characters/);
  assert.throws(() => normalizeQuery("x".repeat(301)), /300 characters/);
  assert.equal(normalizeQuery("  source   reader "), "source reader");
});

test("rebuildAbstract restores ordered OpenAlex tokens", () => {
  assert.equal(rebuildAbstract({ reader: [0], "friendly": [1], app: [2] }), "reader friendly app");
  assert.equal(rebuildAbstract(null), "");
});

test("cleanText removes markup and normalizes whitespace", () => {
  assert.equal(cleanText("<p>Read &amp; learn</p>"), "Read & learn");
});

test("parseArxiv normalizes paper metadata", () => {
  const xml = `<feed><entry><id>https://arxiv.org/abs/1234</id><title> Reader   systems </title>
    <author><name>Example Author</name></author><published>2026-01-03T00:00:00Z</published>
    <summary>A useful &amp; tested system.</summary><link rel="alternate" href="https://arxiv.org/abs/1234"/></entry></feed>`;
  const [paper] = parseArxiv(xml);
  assert.equal(paper.title, "Reader systems");
  assert.equal(paper.authors, "Example Author");
  assert.equal(paper.published, "2026");
  assert.equal(paper.abstract, "A useful & tested system.");
  assert.equal(paper.source, "arXiv");
});

test("API requires a bearer token before provider routes", async (t) => {
  const previous = process.env.READER_API_TOKEN;
  process.env.READER_API_TOKEN = "test-reader-token";
  const server = createServer();
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  t.after(async () => {
    await new Promise((resolve, reject) => server.close((error) => error ? reject(error) : resolve()));
    if (previous === undefined) delete process.env.READER_API_TOKEN;
    else process.env.READER_API_TOKEN = previous;
  });
  const address = server.address();
  const base = `http://127.0.0.1:${address.port}`;
  assert.equal((await fetch(`${base}/api/voices`)).status, 401);
  const health = await fetch(`${base}/health`);
  assert.equal(health.status, 200);
  assert.deepEqual(await health.json(), { ok: true });
  const unknown = await fetch(`${base}/unknown`, { headers: { authorization: "Bearer test-reader-token" } });
  assert.equal(unknown.status, 404);
});
