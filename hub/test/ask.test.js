import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import WebSocket from 'ws';
import { EventStore } from '../src/store.js';
import { MessageStore } from '../src/messages.js';
import { QuestionStore } from '../src/questions.js';
import { createHub } from '../src/server.js';

const TOKEN = 'ask-token';

async function startHub() {
  const dir = mkdtempSync(join(tmpdir(), 'acabei-ask-'));
  const questionStore = new QuestionStore(join(dir, 'questions.json'), 100);
  const notified = [];
  const hub = createHub({
    config: { token: TOKEN, port: 0, notify: false, version: 'test' },
    store: new EventStore(join(dir, 'events.json'), 100),
    messageStore: new MessageStore(join(dir, 'messages.json'), 100),
    questionStore,
    notify: async (event) => notified.push(event),
    publicDir: join(process.cwd(), 'public'),
  });
  await new Promise((resolve) => hub.server.listen(0, '127.0.0.1', resolve));
  const { port } = hub.server.address();
  let closed = false;
  return {
    hub,
    questionStore,
    notified,
    base: `http://127.0.0.1:${port}`,
    port,
    closeHub: async () => {
      if (closed) return;
      closed = true;
      await hub.close();
    },
    cleanup: async () => {
      if (!closed) {
        closed = true;
        await hub.close();
      }
      rmSync(dir, { recursive: true, force: true });
    },
  };
}

const auth = { Authorization: `Bearer ${TOKEN}` };

function post(h, path, body) {
  return fetch(`${h.base}${path}`, {
    method: 'POST',
    headers: { ...auth, 'content-type': 'application/json' },
    body: JSON.stringify(body),
  });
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

async function connect(h) {
  const ws = new WebSocket(`ws://127.0.0.1:${h.port}/ws?token=${TOKEN}`);
  await waitFor(ws, 'snapshot');
  return ws;
}

test('questions routes require token and advertise the feature', async () => {
  const h = await startHub();
  try {
    const health = await (await fetch(`${h.base}/api/health`)).json();
    assert.ok(health.features.includes('questions'));
    assert.equal(health.questions, 0);

    assert.equal((await fetch(`${h.base}/api/questions`)).status, 401);
    const noAuth = await fetch(`${h.base}/api/questions`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ text: 'oi' }),
    });
    assert.equal(noAuth.status, 401);
  } finally {
    await h.cleanup();
  }
});

test('POST creates a question, broadcasts, notifies and validates', async () => {
  const h = await startHub();
  const ws = await connect(h);
  try {
    const questionEvent = waitFor(ws, 'question');
    const response = await post(h, '/api/questions', {
      text: 'Apago a branch?',
      options: ['Pode apagar', 'Não mexe'],
      timeoutSec: 60,
      project: 'acabei',
      source: 'cli',
    });
    assert.equal(response.status, 201);
    const { question } = await response.json();
    assert.equal(question.status, 'pending');
    assert.deepEqual(question.options, ['Pode apagar', 'Não mexe']);
    assert.equal(h.questionStore.pendingCount(), 1);
    assert.equal(h.notified.length, 1);
    assert.equal(h.notified[0].kind, 'attention');
    assert.match(h.notified[0].message, /Apago a branch\?/);
    assert.match(h.notified[0].message, /Não mexe/);

    const broadcast = await questionEvent;
    assert.equal(broadcast.question.id, question.id);

    const list = await (await fetch(`${h.base}/api/questions`, { headers: auth })).json();
    assert.equal(list.questions.length, 1);
    const state = await (await fetch(`${h.base}/api/state`, { headers: auth })).json();
    assert.equal(state.questions[0].id, question.id);
    const health = await (await fetch(`${h.base}/api/health`)).json();
    assert.equal(health.questions, 1);

    assert.equal((await post(h, '/api/questions', {})).status, 422);
    assert.equal((await post(h, '/api/questions', { text: 'x', options: ['a', 'b', 'c'] })).status, 422);
    assert.equal((await post(h, '/api/questions', { text: 'x', options: ['a'.repeat(41)] })).status, 422);
    assert.equal((await post(h, '/api/questions', { text: 'x', timeoutSec: 0 })).status, 422);
    const badJson = await fetch(`${h.base}/api/questions`, {
      method: 'POST',
      headers: { ...auth, 'content-type': 'application/json' },
      body: '{nope',
    });
    assert.equal(badJson.status, 400);
  } finally {
    ws.close();
    await h.cleanup();
  }
});

