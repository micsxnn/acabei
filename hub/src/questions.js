import { chmodSync, existsSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { randomUUID } from 'node:crypto';

export class QuestionValidationError extends Error {
  constructor(message) {
    super(message);
    this.name = 'QuestionValidationError';
  }
}

export const DEFAULT_TIMEOUT_SEC = 900;
export const MAX_TIMEOUT_SEC = 3600;
const LIMITS = { text: 500, option: 40, answer: 500, project: 200, source: 120, via: 40 };
const MAX_OPTIONS = 2;
const STATUS = new Set(['pending', 'answered', 'expired']);

function text(value, field, max, { required = false } = {}) {
  const clean = typeof value === 'string' ? value.trim() : '';
  if (required && !clean) throw new QuestionValidationError(`${field} é obrigatório`);
  if (clean.length > max) throw new QuestionValidationError(`${field} passa de ${max} caracteres`);
  return clean;
}

function option(value) {
  const clean = typeof value === 'string' ? value.trim() : '';
  if (!clean) throw new QuestionValidationError('opção não pode ser vazia');
  if (clean.length > LIMITS.option) {
    throw new QuestionValidationError(`opção passa de ${LIMITS.option} caracteres`);
  }
  return clean;
}

function copy(question) {
  return {
    ...question,
    options: [...(question.options || [])],
    answer: question.answer ? { ...question.answer } : null,
  };
}

export class QuestionStore {
  constructor(file, limit = 100) {
    this.file = file;
    this.limit = limit;
    this.questions = this.#load();
  }

  #load() {
    if (!existsSync(this.file)) return [];
    try {
      const parsed = JSON.parse(readFileSync(this.file, 'utf8'));
      if (!Array.isArray(parsed)) return [];
      return parsed
        .filter(
          (q) =>
            q &&
            typeof q.id === 'string' &&
            typeof q.text === 'string' &&
            STATUS.has(q.status),
        )
        .map((q) => ({
          ...q,
          options: Array.isArray(q.options) ? q.options.filter((o) => typeof o === 'string') : [],
          answer: q.answer && typeof q.answer.text === 'string' ? q.answer : null,
        }));
    } catch {
      try {
        renameSync(this.file, `${this.file}.corrupt-${Date.now()}`);
      } catch { /* ignore */ }
      return [];
    }
  }

  #save() {
    const tmp = `${this.file}.tmp`;
    writeFileSync(tmp, `${JSON.stringify(this.questions, null, 2)}\n`, { mode: 0o600 });
    renameSync(tmp, this.file);
    try { chmodSync(this.file, 0o600); } catch { /* ignore */ }
  }

  create(input = {}) {
    const questionText = text(input.text, 'text', LIMITS.text, { required: true });
    let options = [];
    if (input.options !== undefined && input.options !== null) {
      if (!Array.isArray(input.options)) {
        throw new QuestionValidationError('options precisa ser uma lista');
      }
      if (input.options.length > MAX_OPTIONS) {
        throw new QuestionValidationError(`options aceita no máximo ${MAX_OPTIONS} opções`);
      }
      options = input.options.map(option);
    }
    let timeoutSec = DEFAULT_TIMEOUT_SEC;
    if (input.timeoutSec !== undefined && input.timeoutSec !== null) {
      const value = Number(input.timeoutSec);
      if (!Number.isInteger(value) || value < 1 || value > MAX_TIMEOUT_SEC) {
        throw new QuestionValidationError(`timeoutSec precisa ser um inteiro entre 1 e ${MAX_TIMEOUT_SEC}`);
      }
      timeoutSec = value;
    }
    const project = input.project === undefined || input.project === null
      ? ''
      : text(input.project, 'project', LIMITS.project);
    const source = input.source === undefined || input.source === null
      ? ''
      : text(input.source, 'source', LIMITS.source);
    const now = Date.now();
    const question = {
      id: randomUUID(),
      text: questionText,
      options,
      project,
      source,
      createdAt: new Date(now).toISOString(),
      expiresAt: new Date(now + timeoutSec * 1000).toISOString(),
      status: 'pending',
      answer: null,
    };
    this.questions.push(question);
    if (this.questions.length > this.limit) {
      this.questions.splice(0, this.questions.length - this.limit);
    }
    this.#save();
    return copy(question);
  }

  list(limit = 50) {
    const size = Math.max(1, Math.min(Number(limit) || 50, this.limit));
    return this.questions.slice(-size).map(copy);
  }

  find(questionId) {
    const question = this.questions.find((q) => q.id === questionId);
    return question ? copy(question) : null;
  }

  pendingCount() {
    return this.questions.filter((q) => q.status === 'pending').length;
  }

  count() {
    return this.questions.length;
  }

  expireDue(now = Date.now()) {
    const expired = [];
    for (const question of this.questions) {
      if (question.status !== 'pending') continue;
      const expiresAt = question.expiresAt ? Date.parse(question.expiresAt) : 0;
      if (!expiresAt || expiresAt <= now) {
        question.status = 'expired';
        question.answer = null;
        expired.push(copy(question));
      }
    }
    if (expired.length) this.#save();
    return expired;
  }

  answer(questionId, input = {}) {
    this.expireDue();
    const question = this.questions.find((q) => q.id === questionId);
    if (!question) return { error: 'not_found' };
    if (question.status === 'answered') {
      return { question: copy(question), duplicate: true };
    }
    if (question.status === 'expired') return { error: 'expired' };

    let answerText;
    let optionIndex = null;
    if (input.optionIndex !== undefined && input.optionIndex !== null) {
      const index = Number(input.optionIndex);
      if (!Number.isInteger(index) || index < 0 || index >= question.options.length) {
        throw new QuestionValidationError('optionIndex inválido');
      }
      optionIndex = index;
      answerText = question.options[index];
    } else {
      answerText = text(input.text, 'text', LIMITS.answer, { required: true });
    }
    const via = input.via === undefined || input.via === null || input.via === ''
      ? 'api'
      : text(input.via, 'via', LIMITS.via);

    question.status = 'answered';
    question.answer = {
      text: answerText,
      optionIndex,
      via,
      createdAt: new Date().toISOString(),
    };
    this.#save();
    return { question: copy(question), duplicate: false };
  }

  clearFinished() {
    const before = this.questions.length;
    this.questions = this.questions.filter((q) => q.status === 'pending');
    const changed = before - this.questions.length;
    if (changed) this.#save();
    return changed;
  }
}
