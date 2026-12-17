# Acabei — instruções para agentes

Este repositório tem um canal de avisos para o celular do dono.

## Quando terminar uma tarefa longa

Rode, no terminal:

```bash
acabei --project acabei --source opencode "terminei: <resumo curto do que foi feito>"
```

## Quando precisar de uma decisão ou de atenção

Se puder esperar a resposta para continuar, pergunte pelo Acabei Ask:

```bash
acabei ask --project acabei --source opencode --options "Sim,Não" --timeout 15m "Apago a branch antiga?"
```

O comando fica bloqueado até o dono responder pelo celular — um toque na
notificação (até 2 opções) ou texto digitado direto nela — e imprime a
resposta no stdout (exit 0). Se expirar (exit 2), siga pelo caminho seguro
e avise o que decidiu. No MCP use `acabei_ask`; no OpenCode a ferramenta
`acabei_ask` já está registrada.

Se não puder esperar (só um aviso, sem resposta):

```bash
acabei --attention --title "Preciso de você" "<pergunta objetiva>"
```

## Regras

- Um aviso no fim, não um por passo.
- Resumo curto e específico; sem despejar log.
- Se o comando falhar porque o hub está fora, siga a tarefa e mencione a
  falha no resultado final; não fique tentando em loop.
- Nunca coloque segredos, tokens ou dados sensíveis na mensagem.
- Nunca invente uma resposta do dono: se o `ask` expirar ou falhar, decida
  pelo caminho mais seguro e conte no aviso final.

## Conversa

Se o dono mandar uma mensagem pelo app Acabei:

- leia com `acabei inbox`/`acabei_inbox`/plugin;
- responda com `acabei reply <id> "..."`/`acabei_reply`;
- ajuste a tarefa; nunca invente uma resposta;
- se estiver no OpenCode, a mensagem chega via `steer` antes da próxima
  chamada de modelo.

O hub e o app estão descritos em `README.md`; integrações em
`docs/integrations.md`.
