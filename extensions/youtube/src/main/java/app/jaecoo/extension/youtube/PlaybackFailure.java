package app.jaecoo.extension.youtube;

/**
 * Why a video did not play, as one number. The card shows it and JaecooApp logs it, so a failure
 * that only happens in a car can be told apart without adb. Never holds a video id, title or url.
 * The contract's codes are 1 to 4; everything here is a detail of ERROR_VIDEO_UNAVAILABLE.
 */
final class PlaybackFailure {

    /** No client of the app gave streams, and YouTube's host name does not resolve. */
    static final int FETCH_NO_DNS = 30001;
    /** No client of the app gave streams, although the host name resolves: refused or restricted. */
    static final int FETCH_REFUSED = 30002;
    /** The streams have no index: a live stream. */
    static final int FETCH_LIVE = 30003;
    /** There are streams, but no H.264 and AAC in mp4. */
    static final int FETCH_NO_CODEC = 30004;
    static final int FETCH_OTHER = 30009;

    /** Plus the HTTP status YouTube answered a stream request with. */
    private static final int HTTP_BASE = 31000;
    /** Plus ExoPlayer's own error code (1000 to 7999). */
    private static final int PLAYER_BASE = 32000;

    private PlaybackFailure() {}

    /** @param cause message of the app's NoStreamsException, or null when something else was thrown. */
    static int ofFetch(String cause, boolean dnsWorks) {
        if (cause != null && cause.contains("with an index")) {
            return FETCH_LIVE;
        }
        if (!dnsWorks) {
            return FETCH_NO_DNS;
        }
        return cause != null && cause.startsWith("No client") ? FETCH_REFUSED : FETCH_OTHER;
    }

    /** @param httpStatus the refused status, or 0 when the player failed for another reason. */
    static int ofPlayer(int playerCode, int httpStatus) {
        return httpStatus > 0 ? HTTP_BASE + httpStatus : PLAYER_BASE + playerCode;
    }

    static boolean isDetail(int code) {
        return code >= 30000;
    }
}
