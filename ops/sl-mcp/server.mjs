#!/usr/bin/env node
/**
 * sl-mcp —— 把 SnowLuma（「sl」，本机 QQ 机器人）的 OneBot HTTP API 包成一个 MCP stdio 服务。
 *
 * SnowLuma 本身不提供 MCP 端点，这里做一层薄适配：JSON-RPC over stdio，
 * 每个请求转发成一次 OneBot action 调用。
 *
 * 环境变量：
 *   SL_DIR           SnowLuma 安装目录（默认 ~/SnowLuma）
 *   SL_CONFIG        直接指定 onebot_*.json 路径（可选）
 *   SL_API_URL       覆盖 API 地址（默认取配置文件里的 httpServers[0]）
 *   SL_TOKEN         覆盖 access token（默认取配置文件）
 *   SL_DEFAULT_USER  私聊工具省略 user_id 时的默认 QQ（可选）
 *   SL_TIMEOUT_MS    HTTP 超时（默认 120000，文件上传需要时间）
 *
 * 注意：stdout 只能输出 MCP 协议帧，日志一律走 stderr。
 */

import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import crypto from "node:crypto";

const SERVER_NAME = "sl";
const SERVER_VERSION = "0.1.0";
const DEFAULT_TIMEOUT_MS = 120_000;

const log = (...args) => process.stderr.write(`[sl-mcp] ${args.join(" ")}\n`);

function loadApiConfig() {
  const envUrl = process.env.SL_API_URL?.trim();
  const envToken = process.env.SL_TOKEN?.trim() ?? "";
  if (envUrl) {
    return { baseUrl: envUrl.replace(/\/+$/, ""), token: envToken };
  }

  const dir = process.env.SL_DIR?.trim() || path.join(os.homedir(), "SnowLuma");
  const explicit = process.env.SL_CONFIG?.trim();
  let configPath = explicit;
  if (!configPath) {
    const configDir = path.join(dir, "config");
    const candidates = fs.existsSync(configDir)
      ? fs
          .readdirSync(configDir)
          .filter((name) => /^onebot_.*\.json$/.test(name))
          .sort()
      : [];
    if (candidates.length > 0) configPath = path.join(configDir, candidates[0]);
  }
  if (!configPath || !fs.existsSync(configPath)) {
    throw new Error(`找不到 SnowLuma 的 onebot 配置（SL_DIR=${dir}）`);
  }

  let raw;
  try {
    raw = JSON.parse(fs.readFileSync(configPath, "utf8"));
  } catch (err) {
    throw new Error(`SnowLuma 配置不是合法 JSON：${configPath}（${err?.message ?? err}）`);
  }
  const server = raw?.networks?.httpServers?.[0];
  if (!server?.port) {
    throw new Error(`SnowLuma 配置里没有启用的 httpServers：${configPath}`);
  }
  const host = server.host && server.host !== "0.0.0.0" ? server.host : "127.0.0.1";
  return {
    baseUrl: `http://${host}:${server.port}`,
    token: envToken || (server.accessToken ?? ""),
  };
}

async function oneBot(action, payload = {}) {
  const { baseUrl, token } = loadApiConfig();
  const controller = new AbortController();
  const timeout = Number.parseInt(process.env.SL_TIMEOUT_MS ?? "", 10) || DEFAULT_TIMEOUT_MS;
  const timer = setTimeout(() => controller.abort(), timeout);
  try {
    const res = await fetch(`${baseUrl}/${action}`, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        ...(token ? { authorization: `Bearer ${token}` } : {}),
      },
      body: JSON.stringify(payload),
      signal: controller.signal,
    });
    const text = await res.text();
    let body;
    try {
      body = JSON.parse(text);
    } catch {
      throw new Error(`${action} 返回非 JSON（HTTP ${res.status}）：${text.slice(0, 200)}`);
    }
    if (!res.ok || (body.retcode !== 0 && body.status !== "ok")) {
      throw new Error(`${action} 失败（HTTP ${res.status}）：${JSON.stringify(body).slice(0, 400)}`);
    }
    return body.data ?? body;
  } finally {
    clearTimeout(timer);
  }
}

function resolveUser(userId) {
  if (userId !== undefined && userId !== null && `${userId}`.trim() !== "") {
    return Number(userId);
  }
  const fallback = process.env.SL_DEFAULT_USER?.trim();
  if (!fallback) {
    throw new Error("缺少 user_id（且未设置 SL_DEFAULT_USER）");
  }
  return Number(fallback);
}

