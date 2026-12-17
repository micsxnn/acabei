# Acabei Ask Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Agente pergunta pelo CLI/MCP/OpenCode, o dono responde em um toque (ou texto) direto na notificação do Android, e a chamada bloqueada no computador recebe a resposta na hora.

**Architecture:** Hub ganha `QuestionStore` persistido + endpoints REST com long-poll e eventos WS. CLI, MCP e plugin OpenCode usam esses endpoints para perguntar e esperar. Android recebe perguntas por snapshot/WS, posta notificação interativa (botões + RemoteInput) via serviço e responde por HTTP; a tela Conversa intercala perguntas e respostas na linha do tempo.

**Tech Stack:** Node ≥20 ESM (`node:test`), `ws`, Zod, Kotlin/Jetpack Compose, OkHttp, DataStore, kotlinx.serialization; build Android só no GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-16-acabei-ask-design.md`

## Global Constraints

- Versão final: hub, MCP, plugin e app em `1.3.0`; `versionCode = 15`; `hub/update.json` com notas.
- Limites: pergunta ≤ 500 chars, até 2 opções de ≤ 40 chars, resposta ≤ 500 chars, timeout 1–3600 s (padrão 900).
- Persistência `~/.config/acabei/questions.json`, modo `600`, escrita atômica `tmp + rename`, histórico de 100.
- Auth bearer em todas as rotas `/api/questions*`; campos novos são aditivos (hub 1.3 + app 1.2 e vice-versa).
- `optionIndex` válido vence `text`; primeira resposta vence (duplicada devolve a primeira com `duplicate: true`); expirada → 409.
- Android: ações da notificação ≤ 3 (até 2 opções + RemoteInput); `PendingIntent` do RemoteInput com `FLAG_MUTABLE`; receiver `exported=false`.
- Nunca imprimir token/config com segredo em logs, testes ou commits.
- Comandos hub rodam em `hub/` (`npm test` = `node --test test/*.test.js`). Não há Gradle local; Kotlin valida no CI.

## Review Focus

- Resposta duplicada ou atrasada depois de expirada: duplicada devolve a primeira sem sobrescrever; expirada dá 409 e acorda waiters como `expired`.
- Snapshot atrasado rebaixando pergunta já respondida/expirada para `pending` no app: `QuestionMerge` nunca rebaixa estado terminal.
- Várias perguntas pendentes ao mesmo tempo: notificação por tag `question:<id>` (não some com as outras) e timeline ordenada; testar merge com duas pendentes.
- Long-poll caindo ou estourando o deadline: CLI/MCP repetem blocos até o deadline e terminam com saída clara (não penduram para sempre).
- Entradas inválidas de resposta/pergunta: resposta sem texto nem opção, `optionIndex` fora das opções, > 2 opções ou opção longa → 422; RemoteInput vazio é ignorado pelo receiver.

---

### Task 1: Hub — QuestionStore

**Files:**
- Create: `hub/src/questions.js`
- Test: `hub/test/questions.test.js`

**Interfaces:**
- Consumes: nada.
- Produces: `class QuestionValidationError extends Error`; `class QuestionStore { constructor(file, limit = 100); create(input): Question; list(limit = 50): Question[]; find(id): Question|null; answer(id, input): {question, duplicate}|{error:'not_found'|'expired'}|{question, duplicate}; expireDue(now = Date.now()): Question[]; clearFinished(): number; pendingCount(): number; count(): number }`. Constantes: `DEFAULT_TIMEOUT_SEC = 900`, `MAX_TIMEOUT_SEC = 3600`.

- [ ] **Step 1: Write failing tests** em `hub/test/questions.test.js`:
  - `create` valida texto obrigatório (≤500), opções array de até 2 strings não vazias ≤40, `timeoutSec` inteiro 1–3600 (default 900), e lança `QuestionValidationError`.
  - `create` gera `id`, `status: 'pending'`, `answer: null`, `expiresAt` coerente com `timeoutSec`.
  - `answer` com `optionIndex: 1` devolve `answer.text === options[1]`; `answer` com texto livre; `answer` duplicada devolve `duplicate: true` e mantém a primeira; `answer` sem texto nem opção lança `QuestionValidationError`; índice inválido lança.
  - `answer` após `expireDue` futuro (`expiresAt` passado via `timeoutSec: 1` + `expireDue(Date.now() + 5000)`) devolve `{error: 'expired'}` e `expireDue` retorna a pergunta expirada uma vez só.
  - persiste e recarrega de arquivo (nova instância `QuestionStore(file)`); arquivo corrompido vira `.corrupt-*` e não lança; corte de histórico em `limit`.
- [ ] **Step 2: Rodar e ver falhar** `cd hub && node --test test/questions.test.js` (import inexistente).
- [ ] **Step 3: Implementar `hub/src/questions.js`** seguindo `messages.js` (load/save atômicos, `text()` helper, `#save` mode 600). `create` usa `randomUUID`, guarda `project`/`source` string ≤200/≤120; `answer` chama `expireDue()` antes de buscar; `via` string ≤40 default `'api'`; `clearFinished()` remove só `status !== 'pending'` e salva.
- [ ] **Step 4: Rodar** `cd hub && node --test test/questions.test.js` → PASS.
- [ ] **Step 5: Commit** `feat(hub): QuestionStore para o Acabei Ask`.

### Task 2: Hub — API, long-poll, expiração, WS e estado

**Files:**
- Modify: `hub/src/server.js`, `hub/src/main.js`, `hub/package.json` (version 1.3.0), `hub/update.json` (versão/notas finais), `hub/src/config.js` (version `1.3.0`)
- Test: `hub/test/ask.test.js` (novo); `hub/test/server.test.js`, `hub/test/cli.test.js`, `hub/test/mcp.test.js` (passar `questionStore` nos helpers)

**Interfaces:**
- Consumes: `QuestionStore`, `QuestionValidationError` da Task 1.
- Produces: `createHub({...existing, questionStore})` obrigatório; rotas `POST/GET/DELETE /api/questions`, `GET /api/questions/:id`, `GET /api/questions/:id/wait?timeout=`, `POST /api/questions/:id/answer`; `features` inclui `'questions'`; `/api/health` campo `questions` (pendentes); `/api/state` e snapshot campo `questions` (`list(50)`); WS `question`, `question-answered`, `question-expired`, `questions-cleared`.

- [ ] **Step 1: Atualizar helpers existentes** (`server.test.js`, `cli.test.js`, `mcp.test.js`) passando `questionStore: new QuestionStore(join(dir, 'questions.json'), 100)`; criar `hub/test/ask.test.js` com `startHub` próprio (mesmo padrão de `server.test.js`).
- [ ] **Step 2: Testes falhando** em `ask.test.js`:
  - health tem `features.includes('questions')`; rotas `/api/questions` exigem token (401).
  - `POST /api/questions` 201 + query `pendingCount() === 1`, WS `question`, `notify` chamado; payload inválido → 422; sem texto → 422; >2 opções → 422.
  - `GET /api/questions` e `/api/state` mostram a pergunta; snapshot WS tem `questions`.
  - long-poll: `GET /api/questions/:id/wait?timeout=5` fica pendente, outro fetch responde `optionIndex: 0`, e o wait resolve com `status: 'answered'`, `duplicate: false`; WS `question-answered`. Resposta duplicada → 200 `duplicate: true` e texto da primeira. Resposta sem texto/opção → 422; id inexistente → 404; índice fora → 422.
  - wait timeout curto (`timeout=1`) devolve `{question}` ainda `pending` perto de 1 s (não 5).
  - expiração: pergunta `timeoutSec: 1`; aguardar ~1,2 s; `POST answer` → 409 `expired`; `GET /api/questions/:id` → `status: 'expired'`; WS `question-expired`; wait acorda com `expired`.
  - `DELETE /api/questions` apaga só terminadas (mantém pendente) e faz broadcast `questions-cleared`.
  - `close()` com wait aberto encerra sem pendurar (wait resolve e `cleanup` retorna).
- [ ] **Step 3: Implementar em `server.js`**: validar `questionStore`; `features` add `'questions'`; helper `flushExpired()` (roda `expireDue`, broadcast `question-expired` + resolve waiters); `Map<id, Set<fn>> waiters`; timer `setInterval(flushExpired, 1000)` com `unref`; rotas na ordem: `/api/questions` (GET/POST/DELETE), `/api/questions/:id/(wait|answer)`, `/api/questions/:id`; `wait` default 25 s clamp 1–30, registra waiter e timer do bloco, remove listener em `req.close`; `POST /api/questions` dispara `notify({kind:'attention', title:'O agente pergunta', message: [text, options.join(' / ')].filter(Boolean).join('\n'), project, source, id})` best-effort; `DELETE /api/questions` chama `clearFinished()` e broadcast `questions-cleared`; `close()` limpa timer, resolve waiters e responde abertos. `main.js` instancia `QuestionStore(join(config.dir,'questions.json'),100)` e passa.
- [ ] **Step 4: Rodar** `cd hub && npm test` → todos PASS.
- [ ] **Step 5: Commit** `feat(hub): endpoints, long-poll e eventos WS do Ask`.

### Task 3: CLI — `acabei ask` e `acabei questions`

**Files:**
- Modify: `hub/bin/acabei`
- Test: `hub/test/cli.test.js`

**Interfaces:**
- Consumes: API da Task 2.
- Produces: comando `ask` (flags `--options "A,B"`, `--timeout <90s|15m|1h>`, `--json`, `--project`, `--source`) e `questions [--json]`; `parseDuration` interno; `call(path, options, withAuth, timeoutMs = 12000)`.

- [ ] **Step 1: Testes falhando** em `cli.test.js`:
  - `ask` respondido: spawn `bin/acabei --url base --token TOKEN ask "Apago a branch?" --options "Pode apagar,Não mexe" --timeout 30s`; aguardar pergunta aparecer em `GET /api/questions` (poll 50 ms), responder via `POST /api/questions/:id/answer {optionIndex: 0, via: 'test'}`; `stdout.trim() === 'Pode apagar'`; exit 0; pergunta `answered`.
  - `ask` expira: `--timeout 1s` em pergunta com `timeout` 1 s → exit code 2 e stderr menciona expirou/sem resposta (helper `execFile` que captura `error.code`).
  - `questions` lista pergunta respondida (`stdout` contém texto e `respondida`).
- [ ] **Step 2: Rodar e ver falhar** `cd hub && node --test test/cli.test.js`.
- [ ] **Step 3: Implementar**: novas flags em `parse` (`--options`, `--timeout`); `ask` cria pergunta (`source: flags.source || 'cli'`, projeto `flags.project || ''`) e faz loop `GET /api/questions/:id/wait?timeout=25` com `call(..., true, 35000)` até `status !== 'pending'` ou deadline (`Date.now() > criadaEm + timeoutMs + 10000`); `answered` imprime `answer.text` (ou JSON) e sai 0; `expired`/deadline escreve no stderr e sai 2; `questions` imprime `id`, status pt (`pendente`/`respondida`/`expirada`), texto, opções e resposta. Atualizar `HELP`.
- [ ] **Step 4: Rodar** `cd hub && npm test` → PASS.
- [ ] **Step 5: Commit** `feat(cli): acabei ask e acabei questions`.

### Task 4: Agentes — MCP `acabei_ask` e OpenCode

**Files:**
- Modify: `hub/mcp.js`, `integrations/opencode/index.js`
- Test: `hub/test/mcp.test.js`

**Interfaces:**
- Consumes: API da Task 2.
- Produces: MCP tool `acabei_ask({question, options?, timeoutSeconds?, project?})`; `api(path, options, timeoutMs = 8000)` no MCP; tool `acabei_ask` no plugin com mesmos campos; `VERSION = '1.3.0'` em ambos.

- [ ] **Step 1: Teste falhando** em `mcp.test.js`: chamar `acabei_ask` com `{question: 'Qual caminho?', options: ['A', 'B'], timeoutSeconds: 30}` em paralelo; aguardar aparecer pendente no `questionStore`, responder `optionIndex: 1` via HTTP; resultado do tool contém `'B'`. Testar também timeout curto (`timeoutSeconds: 1` com hub aceitando) retorna texto de sem resposta/expirou. Ajustar helper para `QuestionStore`.
- [ ] **Step 2: Rodar e ver falhar** `cd hub && node --test test/mcp.test.js`.
- [ ] **Step 3: Implementar MCP e plugin**: `api` aceitar `timeoutMs`; helper interno `askQuestion({question, options, timeoutSeconds, project}, source)` com POST + loop de wait em blocos de 25 s (timeout HTTP 35 s) e deadline `timeoutSeconds*1000 + 5000`; retorno MCP texto `Resposta do dono: "<texto>"` ou `Sem resposta do dono (expirou). Siga pelo caminho seguro e avise o que decidiu.` Instruções do MCP mencionam `acabei_ask`. Plugin OpenCode registra tool dentro do `ctx.tool.transform` existente (`name: 'acabei_ask'`, schema com `question`, `options` array max 2, `timeoutSeconds` number, `project` string; `execute` usa o mesmo loop e retorna `{ content: ... }`). Validar sintaxe com `node --check hub/mcp.js integrations/opencode/index.js`.
- [ ] **Step 4: Rodar** `cd hub && npm test` → PASS; `node --check` dois arquivos → OK.
- [ ] **Step 5: Commit** `feat(agents): acabei_ask no MCP e no OpenCode`.

### Task 5: Android — dados, merge e repositório

**Files:**
- Modify: `android/app/src/main/java/com/micaelsan/acabei/data/Models.kt`, `AcabeiClient.kt`, `AcabeiRepository.kt`
- Test: `android/app/src/test/java/com/micaelsan/acabei/QuestionsTest.kt`

**Interfaces:**
- Consumes: API da Task 2; `resolvedSettings()` e padrões de WS/repo atuais.
- Produces: modelos `Question`, `QuestionAnswer`, `QuestionResponse`, `QuestionsResponse`, `AnswerQuestionRequest`; `QuestionMerge.merge(current, incoming, limit = 50)`, `QuestionMerge.pending(list)`; `EventJson.decodeQuestionResponse(text)`; `AcabeiClient.answerQuestion(settings, questionId, text, optionIndex, via): Question`; `AcabeiRepository.questions: StateFlow<List<Question>>`, `incomingQuestions: SharedFlow<Question>`, `answerQuestion(questionId, text = null, optionIndex = null, via = "app"): Question`; `StateResponse.questions`; `WsMessage.questions`/`question`; `clearConversation()` também limpa perguntas terminadas (chama `DELETE /api/questions` best-effort + filtra local); handler WS `questions-cleared`.

- [ ] **Step 1: Teste JVM falhando** `QuestionsTest.kt`: merge ordena por `createdAt`, corta em limite, mantém terminal quando snapshot traz `pending` antigo, preserva duas pendentes; `EventJson.decodeWsMessage` com `type: "question"` e `question-answered` decodifica; `EventJson.decodeQuestionResponse` lê `duplicate`. Seguir estilo de `UpdateCheckTest.kt`.
- [ ] **Step 2: Implementar** modelos com defaults (`status = "pending"`, `options = emptyList()`, `answer = null`); cliente com `POST /api/questions/<Uri.encode(id)>/answer` e corpo `AnswerQuestionRequest` (nulls omitidos pelo Json atual); no repositório: `_questions`, `_incomingQuestions`, `applyQuestions(incoming)` (merge + emite cada `pending` de `incoming` para o serviço), `upsertQuestion`, `answerQuestion` usando `resolvedSettings()`, snapshots/refresh aplicam `state.questions`, WS trata `question` (upsert + emite se pendente), `question-answered`, `question-expired`, `questions-cleared` (filtra pendentes). `AcabeiClient` ganha `clearQuestions(settings)` (`DELETE /api/questions`).
- [ ] **Step 3: Conferir imports/sintaxe** com revisão manual (sem Gradle local); o CI valida na Task 8.
- [ ] **Step 4: Commit** `feat(android): modelos, merge e repositório do Ask`.

### Task 6: Android — notificação interativa, receiver e serviço

**Files:**
- Modify: `android/app/src/main/java/com/micaelsan/acabei/notifications/NotificationHelper.kt`, `util/AcabeiIntents.kt`, `service/AcabeiService.kt`, `android/app/src/main/AndroidManifest.xml`
- Create: `android/app/src/main/java/com/micaelsan/acabei/notifications/QuestionActionReceiver.kt`

**Interfaces:**
- Consumes: `AcabeiRepository.incomingQuestions/questions/answerQuestion` (Task 5), `AcabeiIntents`.
- Produces: canal `questions_v1`; `NotificationHelper.notifyQuestion(question, settings, errorMessage = null)` (tag `question:<id>`) e `NotificationHelper.cancelQuestion(context, id)`; `AcabeiIntents.questionOptionPendingIntent(context, questionId, optionIndex)` e `questionReplyPendingIntent(context, questionId)`; `QuestionActionReceiver` com `ACTION_QUESTION_OPTION`, `ACTION_QUESTION_REPLY`, `EXTRA_QUESTION_ID`, `EXTRA_OPTION_INDEX`, `KEY_REPLY`; serviço deduplica ids notificados e cancela ao virar terminal.

- [ ] **Step 1: Implementar** canal `questions_v1` (HIGH, som `acabei_attention`, vibração) nos canais existentes; `notifyQuestion` com BigTextStyle, ações de opção (≤2, `FLAG_IMMUTABLE`), ação "Responder" com `RemoteInput` (`KEY_REPLY`, PendingIntent `FLAG_MUTABLE` e explícito para o receiver), `setTimeoutAfter` do restante até `expiresAt`, contentIntent para a Conversa, `setSilent(!settings.sound)`, retorno antecipado sem `POST_NOTIFICATIONS`; `cancelQuestion` usa `NotificationManagerCompat.from(context).cancel(tag, QUESTION_NOTIFICATION_ID)`.
- [ ] **Step 2: Receiver** em `goAsync()` + `CoroutineScope(Dispatchers.IO).launch` com `SupervisorJob`: obtém texto do `RemoteInput` (trim; vazio retorna) ou índice; chama `(applicationContext as AcabeiApp).repository.answerQuestion(id, text, optionIndex, "notification")`; sucesso → `NotificationHelper.cancelQuestion`; falha → relê pergunta de `repository.questions.value` e re-posta com mensagem de erro (se existir). Registrar `<receiver ... android:exported="false"/>` no manifest.
- [ ] **Step 3: Serviço**: coletores novos em `AcabeiService` (flags `observingQuestions`, `observingQuestionUpdates`): `incomingQuestions` com `notifiedQuestions: LinkedHashSet<String>` (limite 100) e `notifyQuestion`; `questions` cancela notificação de ids notificados que viraram `status != "pending"`. Usar `AcabeiSettings()` default quando settings ainda não carregou. `startInForeground` já usa `Connected.remote`.
- [ ] **Step 4: Commit** `feat(android): notificação interativa do Ask`.

### Task 7: Android — Conversa com perguntas

**Files:**
- Modify: `android/app/src/main/java/com/micaelsan/acabei/ui/chat/ConversationScreen.kt`
- Test: coberto por compilação no CI (Task 8).

**Interfaces:**
- Consumes: `repository.questions`, `repository.answerQuestion`, `repository.sendMessage`, `repository.clearConversation`.
- Produces: linha do tempo combinada `ThreadItem` (mensagens atuais + bolha de pergunta + bolha de resposta), botões de opção na pergunta pendente, compositor respondendo a pergunta pendente mais antiga (`via = "app"`), empty state considera perguntas, rolagem/`markChatSeen` reage a `questions.size`.

- [ ] **Step 1: Implementar** na `ConversationScreen` seguindo o visual existente (bolhas, cores/tema): coletar `questions`; montar timeline ordenada por `createdAt` (pergunta agente; resposta do dono quando `answer != null`; expirada com rótulo "sem resposta"); pergunta pendente com rótulo "aguardando" e até 2 botões de opção que chamam `answerQuestion(question.id, optionIndex = i, via = "app")`; compositor com placeholder "Responder ao agente…" quando há pendente e envio respondendo a mais antiga; limpar conversa usa `repository.clearConversation()`; `LaunchedEffect(messages.size, questions.size)`.
- [ ] **Step 2: Commit** `feat(android): pergunta e resposta na tela Conversa`.

### Task 8: Documentação, versão 1.3.0 e release

**Files:**
- Modify: `AGENTS.md`, `docs/integrations.md`, `README.pt-BR.md`, `README.md`, `README.es.md`, `README.zh-CN.md`, `android/app/build.gradle.kts` (`versionCode = 15`, `versionName = "1.3.0"`), `hub/update.json`, `hub/src/config.js`, `hub/package.json`, `hub/mcp.js`, `integrations/opencode/index.js`.

**Interfaces:**
- Consumes: tudo das tasks anteriores.
- Produces: docs do Ask em cada superfície, versão 1.3.0 em tudo, release GitHub `v1.3.0` com `app-release.apk`.

- [ ] **Step 1: Atualizar docs**: AGENTS.md (decisões com `acabei ask`, timeout e fallback), `docs/integrations.md` (API, CLI, MCP, OpenCode, Android), READMEs com seção curta do Ask (pt-BR e en completos; es/zh espelhando o formato existente).
- [ ] **Step 2: Versão**: `versionCode 15`/`versionName 1.3.0`; `hub/update.json` com notas do Ask e `publishedAt` do momento; `config.js`/`package.json`/`mcp.js`/plugin em `1.3.0`.
- [ ] **Step 3: Verificação local**: `cd hub && npm test` todos PASS; `node --check` MCP e plugin; `git diff --check`; revisar diff completo (`git diff main...HEAD` ou staged).
- [ ] **Step 4: Commit** `feat: Acabei Ask — pergunta na notificação, resposta na hora (1.3.0)`.
- [ ] **Step 5: Push e release**: `git push origin main`; aguardar/validar CI `hub.yml`; `git tag v1.3.0 && git push origin v1.3.0`; acompanhar workflow Android até concluir; baixar/verificar asset `app-release.apk` no GitHub Release; corrigir qualquer falha de compilação e repetir (nova tag se necessário).
- [ ] **Step 6: Pós-release local (best effort)**: baixar `app-release.apk` da release para `dist/app-release.apk` (ignorado pelo git) e reiniciar `acabei-hub.service` para servir 1.3.0; conferir `/api/health` local.
