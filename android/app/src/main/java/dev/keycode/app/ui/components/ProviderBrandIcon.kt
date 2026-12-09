package dev.keycode.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.keycode.app.R
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.theme.LocalKeyCodePalette

@Immutable
enum class ModelProviderBrand(
    @DrawableRes val drawableRes: Int,
    @DrawableRes val pixelDrawableRes: Int,
    val displayName: String,
    val brandColor: Color,
    val isAdaptiveInk: Boolean = false,
) {
    GEMINI(R.drawable.ic_provider_gemini, R.drawable.ic_px_provider_gemini, "Google Gemini", Color(0xFF4285F4)),
    ANTHROPIC(R.drawable.ic_provider_anthropic, R.drawable.ic_px_provider_anthropic, "Anthropic Claude", Color(0xFFD97757)),
    OPENAI(R.drawable.ic_provider_openai, R.drawable.ic_px_provider_openai, "OpenAI", Color(0xFF10A37F)),
    ANTIGRAVITY(R.drawable.ic_provider_antigravity, R.drawable.ic_px_provider_antigravity, "Antigravity", Color(0xFF7C9BFF)),
    DEEPSEEK(R.drawable.ic_provider_deepseek, R.drawable.ic_px_provider_deepseek, "DeepSeek", Color(0xFF4D6BFE)),
    XAI(R.drawable.ic_provider_xai, R.drawable.ic_px_provider_xai, "xAI Grok", Color(0xFFE8EAED), isAdaptiveInk = true),
    QWEN(R.drawable.ic_provider_qwen, R.drawable.ic_px_provider_qwen, "Qwen 通义千问", Color(0xFF615CED)),
    KIMI(R.drawable.ic_provider_kimi, R.drawable.ic_px_provider_kimi, "Kimi / Moonshot", Color(0xFF3B82F6)),
    ZHIPU(R.drawable.ic_provider_zhipu, R.drawable.ic_px_provider_zhipu, "智谱 GLM", Color(0xFF3859FF)),
    MINIMAX(R.drawable.ic_provider_minimax, R.drawable.ic_px_provider_minimax, "MiniMax", Color(0xFFF23F5B)),
    DOUBAO(R.drawable.ic_provider_doubao, R.drawable.ic_px_provider_doubao, "豆包 / 火山方舟", Color(0xFF3370FF)),
    META(R.drawable.ic_provider_meta, R.drawable.ic_px_provider_meta, "Meta Llama", Color(0xFF0668E1)),
    MISTRAL(R.drawable.ic_provider_mistral, R.drawable.ic_px_provider_mistral, "Mistral AI", Color(0xFFFF8205)),
    OPENROUTER(R.drawable.ic_provider_openrouter, R.drawable.ic_px_provider_openrouter, "OpenRouter", Color(0xFF6467F2)),
    OLLAMA(R.drawable.ic_provider_ollama, R.drawable.ic_px_provider_ollama, "Ollama 本地", Color(0xFFE8EAED), isAdaptiveInk = true),
    CUSTOM(R.drawable.ic_provider_custom, R.drawable.ic_px_provider_custom, "自定义 API", Color(0xFF34A853)),
}

/**
 * 根据 KeyCode 的 provider / modelId / engine 自动匹配 16 家主流模型提供商 SVG 品牌标。
 * 优先识别模型家族（如 agy 下跑 Claude 展示 Claude 标、跑 Gemini 展示 Gemini 标），
 * 其次按 provider / API 协议匹配，最终优雅回退至 Antigravity 或自定义中转标。
 */
