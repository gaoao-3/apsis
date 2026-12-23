package dev.keycode.app.service

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Display
import android.view.View
import kotlin.math.roundToInt

/**
 * KeyCode 屏幕刷新率策略：
 * - [Auto]：自适应高刷。Android 15+ (ARR / LTPO) 在触摸、滚动和转场时请求高刷档位，
 *   Android 8–14 在交互期间请求面板峰值刷新率；静置 1.2s 或省电模式自动回落以省电，不强锁显示模式。
 * - [System]：完全交给 Android / OEM 系统调度。
 */
enum class FrameRateMode(val key: String) {
    Auto("auto"),
    System("system"),
    ;

    companion object {
        fun fromKey(key: String?): FrameRateMode =
            entries.firstOrNull { it.key == key } ?: Auto
    }
}

internal data class DisplayModeSpec(
    val modeId: Int,
    val physicalWidth: Int,
    val physicalHeight: Int,
    val refreshRateHz: Float,
)

internal enum class FrameRateVote {
    SystemDefault,
    HighCategory,
    PreferredHz,
}

internal data class FrameRateDecision(
    val vote: FrameRateVote,
    val preferredRefreshRateHz: Float,
    val boostOnTouch: Boolean,
    val powerSavingsBalanced: Boolean,
)

internal fun resolveHighestRefreshRateForCurrentResolution(
    activeWidth: Int,
    activeHeight: Int,
    modes: List<DisplayModeSpec>,
): Float {
    val matching = modes.filter {
        it.physicalWidth == activeWidth && it.physicalHeight == activeHeight && it.refreshRateHz > 0f
    }
    return matching.maxOfOrNull { it.refreshRateHz }
        ?: modes.filter { it.refreshRateHz > 0f }.maxOfOrNull { it.refreshRateHz }
        ?: 60f
}

internal fun resolveFrameRateDecision(
    mode: FrameRateMode,
    sdkInt: Int,
    isPowerSaveMode: Boolean,
    isMotionActive: Boolean,
    maxRefreshRateHz: Float,
): FrameRateDecision {
    if (mode == FrameRateMode.System || isPowerSaveMode) {
        return FrameRateDecision(
            vote = FrameRateVote.SystemDefault,
            preferredRefreshRateHz = 0f,
            boostOnTouch = true,
            powerSavingsBalanced = true,
        )
    }

    if (sdkInt >= 35) {
        return FrameRateDecision(
            vote = if (isMotionActive) FrameRateVote.HighCategory else FrameRateVote.SystemDefault,
            preferredRefreshRateHz = 0f,
            boostOnTouch = true,
            powerSavingsBalanced = true,
        )
    }

    return if (isMotionActive && maxRefreshRateHz > 62f) {
        FrameRateDecision(
            vote = FrameRateVote.PreferredHz,
            preferredRefreshRateHz = maxRefreshRateHz,
            boostOnTouch = true,
            powerSavingsBalanced = true,
        )
    } else {
        FrameRateDecision(
            vote = FrameRateVote.SystemDefault,
            preferredRefreshRateHz = 0f,
            boostOnTouch = true,
            powerSavingsBalanced = true,
        )
    }
}

internal fun resolveEffectiveTargetRefreshRateHz(
    decision: FrameRateDecision,
    isPowerSaveMode: Boolean,
    maxRefreshRateHz: Float,
    currentDisplayRefreshRateHz: Float,
): Float {
    val safeCurrent = currentDisplayRefreshRateHz.coerceAtLeast(60f)
    if (isPowerSaveMode) return 60f
    return when (decision.vote) {
        FrameRateVote.HighCategory,
        FrameRateVote.PreferredHz -> maxRefreshRateHz.coerceAtLeast(60f)
        FrameRateVote.SystemDefault -> safeCurrent
    }
}

/**
 * Activity 级刷新率控制器，兼容 Android 8–16，零热路径分配。
 */
