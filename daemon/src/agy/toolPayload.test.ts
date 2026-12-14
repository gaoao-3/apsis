import assert from "node:assert/strict";
import test from "node:test";

import {
  boundAgyToolText,
  extractAgyCommandLine,
  extractAgySecurityWarnings,
  extractAgyToolOutputText,
  sanitizeAgyToolPayload,
} from "./toolPayload.ts";

test("sanitizeAgyToolPayload 剥离 data:image、图片 blob、重复 formatted_output 并截断超长文本", () => {
  const raw = {
    type: "result",
    preview: "data:image/png;base64,AAAA1234",
    imageBlock: { type: "image", mimeType: "image/png", data: "BASE64DATA", alt: "ok" },
    combinedOutput: "build succeeded",
    formatted_output: "build succeeded",
    longLog: "x".repeat(200) + "TAIL_ERROR",
  };

  const cleaned = sanitizeAgyToolPayload(raw, { stringLimit: 40 }) as Record<string, unknown>;
  assert.equal(cleaned.preview, undefined);
  assert.deepEqual(cleaned.imageBlock, { type: "image", mimeType: "image/png", alt: "ok" });
  assert.equal(cleaned.combinedOutput, "build succeeded");
  assert.equal(cleaned.formatted_output, undefined);
  assert.match(String(cleaned.longLog), /\[输出过长已截断\]/);
  assert.match(String(cleaned.longLog), /TAIL_ERROR$/);

  // 尾部截断不得把 UTF-16 代理对（emoji）劈成孤立代理码元
  const emojiText = "prefix-" + "🚀".repeat(20);
  const safeCut = boundAgyToolText(emojiText, 11);
  assert.equal(Buffer.from(safeCut, "utf8").toString("utf8"), safeCut);
  assert.equal(safeCut.includes("\uFFFD"), false);
});

test("extractAgyCommandLine 与 extractAgyToolOutputText 归一化多种命名变体并附带非零退出码", () => {
  assert.equal(extractAgyCommandLine({ command_line: "npm test" }), "npm test");
  assert.equal(extractAgyCommandLine({}, { CommandLine: "git status" }), "git status");

  assert.equal(
    extractAgyToolOutputText({ combined_output: "FAIL src/a.test.ts", exit_code: 1 }),
    "FAIL src/a.test.ts\n[exitCode=1]",
  );
  assert.equal(
    extractAgyToolOutputText({ stdout: "ok", stderr: "", exitCode: 0 }),
    "ok",
  );
  assert.equal(extractAgyToolOutputText({ exitCode: 137 }), "[exitCode=137]");
});

test("extractAgySecurityWarnings 提取并去重 _meta['agy.security.warning']", () => {
  const warnings = extractAgySecurityWarnings([
    { optionId: "once", name: "Allow once", kind: "allow_once" },
    {
      optionId: "always",
      name: "Allow always",
      kind: "allow_always",
      _meta: {
        "agy.security.warning": {
          title: "Shell execution",
          message: "Will allow arbitrary shell commands in this workspace",
        },
      },
    },
    {
      optionId: "always-dup",
      name: "Allow always 2",
      kind: "allow_always",
      _meta: {
        "agy.security.warning": {
          message: "Will allow arbitrary shell commands in this workspace",
        },
      },
    },
  ]);

  assert.deepEqual(warnings, ["Will allow arbitrary shell commands in this workspace"]);
});
