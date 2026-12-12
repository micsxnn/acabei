import { chmodSync, existsSync, readFileSync, renameSync, writeFileSync } from 'node:fs';
import { randomUUID } from 'node:crypto';

export class MessageValidationError extends Error {
  constructor(message) {
    super(message);
    this.name = 'MessageValidationError';
  }
}

const LIMITS = { text: 2000, clientId: 120, agent: 120 };
const STATUS = new Set(['queued', 'claimed', 'delivered', 'replied']);

function text(value, field, max, { required = false } = {}) {
  const clean = typeof value === 'string' ? value.trim() : '';
  if (required && !clean) throw new MessageValidationError(`${field} é obrigatório`);
  if (clean.length > max) throw new MessageValidationError(`${field} passa de ${max} caracteres`);
  return clean;
}

function id(value, field) {
  const clean = text(value, field, LIMITS[field] || 120, { required: true });
  if (!/^[A-Za-z0-9:_\-.]{1,120}$/.test(clean)) {
    throw new MessageValidationError(`${field} tem caracteres inválidos`);
  }
  return clean;
}

export class MessageStore {
  constructor(file, limit = 200) {
    this.file = file;
    this.limit = limit;
    this.messages = this.#load();
  }

  #load() {
    if (!existsSync(this.file)) return [];
    try {
      const parsed = JSON.parse(readFileSync(this.file, 'utf8'));
      if (!Array.isArray(parsed)) return [];
      return parsed.filter(
        (m) => m && typeof m.id === 'string' && typeof m.text === 'string' && STATUS.has(m.status),
      );
    } catch {
      try {
        renameSync(this.file, `${this.file}.corrupt-${Date.now()}`);
      } catch { /* ignore */ }
      return [];
    }
  }

  #save() {
    const tmp = `${this.file}.tmp`;
    writeFileSync(tmp, `${JSON.stringify(this.messages, null, 2)}\n`, { mode: 0o600 });
    renameSync(tmp, this.file);
    try { chmodSync(this.file, 0o600); } catch { /* ignore */ }
  }

  add(input = {}) {
    const clientId = input.clientId
      ? text(input.clientId, 'clientId', LIMITS.clientId)
      : randomUUID();
    const existing = this.messages.find((m) => m.clientId === clientId);
    if (existing) return { message: { ...existing }, duplicate: true };

    const quote = input.quote && typeof input.quote === 'object'
      ? {
          id: typeof input.quote.id === 'string' ? input.quote.id.slice(0, 120) : null,
          text: text(input.quote.text, 'quote', 300, { required: true }),
        }
      : null;
    const message = {
      id: randomUUID(),
      clientId,
      text: text(input.text, 'text', LIMITS.text, { required: true }),
      quote,
      createdAt: new Date().toISOString(),
      status: 'queued',
      claimedBy: null,
      claimedAt: null,
      deliveredAt: null,
      reply: null,
    };
    this.messages.push(message);
    if (this.messages.length > this.limit) {
      this.messages.splice(0, this.messages.length - this.limit);
    }
    this.#save();
    return { message: { ...message }, duplicate: false };
  }

  list(limit = 100) {
    const size = Math.max(1, Math.min(Number(limit) || 100, this.limit));
    return this.messages.slice(-size).map((m) => ({ ...m, reply: m.reply ? { ...m.reply } : null }));
  }

  find(messageId) {
    return this.messages.find((m) => m.id === messageId) || null;
  }

  #requeueExpired(now = Date.now(), leaseMs = 20_000) {
    const requeued = [];
    for (const message of this.messages) {
      if (message.status !== 'claimed') continue;
      const claimedAt = message.claimedAt ? Date.parse(message.claimedAt) : 0;
      if (!claimedAt || now - claimedAt > leaseMs) {
        message.status = 'queued';
        message.claimedBy = null;
        message.claimedAt = null;
        requeued.push({ ...message });
      }
    }
    if (requeued.length) this.#save();
    return requeued;
  }

  claim(agent, leaseMs = 20_000) {
    const cleanAgent = id(agent, 'agent');
    const requeued = this.#requeueExpired(Date.now(), leaseMs);
    const message = this.messages.find((m) => m.status === 'queued');
    if (!message) return { message: null, requeued };
    message.status = 'claimed';
    message.claimedBy = cleanAgent;
    message.claimedAt = new Date().toISOString();
    this.#save();
    return { message: { ...message }, requeued };
  }

  release(messageId, agent) {
    const message = this.find(messageId);
    if (!message) return { error: 'not_found' };
    if (message.status === 'replied' || message.status === 'delivered') {
      return { message: { ...message } };
    }
    if (message.status !== 'claimed' || message.claimedBy !== agent) {
      return { error: 'not_claimed' };
    }
    message.status = 'queued';
    message.claimedBy = null;
    message.claimedAt = null;
    this.#save();
    return { message: { ...message } };
  }

  markDelivered(messageId, agent) {
    const message = this.find(messageId);
    if (!message) return { error: 'not_found' };
    if (message.status === 'replied' || message.status === 'delivered') {
      return { message: { ...message }, duplicate: true };
    }
    if (message.status !== 'claimed' || message.claimedBy !== agent) {
      return { error: 'not_claimed' };
    }
    message.status = 'delivered';
    message.deliveredAt = new Date().toISOString();
    this.#save();
    return { message: { ...message }, duplicate: false };
  }

  reply(messageId, replyText) {
    const message = this.find(messageId);
    if (!message) return { error: 'not_found' };
    if (message.status === 'replied') {
      return { message: { ...message }, duplicate: true };
    }
    if (message.status !== 'delivered') {
      return { error: 'not_delivered' };
    }
    message.status = 'replied';
    message.reply = {
      text: text(replyText, 'reply', LIMITS.text, { required: true }),
      createdAt: new Date().toISOString(),
    };
    this.#save();
    return { message: { ...message }, duplicate: false };
  }

  count() {
    return this.messages.length;
  }

  clear() {
    const changed = this.messages.length;
    this.messages = [];
    if (changed) this.#save();
    return changed;
  }
}
