// Ponte opcional entre o hub do Acabei e o OpenCode V2.
// Entrega mensagens do app no meio da tarefa com session.prompt({ delivery: "steer" })
// e expõe a ferramenta acabei_reply para o agente responder.
import { readFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { join } from 'node:path';

const VERSION = '1.3.0';
const AGENT = 'opencode';

function hub() {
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
      const config = JSON.parse(readFileSync(join(dir, 'hub.json'), 'utf8'));
      token = config.token || '';
      base = base || `http://127.0.0.1:${config.port || 4747}`;
    } catch { /* sem config */ }
  }
  return { base: String(base).replace(/\/$/, ''), token };
}

async function api(path, options = {}, timeoutMs = 8000) {
  const cfg = hub();
  if (!cfg.token) throw new Error('config do Acabei não encontrada');
  const headers = { authorization: `Bearer ${cfg.token}`, ...(options.headers || {}) };
  if (options.body) headers['content-type'] = 'application/json';
  const response = await fetch(`${cfg.base}${path}`, {
    ...options,
    headers,
    signal: AbortSignal.timeout(timeoutMs),
  }).catch(() => {
    throw new Error(`hub não respondeu em ${cfg.base}`);
  });
  if (response.status === 204) return null;
  const body = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(body.error || `hub respondeu ${response.status}`);
  return body;
}

