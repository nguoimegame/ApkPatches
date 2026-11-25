package com.example.jaecooapp.vietmaptap;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import com.example.jaecooapp.navinfo.client.NavInfoClient;

import org.json.JSONObject;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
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
 * {@code JaecooTap}). Built with NavInfoClient into its own classesN.dex by
 * tools/vietmap-patch/patch_vietmap.py; see docs/vietmap-patch.md.
 */
public final class VietmapTap {

    private static final String TAG = "JaecooTap";

    private static Field methodField;
    private static Field argsField;
    private static boolean errorLogged;

    private VietmapTap() {
    }

    /** Called with Vietmap's MainActivity and Flutter's MethodCall before Vietmap handles it. */
    public static void onCall(Context context, Object call) {
        try {
            if (call == null) return;
            if (methodField == null) findFields(call.getClass());
            String method = (String) methodField.get(call);
            if (method == null) return;
            Object args = argsField.get(call);
            switch (method) {
                case "updateSpeedLimit":
                    NavInfoClient.get(context).setSpeedLimit(positive(args));
                    break;
                case "updateCurrentSpeed":
                    NavInfoClient.get(context).setCurrentSpeed(args instanceof Number ? ((Number) args).intValue() : null);
                    break;
                case "updateUpcommingAlerts":
                    NavInfoClient.get(context).setAlerts(alerts(args));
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
            if (!(args instanceof String)) {
                clearManeuver(context);
                return;
            }
            JSONObject turn = new JSONObject((String) args);
            String iconId = turn.optString("iconId", null);
            Integer distance = turn.has("distance") ? turn.optInt("distance", -1) : null;
            if (distance != null && distance < 0) distance = null;
            NavInfoClient.get(context).setGuidance(VietmapManeuvers.of(iconId), distance, null, null, null, null, iconId);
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

    private static void clearManeuver(Context context) {
        NavInfoClient.get(context).setGuidance(null, null, null, null, null, null, null);
    }

    /** MethodCall is obfuscated; it has one String field (the call name) and one Object field (the arguments). */
    private static void findFields(Class<?> type) throws NoSuchFieldException {
        Field method = null;
        Field args = null;
        for (Field field : type.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            if (field.getType() == String.class && method == null) method = field;
            else if (field.getType() == Object.class && args == null) args = field;
        }
        if (method == null || args == null) throw new NoSuchFieldException("MethodCall fields");
        method.setAccessible(true);
        args.setAccessible(true);
        argsField = args;
        methodField = method;
    }

    private static Integer positive(Object value) {
        return value instanceof Number && ((Number) value).intValue() > 0 ? ((Number) value).intValue() : null;
    }

    /** Vietmap's alert list (JSON strings); an alert without a distance is skipped, a bad icon dropped. */
    private static List<NavInfoClient.Alert> alerts(Object args) throws Exception {
        List<NavInfoClient.Alert> alerts = new ArrayList<>();
        if (!(args instanceof List)) return alerts;
        for (Object item : (List<?>) args) {
            if (!(item instanceof String)) continue;
            JSONObject alert = new JSONObject((String) item);
            if (!alert.has("distance")) continue;
            Integer limit = alert.optInt("speedLimit", 0) > 0 ? alert.optInt("speedLimit") : null;
            alerts.add(new NavInfoClient.Alert(alert.optInt("distance"), limit, decodeIcon(alert.optString("image", null))));
        }
        return alerts;
    }

    /** The PNG bytes of Vietmap's base64 icon; null when empty, broken or too big for JaecooApp. */
    static byte[] decodeIcon(String base64) {
        if (base64 == null || base64.isEmpty()) return null;
        try {
            byte[] png = Base64.decode(base64, Base64.DEFAULT);
            return png.length > 0 && png.length <= NavInfoClient.MAX_ICON_BYTES ? png : null;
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
