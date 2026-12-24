package app.jaecoo.extension.waze;

import java.util.Map;

/**
 * Picks the language WazeMod's built-in Vietnamese clips are checked against. Pure logic, no Android.
 */
final class ClipVoice {

    /** Returned when the voice language is unknown: not "vi", so WazeMod plays no Vietnamese clip. */
    static final String UNKNOWN = "unknown";

    static final String VIETNAMESE = "vi";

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
        String tag = savedVoiceTag(savedVoiceId, catalog, tags);
        return tag == null ? UNKNOWN : tag;
    }

    /**
     * Checks a "vi" from {@code I18n.voiceTag()}: while the selected voice is not loaded, WazeMod falls
     * back to Waze's old TTS/prompt settings, which can still name a Vietnamese voice.
     *
     * @param asset       {id, locale, language} of the voice Waze has loaded, or null
     * @param wazeLanguage language of the Waze app, or null when not known
     * @return the language of the selected voice; "vi" when it cannot be identified but Waze itself is in
     *         Vietnamese; else null (unknown)
     */
    static String confirmVietnamese(String[] asset, String savedVoiceId, Map<String, String> catalog,
            String wazeLanguage, Tags tags) {
        String tag = null;
        if (asset != null) {
            tag = localeTag(asset[1], tags);
            if (tag == null) {
                tag = localeTag(asset[2], tags);
            }
        }
        if (tag == null) {
            tag = savedVoiceTag(savedVoiceId, catalog, tags);
        }
        if (tag == null && VIETNAMESE.equals(wazeLanguage)) {
            tag = VIETNAMESE;
        }
        return tag;
    }

    private static String localeTag(String locale, Tags tags) {
        return locale == null || locale.trim().isEmpty() ? null : tags.forVoiceLocale(locale.trim());
    }

    private static String savedVoiceTag(String savedVoiceId, Map<String, String> catalog, Tags tags) {
        String id = savedVoiceId == null ? "" : savedVoiceId.trim();
        if (id.isEmpty()) {
            return null;
        }
        String tag = localeTag(catalog == null ? null : catalog.get(id), tags);
        return tag != null ? tag : tags.forPromptName(id);
    }
}
