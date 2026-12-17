import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { listenServer } from '../src/listen.js';

test('listenServer aceita IPv4 e IPv6 no mesmo hub quando bind é 0.0.0.0', async () => {
  const server = http.createServer((req, res) => res.end('ok'));
  await new Promise((resolve, reject) => {
    listenServer(server, {
      port: 0,
      bind: '0.0.0.0',
      onListening: resolve,
      onError: reject,
    });
  });
  try {
    const address = server.address();
    const v4 = await fetch(`http://127.0.0.1:${address.port}/`);
    assert.equal(v4.status, 200);
    assert.equal(await v4.text(), 'ok');
    // Em runner sem IPv6 o Node cai para 0.0.0.0 automaticamente
    if (address.family === 'IPv6') {
      const v6 = await fetch(`http://[::1]:${address.port}/`);
      assert.equal(v6.status, 200);
      assert.equal(await v6.text(), 'ok');
    }
  } finally {
    await new Promise((resolve) => server.close(resolve));
  }
});

test('listenServer respeita bind específico de IPv4', async () => {
  const server = http.createServer((req, res) => res.end('ok'));
  await new Promise((resolve, reject) => {
    listenServer(server, {
      port: 0,
      bind: '127.0.0.1',
      onListening: resolve,
      onError: reject,
    });
  });
  try {
    const address = server.address();
    assert.equal(address.address, '127.0.0.1');
    const response = await fetch(`http://127.0.0.1:${address.port}/`);
    assert.equal(response.status, 200);
  } finally {
    await new Promise((resolve) => server.close(resolve));
  }
});
