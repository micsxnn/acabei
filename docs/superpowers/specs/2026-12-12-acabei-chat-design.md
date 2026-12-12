# Acabei 1.1 — conversa bidirecional com agentes + som próprio

**Data:** 2026-12-12
**Status:** proposta para aprovação

## Intenção

Hoje o Acabei só fala do agente para a pessoa. A próxima versão deixa a
pessoa mandar uma mensagem **enquanto o agente trabalha**, com recibo
honesto de entrega, e receber a resposta no app. Vale para qualquer agente,
não só OpenCode.

## Por que

O usuário quer corrigir rumo sem esperar o fim da tarefa: "não faça assim",
"inclua X", "me explica o que está fazendo". Se a mensagem só chega depois,
a tarefa já terminou errada. O app precisa ser um canal de conversa, não um
mural de avisos.

## Objetivos

- Hub com **caixa de entrada de mensagens** e estados explícitos:
  `queued → delivered → replied`.
- App com tela **Conversa**: enviar, acompanhar entrega e ler a resposta.
- Integração **genérica**: MCP + CLI para qualquer agente que saiba rodar
  ferramenta/comando. Sem depender de OpenCode.
- Adaptador **OpenCode** opcional: entrega via `session.prompt` com
  `delivery: "steer"` — antes da próxima chamada de modelo, mesmo no meio
  da tarefa.
- **Som personalizado** no Android, com três chimes da mesma família:
  concluído, atenção e resposta do agente.
- Nunca fingir que o agente leu: o app só mostra "entregue" quando o
  agente confirma pelo MCP/CLI/plugin.
- **Uma conversa por hub e um agente ativo por vez** no 1.1. É o caso de
  uso pessoal; suporte a vários agentes/projetos simultâneos fica para
  depois. O claim é atômico para que dois consumidores nunca entreguem a
  mesma mensagem.

## Não-objetivos

- Injetar texto no PTY/terminal de um agente arbitrário.
- Interromper à força uma geração ou ferramenta em execução.
- Anexos, áudio, grupos, múltiplos usuários ou conversa na nuvem.
- Substituir Slack/Telegram. É uma conversa curta, uma thread por hub.
- Vários agentes simultâneos ou roteamento por projeto (1.1).

## Anti-objetivos

- Mostrar "lida" sem confirmação real.
- Quebrar a tarefa do agente para entregar a mensagem.
- Exigir que o usuário saiba configurar API, token ou sessão.

## Restrições

- LAN, sem nuvem; token local.
- APK só em CI; nada de emulador/build local.
- Hub em Node; app Kotlin/Compose.
- Mensagem curta (até 2.000 caracteres), histórico limitado.

## Abordagens consideradas

1. **Inbox universal + MCP/CLI, com OpenCode `steer` (escolhida).**
   O hub guarda a mensagem e expõe ferramentas MCP (`acabei_inbox`,
   `acabei_reply`) e CLI (`acabei inbox`, `acabei reply`). O agente confirma
   a leitura ao chamar a ferramenta. No OpenCode, um plugin entrega
   automaticamente com `steer`. Portátil, honesto e sem hacks de terminal.
2. **Um adaptador por agente** (OpenCode, Claude Code, Codex, Cursor).
   Melhor experiência em cada um, mas manutenção multiplicada e nunca
   cobre "pessoas em geral".
3. **Supervisor de PTY.** Injetar no terminal do agente. Funciona no papel,
   quebra TUI e pode corromper a tarefa; rejeitado.

## Arquitetura

```
app Android ──HTTP/WS──► Hub (LAN :4747) ◄──polling/WS── plugin OpenCode
                              │
                              ├── MCP stdio  (qualquer agente)
                              ├── CLI        (qualquer agente)
                              └── thread em ~/.config/acabei/messages.json
```

- **Hub**: caixa de entrada persistente, thread, presença do agente e
  broadcast para o app.
- **Agente**: lê a inbox, confirma entrega e responde. No OpenCode, isso é
  automático via plugin. Nos demais, via MCP/CLI no próximo checkpoint.
- **App**: bolhas de usuário/agente, status, compositor e notificação de
  resposta com som próprio.

## Protocolo

Autenticação `Authorization: Bearer` em tudo, como hoje.

- `POST /api/messages` `{clientId, text}` → `queued` (idempotente por
  `clientId`; retry não duplica).
- `GET /api/messages?limit=100` → thread.
- `POST /api/messages/claim` `{agent}` → uma mensagem `queued`, marcada
  `delivered` com `claimedBy`/`claimedAt`; 204 se não há nada. Claim
  atômico; se o agente cair, a lease de 30 s devolve para a fila.
- `POST /api/messages/:id/reply` `{text}` → `replied` + resposta.
- `POST /api/agent/status` `{agent, active, sessionID, project}` → presença.
- `GET /api/agent/status` → `{active, lastSeen, project}`.
- `GET /api/health` inclui `version` e `features: ["messages", "sounds"]`.
- WS: `message`, `message-status`, `reply`, `agent` (além dos atuais).
- Texto limitado a 2.000; thread em 200 mensagens; arquivos 600.

### Concorrência e entrega

- O claim é a única forma de pegar uma mensagem; dois consumidores nunca
  recebem a mesma.
- O agente escolhe quando chamar `inbox`/plugin; no OpenCode o plugin faz
  isso sozinho. Se ninguém chamar, fica **na fila**.
- A resposta só existe quando o agente chama `acabei_reply`/`reply`. Não
  há captura automática de texto: "entregue" nunca vira "respondida" por
  adivinhação.
