package app.jaecoo.extension.youtube;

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

/** Video thumbnails for the list: two download threads and an in-memory LRU cache by byte size. */
final class ThumbLoader {

    private static final int TIMEOUT_MS = 10_000;

    private final LruCache<String, Bitmap> cache;
    private final ExecutorService pool = Executors.newFixedThreadPool(2, r -> new Thread(r, "yt-embed-thumb"));
    private final Handler main = new Handler(Looper.getMainLooper());

    ThumbLoader(int maxBytes) {
        cache = new LruCache<String, Bitmap>(maxBytes) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount();
            }
        };
    }

    /** Shows [url] in [into]; a later call for the same view (a recycled row) wins. */
    void load(String url, ImageView into) {
        into.setTag(url);
        Bitmap hit = url.isEmpty() ? null : cache.get(url);
        into.setImageBitmap(hit);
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
                }
            });
        });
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
                return BitmapFactory.decodeStream(in);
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