test('long-poll wakes on answer, option wins, duplicate keeps the first answer', async () => {
  const h = await startHub();
  const ws = await connect(h);
  try {
    const created = await (await post(h, '/api/questions', {
      text: 'Qual caminho?',
      options: ['A', 'B'],
      timeoutSec: 60,
    })).json();
    const id = created.question.id;
    const answeredEvent = waitFor(ws, 'question-answered');

    const waiting = fetch(`${h.base}/api/questions/${id}/wait?timeout=5`, { headers: auth });
    await new Promise((resolve) => setTimeout(resolve, 120));
    const answerResponse = await post(h, `/api/questions/${id}/answer`, {
      optionIndex: 1,
      via: 'notification',
    });
    assert.equal(answerResponse.status, 200);
    const first = await answerResponse.json();
    assert.equal(first.duplicate, false);
    assert.equal(first.question.status, 'answered');
    assert.equal(first.question.answer.text, 'B');
    assert.equal(first.question.answer.optionIndex, 1);
    assert.equal(first.question.answer.via, 'notification');

    const waitResponse = await waiting;
    assert.equal(waitResponse.status, 200);
    const waited = await waitResponse.json();
    assert.equal(waited.question.status, 'answered');
    assert.equal(waited.question.answer.text, 'B');

    const event = await answeredEvent;
    assert.equal(event.question.answer.text, 'B');

    const duplicate = await post(h, `/api/questions/${id}/answer`, { text: 'outra' });
    assert.equal(duplicate.status, 200);
    const dupBody = await duplicate.json();
    assert.equal(dupBody.duplicate, true);
    assert.equal(dupBody.question.answer.text, 'B');

    assert.equal((await post(h, `/api/questions/${id}/answer`, {})).status, 200);
    const missing = await post(h, '/api/questions/nao-existe/answer', { text: 'oi' });
    assert.equal(missing.status, 404);
    assert.equal((await fetch(`${h.base}/api/questions/nao-existe`, { headers: auth })).status, 404);
    assert.equal((await fetch(`${h.base}/api/questions/nao-existe/wait`, { headers: auth })).status, 404);

    const invalid = await (await post(h, '/api/questions', { text: 'Outra', options: ['A'] })).json();
    assert.equal((await post(h, `/api/questions/${invalid.question.id}/answer`, {})).status, 422);
    assert.equal((await post(h, `/api/questions/${invalid.question.id}/answer`, { optionIndex: 3 })).status, 422);
  } finally {
    ws.close();
    await h.cleanup();
  }
});

test('wait returns pending after the block timeout', async () => {
  const h = await startHub();
  try {
    const created = await (await post(h, '/api/questions', { text: 'Calma', timeoutSec: 30 })).json();
    const started = Date.now();
    const response = await fetch(`${h.base}/api/questions/${created.question.id}/wait?timeout=1`, {
      headers: auth,
    });
    const elapsed = Date.now() - started;
    assert.equal(response.status, 200);
    const body = await response.json();
    assert.equal(body.question.status, 'pending');
    assert.ok(elapsed >= 900, `voltou cedo demais: ${elapsed}ms`);
    assert.ok(elapsed < 4000, `demorou demais: ${elapsed}ms`);
  } finally {
    await h.cleanup();
  }
});

test('expired questions reject answers, broadcast expiry and wake waiters', async () => {
  const h = await startHub();
  const ws = await connect(h);
  try {
    const expiredEvent = waitFor(ws, 'question-expired');
    const created = await (await post(h, '/api/questions', { text: 'Tarde?', timeoutSec: 1 })).json();
    const id = created.question.id;
    const waiting = fetch(`${h.base}/api/questions/${id}/wait?timeout=5`, { headers: auth });

    const waitResponse = await waiting;
    assert.equal(waitResponse.status, 200);
    const waited = await waitResponse.json();
    assert.equal(waited.question.status, 'expired');

    const event = await expiredEvent;
    assert.equal(event.question.id, id);
    assert.equal(event.question.status, 'expired');

    const late = await post(h, `/api/questions/${id}/answer`, { text: 'tarde demais' });
    assert.equal(late.status, 409);
    assert.equal((await late.json()).error, 'expired');
    const found = await (await fetch(`${h.base}/api/questions/${id}`, { headers: auth })).json();
    assert.equal(found.question.status, 'expired');
    const health = await (await fetch(`${h.base}/api/health`)).json();
    assert.equal(health.questions, 0);
  } finally {
    ws.close();
    await h.cleanup();
  }
});

test('DELETE clears only finished questions', async () => {
  const h = await startHub();
  const ws = await connect(h);
  try {
    const finished = await (await post(h, '/api/questions', { text: 'Respondida' })).json();
    await post(h, `/api/questions/${finished.question.id}/answer`, { text: 'ok' });
    const pending = await (await post(h, '/api/questions', { text: 'Pendente' })).json();

    const clearedEvent = waitFor(ws, 'questions-cleared');
    const cleared = await fetch(`${h.base}/api/questions`, { method: 'DELETE', headers: auth });
    assert.equal(cleared.status, 200);
    assert.equal((await cleared.json()).changed, 1);
    await clearedEvent;

    const list = await (await fetch(`${h.base}/api/questions`, { headers: auth })).json();
    assert.equal(list.questions.length, 1);
    assert.equal(list.questions[0].id, pending.question.id);

    const again = await fetch(`${h.base}/api/questions`, { method: 'DELETE', headers: auth });
    assert.equal((await again.json()).changed, 0);
  } finally {
    ws.close();
    await h.cleanup();
  }
});

test('snapshot includes questions and close resolves an open wait', async () => {
  const h = await startHub();
  const ws = await connect(h);
  try {
    const created = await (await post(h, '/api/questions', { text: 'No snapshot', timeoutSec: 30 })).json();
    const ws2 = new WebSocket(`ws://127.0.0.1:${h.port}/ws?token=${TOKEN}`);
    const snapshot = await waitFor(ws2, 'snapshot');
    assert.equal(snapshot.questions[0].id, created.question.id);
    ws2.close();

    const waiting = fetch(`${h.base}/api/questions/${created.question.id}/wait?timeout=25`, {
      headers: auth,
    });
    await new Promise((resolve) => setTimeout(resolve, 120));
    await h.closeHub();
    const response = await waiting;
    assert.equal(response.status, 200);
    const body = await response.json();
    assert.equal(body.question.id, created.question.id);
  } finally {
    ws.close();
    await h.cleanup();
  }
});