- O app também tem estado local **enviando** e **falhou**; falha pode ser
  reenviada com o mesmo `clientId`.

### Recibos

- **Na fila**: hub recebeu, agente ainda não confirmou.
- **Entregue**: agente chamou `inbox`/plugin e confirmou. O app pode dizer
  "o agente recebeu".
- **Respondida**: agente chamou `reply` ou o plugin capturou a resposta.
- Se o agente nunca checar, fica "na fila" para sempre — e o app diz isso.

## Integração com agentes

### MCP (genérico)

Servidor stdio `hub/mcp.js`, configurável em qualquer cliente MCP:

- `acabei_inbox` — lista/entrega mensagens pendentes (retorno imediato).
- `acabei_wait` — long-poll opcional para quem quiser esperar.
- `acabei_reply` — responde uma mensagem pelo id.
- `acabei_status` — informa se o agente está trabalhando.

Instrução padrão para o agente: "Antes de cada passo relevante, chame
`acabei_inbox`; se houver mensagem, responda com `acabei_reply` e ajuste a
tarefa."

### CLI (fallback universal)

```
acabei inbox            # lista pendentes e marca como entregues
acabei reply <id> "..." # responde
acabei listen           # bloqueia até chegar mensagem (opcional)
```

### OpenCode (adaptador automático)

Plugin server em `integrations/opencode/`:

- Assina eventos da sessão; guarda a sessão ativa e a última sessão.
- Consulta o hub a cada ~1,2 s; ao receber mensagem, chama
  `ctx.session.prompt({sessionID, text, delivery:"steer", metadata})`.
- `steer` entrega antes da próxima chamada de modelo, **mesmo no meio da
  tarefa**; uma ferramenta em execução termina antes, sem ser abortada.
- Registra a ferramenta `acabei_reply` e injeta no steer a instrução:
  "responda ao usuário com `acabei_reply` e depois continue".
- Só marca **respondida** quando a ferramenta é chamada. Sem fallback de
  texto: se o agente não responder, fica **entregue**, honestamente.
- Publica presença (`active`) no hub para o app mostrar "trabalhando".
- Se o hub estiver fora, tenta de novo; nunca derruba a sessão.

### Qualquer outro agente

Instrução/AGENTS.md/CLAUDE.md + MCP ou CLI. O app mostra "na fila" até o
agente confirmar a entrega e depois a resposta. Sem injeção de terminal.

### Presença

- `active:true` com `lastSeen` recente → **trabalhando**.
- `active:false` com `lastSeen` recente → **parado**.
- Sem status ou `lastSeen` > 15 s → **sem sinal**.
O hub devolve os três estados; a UI não inventa "parado" quando não sabe.

## App Android

### Conversa

- Rota própria, aberta por um cartão no Início ("Falar com o agente") com
  prévia da última mensagem e status.
- Cabeçalho: nome do agente/projeto + pílula "trabalhando/parado".
- Bolhas: usuário à direita (laranja), agente à esquerda (superfície).
- Status por mensagem: enviada/na fila, entregue, respondida.
- Compositor fixo acima do teclado, botão enviar com estado habilitado.
- Estado vazio: "Pergunte algo ao agente no meio da tarefa."
- Animações: bolhas entram em cascata, status faz crossfade, envio com
  escala e háptica leve; respeitar movimento reduzido.

### Notificações e som

- Novo canal **Mensagens** para resposta do agente; toque abre a Conversa.
- Resposta **não** entra no mural de eventos: é conversa. Ela atualiza o
  cartão "Conversa" do Início, o badge de não lidas e uma notificação
  própria; o desktop também recebe um `notify-send` de resposta.
- Chimes próprios, gerados offline em WAV (sem dependência):
  - `done` — duas notas suaves.
  - `attention` — três notas ascendentes, mais urgente.
  - `reply` — um toque curto e macio.
- Canais novos (`done_v2`, `attention_v2`, `messages_v1`) porque Android
  não altera o som de um canal existente; canais antigos são removidos.
- Ajuste "Som" nas configurações (auto-save), ligado por padrão; vibração
  da atenção continua.
- Serviço observa respostas e notifica mesmo com o app fechado.
- A 1.1 mantém `/api/events` e o WS antigos; app 1.1 usa
  `features` do `/api/health` para esconder a Conversa se o hub for 1.0.x,
  mostrando "atualize o hub" em vez de erro.

## Segurança

- Token atual; mensagens com permissão 600; sem nuvem.
- Texto do usuário não é executado; é apenas prompt para o agente.
- Sem anexos nesta versão.
- O plugin não loga conteúdo de mensagens; erros só com id.

## Testes e verificação

- Hub: testes de criação, claim atômico/lease, idempotência por
  `clientId`, resposta, presença/TTL, feature detection, validação, WS e
  limites; thread persistida.
- MCP: teste de ferramentas com cliente em memória/HTTP.
- Android: testes JVM de modelo/estado de mensagem; build/lint no CI.
- Manual: OpenCode com mensagem no meio de uma tarefa longa; agente confirma
  entrega, chama `acabei_reply`, o app mostra o recibo e o som toca. Testar
  também um agente só-MCP e um só-CLI.
- CI-only para APK; sem emulador.

## Decisões deixadas ao construtor

- Textos exatos, tom dos chimes, espaçamento e refinamento visual.
- Estratégia de retry/long-poll e limites finos.
- Documentação de configuração MCP para Claude Code/Codex/Cursor.

## Versão

1.1.0 (code 7), mantendo a chave de assinatura estável.
