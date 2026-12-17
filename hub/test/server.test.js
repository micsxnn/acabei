import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import WebSocket from 'ws';
import { EventStore } from '../src/store.js';
import { MessageStore } from '../src/messages.js';
import { QuestionStore } from '../src/questions.js';
import { createHub } from '../src/server.js';

const TOKEN = 'test-token';

async function startHub(options = {}) {
  const dir = mkdtempSync(join(tmpdir(), 'acabei-hub-'));
  const store = new EventStore(join(dir, 'events.json'), 500);
  const messageStore = new MessageStore(join(dir, 'messages.json'), 200);
  const notified = [];
  const hub = createHub({
    config: { token: TOKEN, port: 0, notify: false, version: 'test' },
    store,
    messageStore,
    questionStore: new QuestionStore(join(dir, 'questions.json'), 100),
    notify: async (event) => notified.push(event),
    publicDir: join(process.cwd(), 'public'),
    ...options,
  });
  await new Promise((resolve) => hub.server.listen(0, '127.0.0.1', resolve));
  const { port } = hub.server.address();
  const base = `http://127.0.0.1:${port}`;
  return {
    hub, store, messageStore, notified, base, port,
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


test('health advertises messages and sounds', async () => {
  const h = await startHub();
  try {
    const health = await (await fetch(`${h.base}/api/health`)).json();
    assert.ok(health.features.includes('messages'));
    assert.ok(health.features.includes('sounds'));
    assert.equal(typeof health.version, 'string');
  } finally {
    await h.cleanup();
  }
});

test('message thread is idempotent and goes queued -> delivered -> replied', async () => {
  const h = await startHub();
  try {
    const body = { clientId: 'client-1', text: 'mude o rumo' };
    const created = await fetch(`${h.base}/api/messages`, {
      method: 'POST',
      headers: { ...auth(), 'content-type': 'application/json' },
      body: JSON.stringify(body),
    });
    assert.equal(created.status, 201);
    const first = (await created.json()).message;
    assert.equal(first.status, 'queued');

    const again = await fetch(`${h.base}/api/messages`, {
      method: 'POST',
      headers: { ...auth(), 'content-type': 'application/json' },
      body: JSON.stringify(body),
    });
    assert.equal(again.status, 200);
    assert.equal((await again.json()).message.id, first.id);
    assert.equal(h.messageStore.count(), 1);

    const claimed = await fetch(`${h.base}/api/messages/claim`, {
      method: 'POST',
      headers: { ...auth(), 'content-type': 'application/json' },
      body: JSON.stringify({ agent: 'cli' }),
    });
    assert.equal(claimed.status, 200);
    assert.equal((await claimed.json()).message.status, 'claimed');

    const delivered = await fetch(`${h.base}/api/messages/${first.id}/delivered`, {
      method: 'POST',
      headers: { ...auth(), 'content-type': 'application/json' },
      body: JSON.stringify({ agent: 'cli' }),
    });
    assert.equal(delivered.status, 200);

    const replied = await fetch(`${h.base}/api/messages/${first.id}/reply`, {
      method: 'POST',
      headers: { ...auth(), 'content-type': 'application/json' },
      body: JSON.stringify({ text: 'feito' }),
    });
    assert.equal(replied.status, 200);
    const thread = await (await fetch(`${h.base}/api/messages`, { headers: auth() })).json();
    assert.equal(thread.messages[0].status, 'replied');
    assert.equal(thread.messages[0].reply.text, 'feito');
  } finally {
    await h.cleanup();
  }
});

test('claim lease returns abandoned messages to the queue', async () => {
  const h = await startHub();
  try {
    const created = h.messageStore.add({ clientId: 'lease', text: 'oi' }).message;
    h.messageStore.claim('agent-a', 1);
    await new Promise((resolve) => setTimeout(resolve, 5));
    const again = h.messageStore.claim('agent-b', 1);
    assert.equal(again.message.id, created.id);
    assert.equal(again.message.claimedBy, 'agent-b');
  } finally {
    await h.cleanup();
  }
});

test('agent presence has online signal and status', async () => {
  const h = await startHub();
  try {
    const update = await fetch(`${h.base}/api/agent/status`, {
      method: 'POST',
      headers: { ...auth(), 'content-type': 'application/json' },
      body: JSON.stringify({ agent: 'opencode:s1', active: true, sessionID: 's1', project: 'acabei' }),
    });
    assert.equal(update.status, 200);
    const state = await (await fetch(`${h.base}/api/agent/status`, { headers: auth() })).json();
    assert.equal(state.active, true);
    assert.equal(state.online, true);
    assert.equal(state.project, 'acabei');
  } finally {
    await h.cleanup();
  }
});


test('update manifest is served when configured', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'acabei-update-'));
  const manifest = join(dir, 'update.json');
  writeFileSync(manifest, JSON.stringify({ version: '9.9.9', versionCode: 99, notes: ['novo'] }));
  const h = await startHub({ updatePath: manifest });
  try {
    const response = await fetch(`${h.base}/api/update`, { headers: auth() });
    assert.equal(response.status, 200);
    const update = await response.json();
    assert.equal(update.version, '9.9.9');
    assert.equal(update.versionCode, 99);
    assert.match(update.url, /\/apk$/);
  } finally {
    await h.cleanup();
    rmSync(dir, { recursive: true, force: true });
  }
});


