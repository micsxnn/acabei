const TOKEN_KEY = 'acabei.token';
const THEME_KEY = 'acabei.theme';

const state = {
  token: '',
  events: [],
  filter: 'all',
  pair: null,
  remote: null,
  clients: 0,
  version: '',
  ws: null,
  retry: 0,
  reconnectTimer: null,
  animated: new Set(),
  firstRender: true,
};

const $ = (selector) => document.querySelector(selector);
const statusEl = $('#status');
const statusText = $('#status-text');
const eventsEl = $('#events');
const unreadEl = $('#unread-count');
const feedSub = $('#feed-sub');
const toastEl = $('#toast');
const dialog = $('#token-dialog');
const tokenForm = $('#token-form');
const tokenInput = $('#token-input');
const tokenError = $('#token-error');

/* ---------- token ---------- */

function tokenFromLocation() {
  const hash = new URLSearchParams(location.hash.slice(1));
  const query = new URLSearchParams(location.search);
  const found = hash.get('token') || query.get('token');
  if (found) {
    localStorage.setItem(TOKEN_KEY, found);
    history.replaceState(null, '', location.pathname);
    return found;
  }
  return localStorage.getItem(TOKEN_KEY) || '';
}

function openTokenDialog() {
  tokenError.hidden = true;
  tokenInput.value = '';
  if (!dialog.open) dialog.showModal();
  setTimeout(() => tokenInput.focus(), 50);
}

dialog.addEventListener('cancel', (event) => {
  if (!state.token) event.preventDefault();
});

tokenForm.addEventListener('submit', async (event) => {
  event.preventDefault();
  const candidate = tokenInput.value.trim();
  if (!candidate) return;
  try {
    const response = await fetch('/api/state', {
      headers: { authorization: `Bearer ${candidate}` },
    });
    if (!response.ok) throw new Error('token');
    localStorage.setItem(TOKEN_KEY, candidate);
    state.token = candidate;
    dialog.close();
    await refresh();
  } catch {
    tokenError.hidden = false;
    tokenInput.select();
  }
});

/* ---------- helpers ---------- */

function el(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined) node.textContent = text;
  return node;
}

const ICONS = {
  done: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m4.5 12.5 5 5.5L20 6.5"/></svg>',
  attention:
    '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 3v9"/><circle cx="12" cy="17.5" r="1.4"/></svg>',
  check: '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m4.5 12.5 5 5.5L20 6.5"/></svg>',
};

function iconNode(kind) {
  const span = el('span');
  span.className = 'kind';
  span.innerHTML = ICONS[kind] || ICONS.done;
  return span;
}

function timeAgo(iso) {
  const date = new Date(iso);
  const seconds = Math.max(0, (Date.now() - date.getTime()) / 1000);
  if (seconds < 45) return 'agora';
  if (seconds < 3600) return `há ${Math.round(seconds / 60)} min`;
  if (seconds < 86400) return `há ${Math.round(seconds / 3600)} h`;
  return new Intl.DateTimeFormat('pt-BR', { day: '2-digit', month: 'short' }).format(date);
}

function dayKey(iso) {
  const date = new Date(iso);
  const today = new Date();
  const start = new Date(today.getFullYear(), today.getMonth(), today.getDate());
  const diff = Math.floor((start - new Date(date.getFullYear(), date.getMonth(), date.getDate())) / 86400000);
  if (diff === 0) return 'Hoje';
  if (diff === 1) return 'Ontem';
  return new Intl.DateTimeFormat('pt-BR', { weekday: 'long', day: '2-digit', month: 'short' }).format(date);
}

let toastTimer;
function toast(message) {
  toastEl.textContent = message;
  toastEl.classList.add('is-visible');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => toastEl.classList.remove('is-visible'), 2600);
}

function setStatus(stateName) {
  statusEl.dataset.state = stateName;
  statusText.textContent =
    stateName === 'online' ? 'ao vivo' : stateName === 'connecting' ? 'conectando' : 'sem conexão';
}

/* ---------- api ---------- */

