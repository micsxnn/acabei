# Acabei — instruções para agentes

Este repositório tem um canal de avisos para o celular do dono.

## Quando terminar uma tarefa longa

Rode, no terminal:

```bash
acabei --project acabei --source opencode "terminei: <resumo curto do que foi feito>"
```

## Quando precisar de uma decisão ou de atenção

```bash
acabei --attention --title "Preciso de você" "<pergunta objetiva>"
```

## Regras

- Um aviso no fim, não um por passo.
- Resumo curto e específico; sem despejar log.
- Se o comando falhar porque o hub está fora, siga a tarefa e mencione a
  falha no resultado final; não fique tentando em loop.
- Nunca coloque segredos, tokens ou dados sensíveis na mensagem.

O hub e o app estão descritos em `README.md`.
