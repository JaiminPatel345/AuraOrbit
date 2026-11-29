package dev.jaimin.auraorbit;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

/**
 * Centralizes subtle tactile feedback for widget sphere opens and icon raycast hits.
 *
 * <p>Uses {@link Vibrator} / {@link VibratorManager} rather than {@code View.performHapticFeedback}
 * so haptics work identically in {@link SphereModeActivity} and {@link MyWallpaperService}
 * (even when the optional gesture-blocking overlay {@code View} is not attached).
 */
public final class HapticHelper {

    public static final String PREF_HAPTIC_FEEDBACK = "pref_haptic_feedback";

    private HapticHelper() {}

    /**
     * Returns {@code true} only when both the AuraOrbit master toggle and the
     * Android system touch-feedback setting are enabled.
     */
    public static boolean isEnabled(@Nullable Context context) {
        if (context == null) return false;
        boolean appEnabled = PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(PREF_HAPTIC_FEEDBACK, true);
        if (!appEnabled) return false;

        try {
            return Settings.System.getInt(
                    context.getContentResolver(),
                    Settings.System.HAPTIC_FEEDBACK_ENABLED,
                    1) == 1;
        } catch (Exception ignored) {
            return true;
        }
    }

    /** Crisp click when opening a widget-launched group sphere. */
    public static void tickSphereOpen(@Nullable Context context) {
        vibratePredefined(context, VibrationEffect.EFFECT_CLICK);
    }

    /** Light keyboard-like tick when a tap raycast hits an app icon. */
    public static void tickIconHit(@Nullable Context context) {
        vibratePredefined(context, VibrationEffect.EFFECT_TICK);
    }

    private static void vibratePredefined(@Nullable Context context, int effectId) {
        if (!isEnabled(context)) return;

        try {
            Vibrator vibrator = getVibrator(context);
            if (vibrator == null || !vibrator.hasVibrator()) return;

            VibrationEffect effect = VibrationEffect.createPredefined(effectId);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                VibrationAttributes attrs = new VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_TOUCH)
                        .build();
                vibrator.vibrate(effect, attrs);
            } else {
                @SuppressWarnings("deprecation")
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build();
                vibrator.vibrate(effect, attrs);
            }
        } catch (Exception ignored) {
            // Haptics are strictly non-essential; never disrupt launch or rendering.
        }
    }

    @Nullable
    private static Vibrator getVibrator(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibratorManager vm = (VibratorManager) context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            return vm != null ? vm.getDefaultVibrator() : null;
        }
        return context.getSystemService(Vibrator.class);
    }
}
