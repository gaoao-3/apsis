import crypto from "node:crypto";
import fs from "node:fs";
import http from "node:http";
import https from "node:https";
import path from "node:path";
import tls from "node:tls";
import type { KeyCodeDatabase } from "./db.ts";

export interface FcmServiceAccount {
  readonly project_id: string;
  readonly client_email: string;
  readonly private_key: string;
  readonly token_uri?: string;
}

export interface FcmPushPayload {
  readonly threadId: string;
  readonly kind: "completed" | "failed" | "needs-input" | "test";
  readonly title: string;
  readonly body: string;
  readonly sentAt?: string;
  readonly requestId?: string;
  readonly requestMethod?: string;
}

export interface FcmSendOptions {
  readonly onlyDeviceId?: string;
  readonly excludeDeviceIds?: ReadonlySet<string>;
}

export interface FcmStatusSnapshot {
  readonly configured: boolean;
  readonly projectId: string | null;
  readonly clientEmail: string | null;
  readonly serviceAccountPath: string;
  readonly registeredDevices: number;
  readonly lastSentAt: string | null;
  readonly lastError: string | null;
}

export interface FcmSendSummary {
  readonly ok: boolean;
  readonly attempted: number;
  readonly delivered: number;
  readonly pruned: number;
  readonly error: string | null;
}

export type FcmHttpRequester = (input: {
  readonly url: string;
  readonly method: "POST";
  readonly headers: Readonly<Record<string, string>>;
  readonly body: string;
  readonly timeoutMs?: number;
}) => Promise<{ readonly status: number; readonly body: string }>;

const GOOGLE_TOKEN_URI = "https://oauth2.googleapis.com/token";
const FCM_SCOPE = "https://www.googleapis.com/auth/firebase.messaging";

