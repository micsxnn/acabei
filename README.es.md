<div align="center">

<img src="docs/icon.png" alt="Ícono de la app Acabei" width="140" height="140">

# Acabei

**Tu agente terminó. Ya lo sabes.**

Un canal de notificaciones local entre tu agente en Linux y tu teléfono
Android, en casa o fuera de ella. Un aviso discreto cuando una tarea
termina; una alerta que interrumpe cuando el agente te necesita. Sin
cuenta, sin nube, sin suscripción y sin nadie en el medio.

[🇺🇸 English](README.md) · [🇧🇷 Português](README.pt-BR.md) · **🇪🇸 Español** · [🇨🇳 中文](README.zh-CN.md)

[![Android CI](https://github.com/micsxnn/acabei/actions/workflows/android.yml/badge.svg)](https://github.com/micsxnn/acabei/actions/workflows/android.yml)
[![Hub CI](https://github.com/micsxnn/acabei/actions/workflows/hub.yml/badge.svg)](https://github.com/micsxnn/acabei/actions/workflows/hub.yml)
[![Última versión](https://img.shields.io/github/v/release/micsxnn/acabei?label=release&color=FF5A1F)](https://github.com/micsxnn/acabei/releases)
![Node.js](https://img.shields.io/badge/Node.js-%E2%89%A520-339933?logo=node.js&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android&logoColor=white)

<img src="docs/screenshots/dashboard-desktop.png" alt="Panel de Acabei en Linux" width="820">

</div>

## Contenido

- [Por qué Acabei](#por-qué-acabei)
- [Cómo funciona](#cómo-funciona)
- [Primeros pasos](#primeros-pasos)
- [Referencia de la CLI](#referencia-de-la-cli)
- [Uso desde un agente](#uso-desde-un-agente)
- [Seguridad](#seguridad)
- [Estructura del repositorio](#estructura-del-repositorio)
- [Desarrollo](#desarrollo)
- [Limitaciones conocidas](#limitaciones-conocidas)
- [Preguntas frecuentes](#preguntas-frecuentes)

## Por qué Acabei

Los agentes de tareas largas terminan mientras estás lejos del teclado —
o se detienen a mitad de camino para hacer una pregunta que nadie ve.
Acabei cierra esa brecha con un canal que nunca sale de tu propia red:

| | |
| --- | --- |
| **Dos tipos de aviso** | Un aviso discreto cuando una tarea termina y una alerta que interrumpe, con `--attention`, cuando el agente necesita una decisión tuya. |
| **Pregunta con respuesta** | El agente pregunta desde tu teléfono y espera: respondes con un toque en la notificación (o escribiendo allí) y él sigue solo — nuevo en la 1.3. |
| **Totalmente local** | El hub, el panel y el historial viven en tu máquina Linux. Sin relay, sin cuenta, sin servicio externo. |
| **Funciona fuera de casa** | Directo por **IPv6 global**, sin servidor en internet, relay ni terceros: el QR ya lleva la dirección y el teléfono conecta por datos móviles o cualquier red. Si no hay IPv6, el hub pide a **tu propio router** (UPnP) que abra un puerto y descubre la IP pública por su cuenta. |
| **CLI de una línea** | Cualquier agente o script puede avisarte con un solo comando: `acabei "terminé"`. |
| **App Android nativa** | Kotlin y Jetpack Compose, Material 3, tema claro/oscuro, historial en el teléfono y un servicio en primer plano que mantiene viva la conexión — probando la red local, la dirección pública y el IPv6. |
| **Panel en vivo** | Un panel web servido por el hub, además de notificaciones de escritorio con `notify-send`. |
| **Vinculación por QR** | Apunta la cámara del teléfono al código QR del panel y la app se abre ya configurada, incluido el acceso desde fuera. |

Acabei tiene tres piezas, y solo una de ellas es central:

- **Hub** (Node.js) en Linux — recibe las notificaciones, guarda el
  historial, sirve el panel web en vivo, dispara notificaciones de
  escritorio y negocia con el router el acceso desde fuera.
- **CLI** — una línea desde cualquier agente o script.
- **App Android** — recibe todo por WebSocket y guarda su propio
  historial.

## Cómo funciona

```
agente / CLI ──HTTP──► Hub (LAN :4747) ──WebSocket──► App Android (en casa)
                         │
                         ├── panel web en vivo
                         ├── notify-send en el escritorio
                         ├── historial en ~/.config/acabei/
                         └── UPnP: el router abre un puerto para que la
                             app conecte desde cualquier red (datos…)
```

El agente habla con el hub por HTTP en tu red local. El hub guarda la
notificación, la envía al teléfono por un WebSocket autenticado, la
muestra en el panel y dispara una notificación de escritorio. Nada va a
un servidor de terceros.

Cuando el teléfono no está en casa, el hub ya negoció con tu router
(vía UPnP) el mapeo de un puerto TCP hacia el hub y descubrió la IP
pública — ambos pasos ocurren entre tu Linux y tu router, sin ningún
servicio externo. La app prueba, en este orden: **red local** (lo más
rápido), la **dirección pública** del router y el **IPv6 global** de tu
Linux. El camino que funcione se vuelve el preferido, y el hub avisa a
la app cuando la IP pública cambia.

## Primeros pasos

### Requisitos

- Máquina Linux con **Node.js 20 o más nuevo** (para el hub y la CLI)
- Teléfono Android con **Android 8.0 (API 26) o más nuevo**
- Para recibir avisos **fuera de casa**: IPv6 global en tu conexión
  (directo, sin configurar el router) o un router con **UPnP activado** e
  IP pública

### 1. Ejecuta el hub en Linux

```bash
git clone https://github.com/micsxnn/acabei.git
cd acabei/hub
npm install
npm start
```

En la primera ejecución, el hub crea `~/.config/acabei/hub.json` con un
token aleatorio, escribe `~/.config/acabei/client.json` para la CLI e
imprime la URL del panel (con el token en el fragmento). El panel se
sirve en `http://<ip-de-la-lan>:4747`.

Para mantener el hub en ejecución como servicio de usuario e instalar la
CLI en tu `PATH`:

```bash
./hub/install.sh
```

### 2. Instala la app Android

El APK se compila **solo en GitHub Actions** — no se necesita Gradle ni
el SDK de Android en la máquina de desarrollo:

1. Descarga el APK de la
   [última versión](https://github.com/micsxnn/acabei/releases), o abre
   [Actions → Android CI](https://github.com/micsxnn/acabei/actions/workflows/android.yml),
   elige la ejecución más reciente y descarga `Acabei_v_<versión>-debug.apk` (artefacto
   `acabei-debug-apk`) desde
   **Artifacts**.
2. Instala el APK en tu teléfono (permite instalar desde fuentes
   desconocidas).
3. En el panel del hub, abre **Vincular tu teléfono** y apunta la cámara
   de Android al código QR. El enlace `acabei://pair?...` abre la app ya
   configurada. También puedes escribir la dirección y el token
   manualmente en **Ajustes / primer uso**.
4. Concede el permiso de notificaciones y, si quieres, exime la app de
   la optimización de batería. La app mantiene una notificación de
   conexión permanente mientras está vinculada al hub.

<div align="center">
<img src="docs/screenshots/dashboard-mobile.png" alt="Panel de Acabei en el móvil" width="320">
</div>

### 3. Envía tu primera notificación

```bash
acabei "tarea terminada"
acabei --attention "necesito una decisión"
```

Sin instalar la CLI, ejecútala directamente desde el repositorio:
`node hub/bin/acabei "terminé"`.

## Referencia de la CLI

```bash
acabei "tarea terminada"                                 # aviso discreto
acabei --attention "necesito una decisión"               # alerta que interrumpe
acabei --title "Build" --project acabei --source opencode "todo verde"
acabei test          # envía una notificación de prueba
acabei status        # estado del hub
acabei pair          # imprime el enlace acabei:// de vinculación
acabei dashboard     # abre el panel en el navegador
acabei read-all      # marca todo como leído
acabei ask "pregunta?" --options "A,B" --timeout 15m
                     # agente: pregunta y espera la respuesta (exit 2 si expira)
acabei questions     # últimas preguntas y respuestas
```

| Opción | Qué hace |
| --- | --- |
| `--attention` | Envía una alerta que interrumpe en lugar de un aviso discreto. |
| `--title <texto>` | Define el título de la notificación. |
| `--project <nombre>` | Etiqueta la notificación con el nombre de un proyecto. |
| `--source <nombre>` | Etiqueta la notificación con el agente o la herramienta que la envió. |
| `--options "A,B"` | Hasta 2 opciones que se vuelven botones de la notificación del `ask`. |
| `--timeout <tiempo>` | Plazo del `ask`: `90s`, `15m`, `1h` o segundos (por defecto `15m`). |

## Preguntar con respuesta (1.3)

El agente puede preguntar y esperar tu respuesta:

```bash
acabei ask "¿Borro la rama vieja?" --options "Sí,Borra no" --timeout 15m
```

La pregunta llega como notificación interactiva con hasta 2 botones de
opción y un campo para responder sin abrir la app. La respuesta vuelve al
momento al agente, que continúa solo; si nadie responde antes del plazo,
la pregunta expira y el agente sigue por el camino seguro. En la pantalla
Conversación la pregunta y la respuesta aparecen intercaladas con los
mensajes. MCP y OpenCode ofrecen lo mismo como `acabei_ask`.

## Uso desde un agente

Pídele a tu agente que llame a la CLI cuando termine. Instrucciones de
ejemplo:

```text
Cuando completes una tarea larga, ejecuta:
  acabei --project mi-proyecto --source opencode "terminé: <resumen>"

Si necesitas una decisión mía, ejecuta:
  acabei --attention --title "Te necesito" "<la pregunta>"
```

El [`AGENTS.md`](AGENTS.md) de este repositorio ya trae esa instrucción
para los agentes que trabajan aquí: un aviso al final, un resumen corto
y específico, y nunca ningún secreto en el mensaje.

## Seguridad

- **Token aleatorio de 32 bytes**, generado en la primera ejecución; los
  archivos de configuración se escriben con permisos `600`.
- El hub escucha en la red local **y** en el camino de fuera que abre el
  router, y exige `Authorization: Bearer` en cada ruta de datos; el
  WebSocket valida el token antes de enviar cualquier cosa.
- **Bloqueo de fuerza bruta**: después de 10 intentos de token errados en
  10 minutos, la IP queda bloqueada por 10 minutos (HTTP y WebSocket).
- **No hay TLS en el MVP.** Conectado desde fuera, el token y los
  mensajes viajan en texto plano por internet — un observador en el
  camino (proveedor, Wi-Fi público) puede leerlos. No envíes secretos por
  el canal (el `AGENTS.md` ya se lo pide a los agentes) y, si quieres
  cifrado de punta a punta, pon el hub detrás de tu propio proxy HTTPS;
  la app acepta direcciones `https://` y usa `wss://` automáticamente.
- El panel guarda el token en el `localStorage` del origen local. Nunca
  compartas tu enlace de vinculación: lleva el token, incluido el del
  acceso desde fuera.

## Estructura del repositorio

```
hub/       servidor Node.js, CLI, panel web, pruebas (node:test)
android/   app Kotlin/Jetpack Compose (compilada en CI)
docs/      especificación, planes, ícono de la app y capturas
licenses/  licencias de las fuentes (Outfit, Instrument Sans)
.github/   flujos de CI (Android y hub)
```

## Desarrollo

Las pruebas del hub y de la CLI se ejecutan en cualquier lugar con
Node.js 20+:

```bash
cd hub && npm test
```

La app Android apunta a la API 35 (mínimo API 26) y se compila en CI con
JDK 21 y Android SDK 35. Localmente, los comandos equivalentes son:

```bash
cd android
gradle :app:testDebugUnitTest :app:assembleDebug
```

Enviar una etiqueta que empiece con `v` publica el APK como
[versión en GitHub](https://github.com/micsxnn/acabei/releases).

## Limitaciones conocidas

- Android puede matar el servicio con un ahorro de batería extremo; la
  app te guía para eximirla de la optimización de batería.
- Después de reiniciar tu teléfono, abre Acabei una vez para reiniciar el
  servicio en primer plano.
- **El acceso desde fuera sin terceros depende de tu conexión**: el
  camino directo por IPv6 necesita IPv6 global en Linux **y** en la red
  del teléfono (datos móviles u otra red), sin un firewall bloqueando el
  puerto 4747. Sin IPv6, el camino IPv4 depende del router (UPnP o
  reenvío de puertos); detrás de CGNAT sin IPv6 no hay acceso desde
  fuera. El panel explica el motivo, sin engañar.
- Si la IP pública cambia mientras estás fuera **y** tu Linux no tiene
  IPv6, la app reconecta desde fuera solo cuando vuelvas a la red de
  casa (en la red local actualiza la dirección al instante; por IPv6
  también se actualiza cuando el hub la anuncia).
- Sin TLS integrado (ver [Seguridad](#seguridad)).
- El historial es local: hasta 500 notificaciones en el hub y 200 en el
  teléfono.

## Preguntas frecuentes

**¿Necesito una cuenta o un servidor en internet?**
No. El hub se ejecuta en tu máquina Linux y el teléfono habla con él
directamente. Para el acceso desde fuera, el teléfono conecta directo por
el **IPv6 global** de tu conexión (sin relay, sin servidor ni terceros) o,
cuando está disponible, por **tu propio router** vía UPnP — ningún
servicio de terceros en el camino.

**¿Funciona fuera de mi red doméstica?**
Sí. El hub escucha en IPv4 e IPv6, y el QR de vinculación lleva la
dirección IPv6 aunque el UPnP no funcione; la app guarda ese camino y
prueba la red local, la dirección pública y el IPv6, recordando el último
que funcionó. Para IPv6, la red de fuera (datos móviles u otra red)
también necesita IPv6 y el firewall del router no debe bloquear el puerto
4747. Si no hay IPv6 y el UPnP está desactivado (o hay CGNAT), el acceso
desde fuera queda indisponible — el panel explica el motivo.

**¿Qué agentes pueden usarlo?**
Cualquier agente o script que pueda ejecutar un comando en la terminal.
Si puede ejecutar `acabei "terminé"`, puede avisarte.

**¿Por qué hay una notificación permanente en el teléfono?**
Android exige una notificación visible para el servicio en primer plano
que mantiene viva la conexión WebSocket con el hub, para que los avisos
lleguen al instante y no cuando al sistema le apetezca.

---

<div align="center">

Hecho para la red de casa y para fuera de ella, con el aspecto de
Android 15 y sin nadie en el medio del camino.

Los componentes y fuentes de terceros están acreditados en
[`THIRD_PARTY.md`](THIRD_PARTY.md).

</div>
