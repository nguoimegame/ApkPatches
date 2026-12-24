package app.jaecoo.extension.waze;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.lang.reflect.Method;
import java.util.Map;

/**
 * Right after Waze starts, {@code I18n.voiceTag()} is null because Waze has not loaded its config yet,
 * and WazeMod then plays its Vietnamese clips whatever voice is selected. This reads the selected
 * voice straight from Waze's saved config ({@code waze_config.db}) and maps it with WazeMod's own
 * catalog. An unknown voice gives a non-"vi" tag, so no Vietnamese clip is played. It also checks
 * every "vi" that {@code I18n.voiceTag()} returns ({@link #voiceTag}). Never throws.
 */
public final class WazeVoiceLanguage {

    private static final String TAG = "ApkPatches";
    private static final String I18N = "com.waze.gw.I18n";
    private static final String I18N_TEXT = "com.waze.gw.I18nText";
    private static final String CONFIG_DB = "waze_config.db";
    private static final String SELECTED_VOICE_SQL = "SELECT value FROM config_values"
            + " WHERE domain = 'user' AND category = 'Voices' AND name = 'Selected voice id'";

    /** WazeMod caches its own answer this long too. */
    private static final long CONFIRM_MS = 5000;

    private static String lastLogged;
    private static boolean confirmed;
    private static long confirmedAt;
    private static String confirmedTag;

    private WazeVoiceLanguage() {
    }

    /** Called by the patch with the result of {@code I18n.voiceTag()}; returns the tag to check clips against. */
    public static String clipVoiceTag(String voiceTag) {
        if (voiceTag != null) {
            return voiceTag;
        }
        try {
            String id = savedVoiceId();
            String tag = ClipVoice.resolve(null, id, catalog(), new ModTags());
            log("voice not loaded yet, saved voice " + id + " -> " + tag);
            return tag;
        } catch (Throwable t) {
            log("voice not loaded yet, lookup failed: " + t);
            return ClipVoice.UNKNOWN;
        }
    }

    /**
     * Called by the patch on every return of {@code I18n.voiceTag()}, so both WazeMod's clips and its
     * spoken (TTS) sentences follow the selected voice. Only a "vi" is checked.
     */
    public static synchronized String voiceTag(String voiceTag) {
        if (!ClipVoice.VIETNAMESE.equals(voiceTag)) {
            return voiceTag;
        }
        long now = SystemClock.elapsedRealtime();
        if (confirmed && now - confirmedAt < CONFIRM_MS) {
            return confirmedTag;
        }
        String tag;
        try {
            String[] asset = loadedVoice();
            String id = savedVoiceId();
            String language = wazeLanguage();
            tag = ClipVoice.confirmVietnamese(asset, id, catalog(), language, new ModTags());
            log("mod says vi, loaded voice " + (asset == null ? null : asset[0] + "/" + asset[1])
                    + ", saved voice " + id + ", Waze language " + language + " -> " + tag);
        } catch (Throwable t) {
            log("mod says vi, check failed: " + t);
            tag = null;
        }
        confirmed = true;
        confirmedAt = now;
        confirmedTag = tag;
        return tag;
    }

    private static String[] loadedVoice() {
        try {
            String[] asset = (String[]) staticCall(I18N, "selectedVoiceAsset");
            return asset != null && asset.length >= 3 ? asset : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String wazeLanguage() {
        try {
            return (String) staticCall(I18N, "wazeLanguageTag");
        } catch (Throwable t) {
            return null;
        }
    }

    private static String savedVoiceId() {
        Context context = context();
        if (context == null) {
            return null;
        }
        File db = new File(context.getApplicationInfo().dataDir, CONFIG_DB);
        if (!db.isFile()) {
            return null;
        }
        SQLiteDatabase sql = SQLiteDatabase.openDatabase(db.getPath(), null, SQLiteDatabase.OPEN_READONLY);
        try {
            Cursor c = sql.rawQuery(SELECTED_VOICE_SQL, null);
            try {
                return c.moveToFirst() ? c.getString(0) : null;
            } finally {
                c.close();
            }
        } finally {
            sql.close();
        }
    }

    private static Context context() {
        try {
            return (Context) staticCall(I18N, "app");
        } catch (Throwable t) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> catalog() {
        try {
            return (Map<String, String>) staticCall(I18N, "voiceCatalog");
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object staticCall(String className, String name, String... args) throws Exception {
        Class<?>[] types = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) {
            types[i] = String.class;
        }
        Method m = Class.forName(className).getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(null, (Object[]) args);
    }

    private static void log(String message) {
        if (!message.equals(lastLogged)) {
            lastLogged = message;
            Log.i(TAG, message);
        }
    }

    private static final class ModTags implements ClipVoice.Tags {
        @Override
        public String forVoiceLocale(String locale) {
            try {
                return (String) staticCall(I18N_TEXT, "tagForVoiceLocale", locale);
            } catch (Throwable t) {
                return null;
            }
        }

        @Override
        public String forPromptName(String promptName) {
            try {
                return (String) staticCall(I18N_TEXT, "tagForPromptName", promptName);
            } catch (Throwable t) {
                return null;
            }
        }
    }
}
