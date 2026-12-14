import assert from "node:assert/strict";
import test from "node:test";

import {
  AGY_EDIT_DIFF_OMITTED,
  buildAgyEditPatch,
  isAgySnippetPatch,
} from "./editDiffLocator.ts";

const SAMPLE_FILE = [
  "line 1",
  "line 2",
  "function greet(name: string) {",
  "  return `hello ${name}`;",
  "}",
  "line 6",
  "line 7",
  "const answer = 42;",
  "export { greet, answer };",
].join("\n");

test("buildAgyEditPatch 根据原文件定位单 chunk 真实行号（兼容 snake_case）", () => {
  const patch = buildAgyEditPatch({
    path: "/repo/src/greet.ts",
    rawInput: {
      target_content: "  return `hello ${name}`;",
      replacement_content: "  return `hi ${name}!`;",
      start_line: 3,
      end_line: 5,
    },
    readPreEditFile: () => SAMPLE_FILE,
  });

  assert.equal(typeof patch, "string");
  assert.equal(isAgySnippetPatch(patch as string), false);
  assert.match(patch as string, /^--- \/repo\/src\/greet\.ts/m);
  assert.match(patch as string, /^@@ -4 \+4 @@$/m);
  assert.match(patch as string, /^-  return `hello \$\{name\}`;/m);
  assert.match(patch as string, /^\+  return `hi \$\{name\}!`:/m.source ? /^\+  return `hi \$\{name\}!`;/m : /^\+/m);
});

test("buildAgyEditPatch 多 chunk 编辑按原行号排序并正确累加新文件行偏移", () => {
  const patch = buildAgyEditPatch({
    path: "/repo/src/greet.ts",
    rawInput: {
      ReplacementChunks: [
        {
          TargetContent: "const answer = 42;",
          ReplacementContent: "const answer = 43;",
          StartLine: 7,
          EndLine: 9,
        },
        {
          TargetContent: "line 2",
          ReplacementContent: "line 2a\nline 2b",
          StartLine: 1,
          EndLine: 3,
        },
      ],
    },
    readPreEditFile: () => SAMPLE_FILE,
  });

  assert.equal(typeof patch, "string");
  const text = patch as string;
  assert.equal(isAgySnippetPatch(text), false);
  // 第一段在原文件第 2 行新增 1 行 -> +2,2
  assert.match(text, /@@ -2 \+2,2 @@/);
  // 第二段在原文件第 8 行，受前一段 +1 行偏移影响 -> 新文件第 9 行
  assert.match(text, /@@ -8 \+9 @@/);
});

test("buildAgyEditPatch 无法读原文件或重复匹配时安全退化为 snippet 标记", () => {
  const dupFile = "dup\nfoo\ndup\n";
  const patch = buildAgyEditPatch({
    path: "/repo/src/dup.ts",
    rawInput: {
      TargetContent: "dup",
      ReplacementContent: "unique",
    },
    readPreEditFile: () => dupFile,
  });

  assert.equal(typeof patch, "string");
  assert.equal(isAgySnippetPatch(patch as string), true);
  assert.match(patch as string, /snippet, line unknown/);
});

test("buildAgyEditPatch 遇到混排（一段定位、一段未定位）或尾换行不一致时省略预览", () => {
  const mixed = buildAgyEditPatch({
    path: "/repo/src/greet.ts",
    rawInput: {
      ReplacementChunks: [
        { TargetContent: "line 2", ReplacementContent: "LINE 2" },
        { TargetContent: "not-in-file", ReplacementContent: "replaced" },
      ],
    },
    readPreEditFile: () => SAMPLE_FILE,
  });
  assert.equal(mixed, AGY_EDIT_DIFF_OMITTED);

  const eolMismatch = buildAgyEditPatch({
    path: "/repo/src/greet.ts",
    rawInput: {
      TargetContent: "line 2\n",
      ReplacementContent: "LINE 2",
    },
    readPreEditFile: () => SAMPLE_FILE,
  });
  assert.equal(eolMismatch, AGY_EDIT_DIFF_OMITTED);
});
