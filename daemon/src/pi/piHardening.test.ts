import assert from "node:assert/strict";
import test from "node:test";

import { PiByteLineFramer } from "./PiRpcProcess.ts";
import { calibrateStreamSnapshot } from "./handlers/streaming.ts";
import {
  parsePiCompactCommand,
  sanitizePiOneShotError,
  withPiBuiltinSlashCommands,
} from "./modelCatalog.ts";
import {
  formatPiAutoRetryEndNotice,
  formatPiAutoRetryStartNotice,
  formatPiCompactionEndNotice,
  formatPiExtensionErrorNotice,
  formatPiNotifyMessage,
  normalizePiUiOptions,
  parsePiUiTimeoutMs,
} from "./handlers/interaction.ts";

test("PiByteLineFramer splits strictly on LF, preserves U+2028/U+2029, and strips trailing CR", () => {
  const framer = new PiByteLineFramer(1024);
  const first = framer.push(Buffer.from('{"a":"hi\u2028there"}\r', "utf8"));
  assert.deepEqual(first.lines, []);
  assert.deepEqual(first.droppedBytes, []);

  const second = framer.push(Buffer.from('\n\n{"b":"\u2029end"}\r\n', "utf8"));
  assert.deepEqual(second.droppedBytes, []);
  assert.deepEqual(second.lines, ['{"a":"hi\u2028there"}', '{"b":"\u2029end"}']);
});

test("PiByteLineFramer drops oversized records until LF and recovers cleanly", () => {
  const framer = new PiByteLineFramer(16);
  const p1 = framer.push(Buffer.from("0123456789abcdef"));
  assert.deepEqual(p1.lines, []);
  assert.deepEqual(p1.droppedBytes, []);

  const p2 = framer.push(Buffer.from("X")); // exceeds 16 bytes
  assert.deepEqual(p2.lines, []);
  assert.deepEqual(p2.droppedBytes, []);

  const p3 = framer.push(Buffer.from('YZ\n{"ok":true}\n'));
  assert.deepEqual(p3.droppedBytes, [19]);
  assert.deepEqual(p3.lines, ['{"ok":true}']);
});

test("formatPiNotifyMessage handles plain, titled, typed, empty, and oversized messages", () => {
  assert.equal(formatPiNotifyMessage({ method: "notify", message: "  Saved  " }), "Saved");
  assert.equal(
    formatPiNotifyMessage({ method: "notify", title: "Hook", message: "Done" }),
    "Hook：Done",
  );
  assert.equal(
    formatPiNotifyMessage({ method: "notify", notifyType: "error", message: "Boom" }),
    "⚠️ Boom",
  );
  assert.equal(
    formatPiNotifyMessage({ method: "notify", notifyType: "warning", message: "Heads up" }),
    "ℹ️ Heads up",
  );
  assert.equal(formatPiNotifyMessage({ method: "notify", message: "   " }), null);
  assert.equal(
    formatPiNotifyMessage({ method: "notify", message: "x".repeat(3_000) })?.length,
    2_000,
  );
});

test("formatPiCompactionEndNotice covers completed, aborted, and failed compactions", () => {
  assert.match(
    formatPiCompactionEndNotice({
      result: { tokensBefore: 12000, estimatedTokensAfter: 3000 },
    }) ?? "",
    /12,000.*3,000 tokens/,
  );
  assert.equal(
    formatPiCompactionEndNotice({ result: null, aborted: true }),
    "上下文压缩已取消",
  );
  assert.equal(
    formatPiCompactionEndNotice({ result: null, errorMessage: "Disk full" }),
    "⚠️ 上下文压缩失败：Disk full",
  );
});

