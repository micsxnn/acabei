<div align="center">

<img src="hub/public/icon.svg" alt="Acabei logo" width="96" height="96">

# Acabei

**Your agent finished. You already know.**

A local notification channel between your agent on Linux and your Android
phone, on the same Wi-Fi network. A quiet heads-up when a task finishes; an
interrupting alert when the agent needs you. No account, no cloud, no
subscription.

[English](README.md) · [Português](README.pt-BR.md)

[![Android CI](https://github.com/micsxnn/acabei/actions/workflows/android.yml/badge.svg)](https://github.com/micsxnn/acabei/actions/workflows/android.yml)
[![Hub CI](https://github.com/micsxnn/acabei/actions/workflows/hub.yml/badge.svg)](https://github.com/micsxnn/acabei/actions/workflows/hub.yml)
![Node.js](https://img.shields.io/badge/Node.js-%E2%89%A520-339933?logo=node.js&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Compose-7F52FF?logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android&logoColor=white)

<img src="docs/screenshots/dashboard-desktop.png" alt="Acabei dashboard on Linux" width="820">

</div>

## Overview

Acabei has three pieces, and only one of them is central:

- **Hub** (Node.js) on Linux — receives notifications, keeps the history,
  serves a live web dashboard, and fires desktop notifications.
- **CLI** — one line from any agent or script: `acabei "done"`.
- **Android app** — native Kotlin/Jetpack Compose, foreground service,
  WebSocket, history, light/dark theme, Material 3 / Android 15.

Your phone and your Linux machine only need to be on the same network.
There is no relay and no external service in between.

## How it works

```
agent / CLI ──HTTP──► Hub (LAN :4747) ──WebSocket──► Android app
                         │
                         ├── live web dashboard
                         ├── notify-send on the desktop
                         └── history in ~/.config/acabei/
```

## Getting started

### 1. Hub on Linux

Requires Node.js 20 or newer.

```bash
cd hub
npm install
npm start
```

On first run, the hub creates `~/.config/acabei/hub.json` with a random
token, writes `~/.config/acabei/client.json` for the CLI, and prints the
dashboard URL (with the token in the fragment). The dashboard is served at
`http://<lan-ip>:4747`.

To run it as a user service and install the CLI on your `PATH`:

```bash
./hub/install.sh
```

### 2. CLI

```bash
acabei "task finished"
acabei --attention "I need a decision"
acabei --title "Build" --project acabei --source opencode "all green"
acabei test          # test notification
acabei status        # hub health
acabei pair          # acabei:// pairing link
acabei dashboard     # open the dashboard in the browser
acabei read-all      # mark everything as read
```

Without installing: `node hub/bin/acabei "done"`.

### 3. Android app

The APK is built **only in GitHub Actions** — no Gradle or Android SDK on
the development machine:

1. Open [Actions → Android CI](https://github.com/micsxnn/acabei/actions/workflows/android.yml),
   pick the latest run, and download `acabei-debug-apk` from **Artifacts**.
   Tagged releases live at
   [github.com/micsxnn/acabei/releases](https://github.com/micsxnn/acabei/releases).
2. Install the APK on your phone (allow installs from unknown sources).
3. In the hub dashboard, open **Pair your phone** and point the Android
   camera at the QR code. The `acabei://pair?...` link opens the app
   already configured. You can also type the address and token manually
   under **Settings / first use**.
4. Grant notification permission and, if you like, exempt the app from
   battery optimization. The app keeps a permanent connection
   notification.

Tags starting with `v` publish the APK as a GitHub release.

<div align="center">
<img src="docs/screenshots/dashboard-mobile.png" alt="Acabei dashboard on mobile" width="320">
</div>

## Using it from an agent

Ask your agent to call the CLI when it finishes. Example instructions:

```text
When you complete a long task, run:
  acabei --project my-project --source opencode "done: <summary>"

If you need a decision from me, run:
  acabei --attention --title "I need you" "<the question>"
```

The `AGENTS.md` in this repository already carries that instruction for
agents working here.

## Security

- Random 32-byte token; configuration files with `600` permissions.
- The hub listens on the LAN and requires `Authorization: Bearer` on every
  data route; the WebSocket validates the token before sending anything.
- **There is no TLS in the MVP.** To leave the LAN safely, put the hub
  behind Tailscale/WireGuard or an HTTPS proxy; the app accepts `https://`
  and uses `wss://` automatically.
- The dashboard stores the token in the local origin's `localStorage`. Do
  not open the dashboard on public networks.

## Repository structure

```
hub/       Node server, CLI, dashboard, tests (node:test)
android/   Kotlin/Compose project (CI-only builds)
docs/      spec, plans, and screenshots
.github/   CI workflows (Android and hub)
```

## Development

```bash
cd hub && npm test        # hub/CLI tests
```

Android: `gradle :app:testDebugUnitTest :app:assembleDebug` (JDK 21 +
Android SDK 35), or simply push — the workflow does the rest.

## Known limitations

- Android may kill the service under extreme battery saving; the app
  guides you through exempting it.
- After rebooting your phone, open Acabei once to restart the foreground
  service.
- The hub falls back to `localhost` when there is no network interface;
  the app needs the LAN IP.
- No built-in TLS (see [Security](#security)).
- History is local: 500 notifications on the hub, 200 on the phone.

---

Built for the local network, with an Android 15 look, and nobody in the
middle of the way.
