<div align="center">

<img src="docs/icon.png" alt="Ícone do app Acabei" width="140" height="140">

# Acabei

**O agente terminou. Você já sabe.**

Um canal de avisos entre o seu agente no Linux e o seu celular Android, na
mesma rede Wi-Fi. Um aviso discreto quando a tarefa termina; um aviso que
interrompe quando o agente precisa de você. Sem conta, sem nuvem, sem
mensalidade e sem ninguém no meio do caminho.

[🇺🇸 English](README.md) · **🇧🇷 Português** · [🇪🇸 Español](README.es.md) · [🇨🇳 中文](README.zh-CN.md)

[![Android CI](https://github.com/micsxnn/acabei/actions/workflows/android.yml/badge.svg)](https://github.com/micsxnn/acabei/actions/workflows/android.yml)
[![Hub CI](https://github.com/micsxnn/acabei/actions/workflows/hub.yml/badge.svg)](https://github.com/micsxnn/acabei/actions/workflows/hub.yml)
[![Última release](https://img.shields.io/github/v/release/micsxnn/acabei?label=release&color=FF5A1F)](https://github.com/micsxnn/acabei/releases)
![Node.js](https://img.shields.io/badge/Node.js-%E2%89%A520-339933?logo=node.js&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android&logoColor=white)

<img src="docs/screenshots/dashboard-desktop.png" alt="Painel do Acabei no Linux" width="820">

</div>

## Sumário

- [Por que o Acabei](#por-que-o-acabei)
- [Como funciona](#como-funciona)
- [Começar](#começar)
- [Referência do CLI](#referência-do-cli)
- [Uso pelo agente](#uso-pelo-agente)
- [Segurança](#segurança)
- [Estrutura do repositório](#estrutura-do-repositório)
- [Desenvolvimento](#desenvolvimento)
- [Limitações conhecidas](#limitações-conhecidas)
- [Perguntas frequentes](#perguntas-frequentes)

## Por que o Acabei

Agentes de tarefas longas terminam enquanto você está longe do teclado —
ou param no meio do caminho para fazer uma pergunta que ninguém vê. O
Acabei fecha essa lacuna com um canal que nunca sai da sua própria rede:

| | |
| --- | --- |
| **Dois tipos de aviso** | Um aviso discreto quando a tarefa termina e um alerta que interrompe, com `--attention`, quando o agente precisa de uma decisão sua. |
| **Totalmente local** | Hub, painel e histórico ficam no seu Linux; o celular conecta pela rede local. Sem relay, sem conta, sem serviço externo. |
| **CLI de uma linha** | Qualquer agente ou script avisa você com um único comando: `acabei "terminei"`. |
| **App Android nativo** | Kotlin e Jetpack Compose, Material 3, tema claro/escuro, histórico no celular e serviço em primeiro plano que mantém a conexão viva. |
| **Painel ao vivo** | Painel web servido pelo hub, além de notificação do desktop via `notify-send`. |
| **Pareamento por QR** | No app, toque em **Escanear QR** e aponte para o código do painel; ele se configura sozinho. |

O Acabei tem três peças, e só uma delas é central:

- **Hub** (Node.js) no Linux — recebe os avisos, guarda o histórico, abre
  o painel web ao vivo e dispara notificação do desktop.
- **CLI** — uma linha de qualquer agente ou script.
- **App Android** — recebe tudo por WebSocket e guarda o próprio
  histórico.

O celular e o Linux só precisam estar na mesma rede.

## Como funciona

```
agente / CLI ──HTTP──► Hub (LAN :4747) ──WebSocket──► App Android
                          │
                          ├── painel web ao vivo
                          ├── notify-send no desktop
                          └── histórico em ~/.config/acabei/
```

O agente fala com o hub por HTTP na sua rede local. O hub guarda o aviso,
empurra para o celular por um WebSocket autenticado, mostra no painel e
dispara uma notificação do desktop. Nada é enviado para a internet.

## Começar

### Requisitos

- Linux com **Node.js 20 ou mais novo** (para o hub e o CLI)
- Celular Android com **Android 8.0 (API 26) ou mais novo**
- Os dois aparelhos na **mesma rede Wi-Fi**

### 1. Rode o hub no Linux

```bash
git clone https://github.com/micsxnn/acabei.git
cd acabei/hub
npm install
npm start
```

Na primeira execução, o hub cria `~/.config/acabei/hub.json` com um token
aleatório, grava `~/.config/acabei/client.json` para o CLI e imprime a URL
do painel (com o token no fragmento). O painel fica em
`http://<ip-da-lan>:4747`.

Para deixar o hub rodando como serviço de usuário e instalar o CLI no
`PATH`:

```bash
./hub/install.sh
```

### 2. Instale o app Android

O APK é compilado **somente no GitHub Actions** — nada de Gradle/SDK na
máquina de desenvolvimento:

1. Baixe o APK da
   [última release](https://github.com/micsxnn/acabei/releases) ou abra
   [Actions → Android CI](https://github.com/micsxnn/acabei/actions/workflows/android.yml),
   escolha o último run e baixe `acabei-debug-apk` em **Artifacts**.
2. Instale o APK no celular (permita instalar de fonte desconhecida).
3. No painel do hub, abra **Parear o celular**. No app, toque em
   **Escanear QR** e aponte para o código. Endereço e token são
   configurados sozinhos — não há nada para digitar.
4. Conceda notificações e, se quiser, libere o app da otimização de
   bateria. O app mantém uma notificação permanente de conexão enquanto
   está ligado ao hub.

<div align="center">
<img src="docs/screenshots/dashboard-mobile.png" alt="Painel do Acabei no celular" width="320">
</div>

### 3. Envie o primeiro aviso

```bash
acabei "terminei a tarefa"
acabei --attention "preciso de uma decisão"
```

Sem instalar o CLI, rode direto do repositório:
`node hub/bin/acabei "terminei"`.

## Referência do CLI

```bash
acabei "terminei a tarefa"                               # aviso discreto
acabei --attention "preciso de uma decisão"              # alerta que interrompe
acabei --title "Build" --project acabei --source opencode "tudo verde"
acabei test          # envia um aviso de teste
acabei status        # saúde do hub
acabei pair          # imprime o link acabei:// de pareamento
acabei dashboard     # abre o painel no navegador
acabei read-all      # marca tudo como lido
acabei say "..."     # manda uma mensagem ao agente
acabei inbox         # agente: pega e confirma mensagens
acabei reply <id> "..."  # agente: responde
acabei messages      # histórico da conversa
```

| Opção | O que faz |
| --- | --- |
| `--attention` | Envia um alerta que interrompe, em vez de um aviso discreto. |
| `--title <texto>` | Define o título do aviso. |
| `--project <nome>` | Marca o aviso com o nome do projeto. |
| `--source <nome>` | Marca o aviso com o agente ou ferramenta que enviou. |

## Conversa (1.1)

O app tem uma tela **Conversa**. Mande uma mensagem enquanto o agente
trabalha; ela é entregue no próximo ponto seguro. No OpenCode, o plugin usa
`delivery: "steer"` e entrega antes da próxima chamada de modelo, mesmo no
meio da tarefa. Outros agentes usam MCP ou CLI.

Arraste uma resposta do agente para a direita para citá-la e começar a
responder; a citação viaja com a mensagem. A lixeira no topo limpa a
conversa no hub e no app (o mural de avisos não é afetado).

O selo é honesto: **na fila → entregue → respondida**. A resposta só existe
quando o agente chama `acabei_reply`/`acabei reply`; nenhum texto é
inventado. Uma conversa por hub e um agente ativo por vez no 1.1.

Veja [docs/integrations.md](docs/integrations.md) para MCP, CLI e OpenCode.

## Atualizações

O hub publica um manifesto em `/api/update`. Quando o app instalado está
velho, ele mostra um **card de atualização** e manda uma notificação por
versão. O download abre o `/apk` do próprio hub. Ao lançar, suba
`android/app/build.gradle.kts` e `hub/update.json`.

## Sons personalizados

As notificações usam os três chimes em `android/app/src/main/res/raw/`
(concluído, atenção e resposta). O Android não deixa trocar o som de um
canal depois de criado, então a 1.1 cria `done_v2`, `attention_v2`,
`messages_v1` e `updates_v1`. O switch **Som** fica nos Ajustes.

## Uso pelo agente

Peça ao agente para chamar o CLI ao terminar. Exemplos de instrução:

```text
Ao concluir uma tarefa longa, rode:
  acabei --project meu-projeto --source opencode "terminei: <resumo>"

Se precisar de uma decisão minha, rode:
  acabei --attention --title "Preciso de você" "<a pergunta>"
```

O [`AGENTS.md`](AGENTS.md) deste repositório já traz essa instrução para
agentes que trabalham aqui: um aviso no fim, resumo curto e específico, e
nunca nenhum segredo na mensagem.

## Segurança

- **Token aleatório de 32 bytes**, gerado na primeira execução; os
  arquivos de configuração são gravados com permissão `600`.
- O hub escuta na rede local e exige `Authorization: Bearer` em toda rota
  de dados; o WebSocket valida o token antes de enviar qualquer coisa.
- **Não há TLS no MVP.** Para alcançar o hub de fora da rede local,
  coloque-o atrás de Tailscale/WireGuard ou de um proxy HTTPS; o app
  aceita endereços `https://` e usa `wss://` automaticamente.
- O painel guarda o token no `localStorage` da origem local. Não abra o
  painel em redes públicas e nunca compartilhe o link de pareamento —
  ele carrega o token.

## Estrutura do repositório

```
hub/       servidor Node.js, CLI, painel web, testes (node:test)
android/   app Kotlin/Jetpack Compose (build em CI)
docs/      spec, planos, ícone do app e screenshots
licenses/  licenças das fontes (Outfit, Instrument Sans)
.github/   workflows de CI (Android e hub)
```

## Desenvolvimento

Os testes do hub e do CLI rodam em qualquer lugar com Node.js 20+:

```bash
cd hub && npm test
```

O app Android mira a API 35 (mínimo API 26) e é compilado em CI com
JDK 21 e Android SDK 35. Localmente, os comandos equivalentes são:

```bash
cd android
gradle :app:testDebugUnitTest :app:assembleDebug
```

Enviar uma tag que começa com `v` publica o APK como
[release no GitHub](https://github.com/micsxnn/acabei/releases).

## Limitações conhecidas

- O Android pode matar o serviço em economia extrema de bateria; o app
  orienta a liberar a otimização.
- Depois de reiniciar o celular, abra o Acabei uma vez para religar o
  serviço em primeiro plano.
- O hub cai para `localhost` quando não há interface de rede; o app
  precisa do IP da rede local.
- Sem TLS embutido (veja [Segurança](#segurança)).
- O histórico é local: até 500 avisos no hub e 200 no celular.

## Perguntas frequentes

**Preciso de conta ou de um servidor na internet?**
Não. O hub roda no seu Linux e o celular fala direto com ele pela sua
rede Wi-Fi.

**Funciona fora da rede de casa?**
Não diretamente — o hub é um serviço de rede local, sem TLS embutido.
Coloque-o atrás de Tailscale/WireGuard ou de um proxy HTTPS e o app
conecta por `https://`/`wss://`.

**Quais agentes podem usar?**
Qualquer agente ou script que consiga rodar um comando no terminal. Se
ele executa `acabei "terminei"`, ele consegue avisar você.

**Por que existe uma notificação permanente no celular?**
O Android exige uma notificação visível para o serviço em primeiro plano
que mantém a conexão WebSocket com o hub viva, para os avisos chegarem na
hora, e não quando o sistema bem entender.

---

<div align="center">

Feito para a rede local, com a cara do Android 15 e sem depender de
ninguém no meio do caminho.

Componentes e fontes de terceiros estão creditados em
[`THIRD_PARTY.md`](THIRD_PARTY.md).

</div>
