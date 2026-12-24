package app.jaecoo.extension.waze;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

public class ClipVoiceTest {

    /** Same rules as WazeMod's I18nText for the cases used here. */
    private static final ClipVoice.Tags TAGS = new ClipVoice.Tags() {
        @Override
        public String forVoiceLocale(String locale) {
            return locale.split("[-_]")[0];
        }

        @Override
        public String forPromptName(String promptName) {
            String p = promptName.toLowerCase();
            if (p.equals("vietnamese")) return "vi";
            if (p.equals("eng") || p.startsWith("eng_")) return "en";
            return null;
        }
    };

    private static Map<String, String> catalog() {
        Map<String, String> m = new HashMap<>();
        m.put("local_nuance_8_mp3_Tom_Male", "en-US");
        m.put("vi_tts_voice", "vi-VN");
        return m;
    }

    @Test
    public void knownVoiceTagIsKept() {
        assertEquals("vi", ClipVoice.resolve("vi", "local_nuance_8_mp3_Tom_Male", catalog(), TAGS));
        assertEquals("en", ClipVoice.resolve("en", null, null, TAGS));
    }

    @Test
    public void savedTtsVoiceIsMappedThroughTheCatalog() {
        assertEquals("en", ClipVoice.resolve(null, "local_nuance_8_mp3_Tom_Male", catalog(), TAGS));
        assertEquals("vi", ClipVoice.resolve(null, " vi_tts_voice ", catalog(), TAGS));
    }

    @Test
    public void savedRecordedVoiceUsesItsPromptName() {
        assertEquals("vi", ClipVoice.resolve(null, "Vietnamese", catalog(), TAGS));
        assertEquals("en", ClipVoice.resolve(null, "eng_jane", null, TAGS));
    }

    @Test
    public void unknownVoiceIsNeverVietnamese() {
        assertEquals(ClipVoice.UNKNOWN, ClipVoice.resolve(null, null, catalog(), TAGS));
        assertEquals(ClipVoice.UNKNOWN, ClipVoice.resolve(null, "  ", catalog(), TAGS));
        assertEquals(ClipVoice.UNKNOWN, ClipVoice.resolve(null, "some_new_voice", catalog(), TAGS));
    }

    // I18n.voiceTag() says "vi", which may come from Waze's old TTS/prompt settings.

    @Test
    public void vietnameseFromOldSettingsLosesToTheLoadedVoice() {
        String[] malay = {"yasmin", "ms-MY", "ms"};
        assertEquals("ms", ClipVoice.confirmVietnamese(malay, "Vietnamese", catalog(), "vi", TAGS));
    }

    @Test
    public void vietnameseFromOldSettingsLosesToTheSavedVoice() {
        assertEquals("en", ClipVoice.confirmVietnamese(null, "eng_lisa", catalog(), "vi", TAGS));
    }

    @Test
    public void unidentifiedVoiceIsNotVietnameseOutsideAVietnameseWaze() {
        assertNull(ClipVoice.confirmVietnamese(null, "yasmin", catalog(), "ms", TAGS));
        assertNull(ClipVoice.confirmVietnamese(null, null, null, null, TAGS));
        assertNull(ClipVoice.confirmVietnamese(new String[] {"x", "", ""}, null, null, "en", TAGS));
    }

    @Test
    public void selectedVietnameseVoiceStaysVietnamese() {
        assertEquals("vi", ClipVoice.confirmVietnamese(new String[] {"a", "vi-VN", "vi"}, null, null, "en", TAGS));
        assertEquals("vi", ClipVoice.confirmVietnamese(new String[] {"a", "", "vi"}, null, null, "en", TAGS));
        assertEquals("vi", ClipVoice.confirmVietnamese(null, "Vietnamese", catalog(), "en", TAGS));
        assertEquals("vi", ClipVoice.confirmVietnamese(null, "some_new_voice", catalog(), "vi", TAGS));
    }
}
