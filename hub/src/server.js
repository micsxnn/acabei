import http from 'node:http';
import { readFile } from 'node:fs/promises';
import { extname, join, normalize } from 'node:path';
import { createHash, timingSafeEqual } from 'node:crypto';
import { WebSocket, WebSocketServer } from 'ws';
import QRCode from 'qrcode';
import { ValidationError } from './store.js';
import { MessageValidationError } from './messages.js';
import { QuestionValidationError } from './questions.js';

const MAX_BODY = 64 * 1024;
const AUTH_WINDOW_MS = 10 * 60 * 1000;
const AUTH_MAX_FAILURES = 10;
const AUTH_BLOCK_MS = 10 * 60 * 1000;
const AUTH_TRACK_LIMIT = 5000;
const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.woff2': 'font/woff2',
  '.png': 'image/png',
  '.ico': 'image/x-icon',
};

function sameToken(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string' || !a || !b) return false;
  const ha = createHash('sha256').update(a).digest();
  const hb = createHash('sha256').update(b).digest();
  return timingSafeEqual(ha, hb);
}

function json(res, status, body) {
  const data = JSON.stringify(body);
  res.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'content-length': Buffer.byteLength(data),
    'cache-control': 'no-store',
  });
  res.end(data);
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    const declared = Number(req.headers['content-length']);
    if (Number.isFinite(declared) && declared > MAX_BODY) {
      const error = new Error('payload grande demais');
      error.status = 413;
      reject(error);
      return;
    }
    const chunks = [];
    let size = 0;
    let done = false;
    req.on('data', (chunk) => {
      if (done) return;
      size += chunk.length;
      if (size > MAX_BODY) {
        done = true;
        const error = new Error('payload grande demais');
        error.status = 413;
        reject(error);
        req.pause();
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => {
      if (!done) resolve(Buffer.concat(chunks).toString('utf8'));
    });
    req.on('error', reject);
  });
}

