import crypto from "node:crypto";
import { generateAccessToken, sha256 } from "../auth.ts";
import type { KeyCodeDatabase } from "../db.ts";

export type DeviceJoinRequestStatus = "pending" | "approved" | "denied" | "expired";

export interface DeviceJoinRequestPublic {
  readonly id: string;
  readonly deviceLabel: string;
  readonly clientPlatform: string;
  readonly remoteIp: string;
  readonly verificationCode: string;
  readonly status: DeviceJoinRequestStatus;
  readonly createdAt: string;
  readonly expiresAt: string;
  readonly decidedAt: string | null;
  readonly decidedByDeviceLabel: string | null;
}

export interface DeviceJoinPollResult {
  readonly status: DeviceJoinRequestStatus;
  readonly expiresAt?: string;
  readonly deviceId?: string;
  readonly label?: string;
  readonly accessToken?: string;
}

interface InternalJoinRecord {
  id: string;
  deviceLabel: string;
  clientPlatform: string;
  remoteIp: string;
  verificationCode: string;
  pollSecretHash: string;
  status: DeviceJoinRequestStatus;
  createdAt: string;
  expiresAtMs: number;
  expiresAt: string;
  decidedAt: string | null;
  decidedByDeviceLabel: string | null;
  /** Strictly transient one-time delivery slot; wiped immediately once polled. */
  issuedToken: {
    readonly deviceId: string;
    readonly label: string;
    readonly accessToken: string;
  } | null;
  delivered: boolean;
}

const DEFAULT_TTL_MS = 5 * 60 * 1000; // 5 minutes
const DECIDED_RETENTION_MS = 10 * 60 * 1000; // keep denied/approved metadata briefly for polling
const MAX_PENDING_REQUESTS = 8;
const MAX_PENDING_PER_IP = 2;

function timingSafeHexEqual(a: string, b: string): boolean {
  const bufA = Buffer.from(a, "utf8");
  const bufB = Buffer.from(b, "utf8");
  if (bufA.length !== bufB.length) return false;
  return crypto.timingSafeEqual(bufA, bufB);
}

function formatVerificationCode(): string {
  const num = crypto.randomInt(0, 1_000_000);
  const s = String(num).padStart(6, "0");
  return `${s.slice(0, 3)}-${s.slice(3)}`;
}

function toPublic(rec: InternalJoinRecord): DeviceJoinRequestPublic {
  return {
    id: rec.id,
    deviceLabel: rec.deviceLabel,
    clientPlatform: rec.clientPlatform,
    remoteIp: rec.remoteIp,
    verificationCode: rec.verificationCode,
    status: rec.status,
    createdAt: rec.createdAt,
    expiresAt: rec.expiresAt,
    decidedAt: rec.decidedAt,
    decidedByDeviceLabel: rec.decidedByDeviceLabel,
  };
}

/**
 * 受信任设备审批入网服务（Milestone 3）：
 * - 新设备无需复制配对码，直接发起入网请求并展示 6 位核验码；
 * - 已连接的手机/Web 收到实时 `device.join.updated` 推送后一键批准或拒绝；
 * - 采用 256-bit 私有 pollSecret（timingSafeEqual）+ 一次性令牌投递（领取后立即内存擦除）。
 */
export class DeviceJoinService {
  private readonly records = new Map<string, InternalJoinRecord>();
  private readonly ttlMs: number;
  private readonly maxPending: number;

  constructor(opts?: { readonly ttlMs?: number; readonly maxPending?: number }) {
    this.ttlMs = opts?.ttlMs ?? DEFAULT_TTL_MS;
    this.maxPending = opts?.maxPending ?? MAX_PENDING_REQUESTS;
  }

  createRequest(
    input: {
      readonly deviceLabel?: string;
      readonly clientPlatform?: string;
      readonly remoteIp?: string;
    },
    nowMs: number = Date.now(),
  ): { readonly request: DeviceJoinRequestPublic; readonly pollSecret: string } {
    this.prune(nowMs);
    const pendingCount = this.countPending(nowMs);
    if (pendingCount >= this.maxPending) {
      throw new Error("当前待审批设备请求过多，请先在已连接设备上处理后再试");
    }
    const remoteIp = (input.remoteIp ?? "").trim().slice(0, 64) || "unknown";
    if (remoteIp !== "unknown") {
      let sameIpPending = 0;
      for (const rec of this.records.values()) {
        if (rec.status === "pending" && rec.expiresAtMs > nowMs && rec.remoteIp === remoteIp) {
          sameIpPending += 1;
        }
      }
      if (sameIpPending >= MAX_PENDING_PER_IP) {
        throw new Error("当前 IP 待审批入网请求已达上限，请等待已发起请求审批或过期");
      }
    }

    const id = `djr_${crypto.randomBytes(8).toString("hex")}`;
    const pollSecret = crypto.randomBytes(32).toString("hex");
    const verificationCode = formatVerificationCode();
    const deviceLabel = (input.deviceLabel ?? "").trim().slice(0, 64) || "新设备";
    const clientPlatform = (input.clientPlatform ?? "").trim().slice(0, 80) || "Apsis Client";
    const expiresAtMs = nowMs + this.ttlMs;

    const record: InternalJoinRecord = {
      id,
      deviceLabel,
      clientPlatform,
      remoteIp,
      verificationCode,
      pollSecretHash: sha256(pollSecret),
      status: "pending",
      createdAt: new Date(nowMs).toISOString(),
      expiresAtMs,
      expiresAt: new Date(expiresAtMs).toISOString(),
      decidedAt: null,
      decidedByDeviceLabel: null,
      issuedToken: null,
      delivered: false,
    };
    this.records.set(id, record);
    return { request: toPublic(record), pollSecret };
  }

