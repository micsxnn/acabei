import test from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { Client } from '@modelcontextprotocol/sdk/client/index.js';
import { StdioClientTransport } from '@modelcontextprotocol/sdk/client/stdio.js';
import { EventStore } from '../src/store.js';
import { MessageStore } from '../src/messages.js';
import { QuestionStore } from '../src/questions.js';
import { createHub } from '../src/server.js';

const TOKEN = 'mcp-token';

test('MCP inbox claims, delivers and replies', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'acabei-mcp-'));
  const eventStore = new EventStore(join(dir, 'events.json'), 100);
  const messageStore = new MessageStore(join(dir, 'messages.json'), 100);
  const questionStore = new QuestionStore(join(dir, 'questions.json'), 100);
  const hub = createHub({
    config: { token: TOKEN, port: 0, notify: false, version: 'test' },
    store: eventStore,
    messageStore,
    questionStore,
    notify: async () => {},
    publicDir: join(process.cwd(), 'public'),
  });
  await new Promise((resolve) => hub.server.listen(0, '127.0.0.1', resolve));
  const { port } = hub.server.address();
  writeFileSync(
    join(dir, 'client.json'),
    JSON.stringify({ url: `http://127.0.0.1:${port}`, token: TOKEN }),
  );
  const message = messageStore.add({ clientId: 'mcp-1', text: 'priorize o README' }).message;

  const transport = new StdioClientTransport({
    command: process.execPath,
    args: ['mcp.js'],
    env: { ...process.env, ACABEI_HOME: dir },
    stderr: 'pipe',
  });
  const client = new Client({ name: 'acabei-test', version: '1.0.0' });
  try {
    await client.connect(transport);
    const inbox = await client.callTool({ name: 'acabei_inbox', arguments: {} });
    const text = inbox.content?.[0]?.text || '';
    assert.match(text, /priorize o README/);
    assert.equal(messageStore.find(message.id).status, 'delivered');

    const reply = await client.callTool({
      name: 'acabei_reply',
      arguments: { messageId: message.id, text: 'vou priorizar' },
    });
    assert.match(reply.content?.[0]?.text || '', /entregue/i);
    const stored = messageStore.find(message.id);
    assert.equal(stored.status, 'replied');
    assert.equal(stored.reply.text, 'vou priorizar');
  } finally {
    await client.close().catch(() => {});
    await hub.close();
    rmSync(dir, { recursive: true, force: true });
  }
});

test('MCP acabei_ask waits for an answer and reports timeouts', async () => {
  const dir = mkdtempSync(join(tmpdir(), 'acabei-mcp-ask-'));
  const questionStore = new QuestionStore(join(dir, 'questions.json'), 100);
  const hub = createHub({
    config: { token: TOKEN, port: 0, notify: false, version: 'test' },
    store: new EventStore(join(dir, 'events.json'), 100),
    messageStore: new MessageStore(join(dir, 'messages.json'), 100),
    questionStore,
    notify: async () => {},
    publicDir: join(process.cwd(), 'public'),
  });
  await new Promise((resolve) => hub.server.listen(0, '127.0.0.1', resolve));
  const { port } = hub.server.address();
  const base = `http://127.0.0.1:${port}`;
  writeFileSync(
    join(dir, 'client.json'),
    JSON.stringify({ url: base, token: TOKEN }),
  );

  const transport = new StdioClientTransport({
    command: process.execPath,
    args: ['mcp.js'],
    env: { ...process.env, ACABEI_HOME: dir },
    stderr: 'pipe',
  });
  const client = new Client({ name: 'acabei-test', version: '1.0.0' });
  const auth = { Authorization: `Bearer ${TOKEN}`, 'content-type': 'application/json' };
  try {
    await client.connect(transport);
    const asking = client.callTool({
      name: 'acabei_ask',
      arguments: {
        question: 'Qual caminho?',
        options: ['A', 'B'],
        timeoutSeconds: 30,
        project: 'acabei',
      },
    });
    let pending = null;
    for (let i = 0; i < 80 && !pending; i += 1) {
      const list = await (await fetch(`${base}/api/questions`, { headers: auth })).json();
      pending = list.questions.find((q) => q.status === 'pending') || null;
      if (!pending) await new Promise((resolve) => setTimeout(resolve, 50));
    }
    assert.ok(pending, 'a pergunta não chegou ao hub');
    assert.equal(pending.text, 'Qual caminho?');
    assert.equal(pending.source, 'mcp');
    assert.equal(pending.project, 'acabei');
    await fetch(`${base}/api/questions/${pending.id}/answer`, {
      method: 'POST',
      headers: auth,
      body: JSON.stringify({ optionIndex: 1, via: 'test' }),
    });
    const answer = await asking;
    assert.match(answer.content?.[0]?.text || '', /Resposta do dono: B/);

    const timedOut = await client.callTool({
      name: 'acabei_ask',
      arguments: { question: 'Ninguém responde?', timeoutSeconds: 1 },
    });
    assert.match(timedOut.content?.[0]?.text || '', /Sem resposta do dono/);
  } finally {
    await client.close().catch(() => {});
    await hub.close();
    rmSync(dir, { recursive: true, force: true });
  }
});
