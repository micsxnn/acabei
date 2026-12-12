import { join } from 'node:path';
import { loadConfig, lanAddress, writeClientConfig } from './config.js';
import { EventStore } from './store.js';
import { createHub } from './server.js';
import { notifyDesktop } from './notify.js';

const config = loadConfig();
const publicDir = join(import.meta.dirname, '..', 'public');
const apkPath = process.env.ACABEI_APK || join(import.meta.dirname, '..', '..', 'dist', 'app-release.apk');
const store = new EventStore(join(config.dir, 'events.json'), 500);
const host = lanAddress();
const publicUrl = `http://${host}:${config.port}`;

const notify = config.notify
  ? (event) => notifyDesktop(event, { publicDir })
  : async () => {};

const hub = createHub({
  config: { ...config, publicUrl, host },
  store,
  notify,
  publicDir,
  apkPath,
});

hub.server.listen(config.port, config.bind, () => {
  const clientFile = writeClientConfig({ dir: config.dir, url: publicUrl, token: config.token });
  const dashboard = `${publicUrl}/#token=${encodeURIComponent(config.token)}`;
  console.log('');
  console.log('  Acabei · hub no ar');
  console.log(`  painel     ${dashboard}`);
  console.log(`  pareamento ${hub.pairUri()}`);
  console.log(`  CLI        ${clientFile}`);
  console.log(`  escutando  ${config.bind}:${config.port} · ${store.count()} eventos`);
  console.log('');
});

function shutdown() {
  hub.close().finally(() => process.exit(0));
}

process.on('SIGINT', shutdown);
process.on('SIGTERM', shutdown);
