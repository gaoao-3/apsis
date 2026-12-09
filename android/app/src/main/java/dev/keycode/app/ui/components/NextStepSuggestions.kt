package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.R
import dev.keycode.app.data.ToolCallRecord
import androidx.compose.ui.text.font.FontFamily
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.theme.LocalKeyCodePalette

enum class NextStepIconKind {
    MODEL_HINT,
    TEST,
    GIT,
    CONFIRM,
    FOLLOW_UP,
}

data class NextStepSuggestion(
    val label: String,
    val prompt: String,
    val iconKind: NextStepIconKind,
    val isFromModel: Boolean = false,
)

/**
 * 下一步建议胶囊解析与智能回退引擎（参考 Kettu `<!--kettu-next: ...-->`）：
 * 1. 优先解析模型在回复末尾附带的 `<!--apsis-next: ...-->` 或 `<!--kettu-next: ...-->`（支持多行或 `|` 分隔，最多 3 条）
 * 2. 若历史会话或模型未显式输出标记，则根据本轮工具调用与回复尾句语义自动合成 2 条高相关单手快捷建议
 * 3. 渲染与复制正文前自动剔除注释标签，确保文本 100% 干净
 */
object NextStepExtractor {
    private val NEXT_COMMENT_REGEX = Regex(
        pattern = """<!--\s*(?:apsis|kettu)-next\s*:\s*(.+?)\s*-->""",
        option = RegexOption.IGNORE_CASE,
    )

    /** 剔除代码块之外的 `<!--apsis-next: ...-->` / `<!--kettu-next: ...-->` 标签。 */
    fun stripNextStepComments(markdown: String): String {
        if (!markdown.contains("next:", ignoreCase = true)) return markdown
        val lines = markdown.split('\n')
        val out = StringBuilder(markdown.length)
        var inFence = false
        var fenceChar = '`'
        var fenceLen = 0

        for (i in lines.indices) {
            val line = lines[i]
            val trimmed = line.trimStart()
            val first = trimmed.firstOrNull()
            if (!inFence && trimmed.length >= 3 && (first == '`' || first == '~')) {
                var run = 0
                while (run < trimmed.length && trimmed[run] == first) run++
                if (run >= 3) {
                    inFence = true
                    fenceChar = first
                    fenceLen = run
                }
            } else if (inFence && trimmed.length >= fenceLen && first == fenceChar) {
                var run = 0
                while (run < trimmed.length && trimmed[run] == fenceChar) run++
                if (run >= fenceLen && trimmed.drop(run).isBlank()) inFence = false
            }

            val cleaned = if (inFence) line else NEXT_COMMENT_REGEX.replace(line, "")
            if (!inFence && cleaned.isBlank() && line != cleaned) {
                continue
            }
            if (out.isNotEmpty()) out.append('\n')
            out.append(cleaned)
        }
        return out.toString().trimEnd()
    }

    /** 提取模型显式输出的 `<!--apsis-next: ...-->` / `<!--kettu-next: ...-->` 建议（忽略围栏代码块内部）。 */
    fun extractExplicit(markdown: String): List<NextStepSuggestion> {
        if (!markdown.contains("next:", ignoreCase = true)) return emptyList()
        val lines = markdown.split('\n')
        var inFence = false
        var fenceChar = '`'
        var fenceLen = 0
        val seen = LinkedHashSet<String>()
        val results = mutableListOf<NextStepSuggestion>()

        for (line in lines) {
            val trimmed = line.trimStart()
            val first = trimmed.firstOrNull()
            if (!inFence && trimmed.length >= 3 && (first == '`' || first == '~')) {
                var run = 0
                while (run < trimmed.length && trimmed[run] == first) run++
                if (run >= 3) {
                    inFence = true
                    fenceChar = first
                    fenceLen = run
                }
                continue
            } else if (inFence && trimmed.length >= fenceLen && first == fenceChar) {
                var run = 0
                while (run < trimmed.length && trimmed[run] == fenceChar) run++
                if (run >= fenceLen && trimmed.drop(run).isBlank()) inFence = false
                continue
            }
            if (inFence) continue

            for (m in NEXT_COMMENT_REGEX.findAll(line)) {
                val raw = m.groupValues[1].trim()
                val parts = raw.split('|', '｜').map { it.trim().trim('"', '\'', '“', '”', '「', '」') }
                for (item in parts) {
                    if (item.isBlank() || item.length > 88) continue
                    val key = item.lowercase()
                    if (seen.add(key)) {
                        results += NextStepSuggestion(
                            label = item,
                            prompt = item,
                            iconKind = inferIconKind(item, isFromModel = true),
                            isFromModel = true,
                        )
                        if (results.size >= 3) return results
                    }
                }
            }
        }
        return results
    }

