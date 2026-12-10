# ARvision — Android companion for ARTEX

ARvision is a companion app and phone relay built specifically to work with
a self-hosted [ARTEX](https://github.com/BaaRai/ARTEX) server. It turns a
spare Android phone into two things at once:

1. **A pocket console** — a native app that opens your ARTEX server's web UI
   (task graphs, traffic viewer, approvals, chat) so you can check on and
   drive your agents from your phone.
2. **A field sensor for ARTEX, via MCP** — an optional relay (Termux + frp +
   a small MCP server) that lets your ARTEX agents query the phone's live
   Wi-Fi environment and battery state from wherever the phone physically
   is. This is the part that makes the project genuinely useful rather than
   "just a WebView": ARTEX gains a cheap, portable, battery-powered sensor
   it can carry into the field, in addition to whatever runs on your server.

This project is built *for* ARTEX and only makes sense alongside it — it is
not a general-purpose browser shell, and it is not useful on its own.

## ⚠️ Disclaimer

This project is a **defensive security tool**. It is meant to help you
monitor and operate your own authorized ARTEX deployment and your own
devices/networks (for example, confirming only known/authorized Wi-Fi access
points are present at a site you are responsible for). **Do not use this
project, or ARTEX itself, against networks, devices, or accounts you do not
own or do not have explicit authorization to test.** You are solely
responsible for complying with applicable laws and for how you use this
software.

## Repository layout

```
app/           Android app (Kotlin, WebView-based ARTEX client)
phone-mcp/     Optional phone-side relay: MCP server + frp tunnel config
```

## Part 1 — The Android app

ARTEX's own UI is a full Next.js app; re-implementing it natively would be
out of scope and would lag behind the server's real feature set. Instead,
the app hosts a single WebView pointed at an ARTEX server you configure,
keeps you logged in the same way a desktop browser tab would (cookies +
local storage), and adds the handful of things a bare WebView is missing:

- A settings screen to set/change the server address
- Pull-to-refresh
- In-app back navigation (mirrors the WebView's history)
- A retry screen when the server is unreachable
- A confirmation prompt before trusting a server with a TLS certificate
  problem, instead of silently bypassing certificate validation

No server address ships with the app — every ARTEX deployment is different.
On first launch you're asked to enter the address of your own instance.

### Building the app

Requires Android Studio / the Android SDK (compileSdk 35, minSdk 26) and a
JDK 17.

```bash
./gradlew assembleDebug
```

(If you don't have a Gradle wrapper checked out, generate one with
`gradle wrapper` using a locally installed Gradle 8.5+, or just open the
project in Android Studio and let it sync.)

### Setup: connecting the app to your ARTEX server

1. Install the APK (`app/build/outputs/apk/debug/app-debug.apk` after a
   debug build, or your own signed release build) on the phone.
2. Launch **ARvision**. Since no server is configured yet, you'll land
   directly on the **server settings** dialog.
3. Enter your ARTEX server's address, for example:
   - `http://192.168.1.10:8787` if the phone and the server are on the same
     local network, or
   - your server's public/cloud address (`http://` or `https://`) if it's
     reachable from the internet.
4. Tap **Save and connect**. The app loads your ARTEX console and keeps you
   logged in across restarts.
5. Use the toolbar menu at any time to reload the page or reopen
   **Server settings** to point the app at a different server.

   ![Server settings](phone-mcp/docs/screenshots/app-server-settings.png)
   ![ARTEX console loaded in the app](phone-mcp/docs/screenshots/app-home.png)

   *(Screenshots above are placeholders — see
   [`phone-mcp/docs/screenshots/README.md`](phone-mcp/docs/screenshots/README.md)
   for what to drop in.)*

### Security notes

- The app allows cleartext (HTTP) traffic, since many self-hosted ARTEX
  deployments run without TLS in front of them (see the ARTEX project's own
  docs on binding plain `:8787`). Only point it at servers and networks you
  trust.
- If a server presents a TLS certificate that can't be verified, you'll be
  asked to confirm before the app proceeds. Only continue if you recognize
  the server and understand why its certificate isn't trusted.

## Part 2 — The phone MCP relay (the highlight)

[MCP](https://modelcontextprotocol.io/) (Model Context Protocol) is how
ARTEX's agents call out to external tools. ARTEX's **System → MCP** page
lets you register any MCP server — local (`stdio`) or remote (`http`) — and
grant specific agents access to its tools. `phone-mcp/` turns an old Android
phone into exactly that: a remote MCP server that ARTEX can call, exposing
real-world sensors the server itself doesn't have.

### How it fits together

```
 ARTEX agent                 frps (your server)              phone (Termux)
┌───────────┐  MCP/HTTP     ┌──────────────────┐   tunnel    ┌───────────────────┐
│  tool call │ ───────────▶ │ public:7002 ─────┼────────────▶│ 127.0.0.1:8899     │
│ (wifi_scan)│               │ (frps, token auth)│             │ phone_mcp_server.py│
└───────────┘                └──────────────────┘             └─────────┬──────────┘
                                                                          │ termux-api
                                                                          ▼
                                                                  Android Wi-Fi /
                                                                  battery APIs
```

The phone runs two things inside Termux:

- **`phone_mcp_server.py`** — a small MCP server (JSON-RPC 2.0 over plain
  HTTP, the MCP "Streamable HTTP" transport) that wraps
  [Termux:API](https://wiki.termux.com/wiki/Termux:API) commands.
- **`frpc`** ([fatedier/frp](https://github.com/fatedier/frp)) — tunnels the
  phone's local MCP port back to your `frps` server (typically the same
  host as ARTEX, or a dedicated relay host), since phones usually don't
  have a public IP. The same tunnel can optionally also expose a SOCKS5
  proxy through the phone's network connection.

### MCP tools exposed

| Tool | What it returns | Backing API |
| --- | --- | --- |
| `wifi_scan` | Nearby Wi-Fi access points seen by the phone: SSID, BSSID, encryption/capabilities, channel, signal strength (RSSI), from Android's last background scan | `termux-wifi-scaninfo` |
| `wifi_info` | The phone's *current* Wi-Fi connection: SSID, BSSID, link speed, frequency, RSSI | `termux-wifi-connectioninfo` |
| `battery_status` | The relay phone's battery level and charging state (so you know the sensor is still alive) | `termux-battery-status` |

All three are read-only and return no personally identifying data beyond
what's inherent to a Wi-Fi scan (SSIDs/BSSIDs of nearby networks). Typical
uses: have an agent periodically check that only your organization's known
access points are visible at a site, flag unexpected/rogue SSIDs, or confirm
a remote location's network/power status before scheduling other checks.

### Setup: phone side (Termux)

1. Install **Termux** and **Termux:API** on the phone — from
   [F-Droid](https://f-droid.org/packages/com.termux/), or matching GitHub
   releases. Use the *same* source for both; a Play Store build of one and
   an F-Droid build of the other will break the `termux-api` bridge.
2. Copy this repo's `phone-mcp/` folder onto the phone (e.g. `git clone`
   inside Termux, or share the folder via `termux-setup-storage`).
3. Copy `phone-mcp/frpc-phone.toml.example` to `~/relay/frpc.toml` and fill
   in your `frps` host, auth token, and (if you want the SOCKS5 proxy too)
   its username/password. **Never commit the filled-in file** — it's your
   tunnel credentials.
4. Run the setup script from inside Termux:
   ```bash
   bash phone-mcp/setup-termux.sh
   ```
   This installs `termux-api`/`python`/`curl`, downloads `frpc`, starts
   `phone_mcp_server.py` in the background, and starts `frpc` in the
   foreground so you can confirm the tunnel comes up. Once it looks healthy,
   stop it (Ctrl+C) and run it again under `nohup`, or set it up as a
   Termux:Boot / `termux-services` job for something persistent.
5. On your `frps` host, make sure the proxy's `remotePort` (default `7002`
   for the MCP tunnel, `7001` for the optional SOCKS5 proxy) is reachable
   from wherever your ARTEX server runs, and allowed through `frps`'s
   `allowPorts` range.

### Setup: ARTEX side

1. In the ARTEX web UI, go to **System → MCP**.
2. Click **Add server**, set:
   - **Transport**: `http (remote)`
   - **URL**: `http://<your-frps-host>:7002` (or whatever `remotePort` you
     used for `phone-mcp` in `frpc.toml`)
3. Save, then click **Refresh** on the new server to discover its tools —
   you should see `wifi_scan`, `wifi_info`, and `battery_status` appear.
4. Grant visibility to the specific agent(s) that should be able to call
   these tools.

   ![Adding the phone MCP server in ARTEX](phone-mcp/docs/screenshots/artex-mcp-add.png)
   ![Discovered tools after Refresh](phone-mcp/docs/screenshots/artex-mcp-tools.png)
   ![Granting an agent visibility](phone-mcp/docs/screenshots/artex-mcp-visibility.png)

   *(Placeholders — see
   [`phone-mcp/docs/screenshots/README.md`](phone-mcp/docs/screenshots/README.md).)*

### Security notes for the phone relay

- `phone_mcp_server.py` has **no authentication of its own** — it trusts
  that only `frpc`/`frps` can reach it. Treat the `frps` auth token as a
  secret, keep the forwarded port restricted (firewall it to your ARTEX
  server's IP if possible), and don't expose it more broadly than you need.
- The tools are read-only by design (no execution, no file access, no
  location). If you extend `phone_mcp_server.py` with anything more
  sensitive, add real authentication (e.g. a shared-secret header, since
  ARTEX's remote MCP config lets you set custom request headers) before
  exposing it.
- Only run this relay on a phone/network you control, pointed at an `frps`
  host you control. The SOCKS5 proxy option in particular routes traffic
  through the phone's network — understand what that does to the phone's
  data usage and the networks it's connected to before enabling it.

## License

MIT — see [LICENSE](LICENSE).
