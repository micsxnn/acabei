// Acesso de fora sem terceiros: o próprio roteador abre o caminho (UPnP IGD).
// Sem relay, sem conta, sem Cloudflare — o único intermediário é o roteador de casa.
import dgram from 'node:dgram';
import http from 'node:http';
import { networkInterfaces } from 'node:os';

const SSDP_ADDRESS = '239.255.255.250';
const SSDP_PORT = 1900;
const SSDP_TARGETS = [
  'urn:schemas-upnp-org:device:InternetGatewayDevice:2',
  'urn:schemas-upnp-org:device:InternetGatewayDevice:1',
  'urn:schemas-upnp-org:service:WANIPConnection:2',
  'urn:schemas-upnp-org:service:WANIPConnection:1',
  'urn:schemas-upnp-org:service:WANPPPConnection:2',
  'urn:schemas-upnp-org:service:WANPPPConnection:1',
];
const SERVICE_MATCH = /urn:schemas-upnp-org:service:WAN(IPP?|PPP)Connection:\d+/;
const DESCRIPTION_TIMEOUT = 4000;
const SOAP_TIMEOUT = 4000;
const MAPPING_DESCRIPTION = 'Acabei hub';

export function isPublicIpv4(ip) {
  if (typeof ip !== 'string' || !/^\d{1,3}(\.\d{1,3}){3}$/.test(ip.trim())) return false;
  const parts = ip.trim().split('.').map(Number);
  if (parts.some((n) => Number.isNaN(n) || n < 0 || n > 255)) return false;
  const [a, b] = parts;
  if (a === 0 || a === 10 || a === 127) return false; // reservado / privado / loopback
  if (a === 169 && b === 254) return false; // link-local
  if (a === 172 && b >= 16 && b <= 31) return false; // privado
  if (a === 192 && b === 168) return false; // privado
  if (a === 100 && b >= 64 && b <= 127) return false; // CGNAT — IP do roteador não é alcançável
  return true;
}

export function isGlobalIpv6(ip) {
  if (typeof ip !== 'string' || !ip.includes(':')) return false;
  const lower = ip.toLowerCase();
  if (lower.startsWith('fe80')) return false; // link-local
  if (lower.startsWith('fc') || lower.startsWith('fd')) return false; // ULA
  return /^[23][0-9a-f:]{2,38}$/i.test(lower.replace(/%.*$/, ''));
}

export function globalIpv6Addresses(interfaces = networkInterfaces()) {
  const found = [];
  for (const addresses of Object.values(interfaces)) {
    for (const address of addresses || []) {
      if (address.family !== 'IPv6' || address.internal) continue;
      const clean = (address.address || '').split('%')[0];
      if (isGlobalIpv6(clean) && !found.includes(clean)) found.push(clean);
    }
  }
  return found;
}

function soapEnvelope(serviceType, action, argsXml = '') {
  return [
    '<?xml version="1.0"?>',
    '<SOAP-ENV:Envelope xmlns:SOAP-ENV="http://schemas.xmlsoap.org/soap/envelope/" SOAP-ENV:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">',
    '<SOAP-ENV:Body>',
    `<m:${action} xmlns:m="${serviceType}">`,
    argsXml,
    `</m:${action}>`,
    '</SOAP-ENV:Body>',
    '</SOAP-ENV:Envelope>',
  ].join('');
}

function extractTag(xml, tag) {
  const match = xml.match(new RegExp(`<${tag}[^>]*>([^<]+)</${tag}>`, 'i'));
  return match ? match[1].trim() : null;
}

function postSoap(controlUrl, serviceType, action, argsXml) {
  return new Promise((resolve, reject) => {
    const body = soapEnvelope(serviceType, action, argsXml);
    const request = http.request(
      controlUrl,
      {
        method: 'POST',
        headers: {
          'content-type': 'text/xml; charset="utf-8"',
          soapaction: `"${serviceType}#${action}"`,
          'content-length': Buffer.byteLength(body),
          connection: 'close',
        },
        timeout: SOAP_TIMEOUT,
      },
      (response) => {
        const chunks = [];
        response.on('data', (chunk) => chunks.push(chunk));
        response.on('end', () => {
          resolve({ status: response.statusCode, body: Buffer.concat(chunks).toString('utf8') });
        });
      },
    );
    request.on('timeout', () => request.destroy(new Error('roteador demorou demais')));
    request.on('error', reject);
    request.end(body);
  });
}

export function parseSoapFault(body) {
  const code = extractTag(body, 'errorCode');
  const description = extractTag(body, 'errorDescription');
  if (code || description) return { code: code ? Number(code) : null, description: description || '' };
  return null;
}

export function parseExternalIp(body) {
  const ip = extractTag(body, 'NewExternalIPAddress');
  return ip && isPublicIpv4(ip) ? ip : null;
}

