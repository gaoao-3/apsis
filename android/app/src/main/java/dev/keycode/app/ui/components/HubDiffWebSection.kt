package dev.keycode.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.ToolCallRecord
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Pixel-accurate Compose port of Hub Web's file modification diff preview (`main.js` + `localhost:4400`):
 *  - Inline edit rows (`codeAction` + `A_c` diff-line-count): `"Edited  TS calc.ts  +5 -5"`,
 *    `"Created  TS strings.ts  +12 -0"`, `"Deleted ..."` — tapping `+N -M` opens single-edit diff.
 *  - Turn summary card (`m2c` `changed-files-card`): `"已更改 N 个文件  +18 -5  ›   [审查]"`
 *    with expandable `l2c` file rows (`TS calc.ts  /dir  +5 -5`).
 *  - Exact color tokens from Hub Web `getComputedStyle` & `main.js` (dark `JCc..MCc`, light `FCc..ICc`).
 */

@Serializable
data class HubDiffLine(
    val text: String = "",
    val type: String = "unchanged", // unchanged | insert | delete
)

@Serializable
data class HubCodeActionDiffResponse(
    val stepIndex: Int = 0,
    val endLine: Int? = null,
    val additions: Int = 0,
    val deletions: Int = 0,
    val lines: List<HubDiffLine> = emptyList(),
)

@Serializable
data class HubTurnDiffFile(
    val uri: String = "",
    val path: String = "",
    val additions: Int = 0,
    val deletions: Int = 0,
    val originalContents: String? = null,
    val modifiedContents: String? = null,
)

@Serializable
data class HubTurnDiffResponse(
    val stepIndex: Int = 0,
    val turnEndIndexExclusive: Int? = null,
    val totalAdditions: Int = 0,
    val totalDeletions: Int = 0,
    val files: List<HubTurnDiffFile> = emptyList(),
)

@Immutable
data class HubCodeActionMeta(
    val toolCallId: String,
    val path: String,
    val uri: String,
    val stepIndex: Int,
    val action: String, // edit | create | delete
    val additions: Int,
    val deletions: Int,
    val inlineDiffLines: List<HubDiffLine> = emptyList(),
) {
    val fileName: String get() = path.substringAfterLast('/').ifBlank { path }
    val parentDir: String get() = path.substringBeforeLast('/', missingDelimiterValue = "")
}

@Immutable
data class HubChangedFileEntry(
    val path: String,
    val uri: String,
    val action: String,
    val additions: Int,
    val deletions: Int,
    val lastStepIndex: Int,
    val inlineDiffLines: List<HubDiffLine> = emptyList(),
) {
    val fileName: String get() = path.substringAfterLast('/').ifBlank { path }
    val parentDir: String get() = path.substringBeforeLast('/', missingDelimiterValue = "")
}

@Immutable
sealed interface HubDiffRequest {
    data class SingleEdit(
        val path: String,
        val stepIndex: Int,
        val action: String,
        val additions: Int,
        val deletions: Int,
        val inlineDiffLines: List<HubDiffLine> = emptyList(),
    ) : HubDiffRequest

    data class TurnReview(
        val stepIndex: Int,
        val fallbackFiles: List<HubChangedFileEntry>,
        val focusPath: String? = null,
    ) : HubDiffRequest

    data class BattleArmDiff(
        val armId: String,
        val modelLabel: String,
    ) : HubDiffRequest
}

val LocalOpenHubDiff = compositionLocalOf<((HubDiffRequest) -> Unit)?> { null }
val LocalFetchHubTurnDiffStats = compositionLocalOf<(suspend (stepIndex: Int) -> HubTurnDiffResponse?)?> { null }

/** Exact Hub Web diff palette tokens measured from `main.js` & `localhost:4400`. */
internal object HubDiffColors {
    val StatAdd = Color(0xFF63984F) // --color-green-500
    val StatDel = Color(0xFFDE5555) // --color-red-500
    val StripAdd = Color(0xFF10B981) // --color-emerald-500
    val StripDel = Color(0xFFF43F5E) // --color-rose-500

    fun insertedLineBg(isDark: Boolean): Color = if (isDark) Color(0x291E8638) else Color(0x1F66E87B)
    fun removedLineBg(isDark: Boolean): Color = if (isDark) Color(0x1FFF0000) else Color(0x33F59182)
    fun insertedTokenBg(isDark: Boolean): Color = if (isDark) Color(0x3C1E8638) else Color(0x3866E87B)
    fun removedTokenBg(isDark: Boolean): Color = if (isDark) Color(0x34FF0000) else Color(0x40F59182)
    fun cardBorder(isDark: Boolean): Color =
        if (isDark) Color.White.copy(alpha = 0.06f) else Color.Black.copy(alpha = 0.08f)
    fun reviewButtonBg(isDark: Boolean): Color =
        if (isDark) Color.White.copy(alpha = 0.043f) else Color.Black.copy(alpha = 0.04f)
}

