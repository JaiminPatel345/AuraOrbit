package dev.jaimin.auraorbit;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

/**
 * Centralizes subtle tactile feedback for widget sphere opens and icon raycast hits.
 *
 * <p>Prefers {@link View#performHapticFeedback(int, int)} when an attached {@link View} is
 * available (such as {@link SphereModeActivity} or {@link MyWallpaperService}'s overlay) so
 * OEM haptic waveforms (e.g. Samsung {@code SemHaptic}) are used and foreground checks succeed.
 * Falls back to {@link Vibrator} / {@link VibratorManager} when no {@link View} is attached
 * (e.g. {@link MyWallpaperService} without gesture-blocking overlay).
 */
public final class HapticHelper {

    public static final String PREF_HAPTIC_FEEDBACK = "pref_haptic_feedback";

    private static final long OPEN_PULSE_MS = 30L;
    private static final int OPEN_AMPLITUDE = 220;
    private static final long TICK_PULSE_MS = 25L;
    private static final int TICK_AMPLITUDE = 200;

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
    public static void tickSphereOpen(@Nullable View view, @Nullable Context context) {
        trigger(view, context, OPEN_PULSE_MS, OPEN_AMPLITUDE);
    }

    /** Light keyboard-like tick when a tap raycast hits an app icon. */
    public static void tickIconHit(@Nullable View view, @Nullable Context context) {
        trigger(view, context, TICK_PULSE_MS, TICK_AMPLITUDE);
    }

    private static void trigger(@Nullable View view, @Nullable Context context, long durationMs, int amplitude) {
        Context ctx = context != null ? context : (view != null ? view.getContext() : null);
        if (!isEnabled(ctx)) return;

        if (view != null) {
            view.post(() -> view.performHapticFeedback(
                    HapticFeedbackConstants.KEYBOARD_TAP,
                    HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING));
            return;
        }

        vibrateOneShot(ctx, durationMs, amplitude);
    }

    private static void vibrateOneShot(@Nullable Context context, long durationMs, int amplitude) {
        if (context == null) return;
        try {
            Vibrator vibrator = getVibrator(context);
            if (vibrator == null || !vibrator.hasVibrator()) return;

            int resolvedAmplitude = vibrator.hasAmplitudeControl()
                    ? amplitude
                    : VibrationEffect.DEFAULT_AMPLITUDE;
            VibrationEffect effect = VibrationEffect.createOneShot(durationMs, resolvedAmplitude);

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
