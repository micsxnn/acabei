import { chmodSync, existsSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { randomUUID } from 'node:crypto';

export class ValidationError extends Error {
  constructor(message) {
    super(message);
    this.name = 'ValidationError';
  }
}

const KINDS = new Set(['done', 'attention']);
const LIMITS = { title: 120, message: 2000, project: 60, source: 60 };

function text(value, field, max, { required = false } = {}) {
  const clean = typeof value === 'string' ? value.trim() : '';
  if (required && !clean) throw new ValidationError(`${field} é obrigatório`);
  if (clean.length > max) throw new ValidationError(`${field} passa de ${max} caracteres`);
  return clean;
}

export class EventStore {
  constructor(file, limit = 500) {
    this.file = file;
    this.limit = limit;
    this.events = this.#load();
  }

  #load() {
    if (!existsSync(this.file)) return [];
    try {
      const parsed = JSON.parse(readFileSync(this.file, 'utf8'));
      if (!Array.isArray(parsed)) return [];
      return parsed.filter((e) => e && typeof e.id === 'string' && typeof e.title === 'string');
    } catch {
      // Histórico corrompido não pode impedir o hub de subir.
      try {
        renameSync(this.file, `${this.file}.corrupt-${Date.now()}`);
      } catch { /* ignore */ }
      return [];
    }
  }

  #save() {
    const tmp = `${this.file}.tmp`;
    writeFileSync(tmp, `${JSON.stringify(this.events, null, 2)}\n`, { mode: 0o600 });
    renameSync(tmp, this.file);
    try { chmodSync(this.file, 0o600); } catch { /* best effort */ }
  }

  add(input = {}) {
    const kind = KINDS.has(input.kind) ? input.kind : null;
    if (!kind) throw new ValidationError('kind deve ser done ou attention');
    const event = {
      id: randomUUID(),
      kind,
      title: text(input.title, 'title', LIMITS.title, { required: true }),
      message: text(input.message, 'message', LIMITS.message),
      project: text(input.project, 'project', LIMITS.project),
      source: text(input.source, 'source', LIMITS.source),
      createdAt: new Date().toISOString(),
      readAt: null,
    };
    this.events.unshift(event);
    if (this.events.length > this.limit) this.events.length = this.limit;
    this.#save();
    return { ...event };
  }

  list(limit = 100) {
    const size = Math.max(0, Math.min(Number(limit) || 100, this.limit));
    return this.events.slice(0, size).map((e) => ({ ...e }));
  }

  count() {
    return this.events.length;
  }

  unread() {
    return this.events.reduce((total, e) => total + (e.readAt ? 0 : 1), 0);
  }

  markRead(id) {
    const event = this.events.find((e) => e.id === id);
    if (!event) return null;
    if (!event.readAt) {
      event.readAt = new Date().toISOString();
      this.#save();
    }
    return { ...event };
  }

  markAllRead() {
    const now = new Date().toISOString();
    let changed = 0;
    for (const event of this.events) {
      if (!event.readAt) {
        event.readAt = now;
        changed += 1;
      }
    }
    if (changed) this.#save();
    return changed;
  }

  clear() {
    const changed = this.events.length;
    this.events = [];
    if (changed) this.#save();
    return changed;
  }
}