fun resolveModelProviderBrand(
    provider: String?,
    modelId: String? = null,
    engine: String? = null,
): ModelProviderBrand {
    val m = modelId.orEmpty().trim().lowercase()
    val p = provider.orEmpty().trim().lowercase()
    val e = engine.orEmpty().trim().lowercase()

    fun matchText(s: String): ModelProviderBrand? {
        if (s.isBlank()) return null
        return when {
            s.contains("deepseek") -> ModelProviderBrand.DEEPSEEK
            s.contains("claude") || s.contains("anthropic") -> ModelProviderBrand.ANTHROPIC
            s.contains("gemini") || s.contains("gemma") || s.contains("google") || s.contains("vertex") -> ModelProviderBrand.GEMINI
            s.contains("openai") || s.contains("gpt-") || s.contains("gpt4") || s.contains("gpt5") ||
                s.contains("codex") || s.startsWith("o1") || s.startsWith("o3") || s.startsWith("o4") ||
                s.contains("/o1") || s.contains("/o3") || s.contains("/o4") -> ModelProviderBrand.OPENAI
            s.contains("grok") || s.contains("xai") || s.contains("x-ai") -> ModelProviderBrand.XAI
            s.contains("qwen") || s.contains("qwq") || s.contains("dashscope") || s.contains("tongyi") || s.contains("alibaba") -> ModelProviderBrand.QWEN
            s.contains("kimi") || s.contains("moonshot") -> ModelProviderBrand.KIMI
            s.contains("glm") || s.contains("zhipu") || s.contains("bigmodel") || s.contains("chatglm") -> ModelProviderBrand.ZHIPU
            s.contains("minimax") || s.contains("abab") -> ModelProviderBrand.MINIMAX
            s.contains("doubao") || s.contains("volc") || s.contains("bytedance") || s.contains("ark") -> ModelProviderBrand.DOUBAO
            s.contains("llama") || s.contains("meta") -> ModelProviderBrand.META
            s.contains("mistral") || s.contains("codestral") || s.contains("mixtral") || s.contains("pixtral") -> ModelProviderBrand.MISTRAL
            s.contains("openrouter") -> ModelProviderBrand.OPENROUTER
            s.contains("ollama") || s.contains("lmstudio") || s.contains("vllm") || s == "local" -> ModelProviderBrand.OLLAMA
            s == "agy" || s.contains("antigravity") -> ModelProviderBrand.ANTIGRAVITY
            else -> null
        }
    }

    // 1. 先查 modelId（精确反映当前运行的底层模型品牌，例如 agy 下的 Gemini / Claude 或 OpenRouter 下的模型）
    matchText(m)?.let { return it }
    // 2. 再查 provider 标识
    matchText(p)?.let { return it }
    // 3. 若明确是已知引擎且未选定具体模型，展示对应品牌标
    if (e == "claude") return ModelProviderBrand.ANTHROPIC
    if (e == "codex") return ModelProviderBrand.OPENAI
    if (e == "agy" || p == "agy") return ModelProviderBrand.ANTIGRAVITY
    return ModelProviderBrand.CUSTOM
}

@Composable
fun ProviderBrandIcon(
    provider: String?,
    modelId: String? = null,
    engine: String? = null,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    monochrome: Boolean = false,
    tintOverride: Color? = null,
    contentDescription: String? = null,
) {
    val brand = resolveModelProviderBrand(provider = provider, modelId = modelId, engine = engine)
    ProviderBrandIcon(
        brand = brand,
        modifier = modifier,
        size = size,
        monochrome = monochrome,
        tintOverride = tintOverride,
        contentDescription = contentDescription,
    )
}

@Composable
fun ProviderBrandIcon(
    brand: ModelProviderBrand,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    monochrome: Boolean = false,
    tintOverride: Color? = null,
    contentDescription: String? = null,
) {
    val palette = LocalKeyCodePalette.current
    val isRetro = LocalUiMaterialStyle.current == UiMaterialStyle.RETRO_LCD
    val resolvedRes = if (isRetro) brand.pixelDrawableRes else brand.drawableRes
    val resolvedTint =
        when {
            tintOverride != null -> tintOverride
            monochrome || brand.isAdaptiveInk -> palette.foreground
            else -> Color.Unspecified
        }
    Icon(
        painter = painterResource(id = resolvedRes),
        contentDescription = contentDescription,
        tint = resolvedTint,
        modifier = modifier.size(size),
    )
}

/**
 * 模型切换器与渠道设置卡片专用的 28dp 托底品牌徽标。
 */
@Composable
fun ProviderBrandBadge(
    provider: String?,
    modelId: String? = null,
    engine: String? = null,
    modifier: Modifier = Modifier,
    containerSize: Dp = 28.dp,
    iconSize: Dp = 17.dp,
) {
    val palette = LocalKeyCodePalette.current
    val style = LocalUiMaterialStyle.current
    val isRetro = style == UiMaterialStyle.RETRO_LCD
    val isHakimi = style == UiMaterialStyle.ANIME_HAKIMI
    val hakimi = hakimiTokens(dark = palette.canvas.red * 0.299f + palette.canvas.green * 0.587f + palette.canvas.blue * 0.114f < 0.18f)
    val corner = when {
        isRetro -> 5.dp
        isHakimi -> 10.dp
        else -> 9.dp
    }
    Box(
        modifier =
            modifier
                .size(containerSize)
                .clip(RoundedCornerShape(corner))
                .background(palette.cardAlt.copy(alpha = if (isRetro || isHakimi) 1f else 0.85f))
                .border(
                    width = when {
                        isHakimi -> 1.4.dp
                        isRetro -> 1.25.dp
                        else -> 0.75.dp
                    },
                    color = if (isHakimi) hakimi.inkOutline else palette.border,
                    shape = RoundedCornerShape(corner),
                ),
        contentAlignment = Alignment.Center,
    ) {
        ProviderBrandIcon(
            provider = provider,
            modelId = modelId,
            engine = engine,
            size = iconSize,
        )
    }
}

