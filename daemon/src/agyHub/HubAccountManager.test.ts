import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import type { HubConnectClient } from "./HubConnectClient.ts";
import { HubAccountManager, type HubAccountView } from "./HubAccountManager.ts";

const HOST_TOKEN_REL = path.join(".gemini", "jetski-standalone-oauth-token");
const HOST_SCOPE_REL = path.join(".config", "antigravity", "credential-user-scope");

interface FakeCall {
  readonly method: string;
  readonly payload: unknown;
}

class FakeHubClient {
  readonly calls: FakeCall[] = [];
  ensureHubRunningCalls = 0;
  invalidations = 0;
  suspendCount = 0;
  releaseCount = 0;
  activeSuspendDepth = 0;
  ensureSawSuspended = false;
  private readonly handlers = new Map<string, (payload: unknown) => unknown | Promise<unknown>>();

  on(method: string, handler: (payload: unknown) => unknown | Promise<unknown>): void {
    this.handlers.set(method, handler);
  }

  suspendAutoStart(): () => void {
    this.suspendCount += 1;
    this.activeSuspendDepth += 1;
    let released = false;
    return () => {
      if (released) return;
      released = true;
      this.releaseCount += 1;
      this.activeSuspendDepth = Math.max(0, this.activeSuspendDepth - 1);
    };
  }

  async unary<T = Record<string, unknown>>(method: string, payload: unknown = {}): Promise<T> {
    this.calls.push({ method, payload });
    const handler = this.handlers.get(method);
    if (!handler) {
      if (method === "HasAuthToken") return { hasToken: true } as T;
      return {} as T;
    }
    return (await handler(payload)) as T;
  }

  async ensureHubRunning(): Promise<void> {
    if (this.activeSuspendDepth > 0) this.ensureSawSuspended = true;
    this.ensureHubRunningCalls += 1;
  }

  invalidateConnection(): void {
    this.invalidations += 1;
  }
}

function makeTempEnv(t: { after: (fn: () => void) => void }): {
  root: string;
  hostHome: string;
  dataDir: string;
  client: FakeHubClient;
  tokenPath: string;
  scopePath: string;
} {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "hub-account-manager-test-"));
  const hostHome = path.join(root, "host");
  const dataDir = path.join(root, "data");
  fs.mkdirSync(hostHome, { recursive: true });
  fs.mkdirSync(dataDir, { recursive: true });
  t.after(() => fs.rmSync(root, { recursive: true, force: true }));
  return {
    root,
    hostHome,
    dataDir,
    client: new FakeHubClient(),
    tokenPath: path.join(hostHome, HOST_TOKEN_REL),
    scopePath: path.join(hostHome, HOST_SCOPE_REL),
  };
}

function writeHostCredentials(
  env: { tokenPath: string; scopePath: string },
  email: string,
  marker: string,
  hd?: string,
): void {
  fs.mkdirSync(path.dirname(env.tokenPath), { recursive: true });
  fs.writeFileSync(
    env.tokenPath,
    JSON.stringify({
      id_token_email: email,
      ...(hd ? { id_token_hd: hd } : {}),
      token: { access_token: `access-${marker}` },
    }),
    { mode: 0o600 },
  );
  fs.mkdirSync(path.dirname(env.scopePath), { recursive: true });
  fs.writeFileSync(env.scopePath, `scope-${marker}`, { mode: 0o600 });
}

function readHostMarker(env: { tokenPath: string }): string | null {
  try {
    const parsed = JSON.parse(fs.readFileSync(env.tokenPath, "utf8")) as {
      id_token_email?: string;
      token?: { access_token?: string };
    };
    if (!parsed.token?.access_token) return null;
    return parsed.token.access_token;
  } catch {
    return null;
  }
}

function newManager(
  env: ReturnType<typeof makeTempEnv>,
  onSwitched?: (account: HubAccountView) => void | Promise<void>,
): HubAccountManager {
  return new HubAccountManager({
    dataDir: env.dataDir,
    hostHome: env.hostHome,
    client: env.client as unknown as HubConnectClient,
    ...(onSwitched ? { onSwitched } : {}),
  });
}

async function waitFor(predicate: () => boolean, timeoutMs = 2000): Promise<void> {
  const deadline = Date.now() + timeoutMs;
  while (!predicate()) {
    if (Date.now() >= deadline) throw new Error("timed out waiting for condition");
    await new Promise((resolve) => setTimeout(resolve, 15));
  }
}

