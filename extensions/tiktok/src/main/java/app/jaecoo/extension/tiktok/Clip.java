package app.jaecoo.extension.tiktok;

import java.util.List;

/** One video of the feed. */
final class Clip {
    final String id;
    final String author;
    final String text;
    final String cover;
    /** The same video on several servers, best first. */
    final List<String> urls;
    final int width;
    final int height;

    Clip(String id, String author, String text, String cover, List<String> urls, int width, int height) {
        this.id = id;
        this.author = author;
        this.text = text;
        this.cover = cover;
        this.urls = urls;
        this.width = width;
        this.height = height;
    }
}