export default {
  id: 'acabei.bridge',
  async setup(ctx) {
    let activeSession = null;
    let lastSession = null;
    let polling = false;
    let lastErrorAt = 0;
    let timer = null;
    let controller = null;

    const project = ctx.location?.project?.canonical || ctx.location?.directory || null;

    async function postStatus(active) {
      const sessionID = activeSession || lastSession;
      if (!sessionID) return;
      try {
        await api('/api/agent/status', {
          method: 'POST',
          body: JSON.stringify({
            agent: AGENT,
            active,
            sessionID,
            project,
          }),
        });
      } catch { /* heartbeat é best effort */ }
    }

    // Ferramenta explícita: a resposta só existe quando o agente a chama.
    try {
      await ctx.tool.transform((editor) => {
        editor.add({
          name: 'acabei_reply',
          description:
            'Responde ao dono no app Acabei. Use o id da mensagem recebida pela ponte do Acabei.',
          input: {
            type: 'object',
            properties: {
              messageId: { type: 'string' },
              text: { type: 'string' },
            },
            required: ['messageId', 'text'],
            additionalProperties: false,
          },
          options: { codemode: true },
          execute: async (input) => {
            const messageId = String(input?.messageId || '');
            const text = String(input?.text || '').slice(0, 2000);
            if (!messageId || !text) return { content: 'id e texto são obrigatórios' };
            const result = await api(`/api/messages/${encodeURIComponent(messageId)}/reply`, {
              method: 'POST',
              body: JSON.stringify({ text }),
            });
            return { content: `Resposta entregue ao app (${result.message.id}).` };
          },
        });
        editor.add({
          name: 'acabei_ask',
          description:
            'Pergunta ao dono pelo app Acabei e espera a resposta (um toque na notificação ou texto livre). Use quando precisar de uma decisão para continuar.',
          input: {
            type: 'object',
            properties: {
              question: { type: 'string' },
              options: { type: 'array', items: { type: 'string' }, maxItems: 2 },
              timeoutSeconds: { type: 'number' },
              project: { type: 'string' },
            },
            required: ['question'],
            additionalProperties: false,
          },
          options: { codemode: true },
          execute: async (input) => {
            const questionText = String(input?.question || '').trim();
            if (!questionText) return { content: 'a pergunta é obrigatória' };
            const options = Array.isArray(input?.options)
              ? input.options.map((o) => String(o)).filter((o) => o.trim()).slice(0, 2)
              : [];
            const timeoutSec = Math.max(1, Math.min(Number(input?.timeoutSeconds) || 900, 3600));
            const created = await api('/api/questions', {
              method: 'POST',
              body: JSON.stringify({
                text: questionText,
                options,
                timeoutSec,
                project: input?.project || project || '',
                source: AGENT,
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
              return { content: `Resposta do dono: ${current.answer?.text || ''}` };
            }
            const reason = current.status === 'expired' ? 'a pergunta expirou' : 'tempo esgotado';
            return {
              content: `Sem resposta do dono (${reason}). Siga pelo caminho seguro e avise o que decidiu.`,
            };
          },
        });
      });
    } catch (error) {
      console.error('[acabei] não consegui registrar acabei_reply:', error.message);
    }

    // Recupera a sessão mais recente do projeto para o caso do plugin carregar no meio da tarefa.
    try {
      const page = await ctx.session.list({ directory: ctx.location?.directory, limit: 5 });
      const root = (page?.data || []).find((session) => !session.parentID);
      if (root?.id) lastSession = root.id;
    } catch { /* segue sem sessão */ }

    // Eventos: descobre a sessão de topo que está trabalhando e publica presença.
    controller = new AbortController();
    void (async () => {
      try {
        for await (const event of ctx.event.subscribe({
          types: [
            'session.execution.started',
            'session.execution.succeeded',
            'session.execution.failed',
            'session.execution.interrupted',
            'session.idle',
          ],
          signal: controller.signal,
        })) {
          const sessionID = event?.data?.sessionID;
          if (!sessionID) continue;
          if (event.type === 'session.execution.started') {
            if (activeSession) continue;
            let isRoot = true;
            try {
              const session = await ctx.session.get({ sessionID });
              isRoot = !session?.parentID;
            } catch { /* assume topo */ }
            if (!isRoot) continue;
            activeSession = sessionID;
            lastSession = sessionID;
            await postStatus(true);
          } else if (activeSession === sessionID) {
            activeSession = null;
            await postStatus(false);
          }
        }
      } catch (error) {
        if (error?.name !== 'AbortError') {
          console.error('[acabei] stream de eventos parou:', error.message);
        }
      }
    })();

    async function poll() {
      if (polling) return;
      polling = true;
      try {
        if (!lastSession) {
          try {
            const page = await ctx.session.list({ directory: ctx.location?.directory, limit: 5 });
            const root = (page?.data || []).find((session) => !session.parentID);
            if (root?.id) lastSession = root.id;
          } catch { /* tenta no próximo ciclo */ }
        }
        const sessionID = activeSession || lastSession;
        await postStatus(Boolean(activeSession));
        if (!sessionID) return;

        const claimed = await api('/api/messages/claim', {
          method: 'POST',
          body: JSON.stringify({ agent: AGENT }),
        });
        const message = claimed?.message;
        if (!message) return;

        const quote = message.quote?.text
          ? `\n[Em resposta a: "${message.quote.text}"]\n`
          : '';
        const prompt =
          `[Mensagem do dono pelo app Acabei — id ${message.id}]\n${quote}${message.text}\n\n` +
          `Responda ao dono usando a ferramenta acabei_reply com messageId "${message.id}" ` +
          `antes de continuar a tarefa.`;

        try {
          await ctx.session.prompt({
            sessionID,
            text: prompt,
            delivery: 'steer',
            metadata: { acabeiMessageId: message.id },
          });
          await api(`/api/messages/${encodeURIComponent(message.id)}/delivered`, {
            method: 'POST',
            body: JSON.stringify({ agent: AGENT }),
          });
        } catch (error) {
          await api(`/api/messages/${encodeURIComponent(message.id)}/release`, {
            method: 'POST',
            body: JSON.stringify({ agent: AGENT }),
          }).catch(() => {});
          throw error;
        }
      } catch (error) {
        if (Date.now() - lastErrorAt > 10_000) {
          lastErrorAt = Date.now();
          console.error('[acabei] ponte:', error.message);
        }
      } finally {
        polling = false;
      }
    }

    timer = setInterval(() => void poll(), 1200);
    void poll();
    console.log(`[acabei] ponte ${VERSION} ativa · ${project || 'sem projeto'}`);

    return () => {
      if (timer) clearInterval(timer);
      controller?.abort();
    };
  },
};