async function api(path, options = {}) {
  const headers = { ...(options.headers || {}) };
  if (state.token) headers.authorization = `Bearer ${state.token}`;
  if (options.body) headers['content-type'] = 'application/json';
  const response = await fetch(path, { ...options, headers });
  if (response.status === 401) {
    openTokenDialog();
    throw new Error('token');
  }
  const body = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(body.error || `erro ${response.status}`);
  return body;
}

/* ---------- rendering ---------- */

function visibleEvents() {
  if (state.filter === 'all') return state.events;
  return state.events.filter((event) => event.kind === state.filter);
}

function renderEvents() {
  const list = visibleEvents();
  const unread = state.events.filter((event) => !event.readAt).length;
  unreadEl.textContent = String(unread);
  feedSub.textContent = `${state.events.length} ${state.events.length === 1 ? 'aviso' : 'avisos'} · ${unread} sem ler`;
  document.title = unread ? `(${unread}) Acabei` : 'Acabei';

  eventsEl.replaceChildren();

  if (!list.length) {
    const empty = el('div', 'empty');
    empty.innerHTML = `
      <svg viewBox="0 0 512 512" aria-hidden="true">
        <rect width="512" height="512" rx="116" fill="none" stroke="currentColor" stroke-width="10" opacity=".25"/>
        <path d="M126 272 L214 356 L364 196" fill="none" stroke="currentColor" stroke-width="34" stroke-linecap="round" stroke-linejoin="round"/>
        <path d="M401 86 C409 116 419 126 449 134 C419 142 409 152 401 182 C393 152 383 142 353 134 C383 126 393 116 401 86 Z" fill="currentColor"/>
      </svg>
      <h3>${state.filter === 'all' ? 'Nada por aqui ainda' : 'Nada neste filtro'}</h3>
      <p>Quando o agente terminar algo, o aviso aparece aqui. Ou peça um: <code>acabei "terminei"</code></p>`;
    eventsEl.append(empty);
    return;
  }

  let currentDay = '';
  for (const event of list) {
    const day = dayKey(event.createdAt);
    if (day !== currentDay) {
      eventsEl.append(el('div', 'day', day));
      currentDay = day;
    }

    const card = el('article', 'event');
    card.dataset.id = event.id;
    card.dataset.kind = event.kind;
    card.classList.toggle('is-unread', !event.readAt);
    if (state.animated.has(event.id)) card.classList.add('is-new');
    card.tabIndex = 0;
    card.setAttribute('role', 'button');
    card.setAttribute('aria-label', `${event.title}. Marcar como lido.`);

    card.append(iconNode(event.kind));

    const main = el('div', 'event-main');
    const top = el('div', 'event-top');
    top.append(el('h3', '', event.title));
    const time = el('time', '', timeAgo(event.createdAt));
    time.dateTime = event.createdAt;
    top.append(time);
    main.append(top);

    if (event.message) main.append(el('p', '', event.message));

    const meta = el('div', 'event-meta');
    if (event.kind === 'attention') meta.append(el('span', 'tag attention', 'atenção'));
    if (event.project) meta.append(el('span', 'tag', event.project));
    if (event.source) meta.append(el('span', 'tag', `via ${event.source}`));
    if (meta.childElementCount) main.append(meta);
    card.append(main);

    const read = el('button', 'read-btn');
    read.type = 'button';
    read.title = 'Marcar como lido';
    read.setAttribute('aria-label', `Marcar “${event.title}” como lido`);
    read.innerHTML = ICONS.check;
    read.addEventListener('click', (eventClick) => {
      eventClick.stopPropagation();
      markRead(event);
    });
    card.append(read);

    card.addEventListener('click', () => markRead(event));
    card.addEventListener('keydown', (eventKey) => {
      if (eventKey.key === 'Enter' || eventKey.key === ' ') {
        eventKey.preventDefault();
        markRead(event);
      }
    });

    eventsEl.append(card);
  }

  state.firstRender = false;
}

function markRead(event) {
  if (event.readAt) return;
  event.readAt = new Date().toISOString();
  renderEvents();
  api(`/api/events/${encodeURIComponent(event.id)}/read`, { method: 'POST' }).catch(() => {});
}

