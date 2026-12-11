#!/usr/bin/env bash
set -euo pipefail

# Instala o Acabei Hub como serviço de usuário do systemd e o CLI no PATH.
# Não compila nada no Android. O APK é construído no GitHub Actions.

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HUB="$ROOT/hub"
NODE="$(command -v node || true)"
if [ -z "$NODE" ]; then
  echo "Node.js 20+ é necessário. Instale e rode de novo." >&2
  exit 1
fi

if [ ! -d "$HUB/node_modules" ]; then
  echo "→ instalando dependências do hub…"
  (cd "$HUB" && npm install --omit=dev --no-fund --no-audit)
fi

install -d "$HOME/.local/bin"
ln -sf "$HUB/bin/acabei" "$HOME/.local/bin/acabei"
echo "✓ CLI em $HOME/.local/bin/acabei"

UNIT_DIR="$HOME/.config/systemd/user"
mkdir -p "$UNIT_DIR"
UID_NUM="$(id -u)"
cat > "$UNIT_DIR/acabei-hub.service" <<EOF
[Unit]
Description=Acabei Hub
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
WorkingDirectory=$HUB
ExecStart="$NODE" "$HUB/src/main.js"
Restart=on-failure
RestartSec=3
Environment=DISPLAY=${DISPLAY:-:0}
Environment=DBUS_SESSION_BUS_ADDRESS=unix:path=/run/user/$UID_NUM/bus

[Install]
WantedBy=default.target
EOF

if command -v systemctl >/dev/null 2>&1; then
  systemctl --user daemon-reload
  systemctl --user enable --now acabei-hub.service
  sleep 1
  systemctl --user --no-pager --lines=0 status acabei-hub.service || true
  echo
  echo "✓ hub ativo em http://127.0.0.1:4747"
  echo "  o token e o painel aparecem em: systemctl --user status acabei-hub"
else
  echo "systemd não encontrado. Rode manualmente: cd \"$HUB\" && npm start"
fi

echo
echo "Pronto. Teste com: acabei test"
