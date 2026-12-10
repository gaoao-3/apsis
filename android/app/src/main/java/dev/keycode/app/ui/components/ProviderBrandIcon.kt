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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.keycode.app.R
import dev.keycode.app.ui.theme.LocalKeyCodePalette

@Immutable
enum class ModelProviderBrand(
    @DrawableRes val drawableRes: Int,
    val displayName: String,
    val brandColor: Color,
    val isAdaptiveInk: Boolean = false,
) {
    GEMINI(R.drawable.ic_provider_gemini, "Google Gemini", Color(0xFF4285F4)),
    ANTHROPIC(R.drawable.ic_provider_anthropic, "Anthropic Claude", Color(0xFFD97757)),
    OPENAI(R.drawable.ic_provider_openai, "OpenAI", Color(0xFF10A37F)),
    ANTIGRAVITY(R.drawable.ic_provider_antigravity, "Antigravity", Color(0xFF7C9BFF)),
    DEEPSEEK(R.drawable.ic_provider_deepseek, "DeepSeek", Color(0xFF4D6BFE)),
    XAI(R.drawable.ic_provider_xai, "xAI Grok", Color(0xFFE8EAED), isAdaptiveInk = true),
    QWEN(R.drawable.ic_provider_qwen, "Qwen 通义千问", Color(0xFF615CED)),
    KIMI(R.drawable.ic_provider_kimi, "Kimi / Moonshot", Color(0xFF3B82F6)),
    ZHIPU(R.drawable.ic_provider_zhipu, "智谱 GLM", Color(0xFF3859FF)),
    MINIMAX(R.drawable.ic_provider_minimax, "MiniMax", Color(0xFFF23F5B)),
    DOUBAO(R.drawable.ic_provider_doubao, "豆包 / 火山方舟", Color(0xFF3370FF)),
    META(R.drawable.ic_provider_meta, "Meta Llama", Color(0xFF0668E1)),
    MISTRAL(R.drawable.ic_provider_mistral, "Mistral AI", Color(0xFFFF8205)),
    OPENROUTER(R.drawable.ic_provider_openrouter, "OpenRouter", Color(0xFF6467F2)),
    OLLAMA(R.drawable.ic_provider_ollama, "Ollama 本地", Color(0xFFE8EAED), isAdaptiveInk = true),
    CUSTOM(R.drawable.ic_provider_custom, "自定义 API", Color(0xFF34A853)),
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
    val resolvedTint =
        when {
            tintOverride != null -> tintOverride
            monochrome || brand.isAdaptiveInk -> palette.foreground
            else -> Color.Unspecified
        }
    Icon(
        painter = painterResource(id = brand.drawableRes),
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
    val corner = 9.dp
    Box(
        modifier =
            modifier
                .size(containerSize)
                .clip(RoundedCornerShape(corner))
                .background(palette.cardAlt.copy(alpha = 0.85f))
                .border(
                    width = 0.75.dp,
                    color = palette.border,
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

@Composable
fun KcIcon(
    @DrawableRes resId: Int,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    tint: Color = LocalKeyCodePalette.current.foreground,
) {
    val iconSlot = drawableResToThemePackIconSlot(resId)
    if (iconSlot != null) {
        ThemePackIconOrFallback(
            slot = iconSlot,
            size = size,
            tint = tint,
            contentDescription = contentDescription,
            modifier = modifier,
        ) {
            Icon(
                painter = painterResource(id = resId),
                contentDescription = contentDescription,
                tint = tint,
                modifier = modifier.size(size),
            )
        }
    } else {
        Icon(
            painter = painterResource(id = resId),
            contentDescription = contentDescription,
            tint = tint,
            modifier = modifier.size(size),
        )
    }
}
