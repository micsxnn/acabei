import { spawn } from 'node:child_process';
import { join } from 'node:path';

export function notifyDesktop(event, { publicDir, display = process.env.DISPLAY } = {}) {
  if (!display) return;
  const icon = join(publicDir, 'icon.svg');
  const isAttention = event.kind === 'attention';
  const title = isAttention ? `Atenção · ${event.title}` : event.title;
  const body = [event.message, event.project && `projeto: ${event.project}`, event.source && `via ${event.source}`]
    .filter(Boolean)
    .join('\n');
  const args = [
    '-a', 'Acabei',
    '-i', icon,
    '-u', isAttention ? 'critical' : 'normal',
    '-h', `string:x-acabei:kind=${event.kind}`,
    '-h', `string:x-acabei:id=${event.id}`,
    title,
    body || 'Tarefa concluída.',
  ];
  try {
    const child = spawn('notify-send', args, { detached: true, stdio: 'ignore' });
    child.on('error', () => {});
    child.unref();
  } catch {
    // Sem notify-send: o painel continua funcionando.
  }
}
