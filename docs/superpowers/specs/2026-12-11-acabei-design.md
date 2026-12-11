# Acabei — desenho do produto

**Data:** 2026-12-11
**Status:** aprovado por opt-out (o parceiro pediu construção autônoma)

## Intenção

O agente termina uma tarefa ou precisa de uma decisão e o aviso chega no
celular, com presença também no Linux. "Acabei" é o sinal de vida entre o
agente e a pessoa: curto, bonito, confiável e sem nuvem.

## Por que

O usuário trabalha com agentes no Linux e se afasta do teclado. Hoje ele
descobre o fim de uma tarefa tarde demais, ou fica preso perto da máquina.
O aviso precisa vencer a distância física sem transformar o celular em mais
um painel de notificações genéricas.

## Objetivos

- Dois tipos de aviso: **concluído** (celebração discreta) e **atenção**
  (interrompe, vibra, heads-up).
- Chegar com o app em segundo plano e a tela bloqueada, na mesma Wi-Fi.
- Zero conta, zero nuvem, zero mensalidade. Token local.
- App Android nativo, Material 3 / Android 15, bonito, com movimento e
  tipografia próprios, ícone adaptativo e tema escuro de primeira classe.
- Visual no Linux: painel web ao vivo + notificação nativa do desktop.
- CLI de uma linha para o agente: `acabei "terminei"`.

## Não-objetivos

- Funcionar fora da rede local (sem relay, sem push na nuvem).
- iOS, web app instalável no celular ou versão desktop do app.
- Histórico na nuvem, multiusuário, contas, sincronização entre aparelhos.
- Responder ao agente pelo app (sem canal de volta nesta versão).

## Anti-objetivos

- Virar um clone de Telegram/Slack.
- Notificação genérica, sem identidade, que se perde no meio das outras.
- Exigir conta Google/Firebase ou depender de serviço externo para o
  caminho principal.
- UI dura, sem animação, com componentes fora do Material 3.

## Restrições

- Máquina de desenvolvimento: Linux Mint, 3,7 GB de RAM, sem JDK/SDK.
  **Nada de emulador ou VM pesada.**
- APK compilado **somente em CI** (GitHub Actions); nenhum Gradle/SDK local.
- Hub em Node.js puro (sem framework pesado), rodando na LAN.
- Rede local confiável; TLS não é usado no MVP (documentado).
- Android `minSdk 26`, `compileSdk 35`, `targetSdk 35` (comportamento
  Android 15: edge-to-edge, predictive back, ícone temático).

## Abordagens consideradas

1. **Nativo Kotlin + Compose + hub Node (escolhida).** Serviço em primeiro
   plano com WebSocket, notificações reais, animação e identidade. Custo:
   toolchain e build em CI. É o único caminho confiável com o app fechado.
2. **PWA + Web Push.** Sem APK, mas depende de HTTPS/push externo e falha
   com o app fechado; contraria o caso de uso.
3. **Capacitor.** Interface web reaproveitada, mas ainda exige SDK Android
   e plugin nativo para segundo plano; mais peças, menos controle visual.

## Arquitetura

```
agente/CLI ──HTTP──► Hub (Node, LAN :4747) ──WebSocket──► App Android
                         │
                         ├── painel web (mesma origem)
                         ├── notificação do desktop (notify-send)
                         └── histórico em ~/.config/acabei/events.json
```

- **Hub** escuta em `0.0.0.0:4747`, autentica por token bearer, guarda os
  últimos 500 eventos, transmite novidades por WebSocket e serve o painel.
- **CLI** lê `~/.config/acabei/client.json` (URL da LAN + token) e faz POST.
- **App** mantém um `ForegroundService` (`dataSync`) com WebSocket OkHttp,
  reconexão exponencial, snapshot inicial e notificações locais.
- **Pareamento** por link profundo `acabei://pair?host=…&port=…&token=…`,
  exibido como QR no painel; a câmera do celular abre o app. Entrada manual
  também existe.

## Identidade visual — "sinal de vida"

Modo **Operate**, com ambição na precisão e no movimento. O app é uma
superfície quente, não um painel frio: papel claro, tinta marrom-escura e
um laranja de sinal. Um check que vira faísca é a marca.

