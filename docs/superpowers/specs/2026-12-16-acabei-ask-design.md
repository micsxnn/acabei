# Acabei 1.3 — Ask: pergunta na notificação, resposta num toque

**Data:** 2026-12-16
**Status:** aprovado

## Intenção

Fechar o ciclo de decisão sem o dono tocar no app nem no computador. Hoje o
agente só consegue **avisar** (`acabei "..."`, `--attention`): ele dispara o
aviso e segue em frente, sem receber resposta. O `Acabei Ask` deixa o agente
**perguntar e esperar**: a pergunta chega como notificação interativa no
celular, o dono responde com um toque num botão ou digitando direto na
notificação, e a chamada que estava bloqueada no Linux recebe a resposta e o
agente continua sozinho.

## Por que

O Acabei existe para o dono não precisar ficar na frente do computador.
Quando o agente trava numa decisão ("apago a branch?", "qual das duas
opções?"), o fluxo atual é: aviso de atenção -> pegar o celular -> abrir o
app -> achar a Conversa -> digitar -> torcer para o agente ainda estar vivo
e chamar `inbox`. Com o Ask, a decisão vira um toque na notificação e o
agente destrava na hora.

## Objetivos

- Agente pergunta pelo CLI (`acabei ask`), MCP (`acabei_ask`) ou plugin do
  OpenCode e **fica esperando** a resposta (timeout configurável).
- Notificação no Android com **até 2 botões de opção** + **resposta livre**
  (RemoteInput) direto na notificação, sem abrir o app.
- Resposta chega na hora ao chamador que estava esperando (long-poll no hub).
- Timeout honesto: sem resposta, o agente recebe "sem resposta" e segue pelo
  caminho seguro; a pergunta vira `expired`.
- A pergunta e a resposta aparecem na tela **Conversa** (bolhas do agente e
  do dono, intercaladas com as mensagens), com estado pendente / respondida
  / expirada.
- Se o celular reconectar depois de cair a rede, perguntas pendentes viram
  notificação (nada de perder a pergunta enquanto o agente espera).
- Compatível com versões antigas: hub 1.3 + app 1.2 (app ignora o que não
  conhece); app 1.3 + hub 1.2 (não há perguntas, o resto continua igual).

## Não-objetivos

- Responder pergunta pelo painel web ou por voz.
- Perguntas com anexos, imagens ou mais de 2 opções.
- Vários destinatários, grupos ou roteamento por projeto (continua uma
  conversa por hub).
- Editar a pergunta depois de criada ou trocar a resposta depois de dada
  (primeira resposta vence).
- Resposta automática/adivinhada: a resposta só existe quando o dono toca ou
  digita.

## Anti-objetivos

- Mostrar "respondida" sem o dono ter respondido.
- Bloquear o agente para sempre se o dono ignorar: sempre há timeout.
- Vazar a pergunta para fora da LAN (ou do acesso remoto já existente).
- Quebrar o protocolo 1.1/1.2: campos e tipos novos são aditivos.

## Restrições

- LAN + acesso remoto UPnP já existente; mesmo token bearer em tudo.
- Hub em Node (`node:test`), app em Kotlin/Compose compilado só no CI.
- Limites: pergunta até 500 caracteres, até 2 opções de até 40 caracteres,
  resposta até 500 caracteres, timeout de 1 s a 3600 s (padrão 900 s = 15 min).
- Arquivos de estado em `~/.config/acabei/` com permissão 600; histórico de
  perguntas limitado a 100 no hub.

## Abordagens consideradas

1. **Pergunta como entidade própria (`QuestionStore`) + espelho na Conversa
   no app (escolhida).** Mantém o mural de avisos limpo, tem estado e
   timeout próprios, e a tela de Conversa intercala as perguntas na linha do
   tempo. Custo: um store e endpoints novos.
2. **Esconder a pergunta dentro de `events` (kind `attention` + campos
   extras).** Menos peças, mas mistura histórico de avisos com estado
   pendente, dificulta timeout/idempotência e polui o mural. Rejeitada.
3. **Espera por polling curto (1 s) em vez de long-poll.** Mais simples,
   porém gera dezenas de requisições por minuto por agente esperando e
   atrasa a resposta. Rejeitada: long-poll em blocos de ~25 s no hub.

Decisões de como fazer (escolhidas na conversa):

- **Long-poll**: `GET /api/questions/:id/wait?timeout=25` devolve assim que
  a pergunta vira `answered`/`expired` ou quando o bloco expira (o cliente
  repete até o deadline).
- **Uma notificação por pergunta** (MessagingStyle não é obrigatório;
  BigTextStyle + RemoteInput + ações), atualizada/cancelada quando a
  pergunta termina; timeout da notificação acompanha o `expiresAt`.
- **Canal próprio** `questions_v1` (importância alta, som de atenção,
  vibração), separado de "Preciso de atenção".
- **Resposta na tela de Conversa**: quando há pergunta pendente, o
  compositor da Conversa responde a pergunta mais antiga; as opções também
  aparecem como botões na bolha. Ao responder pelo app, usa `via: "app"`.

## Protocolo (hub)

Autenticação `Authorization: Bearer` como em tudo.

Objeto `Question`:

```json
{
  "id": "uuid",
  "text": "Apago a branch antiga?",
  "options": ["Pode apagar", "Não mexe"],
  "project": "acabei",
  "source": "opencode",
  "createdAt": "2026-12-16T...Z",
  "expiresAt": "2026-12-16T...Z",
  "status": "pending | answered | expired",
  "answer": null
}
```

`answer` quando existe: `{ "text": "Pode apagar", "optionIndex": 0, "via": "notification", "createdAt": "ISO" }`.

Endpoints:

- `POST /api/questions` `{text, options?, timeoutSec?, project?, source?}`
  → `201 {question}` (validação → 422). Dispara WS `question`, notificação
  de desktop e long-polls.
- `GET /api/questions?limit=50` → `{questions}` (mais recentes por último).
- `GET /api/questions/:id` → `{question}` ou 404.
- `GET /api/questions/:id/wait?timeout=25` → `{question}`; bloqueia até
  terminal ou até `timeout` (1–30 s). Se ainda pendente, devolve o estado
  atual com `status: "pending"`.
- `POST /api/questions/:id/answer` `{text?, optionIndex?, via?}` →
  `200 {question, duplicate}`; `optionIndex` válido vence `text` e usa o
  texto da opção. Já respondida → `200 {duplicate: true}` com a primeira
  resposta. Expirada → `409 {error: "expired"}`. Inválida → 422. 404 se não
  existe. Dispara WS `question-answered` e acorda os waiters.
- `DELETE /api/questions` → apaga só as **terminadas** (answered/expired),
  mantém pendentes; WS `questions-cleared`. Usado pelo "Limpar conversa" do
  app.

Outros pontos:

- `GET /api/health`: `features` ganha `"questions"`; campo `questions` com
  a contagem de pendentes.
- `/api/state` e WS `snapshot`: campo `questions` com as últimas 50.
- WS: `question`, `question-answered`, `question-expired`, `questions-cleared`.
- Expiração: timer de 1 s no hub (`unref`) + checagem preguiçosa em toda
  leitura/escrita; ao expirar, persiste, faz broadcast `question-expired` e
  acorda os waiters.
- Persistência: `~/.config/acabei/questions.json`, atômico, modo 600;
  corrompido é renomeado como `.corrupt-<ts>` (igual a `messages.json`).
- `close()` limpa o timer e resolve os waiters para o servidor fechar.

## CLI

```bash
acabei ask "Apago a branch antiga?" --options "Pode apagar,Não mexe" --timeout 15m
acabei ask "Qual caminho?" --json --timeout 300
acabei questions [--json]        # últimas perguntas e respostas
```

- `--timeout` aceita `90s`, `15m`, `1h` ou segundos; padrão `15m`.
- `acabei ask` bloqueia até responder/expirar. Respondida: imprime só o
  texto da resposta no stdout e sai com código `0`. Expirou/sem resposta:
  mensagem no stderr e código `2`. Erro de hub/validação: código `1`.
- `--json` imprime o objeto da pergunta ao final.

## MCP e OpenCode

- MCP `acabei_ask`: `{question, options?, timeoutSeconds?, project?}`;
  cria a pergunta com `source: ACABEI_AGENT || "mcp"`, espera em blocos de
  ~25 s e devolve o texto da resposta ou "sem resposta (expirou); siga pelo
  caminho seguro".
- Plugin OpenCode: tool `acabei_ask` equivalente, com `source: "opencode"`
  e projeto da sessão.
- `AGENTS.md` e `docs/integrations.md`: decisões passam a preferir
  `acabei ask`; `--attention` continua para avisos sem pergunta.

## Android

- **Modelos**: `Question`, `QuestionAnswer`, `QuestionResponse`,
  `QuestionsResponse`, `AnswerQuestionRequest`; `StateResponse`,
  `WsMessage` ganham `questions`/`question`. `QuestionMerge` (puro) mescla
  por id sem rebaixar estado terminal para pendente, ordena por `createdAt`
  e corta em 50.
- **Repositório**: `questions: StateFlow<List<Question>>`,
  `incomingQuestions: SharedFlow<Question>` (emite pendentes de snapshot,
  refresh e WS `question`; o serviço deduplica), `answerQuestion(id, text?,
  optionIndex?, via)` via `resolvedSettings()` (respeita o endpoint ativo do
  acesso remoto), `upsertQuestion`, handlers WS `question`,
  `question-answered`, `question-expired`, `questions-cleared`.
- **Serviço**: observa `incomingQuestions` e posta a notificação
  interativa (dedupe por id na vida do serviço); observa `questions` e
  cancela a notificação quando a pergunta vira terminal (respondida em
  outro lugar ou expirada).
- **Notificação** (`NotificationHelper.notifyQuestion`): canal
  `questions_v1`; título "O agente pergunta", texto da pergunta, projeto
  como subtexto; até 2 ações de opção + ação "Responder" com RemoteInput;
  `setTimeoutAfter` do tempo restante; toque abre a Conversa; tag
  `question:<id>` (várias perguntas coexistem); em falha de envio, re-posta
  com aviso para tentar de novo.
- **Receiver** `QuestionActionReceiver` (`exported=false`): responde opção
  ou texto do RemoteInput chamando `repository.answerQuestion(...)` com
  `via: "notification"`, em `goAsync()` + `Dispatchers.IO`; sucesso cancela
  a notificação; falha re-posta com erro. PendingIntent de resposta com
  `FLAG_MUTABLE` (exigido pelo RemoteInput); opções com `FLAG_IMMUTABLE`.
- **Conversa**: linha do tempo combinando mensagens e perguntas. Pergunta
  pendente aparece como bolha do agente com os botões das opções e estado
  "aguardando"; respondida gera bolha do agente (pergunta) + bolha do dono
  (resposta) com rótulo "respondida"; expirada fica como pergunta com
  "sem resposta". Compositor: havendo pergunta pendente, o texto enviado
  responde a pergunta mais antiga; senão, mensagem normal. "Limpar conversa"
  apaga mensagens + perguntas terminadas (hub e app), mantendo pendentes.
- **Versão**: 1.3.0 (versionCode 15), `hub/update.json` e READMEs
  atualizados.

## Testes e verificação

- Hub: `questions.test.js` (store: validação, persistência, expiração,
  idempotência, opções, primeira resposta vence, limite) e `ask.test.js`
  (rotas, auth, long-poll acordando na resposta, timeout do wait, broadcast
  WS, desktop notify, health/state/snapshot, expiração → 409, clear de
  terminadas).
- CLI: `cli.test.js` ganha `acabei ask` respondido via API (stdout + exit 0)
  e timeout curto (exit 2); `acabei questions`.
- MCP: `mcp.test.js` ganha `acabei_ask` respondido por HTTP em paralelo.
- Plugin OpenCode: validação de sintaxe (`node --check`).
- Android: testes JVM novos (`QuestionsTest.kt`) para `QuestionMerge` e
  decodificação; build + testes no CI (Android CI).
- Manual: hub local no ar, `acabei ask` de um terminal respondido via API
  (simulando o toque da notificação); conferir `/api/health` e `acabei
  status`.
- Release: bump para 1.3.0, commit, push, tag `v1.3.0` → workflow publica
  APK e release no GitHub; conferir asset `app-release.apk`.

## Decisões deixadas ao construtor

- Textos exatos da notificação e da bolha de pergunta.
- Detalhes visuais dos botões de opção na Conversa (seguindo o tema atual).
- Tamanho dos blocos de long-poll (25 s) e do timer de expiração (1 s).
- Estrutura interna exata dos helpers de `PendingIntent`.
