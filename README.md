# Acabei

**O agente terminou. Você já sabe.**

O Acabei é um canal de avisos entre o seu agente no Linux e o seu
celular Android, na mesma rede Wi‑Fi. Um aviso discreto quando a tarefa
termina; um aviso que interrompe quando o agente precisa de você. Sem
conta, sem nuvem, sem mensalidade.

![Painel do Acabei no Linux](docs/screenshots/dashboard-desktop.png)

- **Hub** (Node.js) no Linux: recebe os avisos, guarda o histórico, abre
  um painel ao vivo e dispara notificação do desktop.
- **CLI** de uma linha: `acabei "terminei"`.
- **App Android** nativo em Kotlin/Compose: serviço em primeiro plano,
  WebSocket, histórico, tema claro/escuro, Material 3 / Android 15.

## Como funciona

```
agente / CLI ──HTTP──► Hub (LAN :4747) ──WebSocket──► App Android
                          │
                          ├── painel web ao vivo
                          ├── notify-send no desktop
                          └── histórico em ~/.config/acabei/
```

O hub é a única peça central. O celular e o Linux precisam estar na mesma
rede; não há relay nem serviço externo.

## Começar

### 1. Hub no Linux

```bash
cd hub
npm install
npm start
```

Na primeira execução ele cria `~/.config/acabei/hub.json` com um token
aleatório, grava `~/.config/acabei/client.json` para o CLI e imprime a URL
do painel (com o token no fragmento). O painel fica em
`http://<ip-da-lan>:4747`.

Para deixar rodando como serviço de usuário e instalar o CLI no PATH:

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

O APK é compilado **somente no GitHub Actions** (nada de Gradle/SDK na
máquina de desenvolvimento):

1. Abra [Actions → Android CI](https://github.com/micsxnn/acabei/actions/workflows/android.yml)
   → último run → **Artifacts** e baixe `acabei-debug-apk`. Releases
   ficam em [github.com/micsxnn/acabei/releases](https://github.com/micsxnn/acabei/releases).
2. Instale o APK no celular (permita instalar de fonte desconhecida).
3. No painel do hub, abra **Parear o celular** e aponte a câmera do
   Android para o QR. O link `acabei://pair?...` abre o app já configurado.
   Também dá para digitar endereço e token em **Ajustes / primeiro uso**.
4. Conceda notificações e, se quiser, libere o app da otimização de
   bateria. O app mantém uma notificação permanente de conexão.

Tags que começam com `v` publicam o APK como release no GitHub.

## Uso pelo agente

Peça ao agente para chamar o CLI ao terminar. Exemplos de instrução:

```text
Ao concluir uma tarefa longa, rode:
  acabei --project meu-projeto --source opencode "terminei: <resumo>"

Se precisar de uma decisão minha, rode:
  acabei --attention --title "Preciso de você" "<a pergunta>"
```

`AGENTS.md` neste repositório já traz essa instrução para agentes que
trabalham aqui.

## Segurança

- Token aleatório de 32 bytes; arquivos de configuração com permissão 600.
- O hub escuta na LAN e exige `Authorization: Bearer` em toda rota de
  dados; o WebSocket valida o token antes de enviar qualquer coisa.
- **Não há TLS no MVP.** Para sair da LAN com segurança, coloque o hub
  atrás de Tailscale/WireGuard ou de um proxy HTTPS; o app aceita `https://`
  e usa `wss://` automaticamente.
- O painel guarda o token no `localStorage` da origem local. Não abra o
  painel em redes públicas.

## Estrutura

```
hub/       servidor Node, CLI, painel, testes (node:test)
android/   projeto Kotlin/Compose (build só em CI)
docs/      spec e plano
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
- Sem TLS embutido (veja Segurança).
- O histórico é local: 500 avisos no hub, 200 no celular.

Feito para a rede local, com a cara do Android 15 e sem depender de
ninguém no meio do caminho.
