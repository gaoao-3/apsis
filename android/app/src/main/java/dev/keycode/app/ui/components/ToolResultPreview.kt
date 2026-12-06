package dev.keycode.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Commit
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.ui.theme.LocalKeyCodePalette

/**
 * 工具输出的富预览。
 *
 * 以前不管发生什么都把输出前 2000 字原样糊上去，`git diff` 和 `git commit`
 * 这种结构化结果读起来最费劲。现在先做一次廉价的特征识别：
 *  - 统一 diff（`diff --git` / `@@ -a,b +c,d @@`）→ 逐文件着色 + 增删统计；
 *  - 提交（`[main abc1234] subject`）→ 提交卡片；
 *  - 其它 → 原样等宽显示。
 */
sealed interface ToolPreview {
    data object Plain : ToolPreview

    data class Commit(
        val sha: String,
        val subject: String,
        val branch: String?,
        val stats: String?,
        val body: String,
    ) : ToolPreview

    data class Diff(
        val files: List<DiffFile>,
        val additions: Int,
        val deletions: Int,
        val body: String,
    ) : ToolPreview
}

data class DiffFile(
    val path: String,
    val additions: Int,
    val deletions: Int,
    val lines: List<String>,
)

private val COMMIT_BRACKET = Regex("""\[([^\]\n]+?)\s([0-9a-f]{7,40})]\s*(.+)""")
private val COMMIT_HEADER = Regex("""(?m)^commit ([0-9a-f]{7,40})\s*$""")
private val STATS_LINE = Regex("""\d+ files? changed(?:, \d+ insertions?\(\+\))?(?:, \d+ deletions?\(-\))?""")

fun detectToolPreview(text: String): ToolPreview {
    if (text.isEmpty()) return ToolPreview.Plain

    val lines = text.lines()
    val isDiff =
        text.contains("diff --git ") ||
            (lines.any { it.startsWith("@@ ") } && lines.any { it.startsWith("+++ ") || it.startsWith("--- ") })
    if (isDiff) {
        val files = parseDiffFiles(lines)
        if (files.isNotEmpty()) {
            return ToolPreview.Diff(
                files = files,
                additions = files.sumOf { it.additions },
                deletions = files.sumOf { it.deletions },
                body = text,
            )
        }
    }

    COMMIT_BRACKET.find(text)?.let { match ->
        return ToolPreview.Commit(
            sha = match.groupValues[2],
            subject = match.groupValues[3].trim(),
            branch = match.groupValues[1].trim().takeIf { it.isNotBlank() && it.length < 40 },
            stats = STATS_LINE.find(text)?.value,
            body = text,
        )
    }

    COMMIT_HEADER.find(text)?.let { match ->
        val sha = match.groupValues[1]
        val after = text.substring(match.range.last + 1).trimStart()
        val subject =
            after
                .lineSequence()
                .firstOrNull()
                ?.trim()
                .orEmpty()
        return ToolPreview.Commit(
            sha = sha,
            subject = subject,
            branch = null,
            stats = STATS_LINE.find(text)?.value,
            body = text,
        )
    }

    return ToolPreview.Plain
}

private fun parseDiffFiles(lines: List<String>): List<DiffFile> {
    val files = mutableListOf<DiffFile>()
    var path = ""
    var additions = 0
    var deletions = 0
    var buffer = mutableListOf<String>()

    fun flush() {
        if (path.isNotBlank() || buffer.isNotEmpty()) {
            files += DiffFile(path.ifBlank { "变更" }, additions, deletions, buffer.toList())
        }
        buffer = mutableListOf()
        additions = 0
        deletions = 0
    }

    for (line in lines) {
        when {
            line.startsWith("diff --git ") -> {
                flush()
                path = line.substringAfter(" b/").ifBlank { line.removePrefix("diff --git ") }
            }

            line.startsWith("+++ ") && path.isBlank() -> {
                path = line.removePrefix("+++ ").removePrefix("b/").trim()
            }

            line.startsWith("+++ ") || line.startsWith("--- ") || line.startsWith("index ") -> {
                Unit
            }

            line.startsWith("+") -> {
                additions++
                buffer += line
            }

            line.startsWith("-") -> {
                deletions++
                buffer += line
            }

            line.startsWith("@@") -> {
                buffer += line
            }

            line.startsWith(" ") -> {
                buffer += line
            }

            else -> {
                if (buffer.isNotEmpty() && line.isNotBlank()) buffer += line
            }
        }
    }
    flush()
    return files.filter { it.lines.isNotEmpty() }
}

