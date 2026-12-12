# Integrações do Acabei

O hub é genérico. O app manda mensagens; o agente lê pelo **MCP** ou **CLI** e
responde. O OpenCode tem um adaptador automático opcional.

## Regras de entrega

- Só existe **uma conversa por hub** e **um agente ativo por vez** no 1.1.
- O agente confirma a leitura ao pegar a mensagem (claim/delivered).
- A resposta só existe quando o agente chama `acabei_reply`/`acabei reply`.
- O app mostra: **na fila → entregue → respondida**. Sem fingir leitura.
- Uma ferramenta em execução não é abortada; o OpenCode entrega a mensagem
  antes da próxima chamada de modelo (`steer`).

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
- `acabei_status` — informa `trabalhando`/`parado`.

Mensagens podem carregar `quote: {id, text}` (o “responder” com citação do
app). O agente recebe o trecho citado no prompt/JSON.

Instrução para o agente (AGENTS.md, CLAUDE.md, regras do Cursor/Codex):

```text
Antes de cada passo relevante e antes de finalizar, chame acabei_inbox.
Se houver mensagem do dono, ajuste a tarefa e responda com acabei_reply
usando o id recebido. Nunca invente uma resposta quando não houver mensagem.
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
Ele também registra a ferramenta `acabei_reply`. Carregue o diretório em
`plugins` no `opencode.json(c)`:

```jsonc
{
  "plugins": ["/caminho/para/acabei/integrations/opencode"]
}
```

Não há resposta automática por texto: o agente precisa chamar
`acabei_reply`. Se ele não chamar, o app mostra **entregue**, não
"respondida".

## Vários agentes

O 1.1 aceita **um agente ativo por hub**. O `claim` é atômico: se o plugin e
o MCP estiverem no mesmo agente, só um recebe cada mensagem. Para vários
agentes/projetos ao mesmo tempo, será preciso um alvo por conversa (próxima
versão).

## Atualizações do app

O hub serve `GET /api/update` a partir de `hub/update.json`:

```json
{
  "version": "1.1.1",
  "versionCode": 8,
  "notes": ["..."],
  "publishedAt": "2026-..."
}
```

O app compara `versionCode` com o instalado, mostra o card e manda uma
notificação uma vez por versão. O download aponta para `/apk`.

Ao publicar uma versão:

1. suba `versionCode`/`versionName` em `android/app/build.gradle.kts`;
2. atualize `hub/update.json` com a mesma versão e notas;
3. crie a tag `vX.Y.Z` e faça push (o CI gera o APK de release);
4. baixe o `app-release.apk` para `dist/` (o `/apk` serve esse arquivo).
