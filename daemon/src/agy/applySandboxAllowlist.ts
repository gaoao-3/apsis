/**
 * 把 `SANDBOX_READ_DOMAINS` / `SANDBOX_WRITE_DIRS` 这套沙盒规则写进宿主真实 HOME 的
 * 三层 grant 文件（CLI settings、全局 config、default-cli-project），
 * 让手动 `agy` 与 KeyCode 里跑的会话拥有一致的沙盒边界。
 *
 * 用法：`npm run agy:sandbox-allowlist`（改完白名单后跑一次；对运行中的 agy 进程无效，
 * 需要重起 agy 才会读到新规则）。
 */
import { ensureHostSandboxPermissions } from "./shadowHome.ts";

const added = ensureHostSandboxPermissions();
console.log(
  added > 0
    ? `agy 宿主沙盒白名单已更新：新增 ${added} 条规则（重起 agy 进程后生效）`
    : "agy 宿主沙盒白名单已是最新，无需改动",
);
