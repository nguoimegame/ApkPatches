package app.jaecoo.extension.youtube;

/** A list could not be loaded; [code] is one of the EmbedContract.ERROR_* values. */
final class FeedError extends Exception {
    final int code;

    FeedError(int code) {
        super("feed error " + code);
        this.code = code;
    }

    FeedError(int code, Throwable cause) {
        super("feed error " + code, cause);
        this.code = code;
    }
}