async function refresh() {
  try {
    setStatus('connecting');
    const data = await api('/api/state');
    state.events = data.events;
    state.pair = data.pair;
    state.remote = data.remote || null;
    state.clients = data.clients;
    state.version = data.server?.version || '';
    if (state.firstRender) {
      for (const event of state.events.slice(0, 3)) state.animated.add(event.id);
    }
    renderEvents();
    renderMeta();
    renderRemote();
    renderQr();
    setStatus('online');
    connect();
  } catch (error) {
    if (error.message !== 'token') {
      setStatus('offline');
      toast(error.message);
    }
  }
}

function renderMeta() {
  $('#meta-url').textContent = location.origin;
  $('#meta-remote').textContent = remoteShortLabel(state.remote);
  $('#meta-version').textContent = state.version ? `v${state.version}` : '—';
  $('#meta-clients').textContent =
    state.clients === 1 ? '1 conectado' : `${state.clients} conectados`;
}

function remoteShortLabel(remote) {
  if (!remote) return '—';
  if (remote.status === 'active' && remote.publicUrl) return remote.publicUrl;
  if (remote.ipv6?.length) return `IPv6 direto (${remote.ipv6[0]})`;
  if (remote.status === 'searching') return 'procurando…';
  return 'indisponível';
}

function renderRemote() {
  const line = $('#pair-remote');
  const remote = state.remote;
  if (!line) return;
  const hasV4 = remote?.status === 'active' && Boolean(remote.publicUrl);
  const ipv6 = remote?.ipv6?.[0];
  if (hasV4 && ipv6) {
    line.hidden = false;
    line.textContent = `No QR vão o acesso de fora (${remote.publicUrl}) e o IPv6 direto `
      + `(${ipv6}) — sem servidor nem terceiros, o celular fica ligado fora de casa.`;
  } else if (hasV4) {
    line.hidden = false;
    line.textContent = 'No QR vai também o acesso de fora '
      + `(${remote.publicUrl}) — o celular fica ligado `
      + 'no hub de casa mesmo em 4G ou na rede de fora.';
  } else if (ipv6) {
    line.hidden = false;
    line.textContent = `Acesso de fora direto por IPv6 (${ipv6}), sem servidor nem `
      + 'terceiros: funciona em 4G ou em outra rede com IPv6.';
  } else if (remote?.status === 'searching') {
    line.hidden = false;
    line.textContent = 'Acesso de fora: procurando o roteador…';
  } else if (remote?.reason) {
    line.hidden = false;
    line.textContent = `Acesso de fora indisponível: ${remote.reason}`;
  } else {
    line.hidden = true;
    line.textContent = '';
  }
}

async function refreshPair() {
  try {
    const data = await api('/api/pair');
    if (data.qrSvg) {
      state.pair = { uri: data.uri, qrSvg: data.qrSvg };
      renderQr();
    }
  } catch { /* mantém o QR atual */ }
}

function renderQr() {
  const container = $('#qr');
  if (state.pair?.qrSvg) {
    container.innerHTML = state.pair.qrSvg;
  } else {
    container.innerHTML = '<div class="qr-placeholder">indisponível</div>';
  }
}

/* ---------- websocket ---------- */

function connect() {
  if (!state.token) return;
  if (state.ws) {
    state.ws.onclose = null;
    state.ws.close();
  }
  clearTimeout(state.reconnectTimer);
  setStatus('connecting');
  const protocol = location.protocol === 'https:' ? 'wss' : 'ws';
  const ws = new WebSocket(`${protocol}://${location.host}/ws?token=${encodeURIComponent(state.token)}`);
  state.ws = ws;

  ws.addEventListener('open', () => {
    state.retry = 0;
    setStatus('online');
  });

  ws.addEventListener('message', (message) => {
    let data;
    try { data = JSON.parse(message.data); } catch { return; }
    if (data.type === 'snapshot') {
      state.events = data.events;
      state.animated.add(data.events[0]?.id);
      if (data.remote) state.remote = data.remote;
      renderEvents();
      renderMeta();
      renderRemote();
    } else if (data.type === 'event') {
      if (!state.events.some((event) => event.id === data.event.id)) {
        state.events.unshift(data.event);
        state.animated.add(data.event.id);
        renderEvents();
        toast(data.event.kind === 'attention' ? 'atenção recebida' : 'aviso recebido');
      }
    } else if (data.type === 'read') {
      const event = state.events.find((item) => item.id === data.id);
      if (event) event.readAt = data.readAt;
      renderEvents();
    } else if (data.type === 'read-all') {
      const now = new Date().toISOString();
      for (const event of state.events) event.readAt ||= now;
      renderEvents();
    } else if (data.type === 'remote') {
      state.remote = data.remote || null;
      renderMeta();
      renderRemote();
      refreshPair();
    } else if (data.type === 'presence') {
      state.clients = data.clients;
      renderMeta();
    } else if (data.type === 'clear') {
      state.events = [];
      renderEvents();
    }
  });

  ws.addEventListener('close', (event) => {
    if (event.code === 1008) {
      setStatus('offline');
      openTokenDialog();
      return;
    }
    setStatus('offline');
    scheduleReconnect();
  });

  ws.addEventListener('error', () => ws.close());
}

