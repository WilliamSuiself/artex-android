#!/data/data/com.termux/files/usr/bin/bash
# Sets up the phone-side relay: Termux + Termux:API + frpc + the MCP server
# in this directory. Run this *inside Termux*, after copying this whole
# phone-mcp/ folder onto the phone (e.g. via `termux-setup-storage` + a
# shared folder, or `curl`/`git clone` on the phone itself).
#
# Before running:
#   1. Install "Termux" and "Termux:API" from F-Droid (both from the same
#      source, e.g. both F-Droid or both GitHub releases — mixing a Play
#      Store build with an F-Droid build breaks the termux-api CLI bridge).
#   2. Copy frpc-phone.toml.example to frpc.toml next to this script and
#      fill in your frps host/token and SOCKS5 credentials (see the comments
#      in that file). Do not commit the filled-in frpc.toml anywhere.
set -euo pipefail

FRP_VERSION="0.72.0"
FRP_ARCH="android_arm64"   # most phones; use android_arm for 32-bit devices
FRP_URL="https://github.com/fatedier/frp/releases/download/v${FRP_VERSION}/frp_${FRP_VERSION}_${FRP_ARCH}.tar.gz"

pkg update -y
pkg install -y python termux-api curl

mkdir -p "$HOME/relay"
cd "$HOME/relay"

if [ ! -x ./frpc ]; then
  echo "Downloading frpc ${FRP_VERSION} (${FRP_ARCH})..."
  curl -sL -o frp.tar.gz "$FRP_URL"
  tar xzf frp.tar.gz
  cp "frp_${FRP_VERSION}_${FRP_ARCH}/frpc" ./frpc
  chmod +x ./frpc
fi

if [ ! -f ./frpc.toml ]; then
  echo "No frpc.toml found in $HOME/relay."
  echo "Copy phone-mcp/frpc-phone.toml.example to $HOME/relay/frpc.toml and fill in your values first."
  exit 1
fi

echo "Starting the phone MCP server (:8899) in the background..."
nohup python3 "$(dirname "$0")/phone_mcp_server.py" > "$HOME/relay/phone_mcp_server.log" 2>&1 &

echo "Starting frpc (foreground; Ctrl+C once you see tunnels come up, then re-run"
echo "with nohup/termux-wake-lock + termux-services for a persistent background run)."
./frpc -c ./frpc.toml
