#!/usr/bin/env node
import { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js';
import { StdioServerTransport } from '@modelcontextprotocol/sdk/server/stdio.js';
import { z } from 'zod';
import { existsSync, readFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { join } from 'node:path';

const VERSION = '1.3.0';
const agentName = process.env.ACABEI_AGENT || 'mcp';

function config() {
  const dir = process.env.ACABEI_HOME || join(homedir(), '.config', 'acabei');
  let base = 'http://127.0.0.1:4747';
  let token = '';
  try {
    const client = JSON.parse(readFileSync(join(dir, 'client.json'), 'utf8'));
    base = client.url || base;
    token = client.token || '';
  } catch { /* tenta hub.json */ }
  if (!token) {
    try {
      const hub = JSON.parse(readFileSync(join(dir, 'hub.json'), 'utf8'));
      token = hub.token || '';
      base = base || `http://127.0.0.1:${hub.port || 4747}`;
    } catch { /* sem config */ }
  }
  return { base: String(base).replace(/\/$/, ''), token };
}

async function api(path, options = {}, timeoutMs = 8000) {
  const cfg = config();
  if (!cfg.token) throw new Error('config do Acabei não encontrada em ~/.config/acabei');
  const headers = { authorization: `Bearer ${cfg.token}`, ...(options.headers || {}) };
  if (options.body) headers['content-type'] = 'application/json';
  const response = await fetch(`${cfg.base}${path}`, {
    ...options,
    headers,
    signal: AbortSignal.timeout(timeoutMs),
  }).catch(() => {
    throw new Error(`hub do Acabei não respondeu em ${cfg.base}`);
  });
  if (response.status === 204) return null;
  const body = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(body.error || `hub respondeu ${response.status}`);
  return body;
}

async function status(active, project) {
  return api('/api/agent/status', {
    method: 'POST',
    body: JSON.stringify({ agent: agentName, active, project: project || null }),
  });
}

const server = new McpServer(
  { name: 'acabei', version: VERSION },
  {
    instructions:
      'Você tem uma caixa de entrada do Acabei. Antes de cada passo relevante e antes de finalizar, chame acabei_inbox. ' +
      'Se houver mensagem do usuário, ajuste a tarefa e responda com acabei_reply usando o id recebido. ' +
      'Quando precisar de uma decisão do dono para continuar, chame acabei_ask e espere a resposta; ' +
      'se ela expirar, siga pelo caminho seguro e avise o que decidiu. ' +
      'Nunca invente uma resposta: se não houver mensagem, não responda nada.',
  },
);

server.tool(
  'acabei_inbox',
  'Pega mensagens que o dono mandou pelo app Acabei e confirma a entrega. Chame antes de cada passo relevante.',
  {
    limit: z.number().int().min(1).max(20).optional().describe('máximo de mensagens (padrão 5)'),
  },
  async ({ limit }) => {
    await status(true);
    const wanted = limit || 5;
    const messages = [];
    for (let i = 0; i < wanted; i += 1) {
      const claimed = await api('/api/messages/claim', {
        method: 'POST',
        body: JSON.stringify({ agent: agentName }),
      });
      if (!claimed?.message) break;
      const delivered = await api(`/api/messages/${encodeURIComponent(claimed.message.id)}/delivered`, {
        method: 'POST',
        body: JSON.stringify({ agent: agentName }),
      });
      messages.push(delivered.message);
    }
    if (!messages.length) {
      return { content: [{ type: 'text', text: 'Nenhuma mensagem nova do usuário.' }] };
    }
    return {
      content: [{
        type: 'text',
        text: JSON.stringify({
          messages: messages.map((m) => ({
            id: m.id,
            text: m.text,
            quote: m.quote?.text || null,
            createdAt: m.createdAt,
          })),
          instruction: 'Responda cada mensagem com acabei_reply e ajuste a tarefa.',
        }, null, 2),
      }],
    };
  },
);

server.tool(
  'acabei_reply',
  'Responde ao dono no app Acabei. Use o id da mensagem recebida em acabei_inbox.',
  {
    messageId: z.string().min(1).describe('id da mensagem'),
    text: z.string().min(1).max(2000).describe('resposta curta e direta'),
  },
  async ({ messageId, text }) => {
    const result = await api(`/api/messages/${encodeURIComponent(messageId)}/reply`, {
      method: 'POST',
      body: JSON.stringify({ text }),
    });
    return {
      content: [{
        type: 'text',
        text: `Resposta entregue ao app (${result.message.id}).`,
      }],
    };
  },
);

server.tool(
  'acabei_ask',
  'Pergunta ao dono pelo app Acabei e espera a resposta (um toque na notificação ou texto livre). Use quando precisar de uma decisão para continuar.',
  {
    question: z.string().min(1).max(500).describe('pergunta curta e objetiva'),
    options: z.array(z.string().min(1).max(40)).max(2).optional().describe('até 2 opções que viram botões na notificação'),
    timeoutSeconds: z.number().int().min(1).max(3600).optional().describe('quanto esperar pela resposta (padrão 900)'),
    project: z.string().max(200).optional().describe('nome do projeto'),
  },
  async ({ question, options, timeoutSeconds, project }) => {
    const timeoutSec = timeoutSeconds || 900;
    const created = await api('/api/questions', {
      method: 'POST',
      body: JSON.stringify({
        text: question,
        options: options || [],
        timeoutSec,
        project: project || '',
        source: agentName,
      }),
    });
    const id = created.question.id;
    let current = created.question;
    const deadline = Date.now() + timeoutSec * 1000 + 5000;
    while (current.status === 'pending' && Date.now() < deadline) {
      const waited = await api(
        `/api/questions/${encodeURIComponent(id)}/wait?timeout=25`,
        {},
        35000,
      );
      current = waited.question;
    }
    if (current.status === 'answered') {
      return {
        content: [{ type: 'text', text: `Resposta do dono: ${current.answer?.text || ''}` }],
      };
    }
    const reason = current.status === 'expired' ? 'a pergunta expirou' : 'tempo esgotado';
    return {
      content: [{
        type: 'text',
        text: `Sem resposta do dono (${reason}). Siga pelo caminho seguro e avise o que decidiu.`,
      }],
    };
  },
);

server.tool(
  'acabei_status',
  'Informa ao app se você está trabalhando ou parado.',
  {
    active: z.boolean().describe('true enquanto estiver executando a tarefa'),
    project: z.string().max(200).optional().describe('nome do projeto'),
  },
  async ({ active, project }) => {
    const state = await status(active, project);
    return {
      content: [{ type: 'text', text: `Status: ${state.active ? 'trabalhando' : 'parado'}.` }],
    };
  },
);

const transport = new StdioServerTransport();
await server.connect(transport);
console.error(`[acabei] MCP ${VERSION} · agente ${agentName} · ${config().base}`);
