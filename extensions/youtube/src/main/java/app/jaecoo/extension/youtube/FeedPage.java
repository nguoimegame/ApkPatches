package app.jaecoo.extension.youtube;

import java.util.Collections;
import java.util.List;

/** One page of a list: its videos and the token of the next page (null at the end). */
final class FeedPage {
    final List<FeedVideo> videos;
    final String continuation;

    FeedPage(List<FeedVideo> videos, String continuation) {
        this.videos = Collections.unmodifiableList(videos);
        this.continuation = continuation;
    }
}
