package app.jaecoo.extension.youtube;

/**
 * Constants of the JaecooApp ↔ patched YouTube contract, version 1. The same values live in
 * JaecooApp's YouTubeEmbedContract; see ../JaecooApp/docs/youtube-embed-contract.md.
 */
public final class EmbedContract {
    public static final int API_VERSION = 2;

    public static final int SURFACE_CARD = 0;
    public static final int SURFACE_PANEL = 1;

    public static final int STATE_IDLE = 0;
    public static final int STATE_LOADING = 1;
    public static final int STATE_PLAYING = 2;
    public static final int STATE_PAUSED = 3;
    public static final int STATE_ERROR = 4;

    public static final int ERROR_NOT_SIGNED_IN = 1;
    public static final int ERROR_NETWORK = 2;
    public static final int ERROR_VIDEO_UNAVAILABLE = 3;
    public static final int ERROR_UNSUPPORTED_BUILD = 4;

    public static final String KEY_SURFACE_PACKAGE = "surface_package";
    public static final String CONFIG_NIGHT = "night";
    public static final String CONFIG_CARD_BG = "card_bg";
    public static final String CONFIG_TEXT = "text";
    public static final String CONFIG_ACCENT = "accent";
    public static final String CONFIG_LOCALE = "locale";
    /** Optional float: the host's text size over the embedded UI's own (1 when missing). */
    public static final String CONFIG_SCALE = "scale";
    /** Optional: the host's corner radius in px; the card and panel round their corners to it. */
    public static final String CONFIG_CORNER = "corner";

    /** The only package allowed to call the embed service. */
    public static final String HOST_PACKAGE = "com.example.jaecooapp";

    private EmbedContract() {}
}
