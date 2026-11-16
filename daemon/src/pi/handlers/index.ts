import type { PiEventHandler } from "../runtime.ts";
import {
  handleAgentEnd,
  handleAgentSettled,
  handleAgentStart,
  handleThinkingLevelChanged,
} from "./agentLifecycle.ts";
import { handleCompactionEnd, handleCompactionStart, handleExtensionUiRequest } from "./interaction.ts";
import { handleMessageEnd } from "./messageEnd.ts";
import { handleMessageStart, handleMessageUpdate } from "./streaming.ts";
import { handleToolEnd, handleToolStart, handleToolUpdate } from "./tools.ts";

/**
 * pi 事件 → 处理器。键是 `ev.type`，未登记的事件会被静默忽略
 * （pi 会持续新增事件类型，忽略比崩溃更安全）。
 */
export const PI_EVENT_HANDLERS: Readonly<Record<string, PiEventHandler>> = {
  agent_start: handleAgentStart,
  agent_end: handleAgentEnd,
  agent_settled: handleAgentSettled,
  thinking_level_changed: handleThinkingLevelChanged,

  message_start: handleMessageStart,
  message_update: handleMessageUpdate,
  message_end: handleMessageEnd,

  tool_execution_start: handleToolStart,
  tool_execution_update: handleToolUpdate,
  tool_execution_end: handleToolEnd,

  extension_ui_request: handleExtensionUiRequest,
  compaction_start: handleCompactionStart,
  compaction_end: handleCompactionEnd,
};