  listPending(nowMs: number = Date.now()): DeviceJoinRequestPublic[] {
    this.prune(nowMs);
    const out: InternalJoinRecord[] = [];
    for (const rec of this.records.values()) {
      if (rec.status === "pending" && rec.expiresAtMs > nowMs) {
        out.push(rec);
      }
    }
    out.sort((a, b) => Date.parse(b.createdAt) - Date.parse(a.createdAt));
    return out.map(toPublic);
  }

  approveRequest(
    db: KeyCodeDatabase,
    requestId: string,
    opts: {
      readonly approverLabel?: string | null;
      readonly overrideLabel?: string | null;
      readonly nowMs?: number;
    } = {},
  ): DeviceJoinRequestPublic {
    const nowMs = opts.nowMs ?? Date.now();
    this.prune(nowMs);
    const rec = this.records.get(requestId);
    if (!rec) {
      throw new Error("入网请求不存在或已过期");
    }
    if (rec.status !== "pending" || rec.expiresAtMs <= nowMs) {
      rec.status = rec.status === "pending" ? "expired" : rec.status;
      throw new Error("该入网请求已处理或已过期");
    }

    const deviceId = crypto.randomUUID();
    const accessToken = generateAccessToken();
    const finalLabel = opts.overrideLabel?.trim().slice(0, 64) || rec.deviceLabel;
    db.registerDevice(deviceId, finalLabel, sha256(accessToken));

    rec.deviceLabel = finalLabel;
    rec.status = "approved";
    rec.decidedAt = new Date(nowMs).toISOString();
    rec.decidedByDeviceLabel = opts.approverLabel?.trim() || "受信任设备";
    rec.issuedToken = { deviceId, label: finalLabel, accessToken };
    // Keep approved token pickup window tight (max 2 minutes from decision)
    rec.expiresAtMs = Math.min(rec.expiresAtMs, nowMs + 2 * 60 * 1000);
    rec.expiresAt = new Date(rec.expiresAtMs).toISOString();

    return toPublic(rec);
  }

  denyRequest(
    requestId: string,
    opts: { readonly approverLabel?: string | null; readonly nowMs?: number } = {},
  ): DeviceJoinRequestPublic {
    const nowMs = opts.nowMs ?? Date.now();
    this.prune(nowMs);
    const rec = this.records.get(requestId);
    if (!rec) {
      throw new Error("入网请求不存在或已过期");
    }
    if (rec.status !== "pending") {
      return toPublic(rec);
    }
    rec.status = "denied";
    rec.decidedAt = new Date(nowMs).toISOString();
    rec.decidedByDeviceLabel = opts.approverLabel?.trim() || "受信任设备";
    rec.issuedToken = null;
    return toPublic(rec);
  }

  pollRequest(
    requestId: string,
    pollSecret: string,
    nowMs: number = Date.now(),
  ): DeviceJoinPollResult | null {
    this.prune(nowMs);
    const rec = this.records.get(requestId);
    if (!rec) return null;
    if (!pollSecret || !timingSafeHexEqual(rec.pollSecretHash, sha256(pollSecret))) {
      return null;
    }

    if (rec.status === "pending") {
      if (rec.expiresAtMs <= nowMs) {
        rec.status = "expired";
        return { status: "expired" };
      }
      return { status: "pending", expiresAt: rec.expiresAt };
    }

    if (rec.status === "approved") {
      if (rec.delivered || !rec.issuedToken || rec.expiresAtMs <= nowMs) {
        rec.issuedToken = null;
        return { status: "expired" };
      }
      const tokenPayload = rec.issuedToken;
      rec.issuedToken = null;
      rec.delivered = true;
      return {
        status: "approved",
        deviceId: tokenPayload.deviceId,
        label: tokenPayload.label,
        accessToken: tokenPayload.accessToken,
      };
    }

    return { status: rec.status };
  }

  private countPending(nowMs: number): number {
    let count = 0;
    for (const rec of this.records.values()) {
      if (rec.status === "pending" && rec.expiresAtMs > nowMs) count += 1;
    }
    return count;
  }

  private prune(nowMs: number): void {
    for (const [id, rec] of this.records.entries()) {
      if (rec.status === "pending" && rec.expiresAtMs <= nowMs) {
        rec.status = "expired";
        rec.issuedToken = null;
      }
      if (rec.status === "approved" && rec.expiresAtMs <= nowMs) {
        rec.issuedToken = null;
      }
      const decidedMs = rec.decidedAt ? Date.parse(rec.decidedAt) : rec.expiresAtMs;
      if (rec.status !== "pending" && nowMs - decidedMs > DECIDED_RETENTION_MS) {
        this.records.delete(id);
      }
    }
  }
}