    /** 结合显式标记与本轮工具/文本上下文生成最多 3 枚单手快捷建议。 */
    fun extractContextual(
        finalAnswerText: String,
        toolCalls: List<ToolCallRecord>,
        failedToolCount: Int,
    ): List<NextStepSuggestion> {
        val explicit = extractExplicit(finalAnswerText)
        if (explicit.isNotEmpty()) return explicit

        val clean = finalAnswerText.trim()
        if (clean.length < 8 && toolCalls.isEmpty()) return emptyList()

        val suggestions = mutableListOf<NextStepSuggestion>()
        val lower = clean.lowercase()
        val tail = clean.takeLast(280)

        val editedFiles = toolCalls.any { tc ->
            val n = tc.toolName.lowercase()
            n.contains("edit") || n.contains("write") || n.contains("create") || n.contains("replace")
        }
        val ranTests = toolCalls.any { tc ->
            val blob = "${tc.toolName} ${tc.argsSummary} ${tc.resultText.orEmpty()}".lowercase()
            blob.contains("test") || blob.contains("gradle") || blob.contains("vitest") ||
                blob.contains("pytest") || blob.contains("typecheck")
        }
        val ranGit = toolCalls.any { tc ->
            val blob = "${tc.toolName} ${tc.argsSummary}".lowercase()
            blob.contains("git ")
        }

        val isAbortedOrError = clean.startsWith("⚠") ||
            lower.contains("request aborted") ||
            lower.contains("aborted") ||
            lower.startsWith("error:") ||
            clean.startsWith("出错") ||
            clean.startsWith("请求失败")

        val asksConfirmation = tail.contains('？') || tail.contains('?') ||
            tail.contains("要不要") || tail.contains("是否") || tail.contains("老师定") ||
            tail.contains("告诉我") || tail.contains("需要我") || tail.contains("哪一个")

        when {
            isAbortedOrError -> {
                suggestions += NextStepSuggestion("重试刚才的请求", "请继续刚才被中断的任务", NextStepIconKind.CONFIRM)
                suggestions += NextStepSuggestion("检查当前状态", "先检查一下当前工作区状态，告诉我进行到哪一步了", NextStepIconKind.FOLLOW_UP)
            }
            failedToolCount > 0 -> {
                suggestions += NextStepSuggestion("排查失败原因并修复", "请排查刚才报错的原因并直接修复", NextStepIconKind.TEST)
                suggestions += NextStepSuggestion("查看详细日志", "把刚才失败的完整错误日志总结一下", NextStepIconKind.FOLLOW_UP)
            }
            asksConfirmation -> {
                if (clean.contains("1.") && clean.contains("2.")) {
                    suggestions += NextStepSuggestion("先做第 1 项", "可以，先做第 1 项吧", NextStepIconKind.CONFIRM)
                    suggestions += NextStepSuggestion("两项一起落地", "两项都挺好，一起做了吧", NextStepIconKind.CONFIRM)
                } else {
                    suggestions += NextStepSuggestion("好的，直接继续", "好的，按你建议的方案直接执行吧", NextStepIconKind.CONFIRM)
                    suggestions += NextStepSuggestion("先看看改动细节", "先给我看看具体改动方案，暂不修改", NextStepIconKind.FOLLOW_UP)
                }
            }
            editedFiles && !ranTests -> {
                suggestions += NextStepSuggestion("运行测试验证", "帮我运行测试并确认编译通过", NextStepIconKind.TEST)
                suggestions += NextStepSuggestion("查看 Git Diff", "检查一下当前的 git status 和 diff 改动要点", NextStepIconKind.GIT)
            }
            editedFiles && ranTests -> {
                suggestions += NextStepSuggestion("检查并提交改动", "检查一下 git diff，没问题就帮我提交这次改动", NextStepIconKind.GIT)
                suggestions += NextStepSuggestion("继续下一项", "验证没问题，继续推进下一项吧", NextStepIconKind.FOLLOW_UP)
            }
            ranGit || lower.contains("commit") || clean.contains("提交") -> {
                suggestions += NextStepSuggestion("检查工作区状态", "帮我检查一下当前 git 状态和最近提交", NextStepIconKind.GIT)
                suggestions += NextStepSuggestion("继续下一步", "继续处理下一步工作", NextStepIconKind.FOLLOW_UP)
            }
            else -> {
                suggestions += NextStepSuggestion("按此方案实现", "就按这个方案开始实现吧", NextStepIconKind.CONFIRM)
                suggestions += NextStepSuggestion("画张架构图看看", "用 Mermaid 流程图把整体链路画出来看看", NextStepIconKind.MODEL_HINT)
            }
        }
        return suggestions.take(3)
    }

    private fun inferIconKind(text: String, isFromModel: Boolean): NextStepIconKind {
        val lower = text.lowercase()
        return when {
            lower.contains("git") || lower.contains("diff") || lower.contains("commit") || lower.contains("release") ||
                text.contains("提交") || text.contains("推送") || text.contains("发包") ||
                text.contains("发布") || text.contains("正式包") -> NextStepIconKind.GIT
            lower.contains("test") || lower.contains("build") || lower.contains("gradle") ||
                text.contains("测试") || text.contains("编译") || text.contains("运行") -> NextStepIconKind.TEST
            isFromModel -> NextStepIconKind.MODEL_HINT
            else -> NextStepIconKind.FOLLOW_UP
        }
    }
}

