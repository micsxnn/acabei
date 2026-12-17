<div align="center">

<img src="docs/icon.png" alt="Acabei app icon" width="140" height="140">

# Acabei

**Your agent finished. You already know.**

A local notification channel between your agent on Linux and your Android
phone, at home or away from it. A quiet heads-up when a task finishes; an
interrupting alert when the agent needs you. No account, no cloud, no
subscription, nobody in the middle.

**🇺🇸 English** · [🇧🇷 Português](README.pt-BR.md) · [🇪🇸 Español](README.es.md) · [🇨🇳 中文](README.zh-CN.md)

[![Android CI](https://github.com/micsxnn/acabei/actions/workflows/android.yml/badge.svg)](https://github.com/micsxnn/acabei/actions/workflows/android.yml)
[![Hub CI](https://github.com/micsxnn/acabei/actions/workflows/hub.yml/badge.svg)](https://github.com/micsxnn/acabei/actions/workflows/hub.yml)
[![Latest release](https://img.shields.io/github/v/release/micsxnn/acabei?label=release&color=FF5A1F)](https://github.com/micsxnn/acabei/releases)
![Node.js](https://img.shields.io/badge/Node.js-%E2%89%A520-339933?logo=node.js&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android&logoColor=white)

<img src="docs/screenshots/dashboard-desktop.png" alt="Acabei dashboard on Linux" width="820">

</div>

## Contents

- [Why Acabei](#why-acabei)
- [How it works](#how-it-works)
- [Ask — question with an answer (1.3)](#ask--question-with-an-answer-13)
- [Getting started](#getting-started)
- [CLI reference](#cli-reference)
- [Using it from an agent](#using-it-from-an-agent)
- [Security](#security)
- [Repository structure](#repository-structure)
- [Development](#development)
- [Known limitations](#known-limitations)
- [FAQ](#faq)

## Why Acabei

Long-running agents finish while you are away from the keyboard — or stop
halfway through to ask a question nobody sees. Acabei closes that gap with
a channel that never leaves your own network:

| | |
| --- | --- |
| **Two kinds of notice** | A quiet heads-up when a task finishes, and an interrupting `--attention` alert when the agent needs a decision from you. |
| **Ask with an answer** | The agent asks from your phone and waits: you answer with one tap on the notification (or by typing right there) and it keeps going on its own — new in 1.3. |
| **Fully local** | Hub, dashboard, and history live on your Linux machine. No relay, no account, no external service. |
| **Works away from home** | Direct over **global IPv6**, with no internet server, relay, or third parties: the QR already carries the address and the phone connects on mobile data or any network. If IPv6 is unavailable, the hub still asks **your own router** (UPnP) to open a port and discovers the public IP on its own. |
| **One-line CLI** | Any agent or script can notify you with a single command: `acabei "done"`. |
| **Native Android app** | Kotlin and Jetpack Compose, Material 3, light/dark theme, history on the phone, and a foreground service that keeps the connection alive — trying the LAN, the public address, and IPv6, remembering the last path that worked. |
| **Live dashboard** | A web panel served by the hub, plus desktop notifications through `notify-send`. |
| **QR pairing** | In the app, tap **Scan QR** and point it at the dashboard code; it configures itself, including the away-from-home address. |

Acabei has three pieces, and only one of them is central:

- **Hub** (Node.js) on Linux — receives notifications, keeps the history,
  serves the live web dashboard, fires desktop notifications, and
  negotiates the outside path with your router.
- **CLI** — one line from any agent or script.
- **Android app** — receives everything over WebSocket and keeps its own
  history.

## How it works

```
agent / CLI ──HTTP──► Hub (LAN :4747) ──WebSocket──► Android app (at home)
                         │
                         ├── live web dashboard
                         ├── notify-send on the desktop
                         ├── history in ~/.config/acabei/
                         ├── IPv6: the app connects directly from another
                         │   network (mobile data…), no server or third parties
                         └── UPnP: router opens an IPv4 port when needed
```

The agent talks to the hub over HTTP on your LAN. The hub stores the
notification, pushes it to the phone over an authenticated WebSocket,
shows it in the dashboard, and raises a desktop notification. Nothing
goes to a third-party server.

The hub listens on **IPv4 and IPv6** on the same socket. When the phone
is not at home, the app tries, in order: **local network** (fastest), the
router's **public address** (if UPnP opened a port), and the Linux
machine's **global IPv6**. That last path needs no port mapping, no
internet server, and no third-party service; the pairing QR and the app
store the IPv6 address so it connects on mobile data or another network.
Whatever works becomes the preferred path, the app remembers it, and it
reconnects right away when you switch networks. If the router answers
UPnP, the hub also maps an IPv4 port and discovers the public IP on its
own, telling the app when it changes.

## Ask — question with an answer (1.3)

When the agent needs a decision, it can **ask and wait** instead of only
notifying:

```bash
acabei ask "Delete the old branch?" --options "Go ahead,Leave it" --timeout 15m
```

The question arrives as an interactive notification on the phone: up to
**2 option buttons** and an inline **reply field**, without opening the
app. The answer goes straight back to the agent, which continues on its
own. If nobody answers before the deadline, the question expires (exit
code 2 in the CLI) and the agent follows the safe path.

On the **Conversation** screen, question and answer appear interleaved
with messages; while a question is pending, the message field answers it,
and the options are also buttons on the bubble. MCP and OpenCode expose the
same as `acabei_ask`; see [docs/integrations.md](docs/integrations.md).

## Getting started

### Requirements

- Linux machine with **Node.js 20 or newer** (for the hub and CLI)
- Android phone with **Android 8.0 (API 26) or newer**
- For notifications **away from home**: global IPv6 on your connection
  (direct, no router setup) or a router with **UPnP enabled** and a
  public IP

### 1. Run the hub on Linux

```bash
git clone https://github.com/micsxnn/acabei.git
cd acabei/hub
npm install
npm start
```

On first run, the hub creates `~/.config/acabei/hub.json` with a random
token, writes `~/.config/acabei/client.json` for the CLI, and prints the
dashboard URL (with the token in the fragment). The dashboard is served at
`http://<lan-ip>:4747`.

To keep the hub running as a user service and install the CLI on your
`PATH`:

```bash
./hub/install.sh
```

### 2. Install the Android app

The APK is built **only in GitHub Actions** — no Gradle or Android SDK is
needed on the development machine:

1. Download the APK from the
   [latest release](https://github.com/micsxnn/acabei/releases), or open
   [Actions → Android CI](https://github.com/micsxnn/acabei/actions/workflows/android.yml),
   pick the latest run, and download `Acabei_v_<version>-debug.apk` (from
   the `acabei-debug-apk` artifact) under **Artifacts**.
2. Install the APK on your phone (allow installs from unknown sources).
3. In the hub dashboard, open **Pair your phone**. In the app, tap
   **Scan QR** and point the phone at the code. Address and token are
   configured automatically — there is nothing to type.
4. Grant notification permission and, if you like, exempt the app from
   battery optimization. The app keeps a permanent connection
   notification while it is linked to the hub.

<div align="center">
<img src="docs/screenshots/dashboard-mobile.png" alt="Acabei dashboard on mobile" width="320">
</div>

### 3. Send your first notification

```bash
acabei "task finished"
acabei --attention "I need a decision"
```

Without installing the CLI, run it straight from the repository:
`node hub/bin/acabei "done"`.

## CLI reference

```bash
acabei "task finished"                                   # quiet notice
acabei --attention "I need a decision"                   # interrupting alert
acabei --title "Build" --project acabei --source opencode "all green"
acabei test          # send a test notification
acabei status        # hub health
acabei pair          # print the acabei:// pairing link
acabei dashboard     # open the dashboard in the browser
acabei read-all      # mark everything as read
acabei say "..."     # send a message to the agent
acabei inbox         # agent: take and acknowledge messages
acabei reply <id> "..."  # agent: reply
acabei messages      # conversation history
acabei ask "question?" --options "A,B" --timeout 15m
                     # agent: ask and wait for the answer (exit 2 on timeout)
acabei questions     # latest questions and answers
```

| Option | What it does |
| --- | --- |
| `--attention` | Sends an interrupting alert instead of a quiet notice. |
| `--title <text>` | Sets the notification title. |
| `--project <name>` | Tags the notification with a project name. |
| `--source <name>` | Tags the notification with the agent or tool that sent it. |
| `--options "A,B"` | Up to 2 options rendered as notification buttons for `ask`. |
| `--timeout <time>` | `ask` deadline: `90s`, `15m`, `1h`, or seconds (default `15m`). |

## Conversation (1.1)

The app has a **Conversation** screen. Send a message while the agent is
working; it is delivered at the next safe checkpoint. The OpenCode plugin
uses `delivery: "steer"` and delivers before the next model call, even
mid-task. Other agents use MCP or the CLI.

Swipe an agent reply to the right to quote it and start a reply; the quote
travels with the message. The trash icon clears the conversation on the
hub and the app (the notice feed is untouched).

The purple badge is honest: **queued → delivered → replied**. A reply only
exists when the agent calls `acabei_reply`/`acabei reply`; no text is
invented. One conversation per hub and one active agent at a time in 1.1.
In 1.3, pending agent questions also show up in the Conversation (see
[Ask](#ask--question-with-an-answer-13)).

See [docs/integrations.md](docs/integrations.md) for MCP, CLI and OpenCode
configuration.

## Updates

The hub serves a version manifest at `/api/update`, and the app also checks
the latest GitHub release directly (at most once an hour). When the
installed app is older, it shows an **update card** and sends one
notification per version. The download opens `/apk`, served by the same
hub. Bump `android/app/build.gradle.kts` and `hub/update.json` and push a
`vX.Y.Z` tag when releasing.

## Custom sounds

Notifications use the three chimes in `android/app/src/main/res/raw/`
(completed, attention, reply). Android does not allow changing a channel's
sound after creation, so 1.1 creates `done_v2`, `attention_v2`,
`messages_v1`, `updates_v1` and, in 1.3, `questions_v1` (questions use the
attention chime). The **Sound** switch is in Settings.

## Using it from an agent

Ask your agent to call the CLI when it finishes. Example instructions:

```text
When you complete a long task, run:
  acabei --project my-project --source opencode "done: <summary>"

If you need a decision from me and can wait, ask and wait for the answer:
  acabei ask --project my-project --options "Yes,No" --timeout 15m "<the question>"

If it is just a notice with no answer needed:
  acabei --attention --title "I need you" "<the question>"
```

The [`AGENTS.md`](AGENTS.md) in this repository already carries that
instruction for agents working here: one notice at the end, a short and
specific summary, and never any secret in the message.

## Security

- **Random 32-byte token**, generated on first run; configuration files
  are written with `600` permissions.
- The hub listens on the LAN **and** on the outside path your router
  opens, and requires `Authorization: Bearer` on every data route; the
  WebSocket validates the token before sending anything.
- **Brute-force guard**: after 10 wrong-token attempts in 10 minutes, the
  IP is locked out for 10 minutes (HTTP and WebSocket).
- **There is no TLS in the MVP.** When connected from outside, the token
  and messages travel in plain text across the internet — an observer on
  the path (ISP, public Wi-Fi) can read them. Do not send secrets through
  the channel (the `AGENTS.md` already asks agents for that), and if you
  want end-to-end encryption, put the hub behind your own HTTPS proxy; the
  app accepts `https://` addresses and uses `wss://` automatically.
- The dashboard stores the token in the local origin's `localStorage`.
  Never share your pairing link — it carries the token, including the
  away-from-home one.

## Repository structure

```
hub/       Node.js server, CLI, web dashboard, tests (node:test)
android/   Kotlin/Jetpack Compose app (built in CI)
docs/      spec, plans, app icon, and screenshots
licenses/  font licenses (Outfit, Instrument Sans)
.github/   CI workflows (Android and hub)
```

## Development

Hub and CLI tests run anywhere with Node.js 20+:

```bash
cd hub && npm test
```

The Android app targets API 35 (minimum API 26) and is built in CI with
JDK 21 and Android SDK 35. Locally, the equivalent commands are:

```bash
cd android
gradle :app:testDebugUnitTest :app:assembleDebug
```

Pushing a tag that starts with `v` publishes the APK as a
[GitHub release](https://github.com/micsxnn/acabei/releases).

## Known limitations

- Android may kill the service under extreme battery saving; the app
  guides you through exempting it from battery optimization.
- After rebooting your phone, open Acabei once to restart the foreground
  service.
- **Away access without third parties depends on your connection**: the
  direct IPv6 path needs global IPv6 on the Linux machine **and** on the
  phone's network (mobile data/other Wi-Fi), with port 4747 not blocked by
  a firewall. Without IPv6, the IPv4 path depends on the router (UPnP or
  manual port forwarding); behind CGNAT without IPv6 there is no outside
  path. The dashboard explains the reason, honestly.
- If the public IP changes while you are away **and** the Linux machine
  has no IPv6, the app reconnects from outside only once you are back on
  the home network (there it refreshes the address right away; over IPv6
  the address is also refreshed when the hub announces it).
- No built-in TLS (see [Security](#security)).
- History is local: up to 500 notifications on the hub and 200 on the
  phone.

## FAQ

**Do I need an account or a server on the internet?**
No. The hub runs on your Linux machine and the phone talks to it directly.
For away access, the phone connects directly over the **global IPv6** of
your connection (no relay, no server, no third parties) or, when
available, through **your own router** via UPnP — no third-party service
anywhere in the path.

**Does it work outside my home network?**
Yes. The hub listens on IPv4 and IPv6, and the pairing QR carries the IPv6
address even when UPnP does not work; the app stores that path and tries
the LAN, the public address, and IPv6, remembering the last one that
worked. For IPv6, the outside network (mobile data or another Wi-Fi) also
needs IPv6 and the router firewall must not block port 4747. If there is
no IPv6 and UPnP is disabled (or the connection sits behind CGNAT), away
access is unavailable — the dashboard explains why.

**Which agents can use it?**
Any agent or script that can run a shell command. If it can execute
`acabei "done"`, it can notify you.

**Why is there a permanent notification on the phone?**
Android requires a visible notification for the foreground service that
keeps the WebSocket connection to the hub alive, so notices arrive
immediately instead of whenever the system feels like it.

---

<div align="center">

Built for your home network and for everywhere else, with an Android 15
look, and nobody in the middle of the way.

Third-party components and fonts are credited in
[`THIRD_PARTY.md`](THIRD_PARTY.md).

</div>
