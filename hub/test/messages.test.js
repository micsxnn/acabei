import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { MessageStore, MessageValidationError } from '../src/messages.js';

function tempStore(limit = 200) {
  const dir = mkdtempSync(join(tmpdir(), 'acabei-msg-'));
  return {
    store: new MessageStore(join(dir, 'messages.json'), limit),
    cleanup: () => rmSync(dir, { recursive: true, force: true }),
  };
}

test('message store deduplicates by clientId and persists', () => {
  const { store, cleanup } = tempStore();
  try {
    const first = store.add({ clientId: 'a', text: 'oi' });
    const again = store.add({ clientId: 'a', text: 'outro texto' });
    assert.equal(first.duplicate, false);
    assert.equal(again.duplicate, true);
    assert.equal(again.message.id, first.message.id);
    assert.equal(store.count(), 1);

    const reloaded = new MessageStore(store.file, 200);
    assert.equal(reloaded.count(), 1);
    assert.equal(reloaded.list()[0].text, 'oi');
  } finally {
    cleanup();
  }
});

test('claim, deliver and reply are a single state machine', () => {
  const { store, cleanup } = tempStore();
  try {
    const created = store.add({ clientId: 'b', text: 'mude' }).message;
    const claimed = store.claim('cli').message;
    assert.equal(claimed.id, created.id);
    assert.equal(claimed.status, 'claimed');
    assert.equal(store.reply(created.id, 'cedo').error, 'not_delivered');
    const delivered = store.markDelivered(created.id, 'cli').message;
    assert.equal(delivered.status, 'delivered');
    const replied = store.reply(created.id, 'pronto').message;
    assert.equal(replied.status, 'replied');
    assert.equal(replied.reply.text, 'pronto');
    assert.equal(store.markDelivered(created.id, 'cli').duplicate, true);
  } finally {
    cleanup();
  }
});

test('release returns a claimed message to the queue', () => {
  const { store, cleanup } = tempStore();
  try {
    const created = store.add({ clientId: 'c', text: 'x' }).message;
    store.claim('cli');
    const released = store.release(created.id, 'cli').message;
    assert.equal(released.status, 'queued');
    assert.equal(store.claim('outro').message.id, created.id);
  } finally {
    cleanup();
  }
});

test('validation and limit are enforced', () => {
  const { store, cleanup } = tempStore(2);
  try {
    assert.throws(() => store.add({ text: '  ' }), MessageValidationError);
    assert.throws(() => store.add({ text: 'a'.repeat(2001) }), MessageValidationError);
    store.add({ clientId: '1', text: 'um' });
    store.add({ clientId: '2', text: 'dois' });
    store.add({ clientId: '3', text: 'três' });
    assert.deepEqual(store.list().map((m) => m.text), ['dois', 'três']);
  } finally {
    cleanup();
  }
});


test('message store keeps a quote and clears the thread', () => {
  const { store, cleanup } = tempStore();
  try {
    const created = store.add({
      clientId: 'q',
      text: 'faça diferente',
      quote: { id: 'm0', text: 'vou ajustar o layout' },
    }).message;
    assert.equal(created.quote.text, 'vou ajustar o layout');
    assert.equal(store.list()[0].quote.id, 'm0');
    assert.equal(store.clear(), 1);
    assert.equal(store.count(), 0);
  } finally {
    cleanup();
  }
});