test('clear conversation broadcasts messages-cleared', async () => {
  const h = await startHub();
  try {
    h.messageStore.add({ clientId: 'clear-1', text: 'some' });
    const ws = new WebSocket(`ws://127.0.0.1:${h.port}/ws?token=${TOKEN}`);
    await waitFor(ws, 'snapshot');
    const cleared = waitFor(ws, 'messages-cleared');
    const response = await fetch(`${h.base}/api/messages`, { method: 'DELETE', headers: auth() });
    assert.equal(response.status, 200);
    assert.equal((await response.json()).changed, 1);
    assert.equal(h.messageStore.count(), 0);
    await cleared;
    ws.close();
  } finally {
    await h.cleanup();
  }
});


/* ---------- acesso remoto (UPnP) ---------- */

function remoteStub(initial) {
  let listener = null;
  let current = initial;
  return {
    state: () => ({ ...current }),
    onUpdate(fn) {
      listener = fn;
      return () => { listener = null; };
    },
    publish(next) {
      current = { ...current, ...next };
      if (listener) listener({ ...current });
    },
  };
}

test('remote active shows up in health, state, pair URI and snapshot', async () => {
  const remote = remoteStub({
    status: 'active',
    publicUrl: 'http://203.0.113.45:4747',
    lanUrl: 'http://192.168.0.42:4747',
    wanIp: '203.0.113.45',
    externalPort: 4747,
    ipv6: ['2804:7f7e::42'],
    reason: null,
    updatedAt: '2026-01-01T00:00:00.000Z',
  });
  const h = await startHub({ remote });
  try {
    const health = await (await fetch(`${h.base}/api/health`)).json();
    assert.equal(health.remote.status, 'active');
    assert.equal(health.remote.publicUrl, 'http://203.0.113.45:4747');

    const state = await (await fetch(`${h.base}/api/state`, { headers: auth() })).json();
    assert.equal(state.remote.wanIp, '203.0.113.45');
    assert.match(state.pair.uri, /publicHost=203\.0\.113\.45/);
    assert.match(state.pair.uri, /publicPort=4747/);
    assert.match(state.pair.uri, /ipv6=2804%3A7f7e%3A%3A42/);

    const ws = new WebSocket(`ws://127.0.0.1:${h.port}/ws?token=${TOKEN}`);
    const snapshot = await waitFor(ws, 'snapshot');
    assert.equal(snapshot.remote.status, 'active');

    const changed = waitFor(ws, 'remote');
    remote.publish({ status: 'blocked', publicUrl: null, reason: 'roteador sem IP público' });
    const message = await changed;
    assert.equal(message.remote.status, 'blocked');
    ws.close();
  } finally {
    await h.cleanup();
  }
});

test('pair URI inclui IPv6 mesmo quando o UPnP está indisponível', async () => {
  const remote = remoteStub({
    status: 'unavailable',
    publicUrl: null,
    wanIp: null,
    externalPort: null,
    ipv6: ['2804:7f7e::42'],
    reason: 'nenhum roteador com UPnP respondeu na rede',
    updatedAt: '2026-01-01T00:00:00.000Z',
  });
  const h = await startHub({ remote });
  try {
    const health = await (await fetch(`${h.base}/api/health`)).json();
    assert.equal(health.remote.status, 'unavailable');
    assert.deepEqual(health.remote.ipv6, ['2804:7f7e::42']);

    const state = await (await fetch(`${h.base}/api/state`, { headers: auth() })).json();
    assert.match(state.pair.uri, /ipv6=2804%3A7f7e%3A%3A42/);
    assert.doesNotMatch(state.pair.uri, /publicHost=/);
  } finally {
    await h.cleanup();
  }
});

test('pair URI usa IPv6 do provedor mesmo sem estado remoto', async () => {
  const h = await startHub({ ipv6Provider: () => ['2804:abcd::10'] });
  try {
    const state = await (await fetch(`${h.base}/api/state`, { headers: auth() })).json();
    assert.match(state.pair.uri, /ipv6=2804%3Aabcd%3A%3A10/);
  } finally {
    await h.cleanup();
  }
});

test('remote disabled or absent is honest, not fake', async () => {
  const remote = remoteStub({ status: 'disabled', publicUrl: null, ipv6: [], reason: 'hub preso ao localhost' });
  const h = await startHub({ remote });
  try {
    const health = await (await fetch(`${h.base}/api/health`)).json();
    assert.equal(health.remote, null);
    const state = await (await fetch(`${h.base}/api/state`, { headers: auth() })).json();
    assert.match(state.pair.uri, /^acabei:\/\/pair\?host=/);
    assert.doesNotMatch(state.pair.uri, /publicHost=/);
  } finally {
    await h.cleanup();
  }
});

test('too many bad tokens locks the IP out for a while', async () => {
  const h = await startHub();
  try {
    for (let attempt = 0; attempt < 10; attempt += 1) {
      const response = await fetch(`${h.base}/api/state`, { headers: auth('wrong-token') });
      assert.equal(response.status, 401);
    }
    const blockedBad = await fetch(`${h.base}/api/state`, { headers: auth('wrong-token') });
    assert.equal(blockedBad.status, 429);
    const blockedGood = await fetch(`${h.base}/api/state`, { headers: auth() });
    assert.equal(blockedGood.status, 429);
    const health = await fetch(`${h.base}/api/health`);
    assert.equal(health.status, 429);
  } finally {
    await h.cleanup();
  }
});