/** Exact Material Symbols `difference` SVG path from Hub Web's `changed-files-card-review` button. */
internal const val PATH_DIFFERENCE =
    "M510-530h60v-80h80v-60H570v-80H510v80H430v60h80v80ZM430-370H650v-60H430v60Z" +
        "M332.31-220Q302-220 281-241t-21-51.31V-827.69Q260-858 281-879t51.31-21H610L820-690v397.69" +
        "Q820-262 799-241t-51.31,21H332.31Zm0-60H747.69q4.62,0 8.46-3.85t3.85-8.46V-660L580-840H332.31" +
        "q-4.62,0-8.46,3.85T320-827.69v535.38q0,4.62 3.85,8.46t8.46,3.85Zm-160,220Q142-60 121-81t-21-51.31" +
        "V-660h60v527.69q0,4.62 3.85,8.46t8.46,3.85H580v60H172.31ZM320-280q0,0 0-3.85t0-8.46V-827.69" +
        "q0-4.62 0-8.46t0-3.85v180v367.69q0,4.62 0,8.46t0,3.85Z"

private val PATH_DRAFT_FILE =
    "M240-80q-33 0-56.5-23.5T160-160v-640q0-33 23.5-56.5T240-880h320l240 240v480q0 33-23.5 56.5T720-80H240Z" +
        "m280-520v-200H240v640h480v-440H520ZM240-800v200-200 640-640Z"

private val hubDiffJson = Json { ignoreUnknownKeys = true }
private val HUB_EDIT_TOOL_NAMES = setOf("edit_file", "write_file", "delete_file")
private val UNIFIED_EDIT_TOOL_NAMES = setOf(
    "edit_file",
    "write_file",
    "delete_file",
    "edit",
    "write",
    "write_to_file",
    "create_file",
    "replace_file_content",
    "multi_replace_file_content",
    "replace",
    "replace_match",
    "insert",
    "copy",
    "move",
    "undo_last_change",
    "delete",
    "remove_file",
)
private val PI_NUMBERED_DIFF_LINE_RE = Regex("""^([+\- ])\s*\d+\s(.*)$""")

private fun parseInlineDiffLinesFromJson(raw: kotlinx.serialization.json.JsonElement?): List<HubDiffLine> {
    val arr = raw as? JsonArray ?: return emptyList()
    val out = ArrayList<HubDiffLine>(arr.size)
    for (el in arr) {
        val o = el as? JsonObject ?: continue
        val text = o["text"]?.jsonPrimitive?.contentOrNull ?: continue
        val type = o["type"]?.jsonPrimitive?.contentOrNull?.lowercase()?.takeIf {
            it == "insert" || it == "delete" || it == "unchanged"
        } ?: "unchanged"
        out.add(HubDiffLine(text = text, type = type))
    }
    return out
}

internal fun parseUnifiedDiffTextToHubLines(rawDiff: String?): List<HubDiffLine> {
    if (rawDiff.isNullOrBlank()) return emptyList()
    val out = ArrayList<HubDiffLine>()
    for (line in rawDiff.replace("\r\n", "\n").split('\n')) {
        if (
            line.startsWith("+++") ||
            line.startsWith("---") ||
            line.startsWith("@@") ||
            line.startsWith("diff --git ") ||
            line.startsWith("index ")
        ) {
            continue
        }
        val piMatch = PI_NUMBERED_DIFF_LINE_RE.find(line)
        if (piMatch != null) {
            val kind = when (piMatch.groupValues[1]) {
                "+" -> "insert"
                "-" -> "delete"
                else -> "unchanged"
            }
            out.add(HubDiffLine(text = piMatch.groupValues[2], type = kind))
            continue
        }
        when {
            line.startsWith("+") -> out.add(HubDiffLine(text = line.drop(1), type = "insert"))
            line.startsWith("-") -> out.add(HubDiffLine(text = line.drop(1), type = "delete"))
            line.startsWith(" ") -> out.add(HubDiffLine(text = line.drop(1), type = "unchanged"))
        }
    }
    return out.takeIf { lines -> lines.any { it.type != "unchanged" } }.orEmpty()
}

