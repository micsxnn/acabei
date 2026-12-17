import { chmodSync, existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { homedir, networkInterfaces } from 'node:os';
import { join } from 'node:path';
import { randomBytes } from 'node:crypto';

export function defaultConfigDir() {
  return join(homedir(), '.config', 'acabei');
}

export function loadConfig({ dir = process.env.ACABEI_HOME || defaultConfigDir(), env = process.env } = {}) {
  mkdirSync(dir, { recursive: true, mode: 0o700 });
  try { chmodSync(dir, 0o700); } catch { /* best effort */ }

  const file = join(dir, 'hub.json');
  let cfg;
  if (existsSync(file)) {
    cfg = JSON.parse(readFileSync(file, 'utf8'));
  } else {
    cfg = {
      port: 4747,
      token: randomBytes(32).toString('base64url'),
      notify: true,
      bind: '0.0.0.0',
    };
    writeFileSync(file, `${JSON.stringify(cfg, null, 2)}\n`, { mode: 0o600 });
  }

  const port = Number(env.ACABEI_PORT ?? cfg.port);
  return {
    dir,
    port: Number.isFinite(port) && port > 0 ? port : 4747,
    token: env.ACABEI_TOKEN || cfg.token,
    notify: env.ACABEI_NO_NOTIFY === '1' ? false : cfg.notify !== false,
    bind: cfg.bind || '0.0.0.0',
    upnp: env.ACABEI_NO_UPNP === '1' ? false : cfg.upnp !== false,
    version: '1.4.0',
  };
}

export function writeClientConfig({ dir, url, token }) {
  mkdirSync(dir, { recursive: true, mode: 0o700 });
  const file = join(dir, 'client.json');
  writeFileSync(file, `${JSON.stringify({ url, token }, null, 2)}\n`, { mode: 0o600 });
  try { chmodSync(file, 0o600); } catch { /* best effort */ }
  return file;
}

export function lanAddress() {
  const interfaces = networkInterfaces();
  const candidates = [];
  for (const [name, addresses] of Object.entries(interfaces)) {
    for (const address of addresses || []) {
      if (address.family !== 'IPv4' || address.internal) continue;
      if (/^(docker|br-|veth|virbr|tun|tap|lo)/.test(name)) continue;
      candidates.push({ name, address: address.address });
    }
  }
  const preferred = candidates.find((c) => /^(en|eth|wlan|wl)/.test(c.name));
  return (preferred || candidates[0])?.address || '127.0.0.1';
}
