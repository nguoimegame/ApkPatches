package app.jaecoo.extension.cluster;

import android.content.Context;
import android.content.res.Configuration;
import android.util.DisplayMetrics;
import android.util.Log;

/**
 * Forces hdpi (240 dpi) configuration on low-density (160 dpi) head units so Maps icons,
 * search bar, and touch targets render at readable size instead of tiny mdpi scale.
 */
public final class DensityOverride {
    private static final String TAG = "ApkPatches";
    public static final int TARGET_DPI = DisplayMetrics.DENSITY_HIGH; // 240 (hdpi)

    private DensityOverride() {}

    static int scaledDp(int pixels, int targetDpi) {
        if (pixels <= 0 || targetDpi <= 0) {
            return 0;
        }
        return Math.max(1, (pixels * DisplayMetrics.DENSITY_DEFAULT) / targetDpi);
    }

    public static Context wrap(Context base) {
        if (base == null) {
            return null;
        }
        try {
            Configuration orig = base.getResources().getConfiguration();
            DisplayMetrics dm = base.getResources().getDisplayMetrics();
            Configuration config = new Configuration(orig);
            config.densityDpi = TARGET_DPI;
            int widthDp = scaledDp(dm.widthPixels, TARGET_DPI);
            if (widthDp > 0) {
                config.screenWidthDp = widthDp;
            }
            int heightDp = scaledDp(dm.heightPixels, TARGET_DPI);
            if (heightDp > 0) {
                config.screenHeightDp = heightDp;
            }
            if (config.screenWidthDp > 0 && config.screenHeightDp > 0) {
                config.smallestScreenWidthDp = Math.min(config.screenWidthDp, config.screenHeightDp);
            }
            return base.createConfigurationContext(config);
        } catch (Throwable t) {
            Log.w(TAG, "density override failed", t);
            return base;
        }
    }
}
