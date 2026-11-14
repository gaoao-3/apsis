import crypto from "node:crypto";
import type { KeyCodeDatabase } from "./db.ts";

export function sha256(raw: string): string {
  return crypto.createHash("sha256").update(raw, "utf8").digest("hex");
}

export function generatePairingCode(): string {
  const bytes = crypto.randomBytes(9).toString("base64url").toUpperCase();
  return bytes.slice(0, 12);
}

export function generateAccessToken(): string {
  return `kc_${crypto.randomBytes(32).toString("hex")}`;
}

export function mintPairingToken(
  db: KeyCodeDatabase,
  label: string,
  ttlMinutes = 30,
): { readonly code: string; readonly expiresAt: string } {
  const code = generatePairingCode();
  const expiresAt = new Date(Date.now() + ttlMinutes * 60_000).toISOString();
  db.createPairingToken(sha256(code), label, expiresAt);
  return { code, expiresAt };
}

export function exchangePairingCode(
  db: KeyCodeDatabase,
  code: string,
  deviceLabel?: string,
): { readonly deviceId: string; readonly accessToken: string; readonly label: string } | null {
  const consumed = db.consumePairingToken(sha256(code.trim()));
  if (!consumed) return null;
  const deviceId = crypto.randomUUID();
  const accessToken = generateAccessToken();
  const finalLabel = deviceLabel?.trim() || consumed.label || "Android 设备";
  db.registerDevice(deviceId, finalLabel, sha256(accessToken));
  return { deviceId, accessToken, label: finalLabel };
}
