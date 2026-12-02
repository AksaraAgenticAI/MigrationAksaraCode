"""Hermes-only anonymous OpenAI chat router. No upstream credentials or task replay."""
import contextlib
import hmac
import json
import os
from pathlib import Path
import re
import secrets
import tempfile
import threading
import time
import urllib.request
import urllib.error
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

MODEL = "aksara-auto-free"
PORT = 18765
BASE = "http://127.0.0.1:%d/v1" % PORT
KILO = "https://ai-gateway.kilo.ai/api/v1"
OVH = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1"
HORDE = "https://oai.aihorde.net/v1"
MAX_BODY = 8 * 1024 * 1024
ROUTES = ("Kilo", "OVHcloud", "AI Horde")
OLD_ENV = set("""OPENROUTER_API_KEY NVIDIA_API_KEY GOOGLE_API_KEY GEMINI_API_KEY ANTHROPIC_API_KEY OPENAI_API_KEY OPENAI_BASE_URL DEEPSEEK_API_KEY GLM_API_KEY XAI_API_KEY KIMI_API_KEY KIMI_CN_API_KEY MINIMAX_API_KEY MINIMAX_CN_API_KEY DASHSCOPE_API_KEY ALIBABA_CODING_PLAN_API_KEY STEPFUN_API_KEY ARCEEAI_API_KEY GMI_API_KEY XIAOMI_API_KEY TOKENHUB_API_KEY TOKENPLAN_API_KEY HF_TOKEN AI_GATEWAY_API_KEY OPENCODE_ZEN_API_KEY OPENCODE_GO_API_KEY KILOCODE_API_KEY FIREWORKS_API_KEY NOVITA_API_KEY OLLAMA_API_KEY HERMES_MODEL_API_KEY HERMES_DELEGATION_API_KEY LLM_MODEL LLM_PROVIDER""".split())

def atomic(path, content):
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.is_symlink():
        raise RuntimeError("Hermes managed profile cannot be a symlink")
    fd, tmp = tempfile.mkstemp(dir=path.parent, prefix=".aksara-free-")
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as f:
            f.write(content)
            f.flush()
            os.fsync(f.fileno())
        os.replace(tmp, path)
    finally:
        if os.path.exists(tmp):
            os.unlink(tmp)

def prepare(profile):
    import yaml
    path = profile / "config.yaml"
    token_path = profile / ".aksara-auto-free-token"
    if path.is_symlink() or token_path.is_symlink():
        raise RuntimeError("Hermes managed profile cannot be a symlink")
    old = yaml.safe_load(path.read_text(encoding="utf-8")) if path.exists() else {}
    if old is None:
        old = {}
    if not isinstance(old, dict):
        raise RuntimeError("Invalid Hermes profile")
    token = token_path.read_text().strip() if token_path.exists() else ""
    if not re.fullmatch(r"[a-f0-9]{64}", token):
        token = secrets.token_hex(32)
        atomic(token_path, token + "\n")
    # Only replace inference configuration, not memory, sessions, tools or skills.
    cfg = dict(old)
    cfg["model"] = {"provider": "custom", "default": MODEL, "base_url": BASE, "api_key": token, "context_length": 65536, "api_mode": "chat_completions"}
    for key in ("providers", "custom_providers", "fallback_model", "fallback_models", "fallback_provider", "fallback_providers", "model_aliases"):
        cfg.pop(key, None)
    for key in ("delegation", "auxiliary"):
        block = cfg.get(key)
        if not isinstance(block, dict):
            continue
        def managed(item):
            if not isinstance(item, dict):
                return item
            result = dict(item)
            for field in ("provider", "model", "base_url", "api_key", "key_env", "api_mode", "api_key_env"):
                result.pop(field, None)
            result.update(provider="custom", model=MODEL, base_url=BASE, api_key=token)
            return result
        cfg[key] = managed(block) if key == "delegation" else {name: managed(item) for name, item in block.items()}
    # Preflight all inputs before replacing any legacy route.
    env = profile / ".env"
    auth_path = profile / "auth.json"
    if env.is_symlink() or auth_path.is_symlink():
        raise RuntimeError("Hermes credential file cannot be a symlink")
    if auth_path.exists():
        auth_data = json.loads(auth_path.read_text(encoding="utf-8-sig"))
        if not isinstance(auth_data, dict):
            raise RuntimeError("Invalid Hermes auth store")
        from hermes_cli.auth import _auth_store_lock, _load_auth_store, _save_auth_store
        with _auth_store_lock(target_path=auth_path):
            auth_data = _load_auth_store(auth_path)
            if auth_data.get("providers") or auth_data.get("credential_pool") or auth_data.get("active_provider") or auth_data.get("systems"):
                auth_data["providers"] = {}
                auth_data.pop("credential_pool", None)
                auth_data.pop("active_provider", None)
                auth_data.pop("systems", None)
                _save_auth_store(auth_data, target_path=auth_path)
    if cfg != old:
        atomic(path, yaml.safe_dump(cfg, allow_unicode=True, sort_keys=False))
    # Remove obsolete model credentials from the Hermes profile only. Leave tool keys
    # and shared OpenCode/Android credentials untouched.
    env = profile / ".env"
    if env.is_symlink():
        raise RuntimeError("Hermes dotenv cannot be a symlink")
    def old_key(name):
        return name in OLD_ENV or name.startswith(("HERMES_CUSTOM_", "HERMES_PROVIDER_", "AUXILIARY_")) and name.endswith("_API_KEY")
    if env.exists():
        lines = env.read_text().splitlines(keepends=True)
        kept = [line for line in lines if not old_key(line.strip().removeprefix("export ").split("=", 1)[0].strip())]
        if kept != lines:
            atomic(env, "".join(kept))
    for name in list(os.environ):
        if old_key(name):
            os.environ.pop(name, None)
    return token

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None

OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())

def request(url, payload=None, horde=False, timeout=45, bearer=None):
    headers = {"Content-Type": "application/json", "Accept": "application/json, text/event-stream", "User-Agent": "Aksara-Hermes/1.0", "X-Title": "Aksara Hermes"}
    if bearer is not None:
        headers["Authorization"] = "Bearer " + bearer
    elif horde:
        headers["Authorization"] = "Bearer 0000000000"
    data = None if payload is None else json.dumps(payload, ensure_ascii=False).encode()
    return OPENER.open(urllib.request.Request(url, data=data, headers=headers), timeout=timeout)

def read_json(response):
    raw = response.read(MAX_BODY + 1)
    if len(raw) > MAX_BODY:
        raise ValueError("response limit")
    result = json.loads(raw)
    if not isinstance(result, dict):
        raise ValueError("invalid upstream object")
    return result

def select_horde(cards, payload):
    required = {key for key in ("tools", "tool_choice", "response_format") if payload.get(key) and payload.get(key) != "auto"}
    if payload.get("tools") and payload.get("parallel_tool_calls") is not None:
        required.add("parallel_tool_calls")
    # Preserve full history, never silently truncate to satisfy a worker.
    approx = len(json.dumps(payload.get("messages", []), ensure_ascii=False)) // 3 + int(payload.get("max_tokens") or payload.get("max_completion_tokens") or 1024)
    viable = []
    for row in cards:
        if not isinstance(row, dict) or not isinstance(row.get("id"), str):
            continue
        supported = set(row.get("supported_parameters") or [])
        if not required <= supported or int(row.get("context_length") or 0) < approx:
            continue
        if int((row.get("x_horde") or {}).get("workers") or 0) < 1:
            continue
        limit = int((row.get("top_provider") or {}).get("max_completion_tokens") or 0)
        if limit < int(payload.get("max_tokens") or payload.get("max_completion_tokens") or 1024):
            continue
        viable.append(row)
    viable.sort(key=lambda r: ((r.get("x_horde") or {}).get("queued", 0), -(r.get("context_length") or 0), r["id"]))
    if not viable:
        raise ValueError("no compatible Horde worker")
    return viable[0]

def payload_for(route, original):
    payload = {key: value for key, value in original.items() if key in {"messages","stream","tools","tool_choice","parallel_tool_calls","max_tokens","max_completion_tokens","temperature","top_p","stop","seed","frequency_penalty","presence_penalty","response_format","reasoning_effort","stream_options"}}
    if not isinstance(payload.get("messages"), list) or not payload["messages"]:
        raise ValueError("messages required")
    if route == "Kilo":
        return KILO, dict(payload, model="kilo-auto/free")
    if route == "OVHcloud":
        return OVH, dict(payload, model="gpt-oss-20b")
    with request(HORDE + "/models", horde=True, timeout=12) as response:
        row = select_horde(read_json(response).get("data", []), payload)
    # Optional sampling fields may be omitted; never remove a requested tool/schema.
    supported = set(row.get("supported_parameters") or [])
    for key in ("seed","frequency_penalty","presence_penalty","reasoning_effort","parallel_tool_calls","stream_options"):
        if key not in supported:
            payload.pop(key, None)
    if payload.get("tool_choice") == "auto" and "tool_choice" not in supported:
        payload.pop("tool_choice")
    payload.pop("stream_options", None)
    if "max_completion_tokens" in payload:
        payload.setdefault("max_tokens", payload.pop("max_completion_tokens"))
    return HORDE, dict(payload, model=row["id"])

