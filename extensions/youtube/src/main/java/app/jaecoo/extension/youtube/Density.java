package app.jaecoo.extension.youtube;

import android.content.res.Configuration;
import android.content.res.Resources;
import android.util.DisplayMetrics;

/** YouTube's screens at hdpi (240 dpi) or more, so icons and text are larger on a car screen. */
final class Density {

    static final int HDPI = 240;

    private Density() {}

    /** The density to use for [current]: raised to hdpi, never lowered. */
    static int target(int current) {
        return Math.max(current, HDPI);
    }

    /** Raises [res] to {@link #target}; does nothing when it is already there. */
    @SuppressWarnings("deprecation")
    static void apply(Resources res) {
        Configuration config = res.getConfiguration();
        int want = target(config.densityDpi);
        if (want == config.densityDpi) {
            return;
        }
        Configuration raised = new Configuration(config);
        raised.densityDpi = want;
        DisplayMetrics metrics = res.getDisplayMetrics();
        metrics.densityDpi = want;
        metrics.density = want / (float) DisplayMetrics.DENSITY_DEFAULT;
        metrics.scaledDensity = metrics.density * config.fontScale;
        res.updateConfiguration(raised, metrics);
    }
}
