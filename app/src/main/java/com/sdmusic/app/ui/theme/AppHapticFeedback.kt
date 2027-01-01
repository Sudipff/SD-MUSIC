package com.sdmusic.app.ui.theme

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.sdmusic.app.data.prefs.MusicPreferencesRepository
import kotlin.math.roundToInt

/**
 * App-wide intensity-aware [HapticFeedback] implementation backed by [Vibrator] /
 * [VibrationEffect.createOneShot] (API 26+). When [enabledProvider] returns false,
 * all haptic feedback across navigation, search, player gestures, and controls is muted.
 */
internal class AppHapticFeedback(
    private val context: Context,
    private val view: View,
    private val enabledProvider: () -> Boolean,
    private val intensityProvider: () -> Float
) : HapticFeedback {

    private val vibrator: Vibrator? by lazy { resolveVibrator(context.applicationContext) }

    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        if (!enabledProvider()) return
        val intensity = MusicPreferencesRepository.normalizeVibrationIntensity(intensityProvider())
        val vib = vibrator
        if (vib != null && vib.hasVibrator()) {
            val effect = buildVibrationEffect(
                hapticFeedbackType = hapticFeedbackType,
                intensity = intensity,
                supportsAmplitudeControl = vib.hasAmplitudeControl()
            )
            val vibrated = runCatching {
                vib.vibrate(effect)
                true
            }.getOrDefault(false)
            if (vibrated) return
        }
        val constant = when (hapticFeedbackType) {
            HapticFeedbackType.LongPress -> HapticFeedbackConstants.LONG_PRESS
            HapticFeedbackType.TextHandleMove -> HapticFeedbackConstants.TEXT_HANDLE_MOVE
            else -> HapticFeedbackConstants.CLOCK_TICK
        }
        runCatching { view.performHapticFeedback(constant) }
    }

    companion object {
        internal fun buildVibrationEffect(
            hapticFeedbackType: HapticFeedbackType,
            intensity: Float,
            supportsAmplitudeControl: Boolean
        ): VibrationEffect {
            val safeIntensity = MusicPreferencesRepository.normalizeVibrationIntensity(intensity)
            val isLongPress = hapticFeedbackType == HapticFeedbackType.LongPress
            val durationMs = if (isLongPress) {
                (24f + 32f * safeIntensity).roundToInt().toLong()
            } else {
                (10f + 16f * safeIntensity).roundToInt().toLong()
            }
            val amplitude = if (supportsAmplitudeControl) {
                val scale = if (isLongPress) 1.0f else 0.78f
                (255f * safeIntensity * scale).roundToInt().coerceIn(15, 255)
            } else {
                VibrationEffect.DEFAULT_AMPLITUDE
            }
            return VibrationEffect.createOneShot(durationMs, amplitude)
        }

        private fun resolveVibrator(context: Context): Vibrator? {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator ?: context.getSystemService(Vibrator::class.java)
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Vibrator::class.java)
                    ?: @Suppress("DEPRECATION") (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)
            }
        }
    }
}

@Composable
fun rememberAppHapticFeedback(
    enabled: Boolean,
    intensity: Float
): HapticFeedback {
    val context = LocalContext.current
    val view = LocalView.current
    val currentEnabled by rememberUpdatedState(enabled)
    val currentIntensity by rememberUpdatedState(intensity)
    return remember(context, view) {
        AppHapticFeedback(
            context = context,
            view = view,
            enabledProvider = { currentEnabled },
            intensityProvider = { currentIntensity }
        )
    }
}