class DisplayFrameRateController(
    private val activity: Activity,
    private val onTargetRefreshRateChanged: ((Float) -> Unit)? = null,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val powerManager: PowerManager? =
        activity.getSystemService(Context.POWER_SERVICE) as? PowerManager

    private var mode: FrameRateMode = FrameRateMode.Auto
    private var motionActive: Boolean = false
    private var lastDecision: FrameRateDecision? = null
    private var lastReportedTargetHz: Float = 0f
    private var receiverRegistered: Boolean = false

    private val idleRelaxRunnable = Runnable {
        if (motionActive) {
            motionActive = false
            apply()
        }
    }

    private val powerSaveReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) {
                apply()
            }
        }
    }

    fun start() {
        if (!receiverRegistered) {
            val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.registerReceiver(powerSaveReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                activity.registerReceiver(powerSaveReceiver, filter)
            }
            receiverRegistered = true
        }
        apply()
    }

    fun stop() {
        handler.removeCallbacks(idleRelaxRunnable)
        motionActive = false
        if (receiverRegistered) {
            runCatching { activity.unregisterReceiver(powerSaveReceiver) }
            receiverRegistered = false
        }
    }

    fun setMode(nextMode: FrameRateMode) {
        if (mode == nextMode && lastDecision != null) return
        mode = nextMode
        if (mode == FrameRateMode.System) {
            handler.removeCallbacks(idleRelaxRunnable)
            motionActive = false
        }
        apply()
    }

    fun notifyMotionActive() {
        if (mode != FrameRateMode.Auto) return
        handler.removeCallbacks(idleRelaxRunnable)
        handler.postDelayed(idleRelaxRunnable, IDLE_RELAX_DELAY_MS)
        if (!motionActive) {
            motionActive = true
            apply()
        }
    }

    fun apply() {
        val window = activity.window ?: return
        val maxHz = detectMaxRefreshRateHz(activity)
        val powerSave = powerManager?.isPowerSaveMode == true
        val decision = resolveFrameRateDecision(
            mode = mode,
            sdkInt = Build.VERSION.SDK_INT,
            isPowerSaveMode = powerSave,
            isMotionActive = motionActive,
            maxRefreshRateHz = maxHz,
        )
        val effectiveTargetHz = resolveEffectiveTargetRefreshRateHz(
            decision = decision,
            isPowerSaveMode = powerSave,
            maxRefreshRateHz = maxHz,
            currentDisplayRefreshRateHz = detectCurrentRefreshRateHz(activity),
        )
        if (effectiveTargetHz != lastReportedTargetHz) {
            lastReportedTargetHz = effectiveTargetHz
            onTargetRefreshRateChanged?.invoke(effectiveTargetHz)
        }
        if (decision == lastDecision) return
        lastDecision = decision

        val attrs = window.attributes
        var attrsChanged = false
        if (attrs.preferredDisplayModeId != 0) {
            attrs.preferredDisplayModeId = 0
            attrsChanged = true
        }
        if (attrs.preferredRefreshRate != decision.preferredRefreshRateHz) {
            attrs.preferredRefreshRate = decision.preferredRefreshRateHz
            attrsChanged = true
        }
        if (attrsChanged) {
            window.attributes = attrs
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            window.setFrameRateBoostOnTouchEnabled(decision.boostOnTouch)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            window.setFrameRatePowerSavingsBalanced(decision.powerSavingsBalanced)
            val requested = when (decision.vote) {
                FrameRateVote.HighCategory -> View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
                FrameRateVote.SystemDefault,
                FrameRateVote.PreferredHz -> View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT
            }
            window.decorView.setRequestedFrameRate(requested)
        }
    }

    companion object {
        private const val IDLE_RELAX_DELAY_MS = 1_200L

        fun detectMaxRefreshRateHz(context: Context): Float {
            val display: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching { context.display }.getOrNull()
            } else {
                @Suppress("DEPRECATION")
                (context.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager)?.defaultDisplay
            }
            display ?: return 60f
            val active = display.mode
            val specs = display.supportedModes.map {
                DisplayModeSpec(
                    modeId = it.modeId,
                    physicalWidth = it.physicalWidth,
                    physicalHeight = it.physicalHeight,
                    refreshRateHz = it.refreshRate,
                )
            }
            return resolveHighestRefreshRateForCurrentResolution(
                activeWidth = active.physicalWidth,
                activeHeight = active.physicalHeight,
                modes = specs,
            )
        }

        fun detectCurrentRefreshRateHz(context: Context): Float {
            val display: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching { context.display }.getOrNull()
            } else {
                @Suppress("DEPRECATION")
                (context.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager)?.defaultDisplay
            }
            val hz = display?.refreshRate ?: 60f
            return if (hz > 0f) hz else 60f
        }

        fun formatPeakHzBadge(context: Context): String {
            val hz = detectMaxRefreshRateHz(context).roundToInt().coerceAtLeast(60)
            return "$hz Hz"
        }
    }
}