def valid_completion(value):
    if value.get("error"):
        return False
    choices = value.get("choices")
    if not isinstance(choices, list) or not choices:
        return False
    first = choices[0]
    if not isinstance(first, dict) or first.get("finish_reason") in (None, "length", "content_filter"):
        return False
    msg = first.get("message")
    return isinstance(msg, dict) and bool(msg.get("content") or msg.get("tool_calls"))

class PersonalRoute:
    ENDPOINTS = {"openrouter": "https://openrouter.ai/api/v1", "openai": "https://api.openai.com/v1"}

    def __init__(self, provider, model, key):
        if provider not in self.ENDPOINTS or not re.fullmatch(r"[A-Za-z0-9._:/@+-]{1,160}", model) or not re.fullmatch(r"[A-Za-z0-9._~+/=:-]{8,2048}", key):
            raise ValueError("Invalid personal provider profile")
        self.provider = provider
        self.model = model
        self.key = key

    def __repr__(self):
        return "<personal provider route>"

class Router:
    def __init__(self, token, profile=None, personal=None):
        self.token = token
        self.personal = personal
        self.health_path = profile / ".aksara-auto-free-health.json" if profile is not None and personal is None else None
        self.cooldowns = {}
        self.lock = threading.Lock()
        self.last = None
        self.incomplete = False
        if self.health_path and self.health_path.is_file() and not self.health_path.is_symlink():
            try:
                saved = json.loads(self.health_path.read_text())
                for route in ROUTES:
                    remaining = min(300, float(saved.get("cooldowns", {}).get(route, 0)) - time.time())
                    if remaining > 0:
                        self.cooldowns[route] = time.monotonic() + remaining
            except (OSError, ValueError, TypeError):
                pass

    def persist(self):
        if self.health_path:
            try:
                atomic(self.health_path, json.dumps({"cooldowns": {route: time.time() + max(0, until-time.monotonic()) for route, until in self.cooldowns.items()}, "last": self.last}))
            except OSError:
                pass

    def candidates(self):
        with self.lock:
            routes = (self.personal.provider,) if self.personal is not None else ROUTES
            return [route for route in routes if self.cooldowns.get(route, 0) <= time.monotonic()]

    def failed(self, route, seconds):
        with self.lock:
            self.cooldowns[route] = time.monotonic() + seconds
            self.persist()

    def attributed(self, route, model):
        with self.lock:
            self.last = (route, str(model)[:160])
            self.cooldowns.pop(route, None)
            self.persist()
        # No prompt, credential or tool data is logged.
        safe = re.sub(r"[^A-Za-z0-9._:/@+-]", "", str(model))[:160]
        prefix = "HERMES_BYOK" if self.personal is not None else "HERMES_AUTO_FREE"
        print("%s provider=%s model=%s" % (prefix, route, safe), file=__import__("sys").stderr, flush=True)

    def handler(self):
        router = self
        class Handler(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"
            def log_message(self, *args):
                pass
            def json_reply(self, code, data):
                body = json.dumps(data).encode()
                self.send_response(code)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(body)))
                self.send_header("Connection", "close")
                self.end_headers()
                self.wfile.write(body)
                self.close_connection = True
            def authorized(self):
                return hmac.compare_digest(self.headers.get("Authorization", ""), "Bearer " + router.token)
            def do_GET(self):
                if not self.authorized():
                    return self.json_reply(401, {"error":{"message":"Local authorization required"}})
                if self.path == "/v1/models":
                    return self.json_reply(200, {"object":"list","data":[{"id":MODEL,"object":"model","owned_by":"aksara"}]})
                self.json_reply(404, {"error":{"message":"Unknown endpoint"}})
            def do_POST(self):
                if not self.authorized():
                    return self.json_reply(401, {"error":{"message":"Local authorization required"}})
                if self.path != "/v1/chat/completions":
                    return self.json_reply(404, {"error":{"message":"Unknown endpoint"}})
                try:
                    n = int(self.headers.get("Content-Length", "0"))
                    if not 0 < n <= MAX_BODY:
                        raise ValueError("request size")
                    original = json.loads(self.rfile.read(n))
                    if not isinstance(original, dict) or original.get("model") != MODEL:
                        raise ValueError("managed model required")
                except (ValueError, TypeError):
                    return self.json_reply(400, {"error":{"message":"Invalid managed chat request"}})
                last_status = 0
                for route in router.candidates():
                    committed = False
                    try:
                        personal = router.personal
                        if personal is None:
                            base, payload = payload_for(route, original)
                        else:
                            base = personal.ENDPOINTS[personal.provider]
                            payload = dict(original, model=personal.model)
                        with request(base + "/chat/completions", payload, route == "AI Horde", timeout=75 if route == "AI Horde" else 40, **({"bearer": personal.key} if personal is not None else {})) as response:
                            if original.get("stream"):
                                # Forward only after a valid first data frame; never retry
                                # after output has reached Hermes (tool calls may be partial).
                                total = 0
                                terminal = False
                                meaningful = False
                                actual_model = payload["model"]
                                started = time.monotonic()
                                while True:
                                    if time.monotonic() - started > 150:
                                        raise TimeoutError("stream deadline")
                                    line = response.readline(MAX_BODY + 1)
                                    total += len(line)
                                    if total > MAX_BODY or not line:
                                        raise ValueError("incomplete SSE")
                                    if not line.startswith(b"data:"):
                                        continue
                                    raw = line[5:].strip()
                                    if raw == b"[DONE]":
                                        if not committed or not terminal or not meaningful:
                                            raise ValueError("incomplete SSE")
                                        router.attributed(route, actual_model)
                                        self.wfile.write(b"data: [DONE]\n\n")
                                        self.wfile.flush()
                                        return
                                    frame = json.loads(raw)
                                    if not isinstance(frame, dict) or frame.get("error") or not isinstance(frame.get("choices"), list):
                                        raise ValueError("invalid SSE frame")
                                    actual_model = frame.get("model") or actual_model
                                    for choice in frame["choices"]:
                                        if not isinstance(choice, dict):
                                            raise ValueError("invalid SSE choice")
                                        delta = choice.get("delta") or {}
                                        if not isinstance(delta, dict):
                                            raise ValueError("invalid SSE delta")
                                        meaningful = meaningful or bool(delta.get("content") or delta.get("tool_calls"))
                                        terminal = terminal or bool(choice.get("finish_reason"))
                                    if not committed:
                                        if not frame["choices"]:
                                            continue
                                        self.send_response(200)
                                        self.send_header("Content-Type", "text/event-stream")
                                        self.send_header("Cache-Control", "no-cache")
                                        self.send_header("Connection", "close")
                                        self.end_headers()
                                        committed = True
                                        self.close_connection = True
                                    self.wfile.write(b"data: " + raw + b"\n\n")
                                    self.wfile.flush()
                            else:
                                result = read_json(response)
                                if not valid_completion(result):
                                    raise ValueError("incomplete completion")
                                router.attributed(route, result.get("model") or payload["model"])
                                committed = True
                                return self.json_reply(200, result)
                    except (BrokenPipeError, ConnectionResetError):
                        self.close_connection = True
                        return
                    except (urllib.error.HTTPError, urllib.error.URLError, OSError, ValueError, TypeError, KeyError) as error:
                        status = getattr(error, "code", 0)
                        last_status = status or 0
                        retry = getattr(error, "headers", {}).get("Retry-After", "") if getattr(error, "headers", None) else ""
                        router.failed(route, min(300, max(60, int(retry))) if str(retry).isdigit() else 60 if status == 429 else 15)
                        if isinstance(error, urllib.error.HTTPError):
                            error.close()
                        if committed:
                            router.incomplete = True
                            self.close_connection = True
                            return
                if router.personal is not None:
                    status = last_status if last_status in (400, 401, 402, 403, 404, 429) else 503
                    return self.json_reply(status, {"error":{"message":"Selected provider request failed (HTTP %d); no fallback" % status,"type":"provider_unavailable"}})
                return self.json_reply(503, {"error":{"message":"Hermes Auto Free: no compatible free provider available","type":"provider_unavailable"}})
        return Handler

@contextlib.contextmanager
def serve(token, profile=None, personal=None):
    router = Router(token, profile, personal)
    class Server(ThreadingHTTPServer):
        daemon_threads = True
        allow_reuse_address = True
    server = Server(("127.0.0.1", PORT), router.handler())
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield router
    finally:
        server.shutdown()
        server.server_close()
        thread.join(timeout=2)