@DrawableRes
internal fun mapToRetroPixelIcon(@DrawableRes resId: Int): Int = when (resId) {
    R.drawable.ic_apsis_mark -> R.drawable.ic_px_apsis_mark
    R.drawable.ic_kc_pi_agent -> R.drawable.ic_px_pi_agent
    R.drawable.ic_kc_agy_agent -> R.drawable.ic_px_provider_antigravity
    R.drawable.ic_kc_menu -> R.drawable.ic_px_menu
    R.drawable.ic_kc_folder -> R.drawable.ic_px_folder
    R.drawable.ic_kc_git_branch -> R.drawable.ic_px_git_branch
    R.drawable.ic_kc_git_diff, R.drawable.ic_tree_git -> R.drawable.ic_px_diff
    R.drawable.ic_kc_new_chat -> R.drawable.ic_px_new_chat
    R.drawable.ic_kc_search, R.drawable.ic_tree_search -> R.drawable.ic_px_search
    R.drawable.ic_kc_copy -> R.drawable.ic_px_copy
    R.drawable.ic_kc_send_up -> R.drawable.ic_px_send
    R.drawable.ic_kc_stop -> R.drawable.ic_px_stop
    R.drawable.ic_kc_mic -> R.drawable.ic_px_mic
    R.drawable.ic_kc_plus -> R.drawable.ic_px_plus
    R.drawable.ic_kc_bolt -> R.drawable.ic_px_bolt
    R.drawable.ic_kc_thinking, R.drawable.ic_tree_thinking -> R.drawable.ic_px_thinking
    R.drawable.ic_kc_host -> R.drawable.ic_px_host
    R.drawable.ic_kc_usage -> R.drawable.ic_px_usage
    R.drawable.ic_kc_globe, R.drawable.ic_browser_globe, R.drawable.ic_tree_web -> R.drawable.ic_px_web
    R.drawable.ic_kc_terminal, R.drawable.ic_tree_terminal, R.drawable.ic_terminal_prompt -> R.drawable.ic_px_terminal
    R.drawable.ic_kc_file_code -> R.drawable.ic_px_file_code
    R.drawable.ic_tree_file_read -> R.drawable.ic_px_file_read
    R.drawable.ic_tree_file_edit -> R.drawable.ic_px_file_edit
    R.drawable.ic_tree_todo, R.drawable.ic_tree_task -> R.drawable.ic_px_todo
    R.drawable.ic_tree_subagent -> R.drawable.ic_px_subagent
    R.drawable.ic_tree_tool -> R.drawable.ic_px_tool
    R.drawable.ic_tree_graph -> R.drawable.ic_px_diagram
    R.drawable.ic_kc_spark, R.drawable.ic_sparkles_gradient -> R.drawable.ic_px_spark
    R.drawable.ic_kc_bell -> R.drawable.ic_px_bell
    else -> resId
}

@DrawableRes
internal fun mapToHakimiAnimeIcon(@DrawableRes resId: Int): Int = when (resId) {
    R.drawable.ic_apsis_mark -> R.drawable.ic_hk_apsis_mark
    R.drawable.ic_kc_pi_agent -> R.drawable.ic_hk_pi_agent
    R.drawable.ic_kc_agy_agent -> R.drawable.ic_hk_agy_agent
    R.drawable.ic_kc_menu -> R.drawable.ic_hk_menu
    R.drawable.ic_kc_folder -> R.drawable.ic_hk_folder
    R.drawable.ic_kc_git_branch -> R.drawable.ic_hk_git_branch
    R.drawable.ic_kc_git_diff, R.drawable.ic_tree_git -> R.drawable.ic_hk_git_diff
    R.drawable.ic_kc_new_chat -> R.drawable.ic_hk_new_chat
    R.drawable.ic_kc_search, R.drawable.ic_tree_search -> R.drawable.ic_hk_search
    R.drawable.ic_kc_copy -> R.drawable.ic_hk_copy
    R.drawable.ic_kc_send_up -> R.drawable.ic_hk_send
    R.drawable.ic_kc_stop -> R.drawable.ic_hk_stop
    R.drawable.ic_kc_mic -> R.drawable.ic_hk_mic
    R.drawable.ic_kc_plus -> R.drawable.ic_hk_plus
    R.drawable.ic_kc_bolt -> R.drawable.ic_hk_bolt
    R.drawable.ic_kc_at -> R.drawable.ic_hk_at
    R.drawable.ic_kc_play -> R.drawable.ic_hk_play
    R.drawable.ic_kc_thinking, R.drawable.ic_tree_thinking -> R.drawable.ic_hk_thinking
    R.drawable.ic_kc_host -> R.drawable.ic_hk_host
    R.drawable.ic_kc_usage -> R.drawable.ic_hk_usage
    R.drawable.ic_kc_globe, R.drawable.ic_browser_globe, R.drawable.ic_tree_web -> R.drawable.ic_hk_web
    R.drawable.ic_kc_terminal, R.drawable.ic_tree_terminal, R.drawable.ic_terminal_prompt -> R.drawable.ic_hk_terminal
    R.drawable.ic_kc_file_code -> R.drawable.ic_hk_file_code
    R.drawable.ic_tree_file_read -> R.drawable.ic_hk_file_read
    R.drawable.ic_tree_file_edit -> R.drawable.ic_hk_file_edit
    R.drawable.ic_tree_todo, R.drawable.ic_tree_task -> R.drawable.ic_hk_todo
    R.drawable.ic_tree_subagent -> R.drawable.ic_hk_subagent
    R.drawable.ic_tree_tool -> R.drawable.ic_hk_tool
    R.drawable.ic_tree_graph -> R.drawable.ic_hk_graph
    R.drawable.ic_kc_spark, R.drawable.ic_sparkles_gradient -> R.drawable.ic_hk_spark
    R.drawable.ic_kc_bell -> R.drawable.ic_hk_bell
    R.drawable.ic_px_back -> R.drawable.ic_hk_back
    R.drawable.ic_px_home -> R.drawable.ic_hk_home
    R.drawable.ic_px_settings -> R.drawable.ic_hk_settings
    else -> resId
}