test("auto retry and extension error formatters produce concise notices", () => {
  assert.equal(
    formatPiAutoRetryStartNotice({
      attempt: 1,
      maxAttempts: 3,
      delayMs: 2500,
      errorMessage: "429 Too Many Requests",
    }),
    "⏳ 请求异常，正在自动重试（第 1/3 次，2.5s 后）：429 Too Many Requests",
  );
  assert.deepEqual(formatPiAutoRetryEndNotice({ success: true, attempt: 2 }), {
    ok: true,
    text: "自动重试已恢复（第 2 次）",
    errorMessage: null,
  });
  assert.deepEqual(
    formatPiAutoRetryEndNotice({ success: false, attempt: 3, finalError: "Gateway timeout" }),
    {
      ok: false,
      text: "⚠️ 自动重试失败（共 3 次）：Gateway timeout",
      errorMessage: "Gateway timeout",
    },
  );
  assert.equal(
    formatPiExtensionErrorNotice({
      extensionPath: "/home/user/.pi/ext/my-hook.ts",
      error: "TypeError: boom",
    }),
    "⚠️ 扩展异常（my-hook.ts）：TypeError: boom",
  );
  assert.equal(formatPiExtensionErrorNotice({ extensionPath: "x.ts" }), null);
});

test("parsePiCompactCommand and withPiBuiltinSlashCommands handle /compact and custom instructions", () => {
  assert.deepEqual(parsePiCompactCommand("/compact"), {});
  assert.deepEqual(parsePiCompactCommand("  /compact   "), {});
  assert.deepEqual(parsePiCompactCommand("/compact keep API contract"), {
    customInstructions: "keep API contract",
  });
  assert.equal(parsePiCompactCommand("/compactor"), null);
  assert.equal(parsePiCompactCommand("please compact"), null);

  const merged = withPiBuiltinSlashCommands([
    { name: "git", description: "Git helper", source: "extension" },
    { name: "compact", description: "Old", source: "extension" },
  ]);
  assert.equal(merged[0]?.name, "compact");
  assert.equal(merged[0]?.source, "builtin");
  assert.equal(merged.length, 2);
});

test("calibrateStreamSnapshot replaces only the current assistant segment safely", () => {
  assert.equal(
    calibrateStreamSnapshot("step1\nhel", 6, "hello world", 0),
    "step1\nhello world",
  );
  // Multi-block contentIndex > 0 must not clobber block 0
  assert.equal(
    calibrateStreamSnapshot("block0", 0, "block1", 1),
    "block0",
  );
  // Empty snapshot must not wipe already streamed text
  assert.equal(
    calibrateStreamSnapshot("partial", 0, "", 0),
    "partial",
  );
});

test("normalizePiUiOptions and parsePiUiTimeoutMs handle Pi ask payloads safely", () => {
  assert.deepEqual(
    normalizePiUiOptions([
      "Yes",
      { label: "Skip tests", value: "skip" },
      { value: "fallback-val" },
      { bogus: true },
      "",
      42,
    ]),
    ["Yes", "Skip tests", "fallback-val", "42"],
  );
  assert.deepEqual(normalizePiUiOptions(null), []);

  assert.equal(parsePiUiTimeoutMs(undefined), null);
  assert.equal(parsePiUiTimeoutMs(0), null);
  assert.equal(parsePiUiTimeoutMs(-100), 0);
  assert.equal(parsePiUiTimeoutMs(30_000.8), 30_000);
});

test("sanitizePiOneShotError redacts raw provider error bodies and keeps HTTP status", () => {
  assert.equal(
    sanitizePiOneShotError("401 Unauthorized: invalid key sk-secret-123456"),
    "Pi 标题生成失败（HTTP 401）",
  );
  assert.equal(
    sanitizePiOneShotError("503 Service Unavailable"),
    "Pi 标题生成失败（HTTP 503）",
  );
  assert.equal(
    sanitizePiOneShotError("Authorization Bearer secret-token failed"),
    "Pi 标题生成失败：模型服务返回错误",
  );
  assert.equal(sanitizePiOneShotError(null), "Pi 标题生成失败：模型服务返回错误");
});