function scheduleReconnect() {
  clearTimeout(state.reconnectTimer);
  const delay = Math.min(30000, 1000 * 2 ** state.retry) + Math.random() * 500;
  state.retry += 1;
  state.reconnectTimer = setTimeout(() => {
    refresh().catch(() => {});
  }, delay);
}

/* ---------- actions ---------- */

async function sendTest(kind) {
  try {
    const { event } = await api('/api/events', {
      method: 'POST',
      body: JSON.stringify({
        kind,
        title: kind === 'attention' ? 'Preciso de você' : 'Teste do painel',
        message:
          kind === 'attention'
            ? 'O agente precisa de uma decisão sua para continuar.'
            : 'Se o celular vibrou, o caminho está ligado.',
        project: 'acabei',
        source: 'painel',
      }),
    });
    if (!state.events.some((item) => item.id === event.id)) {
      state.events.unshift(event);
      state.animated.add(event.id);
      renderEvents();
    }
    toast(kind === 'attention' ? 'atenção enviada' : 'aviso enviado');
  } catch (error) {
    toast(error.message);
  }
}

function fallbackCopy(text) {
  const area = document.createElement('textarea');
  area.value = text;
  area.setAttribute('readonly', '');
  area.style.position = 'fixed';
  area.style.opacity = '0';
  document.body.append(area);
  area.select();
  const ok = document.execCommand('copy');
  area.remove();
  return ok;
}

async function copy(text, label) {
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text);
      toast(`${label} copiado`);
      return;
    }
  } catch {
    // cai no fallback abaixo
  }
  if (fallbackCopy(text)) {
    toast(`${label} copiado`);
  } else {
    toast('não consegui copiar');
  }
}

/* ---------- wiring ---------- */

for (const button of document.querySelectorAll('[data-filter]')) {
  button.addEventListener('click', () => {
    state.filter = button.dataset.filter;
    for (const other of document.querySelectorAll('[data-filter]')) {
      other.classList.toggle('is-active', other === button);
    }
    renderEvents();
  });
}

$('#test-done').addEventListener('click', () => sendTest('done'));
$('#test-attention').addEventListener('click', () => sendTest('attention'));
for (const button of document.querySelectorAll('[data-copy]')) {
  button.addEventListener('click', () => copy(button.dataset.copy, 'comando'));
}
$('#read-all').addEventListener('click', async () => {
  try {
    const result = await api('/api/events/read-all', { method: 'POST' });
    const now = new Date().toISOString();
    for (const event of state.events) event.readAt ||= now;
    renderEvents();
    toast(`${result.changed} avisos lidos`);
  } catch (error) {
    toast(error.message);
  }
});
$('#theme').addEventListener('click', () => {
  const root = document.documentElement;
  const current = root.dataset.theme || (matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light');
  const next = current === 'dark' ? 'light' : 'dark';
  root.dataset.theme = next;
  localStorage.setItem(THEME_KEY, next);
});

const savedTheme = localStorage.getItem(THEME_KEY);
if (savedTheme) document.documentElement.dataset.theme = savedTheme;

document.addEventListener('visibilitychange', () => {
  if (!document.hidden && state.ws?.readyState !== WebSocket.OPEN) refresh().catch(() => {});
});

/* ---------- boot ---------- */

state.token = tokenFromLocation();
if (!state.token) {
  setStatus('offline');
  openTokenDialog();
} else {
  refresh();
}
