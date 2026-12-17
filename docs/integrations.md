# Integrações do Acabei

O hub é genérico. O app manda mensagens; o agente lê pelo **MCP** ou **CLI** e
responde. O OpenCode tem um adaptador automático opcional. Na 1.3 o agente
também pode **perguntar e esperar**: o dono responde pela notificação do
celular e o agente continua.

## Regras de entrega

- Só existe **uma conversa por hub** e **um agente ativo por vez** no 1.1.
- O agente confirma a leitura ao pegar a mensagem (claim/delivered).
- A resposta só existe quando o agente chama `acabei_reply`/`acabei reply`.
- O app mostra: **na fila → entregue → respondida**. Sem fingir leitura.
- Uma ferramenta em execução não é abortada; o OpenCode entrega a mensagem
  antes da próxima chamada de modelo (`steer`).
- No Ask, a primeira resposta vence; sem resposta até o timeout, a pergunta
  vira `expired` e o agente segue pelo caminho seguro.

## MCP (qualquer agente)

Servidor stdio: `hub/mcp.js` (dependências em `hub/package.json`).

Exemplo de configuração de cliente MCP:

```json
{
  "mcpServers": {
    "acabei": {
      "command": "node",
      "args": ["/caminho/para/acabei/hub/mcp.js"]
    }
  }
}
```

Ferramentas:

- `acabei_inbox` — pega e confirma as mensagens pendentes.
- `acabei_reply` — responde uma mensagem pelo `messageId`.
- `acabei_ask` — pergunta ao dono e espera a resposta (`question`,
  `options?` até 2, `timeoutSeconds?`, `project?`).
- `acabei_status` — informa `trabalhando`/`parado`.

Mensagens podem carregar `quote: {id, text}` (o “responder” com citação do
app). O agente recebe o trecho citado no prompt/JSON.

Instrução para o agente (AGENTS.md, CLAUDE.md, regras do Cursor/Codex):

```text
Antes de cada passo relevante e antes de finalizar, chame acabei_inbox.
Se houver mensagem do dono, ajuste a tarefa e responda com acabei_reply
usando o id recebido. Quando precisar de uma decisão, chame acabei_ask e
espere a resposta; se expirar, siga pelo caminho seguro e avise o que
decidiu. Nunca invente uma resposta quando não houver mensagem.
```

## CLI (qualquer agente com shell)

```bash
acabei inbox            # pega e confirma mensagens (texto)
acabei inbox --json     # idem, em JSON
acabei listen           # espera a próxima mensagem (até 10 min)
acabei reply <id> "..." # responde
acabei messages         # histórico da conversa
acabei clear-chat       # apaga a conversa no hub
acabei say "..."        # manda uma mensagem ao agente (do Linux)
acabei ask "..." [--options "A,B"] [--timeout 15m]
                        # pergunta e espera a resposta (stdout; exit 2 se expirar)
acabei questions        # últimas perguntas e respostas
acabei status
```

O agente deve rodar `acabei inbox` nos mesmos checkpoints indicados acima.
O `inbox` marca a mensagem como **entregue**; o `reply` como **respondida**.

## OpenCode (automático)

O plugin em `integrations/opencode/` lê `~/.config/acabei/client.json`,
acompanha a sessão ativa e usa:

```ts
ctx.session.prompt({ sessionID, text, delivery: "steer" })
```

Isso entrega antes da próxima chamada de modelo, mesmo no meio da tarefa.
Ele também registra as ferramentas `acabei_reply` e `acabei_ask`. Carregue o diretório em
`plugins` no `opencode.json(c)`:

```jsonc
{
  "plugins": ["/caminho/para/acabei/integrations/opencode"]
}
```

Não há resposta automática por texto: o agente precisa chamar
`acabei_reply`. Se ele não chamar, o app mostra **entregue**, não
"respondida".

## Ask — pergunta com resposta (1.3)

