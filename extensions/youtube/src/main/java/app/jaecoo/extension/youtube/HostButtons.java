package app.jaecoo.extension.youtube;

import android.os.Bundle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The buttons that place YouTube in JLauncher (split, expand, collapse, close). JaecooApp knows where YouTube sits, so
 * it names them, in order, under {@link EmbedContract#CONFIG_CARD_BUTTONS} and {@link EmbedContract#CONFIG_PANEL_BUTTONS};
 * we only draw them and report the tap. A JaecooApp that sends no list gets the buttons it had before the list.
 */
final class HostButtons {

    static final String SPLIT = "split";
    static final String EXPAND = "expand";
    static final String COLLAPSE = "collapse";
    static final String CLOSE = "close";
    /** Over lists only: a video player never shows it ({@link #forPlayer}). */
    static final String SEARCH = "search";

    private static final List<String> KNOWN = Arrays.asList(SPLIT, EXPAND, COLLAPSE, CLOSE, SEARCH);

    /** The card's buttons for a host that sends no list. */
    static List<String> legacyCard(boolean panelOpen) {
        return Arrays.asList(SPLIT, panelOpen ? COLLAPSE : EXPAND);
    }

    /** The panel's buttons for a host that sends no list. */
    static final List<String> LEGACY_PANEL = Collections.unmodifiableList(Arrays.asList(SPLIT, COLLAPSE, CLOSE));

    interface Actions {
        void onSplit();

        void onExpand();

        void onCollapse();

        void onClose();

        void onSearch();
    }

    private HostButtons() {}

    /** The host's list under [key]: known ids only, each once, in the host's order; null when it sent none. */
    static List<String> read(Bundle config, String key) {
        if (config == null) {
            return null;
        }
        List<String> sent;
        try {
            sent = config.getStringArrayList(key);
        } catch (RuntimeException e) {
            return null;
        }
        return sent == null ? null : clean(sent);
    }

    /** Known ids only, each once, in order. */
    static List<String> clean(List<String> ids) {
        List<String> out = new ArrayList<>();
        for (String id : ids) {
            if (id != null && KNOWN.contains(id) && !out.contains(id)) {
                out.add(id);
            }
        }
        return Collections.unmodifiableList(out);
    }

    /** The buttons that go over a video: all but search, which belongs to lists. */
    static List<String> forPlayer(List<String> ids) {
        List<String> out = new ArrayList<>(ids);
        out.remove(SEARCH);
        return out;
    }

    static Glyph.Kind glyph(String id) {
        switch (id) {
            case SPLIT:
                return Glyph.Kind.SPLIT;
            case EXPAND:
                return Glyph.Kind.EXPAND;
            case COLLAPSE:
                return Glyph.Kind.COLLAPSE;
            case SEARCH:
                return Glyph.Kind.SEARCH;
            default:
                return Glyph.Kind.CLOSE;
        }
    }

    static String label(UiTheme theme, String id) {
        switch (id) {
            case SPLIT:
                return theme.t("Chia đôi màn hình", "Split screen");
            case EXPAND:
                return theme.t("Mở rộng", "Expand");
            case COLLAPSE:
                return theme.t("Thu nhỏ", "Collapse");
            case SEARCH:
                return theme.t("Tìm kiếm", "Search");
            default:
                return theme.t("Đóng", "Close");
        }
    }

    static void press(Actions actions, String id) {
        switch (id) {
            case SPLIT:
                actions.onSplit();
                break;
            case EXPAND:
                actions.onExpand();
                break;
            case COLLAPSE:
                actions.onCollapse();
                break;
            case SEARCH:
                actions.onSearch();
                break;
            default:
                actions.onClose();
                break;
        }
    }
}
