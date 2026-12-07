"""Credential-free live MCP smoke check. Fixed public endpoints and read-only probes."""
import concurrent.futures
import json
import re
import socket
import urllib.request
import urllib.error
import urllib.parse
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "android-native/app/src/main/java/my/aksara/nativeapp/core/mcp/McpPublicCatalog.kt"
CATALOG = re.findall(r'Entry\("([^"]+)",\s*"([^"]+)",\s*"([^"]+)",\s*(?:null|"[^"]+"),\s*setOf\(([^)]*)\)\)', SOURCE.read_text())
PROTOCOL = "2025-11-25"
# Exa documents a direct IPv4 connection for keyless access. Keep normal DNS for other hosts.
_original_getaddrinfo = socket.getaddrinfo
def public_dns(host, port, family=0, type=0, proto=0, flags=0):
    if host == 'mcp.exa.ai':
        family = socket.AF_INET
    return _original_getaddrinfo(host, port, family, type, proto, flags)
socket.getaddrinfo = public_dns
SUPPORTED = {"2025-03-26", "2025-06-18", PROTOCOL}
PROBES = {
    "public-exa": ("web_search_exa", {"query":"Jetpack Compose Android documentation"}),
    "public-context7": ("resolve-library-id", {"libraryName":"Jetpack Compose", "query":"Android UI"}),
    "public-deepwiki": ("read_wiki_structure", {"repoName":"android/nowinandroid"}),
    "public-mslearn": ("microsoft_docs_search", {"query":"Azure Functions HTTP trigger"}),
    "public-openai-docs": ("search_openai_docs", {"query":"Responses API streaming"}),
    "public-aws-knowledge": ("aws___list_regions", {}),
    "public-huggingface": ("hub_repo_details", {"repo_ids":["intfloat/multilingual-e5-small"],"repo_type":"model"}),
    "public-cloudflare-docs": ("search_cloudflare_documentation", {"query":"Workers fetch API"}),
}

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None

