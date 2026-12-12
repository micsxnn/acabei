import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import WebSocket from 'ws';
import { EventStore } from '../src/store.js';
import { createHub } from '../src/server.js';

const TOKEN = 'test-token';

async function startHub(options = {}) {
  const dir = mkdtempSync(join(tmpdir(), 'acabei-hub-'));
  const store = new EventStore(join(dir, 'events.json'), 500);
  const notified = [];
  const hub = createHub({
    config: { token: TOKEN, port: 0, notify: false, version: 'test' },
    store,
    notify: async (event) => notified.push(event),
    publicDir: join(process.cwd(), 'public'),
    ...options,
  });
  await new Promise((resolve) => hub.server.listen(0, '127.0.0.1', resolve));
  const { port } = hub.server.address();
  const base = `http://127.0.0.1:${port}`;
  return {
    hub, store, notified, base, port,
    cleanup: async () => {
      await hub.close();
      rmSync(dir, { recursive: true, force: true });
    },
  };
}

function auth(token = TOKEN) {
  return { Authorization: `Bearer ${token}` };
}

function waitFor(ws, type) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error(`timeout waiting ${type}`)), 3000);
    const onMessage = (raw) => {
      const msg = JSON.parse(raw.toString());
      if (msg.type === type) {
        clearTimeout(timer);
        ws.off('message', onMessage);
        resolve(msg);
      }
    };
    ws.on('message', onMessage);
  });
}

test('health is public, events require the token', async () => {
  const h = await startHub();
  try {
    const health = await fetch(`${h.base}/api/health`);
    assert.equal(health.status, 200);
    assert.equal((await health.json()).ok, true);

    assert.equal((await fetch(`${h.base}/api/events`)).status, 401);
    assert.equal((await fetch(`${h.base}/api/events`, { headers: auth('wrong') })).status, 401);
    const ok = await fetch(`${h.base}/api/events`, { headers: auth() });
    assert.equal(ok.status, 200);
    assert.deepEqual((await ok.json()).events, []);
  } finally {
    await h.cleanup();
  }
});

test('POST creates an event, notifies desktop and broadcasts', async () => {
  const h = await startHub();
  try {
    const ws = new WebSocket(`ws://127.0.0.1:${h.port}/ws?token=${TOKEN}`);
    const snapshot = await waitFor(ws, 'snapshot');
    assert.deepEqual(snapshot.events, []);

    const broadcastPromise = waitFor(ws, 'event');
    const response = await fetch(`${h.base}/api/events`, {
      method: 'POST',
      headers: { ...auth(), 'content-type': 'application/json' },
      body: JSON.stringify({
        kind: 'done',
        title: 'Build terminou',
        message: 'Tudo verde.',
        project: 'acabei',
        source: 'opencode',
      }),
    });
    assert.equal(response.status, 201);
    const { event } = await response.json();
    assert.equal(event.kind, 'done');
    assert.equal(h.store.count(), 1);
    assert.equal(h.notified.length, 1);

    const broadcast = await broadcastPromise;
    assert.equal(broadcast.event.id, event.id);
    ws.close();
  } finally {
    await h.cleanup();
  }
});

test('invalid and oversized payloads are rejected', async () => {
  const h = await startHub();
  try {
    const invalid = await fetch(`${h.base}/api/events`, {
      method: 'POST',
      headers: { ...auth(), 'content-type': 'application/json' },
      body: JSON.stringify({ kind: 'nope', title: 'x' }),
    });
    assert.equal(invalid.status, 422);

    const oversized = await fetch(`${h.base}/api/events`, {
      method: 'POST',
      headers: { ...auth(), 'content-type': 'application/json' },
      body: JSON.stringify({ kind: 'done', title: 'x', message: 'a'.repeat(70000) }),
    });
    assert.equal(oversized.status, 413);
  } finally {
    await h.cleanup();
  }
});

test('websocket rejects a wrong token', async () => {
  const h = await startHub();
  try {
    const ws = new WebSocket(`ws://127.0.0.1:${h.port}/ws?token=wrong`);
    const code = await new Promise((resolve) => ws.on('close', resolve));
    assert.equal(code, 1008);
  } finally {
    await h.cleanup();
  }
});

test('mark read updates history and broadcasts', async () => {
  const h = await startHub();
  try {
    const created = h.store.add({ kind: 'done', title: 'ler' });
    const ws = new WebSocket(`ws://127.0.0.1:${h.port}/ws?token=${TOKEN}`);
    await waitFor(ws, 'snapshot');

    const readPromise = waitFor(ws, 'read');
    const response = await fetch(`${h.base}/api/events/${created.id}/read`, {
      method: 'POST',
      headers: auth(),
    });
    assert.equal(response.status, 200);
    assert.ok(h.store.list()[0].readAt);
    const message = await readPromise;
    assert.equal(message.id, created.id);
    ws.close();
  } finally {
    await h.cleanup();
  }
});

test('pairing link and QR are generated', async () => {
  const h = await startHub();
  try {
    const response = await fetch(`${h.base}/api/pair`, { headers: auth() });
    assert.equal(response.status, 200);
    const pair = await response.json();
    assert.match(pair.uri, /^acabei:\/\/pair\?/);
    assert.match(pair.uri, new RegExp(`token=${TOKEN}`));
    assert.match(pair.qrSvg, /^<svg/);
  } finally {
    await h.cleanup();
  }
});

test('static dashboard is served and traversal is blocked', async () => {
  const h = await startHub();
  try {
    const index = await fetch(`${h.base}/`);
    assert.equal(index.status, 200);
    assert.match(await index.text(), /Acabei/);
    assert.equal((await fetch(`${h.base}/%2e%2e/package.json`)).status, 404);
  } finally {
    await h.cleanup();
  }
});

test('state endpoint includes events, clients and pairing', async () => {
  const h = await startHub();
  try {
    h.store.add({ kind: 'attention', title: 'olha aqui' });
    const response = await fetch(`${h.base}/api/state`, { headers: auth() });
    assert.equal(response.status, 200);
    const state = await response.json();
    assert.equal(state.events.length, 1);
    assert.equal(state.clients, 0);
    assert.match(state.pair.uri, /^acabei:\/\/pair/);
  } finally {
    await h.cleanup();
  }
});


test('serves the APK for phone install over the LAN', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'acabei-apk-'));
  const apk = join(dir, 'acabei.apk');
  writeFileSync(apk, Buffer.from([0x50, 0x4b, 0x03, 0x04]));
  const h = await startHub({ apkPath: apk });
  try {
    const response = await fetch(`${h.base}/apk`);
    assert.equal(response.status, 200);
    assert.match(response.headers.get('content-type'), /android|octet-stream/);
    assert.equal((await response.arrayBuffer()).byteLength, 4);
  } finally {
    await h.cleanup();
    rmSync(dir, { recursive: true, force: true });
  }
});


test('clear removes history and broadcasts', async () => {
  const h = await startHub();
  try {
    h.store.add({ kind: 'done', title: 'some' });
    const ws = new WebSocket(`ws://127.0.0.1:${h.port}/ws?token=${TOKEN}`);
    await waitFor(ws, 'snapshot');
    const cleared = waitFor(ws, 'clear');
    const response = await fetch(`${h.base}/api/events`, {
      method: 'DELETE',
      headers: auth(),
    });
    assert.equal(response.status, 200);
    assert.equal((await response.json()).changed, 1);
    assert.equal(h.store.count(), 0);
    await cleared;
    ws.close();
  } finally {
    await h.cleanup();
  }
});
