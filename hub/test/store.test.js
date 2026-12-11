import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync, statSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { EventStore, ValidationError } from '../src/store.js';
import { loadConfig } from '../src/config.js';

function tempDir() {
  const dir = mkdtempSync(join(tmpdir(), 'acabei-test-'));
  return { dir, cleanup: () => rmSync(dir, { recursive: true, force: true }) };
}

test('config creates a 43-char token and a 600 hub file', () => {
  const { dir, cleanup } = tempDir();
  try {
    const cfg = loadConfig({ dir });
    assert.equal(cfg.token.length, 43);
    const mode = statSync(join(dir, 'hub.json')).mode & 0o777;
    assert.equal(mode, 0o600);
    const again = loadConfig({ dir });
    assert.equal(again.token, cfg.token);
    assert.equal(again.port, 4747);
  } finally {
    cleanup();
  }
});

test('event store persists, reloads and keeps newest first', () => {
  const { dir, cleanup } = tempDir();
  try {
    const file = join(dir, 'events.json');
    const store = new EventStore(file, 500);
    const first = store.add({ kind: 'done', title: 'Build ok', message: 'acabou' });
    const second = store.add({ kind: 'attention', title: 'Preciso de você' });
    assert.equal(store.count(), 2);
    assert.equal(store.list()[0].id, second.id);
    assert.equal(first.readAt, null);
    assert.ok(first.createdAt.endsWith('Z'));

    const reloaded = new EventStore(file, 500);
    assert.equal(reloaded.count(), 2);
    assert.equal(reloaded.list()[1].title, 'Build ok');
  } finally {
    cleanup();
  }
});

test('event store caps history and marks events read', () => {
  const { dir, cleanup } = tempDir();
  try {
    const store = new EventStore(join(dir, 'events.json'), 3);
    for (let i = 0; i < 5; i++) {
      store.add({ kind: 'done', title: `evento ${i}` });
    }
    assert.equal(store.count(), 3);
    assert.deepEqual(store.list().map((e) => e.title), ['evento 4', 'evento 3', 'evento 2']);
    const id = store.list()[1].id;
    const read = store.markRead(id);
    assert.ok(read.readAt);
    assert.equal(store.markAllRead(), 2);
  } finally {
    cleanup();
  }
});

test('event store rejects invalid input', () => {
  const { dir, cleanup } = tempDir();
  try {
    const store = new EventStore(join(dir, 'events.json'), 10);
    assert.throws(() => store.add({ kind: 'x', title: 'oi' }), ValidationError);
    assert.throws(() => store.add({ kind: 'done', title: '   ' }), ValidationError);
    assert.throws(() => store.add({ kind: 'done', title: 'a'.repeat(121) }), ValidationError);
    assert.throws(
      () => store.add({ kind: 'done', title: 'ok', message: 'a'.repeat(2001) }),
      ValidationError,
    );
  } finally {
    cleanup();
  }
});

test('event store normalizes accents and emoji', () => {
  const { dir, cleanup } = tempDir();
  try {
    const store = new EventStore(join(dir, 'events.json'), 10);
    const e = store.add({
      kind: 'attention',
      title: 'Ação necessária 🔔',
      message: 'Acentuação não pode quebrar o JSON.',
      project: 'acabei',
      source: 'opencode',
    });
    assert.equal(e.title, 'Ação necessária 🔔');
    assert.equal(e.project, 'acabei');
  } finally {
    cleanup();
  }
});
