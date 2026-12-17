import { join } from 'node:path';
import { loadConfig, lanAddress, writeClientConfig } from './config.js';
import { EventStore } from './store.js';
import { MessageStore } from './messages.js';
import { QuestionStore } from './questions.js';
import { createHub } from './server.js';
import { notifyDesktop } from './notify.js';
import { createRemoteAccess } from './upnp.js';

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
  ? createRemoteAccess({ port: config.port, bind: config.bind, lanHostProvider: lanAddress })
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
});

if (remote) remote.start();

hub.server.listen(config.port, config.bind, () => {
  const clientFile = writeClientConfig({ dir: config.dir, url: publicUrl, token: config.token });
  const dashboard = `${publicUrl}/#token=${encodeURIComponent(config.token)}`;
  const info = hub.remoteInfo();
  const remoteLine = (() => {
    if (!remote) return '  remoto     desligado (ACABEI_NO_UPNP=1)';
    if (info?.status === 'active') {
      const v6 = info.ipv6?.length ? ` · ipv6 ${info.ipv6[0]}` : '';
      return `  remoto     ${info.publicUrl} (roteador abriu a porta via UPnP)${v6}`;
    }
    if (info?.status === 'blocked') return `  remoto     bloqueado — ${info.reason}`;
    if (info?.status === 'unavailable') return `  remoto     indisponível — ${info.reason}`;
    return '  remoto     procurando o roteador…';
  })();
  console.log('');
  console.log('  Acabei · hub no ar');
  console.log(`  painel     ${dashboard}`);
  console.log(`  pareamento ${hub.pairUri()}`);
  console.log(`  CLI        ${clientFile}`);
  console.log(`  local      ${publicUrl}`);
  console.log(remoteLine);
  console.log(`  escutando  ${config.bind}:${config.port} · ${store.count()} eventos`);
  console.log('');
});

function shutdown() {
  if (remote) remote.stop();
  hub.close().finally(() => process.exit(0));
}

process.on('SIGINT', shutdown);
process.on('SIGTERM', shutdown);
