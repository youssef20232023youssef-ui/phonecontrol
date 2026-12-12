#!/usr/bin/env python3
"""Minimal MCP client to test the server: python3 tools/mcp_smoke_test.py https://xxx.trycloudflare.com/mcp/<token> [--shot]"""
import json, sys, urllib.request
url = sys.argv[1]
sid = None
def rpc(method, params=None, id_=1, notify=False):
    global sid
    body = {"jsonrpc": "2.0", "method": method}
    if params is not None: body["params"] = params
    if not notify: body["id"] = id_
    req = urllib.request.Request(url, json.dumps(body).encode(), {"Content-Type": "application/json", "Accept": "application/json, text/event-stream", **({"Mcp-Session-Id": sid} if sid else {})})
    with urllib.request.urlopen(req, timeout=120) as r:
        sid = r.headers.get("Mcp-Session-Id") or sid
        t = r.read().decode()
        return json.loads(t) if t else None
print(rpc("initialize", {"protocolVersion": "2025-06-18", "capabilities": {}, "clientInfo": {"name": "smoke-test", "version": "0"}}))
rpc("notifications/initialized", notify=True)
tools = rpc("tools/list", id_=2)["result"]["tools"]
print(len(tools), "tools:", ", ".join(t["name"] for t in tools))
print(rpc("tools/call", {"name": "get_device_info", "arguments": {}}, id_=3))
if "--shot" in sys.argv:
    r = rpc("tools/call", {"name": "take_screenshot", "arguments": {"max_width": 540}}, id_=4)
    print([c["type"] for c in r["result"]["content"]])