def smoke(row):
    server_id, name, url, names = row
    allowed = set(re.findall(r'"([^"]+)"', names))
    report = {"server": name, "endpoint": url, "status": "failed", "stage":"initialize"}
    session = None
    protocol = PROTOCOL
    opener = urllib.request.build_opener(NoRedirect())
    def rpc(method, params=None, ident=None):
        nonlocal session
        body = {"jsonrpc":"2.0", "method":method}
        if params is not None:
            body["params"] = params
        if ident is not None:
            body["id"] = ident
        headers = {"Content-Type":"application/json", "Accept":"application/json, text/event-stream",
                   "MCP-Protocol-Version":protocol}
        if session:
            headers["Mcp-Session-Id"] = session
        req = urllib.request.Request(url, data=json.dumps(body).encode(), headers=headers, method="POST")
        with opener.open(req, timeout=18) as resp:
            session = resp.headers.get("Mcp-Session-Id", session)
            if ident is None and resp.status in (202,204):
                return {}
            if "text/event-stream" in resp.headers.get("Content-Type",""):
                data, total = [], 0
                for line in resp:
                    total += len(line)
                    if total > 1_000_000:
                        raise ValueError("response exceeds limit")
                    line = line.decode("utf-8").rstrip("\r\n")
                    if line.startswith("data:"):
                        data.append(line[5:].lstrip(" "))
                    elif not line and data:
                        event = json.loads("\n".join(data))
                        data = []
                        if event.get("id") == ident:
                            return event
                raise ValueError("matching SSE response not received")
            raw = resp.read(1_000_001)
            if len(raw) > 1_000_000:
                raise ValueError("response exceeds limit")
            return json.loads(raw) if raw else {}
    def result(method, params, ident):
        reply = rpc(method, params, ident)
        if reply.get("id") != ident or not isinstance(reply.get("result"),dict):
            raise ValueError("invalid RPC result")
        return reply["result"]
    try:
        init = result("initialize", {"protocolVersion":protocol,"capabilities":{},"clientInfo":{"name":"Aksara public QA","version":"1"}}, 1)
        protocol = init["protocolVersion"]
        if protocol not in SUPPORTED:
            raise ValueError("unsupported protocol")
        report["protocol"] = protocol
        rpc("notifications/initialized")
        report["stage"] = "discovery"
        tools, cursor, ident = [], None, 2
        for _ in range(16):
            page = result("tools/list", {"cursor":cursor} if cursor else {}, ident)
            ident += 1
            tools.extend(page.get("tools",[]))
            cursor = page.get("nextCursor")
            if not cursor:
                break
        found = {t["name"]:t for t in tools if t.get("name") in allowed}
        report["advertised_tools"] = sorted(t.get("name","") for t in tools)
        report["allowed_discovered"] = sorted(found)
        if not found:
            raise ValueError("no allowed tools discovered")
        report["stage"] = "execution"
        tool, args = PROBES[server_id]
        if server_id == "public-cloudflare-docs" and tool not in found and "docs" in found:
            tool = "docs"
        if tool not in found:
            raise ValueError("smoke tool unavailable")
        schema = found[tool].get("inputSchema",{})
        report["smoke_tool"] = tool
        report["schema"] = schema if server_id == "public-huggingface" else {"required": schema.get("required", [])}
        if server_id == "public-huggingface":
            args = {key:value for key,value in args.items() if key in schema.get("properties",{})}
        required = set(schema.get("required",[]))
        if not required <= args.keys():
            report["missing_required"] = sorted(required-args.keys())
            raise ValueError("smoke arguments need schema update")
        response = result("tools/call", {"name":tool,"arguments":args}, ident)
        if response.get("isError") or not (response.get("content") or response.get("structuredContent")):
            raise ValueError("tool returned error or empty content")
        report["status"] = "passed"
    except urllib.error.HTTPError as e:
        report["error"] = "HTTP " + str(e.code)
        report["authentication_challenge"] = bool(e.headers.get("WWW-Authenticate"))
        report["upstream_access_denied"] = e.code in (401,403)
        if e.code in (401,403) and server_id in ("public-exa","public-cloudflare-docs"):
            origin = urllib.parse.urlsplit(url)
            metadata_url = urllib.parse.urlunsplit((origin.scheme,origin.netloc,"/.well-known/oauth-protected-resource" + origin.path,"",""))
            try:
                with opener.open(urllib.request.Request(metadata_url, headers={"Accept":"application/json"}),timeout=10) as meta:
                    raw = meta.read(262145)
                    if len(raw) > 262144:
                        raise ValueError("metadata exceeds limit")
                    document = json.loads(raw)
                    report["oauth_metadata_available"] = bool(document.get("authorization_servers"))
                    report["oauth_resource"] = document.get("resource")
            except urllib.error.HTTPError as metadata_error:
                report["oauth_metadata_status"] = metadata_error.code
            except Exception:
                report["oauth_metadata_available"] = False
    except Exception as e:
        report["error"] = str(e)[:180]
    return report

def main():
    assert len(CATALOG) == 8 and set(PROBES) == {row[0] for row in CATALOG}
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
        reports = list(pool.map(smoke, CATALOG))
    print(json.dumps(reports, indent=2))
    Path("mcp-live-probe.json").write_text(json.dumps(reports,indent=2))
    # Known external access denials are diagnostic warnings, not Android regressions.
    # Keep the raw failed status in the JSON report. All other failures remain fatal.
    blocked_endpoints = {"https://mcp.exa.ai/mcp", "https://docs.mcp.cloudflare.com/mcp"}
    def known_access_denial(report):
        return (report["endpoint"] in blocked_endpoints
                and report["stage"] == "initialize"
                and report.get("error") == "HTTP 403"
                and report.get("oauth_metadata_status") == 403
                and report.get("authentication_challenge") is False)
    for report in reports:
        if known_access_denial(report):
            print(f'::warning title=MCP provider access denied::{report["server"]}: initialize and OAuth metadata returned HTTP 403; runtime execution remains unverified.')
    passed = sum(r["status"] == "passed" for r in reports)
    blocked = sum(known_access_denial(r) for r in reports)
    failed = len(reports) - passed - blocked
    summary = f"MCP live: {passed}/{len(reports)} passed, {blocked} known external access denials, {failed} unexpected failures."
    print(summary)
    import os
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as out:
            out.write(summary + "\n\n")
            for report in reports:
                status = "BLOCKED (HTTP 403; not verified)" if known_access_denial(report) else report["status"].upper()
                out.write(f'- {report["server"]}: {status}\n')
    return 1 if failed else 0

if __name__ == "__main__":
    raise SystemExit(main())