function deferred<T>(): {
  promise: Promise<T>;
  resolve: (value: T) => void;
  reject: (reason?: unknown) => void;
} {
  let resolve!: (value: T) => void;
  let reject!: (reason?: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

test("HubAccountManager bootstraps host credentials into the account pool", (t) => {
  const env = makeTempEnv(t);
  writeHostCredentials(env, "personal@gmail.com", "a");
  const mgr = newManager(env);

  const accounts = mgr.listAccounts();
  assert.equal(accounts.length, 1);
  assert.equal(accounts[0]?.email, "personal@gmail.com");
  assert.equal(accounts[0]?.accountType, "gmail");
  assert.equal(accounts[0]?.isActive, true);
  assert.equal(accounts[0]?.hasToken, true);

  const slotDir = path.join(env.dataDir, "hub-accounts", accounts[0]!.id);
  assert.equal(fs.readFileSync(path.join(slotDir, "jetski-standalone-oauth-token"), "utf8"), fs.readFileSync(env.tokenPath, "utf8"));
  assert.equal(fs.readFileSync(path.join(slotDir, "credential-user-scope"), "utf8"), fs.readFileSync(env.scopePath, "utf8"));
});

test("HubAccountManager switching preserves each slot and restarts hub with the target token", async (t) => {
  const env = makeTempEnv(t);
  writeHostCredentials(env, "personal@gmail.com", "a");
  const switched: string[] = [];
  const mgr = newManager(env, (account) => {
    switched.push(account.email);
  });

  // Simulate logging into a second account out-of-band, then capture it.
  writeHostCredentials(env, "work@company.com", "b", "company.com");
  mgr.bootstrapFromHost();
  assert.equal(mgr.listAccounts().length, 2);
  assert.equal(mgr.getActiveAccount()?.email, "work@company.com");

  const backToPersonal = await mgr.switchAccount("personal@gmail.com");
  assert.equal(backToPersonal.email, "personal@gmail.com");
  assert.equal(backToPersonal.isActive, true);
  assert.equal(readHostMarker(env), "access-a");
  assert.equal(fs.readFileSync(path.join(env.dataDir, "hub-accounts", backToPersonal.id, "jetski-standalone-oauth-token"), "utf8").includes("access-a"), true);
  assert.equal(fs.readFileSync(env.scopePath, "utf8"), "scope-a");
  assert.equal(mgr.getActiveAccount()?.email, "personal@gmail.com");

  const work = mgr.listAccounts().find((a) => a.email === "work@company.com");
  assert.ok(work);
  assert.equal(fs.readFileSync(path.join(env.dataDir, "hub-accounts", work.id, "jetski-standalone-oauth-token"), "utf8").includes("access-b"), true);

  const backToWork = await mgr.switchAccount(work.id);
  assert.equal(backToWork.email, "work@company.com");
  assert.equal(readHostMarker(env), "access-b");
  assert.equal(fs.readFileSync(env.scopePath, "utf8"), "scope-b");
  assert.deepEqual(switched, ["personal@gmail.com", "work@company.com"]);
});

test("HubAccountManager headless add-account login rejects overlapping attempts and cancel restores previous", async (t) => {
  const env = makeTempEnv(t);
  writeHostCredentials(env, "personal@gmail.com", "a");
  const mgr = newManager(env);

  const login = deferred<Record<string, unknown>>();
  env.client.on("AuthLogout", () => {
    fs.rmSync(env.tokenPath, { force: true });
    return {};
  });
  env.client.on("Login", () => login.promise);
  env.client.on("SwitchLoginToAuthCode", () => ({
    active: true,
    authUrl: "https://accounts.google.com/o/oauth2/auth?client_id=test",
  }));

  const pending = await mgr.startAddAccountLogin("Work");
  assert.equal(pending.active, true);
  assert.match(pending.authUrl, /^https:\/\/accounts\.google\.com/);
  assert.equal(pending.label, "Work");
  assert.equal(mgr.getPendingLogin()?.authUrl, pending.authUrl);

  await assert.rejects(() => mgr.startAddAccountLogin("Second"), /进行中/);

  const cancelled = await mgr.cancelAddAccountLogin();
  assert.equal(cancelled.restored?.email, "personal@gmail.com");
  assert.equal(readHostMarker(env), "access-a");
  assert.equal(mgr.getPendingLogin(), null);
  login.resolve({});
});

test("HubAccountManager submitAddAccountCode adds and activates the new account", async (t) => {
  const env = makeTempEnv(t);
  writeHostCredentials(env, "personal@gmail.com", "a");
  const switched: string[] = [];
  const mgr = newManager(env, (account) => {
    switched.push(account.email);
  });

  const login = deferred<Record<string, unknown>>();
  env.client.on("AuthLogout", () => {
    fs.rmSync(env.tokenPath, { force: true });
    return {};
  });
  env.client.on("Login", () => login.promise);
  env.client.on("SwitchLoginToAuthCode", () => ({
    active: true,
    authUrl: "https://accounts.google.com/o/oauth2/auth?client_id=test",
  }));
  env.client.on("SubmitLoginAuthCode", (payload) => {
    assert.deepEqual(payload, { code: "4/0A-test-code" });
    writeHostCredentials(env, "work@company.com", "b", "company.com");
    login.resolve({});
    return { accepted: true };
  });

  const pending = await mgr.startAddAccountLogin("Work");
  assert.ok(pending.authUrl);
  const added = await mgr.submitAddAccountCode("https://localhost/?code=4%2F0A-test-code");
  assert.equal(added.email, "work@company.com");
  assert.equal(added.label, "Work");
  assert.equal(added.accountType, "workspace");
  assert.equal(added.isActive, true);
  assert.equal(mgr.getPendingLogin(), null);
  assert.equal(mgr.getActiveAccount()?.email, "work@company.com");
  assert.equal(mgr.listAccounts().length, 2);
  assert.equal(readHostMarker(env), "access-b");
  assert.equal(switched[0], "work@company.com");

  const methods = env.client.calls.map((c) => c.method);
  assert.ok(methods.indexOf("AuthLogout") >= 0);
  assert.ok(methods.includes("SwitchLoginToAuthCode"));
  assert.ok(methods.includes("SubmitLoginAuthCode"));
});

test("HubAccountManager automatically restores the previous account when background Login fails", async (t) => {
  const env = makeTempEnv(t);
  writeHostCredentials(env, "personal@gmail.com", "a");
  const mgr = newManager(env);

  const login = deferred<Record<string, unknown>>();
  env.client.on("AuthLogout", () => {
    fs.rmSync(env.tokenPath, { force: true });
    return {};
  });
  env.client.on("Login", () => login.promise);
  env.client.on("SwitchLoginToAuthCode", () => ({
    active: true,
    authUrl: "https://accounts.google.com/o/oauth2/auth?client_id=test",
  }));

  await mgr.startAddAccountLogin("Broken");
  assert.equal(readHostMarker(env), null);
  login.reject(new Error("login rpc failed"));

  await waitFor(() => mgr.getPendingLogin() === null && readHostMarker(env) === "access-a");
  assert.equal(mgr.getActiveAccount()?.email, "personal@gmail.com");
  assert.equal(fs.readFileSync(env.scopePath, "utf8"), "scope-a");
  assert.ok(env.client.calls.some((c) => c.method === "CancelLogin"));
});

test("HubAccountManager label/remove operations respect the op lock and protect active account", async (t) => {
  const env = makeTempEnv(t);
  writeHostCredentials(env, "personal@gmail.com", "a");
  const mgr = newManager(env);

  writeHostCredentials(env, "work@company.com", "b", "company.com");
  mgr.bootstrapFromHost();
  const [personal, work] = mgr.listAccounts();
  assert.equal(personal?.email, "personal@gmail.com");
  assert.equal(work?.email, "work@company.com");

  const labelled = await mgr.updateAccountLabel("personal@gmail.com", "Personal");
  assert.equal(labelled.label, "Personal");
  assert.equal(mgr.listAccounts().find((a) => a.email === "personal@gmail.com")?.label, "Personal");

  await assert.rejects(() => mgr.removeAccount("work@company.com"), /不能删除当前/);
  const removed = await mgr.removeAccount("personal@gmail.com");
  assert.equal(removed.removed.email, "personal@gmail.com");
  assert.equal(mgr.listAccounts().length, 1);
  assert.equal(fs.existsSync(path.join(env.dataDir, "hub-accounts", personal!.id)), false);

  const noopCancel = await mgr.cancelAddAccountLogin();
  assert.equal(noopCancel.restored, null);
  assert.equal(env.client.calls.length, 0);
});

test("HubAccountManager suspends autoStart during account switch and releases before restart", async (t) => {
  const env = makeTempEnv(t);
  writeHostCredentials(env, "personal@gmail.com", "a");
  const mgr = newManager(env);
  writeHostCredentials(env, "work@company.com", "b", "company.com");
  mgr.bootstrapFromHost();

  // Stale descriptor pointing to a dead PID should be cleaned up cleanly
  const descDir = path.join(env.hostHome, ".gemini", "antigravity-cli", "daemon");
  const descPath = path.join(descDir, "hub_4400.json");
  fs.mkdirSync(descDir, { recursive: true });
  fs.writeFileSync(descPath, JSON.stringify({ pid: 99999999, httpPort: 4400, csrfToken: "stale" }));

  const switched = await mgr.switchAccount("personal@gmail.com");
  assert.equal(switched.email, "personal@gmail.com");
  assert.equal(env.client.suspendCount, 1);
  assert.equal(env.client.releaseCount, 1);
  assert.equal(env.client.activeSuspendDepth, 0);
  assert.equal(env.client.ensureSawSuspended, false);
  assert.equal(fs.existsSync(descPath), false);
});
