import { join } from 'node:path';
import { loadConfig, lanAddress, writeClientConfig } from './config.js';
import { EventStore } from './store.js';
import { MessageStore } from './messages.js';
import { QuestionStore } from './questions.js';
import { createHub } from './server.js';
import { notifyDesktop } from './notify.js';
import { createRemoteAccess, globalIpv6Addresses } from './upnp.js';
import { listenServer } from './listen.js';

const config = loadConfig();
const publicDir = join(import.meta.dirname, '..', 'public');
const apkPath = process.env.ACABEI_APK || join(import.meta.dirname, '..', '..', 'dist', 'app-release.apk');
const updatePath = process.env.ACABEI_UPDATE || join(import.meta.dirname, '..', 'update.json');
const store = new EventStore(join(config.dir, 'events.json'), 500);
const messageStore = new MessageStore(join(config.dir, 'messages.json'), 200);
const questionStore = new QuestionStore(join(config.dir, 'questions.json'), 100);
const host = lanAddress();
const publicUrl = `http://${host}:${config.port}`;

const notify = config.notify
  ? (event) => notifyDesktop(event, { publicDir })
  : async () => {};

const remote = config.upnp
  ? createRemoteAccess({
      port: config.port,
      bind: config.bind,
      lanHostProvider: lanAddress,
      ipv6Provider: globalIpv6Addresses,
    })
  : null;

const hub = createHub({
  config: { ...config, publicUrl, host },
  store,
  messageStore,
  questionStore,
  notify,
  publicDir,
  apkPath,
  updatePath,
  remote,
  ipv6Provider: globalIpv6Addresses,
});

if (remote) remote.start();

function onListening() {
  const clientFile = writeClientConfig({ dir: config.dir, url: publicUrl, token: config.token });
  const dashboard = `${publicUrl}/#token=${encodeURIComponent(config.token)}`;
  const info = hub.remoteInfo();
  const remoteLine = (() => {
    const ipv6 = info?.ipv6?.length ? info.ipv6 : globalIpv6Addresses().slice(0, 2);
    const v6 = ipv6.length ? ` · ipv6 http://[${ipv6[0]}]:${config.port}` : '';
    if (!remote) return `  remoto     desligado (ACABEI_NO_UPNP=1)${v6}`;
    if (info?.status === 'active') {
      return `  remoto     ${info.publicUrl} (roteador abriu a porta via UPnP)${v6}`;
    }
    if (info?.status === 'blocked') return `  remoto     bloqueado — ${info.reason}${v6}`;
    if (info?.status === 'unavailable') return `  remoto     indisponível — ${info.reason}${v6}`;
    return `  remoto     procurando o roteador…${v6}`;
  })();
  const listenLabel = config.bind === '0.0.0.0' ? 'IPv4+IPv6 (dual-stack)' : config.bind;
  console.log('');
  console.log('  Acabei · hub no ar');
  console.log(`  painel     ${dashboard}`);
  console.log(`  pareamento ${hub.pairUri()}`);
  console.log(`  CLI        ${clientFile}`);
  console.log(`  local      ${publicUrl}`);
  console.log(remoteLine);
  console.log(`  escutando  ${listenLabel}:${config.port} · ${store.count()} eventos`);
  console.log('');
}

listenServer(hub.server, {
  port: config.port,
  bind: config.bind,
  onListening,
  onError: (error) => {
    console.error(`Acabei não conseguiu escutar em ${config.bind}:${config.port}: ${error.message}`);
    process.exit(1);
  },
});

function shutdown() {
  if (remote) remote.stop();
  hub.close().finally(() => process.exit(0));
}

process.on('SIGINT', shutdown);
process.on('SIGTERM', shutdown);
