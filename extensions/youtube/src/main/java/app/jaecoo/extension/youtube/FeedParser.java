package app.jaecoo.extension.youtube;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Reads the videos of an innertube {@code browse} response (ANDROID client): {@code gridVideoRenderer}
 * (home) and {@code compactVideoRenderer} (subscriptions). Mixes, Shorts and live videos (no length)
 * are left out. Never throws on an unexpected shape: what it cannot read is skipped.
 */
final class FeedParser {

    private static final int THUMB_WIDTH = 320;

    private FeedParser() {}

    static FeedPage parse(JSONObject response) {
        Walk walk = new Walk();
        walk.visit(response);
        String next = walk.commandToken != null ? walk.commandToken : walk.nextToken;
        return new FeedPage(walk.videos, next);
    }

    /** The videos of a playlist as {@code next} lists them, without the suggestions beside it. */
    static List<FeedVideo> playlist(JSONObject response) {
        List<FeedVideo> out = new ArrayList<>();
        for (JSONObject renderer : renderers(response, "playlistPanelVideoRenderer")) {
            FeedVideo video = video(renderer);
            if (video != null) {
                out.add(video);
            }
        }
        return out;
    }

    /** The id of the first playlist card of a page (mixes are not such cards), or null. */
    static String firstPlaylist(JSONObject response) {
        for (JSONObject renderer : renderers(response, "compactPlaylistRenderer")) {
            String id = renderer.optString("playlistId");
            if (!id.isEmpty()) {
                return id;
            }
        }
        return null;
    }

    private static List<JSONObject> renderers(Object node, String name) {
        List<JSONObject> out = new ArrayList<>();
        collect(node, name, out);
        return out;
    }

    private static void collect(Object node, String name, List<JSONObject> out) {
        if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                collect(array.opt(i), name, out);
            }
        } else if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            JSONObject renderer = object.optJSONObject(name);
            if (renderer != null) {
                out.add(renderer);
                return;
            }
            Iterator<String> keys = object.keys();
            while (keys.hasNext()) {
                collect(object.opt(keys.next()), name, out);
            }
        }
    }

    private static final class Walk {
        final List<FeedVideo> videos = new ArrayList<>();
        String nextToken;
        String commandToken;

        void visit(Object node) {
            if (node instanceof JSONObject) {
                visitObject((JSONObject) node);
            } else if (node instanceof JSONArray) {
                JSONArray array = (JSONArray) node;
                for (int i = 0; i < array.length(); i++) {
                    visit(array.opt(i));
                }
            }
        }

        private void visitObject(JSONObject object) {
            JSONObject renderer = object.optJSONObject("gridVideoRenderer");
            if (renderer == null) {
                renderer = object.optJSONObject("compactVideoRenderer");
            }
            if (renderer == null) {
                // Search results.
                renderer = object.optJSONObject("videoWithContextRenderer");
            }
            if (renderer == null) {
                renderer = object.optJSONObject("videoRenderer");
            }
            if (renderer != null) {
                FeedVideo video = video(renderer);
                if (video != null) {
                    videos.add(video);
                }
                return;
            }
            JSONObject next = object.optJSONObject("nextContinuationData");
            if (next != null && !next.optString("continuation").isEmpty()) {
                nextToken = next.optString("continuation");
            }
            JSONObject command = object.optJSONObject("continuationCommand");
            if (command != null && !command.optString("token").isEmpty()) {
                commandToken = command.optString("token");
            }
            Iterator<String> keys = object.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if (!"nextContinuationData".equals(key) && !"continuationCommand".equals(key)) {
                    visit(object.opt(key));
                }
            }
        }
    }

    private static FeedVideo video(JSONObject r) {
        String id = r.optString("videoId");
        String length = text(r.optJSONObject("lengthText"));
        if (id.length() != 11 || length.isEmpty()) {
            return null;
        }
        String title = text(r.optJSONObject("title"));
        if (title.isEmpty()) {
            title = text(r.optJSONObject("headline"));
        }
        String channel = text(r.optJSONObject("shortBylineText"));
        if (channel.isEmpty()) {
            channel = text(r.optJSONObject("longBylineText"));
        }
        if (channel.isEmpty()) {
            channel = text(r.optJSONObject("ownerText"));
        }
        return new FeedVideo(
            id,
            title,
            channel,
            length,
            text(r.optJSONObject("publishedTimeText")),
            thumb(r.optJSONObject("thumbnail")));
    }

    /** {@code simpleText}, or the {@code runs} joined. */
    private static String text(JSONObject node) {
        if (node == null) {
            return "";
        }
        String simple = node.optString("simpleText");
        if (!simple.isEmpty()) {
            return simple;
        }
        JSONArray runs = node.optJSONArray("runs");
        if (runs == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < runs.length(); i++) {
            JSONObject run = runs.optJSONObject(i);
            if (run != null) {
                out.append(run.optString("text"));
            }
        }
        return out.toString();
    }

    private static String thumb(JSONObject node) {
        JSONArray list = node == null ? null : node.optJSONArray("thumbnails");
        if (list == null) {
            return "";
        }
        String best = "";
        int bestDistance = Integer.MAX_VALUE;
        for (int i = 0; i < list.length(); i++) {
            JSONObject t = list.optJSONObject(i);
            if (t == null || t.optString("url").isEmpty()) {
                continue;
            }
            int distance = Math.abs(t.optInt("width") - THUMB_WIDTH);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = t.optString("url");
            }
        }
        return best;
    }
}
