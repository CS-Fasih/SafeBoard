package io.github.csfasih.safeboard.ime

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import io.github.csfasih.safeboard.data.Prefs
import io.github.csfasih.safeboard.layout.Code

/** Sound and vibration on key press. */
class Feedback(context: Context, private val prefs: Prefs) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)

    fun press(view: View, code: Int) {
        if (prefs.haptic) {
            val strength = prefs.hapticStrength
            if (strength <= 0 || vibrator?.hasVibrator() != true) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            else vibrator.vibrate(VibrationEffect.createOneShot(strength.toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
        }
        if (prefs.sound && audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            val effect = when (code) {
                Code.DELETE -> AudioManager.FX_KEYPRESS_DELETE
                Code.ENTER -> AudioManager.FX_KEYPRESS_RETURN
                Code.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
                else -> AudioManager.FX_KEYPRESS_STANDARD
            }
            audio.playSoundEffect(effect, prefs.soundVolume / 100f)
        }
    }

    fun tick(view: View) {
        if (prefs.haptic) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
}
