// Cloudflare Worker "rave-upload": принимает картинку и кладёт её в Timeweb S3.
// Авторизация: Firebase ID-токен (Authorization: Bearer ...), проверка RS256 через WebCrypto.
// Имя файла = SHA-256 содержимого, поэтому одинаковые стикеры хранятся один раз.
//
// Secrets:   S3_ACCESS_KEY, S3_SECRET_KEY
// Variables: S3_ENDPOINT = https://s3.twcstorage.ru
//            S3_REGION   = ru-1
//            S3_BUCKET   = rave-media-2026
//            FIREBASE_PROJECT_ID = raving88   (необязательно, по умолчанию raving88)

const enc = new TextEncoder();
const dec = new TextDecoder();
const EXT = {
  "image/jpeg": ".jpg",
  "image/png": ".png",
  "image/gif": ".gif",
  "image/webp": ".webp",
};
const MAX_BYTES = 400 * 1024;
const CACHE = "public, max-age=31536000, immutable";
const DEFAULT_PROJECT = "raving88";
const JWKS_URL =
  "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";

// ---------- лимит загрузок на пользователя (в пределах изолята) ----------
const RATE_WINDOW_MS = 60 * 1000;
const RATE_MAX = 30;
const hits = new Map();

function rateOk(uid) {
  const now = Date.now();
  const arr = (hits.get(uid) || []).filter((t) => now - t < RATE_WINDOW_MS);
  if (arr.length >= RATE_MAX) {
    hits.set(uid, arr);
    return false;
  }
  arr.push(now);
  hits.set(uid, arr);
  if (hits.size > 5000) hits.clear();
  return true;
}

// ---------- проверка Firebase ID-токена ----------
let jwksCache = null;
let jwksExp = 0;

async function getJwks(force) {
  const now = Date.now();
  if (!force && jwksCache && now < jwksExp) return jwksCache;
  const r = await fetch(JWKS_URL);
  if (!r.ok) throw new Error("jwks");
  const j = await r.json();
  jwksCache = j.keys || [];
  jwksExp = now + 60 * 60 * 1000;
  return jwksCache;
}