O agente pergunta e fica bloqueado até o dono responder. No celular chega
uma notificação de alta prioridade com até 2 botões de opção e um campo de
resposta inline (RemoteInput); responder não abre o app. A resposta volta
pelo long-poll para o CLI (`stdout`), MCP, plugin do OpenCode ou qualquer
script.

API (autenticada com bearer, como todo o resto):

- `POST /api/questions` `{text, options?, timeoutSec?, project?, source?}`
  → `201 {question}`. Limites: `text` ≤ 500, até 2 opções de ≤ 40 chars,
  `timeoutSec` inteiro de 1 a 3600 (padrão 900).
- `GET /api/questions?limit=50` → `{questions}`.
- `GET /api/questions/:id` → `{question}`.
- `GET /api/questions/:id/wait?timeout=25` → segura a conexão (1–30 s) e
  devolve `{question}` assim que a pergunta for respondida ou expirar; se
  o bloco acabar antes, devolve `status: "pending"` e o cliente repete.
- `POST /api/questions/:id/answer` `{text?, optionIndex?, via?}` →
  `200 {question, duplicate}`. `optionIndex` válido vence `text`. Primeira
  resposta vence; responder de novo devolve a primeira com
  `duplicate: true`. Pergunta expirada → `409 {error: "expired"}`.
- `DELETE /api/questions` → apaga só as terminadas (answered/expired);
  pendentes ficam.

Status: `pending → answered | expired`. Eventos WS: `question`,
`question-answered`, `question-expired`, `questions-cleared`. O `/api/state`
e o `snapshot` incluem `questions`; `/api/health` traz `questions`
(pendentes) e `features` inclui `"questions"`.

CLI:

```bash
acabei ask "Apago a branch antiga?" --options "Pode apagar,Não mexe" --timeout 15m
# stdout: Pode apagar   (exit 0)
# se expirar/sem resposta: stderr + exit 2
acabei ask "Qual caminho?" --json --timeout 300
acabei questions
```

No MCP e no OpenCode, `acabei_ask` faz o mesmo: cria a pergunta, espera em
blocos de 25 s até o deadline e devolve `Resposta do dono: "<texto>"` ou
uma mensagem de sem resposta. No OpenCode o `project` padrão é o da sessão.

No Android, perguntas pendentes disparam a notificação `questions_v1` (som
de atenção), uma por pergunta (tag `question:<id>`), com timeout igual ao
`expiresAt`. Responder pelo botão, pelo texto inline ou pela tela Conversa
usa o endpoint de resposta com `via: "notification"` ou `via: "app"`. A
tela Conversa intercala pergunta e resposta na linha do tempo; quando há
uma pergunta pendente, o compositor responde a mais antiga. "Limpar
conversa" apaga mensagens e perguntas terminadas, mantendo pendentes.

## Vários agentes

O 1.1 aceita **um agente ativo por hub**. O `claim` é atômico: se o plugin e
o MCP estiverem no mesmo agente, só um recebe cada mensagem. Para vários
agentes/projetos ao mesmo tempo, será preciso um alvo por conversa (próxima
versão).

## Atualizações do app

O hub serve `GET /api/update` a partir de `hub/update.json`:

```json
{
  "version": "1.4.0",
  "versionCode": 18,
  "notes": ["..."],
  "publishedAt": "2026-..."
}
```

O app também consulta a última release direto no GitHub (no máximo uma vez
por hora), então o card aparece mesmo sem pareamento; o download abre o
`/apk` do hub quando disponível. O app compara a versão com a instalada,
mostra o card e manda uma notificação uma vez por versão.

Ao publicar uma versão:

1. suba `versionCode`/`versionName` em `android/app/build.gradle.kts`;
2. atualize `hub/update.json` com a mesma versão e notas;
3. crie a tag `vX.Y.Z` e faça push (o CI gera o APK de release);
4. baixe o `Acabei_v_<versão>.apk` para `dist/app-release.apk` (o `/apk` serve esse arquivo com o nome `acabei.apk`).
