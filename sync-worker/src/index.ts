/**
 * REPULSE encrypted sync relay.
 *
 * Each device uploads one blob: its whole REPULSE data, encrypted on the device with a key that
 * never leaves your phones (shared by QR code). This Worker only stores and returns those blobs,
 * so it can't read your workouts.
 *
 *   PUT    /v1/g/{group}/d/{device}   store this device's blob (max 20 MB)
 *   GET    /v1/g/{group}              list devices: [{device, updatedAt, size}]
 *   GET    /v1/g/{group}/d/{device}   fetch one device's blob
 *   DELETE /v1/g/{group}/d/{device}   remove a device (unpair)
 *
 * Every request needs "Authorization: Bearer {token}". The token is derived from the key on the
 * device; the first upload to a group records its SHA-256, and later requests must match it.
 */
export interface Env {
  BLOBS: KVNamespace;
}

const GROUP = /^[0-9a-f]{32}$/;
const DEVICE = /^[0-9a-f]{16,64}$/;
const TOKEN = /^[0-9a-f]{64}$/;
const MAX_BYTES = 20 * 1024 * 1024;

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json", "cache-control": "no-store" } });
}

async function sha256(text: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

/** Constant-time comparison of two hex strings of the same length. */
function same(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

/** Checks the token; on a group's first upload, records it. */
async function authorize(env: Env, group: string, token: string | null, firstUseAllowed: boolean): Promise<Response | null> {
  if (!token || !TOKEN.test(token)) return json({ error: "missing or malformed token" }, 401);
  const hash = await sha256(token);
  const stored = await env.BLOBS.get(`auth:${group}`);
  if (stored === null) {
    if (!firstUseAllowed) return json({ error: "unknown group" }, 404);
    await env.BLOBS.put(`auth:${group}`, hash);
    return null;
  }
  return same(stored, hash) ? null : json({ error: "wrong token" }, 403);
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    const url = new URL(request.url);
    const parts = url.pathname.split("/").filter(Boolean);
    if (parts[0] !== "v1" || parts[1] !== "g" || !parts[2] || !GROUP.test(parts[2])) {
      return parts.length === 0 ? new Response("REPULSE sync relay\n") : json({ error: "not found" }, 404);
    }
    const group = parts[2];
    const device = parts[3] === "d" ? parts[4] : undefined;
    if (device !== undefined && !DEVICE.test(device)) return json({ error: "bad device id" }, 400);
    if (parts.length > (device ? 5 : 3)) return json({ error: "not found" }, 404);
    const token = request.headers.get("authorization")?.replace(/^Bearer\s+/i, "") ?? null;

    if (request.method === "PUT" && device) {
      const denied = await authorize(env, group, token, true);
      if (denied) return denied;
      const body = await request.arrayBuffer();
      if (body.byteLength === 0 || body.byteLength > MAX_BYTES) return json({ error: "blob must be 1 byte to 20 MB" }, 413);
      const updatedAt = Date.now();
      await env.BLOBS.put(`blob:${group}:${device}`, body, { metadata: { updatedAt, size: body.byteLength } });
      return json({ device, updatedAt, size: body.byteLength });
    }

    const denied = await authorize(env, group, token, false);
    if (denied) return denied;

    if (request.method === "GET" && !device) {
      const listed = await env.BLOBS.list<{ updatedAt: number; size: number }>({ prefix: `blob:${group}:` });
      const devices = listed.keys.map((k) => ({
        device: k.name.slice(`blob:${group}:`.length),
        updatedAt: k.metadata?.updatedAt ?? 0,
        size: k.metadata?.size ?? 0,
      }));
      return json({ devices });
    }
    if (request.method === "GET" && device) {
      const blob = await env.BLOBS.get(`blob:${group}:${device}`, "arrayBuffer");
      if (blob === null) return json({ error: "no such device" }, 404);
      return new Response(blob, { headers: { "content-type": "application/octet-stream", "cache-control": "no-store" } });
    }
    if (request.method === "DELETE" && device) {
      await env.BLOBS.delete(`blob:${group}:${device}`);
      const left = await env.BLOBS.list({ prefix: `blob:${group}:`, limit: 1 });
      if (left.keys.length === 0) await env.BLOBS.delete(`auth:${group}`);
      return json({ deleted: device });
    }
    return json({ error: "method not allowed" }, 405);
  },
};
