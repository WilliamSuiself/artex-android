# ARvision

A minimal native Android wrapper around a self-hosted [ARTEX](https://github.com/BaaRai/ARTEX)
server's web console.

> **Unofficial, third-party project.** This app is not affiliated with,
> endorsed by, or supported by the ARTEX project or its maintainers. It is a
> community client that simply points a WebView at a server address you
> provide.

## What it does

ARTEX's own UI (task graphs, traffic viewer, approvals, chat) is a full
Next.js app; re-implementing it natively would be out of scope and would lag
behind the server's real feature set. Instead, this app hosts a single
WebView pointed at an ARTEX server you configure, keeps you logged in the
same way a desktop browser tab would (cookies + local storage), and adds the
handful of things a bare WebView is missing:

- A settings screen to set/change the server address
- Pull-to-refresh
- In-app back navigation (mirrors the WebView's history)
- A retry screen when the server is unreachable
- A confirmation prompt before trusting a server with a TLS certificate
  problem, instead of silently bypassing certificate validation

No server address ships with the app. On first launch you'll be asked to
enter the address of your own ARTEX instance (for example
`http://192.168.1.10:8787` for a server on your local network, or your own
public/cloud address).

## Building

Requires Android Studio / the Android SDK (compileSdk 35, minSdk 26) and a
JDK 17.

```bash
./gradlew assembleDebug
```

(If you don't have a Gradle wrapper checked out, generate one with
`gradle wrapper` using a locally installed Gradle 8.5+.)

## Security notes

- The app allows cleartext (HTTP) traffic, since many self-hosted ARTEX
  deployments run without TLS in front of them (see the ARTEX project's own
  docs on binding plain `:8787`). Only point it at servers and networks you
  trust.
- If a server presents a TLS certificate that can't be verified, you'll be
  asked to confirm before the app proceeds. Only continue if you recognize
  the server and understand why its certificate isn't trusted.

## License

MIT — see [LICENSE](LICENSE).