async function fetchDeviceDescription(location) {
  return new Promise((resolve, reject) => {
    const request = http.get(location, { timeout: DESCRIPTION_TIMEOUT }, (response) => {
      if (response.statusCode !== 200) {
        response.resume();
        reject(new Error(`descrição do roteador respondeu ${response.statusCode}`));
        return;
      }
      const chunks = [];
      response.on('data', (chunk) => chunks.push(chunk));
      response.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
    });
    request.on('timeout', () => request.destroy(new Error('roteador demorou demais')));
    request.on('error', reject);
  });
}

// Acha o controlURL do serviço WAN no XML de descrição do roteador.
export function parseControlUrl(xml, descriptionUrl) {
  const services = xml.match(/<service>[\s\S]*?<\/service>/gi) || [];
  for (const service of services) {
    const type = extractTag(service, 'serviceType');
    const control = extractTag(service, 'controlURL');
    if (!type || !control || !SERVICE_MATCH.test(type)) continue;
    try {
      return { serviceType: type, controlUrl: new URL(control, descriptionUrl).toString() };
    } catch {
      continue;
    }
  }
  return null;
}

export function mSearchTargets() {
  return [...SSDP_TARGETS];
}

// SSDP M-SEARCH direto ao roteador: multicast local, nada sai da rede.
export function discoverGatewayLocations({ timeoutMs = 2500 } = {}) {
  return new Promise((resolve) => {
    const socket = dgram.createSocket({ type: 'udp4', reuseAddr: true });
    const locations = new Set();
    let settled = false;

    const finish = () => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      try { socket.close(); } catch { /* já fechado */ }
      resolve([...locations]);
    };

    const timer = setTimeout(finish, timeoutMs);
    socket.on('error', finish);
    socket.on('message', (buffer) => {
      const text = buffer.toString('utf8');
      if (!/^HTTP\/1\.[01] 200/i.test(text)) return;
      const location = text.match(/LOCATION:\s*(\S+)/i)?.[1];
      if (location && /https?:\/\//.test(location)) locations.add(location);
    });
    socket.bind(() => {
      // um M-SEARCH por alvo: o spec aceita um único ST por pacote
      const packets = SSDP_TARGETS.map((target) => Buffer.from(
        [
          'M-SEARCH * HTTP/1.1',
          `HOST: ${SSDP_ADDRESS}:${SSDP_PORT}`,
          'MAN: "ssdp:discover"',
          'MX: 1',
          `ST: ${target}`,
          '',
          '',
        ].join('\r\n'),
      ));
      const sendAll = () => {
        for (const packet of packets) {
          socket.send(packet, 0, packet.length, SSDP_PORT, SSDP_ADDRESS);
        }
      };
      sendAll();
      // segunda onda cobre roteadores que perdem multicast no boot
      setTimeout(() => {
        if (!settled) sendAll();
      }, Math.max(300, Math.floor(timeoutMs / 3)));
    });
  });
}

// Descobre o roteador e devolve o controlURL do serviço WAN.
export async function findGateway({ timeoutMs } = {}) {
  const locations = await discoverGatewayLocations({ timeoutMs });
  for (const location of locations) {
    try {
      const xml = await fetchDeviceDescription(location);
      const parsed = parseControlUrl(xml, location);
      if (parsed) return parsed;
    } catch {
      // tenta a próxima LOCATION
    }
  }
  return null;
}

export async function getExternalIpAddress(gateway) {
  const { status, body } = await postSoap(gateway.controlUrl, gateway.serviceType, 'GetExternalIPAddress');
  if (status !== 200) throw new Error(`roteador respondeu ${status} para GetExternalIPAddress`);
  return parseExternalIp(body);
}

export async function addPortMapping(gateway, { externalPort, internalPort, internalClient, description = MAPPING_DESCRIPTION }) {
  const args = [
    '<NewRemoteHost></NewRemoteHost>',
    `<NewExternalPort>${externalPort}</NewExternalPort>`,
    '<NewProtocol>TCP</NewProtocol>',
    `<NewInternalPort>${internalPort}</NewInternalPort>`,
    `<NewInternalClient>${internalClient}</NewInternalClient>`,
    '<NewEnabled>1</NewEnabled>',
    `<NewPortDescription>${description}</NewPortDescription>`,
    '<NewLeaseDuration>0</NewLeaseDuration>',
  ].join('');
  const { body } = await postSoap(gateway.controlUrl, gateway.serviceType, 'AddPortMapping', args);
  const fault = parseSoapFault(body);
  if (fault) throw new Error(`roteador recusou a porta ${externalPort}: ${fault.description || fault.code}`);
  return true;
}