private fun buildFallbackLinesFromEditArgs(obj: JsonObject): List<HubDiffLine> {
    val editsArr = obj["edits"] as? JsonArray
    if (editsArr != null && editsArr.isNotEmpty()) {
        val out = ArrayList<HubDiffLine>()
        for (item in editsArr) {
            val rec = item as? JsonObject ?: continue
            val oldText = rec["oldText"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val newText = rec["newText"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (oldText.isEmpty() && newText.isEmpty()) continue
            computeUnifiedRowsFromTexts(oldText, newText).forEach { row ->
                val type = when (row.kind) {
                    HubDiffRowKind.INSERT -> "insert"
                    HubDiffRowKind.DELETE -> "delete"
                    HubDiffRowKind.UNCHANGED -> "unchanged"
                }
                out.add(HubDiffLine(text = row.text, type = type))
            }
        }
        if (out.isNotEmpty()) return out
    }
    val oldText = obj["oldText"]?.jsonPrimitive?.contentOrNull
        ?: obj["Target"]?.jsonPrimitive?.contentOrNull
        ?: obj["TargetContent"]?.jsonPrimitive?.contentOrNull
    val newText = obj["newText"]?.jsonPrimitive?.contentOrNull
        ?: obj["Replacement"]?.jsonPrimitive?.contentOrNull
        ?: obj["ReplacementContent"]?.jsonPrimitive?.contentOrNull
    if (oldText != null || newText != null) {
        return computeUnifiedRowsFromTexts(oldText.orEmpty(), newText.orEmpty()).map { row ->
            HubDiffLine(
                text = row.text,
                type = when (row.kind) {
                    HubDiffRowKind.INSERT -> "insert"
                    HubDiffRowKind.DELETE -> "delete"
                    HubDiffRowKind.UNCHANGED -> "unchanged"
                },
            )
        }
    }
    val content = obj["content"]?.jsonPrimitive?.contentOrNull
        ?: obj["Content"]?.jsonPrimitive?.contentOrNull
        ?: obj["CodeContent"]?.jsonPrimitive?.contentOrNull
    if (!content.isNullOrEmpty()) {
        return splitContentLines(content).take(140).map { HubDiffLine(text = it, type = "insert") }
    }
    return emptyList()
}

internal fun parseHubCodeActionMeta(tc: ToolCallRecord): HubCodeActionMeta? {
    val normName = tc.toolName.trim().lowercase()
    if (normName !in HUB_EDIT_TOOL_NAMES) return null
    if (!tc.argsJson.startsWith("{")) return null
    return runCatching {
        val obj = hubDiffJson.parseToJsonElement(tc.argsJson).jsonObject
        val stepIndex = obj["stepIndex"]?.jsonPrimitive?.intOrNull ?: return null
        if (stepIndex < 0) return null
        val path = obj["path"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (path.isEmpty()) return null
        val uri = obj["uri"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            .ifBlank { if (path.startsWith("/")) "file://$path" else path }
        val action = obj["action"]?.jsonPrimitive?.contentOrNull?.lowercase()?.takeIf {
            it == "edit" || it == "create" || it == "delete"
        } ?: when (normName) {
            "write_file" -> "create"
            "delete_file" -> "delete"
            else -> "edit"
        }
        val additions = obj["additions"]?.jsonPrimitive?.intOrNull ?: 0
        val deletions = obj["deletions"]?.jsonPrimitive?.intOrNull ?: 0
        HubCodeActionMeta(
            toolCallId = tc.toolCallId,
            path = path,
            uri = uri,
            stepIndex = stepIndex,
            action = action,
            additions = additions,
            deletions = deletions,
            inlineDiffLines = parseInlineDiffLinesFromJson(obj["diffLines"]),
        )
    }.getOrNull()
}

/**
 * Unified code-action parser aligning Pi (`edit`/`write`/`delete_file`), Claude/Codex, and Agy Hub:
 * delegates to strict Hub metadata first (`stepIndex >= 0`), then parses Pi/cross-engine edits with
 * pre-enriched `diffLines` or on-the-fly fallback from `edits[]`/`oldText`/`newText`/`content`/`resultText`.
 */
internal fun parseUnifiedCodeActionMeta(tc: ToolCallRecord): HubCodeActionMeta? {
    parseHubCodeActionMeta(tc)?.let { return it }
    val normName = tc.toolName.trim().lowercase()
    if (normName !in UNIFIED_EDIT_TOOL_NAMES) return null
    val obj = if (tc.argsJson.trimStart().startsWith("{")) {
        runCatching { hubDiffJson.parseToJsonElement(tc.argsJson).jsonObject }.getOrNull()
    } else {
        null
    }
    val rawPath = obj?.let {
        it["path"]?.jsonPrimitive?.contentOrNull
            ?: it["Path"]?.jsonPrimitive?.contentOrNull
            ?: it["file_path"]?.jsonPrimitive?.contentOrNull
            ?: it["filePath"]?.jsonPrimitive?.contentOrNull
            ?: it["TargetFile"]?.jsonPrimitive?.contentOrNull
    }?.trim()?.trimStart('@').orEmpty().ifBlank {
        tc.argsSummary.trim().trimStart('@').takeIf { s ->
            s.isNotEmpty() && !s.contains('\n') && (s.contains('/') || s.contains('.'))
        }.orEmpty()
    }
    if (rawPath.isEmpty()) return null

    val uri = obj?.get("uri")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        .ifBlank { if (rawPath.startsWith("/")) "file://$rawPath" else rawPath }
    val action = obj?.get("action")?.jsonPrimitive?.contentOrNull?.lowercase()?.takeIf {
        it == "edit" || it == "create" || it == "delete"
    } ?: when (normName) {
        "write", "write_file", "write_to_file", "create_file" -> "create"
        "delete", "delete_file", "remove_file" -> "delete"
        else -> "edit"
    }

    val diffLines = obj?.get("diffLines")?.let(::parseInlineDiffLinesFromJson).orEmpty()
        .ifEmpty { parseUnifiedDiffTextToHubLines(tc.resultText) }
        .ifEmpty { obj?.let(::buildFallbackLinesFromEditArgs).orEmpty() }

    val explicitAdd = obj?.get("additions")?.jsonPrimitive?.intOrNull
    val explicitDel = obj?.get("deletions")?.jsonPrimitive?.intOrNull
    val additions = explicitAdd ?: diffLines.count { it.type == "insert" }
    val deletions = explicitDel ?: diffLines.count { it.type == "delete" }

    return HubCodeActionMeta(
        toolCallId = tc.toolCallId,
        path = rawPath,
        uri = uri,
        stepIndex = -1,
        action = action,
        additions = additions,
        deletions = deletions,
        inlineDiffLines = diffLines,
    )
}

internal fun extractHubTurnCodeActions(toolCalls: List<ToolCallRecord>): List<HubCodeActionMeta> =
    toolCalls.mapNotNull(::parseHubCodeActionMeta)

internal fun extractUnifiedTurnCodeActions(toolCalls: List<ToolCallRecord>): List<HubCodeActionMeta> =
    toolCalls.mapNotNull(::parseUnifiedCodeActionMeta)

internal fun buildHubChangedFileEntries(actions: List<HubCodeActionMeta>): List<HubChangedFileEntry> {
    val byPath = LinkedHashMap<String, HubChangedFileEntry>()
    for (act in actions) {
        val prev = byPath[act.path]
        if (prev == null) {
            byPath[act.path] = HubChangedFileEntry(
                path = act.path,
                uri = act.uri,
                action = act.action,
                additions = act.additions,
                deletions = act.deletions,
                lastStepIndex = act.stepIndex,
                inlineDiffLines = act.inlineDiffLines,
            )
        } else {
            val mergedAction = when {
                act.action == "delete" -> "delete"
                prev.action == "create" -> "create"
                else -> "edit"
            }
            byPath[act.path] = prev.copy(
                action = mergedAction,
                additions = prev.additions + act.additions,
                deletions = prev.deletions + act.deletions,
                lastStepIndex = maxOf(prev.lastStepIndex, act.stepIndex),
                inlineDiffLines = (prev.inlineDiffLines + act.inlineDiffLines).take(260),
            )
        }
    }
    return byPath.values.toList()
}

// ---------------------------------------------------------------------------
// Diff row projection, intraline token highlights, and unchanged-block folding
// ---------------------------------------------------------------------------

internal enum class HubDiffRowKind { UNCHANGED, INSERT, DELETE }

@Immutable
internal sealed interface HubDiffRow {
    data class Line(
        val kind: HubDiffRowKind,
        val origLine: Int?,
        val modLine: Int?,
        val text: String,
        val highlightRanges: List<IntRange> = emptyList(),
    ) : HubDiffRow

    data class FoldBanner(
        val blockId: Int,
        val hiddenLines: List<Line>,
    ) : HubDiffRow
}

/**
 * Compute common prefix/suffix changed span between a paired deleted and inserted line
 * (matching Hub Web's `udf` intraline highlight, e.g. `Hello` vs `Hi`).
 */
internal fun computeIntralineDiffRanges(deleted: String, inserted: String): Pair<List<IntRange>, List<IntRange>> {
    if (deleted == inserted || deleted.isEmpty() || inserted.isEmpty()) {
        return emptyList<IntRange>() to emptyList()
    }
    val minLen = minOf(deleted.length, inserted.length)
    var prefix = 0
    while (prefix < minLen && deleted[prefix] == inserted[prefix]) prefix++
    var suffix = 0
    while (
        suffix < (minLen - prefix) &&
        deleted[deleted.length - 1 - suffix] == inserted[inserted.length - 1 - suffix]
    ) {
        suffix++
    }
    // Snap outward to avoid splitting mid-word when only a character inside a word differs.
    val delEnd = deleted.length - suffix
    val insEnd = inserted.length - suffix
    var p = prefix
    while (p > 0 && deleted[p - 1].isLetterOrDigit() && (p < deleted.length && deleted[p].isLetterOrDigit() || p < inserted.length && inserted[p].isLetterOrDigit())) {
        p--
    }
    var s = suffix
    while (
        s > 0 &&
        (deleted.length - s < deleted.length && deleted[deleted.length - s].isLetterOrDigit()) &&
        ((deleted.length - s - 1 >= p && deleted[deleted.length - s - 1].isLetterOrDigit()) ||
            (inserted.length - s - 1 >= p && inserted[inserted.length - s - 1].isLetterOrDigit()))
    ) {
        s--
    }
    val finalDelEnd = (deleted.length - s).coerceAtLeast(p)
    val finalInsEnd = (inserted.length - s).coerceAtLeast(p)
    val delRange = if (finalDelEnd > p) listOf(p until finalDelEnd) else emptyList()
    val insRange = if (finalInsEnd > p) listOf(p until finalInsEnd) else emptyList()
    return delRange to insRange
}

/**
 * Project Hub `GetCodeActionDiff` lines into numbered unified rows with intraline token highlights
 * on paired DELETE/INSERT runs.
 */
internal fun computeUnifiedRowsFromLines(
    rawLines: List<HubDiffLine>,
    startLine: Int = 1,
): List<HubDiffRow.Line> {
    val result = ArrayList<HubDiffRow.Line>(rawLines.size)
    var origLine = startLine
    var modLine = startLine
    var i = 0
    while (i < rawLines.size) {
        val kind = when (rawLines[i].type.lowercase()) {
            "insert" -> HubDiffRowKind.INSERT
            "delete" -> HubDiffRowKind.DELETE
            else -> HubDiffRowKind.UNCHANGED
        }
        if (kind == HubDiffRowKind.UNCHANGED) {
            result.add(HubDiffRow.Line(HubDiffRowKind.UNCHANGED, origLine++, modLine++, rawLines[i].text))
            i++
            continue
        }
        if (kind == HubDiffRowKind.DELETE) {
            val delStart = i
            while (i < rawLines.size && rawLines[i].type.equals("delete", ignoreCase = true)) i++
            val insStart = i
            while (i < rawLines.size && rawLines[i].type.equals("insert", ignoreCase = true)) i++
            val delCount = insStart - delStart
            val insCount = i - insStart
            val pairCount = minOf(delCount, insCount)
            val delHighlights = arrayOfNulls<List<IntRange>>(delCount)
            val insHighlights = arrayOfNulls<List<IntRange>>(insCount)
            for (k in 0 until pairCount) {
                val (dr, ir) = computeIntralineDiffRanges(rawLines[delStart + k].text, rawLines[insStart + k].text)
                delHighlights[k] = dr
                insHighlights[k] = ir
            }
            for (k in 0 until delCount) {
                result.add(
                    HubDiffRow.Line(
                        HubDiffRowKind.DELETE,
                        origLine++,
                        null,
                        rawLines[delStart + k].text,
                        delHighlights[k].orEmpty(),
                    ),
                )
            }
            for (k in 0 until insCount) {
                result.add(
                    HubDiffRow.Line(
                        HubDiffRowKind.INSERT,
                        null,
                        modLine++,
                        rawLines[insStart + k].text,
                        insHighlights[k].orEmpty(),
                    ),
                )
            }
            continue
        }
        // Standalone INSERT run
        result.add(HubDiffRow.Line(HubDiffRowKind.INSERT, null, modLine++, rawLines[i].text))
        i++
    }
    return result
}

private fun splitContentLines(content: String): List<String> {
    if (content.isEmpty()) return emptyList()
    val normalized = content.replace("\r\n", "\n")
    val lines = normalized.split('\n')
    return if (lines.size > 1 && lines.last().isEmpty()) lines.dropLast(1) else lines
}

/**
 * Compute unified diff rows from Hub `GetTurnDiff` `originalContents` and `modifiedContents`.
 * Uses prefix/suffix trimming + DP LCS on the middle window (with a bounded guard for huge files).
 */
internal fun computeUnifiedRowsFromTexts(
    original: String,
    modified: String,
): List<HubDiffRow.Line> {
    val a = splitContentLines(original)
    val b = splitContentLines(modified)
    if (a.isEmpty() && b.isEmpty()) return emptyList()
    if (a.isEmpty()) {
        return b.mapIndexed { idx, line -> HubDiffRow.Line(HubDiffRowKind.INSERT, null, idx + 1, line) }
    }
    if (b.isEmpty()) {
        return a.mapIndexed { idx, line -> HubDiffRow.Line(HubDiffRowKind.DELETE, idx + 1, null, line) }
    }

    var prefix = 0
    while (prefix < a.size && prefix < b.size && a[prefix] == b[prefix]) prefix++
    var suffix = 0
    while (
        suffix < a.size - prefix &&
        suffix < b.size - prefix &&
        a[a.size - 1 - suffix] == b[b.size - 1 - suffix]
    ) {
        suffix++
    }

    val raw = ArrayList<HubDiffLine>(a.size + b.size)
    for (i in 0 until prefix) raw.add(HubDiffLine(a[i], "unchanged"))

    val midA = a.subList(prefix, a.size - suffix)
    val midB = b.subList(prefix, b.size - suffix)
    val m = midA.size
    val n = midB.size

    if (m.toLong() * n.toLong() <= 160_000L) {
        val dp = Array(m + 1) { IntArray(n + 1) }
        for (i in m - 1 downTo 0) {
            for (j in n - 1 downTo 0) {
                dp[i][j] = if (midA[i] == midB[j]) {
                    dp[i + 1][j + 1] + 1
                } else {
                    maxOf(dp[i + 1][j], dp[i][j + 1])
                }
            }
        }
        var i = 0
        var j = 0
        while (i < m && j < n) {
            when {
                midA[i] == midB[j] -> {
                    raw.add(HubDiffLine(midA[i], "unchanged"))
                    i++; j++
                }
                dp[i + 1][j] >= dp[i][j + 1] -> {
                    raw.add(HubDiffLine(midA[i], "delete"))
                    i++
                }
                else -> {
                    raw.add(HubDiffLine(midB[j], "insert"))
                    j++
                }
            }
        }
        while (i < m) raw.add(HubDiffLine(midA[i++], "delete"))
        while (j < n) raw.add(HubDiffLine(midB[j++], "insert"))
    } else {
        // Fallback for very large files: emit deleted then inserted middle window.
        for (line in midA) raw.add(HubDiffLine(line, "delete"))
        for (line in midB) raw.add(HubDiffLine(line, "insert"))
    }

    for (i in a.size - suffix until a.size) raw.add(HubDiffLine(a[i], "unchanged"))
    return computeUnifiedRowsFromLines(raw, startLine = 1)
}

/** Fold unchanged runs into Hub Web-style `+N 行` expansion banners (3 lines context around changes). */
internal fun foldUnchangedDiffRows(
    rows: List<HubDiffRow.Line>,
    contextLines: Int = 3,
    minFoldCount: Int = 4,
    expandedBlockIds: Set<Int> = emptySet(),
): List<HubDiffRow> {
    if (rows.isEmpty()) return emptyList()
    val hasChanges = rows.any { it.kind != HubDiffRowKind.UNCHANGED }
    if (!hasChanges) return rows

    val out = ArrayList<HubDiffRow>(rows.size)
    var nextBlockId = 0
    var i = 0
    while (i < rows.size) {
        if (rows[i].kind != HubDiffRowKind.UNCHANGED) {
            out.add(rows[i])
            i++
            continue
        }
        val runStart = i
        while (i < rows.size && rows[i].kind == HubDiffRowKind.UNCHANGED) i++
        val runEnd = i // exclusive
        val atFileStart = runStart == 0
        val atFileEnd = runEnd == rows.size
        val keepLeading = if (atFileStart) 0 else contextLines
        val keepTrailing = if (atFileEnd) 0 else contextLines
        val hideStart = runStart + keepLeading
        val hideEnd = runEnd - keepTrailing
        val hideCount = hideEnd - hideStart
        if (hideCount >= minFoldCount) {
            val blockId = nextBlockId++
            for (k in runStart until hideStart) out.add(rows[k])
            if (blockId in expandedBlockIds) {
                for (k in hideStart until hideEnd) out.add(rows[k])
            } else {
                out.add(HubDiffRow.FoldBanner(blockId = blockId, hiddenLines = rows.subList(hideStart, hideEnd).toList()))
            }
            for (k in hideEnd until runEnd) out.add(rows[k])
        } else {
            for (k in runStart until runEnd) out.add(rows[k])
        }
    }
    return out
}

// ---------------------------------------------------------------------------
// File badge + compact diff stat composables matching Hub Web
// ---------------------------------------------------------------------------

internal fun hubFileBadgeSpec(path: String): Pair<String, Color>? {
    val ext = path.substringAfterLast('.', missingDelimiterValue = "").lowercase()
    return when (ext) {
        "ts", "tsx", "mts", "cts" -> "TS" to Color(0xFF3B82F6)
        "js", "jsx", "mjs", "cjs" -> "JS" to Color(0xFFE5C032)
        "kt", "kts" -> "KT" to Color(0xFFA97BFF)
        "java" -> "JV" to Color(0xFFEC8D4C)
        "py" -> "PY" to Color(0xFF5B9BD5)
        "go" -> "GO" to Color(0xFF4EC9B0)
        "rs" -> "RS" to Color(0xFFDEA584)
        "json" -> "{}" to Color(0xFFE5B567)
        "md", "mdx" -> "MD" to Color(0xFF8AB4F8)
        "sh", "bash", "zsh" -> "SH" to Color(0xFF63984F)
        "css", "scss" -> "#" to Color(0xFF56B6C2)
        "html", "xml", "svg" -> "<>" to Color(0xFFE4674C)
        "yml", "yaml", "toml" -> "CF" to Color(0xFFB594E6)
        else -> null
    }
}

@Composable
internal fun HubFileExtBadge(path: String, modifier: Modifier = Modifier) {
    val palette = LocalKeyCodePalette.current
    val spec = remember(path) { hubFileBadgeSpec(path) }
    Box(
        modifier = modifier.width(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (spec != null) {
            Text(
                text = spec.first,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.SansSerif,
                letterSpacing = (-0.4).sp,
                color = spec.second,
                maxLines = 1,
            )
        } else {
            MaterialSymbolPath(
                pathData = PATH_DRAFT_FILE,
                iconSize = 13.dp,
                color = palette.mutedText.copy(alpha = 0.75f),
            )
        }
    }
}

/** Exact port of Hub Web `A_c` (`data-testid="diff-line-count"`). */
@Composable
internal fun HubDiffLineCountPill(
    additions: Int,
    deletions: Int,
    fontSize: TextUnit = 12.sp,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val base = modifier
        .clip(RoundedCornerShape(6.dp))
        .let { m ->
            if (onClick != null) {
                m.clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 2.dp)
            } else {
                m
            }
        }
        .semantics { contentDescription = "+$additions -$deletions" }
    Row(
        modifier = base,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = "+$additions",
            fontSize = fontSize,
            fontWeight = FontWeight.Normal,
            color = HubDiffColors.StatAdd,
            maxLines = 1,
            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
        )
        Text(
            text = "-$deletions",
            fontSize = fontSize,
            fontWeight = FontWeight.Normal,
            color = HubDiffColors.StatDel,
            maxLines = 1,
            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
        )
    }
}

/**
 * Exact port of Hub Web inline `codeAction` tool row (`15_inline_edit_rows.png`):
 * `"Edited  TS calc.ts  +5 -5"` / `"Created  TS strings.ts  +12 -0"` / `"Deleted ..."`.
 */
@Composable
internal fun HubWebCodeActionRow(
    meta: HubCodeActionMeta,
    status: String,
    onOpenDiff: ((HubDiffRequest) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val isRunning = status == "running"
    val verb = when (meta.action) {
        "create" -> if (isRunning) "正在新建" else "已新建"
        "delete" -> if (isRunning) "正在删除" else "已删除"
        else -> if (isRunning) "正在编辑" else "已编辑"
    }
    val canOpen = onOpenDiff != null && !isRunning
    val openAction: (() -> Unit)? = if (canOpen) {
        {
            onOpenDiff?.invoke(
                HubDiffRequest.SingleEdit(
                    path = meta.path,
                    stepIndex = meta.stepIndex,
                    action = meta.action,
                    additions = meta.additions,
                    deletions = meta.deletions,
                    inlineDiffLines = meta.inlineDiffLines,
                ),
            )
        }
    } else {
        null
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 28.dp)
            .clip(RoundedCornerShape(6.dp))
            .let { m -> if (openAction != null) m.clickable(onClick = openAction) else m }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = verb,
            fontSize = 13.5.sp,
            color = if (status == "error") palette.danger else palette.mutedText,
            maxLines = 1,
        )
        HubFileExtBadge(meta.path)
        Text(
            text = meta.fileName,
            fontSize = 13.5.sp,
            color = palette.secondaryText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (!isRunning && (meta.additions > 0 || meta.deletions > 0 || meta.action != "delete")) {
            HubDiffLineCountPill(
                additions = meta.additions,
                deletions = meta.deletions,
                fontSize = 12.sp,
                onClick = openAction,
            )
        } else if (isRunning) {
            AgentStateDots(palette.mutedText.copy(alpha = 0.7f))
        }
    }
}

/**
 * Exact port of Hub Web `m2c` (`changed-files-card`, `11_demo_conv.png` / `12_card_expanded.png`):
 *  - Header: `"已更改 N 个文件  +18 -5  ›"` + right-aligned `"审查"` button with Material `difference` icon.
 *  - Expanded rows (`l2c`): file badge + filename + muted parent directory + right-aligned `+N -M`.
 *  - Fetches Hub's authoritative `GetTurnDiff(statsOnly=true)` once turn settles so counts match Web 1:1.
 */
@Composable
internal fun HubWebChangedFilesCard(
    actions: List<HubCodeActionMeta>,
    isTurnStreaming: Boolean,
    onOpenDiff: ((HubDiffRequest) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val fallbackEntries = remember(actions) { buildHubChangedFileEntries(actions) }
    if (fallbackEntries.isEmpty()) return

    val anchorStepIndex = remember(fallbackEntries) { fallbackEntries.maxOf { it.lastStepIndex } }
    val fetchStats = LocalFetchHubTurnDiffStats.current
    var serverStats by remember(anchorStepIndex) { mutableStateOf<HubTurnDiffResponse?>(null) }

    LaunchedEffect(anchorStepIndex, isTurnStreaming, fetchStats) {
        if (isTurnStreaming || fetchStats == null || anchorStepIndex < 0) return@LaunchedEffect
        val resp = fetchStats(anchorStepIndex)
        if (resp != null && resp.files.isNotEmpty()) serverStats = resp
    }

    val displayFiles = remember(serverStats, fallbackEntries) {
        val srv = serverStats
        if (srv != null && srv.files.isNotEmpty()) {
            srv.files.map { f ->
                val match = fallbackEntries.firstOrNull { it.path == f.path || it.uri == f.uri }
                HubChangedFileEntry(
                    path = f.path,
                    uri = f.uri,
                    action = match?.action ?: "edit",
                    additions = f.additions,
                    deletions = f.deletions,
                    lastStepIndex = match?.lastStepIndex ?: srv.stepIndex,
                )
            }
        } else {
            fallbackEntries
        }
    }
    val totalAdd = remember(serverStats, displayFiles) {
        serverStats?.totalAdditions ?: displayFiles.sumOf { it.additions }
    }
    val totalDel = remember(serverStats, displayFiles) {
        serverStats?.totalDeletions ?: displayFiles.sumOf { it.deletions }
    }

    var expanded by rememberSaveable("hub-changed-files:$anchorStepIndex:${fallbackEntries.first().path}") {
        mutableStateOf(false)
    }
    val chevronRotState = animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = MotionTokens.MicroSpring,
        label = "hub-cf-chev",
    )
    val palette = LocalKeyCodePalette.current
    val isDark = palette.canvas.luminance() < 0.5f
    val borderColor = HubDiffColors.cardBorder(isDark)
    val cardShape = RoundedCornerShape(12.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .clip(cardShape)
            .border(1.dp, borderColor, cardShape),
    ) {
        // Header (`changed-files-card-header`): pl-3 p-2 (12dp / 8dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { expanded = !expanded },
                )
                .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "已更改 ${displayFiles.size} 个文件",
                    fontSize = 14.sp,
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                HubDiffLineCountPill(
                    additions = totalAdd,
                    deletions = totalDel,
                    fontSize = 14.sp,
                )
                MaterialSymbolPath(
                    pathData = PATH_CHEVRON_RIGHT,
                    iconSize = 14.dp,
                    color = palette.mutedText,
                    modifier = Modifier.size(14.dp).graphicsLayer { rotationZ = chevronRotState.value },
                )
            }

            // Right button (`changed-files-card-review`): bg-muted border rounded-md px-1.5 py-0.5
            if (onOpenDiff != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(HubDiffColors.reviewButtonBg(isDark))
                        .border(1.dp, borderColor, RoundedCornerShape(6.dp))
                        .clickable {
                            onOpenDiff(
                                HubDiffRequest.TurnReview(
                                    stepIndex = anchorStepIndex,
                                    fallbackFiles = displayFiles,
                                    focusPath = null,
                                ),
                            )
                        }
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    MaterialSymbolPath(
                        pathData = PATH_DIFFERENCE,
                        iconSize = 13.5.dp,
                        color = palette.secondaryText.copy(alpha = 0.72f),
                    )
                    Text(
                        text = "审查",
                        fontSize = 13.5.sp,
                        color = palette.secondaryText,
                        maxLines = 1,
                    )
                }
            }
        }

        // Expanded file rows (`l2c`)
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(borderColor),
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    displayFiles.forEach { file ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 30.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .let { m ->
                                    if (onOpenDiff != null) {
                                        m.clickable {
                                            onOpenDiff(
                                                HubDiffRequest.TurnReview(
                                                    stepIndex = anchorStepIndex,
                                                    fallbackFiles = displayFiles,
                                                    focusPath = file.path,
                                                ),
                                            )
                                        }
                                    } else {
                                        m
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            HubFileExtBadge(file.path)
                            Text(
                                text = file.fileName,
                                fontSize = 13.5.sp,
                                color = palette.foreground.copy(alpha = 0.9f),
                                maxLines = 1,
                            )
                            if (file.parentDir.isNotBlank()) {
                                Text(
                                    text = file.parentDir,
                                    fontSize = 12.5.sp,
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                            HubDiffLineCountPill(
                                additions = file.additions,
                                deletions = file.deletions,
                                fontSize = 12.5.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}
