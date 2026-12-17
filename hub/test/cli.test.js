import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { EventStore } from '../src/store.js';
import { MessageStore } from '../src/messages.js';
import { QuestionStore } from '../src/questions.js';
import { createHub } from '../src/server.js';

const run = promisify(execFile);
const TOKEN = 'cli-token';

async function withHub(fn) {
  const dir = mkdtempSync(join(tmpdir(), 'acabei-cli-'));
  const store = new EventStore(join(dir, 'events.json'), 500);
  const messageStore = new MessageStore(join(dir, 'messages.json'), 200);
  const questionStore = new QuestionStore(join(dir, 'questions.json'), 100);
  const hub = createHub({
    config: { token: TOKEN, port: 0, notify: false, version: 'test' },
    store,
    messageStore,
    questionStore,
    notify: async () => {},
    publicDir: join(process.cwd(), 'public'),
  });
  await new Promise((resolve) => hub.server.listen(0, '127.0.0.1', resolve));
  const { port } = hub.server.address();
  try {
    await fn({ base: `http://127.0.0.1:${port}`, store, questionStore });
  } finally {
    await hub.close();
    rmSync(dir, { recursive: true, force: true });
  }
}

test('cli sends a done event', async () => {
  await withHub(async ({ base, store }) => {
    const { stdout } = await run(process.execPath, [
      'bin/acabei', '--url', base, '--token', TOKEN, '--project', 'acabei', 'Build terminou',
    ]);
    assert.match(stdout, /enviado/i);
    assert.equal(store.count(), 1);
    assert.equal(store.list()[0].kind, 'done');
    assert.equal(store.list()[0].message, 'Build terminou');
    assert.equal(store.list()[0].project, 'acabei');
  });
});

test('cli sends an attention event with title', async () => {
  await withHub(async ({ base, store }) => {
    await run(process.execPath, [
      'bin/acabei', '--url', base, '--token', TOKEN, '--attention',
      '--title', 'Decisão', 'Preciso de você',
    ]);
    assert.equal(store.list()[0].kind, 'attention');
    assert.equal(store.list()[0].title, 'Decisão');
  });
});

test('cli status reads health', async () => {
  await withHub(async ({ base }) => {
    const { stdout } = await run(process.execPath, [
      'bin/acabei', '--url', base, 'status',
    ]);
    assert.match(stdout, /no ar/i);
  });
});

const askAuth = { Authorization: `Bearer ${TOKEN}` };

async function waitForPendingQuestion(base) {
  for (let i = 0; i < 80; i += 1) {
    const list = await (await fetch(`${base}/api/questions`, { headers: askAuth })).json();
    const pending = list.questions.find((q) => q.status === 'pending');
    if (pending) return pending;
    await new Promise((resolve) => setTimeout(resolve, 50));
  }
  throw new Error('nenhuma pergunta pendente apareceu');
}

test('cli ask waits for an answer and prints the chosen option', async () => {
  await withHub(async ({ base, questionStore }) => {
    const pending = run(process.execPath, [
      'bin/acabei', '--url', base, '--token', TOKEN, 'ask',
      'Apago a branch?', '--options', 'Pode apagar,Não mexe', '--timeout', '30s',
    ]);
    const question = await waitForPendingQuestion(base);
    assert.equal(question.text, 'Apago a branch?');
    assert.deepEqual(question.options, ['Pode apagar', 'Não mexe']);
    const answer = await fetch(`${base}/api/questions/${question.id}/answer`, {
      method: 'POST',
      headers: { ...askAuth, 'content-type': 'application/json' },
      body: JSON.stringify({ optionIndex: 0, via: 'test' }),
    });
    assert.equal(answer.status, 200);

    const { stdout } = await pending;
    assert.equal(stdout.trim(), 'Pode apagar');
    assert.equal(questionStore.find(question.id).status, 'answered');
  });
});

test('cli ask exits with code 2 when the question expires', async () => {
  await withHub(async ({ base, questionStore }) => {
    const failure = await run(process.execPath, [
      'bin/acabei', '--url', base, '--token', TOKEN, 'ask',
      'Vai responder?', '--timeout', '1s',
    ]).then(() => null, (error) => error);
    assert.ok(failure, 'o CLI deveria sair com erro');
    assert.equal(failure.code, 2);
    assert.match(failure.stderr, /sem resposta/i);
    assert.equal(questionStore.list()[0].status, 'expired');
  });
});

test('cli questions lists answered questions', async () => {
  await withHub(async ({ base }) => {
    const created = await fetch(`${base}/api/questions`, {
      method: 'POST',
      headers: { ...askAuth, 'content-type': 'application/json' },
      body: JSON.stringify({ text: 'Qual nome?', options: ['Ana', 'Bia'] }),
    }).then((r) => r.json());
    await fetch(`${base}/api/questions/${created.question.id}/answer`, {
      method: 'POST',
      headers: { ...askAuth, 'content-type': 'application/json' },
      body: JSON.stringify({ optionIndex: 1 }),
    });
    const { stdout } = await run(process.execPath, [
      'bin/acabei', '--url', base, '--token', TOKEN, 'questions',
    ]);
    assert.match(stdout, /Qual nome\?/);
    assert.match(stdout, /respondida/);
    assert.match(stdout, /Bia/);
  });
});