// Tentativas de porta: a mesma do hub primeiro, depois as vizinhas.
export async function ensurePortMapping(gateway, { internalPort, internalClient, attempts = 5 }) {
  const errors = [];
  for (let offset = 0; offset < attempts; offset += 1) {
    const externalPort = internalPort + offset;
    try {
      await addPortMapping(gateway, { externalPort, internalPort, internalClient });
      return externalPort;
    } catch (error) {
      errors.push(error.message);
    }
  }
  throw new Error(errors.join(' · '));
}

// Gerente do acesso remoto: descobre, abre, renova e relata o estado.
export function createRemoteAccess({
  port,
  bind = '0.0.0.0',
  lanHostProvider = () => null,
  ipv6Provider = globalIpv6Addresses,
  gatewayFinder = findGateway,
  discoveryTimeoutMs = 2500,
  refreshMs = 10 * 60 * 1000,
  maxRefreshErrors = 6,
} = {}) {
  let gateway = null;
  let refreshTimer = null;
  let consecutiveErrors = 0;
  let stopped = false;
  // IPv6 global não depende do roteador abrir porta: fica disponível mesmo
  // quando o UPnP não responde ou a operadora usa CGNAT no IPv4
  const readIpv6 = () => {
    try {
      return (ipv6Provider() || [])
        .filter((item) => typeof item === 'string' && item.trim())
        .map((item) => item.trim())
        .slice(0, 2);
    } catch {
      return [];
    }
  };
  const state = {
    status: bind === '0.0.0.0' || bind === '::' ? 'searching' : 'disabled',
    publicUrl: null,
    lanUrl: null,
    lanHost: null,
    wanIp: null,
    externalPort: null,
    ipv6: readIpv6(),
    reason: bind === '0.0.0.0' || bind === '::' ? null : 'hub preso ao localhost — acesso remoto não faz sentido',
    updatedAt: null,
  };

  const listeners = new Set();
  const publish = () => {
    state.updatedAt = new Date().toISOString();
    for (const listener of listeners) {
      try { listener({ ...state, ipv6: [...state.ipv6] }); } catch { /* ouvinte quebrado não derruba o hub */ }
    }
  };
  const setState = (patch) => {
    const before = JSON.stringify([state.status, state.publicUrl, state.ipv6]);
    Object.assign(state, patch);
    const after = JSON.stringify([state.status, state.publicUrl, state.ipv6]);
    if (before !== after) publish();
    else state.updatedAt = new Date().toISOString();
  };

  async function discoverOnce() {
    const found = await gatewayFinder({ timeoutMs: discoveryTimeoutMs });
    if (!found) {
      gateway = null;
      setState({ status: 'unavailable', publicUrl: null, wanIp: null, externalPort: null, reason: 'nenhum roteador com UPnP respondeu na rede' });
      return false;
    }
    gateway = found;
    return true;
  }

  async function openPath() {
    const lanHost = lanHostProvider();
    if (!lanHost) {
      setState({ status: 'unavailable', publicUrl: null, reason: 'nenhuma interface de rede local para mapear' });
      return false;
    }
    const wanIp = await getExternalIpAddress(gateway);
    if (!wanIp) {
      setState({ status: 'blocked', publicUrl: null, wanIp: null, externalPort: null, reason: 'roteador sem IP público (CGNAT da operadora) — o caminho por IPv4 não existe' });
      return false;
    }
    const externalPort = await ensurePortMapping(gateway, { internalPort: port, internalClient: lanHost });
    const ipv6 = readIpv6();
    setState({
      status: 'active',
      wanIp,
      externalPort,
      lanHost,
      ipv6,
      publicUrl: `http://${wanIp}:${externalPort}`,
      lanUrl: `http://${lanHost}:${port}`,
      reason: null,
    });
    return true;
  }

  async function attempt() {
    setState({ ipv6: readIpv6() });
    if (!gateway && !(await discoverOnce())) return;
    try {
      await openPath();
      consecutiveErrors = 0;
    } catch (error) {
      consecutiveErrors += 1;
      setState({
        status: state.status === 'active' && consecutiveErrors < maxRefreshErrors ? 'active' : 'blocked',
        reason: error.message,
      });
    }
  }

  function start() {
    if (state.status === 'disabled' || stopped) return;
    attempt().finally(() => {
      if (stopped || state.status === 'disabled') return;
      refreshTimer = setInterval(() => attempt(), refreshMs);
      if (refreshTimer.unref) refreshTimer.unref();
    });
  }

  function stop() {
    stopped = true;
    if (refreshTimer) clearInterval(refreshTimer);
  }

  return {
    start,
    stop,
    state: () => ({ ...state, ipv6: [...state.ipv6] }),
    onUpdate(listener) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
  };
}