function base64Url(input: Buffer | string): string {
  const buf = typeof input === "string" ? Buffer.from(input, "utf8") : input;
  return buf.toString("base64").replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

/** 解析并校验 Firebase Service Account JSON。 */
export function parseFcmServiceAccount(rawJson: string): FcmServiceAccount {
  let parsed: unknown;
  try {
    parsed = JSON.parse(rawJson);
  } catch {
    throw new Error("服务账号内容不是合法 JSON");
  }
  if (!parsed || typeof parsed !== "object") {
    throw new Error("服务账号格式无效");
  }
  const obj = parsed as Record<string, unknown>;
  const projectId = typeof obj.project_id === "string" ? obj.project_id.trim() : "";
  const clientEmail = typeof obj.client_email === "string" ? obj.client_email.trim() : "";
  const privateKey = typeof obj.private_key === "string" ? obj.private_key.replace(/\\n/g, "\n").trim() : "";
  const tokenUri = typeof obj.token_uri === "string" && obj.token_uri.trim() ? obj.token_uri.trim() : GOOGLE_TOKEN_URI;

  if (!projectId) throw new Error("缺少 project_id 字段");
  if (!clientEmail || !clientEmail.includes("@")) throw new Error("缺少有效的 client_email 字段");
  if (!privateKey.includes("BEGIN PRIVATE KEY")) {
    throw new Error("缺少有效的 PEM private_key 字段");
  }
  // 校验私钥可被 Node crypto 解析
  try {
    crypto.createPrivateKey(privateKey);
  } catch {
    throw new Error("private_key 无法解析，请确认从 Firebase 控制台完整导出");
  }
  return {
    project_id: projectId,
    client_email: clientEmail,
    private_key: privateKey,
    token_uri: tokenUri,
  };
}

/** 构造 Google OAuth2 Service Account RS256 JWT assertion。 */
export function buildGoogleOAuthJwt(sa: FcmServiceAccount, nowSec = Math.floor(Date.now() / 1000)): string {
  const header = base64Url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claim = base64Url(
    JSON.stringify({
      iss: sa.client_email,
      scope: FCM_SCOPE,
      aud: sa.token_uri || GOOGLE_TOKEN_URI,
      iat: nowSec,
      exp: nowSec + 3600,
    }),
  );
  const signingInput = `${header}.${claim}`;
  const signer = crypto.createSign("RSA-SHA256");
  signer.update(signingInput);
  signer.end();
  const signature = base64Url(signer.sign(sa.private_key));
  return `${signingInput}.${signature}`;
}

function getProxyUrlForHttps(): string | null {
  const raw =
    process.env.HTTPS_PROXY ||
    process.env.https_proxy ||
    process.env.HTTP_PROXY ||
    process.env.http_proxy ||
    "";
  const trimmed = raw.trim();
  return trimmed.startsWith("http://") || trimmed.startsWith("https://") ? trimmed : null;
}

/**
 * 代理感知的轻量 HTTPS POST（自动支持 HTTP_PROXY / HTTPS_PROXY 的 CONNECT 隧道，
 * 避免国内宿主机直连 oauth2.googleapis.com / fcm.googleapis.com 超时）。
 */
export async function defaultFcmHttpPost(input: {
  readonly url: string;
  readonly method: "POST";
  readonly headers: Readonly<Record<string, string>>;
  readonly body: string;
  readonly timeoutMs?: number;
}): Promise<{ readonly status: number; readonly body: string }> {
  const target = new URL(input.url);
  const timeoutMs = input.timeoutMs ?? 15_000;
  const proxyRaw = getProxyUrlForHttps();
  const bodyBuf = Buffer.from(input.body, "utf8");
  const headers: Record<string, string> = {
    ...input.headers,
    "Content-Length": String(bodyBuf.byteLength),
  };

  if (proxyRaw && target.protocol === "https:") {
    const proxy = new URL(proxyRaw);
    return new Promise((resolve, reject) => {
      const targetPort = target.port ? Number(target.port) : 443;
      const proxyPort = proxy.port ? Number(proxy.port) : 80;
      const connectReq = http.request({
        host: proxy.hostname,
        port: proxyPort,
        method: "CONNECT",
        path: `${target.hostname}:${targetPort}`,
        timeout: timeoutMs,
      });
      connectReq.on("timeout", () => {
        connectReq.destroy(new Error("连接代理超时"));
      });
      connectReq.on("error", reject);
      connectReq.on("connect", (res, socket) => {
        if (res.statusCode !== 200) {
          socket.destroy();
          reject(new Error(`代理 CONNECT 失败 (${res.statusCode})`));
          return;
        }
        const req = https.request(
          {
            agent: false,
            createConnection: () => tls.connect({ socket, servername: target.hostname }),
            host: target.hostname,
            port: targetPort,
            path: `${target.pathname}${target.search}`,
            method: input.method,
            headers,
            timeout: timeoutMs,
          },
          (resp) => {
            const chunks: Buffer[] = [];
            resp.on("data", (c: Buffer) => chunks.push(c));
            resp.on("end", () => {
              resolve({
                status: resp.statusCode ?? 0,
                body: Buffer.concat(chunks).toString("utf8"),
              });
            });
          },
        );
        req.on("timeout", () => req.destroy(new Error("FCM 请求超时")));
        req.on("error", reject);
        req.write(bodyBuf);
        req.end();
      });
      connectReq.end();
    });
  }

  return new Promise((resolve, reject) => {
    const transport = target.protocol === "http:" ? http : https;
    const req = transport.request(
      {
        hostname: target.hostname,
        port: target.port ? Number(target.port) : target.protocol === "http:" ? 80 : 443,
        path: `${target.pathname}${target.search}`,
        method: input.method,
        headers,
        timeout: timeoutMs,
      },
      (resp) => {
        const chunks: Buffer[] = [];
        resp.on("data", (c: Buffer) => chunks.push(c));
        resp.on("end", () => {
          resolve({
            status: resp.statusCode ?? 0,
            body: Buffer.concat(chunks).toString("utf8"),
          });
        });
      },
    );
    req.on("timeout", () => req.destroy(new Error("FCM 请求超时")));
    req.on("error", reject);
    req.write(bodyBuf);
    req.end();
  });
}

function isUnregisteredFcmError(status: number, body: string): boolean {
  if (status === 404) return true;
  if (status === 400 || status === 410) {
    return body.includes("UNREGISTERED") || body.includes("registration-token-not-registered");
  }
  return false;
}

export class FcmPushService {
  private readonly db: KeyCodeDatabase;
  private readonly serviceAccountPath: string;
  private readonly requester: FcmHttpRequester;
  private serviceAccount: FcmServiceAccount | null = null;
  private cachedAccessToken: { readonly token: string; readonly expiresAtMs: number } | null = null;
  private lastSentAt: string | null = null;
  private lastError: string | null = null;

  constructor(options: {
    readonly db: KeyCodeDatabase;
    readonly dataDir: string;
    readonly serviceAccountPath?: string;
    readonly requester?: FcmHttpRequester;
  }) {
    this.db = options.db;
    this.serviceAccountPath =
      options.serviceAccountPath?.trim() ||
      process.env.APSIS_FCM_SERVICE_ACCOUNT?.trim() ||
      process.env.KEYCODE_FCM_SERVICE_ACCOUNT?.trim() ||
      path.join(options.dataDir, "fcm-service-account.json");
    this.requester = options.requester ?? defaultFcmHttpPost;
    this.reloadFromDisk();
  }

  reloadFromDisk(): boolean {
    this.cachedAccessToken = null;
    if (!fs.existsSync(this.serviceAccountPath)) {
      this.serviceAccount = null;
      return false;
    }
    try {
      const raw = fs.readFileSync(this.serviceAccountPath, "utf8");
      this.serviceAccount = parseFcmServiceAccount(raw);
      this.lastError = null;
      return true;
    } catch (err) {
      this.serviceAccount = null;
      this.lastError = err instanceof Error ? err.message : String(err);
      return false;
    }
  }

  saveServiceAccountJson(rawJson: string): FcmStatusSnapshot {
    const parsed = parseFcmServiceAccount(rawJson);
    fs.mkdirSync(path.dirname(this.serviceAccountPath), { recursive: true });
    fs.writeFileSync(this.serviceAccountPath, JSON.stringify(parsed, null, 2), { mode: 0o600 });
    this.serviceAccount = parsed;
    this.cachedAccessToken = null;
    this.lastError = null;
    return this.getStatus();
  }

  removeServiceAccount(): FcmStatusSnapshot {
    this.serviceAccount = null;
    this.cachedAccessToken = null;
    this.lastError = null;
    try {
      fs.rmSync(this.serviceAccountPath, { force: true });
    } catch {
      // ignore
    }
    return this.getStatus();
  }

  getStatus(): FcmStatusSnapshot {
    return {
      configured: this.serviceAccount !== null,
      projectId: this.serviceAccount?.project_id ?? null,
      clientEmail: this.serviceAccount?.client_email ?? null,
      serviceAccountPath: this.serviceAccountPath,
      registeredDevices: this.db.listPushTargets().length,
      lastSentAt: this.lastSentAt,
      lastError: this.lastError,
    };
  }

  private async getAccessToken(sa: FcmServiceAccount): Promise<string> {
    const nowMs = Date.now();
    if (this.cachedAccessToken && this.cachedAccessToken.expiresAtMs - 60_000 > nowMs) {
      return this.cachedAccessToken.token;
    }
    const assertion = buildGoogleOAuthJwt(sa, Math.floor(nowMs / 1000));
    const form = new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }).toString();

    const resp = await this.requester({
      url: sa.token_uri || GOOGLE_TOKEN_URI,
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: form,
      timeoutMs: 15_000,
    });
    if (resp.status < 200 || resp.status >= 300) {
      throw new Error(`Google OAuth 取令牌失败 (${resp.status}): ${resp.body.slice(0, 180)}`);
    }
    const parsed = JSON.parse(resp.body) as { access_token?: string; expires_in?: number };
    if (!parsed.access_token) {
      throw new Error("Google OAuth 返回中缺少 access_token");
    }
    const ttlSec = typeof parsed.expires_in === "number" && parsed.expires_in > 60 ? parsed.expires_in : 3600;
    this.cachedAccessToken = {
      token: parsed.access_token,
      expiresAtMs: nowMs + ttlSec * 1000,
    };
    return parsed.access_token;
  }

  async sendToDevices(
    payload: FcmPushPayload,
    onlyDeviceIdOrOptions?: string | FcmSendOptions,
  ): Promise<FcmSendSummary> {
    const opts: FcmSendOptions =
      typeof onlyDeviceIdOrOptions === "string"
        ? { onlyDeviceId: onlyDeviceIdOrOptions }
        : (onlyDeviceIdOrOptions ?? {});
    const sa = this.serviceAccount;
    if (!sa) {
      return {
        ok: false,
        attempted: 0,
        delivered: 0,
        pruned: 0,
        error: "宿主机尚未配置 Firebase 服务账号 JSON",
      };
    }

    const allTargets = this.db
      .listPushTargets()
      .filter((t) => (!opts.onlyDeviceId || t.deviceId === opts.onlyDeviceId));
    const targets = allTargets.filter((t) => !opts.excludeDeviceIds?.has(t.deviceId));

    if (targets.length === 0) {
      if (allTargets.length > 0 && opts.excludeDeviceIds && opts.excludeDeviceIds.size > 0) {
        return {
          ok: true,
          attempted: 0,
          delivered: 0,
          pruned: 0,
          error: null,
        };
      }
      return {
        ok: false,
        attempted: 0,
        delivered: 0,
        pruned: 0,
        error: "尚无已注册 FCM 令牌的手机设备",
      };
    }

    let accessToken: string;
    try {
      accessToken = await this.getAccessToken(sa);
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      this.lastError = msg;
      return { ok: false, attempted: targets.length, delivered: 0, pruned: 0, error: msg };
    }

    const endpoint = `https://fcm.googleapis.com/v1/projects/${encodeURIComponent(sa.project_id)}/messages:send`;
    const sentAt = payload.sentAt || new Date().toISOString();
    const collapseKey = `apsis_${payload.kind}_${payload.threadId}`.replace(/[^a-zA-Z0-9_.-]/g, "_").slice(0, 64);
    let delivered = 0;
    let pruned = 0;
    let lastErr: string | null = null;

    for (const target of targets) {
      const dataPayload: Record<string, string> = {
        type: "thread.settled",
        threadId: payload.threadId,
        kind: payload.kind,
        title: payload.title.slice(0, 120),
        body: payload.body.slice(0, 500),
        sentAt,
      };
      if (payload.requestId) dataPayload.requestId = payload.requestId;
      if (payload.requestMethod) dataPayload.requestMethod = payload.requestMethod;

      const body = JSON.stringify({
        message: {
          token: target.fcmToken,
          android: {
            priority: "HIGH",
            ttl: "3600s",
            collapse_key: collapseKey,
          },
          data: dataPayload,
        },
      });
      try {
        const resp = await this.requester({
          url: endpoint,
          method: "POST",
          headers: {
            Authorization: `Bearer ${accessToken}`,
            "Content-Type": "application/json; charset=utf-8",
          },
          body,
          timeoutMs: 15_000,
        });
        if (resp.status >= 200 && resp.status < 300) {
          delivered += 1;
        } else if (isUnregisteredFcmError(resp.status, resp.body)) {
          this.db.clearDevicePushTokenByValue(target.fcmToken);
          pruned += 1;
          lastErr = "旧设备令牌已失效并自动清理";
        } else {
          lastErr = `FCM 返回 ${resp.status}: ${resp.body.slice(0, 180)}`;
        }
      } catch (err) {
        lastErr = err instanceof Error ? err.message : String(err);
      }
    }

    if (delivered > 0) {
      this.lastSentAt = new Date().toISOString();
      this.lastError = null;
    } else if (lastErr) {
      this.lastError = lastErr;
    }

    return {
      ok: delivered > 0,
      attempted: targets.length,
      delivered,
      pruned,
      error: delivered > 0 ? null : lastErr,
    };
  }
}
