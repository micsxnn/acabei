<div align="center">

<img src="hub/public/icon.svg" alt="Logo do Acabei" width="96" height="96">

# Acabei

**O agente terminou. Você já sabe.**

Um canal de avisos entre o seu agente no Linux e o seu celular Android, na
mesma rede Wi-Fi. Um aviso discreto quando a tarefa termina; um aviso que
interrompe quando o agente precisa de você. Sem conta, sem nuvem, sem
mensalidade.

[English](README.md) · [Português](README.pt-BR.md)

[![Android CI](https://github.com/micsxnn/acabei/actions/workflows/android.yml/badge.svg)](https://github.com/micsxnn/acabei/actions/workflows/android.yml)
[![Hub CI](https://github.com/micsxnn/acabei/actions/workflows/hub.yml/badge.svg)](https://github.com/micsxnn/acabei/actions/workflows/hub.yml)
![Node.js](https://img.shields.io/badge/Node.js-%E2%89%A520-339933?logo=node.js&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Compose-7F52FF?logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android&logoColor=white)

<img src="docs/screenshots/dashboard-desktop.png" alt="Painel do Acabei no Linux" width="820">

</div>

## Visão geral

O Acabei tem três peças, e só uma delas é central:

- **Hub** (Node.js) no Linux — recebe os avisos, guarda o histórico, abre
  um painel web ao vivo e dispara notificação do desktop.
- **CLI** — uma linha de qualquer agente ou script: `acabei "terminei"`.
- **App Android** — nativo em Kotlin/Jetpack Compose, serviço em primeiro
  plano, WebSocket, histórico, tema claro/escuro, Material 3 / Android 15.

O celular e o Linux só precisam estar na mesma rede. Não há relay nem
serviço externo no meio do caminho.

## Como funciona

```
agente / CLI ──HTTP──► Hub (LAN :4747) ──WebSocket──► App Android
                          │
                          ├── painel web ao vivo
                          ├── notify-send no desktop
                          └── histórico em ~/.config/acabei/
```

## Começar

### 1. Hub no Linux

Requer Node.js 20 ou mais novo.

```bash
cd hub
npm install
npm start
```

Na primeira execução, o hub cria `~/.config/acabei/hub.json` com um token
aleatório, grava `~/.config/acabei/client.json` para o CLI e imprime a URL
do painel (com o token no fragmento). O painel fica em
`http://<ip-da-lan>:4747`.

Para deixar rodando como serviço de usuário e instalar o CLI no `PATH`:

```bash
./hub/install.sh
```

### 2. CLI

```bash
acabei "terminei a tarefa"
acabei --attention "preciso de uma decisão"
acabei --title "Build" --project acabei --source opencode "tudo verde"
acabei test          # aviso de teste
acabei status        # saúde do hub
acabei pair          # link acabei:// de pareamento
acabei dashboard     # abre o painel no navegador
acabei read-all      # marca tudo como lido
```

Sem instalação: `node hub/bin/acabei "terminei"`.

### 3. App Android

O APK é compilado **somente no GitHub Actions** — nada de Gradle/SDK na
máquina de desenvolvimento:

1. Abra [Actions → Android CI](https://github.com/micsxnn/acabei/actions/workflows/android.yml),
   escolha o último run e baixe `acabei-debug-apk` em **Artifacts**.
   Releases ficam em
   [github.com/micsxnn/acabei/releases](https://github.com/micsxnn/acabei/releases).
2. Instale o APK no celular (permita instalar de fonte desconhecida).
3. No painel do hub, abra **Parear o celular** e aponte a câmera do
   Android para o QR. O link `acabei://pair?...` abre o app já
   configurado. Também dá para digitar endereço e token em
   **Ajustes / primeiro uso**.
4. Conceda notificações e, se quiser, libere o app da otimização de
   bateria. O app mantém uma notificação permanente de conexão.

Tags que começam com `v` publicam o APK como release no GitHub.

<div align="center">
<img src="docs/screenshots/dashboard-mobile.png" alt="Painel do Acabei no celular" width="320">
</div>

## Uso pelo agente

Peça ao agente para chamar o CLI ao terminar. Exemplos de instrução:

```text
Ao concluir uma tarefa longa, rode:
  acabei --project meu-projeto --source opencode "terminei: <resumo>"

Se precisar de uma decisão minha, rode:
  acabei --attention --title "Preciso de você" "<a pergunta>"
```

O `AGENTS.md` neste repositório já traz essa instrução para agentes que
trabalham aqui.

## Segurança

- Token aleatório de 32 bytes; arquivos de configuração com permissão
  `600`.
- O hub escuta na LAN e exige `Authorization: Bearer` em toda rota de
  dados; o WebSocket valida o token antes de enviar qualquer coisa.
- **Não há TLS no MVP.** Para sair da LAN com segurança, coloque o hub
  atrás de Tailscale/WireGuard ou de um proxy HTTPS; o app aceita
  `https://` e usa `wss://` automaticamente.
- O painel guarda o token no `localStorage` da origem local. Não abra o
  painel em redes públicas.

## Estrutura do repositório

```
hub/       servidor Node, CLI, painel, testes (node:test)
android/   projeto Kotlin/Compose (build só em CI)
docs/      spec, planos e screenshots
.github/   workflows de CI (Android e hub)
```

## Desenvolvimento

```bash
cd hub && npm test        # testes do hub/CLI
```

Android: `gradle :app:testDebugUnitTest :app:assembleDebug` (JDK 21 +
Android SDK 35) ou simplesmente faça push; o workflow faz o resto.

## Limitações conhecidas

- O Android pode matar o serviço em economia extrema de bateria; o app
  orienta a liberar a otimização.
- Depois de reiniciar o celular, abra o Acabei uma vez para religar o
  serviço em primeiro plano.
- O hub reinicia em `localhost` se não houver interface de rede; o app
  precisa do IP da LAN.
- Sem TLS embutido (veja [Segurança](#segurança)).
- O histórico é local: 500 avisos no hub, 200 no celular.

---

Feito para a rede local, com a cara do Android 15 e sem depender de
ninguém no meio do caminho.