function toFileUri(filePath) {
  const abs = path.resolve(filePath);
  if (!fs.existsSync(abs)) throw new Error(`文件不存在：${abs}`);
  return { abs, uri: `file://${encodeURI(abs)}` };
}

async function uploadFile({ target, groupId, userId, filePath, name }) {
  const { abs, uri } = toFileUri(filePath);
  const displayName = (name && name.trim()) || path.basename(abs);
  const payload =
    target === "group"
      ? { group_id: Number(groupId), file: uri, name: displayName, upload_file: true }
      : { user_id: resolveUser(userId), file: uri, name: displayName, upload_file: true };
  const action = target === "group" ? "upload_group_file" : "upload_private_file";
  try {
    const data = await oneBot(action, payload);
    return {
      ok: true,
      action,
      name: displayName,
      sizeBytes: fs.statSync(abs).size,
      fileId: data?.file_id ?? null,
      raw: data,
    };
  } catch (err) {
    // 有些实现只接受裸路径，URI 形式失败时退回绝对路径再试一次。
    if (target === "private" && payload.user_id) {
      const retry = await oneBot(action, { ...payload, file: abs });
      return {
        ok: true,
        action,
        name: displayName,
        sizeBytes: fs.statSync(abs).size,
        fileId: retry?.file_id ?? null,
        raw: retry,
        note: "URI 形式失败，已用绝对路径重试成功",
      };
    }
    throw err;
  }
}

const TOOLS = [
  {
    name: "send_private_file",
    description:
      "通过 SnowLuma 把本机文件以私聊文件发送给一个 QQ 好友（默认发给 SL_DEFAULT_USER）。适合发送构建产物、日志、截图、APK。",
    inputSchema: {
      type: "object",
      properties: {
        file_path: { type: "string", description: "本机绝对路径（或相对当前工作目录的路径）" },
        name: { type: "string", description: "对方看到的文件名，默认取 basename" },
        user_id: { type: "string", description: "目标 QQ 号；省略时用 SL_DEFAULT_USER" },
      },
      required: ["file_path"],
    },
  },
  {
    name: "send_group_file",
    description: "通过 SnowLuma 把本机文件上传并发送到指定 QQ 群。",
    inputSchema: {
      type: "object",
      properties: {
        group_id: { type: "string", description: "目标群号" },
        file_path: { type: "string", description: "本机绝对路径（或相对当前工作目录的路径）" },
        name: { type: "string", description: "群文件里的文件名，默认取 basename" },
      },
      required: ["group_id", "file_path"],
    },
  },
  {
    name: "send_private_message",
    description: "通过 SnowLuma 给一个 QQ 好友发送文本消息（默认发给 SL_DEFAULT_USER）。",
    inputSchema: {
      type: "object",
      properties: {
        message: { type: "string", description: "消息文本" },
        user_id: { type: "string", description: "目标 QQ 号；省略时用 SL_DEFAULT_USER" },
      },
      required: ["message"],
    },
  },
  {
    name: "send_group_message",
    description: "通过 SnowLuma 向指定 QQ 群发送文本消息。",
    inputSchema: {
      type: "object",
      properties: {
        group_id: { type: "string", description: "目标群号" },
        message: { type: "string", description: "消息文本" },
      },
      required: ["group_id", "message"],
    },
  },
  {
    name: "bot_info",
    description: "查询当前登录的机器人账号（QQ 号与昵称），可用于验证 SnowLuma 是否在线。",
    inputSchema: { type: "object", properties: {} },
  },
  {
    name: "list_friends",
    description: "列出机器人的 QQ 好友（用于查询可用 user_id）。",
    inputSchema: { type: "object", properties: {} },
  },
  {
    name: "list_groups",
    description: "列出机器人加入的 QQ 群（用于查询可用 group_id）。",
    inputSchema: { type: "object", properties: {} },
  },
];

