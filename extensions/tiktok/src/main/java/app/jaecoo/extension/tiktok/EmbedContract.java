package app.jaecoo.extension.tiktok;

/**
 * Constants of the JaecooApp ↔ patched TikTok contract, version 2. The same values live in JaecooApp's
 * TikTokEmbedContract; see ../JaecooApp/docs/tiktok-embed-contract.md.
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

    public static final int ERROR_TERMS = 1;
    public static final int ERROR_NETWORK = 2;
    public static final int ERROR_VIDEOS_FAIL = 3;
    public static final int ERROR_UNSUPPORTED_BUILD = 4;

    public static final String KEY_SURFACE_PACKAGE = "surface_package";
    public static final String CONFIG_ACCENT = "accent";
    public static final String CONFIG_LOCALE = "locale";
    /** The host's text size over 14sp (1 when missing). */
    public static final String CONFIG_SCALE = "scale";
    /** The host's corner radius in px. */
    public static final String CONFIG_CORNER = "corner";
    /** True while the panel surface sits in the host's split screen: only its close button is drawn. */
    public static final String CONFIG_IN_SPLIT = "in_split";

    /** Boolean: the card sits in a row that moves sideways, so sideways swipes on it go to the host (onRowDrag). */
    public static final String CONFIG_ROW_DRAG = "row_drag";

    /** Phases of onRowDrag: value is 0, the pixels since the start, the speed in pixels per second. */
    public static final int DRAG_START = 0;
    public static final int DRAG_MOVE = 1;
    public static final int DRAG_END = 2;

    /** The only package allowed to call the embed service. */
    public static final String HOST_PACKAGE = "com.example.jaecooapp";

    private EmbedContract() {}
}
