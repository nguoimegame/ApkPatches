package app.jaecoo.extension.youtube;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The YouTube client version InnerTube expects (21.35.448). Our patch appends a build number to
 * versionName (21.35.448.2) so jstore offers each patched build as an update; this drops it.
 */
final class ClientVersion {

    static final String FALLBACK = "21.35.448";

    private static final Pattern THREE_PARTS = Pattern.compile("^\\d+\\.\\d+\\.\\d+");

    private ClientVersion() {
    }

    static String of(String versionName) {
        if (versionName == null) {
            return FALLBACK;
        }
        Matcher m = THREE_PARTS.matcher(versionName.trim());
        return m.find() ? m.group() : FALLBACK;
    }
}