async function callTool(name, args = {}) {
  switch (name) {
    case "send_private_file": {
      const result = await uploadFile({
        target: "private",
        userId: args.user_id,
        filePath: String(args.file_path ?? ""),
        name: args.name,
      });
      return { summary: `已发送 ${result.name}（${result.sizeBytes} 字节）到私聊`, data: result };
    }
    case "send_group_file": {
      const result = await uploadFile({
        target: "group",
        groupId: args.group_id,
        filePath: String(args.file_path ?? ""),
        name: args.name,
      });
      return { summary: `已发送 ${result.name}（${result.sizeBytes} 字节）到群 ${args.group_id}`, data: result };
    }
    case "send_private_message": {
      const userId = resolveUser(args.user_id);
      const data = await oneBot("send_private_msg", {
        user_id: userId,
        message: String(args.message ?? ""),
      });
      return { summary: `已发送文本到私聊 ${userId}`, data };
    }
    case "send_group_message": {
      const data = await oneBot("send_group_msg", {
        group_id: Number(args.group_id),
        message: String(args.message ?? ""),
      });
      return { summary: `已发送文本到群 ${args.group_id}`, data };
    }
    case "bot_info": {
      const data = await oneBot("get_login_info");
      return { summary: `机器人 ${data?.nickname ?? "?"}（${data?.user_id ?? "?"}）在线`, data };
    }
    case "list_friends": {
      const data = await oneBot("get_friend_list");
      const list = Array.isArray(data) ? data : (data?.data ?? []);
      return { summary: `共 ${list.length} 个好友`, data: list };
    }
    case "list_groups": {
      const data = await oneBot("get_group_list");
      const list = Array.isArray(data) ? data : (data?.data ?? []);
      return { summary: `共 ${list.length} 个群`, data: list };
    }
    default:
      throw new Error(`未知工具：${name}`);
  }
}

function writeMessage(message) {
  process.stdout.write(`${JSON.stringify(message)}\n`);
}

function reply(id, result) {
  writeMessage({ jsonrpc: "2.0", id, result });
}

function replyError(id, code, message) {
  writeMessage({ jsonrpc: "2.0", id, error: { code, message } });
}

async function handleRequest(msg) {
  const { id, method, params } = msg;
  const isNotification = id === undefined || id === null;

  switch (method) {
    case "initialize": {
      const requested = typeof params?.protocolVersion === "string" ? params.protocolVersion : "2024-11-05";
      reply(id, {
        protocolVersion: requested,
        capabilities: { tools: { listChanged: false } },
        serverInfo: { name: SERVER_NAME, version: SERVER_VERSION },
        instructions:
          "SnowLuma QQ 转发。send_private_file 默认发给 SL_DEFAULT_USER；文件路径为本机路径。",
      });
      return;
    }
    case "notifications/initialized":
    case "notifications/cancelled":
      return;
    case "ping":
      reply(id, {});
      return;
    case "tools/list":
      reply(id, { tools: TOOLS });
      return;
    case "tools/call": {
      const name = params?.name;
      const args = params?.arguments ?? {};
      try {
        const result = await callTool(name, args);
        reply(id, {
          content: [{ type: "text", text: JSON.stringify(result, null, 2) }],
          isError: false,
        });
      } catch (err) {
        log(`tool ${name} failed: ${err?.message ?? err}`);
        reply(id, {
          content: [{ type: "text", text: `失败：${err?.message ?? String(err)}` }],
          isError: true,
        });
      }
      return;
    }
    case "resources/list":
      reply(id, { resources: [] });
      return;
    case "resources/templates/list":
      reply(id, { resourceTemplates: [] });
      return;
    case "prompts/list":
      reply(id, { prompts: [] });
      return;
    default:
      if (isNotification) return;
      replyError(id, -32601, `不支持的方法：${method}`);
  }
}

let buffer = "";
let chain = Promise.resolve();

process.stdin.setEncoding("utf8");
process.stdin.on("data", (chunk) => {
  buffer += chunk;
  let index;
  while ((index = buffer.indexOf("\n")) !== -1) {
    const line = buffer.slice(0, index).trim();
    buffer = buffer.slice(index + 1);
    if (!line) continue;

    let msg;
    try {
      msg = JSON.parse(line);
    } catch {
      log("忽略无法解析的帧");
      continue;
    }
    if (msg === null || typeof msg !== "object") continue;

    // 串行处理，避免同一好友并发上传把文件顺序打乱。
    chain = chain
      .then(() => handleRequest(msg))
      .catch((err) => {
        log(`处理失败：${err?.stack ?? err}`);
        if (msg.id !== undefined && msg.id !== null) {
          replyError(msg.id, -32603, String(err?.message ?? err));
        }
      });
  }
});

process.stdin.on("end", () => {
  chain.finally(() => process.exit(0));
});

process.on("uncaughtException", (err) => {
  log(`uncaught: ${err?.stack ?? err}`);
});
process.on("unhandledRejection", (err) => {
  log(`unhandled: ${err?.stack ?? err}`);
});

void crypto; // 预留：后续需要给 token 做指纹时使用
