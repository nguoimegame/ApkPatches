package app.jaecoo.extension.tiktok;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * TikTok Lite's own "For You" request, reached by reflection: its classes are unpacked at run time, so the extension
 * cannot link to them. The obfuscated names belong to one version and live in {@link TikTokNames}, which
 * tools/tiktok_names.py writes for each release after checking everything else read by name here; when one is missing
 * every call throws {@link Unsupported}. Blocking: call off the main thread.
 */
final class TikTokApi {

    /** This TikTok is not the build the names below come from. */
    static final class Unsupported extends Exception {
        Unsupported(Throwable cause) {
            super(cause);
        }
    }

    static final class Page {
        final List<Clip> clips;
        /** Goes into the next request. */
        final long cursor;

        Page(List<Clip> clips, long cursor) {
            this.clips = clips;
            this.cursor = cursor;
        }
    }

    private static final int PULL_FIRST = 0;
    private static final int PULL_MORE = 2;
    private static final int SOURCE_FOR_YOU = 1;
    /** Bits of the request's constructor that keep its default cursors. */
    private static final int DEFAULT_CURSORS = 12;
    /** An aweme of pictures with music, not a video. */
    private static final int TYPE_PHOTOS = 150;
    private static final long TIMEOUT_MS = 20_000;
    private static final long POLL_MS = 50;

    private final ClassLoader loader;

    TikTokApi(ClassLoader loader) {
        this.loader = loader;
    }

    /** Whether the driver accepted TikTok's terms on its own screen. Nothing is asked of TikTok before that. */
    boolean termsAccepted() throws Unsupported {
        try {
            Class<?> keva = loader.loadClass("dom.bytedance.keva.Keva");
            Object repo = keva.getMethod("getRepo", String.class, int.class).invoke(null, "tpc_consent", 0);
            return (Boolean) keva.getMethod("getBoolean", String.class, boolean.class)
                .invoke(repo, "is_consent_accepted", false);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            throw new Unsupported(e);
        }
    }

    /** The first page, or with [more] the one after [cursor]. */
    Page load(boolean more, long cursor) throws Unsupported, IOException, InterruptedException {
        try {
            Object task = request(more, cursor);
            Method getError = getter(task.getClass(), Exception.class);
            Method getResult = getter(task.getClass(), Object.class);
            long end = System.nanoTime() + TIMEOUT_MS * 1_000_000;
            Object result = getResult.invoke(task);
            while (result == null) {
                Object error = getError.invoke(task);
                if (error != null) {
                    throw new IOException("feed failed: " + error.getClass().getSimpleName());
                }
                if (System.nanoTime() > end) {
                    throw new IOException("feed timed out");
                }
                Thread.sleep(POLL_MS);
                result = getResult.invoke(task);
            }
            int status = (Integer) get(result, "status_code");
            if (status != 0) {
                throw new IOException("feed status " + status);
            }
            return new Page(clips((List<?>) get(result, "items")), (Long) get(result, "maxCursor"));
        } catch (ReflectiveOperationException | LinkageError | ClassCastException | NullPointerException e) {
            throw new Unsupported(e);
        }
    }

    /** The task class's only no-argument method that returns [type]: its names change, its types do not. */
    static Method getter(Class<?> task, Class<?> type) throws NoSuchMethodException {
        for (Method m : task.getDeclaredMethods()) {
            if (m.getReturnType() == type && m.getParameterTypes().length == 0 && !Modifier.isStatic(m.getModifiers())) {
                m.setAccessible(true);
                return m;
            }
        }
        throw new NoSuchMethodException("task " + type.getSimpleName());
    }

    private Object request(boolean more, long cursor) throws ReflectiveOperationException {
        Class<?> api = loader.loadClass("dom.ss.android.ugc.aweme.feed.model.network.FeedApi");
        Class<?> params = loader.loadClass(TikTokNames.PARAMS);
        Object p = params.getConstructor(int.class, int.class, long.class, int.class)
            .newInstance(more ? PULL_MORE : PULL_FIRST, SOURCE_FOR_YOU, 0L, DEFAULT_CURSORS);
        if (more) {
            Field max = params.getDeclaredField(TikTokNames.PARAMS_MAX_CURSOR);
            max.setAccessible(true);
            max.setLong(p, cursor);
        }
        Object feedApi = null;
        for (Method m : loader.loadClass(TikTokNames.API_FACTORY).getDeclaredMethods()) {
            if (m.getReturnType() == api && m.getParameterTypes().length == 0) {
                m.setAccessible(true);
                feedApi = m.invoke(null);
            }
        }
        for (Method m : loader.loadClass(TikTokNames.REQUEST).getDeclaredMethods()) {
            Class<?>[] types = m.getParameterTypes();
            if (types.length == 2 && types[0] == api && types[1] == params) {
                m.setAccessible(true);
                return m.invoke(null, feedApi, p);
            }
        }
        throw new NoSuchMethodException("feed request");
    }

    private static List<Clip> clips(List<?> items) throws ReflectiveOperationException {
        List<Clip> out = new ArrayList<>();
        if (items == null) {
            return out;
        }
        for (Object item : items) {
            Object video = item == null ? null : get(item, "video");
            if (video == null || (Boolean) get(item, "isAd") || (Integer) get(item, "awemeType") == TYPE_PHOTOS) {
                continue;
            }
            List<String> urls = urls(get(video, "playAddr"));
            String id = (String) get(item, "aid");
            if (urls.isEmpty() || id == null) {
                continue;
            }
            List<String> covers = urls(get(video, "cover"));
            Object author = get(item, "author");
            out.add(new Clip(id, author == null ? "" : text(get(author, "uniqueId")), text(get(item, "desc")),
                covers.isEmpty() ? "" : covers.get(0), urls, (Integer) get(video, "width"),
                (Integer) get(video, "height")));
        }
        return out;
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private static List<String> urls(Object urlModel) throws ReflectiveOperationException {
        List<String> out = new ArrayList<>();
        Object list = urlModel == null ? null : get(urlModel, "urlList");
        if (list != null) {
            for (Object url : (List<?>) list) {
                if (url instanceof String && ((String) url).startsWith("http")) {
                    out.add((String) url);
                }
            }
        }
        return out;
    }

    private static Object get(Object target, String name) throws ReflectiveOperationException {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getName().equals(name)) {
                    f.setAccessible(true);
                    return f.get(target);
                }
            }
        }
        throw new NoSuchFieldException(name);
    }
}
