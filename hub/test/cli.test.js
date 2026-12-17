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
  const hub = createHub({
    config: { token: TOKEN, port: 0, notify: false, version: 'test' },
    store,
    messageStore,
    questionStore: new QuestionStore(join(dir, 'questions.json'), 100),
    notify: async () => {},
    publicDir: join(process.cwd(), 'public'),
  });
  await new Promise((resolve) => hub.server.listen(0, '127.0.0.1', resolve));
  const { port } = hub.server.address();
  try {
    await fn({ base: `http://127.0.0.1:${port}`, store });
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
