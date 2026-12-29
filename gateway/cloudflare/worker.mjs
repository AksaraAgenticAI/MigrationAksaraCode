import stream, {readNativeBody} from "../netlify/functions/aksara-native-stream.mjs";
import main from "../netlify/functions/aksara-native-chat.js";
import installation from "../netlify/functions/aksara-installation.js";
import voice from "../netlify/functions/bilik-antara-live-token.js";
import upload from "../netlify/functions/aksara-large-upload.js";
import report from "../netlify/functions/aksara-report-issue.js";
import image from "../netlify/functions/lib/studio-image-handler.js";
import enhance from "../netlify/functions/lib/studio-enhance-handler.js";
import studioQuota from "../netlify/functions/lib/studio-quota.js";
import adapt from "../netlify/functions/lib/studio-request.js";

export {GatewayLedger} from "./ledger.mjs";

const STREAM_LIMIT_MS = 330_000;
const PREFIX = "/.netlify/functions/";
const CHAT_BODY_MAX = 5_400_000;
const json = (status, error) => Response.json({error}, {status, headers: {"Cache-Control": "no-store"}});

export default {
  async fetch(request, env, context) {
    const url = new URL(request.url);
    if (!env.ALLOWED_ORIGIN || url.origin !== env.ALLOWED_ORIGIN) return json(503, "Gateway origin is not configured.");
    const ip = request.headers.get("CF-Connecting-IP");
    // This entrypoint is an isolated preview. Only Cloudflare's ingress IP participates in admission.
    if (!env.AKSARA_PREVIEW_ALLOWED_IP || ip !== env.AKSARA_PREVIEW_ALLOWED_IP) return json(403, "Gateway preview access denied.");
    if (request.headers.has("Origin") && request.headers.get("Origin") !== env.ALLOWED_ORIGIN) {
      return json(403, "This origin is not allowed.");
    }
    if (!url.pathname.startsWith(PREFIX)) return json(404, "Gateway route not found.");
    const route = url.pathname.slice(PREFIX.length);
    const headers = new Headers(request.headers);
    for (const name of [...headers.keys()]) {
      if (name.startsWith("x-nf-")) headers.delete(name);
    }
    headers.set("x-nf-client-connection-ip", ip);
    const incoming = new Request(request, {headers});
    const gateway = {
      streamLimitMs: STREAM_LIMIT_MS,
      versionId: env.AKSARA_WORKER_VERSION?.id,
      ilmuLedger: store(env.GATEWAY_LEDGER, "ilmu")
    };
    const aiBinding = env.AKSARA_ENABLE_WORKERS_AI_BINDING === "true" ? env.AI : null;
    const edgeContext = {ip, gateway, waitUntil: context.waitUntil.bind(context)};
    switch (route) {
      case "aksara-native-stream":
        return stream(incoming, aiBinding, "", null, edgeContext);
      case "aksara-native-chat":
        return dispatch(incoming, main.handler, gateway, aiBinding);
      case "aksara-native-mcp":
        return dispatch(incoming, main.handlePinnedMcp, gateway, aiBinding);
      case "aksara-installation":
        return dispatch(incoming, installation.handler, gateway, aiBinding);
      case "bilik-antara-live-token":
        return dispatch(incoming, voice.handler, gateway, aiBinding);
      case "aksara-large-upload":
        return dispatch(incoming, upload.handler, gateway, aiBinding);
      case "aksara-report-issue":
        return adapt(incoming, edgeContext, report.handler, 12_000);
      case "studio-image":
        return studio(incoming, edgeContext, env, image, 1_250_000);
      case "studio-enhance":
        return studio(incoming, edgeContext, env, enhance);
      default:
        return json(404, "Gateway route not found.");
    }
  }
};

function studio(request, context, env, core, maxBytes) {
  const handler = core.createHandler({
    reserve: (event, cost, kind) => studioQuota.reserve(event, cost, kind, {
      store: store(env.GATEWAY_LEDGER, "studio")
    })
  });
  return adapt(request, context, handler, maxBytes);
}

async function dispatch(request, handler, gateway, aiBinding) {
  let body = "";
  if (request.method === "POST") {
    try {
      body = await readNativeBody(request, CHAT_BODY_MAX);
    } catch (error) {
      return json(error.status || 400, "Gateway could not read the request body.");
    }
  }
  const result = await handler({
    httpMethod: request.method,
    headers: Object.fromEntries(request.headers),
    body,
    signal: request.signal,
    gateway,
    aiBinding
  });
  return new Response(result.body || null, {status: result.statusCode, headers: result.headers});
}

function store(namespace, name) {
  const stub = namespace.get(namespace.idFromName(name));
  return {
    getWithMetadata: key => stub.read(key),
    setJSON: (key, data, condition) => stub.write(key, data, condition)
  };
}
