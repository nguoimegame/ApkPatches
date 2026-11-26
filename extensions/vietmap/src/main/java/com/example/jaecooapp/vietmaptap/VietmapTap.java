package com.example.jaecooapp.vietmaptap;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import com.example.jaecooapp.navinfo.client.NavInfoClient;

import org.json.JSONObject;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Runs inside a patched VIETMAP LIVE. Its MainActivity.onMethodCall, which gets every value the
 * Flutter side shows on the floating window, calls {@link #onCall} first; this class turns the
 * calls it knows into {@link NavInfoClient} setters, which send them to JaecooApp
 * (docs/navinfo-contract.md). All knowledge of one Vietmap version lives here: when Vietmap
 * renames a call, change this file and rebuild the patch.
 *
 * Calls used (Vietmap 3.4.4):
 * <ul>
 * <li>{@code updateSpeedLimit}: Integer km/h, 0 = no sign</li>
 * <li>{@code updateCurrentSpeed}: Integer km/h</li>
 * <li>{@code updateUpcommingAlerts}: List of JSON strings {@code {image (base64 PNG), distance (m), speedLimit}}</li>
 * <li>{@code updateNavigatingMode}: Boolean; false also clears the turn</li>
 * <li>{@code updateManeuver}: JSON string {@code {iconId, distance (m)}}, null when there is no turn</li>
 * </ul>
 * The icon id is mapped by {@link VietmapManeuvers} and also sent as it is ({@code maneuver_raw}).
 *
 * Nothing here may break Vietmap: every error is swallowed and logged once (tag
 * {@code JaecooTap}). Packaged with NavInfoClient into {@code extensions/vietmap.mpe}; see
 * docs/vietmap.md.
 */
public final class VietmapTap {

    private static final String TAG = "JaecooTap";
    /** Matches NavContract.MAX_ALERTS in JaecooApp; capping early avoids Binder payload bloat. */
    static final int MAX_ALERTS = 4;
    private static final int MAX_SPEED_KMH = 300;

    interface IconDecoder {
        byte[] decode(String base64);
    }

    private static final IconDecoder ANDROID_ICON_DECODER = new IconDecoder() {
        @Override
        public byte[] decode(String base64) {
            return decodeIcon(base64);
        }
    };

    /** Immutable cached reflection pair for Flutter's (possibly R8-obfuscated) MethodCall. */
    static final class CallFields {
        final Class<?> owner;
        final Field method;
        final Field args;

        CallFields(Class<?> owner, Field method, Field args) {
            this.owner = owner;
            this.method = method;
            this.args = args;
        }
    }

    static final class ParsedTurn {
        final boolean clear;
        final String maneuver;
        final Integer distanceM;
        final String maneuverRaw;

        ParsedTurn(boolean clear, String maneuver, Integer distanceM, String maneuverRaw) {
            this.clear = clear;
            this.maneuver = maneuver;
            this.distanceM = distanceM;
            this.maneuverRaw = maneuverRaw;
        }
    }

    private static final class RawAlert {
        final int distanceM;
        final Integer limitKmh;
        final String imageBase64;

        RawAlert(int distanceM, Integer limitKmh, String imageBase64) {
            this.distanceM = distanceM;
            this.limitKmh = limitKmh;
            this.imageBase64 = imageBase64;
        }
    }

    private static final Comparator<RawAlert> BY_DISTANCE = new Comparator<RawAlert>() {
        @Override
        public int compare(RawAlert a, RawAlert b) {
            return Integer.compare(a.distanceM, b.distanceM);
        }
    };

    private static volatile CallFields cachedFields;
    private static volatile boolean errorLogged;

    private VietmapTap() {
    }

    /** Called with Vietmap's MainActivity and Flutter's MethodCall before Vietmap handles it. */
    public static void onCall(Context context, Object call) {
        try {
            if (context == null || call == null) return;
            CallFields fields = cachedFields;
            if (fields == null || fields.owner != call.getClass()) {
                fields = resolveFields(call.getClass());
                cachedFields = fields;
            }
            String method = (String) fields.method.get(call);
            if (method == null) return;
            Object args = fields.args.get(call);
            switch (method) {
                case "updateSpeedLimit":
                    NavInfoClient.get(context).setSpeedLimit(validSpeedLimit(args));
                    break;
                case "updateCurrentSpeed":
                    NavInfoClient.get(context).setCurrentSpeed(validCurrentSpeed(args));
                    break;
                case "updateUpcommingAlerts":
                    NavInfoClient.get(context).setAlerts(parseAlerts(args, ANDROID_ICON_DECODER));
                    break;
                case "updateNavigatingMode":
                    NavInfoClient.get(context).setNavigating(args instanceof Boolean ? (Boolean) args : null);
                    if (Boolean.FALSE.equals(args)) clearManeuver(context);
                    break;
                case "updateManeuver":
                    updateManeuver(context, args);
                    break;
                default:
                    break;
            }
        } catch (Throwable t) {
            // Never let the tap break Vietmap.
            logErrorOnce(t);
        }
    }

    /** Vietmap's next turn ({@code {iconId, distance}} as JSON, or null); a broken value clears the turn. */
    private static void updateManeuver(Context context, Object args) {
        try {
            ParsedTurn turn = parseTurn(args);
            if (turn.clear) {
                clearManeuver(context);
                return;
            }
            NavInfoClient.get(context).setGuidance(
                    turn.maneuver, turn.distanceM, null, null, null, null, turn.maneuverRaw);
        } catch (Throwable t) {
            // A turn we cannot read is no turn; never let it break Vietmap.
            logErrorOnce(t);
            try {
                clearManeuver(context);
            } catch (Throwable ignored) {
                // Nothing more to do.
            }
        }
    }

    static ParsedTurn parseTurn(Object args) throws Exception {
        if (!(args instanceof String)) {
            return new ParsedTurn(true, null, null, null);
        }
        String text = ((String) args).trim();
        if (text.isEmpty() || "null".equals(text)) {
            return new ParsedTurn(true, null, null, null);
        }
        JSONObject turn = new JSONObject(text);
        String iconId = optNullableString(turn, "iconId");
        Integer distance = !turn.isNull("distance") ? turn.optInt("distance", -1) : null;
        if (distance != null && distance < 0) distance = null;
        String maneuver = iconId != null ? VietmapManeuvers.of(iconId) : null;
        if (maneuver == null && distance == null) {
            return new ParsedTurn(true, null, null, null);
        }
        return new ParsedTurn(false, maneuver, distance, iconId);
    }

    private static void clearManeuver(Context context) {
        NavInfoClient.get(context).setGuidance(null, null, null, null, null, null, null);
    }

    /**
     * MethodCall has {@code String method} and {@code Object arguments}; when R8 obfuscates the
     * class, resolve its unique {@code (String, Object)} instance field pair.
     */
    static CallFields resolveFields(Class<?> type) throws NoSuchFieldException {
        try {
            Field namedMethod = type.getDeclaredField("method");
            Field namedArgs = type.getDeclaredField("arguments");
            if (!Modifier.isStatic(namedMethod.getModifiers())
                    && !Modifier.isStatic(namedArgs.getModifiers())
                    && namedMethod.getType() == String.class
                    && namedArgs.getType() == Object.class) {
                namedMethod.setAccessible(true);
                namedArgs.setAccessible(true);
                return new CallFields(type, namedMethod, namedArgs);
            }
        } catch (NoSuchFieldException ignored) {
            // Obfuscated MethodCall: fall back to unique type matching below.
        }

        Field method = null;
        Field args = null;
        int stringCount = 0;
        int objectCount = 0;
        for (Field field : type.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            if (field.getType() == String.class) {
                method = field;
                stringCount++;
            } else if (field.getType() == Object.class) {
                args = field;
                objectCount++;
            }
        }
        if (stringCount != 1 || objectCount != 1 || method == null || args == null) {
            throw new NoSuchFieldException(
                    "Expected unique (String, Object) MethodCall fields on " + type.getName());
        }
        method.setAccessible(true);
        args.setAccessible(true);
        return new CallFields(type, method, args);
    }

    static Integer validSpeedLimit(Object value) {
        if (!(value instanceof Number)) return null;
        int kmh = ((Number) value).intValue();
        return kmh >= 1 && kmh <= MAX_SPEED_KMH ? kmh : null;
    }

    static Integer validCurrentSpeed(Object value) {
        if (!(value instanceof Number)) return null;
        int kmh = ((Number) value).intValue();
        return kmh >= 0 && kmh <= MAX_SPEED_KMH ? kmh : null;
    }

    /**
     * Android's {@code JSONObject.optString(key, null)} returns the 4-char string {@code "null"}
     * when the JSON value is {@code null} ({@code JSONObject.NULL}); check {@code isNull} first.
     */
    static String optNullableString(JSONObject json, String key) {
        if (json == null || json.isNull(key)) return null;
        String value = json.optString(key, null);
        return value != null && !value.isEmpty() ? value : null;
    }

    /**
     * Vietmap's alert list (JSON strings), sorted nearest-first and capped at {@link #MAX_ALERTS}
     * before decoding icons. An item that is malformed or lacks a non-negative distance is skipped
     * without dropping valid items in the same batch.
     */
    static List<NavInfoClient.Alert> parseAlerts(Object args, IconDecoder iconDecoder) {
        List<NavInfoClient.Alert> alerts = new ArrayList<>();
        if (!(args instanceof List)) return alerts;
        List<RawAlert> raw = new ArrayList<>();
        for (Object item : (List<?>) args) {
            if (!(item instanceof String)) continue;
            try {
                JSONObject alert = new JSONObject((String) item);
                if (alert.isNull("distance")) continue;
                int distance = alert.optInt("distance", -1);
                if (distance < 0) continue;
                int rawLimit = !alert.isNull("speedLimit") ? alert.optInt("speedLimit", 0) : 0;
                Integer limit = rawLimit >= 1 && rawLimit <= MAX_SPEED_KMH ? rawLimit : null;
                raw.add(new RawAlert(distance, limit, optNullableString(alert, "image")));
            } catch (Throwable malformedItem) {
                logErrorOnce(malformedItem);
            }
        }
        Collections.sort(raw, BY_DISTANCE);
        int limitCount = Math.min(raw.size(), MAX_ALERTS);
        for (int i = 0; i < limitCount; i++) {
            RawAlert r = raw.get(i);
            alerts.add(new NavInfoClient.Alert(r.distanceM, r.limitKmh, iconDecoder.decode(r.imageBase64)));
        }
        return alerts;
    }

    /** The PNG bytes of Vietmap's base64 icon; null when empty, broken or too big for JaecooApp. */
    static byte[] decodeIcon(String base64) {
        if (base64 == null || base64.isEmpty()) return null;
        try {
            byte[] png = Base64.decode(base64, Base64.DEFAULT);
            return png != null && png.length > 0 && png.length <= NavInfoClient.MAX_ICON_BYTES ? png : null;
        } catch (IllegalArgumentException broken) {
            return null;
        }
    }

    private static void logErrorOnce(Throwable t) {
        if (errorLogged) return;
        errorLogged = true;
        Log.w(TAG, "tap failed", t);
    }
}