/** 34 枚「哈基米赛璐璐双色高光」纯矢量星穹猫耳图标全集（原生多色赛璐璐渲染，不覆盖为单色）。 */
private val HAKIMI_CEL_ICON_SET: Set<Int> = setOf(
    R.drawable.ic_hk_apsis_mark,
    R.drawable.ic_hk_pi_agent,
    R.drawable.ic_hk_agy_agent,
    R.drawable.ic_hk_menu,
    R.drawable.ic_hk_folder,
    R.drawable.ic_hk_git_branch,
    R.drawable.ic_hk_git_diff,
    R.drawable.ic_hk_new_chat,
    R.drawable.ic_hk_search,
    R.drawable.ic_hk_copy,
    R.drawable.ic_hk_send,
    R.drawable.ic_hk_stop,
    R.drawable.ic_hk_mic,
    R.drawable.ic_hk_plus,
    R.drawable.ic_hk_bolt,
    R.drawable.ic_hk_at,
    R.drawable.ic_hk_play,
    R.drawable.ic_hk_thinking,
    R.drawable.ic_hk_host,
    R.drawable.ic_hk_usage,
    R.drawable.ic_hk_web,
    R.drawable.ic_hk_terminal,
    R.drawable.ic_hk_file_code,
    R.drawable.ic_hk_file_read,
    R.drawable.ic_hk_file_edit,
    R.drawable.ic_hk_todo,
    R.drawable.ic_hk_subagent,
    R.drawable.ic_hk_tool,
    R.drawable.ic_hk_graph,
    R.drawable.ic_hk_spark,
    R.drawable.ic_hk_bell,
    R.drawable.ic_hk_back,
    R.drawable.ic_hk_home,
    R.drawable.ic_hk_settings,
)

fun isHakimiCelIconRes(@DrawableRes resId: Int): Boolean = resId in HAKIMI_CEL_ICON_SET

/**
 * 解析 KcIcon 的最终 tint：
 * 哈基米主题下的 34 枚星穹猫耳 SVG 图标自带赛璐璐双色填充 + 白色高光 + 宝石星芒，
 * 返回 Color.Unspecified 保留原生多色渲染（透明度仍通过 Modifier.alpha 忠实继承）。
 */
fun resolveHakimiIconTint(
    @DrawableRes resolvedRes: Int,
    requestedTint: Color,
    style: UiMaterialStyle,
): Color =
    if (style == UiMaterialStyle.ANIME_HAKIMI && isHakimiCelIconRes(resolvedRes)) {
        Color.Unspecified
    } else {
        requestedTint
    }

@Composable
fun KcIcon(
    @DrawableRes resId: Int,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    tint: Color = LocalKeyCodePalette.current.foreground,
) {
    val style = LocalUiMaterialStyle.current
    val resolvedRes = when (style) {
        UiMaterialStyle.RETRO_LCD -> mapToRetroPixelIcon(resId)
        UiMaterialStyle.ANIME_HAKIMI -> mapToHakimiAnimeIcon(resId)
        else -> resId
    }
    val effectiveTint = resolveHakimiIconTint(resolvedRes = resolvedRes, requestedTint = tint, style = style)
    val preserveAlpha =
        effectiveTint == Color.Unspecified && tint != Color.Unspecified && tint.alpha < 0.99f
    Icon(
        painter = painterResource(id = resolvedRes),
        contentDescription = contentDescription,
        tint = effectiveTint,
        modifier = modifier
            .size(size)
            .then(if (preserveAlpha) Modifier.alpha(tint.alpha) else Modifier),
    )
}
