package app.jaecoo.extension.waze;

import java.util.Map;

/**
 * Picks the language WazeMod's built-in Vietnamese clips are checked against. Pure logic, no Android.
 */
final class ClipVoice {

    /** Returned when the voice language is unknown: not "vi", so WazeMod plays no Vietnamese clip. */
    static final String UNKNOWN = "unknown";

    /** WazeMod's own id-to-language helpers ({@code I18nText.tagForVoiceLocale}, {@code tagForPromptName}). */
    interface Tags {
        String forVoiceLocale(String locale);

        String forPromptName(String promptName);
    }

    private ClipVoice() {
    }

    /**
     * @param voiceTag     what {@code I18n.voiceTag()} returned (null while Waze's config is not loaded)
     * @param savedVoiceId the voice id Waze saved in {@code waze_config.db} (user / Voices / Selected voice id)
     * @param catalog      WazeMod's voice catalog, voice id to locale ({@code waze/tts/voices_was_tts.csv})
     */
    static String resolve(String voiceTag, String savedVoiceId, Map<String, String> catalog, Tags tags) {
        if (voiceTag != null) {
            return voiceTag;
        }
        String id = savedVoiceId == null ? null : savedVoiceId.trim();
        if (id == null || id.isEmpty()) {
            return UNKNOWN;
        }
        String tag = null;
        String locale = catalog == null ? null : catalog.get(id);
        if (locale != null) {
            tag = tags.forVoiceLocale(locale);
        }
        if (tag == null) {
            tag = tags.forPromptName(id);
        }
        return tag == null ? UNKNOWN : tag;
    }
}
