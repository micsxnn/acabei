import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, readdirSync, readFileSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import {
  DEFAULT_TIMEOUT_SEC,
  QuestionStore,
  QuestionValidationError,
} from '../src/questions.js';

function withStore(fn, limit = 100) {
  const dir = mkdtempSync(join(tmpdir(), 'acabei-q-'));
  const file = join(dir, 'questions.json');
  try {
    return fn(new QuestionStore(file, limit), { dir, file });
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

test('create validates text, options and timeout', () => {
  withStore((store) => {
    assert.throws(() => store.create({}), QuestionValidationError);
    assert.throws(() => store.create({ text: '   ' }), QuestionValidationError);
    assert.throws(() => store.create({ text: 'x'.repeat(501) }), QuestionValidationError);
    assert.throws(() => store.create({ text: 'ok', options: 'A,B' }), QuestionValidationError);
    assert.throws(() => store.create({ text: 'ok', options: ['A', 'B', 'C'] }), QuestionValidationError);
    assert.throws(() => store.create({ text: 'ok', options: [''] }), QuestionValidationError);
    assert.throws(() => store.create({ text: 'ok', options: ['x'.repeat(41)] }), QuestionValidationError);
    assert.throws(() => store.create({ text: 'ok', timeoutSec: 0 }), QuestionValidationError);
    assert.throws(() => store.create({ text: 'ok', timeoutSec: 3601 }), QuestionValidationError);
    assert.throws(() => store.create({ text: 'ok', timeoutSec: 1.5 }), QuestionValidationError);
  });
});

test('create stores a pending question with a deadline', () => {
  withStore((store) => {
    const before = Date.now();
    const question = store.create({
      text: '  Apago a branch?  ',
      options: [' Pode ', 'Não mexe'],
      project: 'acabei',
      source: 'cli',
      timeoutSec: 60,
    });
    assert.equal(question.text, 'Apago a branch?');
    assert.deepEqual(question.options, ['Pode', 'Não mexe']);
    assert.equal(question.project, 'acabei');
    assert.equal(question.source, 'cli');
    assert.equal(question.status, 'pending');
    assert.equal(question.answer, null);
    assert.ok(question.id);
    const delta = Date.parse(question.expiresAt) - before;
    assert.ok(delta >= 59_000 && delta <= 62_000, `deadline inesperado: ${delta}`);

    const defaulted = store.create({ text: 'Sem prazo curto' });
    assert.deepEqual(defaulted.options, []);
    const defaultDelta = Date.parse(defaulted.expiresAt) - Date.now();
    assert.ok(Math.abs(defaultDelta - DEFAULT_TIMEOUT_SEC * 1000) < 2000);
  });
});

test('answer accepts an option, free text, and is idempotent', () => {
  withStore((store) => {
    const withOption = store.create({ text: 'Qual?', options: ['A', 'B'] });
    const first = store.answer(withOption.id, { optionIndex: 1, via: 'notification' });
    assert.equal(first.duplicate, false);
    assert.equal(first.question.status, 'answered');
    assert.equal(first.question.answer.text, 'B');
    assert.equal(first.question.answer.optionIndex, 1);
    assert.equal(first.question.answer.via, 'notification');
    assert.ok(first.question.answer.createdAt);

    const second = store.answer(withOption.id, { text: 'outra resposta' });
    assert.equal(second.duplicate, true);
    assert.equal(second.question.answer.text, 'B');

    const free = store.create({ text: 'Nome?', options: ['A', 'B'] });
    const answered = store.answer(free.id, { text: '  Maria  ', via: 'app' });
    assert.equal(answered.question.answer.text, 'Maria');
    assert.equal(answered.question.answer.optionIndex, null);

    const pending = store.create({ text: 'Outra' });
    assert.throws(() => store.answer(pending.id, {}), QuestionValidationError);
    assert.throws(() => store.answer(pending.id, { text: 'x'.repeat(501) }), QuestionValidationError);
    const options = store.create({ text: 'Opções', options: ['A'] });
    assert.throws(() => store.answer(options.id, { optionIndex: 2 }), QuestionValidationError);
    assert.throws(() => store.answer(options.id, { optionIndex: -1 }), QuestionValidationError);
    assert.deepEqual(store.answer('nao-existe', { text: 'oi' }), { error: 'not_found' });
  });
});

test('expired questions reject answers and expire only once', () => {
  withStore((store) => {
    const question = store.create({ text: 'Ainda?', timeoutSec: 1 });
    const expired = store.expireDue(Date.now() + 5000);
    assert.equal(expired.length, 1);
    assert.equal(expired[0].id, question.id);
    assert.equal(expired[0].status, 'expired');
    assert.equal(store.expireDue(Date.now() + 5000).length, 0);
    assert.deepEqual(store.answer(question.id, { text: 'tarde' }), { error: 'expired' });
    assert.equal(store.pendingCount(), 0);
  });
});

test('persists questions and recovers from a corrupt file', () => {
  const dir = mkdtempSync(join(tmpdir(), 'acabei-q-'));
  const file = join(dir, 'questions.json');
  try {
    const store = new QuestionStore(file, 100);
    const question = store.create({ text: 'Persistente?', options: ['sim', 'não'] });
    store.answer(question.id, { optionIndex: 0 });
    const loaded = new QuestionStore(file, 100);
    assert.equal(loaded.count(), 1);
    assert.equal(loaded.find(question.id).answer.text, 'sim');
    assert.equal(statSync(file).mode & 0o777, 0o600);

    writeFileSync(file, '{corrompido');
    const recovered = new QuestionStore(file, 100);
    assert.equal(recovered.count(), 0);
    assert.ok(readdirSync(dir).some((name) => name.startsWith('questions.json.corrupt-')));
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});

test('history is capped and clearFinished keeps pending questions', () => {
  withStore((store) => {
    const first = store.create({ text: 'primeira' });
    store.answer(first.id, { text: 'feito' });
    const second = store.create({ text: 'segunda' });
    store.answer(second.id, { text: 'feito' });
    const pending = store.create({ text: 'pendente' });

    assert.equal(store.clearFinished(), 2);
    const remaining = store.list();
    assert.equal(remaining.length, 1);
    assert.equal(remaining[0].id, pending.id);
    assert.equal(store.clearFinished(), 0);
  });

  withStore((store) => {
    store.create({ text: 'um' });
    store.create({ text: 'dois' });
    const three = store.create({ text: 'três' });
    const all = store.list();
    assert.equal(all.length, 2);
    assert.equal(all[1].id, three.id);
    assert.equal(all[0].text, 'dois');
  }, 2);
});

test('list returns copies and respects the requested limit', () => {
  withStore((store) => {
    for (let i = 0; i < 5; i += 1) store.create({ text: `pergunta ${i}`, options: ['a'] });
    const page = store.list(3);
    assert.equal(page.length, 3);
    assert.equal(page[0].text, 'pergunta 2');
    assert.equal(page[2].text, 'pergunta 4');
    page[0].options.push('mutou');
    assert.equal(store.list(3)[0].options.length, 1);
  });
});