/**
 * 单手「下一步建议胶囊」条：停靠在最新一轮 AI 回复正下方。
 * - 点击：立即作为下一条消息发送
 * - 长按：填入输入框供修改后再发送
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NextStepSuggestionStrip(
    suggestions: List<NextStepSuggestion>,
    visible: Boolean,
    onSendSuggestion: (String) -> Unit,
    onFillSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val dark = palette.canvas.luminance() < 0.18f
    val style = LocalUiMaterialStyle.current
    val isRetro = style == UiMaterialStyle.RETRO_LCD
    val isHakimi = style == UiMaterialStyle.ANIME_HAKIMI
    val retro = retroLcdTokens(dark)
    val hakimi = hakimiTokens(dark)

    AnimatedVisibility(
        visible = visible && suggestions.isNotEmpty(),
        enter = fadeIn(tween(200)) + expandVertically(expandFrom = Alignment.Top, animationSpec = tween(220)),
        exit = fadeOut(tween(140)) + shrinkVertically(shrinkTowards = Alignment.Top, animationSpec = tween(160)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isHakimi) {
                    KcIcon(
                        resId = R.drawable.ic_hk_spark,
                        contentDescription = null,
                        tint = hakimi.goldTrim,
                        size = 13.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = palette.accent.copy(alpha = 0.85f),
                        modifier = Modifier.size(12.dp),
                    )
                }
                Text(
                    text = "下一步建议 · 点击直发 · 长按填入",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontFamily = if (isRetro) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                    ),
                    color = palette.mutedText,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = if (isRetro || isHakimi) 3.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                suggestions.forEach { chip ->
                    val chipTint = when (chip.iconKind) {
                        NextStepIconKind.GIT -> if (dark) Color(0xFFFB7185) else Color(0xFFE11D48)
                        NextStepIconKind.TEST -> if (dark) Color(0xFF4ADE80) else Color(0xFF0F9D58)
                        NextStepIconKind.MODEL_HINT -> if (dark) Color(0xFFB794F4) else Color(0xFF7C3AED)
                        NextStepIconKind.CONFIRM -> palette.accent
                        NextStepIconKind.FOLLOW_UP -> palette.accent
                    }
                    val shape = RoundedCornerShape(18.dp)
                    Row(
                        modifier = Modifier
                            .springPress(0.95f)
                            .then(
                                when {
                                    isRetro -> Modifier.retroHardBox(
                                        cornerRadius = 6.dp,
                                        backgroundColor = if (chip.isFromModel) retro.lcdBg else retro.card,
                                        borderColor = retro.border,
                                        shadowColor = retro.hardShadow,
                                        borderWidth = 1.5.dp,
                                        shadowOffsetX = 2.dp,
                                        shadowOffsetY = 2.dp,
                                        topBevelColor = retro.topBevel,
                                    )
                                    isHakimi -> Modifier.hakimiCelPill(
                                        cornerRadius = 18.dp,
                                        dark = dark,
                                        backgroundColor = if (chip.isFromModel) palette.accentSoft else hakimi.cardBg,
                                        highlightGold = chip.isFromModel,
                                    )
                                    else -> Modifier
                                        .clip(shape)
                                        .background(
                                            if (chip.isFromModel) {
                                                palette.accent.copy(alpha = if (dark) 0.14f else 0.09f)
                                            } else {
                                                palette.card
                                            },
                                        )
                                        .border(
                                            width = 0.75.dp,
                                            color = if (chip.isFromModel) {
                                                palette.accent.copy(alpha = if (dark) 0.34f else 0.26f)
                                            } else {
                                                palette.border
                                            },
                                            shape = shape,
                                        )
                                },
                            )
                            .combinedClickable(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSendSuggestion(chip.prompt)
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onFillSuggestion(chip.prompt)
                                },
                            )
                            .padding(start = 8.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(if (isRetro) RoundedCornerShape(4.dp) else CircleShape)
                                .background(
                                    if (isRetro) retro.lcdInk.copy(alpha = 0.12f)
                                    else chipTint.copy(alpha = if (dark) 0.18f else 0.12f),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            val resolvedTint = if (isRetro && chip.isFromModel) retro.lcdInk else chipTint
                            when (chip.iconKind) {
                                NextStepIconKind.GIT -> KcIcon(resId = R.drawable.ic_tree_git, size = 12.dp, tint = resolvedTint)
                                NextStepIconKind.TEST -> KcIcon(resId = R.drawable.ic_tree_terminal, size = 12.dp, tint = resolvedTint)
                                NextStepIconKind.MODEL_HINT -> KcIcon(resId = R.drawable.ic_tree_thinking, size = 12.dp, tint = resolvedTint)
                                NextStepIconKind.CONFIRM -> Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = resolvedTint,
                                    modifier = Modifier.size(13.dp),
                                )
                                NextStepIconKind.FOLLOW_UP -> Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = resolvedTint,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                        Text(
                            text = chip.label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (isRetro) FontWeight.Bold else FontWeight.Medium,
                                fontFamily = if (isRetro) dev.keycode.app.ui.theme.LocalCodeFontFamily.current else FontFamily.Default,
                            ),
                            color = if (isRetro && chip.isFromModel) retro.lcdInk else palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
