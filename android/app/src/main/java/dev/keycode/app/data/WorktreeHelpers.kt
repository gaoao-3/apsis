package dev.keycode.app.data

data class WorktreeCreateOptions(
    val baseRef: String? = null,
    val startFromOrigin: Boolean? = true,
    val submodulePolicy: String = "inherit",
    val branchNamingStrategy: String = "static",
    val branchPrefix: String = "kc",
    val runSetupScript: Boolean = true,
    val carryUncommittedChanges: Boolean = false,
)

fun resolveWorktreeStartFromOrigin(policy: String): Boolean? =
    when (policy) {
        "origin" -> true
        "local" -> false
        "inherit" -> null
        else -> true
    }

fun formatWorktreeOriginPolicyLabel(policy: String, withDefaultPrefix: Boolean = false): String {
    val core = when (policy) {
        "origin" -> "远端优先"
        "local" -> "本地 HEAD"
        "inherit" -> "跟随仓库"
        else -> "远端优先"
    }
    return if (withDefaultPrefix) "默认（$core）" else core
}

fun formatWorktreeSubmodulePolicyLabel(policy: String): String =
    when (policy) {
        "inherit" -> "继承"
        "recursive" -> "递归"
        "top-level" -> "仅顶层"
        "skip" -> "跳过"
        else -> policy
    }

fun formatWorktreeBranchNamingLabel(strategy: String): String =
    when (strategy) {
        "semantic" -> "语义化"
        "custom" -> "无前缀"
        else -> "固定前缀"
    }

fun AppPreferences.toWorktreeCreateOptions(
    baseRef: String? = null,
    runSetupScript: Boolean = true,
    carryUncommittedChanges: Boolean = false,
): WorktreeCreateOptions =
    WorktreeCreateOptions(
        baseRef = baseRef?.trim()?.takeIf { it.isNotEmpty() },
        startFromOrigin = resolveWorktreeStartFromOrigin(worktreeStartFromOriginPolicy),
        submodulePolicy = worktreeSubmodulePolicy,
        branchNamingStrategy = worktreeBranchNamingStrategy,
        branchPrefix = worktreeBranchPrefix,
        runSetupScript = runSetupScript,
        carryUncommittedChanges = carryUncommittedChanges,
    )

private val FIX_BRANCH_RE = Regex("(fix|bug|error|crash|hotfix|修复|报错|崩溃|异常|问题|故障)")
private val REFACTOR_BRANCH_RE = Regex("(refactor|cleanup|clean up|rename|重构|整理|拆解)")
private val DOCS_BRANCH_RE = Regex("(doc|docs|readme|comment|文档|说明|注释)")
private val TEST_BRANCH_RE = Regex("(test|spec|junit|单测|测试)")
private val PERF_BRANCH_RE = Regex("(perf|performance|lag|fps|卡顿|性能|提速)")
private val CHORE_BRANCH_RE = Regex("(chore|bump|release|deps|upgrade|发版|依赖|升级|配置)")
private val ASCII_TOKEN_RE = Regex("[a-z0-9]+")
private val UNSAFE_GIT_CHARS_RE = Regex("[\\s~^:?*\\[\\\\\\x00-\\x1f\\x7f]+")

fun inferSemanticBranchPrefix(hint: String): String {
    val text = hint.lowercase()
    return when {
        FIX_BRANCH_RE.containsMatchIn(text) -> "fix/"
        REFACTOR_BRANCH_RE.containsMatchIn(text) -> "refactor/"
        DOCS_BRANCH_RE.containsMatchIn(text) -> "docs/"
        TEST_BRANCH_RE.containsMatchIn(text) -> "test/"
        PERF_BRANCH_RE.containsMatchIn(text) -> "perf/"
        CHORE_BRANCH_RE.containsMatchIn(text) -> "chore/"
        else -> "feat/"
    }
}

private fun sanitizeGitRefSegment(raw: String): String =
    raw
        .replace(UNSAFE_GIT_CHARS_RE, "-")
        .replace(Regex("\\.{2,}"), "-")
        .replace("@{", "-")
        .replace(Regex("/{2,}"), "/")
        .trim('-', '/', '.')

fun suggestWorktreeBranchName(
    hint: String,
    strategy: String,
    prefix: String,
    fallbackSuffix: String = "auto",
): String {
    val trimmedHint = hint.trim()
    val tokens = ASCII_TOKEN_RE.findAll(trimmedHint.lowercase()).map { it.value }.toList()
    val asciiSlug = tokens.joinToString("-").take(28).trim('-')
    val cleanSuffix =
        fallbackSuffix
            .trim()
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "")
            .take(8)
            .ifEmpty { "auto" }

    val slug =
        when {
            asciiSlug.isEmpty() -> "wt-$cleanSuffix"
            asciiSlug.length < 4 -> "$asciiSlug-$cleanSuffix"
            else -> asciiSlug
        }

    val branch =
        when (strategy.trim().lowercase()) {
            "semantic" -> "${inferSemanticBranchPrefix(trimmedHint)}$slug"
            "custom" -> slug
            else -> {
                val cleanPrefix = sanitizeGitRefSegment(prefix)
                if (cleanPrefix.isNotEmpty()) "$cleanPrefix/$slug" else slug
            }
        }

    return sanitizeGitRefSegment(branch)
        .take(80)
        .trimEnd('-', '/', '.')
        .ifEmpty { "wt-$cleanSuffix" }
}

fun formatWorktreeFolderName(path: String): String {
    val trimmed = path.trim().trimEnd('/', '\\')
    if (trimmed.isEmpty()) return path
    val lastSep = maxOf(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'))
    return if (lastSep >= 0 && lastSep < trimmed.lastIndex) {
        trimmed.substring(lastSep + 1)
    } else {
        trimmed
    }
}

fun abbreviateWorktreePath(path: String, maxChars: Int = 44): String {
    val normalized = path.trim().replace('\\', '/').trimEnd('/')
    if (normalized.length <= maxChars) return normalized
    val segments = normalized.split('/').filter { it.isNotEmpty() }
    if (segments.size <= 2) return normalized
    val tail2 = "…/${segments[segments.size - 2]}/${segments.last()}"
    if (tail2.length <= maxChars) return tail2
    return "…/${segments.last()}"
}

fun summarizeWorktreeMetaFeedback(meta: WorktreeOperationMeta?): String? {
    if (meta == null) return null
    val parts =
        buildList {
            if (meta.transferredChanges) {
                add("已转移未提交改动")
            }
            if (meta.startedFromOrigin && meta.resolvedBaseRef.isNotBlank()) {
                add("基于 ${meta.resolvedBaseRef}")
            }
            if (meta.submodulesStatus == "failed") {
                add("子模块初始化失败")
            } else if (meta.submodulesStatus == "initialized") {
                add("子模块已就绪")
            }
            val script = meta.setupScript
            if (script != null && script.ran) {
                add(if (script.ok) "初始化脚本已执行" else "初始化脚本执行失败")
            }
        }
    return if (parts.isEmpty()) null else parts.joinToString(" · ")
}