@Composable
fun ToolResultBody(text: String) {
    val preview = remember(text) { detectToolPreview(text) }
    when (preview) {
        is ToolPreview.Diff -> {
            DiffResultCard(preview)
        }

        is ToolPreview.Commit -> {
            CommitResultCard(preview)
        }

        ToolPreview.Plain -> {
            val palette = LocalKeyCodePalette.current
            Text(
                text = text.take(2000),
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current, lineHeight = 17.sp),
                color = palette.codeText,
            )
        }
    }
}

@Composable
private fun CommitResultCard(commit: ToolPreview.Commit) {
    val palette = LocalKeyCodePalette.current
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(palette.chrome)
                .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Commit,
                contentDescription = null,
                tint = palette.success,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.size(6.dp))
            Text(
                text = "提交",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = palette.success,
            )
            Spacer(Modifier.size(8.dp))
            Text(
                text = commit.sha.take(7),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                color = palette.mutedText,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(palette.codeBackground)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
            )
            commit.branch?.let { branch ->
                Spacer(Modifier.size(6.dp))
                Text(
                    text = branch,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.accent,
                )
            }
        }
        Text(
            text = commit.subject,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = palette.foreground,
        )
        commit.stats?.let { stats ->
            Text(
                text = stats,
                style = MaterialTheme.typography.labelSmall,
                color = palette.mutedText,
            )
        }
        Text(
            text = if (expanded) "收起原始输出" else "查看原始输出",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = palette.accent,
            modifier = Modifier.clickable { expanded = !expanded },
        )
        if (expanded) {
            Text(
                text = commit.body.take(2000),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current, lineHeight = 15.sp),
                color = palette.secondaryText,
            )
        }
    }
}

@Composable
private fun DiffResultCard(diff: ToolPreview.Diff) {
    val palette = LocalKeyCodePalette.current
    var expanded by remember { mutableStateOf(false) }
    val flat =
        remember(diff) {
            diff.files.flatMap { file ->
                listOf("§FILE§${file.path}§${file.additions}§${file.deletions}") + file.lines
            }
        }
    val visible = if (expanded) flat else flat.take(24)

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(palette.codeBackground)
                .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Difference,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.size(6.dp))
            Text(
                text = "修改预览 · ${diff.files.size} 个文件",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = palette.accent,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "+${diff.additions}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                color = palette.success,
            )
            Spacer(Modifier.size(6.dp))
            Text(
                text = "-${diff.deletions}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                color = palette.danger,
            )
        }

        for (line in visible) {
            if (line.startsWith("§FILE§")) {
                val parts = line.split("§")
                val path = parts.getOrNull(2).orEmpty()
                val add = parts.getOrNull(3).orEmpty()
                val del = parts.getOrNull(4).orEmpty()
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = path,
                        style =
                            MaterialTheme.typography.labelSmall.copy(
                                fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                                fontWeight = FontWeight.SemiBold,
                            ),
                        color = palette.foreground,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "+$add -$del",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current),
                        color = palette.mutedText,
                    )
                }
            } else {
                val color =
                    when {
                        line.startsWith("+") -> palette.success
                        line.startsWith("-") -> palette.danger
                        line.startsWith("@@") -> palette.accent
                        else -> palette.secondaryText
                    }
                Text(
                    text = line.ifEmpty { " " },
                    style =
                        MaterialTheme.typography.labelSmall.copy(
                            fontFamily = dev.keycode.app.ui.theme.LocalCodeFontFamily.current,
                            lineHeight = 15.sp,
                        ),
                    color = color,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (flat.size > 24) {
            Text(
                text = if (expanded) "收起" else "展开全部 ${flat.size} 行",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = palette.accent,
                modifier =
                    Modifier
                        .padding(top = 4.dp)
                        .clickable { expanded = !expanded },
            )
        }
    }
}