export function createHub({ config, store, messageStore, questionStore, notify = async () => {}, publicDir, apkPath, updatePath, remote = null, ipv6Provider = () => [] }) {
  if (!publicDir) throw new Error('publicDir é obrigatório');
  if (!messageStore) throw new Error('messageStore é obrigatório');
  if (!questionStore) throw new Error('questionStore é obrigatório');
  const clients = new Set();
  const version = config.version || '1.4.0';
  const features = ['events', 'messages', 'questions', 'sounds', 'updates', 'remote'];
  // trava de força bruta por IP: depois de algumas tentativas erradas de
  // token, o IP fica de fora por um tempo (o hub agora fica exposto à internet)
  const authFailures = new Map();
  const peerIp = (req) => (req?.socket?.remoteAddress || '?').replace(/^::ffff:/, '');
  const isBlocked = (ip) => {
    const entry = authFailures.get(ip);
    return Boolean(entry?.blockedUntil && entry.blockedUntil > Date.now());
  };
  const recordAuthFailure = (ip) => {
    if (authFailures.size > AUTH_TRACK_LIMIT) authFailures.clear();
    const now = Date.now();
    const entry = authFailures.get(ip) || { count: 0, firstAt: now, blockedUntil: 0 };
    if (now - entry.firstAt > AUTH_WINDOW_MS) {
      entry.count = 0;
      entry.firstAt = now;
    }
    entry.count += 1;
    if (entry.count >= AUTH_MAX_FAILURES) {
      entry.blockedUntil = now + AUTH_BLOCK_MS;
      entry.count = 0;
    }
    authFailures.set(ip, entry);
    return entry;
  };
  const clearAuthFailures = (ip) => authFailures.delete(ip);
  const presence = {
    agent: null,
    active: false,
    sessionID: null,
    project: null,
    lastSeen: null,
  };
  const agentState = () => ({
    ...presence,
    online: presence.lastSeen
      ? Date.now() - Date.parse(presence.lastSeen) < 15_000
      : false,
  });

  const remoteInfo = () => {
    if (!remote) return null;
    const snapshot = remote.state();
    if (!snapshot || snapshot.status === 'disabled') return null;
    return snapshot;
  };

  const pairUri = () => {
    const base = (config.publicUrl || `http://${config.host || '127.0.0.1'}:${config.port}`).replace(/\/$/, '');
    const host = base.replace(/^https?:\/\//, '').split(':')[0];
    const port = config.publicPort || config.port;
    const info = remoteInfo();
    const params = [
      `host=${encodeURIComponent(host)}`,
      `port=${port}`,
      `token=${encodeURIComponent(config.token)}`,
    ];
    if (info?.status === 'active' && info.wanIp) {
      params.push(`publicHost=${encodeURIComponent(info.wanIp)}`);
      params.push(`publicPort=${info.externalPort}`);
    }
    // IPv6 direto entra no QR mesmo sem UPnP funcionando: é o caminho de
    // fora sem servidor nem terceiros quando o IPv4 está atrás de NAT/CGNAT
    let ipv6 = Array.isArray(info?.ipv6)
      ? info.ipv6.filter((item) => typeof item === 'string' && item.trim())
      : [];
    const bindAllowsDirect = !config.bind || config.bind === '0.0.0.0' || config.bind === '::';
    if (!ipv6.length && bindAllowsDirect) {
      try {
        ipv6 = (ipv6Provider() || [])
          .filter((item) => typeof item === 'string' && item.trim())
          .map((item) => item.trim())
          .slice(0, 2);
      } catch {
        ipv6 = [];
      }
    }
    if (ipv6.length) params.push(`ipv6=${encodeURIComponent(ipv6.join(','))}`);
    return `acabei://pair?${params.join('&')}`;
  };

  let qrCache = null;
  const pairQr = async () => {
    if (!qrCache) {
      qrCache = await QRCode.toString(pairUri(), {
        type: 'svg',
        margin: 1,
        width: 240,
        color: { dark: '#211A16', light: '#FFF7F0' },
      });
    }
    return qrCache;
  };

  const broadcast = (message) => {
    const data = JSON.stringify(message);
    for (const client of clients) {
      if (client.readyState === WebSocket.OPEN) client.send(data);
    }
  };

  // long-poll do Ask: cada pergunta tem um conjunto de esperas acordadas
  // quando ela é respondedida, expira ou o hub fecha
  const questionWaiters = new Map();
  const waitForQuestion = (id, timeoutMs, res) => new Promise((resolve) => {
    let waiters = questionWaiters.get(id);
    if (!waiters) {
      waiters = new Set();
      questionWaiters.set(id, waiters);
    }
    const finish = () => {
      clearTimeout(timer);
      res.off('close', finish);
      waiters.delete(finish);
      if (!waiters.size) questionWaiters.delete(id);
      resolve();
    };
    const timer = setTimeout(finish, timeoutMs);
    waiters.add(finish);
    res.once('close', finish);
  });
  const resolveQuestionWaiters = (id) => {
    const waiters = questionWaiters.get(id);
    if (!waiters) return;
    for (const finish of [...waiters]) finish();
  };
  const resolveAllQuestionWaiters = () => {
    for (const id of [...questionWaiters.keys()]) resolveQuestionWaiters(id);
  };
  const flushExpiredQuestions = () => {
    const expired = questionStore.expireDue();
    for (const question of expired) {
      broadcast({ type: 'question-expired', question });
      resolveQuestionWaiters(question.id);
    }
    return expired;
  };
  const questionExpiryTimer = setInterval(flushExpiredQuestions, 1000);
  questionExpiryTimer.unref?.();

  const authorized = (req) => {
    const header = req.headers.authorization || '';
    return sameToken(header.replace(/^Bearer\s+/i, ''), config.token);
  };

  const bodyJson = async (req, res) => {
    try {
      return JSON.parse(await readBody(req));
    } catch (error) {
      if (error.status === 413) {
        json(res, 413, { error: error.message });
      } else {
        json(res, 400, { error: 'JSON inválido' });
      }
      return null;
    }
  };

  const server = http.createServer(async (req, res) => {
    const url = new URL(req.url || '/', `http://${req.headers.host || 'acabei.local'}`);
    const path = url.pathname;
    const ip = peerIp(req);

    if (isBlocked(ip)) {
      json(res, 429, { error: 'muitas tentativas inválidas — tente de novo mais tarde' });
      return;
    }

    try {
      if (path === '/api/health') {
        json(res, 200, {
          ok: true,
          name: 'acabei',
          version,
          features,
          events: store.count(),
          unread: store.unread(),
          messages: messageStore.count(),
          questions: questionStore.pendingCount(),
          remote: remoteInfo(),
        });
        return;
      }

      if (path === '/apk') {
        await serveApk(res);
        return;
      }

      if (path.startsWith('/api/')) {
        if (!authorized(req)) {
          recordAuthFailure(ip);
          json(res, 401, { error: 'token inválido' });
          return;
        }
        clearAuthFailures(ip);
      }

      if (path === '/api/state' && req.method === 'GET') {
        flushExpiredQuestions();
        json(res, 200, {
          events: store.list(100),
          unread: store.unread(),
          messages: messageStore.list(100),
          questions: questionStore.list(50),
          agent: agentState(),
          features,
          clients: clients.size,
          remote: remoteInfo(),
          pair: { uri: pairUri(), qrSvg: await pairQr() },
          server: { version, port: config.port },
        });
        return;
      }

      if (path === '/api/update' && req.method === 'GET') {
        try {
          if (!updatePath) throw new Error('sem manifesto');
          const manifest = JSON.parse(await readFile(updatePath, 'utf8'));
          const base = (config.publicUrl || `http://${config.host || '127.0.0.1'}:${config.port}`).replace(/\/$/, '');
          json(res, 200, {
            ...manifest,
            url: `${base}/apk`,
          });
        } catch {
          json(res, 404, { error: 'nenhuma atualização publicada' });
        }
        return;
      }

      if (path === '/api/messages' && req.method === 'GET') {
        const limit = Number(url.searchParams.get('limit') || 100);
        json(res, 200, { messages: messageStore.list(limit) });
        return;
      }

      if (path === '/api/messages' && req.method === 'DELETE') {
        const changed = messageStore.clear();
        broadcast({ type: 'messages-cleared' });
        json(res, 200, { changed });
        return;
      }

      if (path === '/api/messages' && req.method === 'POST') {
        const payload = await bodyJson(req, res);
        if (!payload) return;
        let result;
        try {
          result = messageStore.add(payload);
        } catch (error) {
          if (error instanceof MessageValidationError) {
            json(res, 422, { error: error.message });
            return;
          }
          throw error;
        }
        if (!result.duplicate) {
          broadcast({ type: 'message', message: result.message });
        }
        json(res, result.duplicate ? 200 : 201, result);
        return;
      }

      if (path === '/api/messages/claim' && req.method === 'POST') {
        const payload = await bodyJson(req, res);
        if (!payload) return;
        let result;
        try {
          result = messageStore.claim(payload.agent);
        } catch (error) {
          if (error instanceof MessageValidationError) {
            json(res, 422, { error: error.message });
            return;
          }
          throw error;
        }
        for (const message of result.requeued) {
          broadcast({ type: 'message-status', id: message.id, status: 'queued', message });
        }
        if (!result.message) {
          res.writeHead(204);
          res.end();
          return;
        }
        broadcast({ type: 'message-status', id: result.message.id, status: 'claimed', message: result.message });
        json(res, 200, { message: result.message });
        return;
      }

      const messageAction = path.match(/^\/api\/messages\/([^/]+)\/(delivered|reply|release)$/);
      if (messageAction && req.method === 'POST') {
        const messageId = decodeURIComponent(messageAction[1]);
        const action = messageAction[2];
        const payload = await bodyJson(req, res);
        if (!payload) return;
        let result;
        try {
          if (action === 'delivered') {
            result = messageStore.markDelivered(messageId, payload.agent);
          } else if (action === 'reply') {
            result = messageStore.reply(messageId, payload.text);
          } else {
            result = messageStore.release(messageId, payload.agent);
          }
        } catch (error) {
          if (error instanceof MessageValidationError) {
            json(res, 422, { error: error.message });
            return;
          }
          throw error;
        }
        if (result.error === 'not_found') {
          json(res, 404, { error: 'mensagem não encontrada' });
          return;
        }
        if (result.error === 'not_claimed' || result.error === 'not_delivered') {
          json(res, 409, { error: result.error });
          return;
        }
        if (action === 'reply') {
          broadcast({ type: 'reply', message: result.message });
        } else {
          broadcast({
            type: 'message-status',
            id: result.message.id,
            status: result.message.status,
            message: result.message,
          });
        }
        json(res, 200, result);
        return;
      }

      if (path === '/api/questions' && req.method === 'GET') {
        flushExpiredQuestions();
        const limit = Number(url.searchParams.get('limit') || 50);
        json(res, 200, { questions: questionStore.list(limit) });
        return;
      }

      if (path === '/api/questions' && req.method === 'DELETE') {
        flushExpiredQuestions();
        const changed = questionStore.clearFinished();
        broadcast({ type: 'questions-cleared' });
        json(res, 200, { changed });
        return;
      }

      if (path === '/api/questions' && req.method === 'POST') {
        const payload = await bodyJson(req, res);
        if (!payload) return;
        let question;
        try {
          question = questionStore.create(payload);
        } catch (error) {
          if (error instanceof QuestionValidationError) {
            json(res, 422, { error: error.message });
            return;
          }
          throw error;
        }
        broadcast({ type: 'question', question });
        Promise.resolve(notify({
          kind: 'attention',
          title: 'O agente pergunta',
          message: [question.text, question.options.join(' / ')].filter(Boolean).join('\n'),
          project: question.project,
          source: question.source,
          id: question.id,
        })).catch((error) => {
          console.error('[acabei] notificação do desktop falhou:', error.message);
        });
        json(res, 201, { question });
        return;
      }

      const questionAction = path.match(/^\/api\/questions\/([^/]+)\/(wait|answer)$/);
      if (questionAction) {
        const questionId = decodeURIComponent(questionAction[1]);
        const action = questionAction[2];
        if (action === 'wait' && req.method === 'GET') {
          flushExpiredQuestions();
          let question = questionStore.find(questionId);
          if (!question) {
            json(res, 404, { error: 'pergunta não encontrada' });
            return;
          }
          if (question.status === 'pending') {
            const requested = Number(url.searchParams.get('timeout') || 25);
            const timeoutSec = Number.isFinite(requested)
              ? Math.max(1, Math.min(requested, 30))
              : 25;
            await waitForQuestion(questionId, timeoutSec * 1000, res);
            if (res.writableEnded || res.destroyed) return;
            flushExpiredQuestions();
            question = questionStore.find(questionId);
            if (!question) {
              json(res, 404, { error: 'pergunta não encontrada' });
              return;
            }
          }
          json(res, 200, { question });
          return;
        }
        if (action === 'answer' && req.method === 'POST') {
          const payload = await bodyJson(req, res);
          if (!payload) return;
          flushExpiredQuestions();
          const beforeStatus = questionStore.find(questionId)?.status;
          let result;
          try {
            result = questionStore.answer(questionId, payload);
          } catch (error) {
            if (error instanceof QuestionValidationError) {
              json(res, 422, { error: error.message });
              return;
            }
            throw error;
          }
          if (result.error === 'not_found') {
            json(res, 404, { error: 'pergunta não encontrada' });
            return;
          }
          if (result.error === 'expired') {
            if (beforeStatus !== 'expired') {
              const current = questionStore.find(questionId);
              if (current?.status === 'expired') {
                broadcast({ type: 'question-expired', question: current });
                resolveQuestionWaiters(questionId);
              }
            }
            json(res, 409, { error: 'expired' });
            return;
          }
          if (!result.duplicate) {
            broadcast({ type: 'question-answered', question: result.question });
            resolveQuestionWaiters(result.question.id);
          }
          json(res, 200, result);
          return;
        }
      }

      const questionMatch = path.match(/^\/api\/questions\/([^/]+)$/);
      if (questionMatch && req.method === 'GET') {
        flushExpiredQuestions();
        const question = questionStore.find(decodeURIComponent(questionMatch[1]));
        if (!question) {
          json(res, 404, { error: 'pergunta não encontrada' });
          return;
        }
        json(res, 200, { question });
        return;
      }

      if (path === '/api/agent/status' && req.method === 'GET') {
        json(res, 200, agentState());
        return;
      }

      if (path === '/api/agent/status' && req.method === 'POST') {
        const payload = await bodyJson(req, res);
        if (!payload) return;
        const agent = typeof payload.agent === 'string' ? payload.agent.trim() : '';
        if (!agent) {
          json(res, 422, { error: 'agent é obrigatório' });
          return;
        }
        presence.agent = agent.slice(0, 120);
        presence.active = payload.active === true;
        presence.sessionID = typeof payload.sessionID === 'string' ? payload.sessionID.slice(0, 160) : null;
        presence.project = typeof payload.project === 'string' ? payload.project.slice(0, 200) : null;
        presence.lastSeen = new Date().toISOString();
        broadcast({ type: 'agent', agent: agentState() });
        json(res, 200, agentState());
        return;
      }

      if (path === '/api/events' && req.method === 'GET') {
        const limit = Number(url.searchParams.get('limit') || 100);
        json(res, 200, { events: store.list(limit), unread: store.unread() });
        return;
      }

      if (path === '/api/events' && req.method === 'POST') {
        let payload;
        try {
          payload = JSON.parse(await readBody(req));
        } catch (error) {
          if (error.status === 413) {
            json(res, 413, { error: error.message });
            return;
          }
          json(res, 400, { error: 'JSON inválido' });
          return;
        }
        let event;
        try {
          event = store.add(payload);
        } catch (error) {
          if (error instanceof ValidationError) {
            json(res, 422, { error: error.message });
            return;
          }
          throw error;
        }
        broadcast({ type: 'event', event });
        Promise.resolve(notify(event)).catch((error) => {
          console.error('[acabei] notificação do desktop falhou:', error.message);
        });
        json(res, 201, { event });
        return;
      }

      const readMatch = path.match(/^\/api\/events\/([^/]+)\/read$/);
      if (readMatch && req.method === 'POST') {
        const event = store.markRead(decodeURIComponent(readMatch[1]));
        if (!event) {
          json(res, 404, { error: 'evento não encontrado' });
          return;
        }
        broadcast({ type: 'read', id: event.id, readAt: event.readAt });
        json(res, 200, { event });
        return;
      }

      if (path === '/api/events/read-all' && req.method === 'POST') {
        const changed = store.markAllRead();
        broadcast({ type: 'read-all', changed });
        json(res, 200, { changed });
        return;
      }

      if (path === '/api/events' && req.method === 'DELETE') {
        const changed = store.clear();
        broadcast({ type: 'clear' });
        json(res, 200, { changed });
        return;
      }

      if (path === '/api/pair' && req.method === 'GET') {
        json(res, 200, { uri: pairUri(), qrSvg: await pairQr(), host: pairUri() });
        return;
      }

      if (path.startsWith('/api/')) {
        json(res, 404, { error: 'rota não encontrada' });
        return;
      }

      await serveStatic(req, res, path);
    } catch (error) {
      console.error('[acabei] erro:', error);
      if (!res.headersSent) json(res, 500, { error: 'erro interno' });
      else res.end();
    }
  });

  async function serveApk(res) {
    let data;
    try {
      if (!apkPath) throw new Error('APK não configurado');
      data = await readFile(apkPath);
    } catch {
      res.writeHead(404, { 'content-type': 'text/plain; charset=utf-8' });
      res.end('APK ainda não disponível neste hub.');
      return;
    }
    res.writeHead(200, {
      'content-type': 'application/vnd.android.package-archive',
      'content-length': data.length,
      'content-disposition': 'attachment; filename="acabei.apk"',
      'cache-control': 'no-store',
    });
    res.end(data);
  }

  async function serveStatic(req, res, path) {
    let file;
    if (path === '/') file = 'index.html';
    else if (path === '/styles.css') file = 'styles.css';
    else if (path === '/app.js') file = 'app.js';
    else if (path === '/icon.svg') file = 'icon.svg';
    else {
      const font = path.match(/^\/fonts\/([a-z0-9-]+\.woff2)$/);
      if (font) file = join('fonts', font[1]);
    }
    if (!file) {
      res.writeHead(404);
      res.end('não encontrado');
      return;
    }
    const safe = normalize(join(publicDir, file));
    if (!safe.startsWith(normalize(publicDir))) {
      res.writeHead(404);
      res.end('não encontrado');
      return;
    }
    let data;
    try {
      data = await readFile(safe);
    } catch {
      res.writeHead(404);
      res.end('não encontrado');
      return;
    }
    const immutable = file.startsWith('fonts/');
    res.writeHead(200, {
      'content-type': MIME[extname(file)] || 'application/octet-stream',
      'content-length': data.length,
      'cache-control': immutable ? 'public, max-age=86400' : 'no-store',
    });
    res.end(data);
  }

  const wss = new WebSocketServer({ noServer: true });

  server.on('upgrade', (req, socket, head) => {
    const ip = peerIp(req);
    if (isBlocked(ip)) {
      socket.destroy();
      return;
    }
    const url = new URL(req.url || '/', 'http://acabei.local');
    if (url.pathname !== '/ws') {
      socket.destroy();
      return;
    }
    const ok = sameToken(url.searchParams.get('token') || '', config.token);
    if (!ok) recordAuthFailure(ip);
    else clearAuthFailures(ip);
    wss.handleUpgrade(req, socket, head, (ws) => {
      if (!ok) {
        ws.close(1008, 'token inválido');
        return;
      }
      wss.emit('connection', ws, req);
    });
  });

  wss.on('connection', (ws) => {
    clients.add(ws);
    flushExpiredQuestions();
    ws.send(JSON.stringify({
      type: 'snapshot',
      events: store.list(100),
      unread: store.unread(),
      messages: messageStore.list(100),
      questions: questionStore.list(50),
      agent: agentState(),
      features,
      remote: remoteInfo(),
    }));
    broadcast({ type: 'presence', clients: clients.size });
    ws.on('message', (raw) => {
      let message;
      try {
        message = JSON.parse(raw.toString());
      } catch {
        return;
      }
      if (message?.type === 'ping') {
        ws.send(JSON.stringify({ type: 'pong', at: Date.now() }));
      }
      if (message?.type === 'markRead' && typeof message.id === 'string') {
        const event = store.markRead(message.id);
        if (event) broadcast({ type: 'read', id: event.id, readAt: event.readAt });
      }
    });
    ws.on('close', () => {
      if (clients.delete(ws)) broadcast({ type: 'presence', clients: clients.size });
    });
    ws.on('error', () => {
      if (clients.delete(ws)) broadcast({ type: 'presence', clients: clients.size });
    });
  });

  // o gerente do acesso remoto avisa (inclusive o celular já conectado)
  // quando o endereço público muda, para o app guardar o novo
  const stopRemoteUpdates = remote
    ? remote.onUpdate(() => {
        qrCache = null;
        broadcast({ type: 'remote', remote: remoteInfo() });
      })
    : null;

  const close = () =>
    new Promise((resolve) => {
      clearInterval(questionExpiryTimer);
      resolveAllQuestionWaiters();
      if (stopRemoteUpdates) stopRemoteUpdates();
      for (const client of clients) client.terminate();
      clients.clear();
      wss.close(() => {
        server.close(() => resolve());
      });
    });

  return { server, close, broadcast, clients, pairUri, remoteInfo };
}