- **Paleta clara:** fundo `#FFF7F0`, superfície `#FFFCF9`, tinta `#211A16`,
  primária `#FF5A1F`, sobre-primária `#2B1206`, menta `#0E9F8A`,
  atenção `#E5484D`, contorno `#E3D5C8`.
- **Paleta escura:** fundo `#151110`, superfície `#1E1917`, tinta `#F8EEE7`,
  primária `#FF7A45`, contorno `#3A302B`. Tema escuro desenhado, não invertido.
- **Tipografia:** Outfit (display, números, títulos) + Instrument Sans
  (corpo, labels). Escala Material 3, `sp`, suporte a fonte grande.
- **Forma:** cantos 20–28 dp nas superfícies, 999 dp em chips; bordas de
  1 dp em vez de sombras pesadas; elevação tonal.
- **Movimento:** orbe de conexão que respira; cartões entram em cascata
  (spring, 40 ms); novo aviso cresce e pisca uma vez; check desenha no
  vazio; transições shared-axis; toque com escala 0.97 e háptica leve.
  Respeita "remover animações" do sistema.
- **Ícone:** ícone adaptativo (108 dp) com fundo em gradiente laranja,
  check creme e faísca; camada monocromática para ícones temáticos.
- **Cores dinâmicas (Material You):** opcionais, desligadas por padrão para
  preservar a marca; chave nas configurações.

## Telas

1. **Início** — cabeçalho com marca, status da conexão e contagem grande;
   filtros Tudo/Concluído/Atenção; linha do tempo agrupada por dia; estado
   vazio com o check animado; puxar para atualizar.
2. **Detalhe** — tipo, título em display, mensagem, projeto/origem, horário,
   ação "marcar como lido" e copiar texto.
3. **Ajustes** — endereço do hub, token, conectar, testar, nome do aparelho,
   canais de notificação, cores do sistema, status e versão.
4. **Pareamento/primeiro uso** — passos curtos, campo manual e explicação do
   QR; ao abrir `acabei://pair`, salva e volta ao início.

## Notificações

- Canal `done` (importância padrão): "Tarefa concluída", sem heads-up.
- Canal `attention` (importância alta): heads-up, vibração, categoria
  `reminder`; abre o detalhe ao tocar.
- Canal `service` (baixa): "Acabei conectado · <host>", ação desconectar.
- Pequeno ícone monocromático da marca; cor `#FF5A1F`; texto grande.
- Permissão `POST_NOTIFICATIONS` pedida em contexto, com explicação.

## Protocolo

HTTP (token `Authorization: Bearer`):

- `POST /api/events` `{kind,title,message,project,source}` → evento.
- `GET /api/events?limit=` · `POST /api/events/:id/read` ·
  `POST /api/events/read-all` · `GET /api/health` (sem token).
- `GET /api/pair` → `{uri, qrSvg}`.

WebSocket `/ws?token=…`: `snapshot`, `event`, `read`, `presence`.
Ping a cada 20 s. Snapshot limitado a 100 eventos.

## Segurança

- Token aleatório de 32 bytes (base64url) no primeiro start; arquivos 600.
- Comparação em tempo constante; limite de corpo 64 KB; sem logs de token.
- Escuta apenas na LAN; painel usa o mesmo token. Sem TLS no MVP — o
  README explica o risco e como migrar para Tailscale/HTTPS depois.

## Build e verificação

- Android construído no GitHub Actions (Ubuntu, JDK 21, SDK pré-instalado),
  artefato `app-debug.apk`; release anexada quando houver tag.
- Testes: hub com `node:test`; Android com testes JVM puros (protocolo,
  pareamento, backoff) e `assembleDebug` + `lintDebug` no CI.
- Sem emulador. O visual do Android é verificado por revisão de código,
  previews conceituais e inspeção do APK; o painel é verificado no navegador.
- `verification-before-completion`: só declaro pronto com CI verde, APK
  baixado e hub/CLI/painel exercitados de ponta a ponta.

## Decisões deixadas para o construtor

- Nomes exatos de classes/arquivos, versões de dependências e componentes
  internos.
- Conteúdo exato dos textos em pt-BR e refinamentos de animação.
- Estratégia de reconexão fina e tratamento de erros de rede.
