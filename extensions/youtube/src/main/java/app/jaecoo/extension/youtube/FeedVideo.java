package app.jaecoo.extension.youtube;

/** One video of a list, as the card shows it. Text fields may be empty, never null. */
final class FeedVideo {
    final String videoId;
    final String title;
    final String channel;
    final String length;
    final String published;
    /** The thumbnail closest to 320 px wide; may be empty. */
    final String thumbUrl;

    FeedVideo(String videoId, String title, String channel, String length, String published, String thumbUrl) {
        this.videoId = videoId;
        this.title = title;
        this.channel = channel;
        this.length = length;
        this.published = published;
        this.thumbUrl = thumbUrl;
    }
}
