#!/data/data/com.termux/files/usr/bin/python3
"""Minimal MCP (Model Context Protocol) server exposing phone sensors to ARTEX.

Implements the MCP "Streamable HTTP" transport (JSON-RPC 2.0 over a single
POST endpoint), just enough to satisfy ARTEX's mcphttp client:
  - initialize
  - notifications/initialized (no response expected)
  - tools/list
  - tools/call

Tools exposed (all read-only, no privacy-sensitive data):
  - wifi_scan: nearby AP list (SSID/BSSID/encryption/signal) via termux-wifi-scaninfo
  - wifi_info: current WiFi connection details
  - battery_status: phone battery level/charging state (keeps us honest about
    whether the relay phone is still powered)
"""
import json
import subprocess
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

BIN = "/data/data/com.termux/files/usr/libexec/termux-api"

TOOLS = [
    {
        "name": "wifi_scan",
        "description": "List nearby WiFi access points seen by the phone: SSID, BSSID, "
                        "encryption/capabilities, channel, signal strength (RSSI). "
                        "Data comes from Android's last background scan (periodic, "
                        "usually within the last few minutes).",
        "inputSchema": {"type": "object", "properties": {}},
    },
    {
        "name": "wifi_info",
        "description": "Current WiFi connection info of the relay phone (SSID, BSSID, "
                        "link speed, frequency, RSSI).",
        "inputSchema": {"type": "object", "properties": {}},
    },
    {
        "name": "battery_status",
        "description": "Relay phone's battery level and charging state.",
        "inputSchema": {"type": "object", "properties": {}},
    },
]

NAME_TO_API = {
    "wifi_scan": "WifiScanInfo",
    "wifi_info": "WifiConnectionInfo",
    "battery_status": "BatteryStatus",
}


def call_termux_api(api_name):
    try:
        out = subprocess.run([BIN, api_name], capture_output=True, timeout=20, text=True)
        text = out.stdout.strip() or out.stderr.strip() or "(empty)"
        return text, out.returncode == 0
    except Exception as e:
        return f"error invoking {api_name}: {e}", False


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        pass  # keep termux log quiet; tunnel is the only consumer

    def _send_json(self, obj, status=200):
        body = json.dumps(obj).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        length = int(self.headers.get("Content-Length", 0))
        raw = self.rfile.read(length) if length else b""
        try:
            req = json.loads(raw) if raw else {}
        except json.JSONDecodeError:
            self._send_json({"jsonrpc": "2.0", "id": None,
                              "error": {"code": -32700, "message": "parse error"}}, 400)
            return

        method = req.get("method")
        req_id = req.get("id")
        is_notification = "id" not in req

        if method == "initialize":
            result = {
                "protocolVersion": req.get("params", {}).get("protocolVersion", "2025-06-18"),
                "capabilities": {"tools": {}},
                "serverInfo": {"name": "arvision-phone", "version": "0.1"},
            }
            self._send_json({"jsonrpc": "2.0", "id": req_id, "result": result})
            return

        if method == "notifications/initialized":
            self.send_response(202)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return

        if method == "tools/list":
            self._send_json({"jsonrpc": "2.0", "id": req_id, "result": {"tools": TOOLS}})
            return

        if method == "tools/call":
            params = req.get("params", {}) or {}
            tool_name = params.get("name")
            api_name = NAME_TO_API.get(tool_name)
            if not api_name:
                self._send_json({"jsonrpc": "2.0", "id": req_id,
                                  "result": {"content": [{"type": "text",
                                                           "text": f"unknown tool {tool_name}"}],
                                             "isError": True}})
                return
            text, ok = call_termux_api(api_name)
            self._send_json({"jsonrpc": "2.0", "id": req_id,
                              "result": {"content": [{"type": "text", "text": text}],
                                         "isError": not ok}})
            return

        if is_notification:
            self.send_response(202)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return

        self._send_json({"jsonrpc": "2.0", "id": req_id,
                          "error": {"code": -32601, "message": f"method not found: {method}"}})

    def do_GET(self):
        self._send_json({"status": "arvision-phone-mcp ok"})


if __name__ == "__main__":
    port = 8899
    server = ThreadingHTTPServer(("0.0.0.0", port), Handler)
    print(f"arvision phone MCP server listening on :{port}")
    server.serve_forever()
