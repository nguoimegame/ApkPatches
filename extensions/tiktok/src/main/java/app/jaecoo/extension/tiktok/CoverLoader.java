package app.jaecoo.extension.tiktok;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Video covers: two download threads and an in-memory LRU cache by byte size. */
final class CoverLoader {

    private static final int TIMEOUT_MS = 10_000;

    private final LruCache<String, Bitmap> cache;
    private final ExecutorService pool = Executors.newFixedThreadPool(2, r -> new Thread(r, "tt-embed-cover"));
    private final Handler main = new Handler(Looper.getMainLooper());

    CoverLoader(int maxBytes) {
        cache = new LruCache<String, Bitmap>(maxBytes) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount();
            }
        };
    }

    interface Shown {
        void on(Bitmap bitmap);
    }

    /** Shows [url] in [into] and tells [shown]; a later call for the same view wins. */
    void load(String url, ImageView into, Shown shown) {
        into.setTag(url);
        Bitmap hit = url.isEmpty() ? null : cache.get(url);
        into.setImageBitmap(hit);
        if (hit != null) {
            shown.on(hit);
        }
        if (hit != null || url.isEmpty()) {
            return;
        }
        pool.execute(() -> {
            Bitmap bitmap = download(url);
            if (bitmap == null) {
                return;
            }
            cache.put(url, bitmap);
            main.post(() -> {
                if (url.equals(into.getTag())) {
                    into.setImageBitmap(bitmap);
                    shown.on(bitmap);
                }
            });
        });
    }

    /** Fetches [url] ahead of a swipe. */
    void warm(String url) {
        if (!url.isEmpty() && cache.get(url) == null) {
            pool.execute(() -> {
                Bitmap bitmap = download(url);
                if (bitmap != null) {
                    cache.put(url, bitmap);
                }
            });
        }
    }

    void release() {
        pool.shutdownNow();
        cache.evictAll();
    }

    private static Bitmap download(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            if (c.getResponseCode() != 200) {
                return null;
            }
            try (InputStream in = c.getInputStream()) {
                BitmapFactory.Options options = new BitmapFactory.Options();
                // A cover is as large as the video: half the memory without a visible loss.
                options.inPreferredConfig = Bitmap.Config.RGB_565;
                return BitmapFactory.decodeStream(in, null, options);
            }
        } catch (Throwable t) {
            return null;
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }
}