function b64u(s) {
  s = s.replace(/-/g, "+").replace(/_/g, "/");
  while (s.length % 4) s += "=";
  const bin = atob(s);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

async function verifyToken(token, projectId) {
  const parts = token.split(".");
  if (parts.length !== 3) return null;

  let header, payload;
  try {
    header = JSON.parse(dec.decode(b64u(parts[0])));
    payload = JSON.parse(dec.decode(b64u(parts[1])));
  } catch (e) {
    return null;
  }
  if (header.alg !== "RS256" || !header.kid) return null;

  let keys = await getJwks(false);
  let jwk = keys.find((k) => k.kid === header.kid);
  if (!jwk) {
    keys = await getJwks(true);
    jwk = keys.find((k) => k.kid === header.kid);
  }
  if (!jwk) return null;

  const key = await crypto.subtle.importKey(
    "jwk",
    jwk,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["verify"]
  );
  const ok = await crypto.subtle.verify(
    "RSASSA-PKCS1-v1_5",
    key,
    b64u(parts[2]),
    enc.encode(parts[0] + "." + parts[1])
  );
  if (!ok) return null;

  const now = Math.floor(Date.now() / 1000);
  if (typeof payload.exp !== "number" || payload.exp <= now) return null;
  if (typeof payload.iat !== "number" || payload.iat > now + 60) return null;
  if (payload.aud !== projectId) return null;
  if (payload.iss !== "https://securetoken.google.com/" + projectId) return null;
  if (typeof payload.sub !== "string" || payload.sub.length === 0) return null;

  return payload.sub;
}

// ---------- S3 ----------
const hex = (buf) =>
  [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");

const sha256 = (data) => crypto.subtle.digest("SHA-256", data);

async function hmac(keyBytes, data) {
  const k = await crypto.subtle.importKey(
    "raw", keyBytes, { name: "HMAC", hash: "SHA-256" }, false, ["sign"]
  );
  return crypto.subtle.sign("HMAC", k, typeof data === "string" ? enc.encode(data) : data);
}

async function putS3(env, key, body, contentType) {
  const host = new URL(env.S3_ENDPOINT).host;
  const region = env.S3_REGION;
  const amzDate = new Date().toISOString().replace(/[:-]|\.\d{3}/g, "");
  const date = amzDate.slice(0, 8);
  const payloadHash = hex(await sha256(body));
  const path = `/${env.S3_BUCKET}/${key}`;

  const signedHeaders = "cache-control;content-type;host;x-amz-content-sha256;x-amz-date";
  const canonical = [
    "PUT",
    path,
    "",
    `cache-control:${CACHE}\ncontent-type:${contentType}\nhost:${host}\nx-amz-content-sha256:${payloadHash}\nx-amz-date:${amzDate}\n`,
    signedHeaders,
    payloadHash,
  ].join("\n");

  const scope = `${date}/${region}/s3/aws4_request`;
  const stringToSign = [
    "AWS4-HMAC-SHA256",
    amzDate,
    scope,
    hex(await sha256(enc.encode(canonical))),
  ].join("\n");

  const kDate = await hmac(enc.encode("AWS4" + env.S3_SECRET_KEY), date);
  const kRegion = await hmac(kDate, region);
  const kService = await hmac(kRegion, "s3");
  const kSigning = await hmac(kService, "aws4_request");
  const signature = hex(await hmac(kSigning, stringToSign));

  return fetch(env.S3_ENDPOINT + path, {
    method: "PUT",
    headers: {
      "Cache-Control": CACHE,
      "Content-Type": contentType,
      "x-amz-content-sha256": payloadHash,
      "x-amz-date": amzDate,
      Authorization:
        `AWS4-HMAC-SHA256 Credential=${env.S3_ACCESS_KEY}/${scope}, ` +
        `SignedHeaders=${signedHeaders}, Signature=${signature}`,
    },
    body,
  });
}

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    if (req.method !== "PUT" || url.pathname !== "/upload")
      return new Response("not found", { status: 404 });

    // 1. Авторизация (до чтения тела)
    const auth = req.headers.get("Authorization") || "";
    if (!auth.startsWith("Bearer "))
      return new Response("unauthorized", { status: 401 });

    let uid = null;
    try {
      uid = await verifyToken(auth.slice(7).trim(), env.FIREBASE_PROJECT_ID || DEFAULT_PROJECT);
    } catch (e) {
      return new Response("auth unavailable", { status: 503 });
    }
    if (!uid) return new Response("unauthorized", { status: 401 });

    if (!rateOk(uid)) return new Response("too many requests", { status: 429 });

    // 2. Проверка типа и размера
    const ct = (req.headers.get("Content-Type") || "").toLowerCase();
    const ext = EXT[ct];
    if (!ext) return new Response("unsupported type", { status: 415 });

    const declared = parseInt(req.headers.get("Content-Length") || "0", 10);
    if (declared > MAX_BYTES) return new Response("bad size", { status: 413 });

    const buf = await req.arrayBuffer();
    if (buf.byteLength === 0 || buf.byteLength > MAX_BYTES)
      return new Response("bad size", { status: 413 });

    const key = hex(await sha256(buf)) + ext;
    const publicUrl = `${env.S3_ENDPOINT}/${env.S3_BUCKET}/${key}`;

    // Дедупликация: если файл уже лежит в бакете, повторно не грузим
    try {
      const head = await fetch(publicUrl, { method: "HEAD" });
      if (head.ok) return Response.json({ url: publicUrl, dedup: true });
    } catch (e) {}

    const r = await putS3(env, key, buf, ct);
    if (!r.ok) {
      const t = (await r.text()).slice(0, 300);
      return new Response("s3 error " + r.status + ": " + t, { status: 502 });
    }
    return Response.json({ url: publicUrl });
  },
};
