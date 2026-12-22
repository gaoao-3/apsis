package dev.keycode.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorktreeHelpersTest {

    @Test
    fun inferSemanticBranchPrefixMatchesEnglishAndChineseHints() {
        assertEquals("fix/", inferSemanticBranchPrefix("Fix login crash on Android"))
        assertEquals("fix/", inferSemanticBranchPrefix("修复语音识别崩溃问题"))
        assertEquals("refactor/", inferSemanticBranchPrefix("重构 worktree 目录管理"))
        assertEquals("docs/", inferSemanticBranchPrefix("Update README documentation"))
        assertEquals("test/", inferSemanticBranchPrefix("补充 JUnit 单元测试"))
        assertEquals("perf/", inferSemanticBranchPrefix("优化列表滚动卡顿性能"))
        assertEquals("chore/", inferSemanticBranchPrefix("发版依赖升级配置"))
        assertEquals("feat/", inferSemanticBranchPrefix("Add dark mode toggle"))
    }

    @Test
    fun suggestWorktreeBranchNameHandlesStaticSemanticCustomAndCjkFallback() {
        assertEquals(
            "kc/add-search",
            suggestWorktreeBranchName("add-search", "static", "kc", "a1b2"),
        )
        assertEquals(
            "kc/add-search",
            suggestWorktreeBranchName("Add Search", "static", "kc/", "a1b2"),
        )
        assertEquals(
            "add-search",
            suggestWorktreeBranchName("Add Search", "static", "", "a1b2"),
        )
        assertEquals(
            "fix/fix-login-token",
            suggestWorktreeBranchName("Fix login token", "semantic", "kc", "a1b2"),
        )
        assertEquals(
            "fix/login-bug",
            suggestWorktreeBranchName("login bug", "semantic", "kc", "a1b2"),
        )
        assertEquals(
            "refactor/wt-c9d0",
            suggestWorktreeBranchName("重构设置页", "semantic", "kc", "c9d0"),
        )
        assertEquals(
            "custom-branch-flow",
            suggestWorktreeBranchName("Custom branch flow", "custom", "kc/", "a1b2"),
        )
        assertEquals(
            "kc/ab-7f8e",
            suggestWorktreeBranchName("ab", "static", "kc", "7f8e"),
        )
        val sanitized = suggestWorktreeBranchName("bad..name@{test}", "static", "kc/../team")
        assertFalse(sanitized.contains(".."))
        assertFalse(sanitized.contains("@{"))
    }

    @Test
    fun formatWorktreeFolderNameHandlesPosixAndWindowsPaths() {
        assertEquals(
            "apsis-12345678",
            formatWorktreeFolderName("/home/user/.keycode/worktrees/apsis-12345678"),
        )
        assertEquals(
            "apsis-12345678",
            formatWorktreeFolderName("/home/user/.keycode/worktrees/apsis-12345678/"),
        )
        assertEquals(
            "apsis-12345678",
            formatWorktreeFolderName("C:\\Users\\dev\\.keycode\\worktrees\\apsis-12345678\\"),
        )
    }

    @Test
    fun abbreviateWorktreePathKeepsTrailingFolderSegments() {
        assertEquals(
            "/repo/short-wt",
            abbreviateWorktreePath("/repo/short-wt", maxChars = 44),
        )
        assertEquals(
            "…/worktrees/demo-repo-9095dc3d",
            abbreviateWorktreePath(
                "C:\\Users\\30942\\AppData\\Local\\Temp\\apsis-e2e-worktree\\keycode-home\\worktrees\\demo-repo-9095dc3d",
                maxChars = 44,
            ),
        )
        assertEquals(
            "…/very-long-worktree-folder-name",
            abbreviateWorktreePath(
                "/very/long/parent-directory-segment/very-long-worktree-folder-name",
                maxChars = 36,
            ),
        )
    }

    @Test
    fun appPreferencesToWorktreeCreateOptionsPreservesAllFields() {
        val prefs = AppPreferences(
            worktreeStartFromOriginPolicy = "local",
            worktreeSubmodulePolicy = "top-level",
            worktreeBranchNamingStrategy = "semantic",
            worktreeBranchPrefix = "dev/",
        )
        val opts = prefs.toWorktreeCreateOptions(
            baseRef = "  develop  ",
            runSetupScript = false,
            carryUncommittedChanges = true,
        )
        assertEquals("develop", opts.baseRef)
        assertEquals(false, opts.startFromOrigin)
        assertEquals("top-level", opts.submodulePolicy)
        assertEquals("semantic", opts.branchNamingStrategy)
        assertEquals("dev/", opts.branchPrefix)
        assertFalse(opts.runSetupScript)
        assertTrue(opts.carryUncommittedChanges)

        assertEquals(
            true,
            AppPreferences(worktreeStartFromOriginPolicy = "origin").toWorktreeCreateOptions().startFromOrigin,
        )
        assertNull(
            AppPreferences(worktreeStartFromOriginPolicy = "inherit").toWorktreeCreateOptions().startFromOrigin,
        )
        assertEquals("远端优先", formatWorktreeOriginPolicyLabel("origin"))
        assertEquals("默认（跟随仓库）", formatWorktreeOriginPolicyLabel("inherit", withDefaultPrefix = true))
        assertEquals("本地 HEAD", formatWorktreeOriginPolicyLabel("local"))
        assertEquals("仅顶层", formatWorktreeSubmodulePolicyLabel("top-level"))
        assertEquals("无前缀", formatWorktreeBranchNamingLabel("custom"))
        assertEquals("语义化", formatWorktreeBranchNamingLabel("semantic"))
        assertEquals("固定前缀", formatWorktreeBranchNamingLabel("static"))
    }

    @Test
    fun summarizeWorktreeMetaFeedbackFormatsConciseChineseSummary() {
        assertNull(summarizeWorktreeMetaFeedback(null))
        assertNull(
            summarizeWorktreeMetaFeedback(
                WorktreeOperationMeta(
                    startedFromOrigin = false,
                    resolvedBaseRef = "HEAD",
                    submodulesStatus = "not_needed",
                    transferredChanges = false,
                ),
            ),
        )

        val full = summarizeWorktreeMetaFeedback(
            WorktreeOperationMeta(
                startedFromOrigin = true,
                resolvedBaseRef = "origin/main",
                submodulesStatus = "initialized",
                setupScript = WorktreeSetupScriptResult(ran = true, ok = true, command = "pnpm install"),
                transferredChanges = true,
            ),
        )
        assertTrue(full!!.contains("已转移未提交改动"))
        assertTrue(full.contains("基于 origin/main"))
        assertTrue(full.contains("子模块已就绪"))
        assertTrue(full.contains("初始化脚本已执行"))

        val failed = summarizeWorktreeMetaFeedback(
            WorktreeOperationMeta(
                submodulesStatus = "failed",
                setupScript = WorktreeSetupScriptResult(ran = true, ok = false, command = "exit 1"),
            ),
        )
        assertTrue(failed!!.contains("子模块初始化失败"))
        assertTrue(failed.contains("初始化脚本执行失败"))
    }
}
