#!/usr/bin/env python3
"""Smoke-test and call NanoCam's loopback MCP bridge.

Examples:
  adb forward tcp:8787 tcp:8787
  python tools/nanocam_agent_smoke.py --token nc_xxx
  python tools/nanocam_agent_smoke.py --token nc_xxx --tool coach.read --args '{"topicId":"exposure"}'
  python tools/nanocam_agent_smoke.py --token nc_xxx --tool looks.apply --args-file look.json
"""
from __future__ import annotations

import argparse
import json
import sys
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any


class McpClient:
    def __init__(self, url: str, token: str, timeout: float = 180.0) -> None:
        self.url = url
        self.token = token
        self.timeout = timeout
        self._id = 0
        # Never send loopback requests through a system HTTP proxy.
        self._opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))

    def _post(self, payload: dict[str, Any]) -> tuple[int, Any]:
        data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        request = urllib.request.Request(
            self.url,
            data=data,
            method="POST",
            headers={
                "Authorization": f"Bearer {self.token}",
                "Content-Type": "application/json; charset=utf-8",
                "Accept": "application/json, text/event-stream",
            },
        )
        try:
            with self._opener.open(request, timeout=self.timeout) as response:
                raw = response.read().decode("utf-8")
                return response.status, json.loads(raw) if raw.strip() else None
        except urllib.error.HTTPError as error:
            detail = error.read().decode("utf-8", errors="replace")
            raise SystemExit(f"HTTP {error.code}: {detail}") from error

    def rpc(self, method: str, params: dict[str, Any] | None = None, *, notification: bool = False) -> Any:
        self._id += 1
        payload: dict[str, Any] = {"jsonrpc": "2.0", "method": method, "params": params or {}}
        if not notification:
            payload["id"] = self._id
        _, body = self._post(payload)
        if notification:
            return None
        if isinstance(body, dict) and "error" in body:
            raise SystemExit(f"MCP error: {json.dumps(body['error'], ensure_ascii=False)}")
        return body.get("result") if isinstance(body, dict) else body

    def initialize(self) -> dict[str, Any]:
        result = self.rpc(
            "initialize",
            {
                "protocolVersion": "2025-03-26",
                "capabilities": {},
                "clientInfo": {"name": "nanocam-smoke", "version": "1.0"},
            },
        )
        self.rpc("notifications/initialized", notification=True)
        return result

    def list_tools(self) -> list[dict[str, Any]]:
        return self.rpc("tools/list").get("tools", [])

    def call_tool(self, name: str, arguments: dict[str, Any] | None = None) -> tuple[bool, Any]:
        result = self.rpc("tools/call", {"name": name, "arguments": arguments or {}})
        structured = result.get("structuredContent")
        if structured is None:
            text = "".join(item.get("text", "") for item in result.get("content", []) if item.get("type") == "text")
            try:
                structured = json.loads(text)
            except json.JSONDecodeError:
                structured = {"text": text}
        return bool(result.get("isError")), structured


def main() -> int:
    parser = argparse.ArgumentParser(description="Call NanoCam MCP bridge (127.0.0.1:8787/mcp)")
    parser.add_argument("--url", default="http://127.0.0.1:8787/mcp", help="MCP endpoint URL")
    parser.add_argument("--token", default="", help="Agent Token from NanoCam Settings → Agent 接入 (or NANOCAM_TOKEN env)")
    parser.add_argument("--list", action="store_true", help="Only print tool names")
    parser.add_argument("--tool", default="app.state", help="Tool name to call (default app.state)")
    parser.add_argument("--args", default="{}", help="JSON object for tool arguments")
    parser.add_argument("--args-file", default="", help="Read tool arguments JSON from a UTF-8 file")
    parser.add_argument("--raw", action="store_true", help="Print compact JSON instead of pretty JSON")
    args = parser.parse_args()

    token = args.token or __import__("os").environ.get("NANOCAM_TOKEN", "")
    if not token:
        parser.error("--token (or NANOCAM_TOKEN) is required; copy it from NanoCam Settings → Agent 接入（MCP）")

    if args.args_file:
        tool_args = json.loads(Path(args.args_file).read_text(encoding="utf-8"))
    else:
        tool_args = json.loads(args.args)
    if not isinstance(tool_args, dict):
        parser.error("tool arguments must be a JSON object")

    client = McpClient(args.url, token)
    init = client.initialize()
    server = init.get("serverInfo", {})
    tools = client.list_tools()
    print(f"connected: {server.get('name')} {server.get('version')} | protocol {init.get('protocolVersion')} | {len(tools)} tools", file=sys.stderr)
    if args.list:
        for tool in tools:
            print(f"{tool.get('name')}: {tool.get('title', '')}")
        return 0

    is_error, structured = client.call_tool(args.tool, tool_args)
    print(json.dumps(structured, ensure_ascii=False, indent=None if args.raw else 2))
    return 1 if is_error else 0


if __name__ == "__main__":
    raise SystemExit(main())
