package com.example.jaecooapp.vietmaptap;

import java.util.Locale;

/**
 * Turns the {@code iconId} Vietmap sends with {@code updateManeuver} into a name of JaecooApp's
 * Maneuver enum (docs/navinfo-contract.md). Pure Java, no Android, so {@code ./gradlew :extensions:vietmap:test}
 * checks it on the JVM; packaged into {@code extensions/vietmap.mpe} next to VietmapTap. Vietmap
 * names its pictures like Mapbox ({@code turn_left}, {@code off_ramp_slight_right},
 * {@code uturn}...); the first row of the table that matches wins, so order matters.
 */
final class VietmapManeuvers {

    private static final String PREFIX = "direction_";

    private VietmapManeuvers() {
    }

    /** The Maneuver name for [iconId]; {@code UNKNOWN} when null, empty or not recognised. */
    static String of(String iconId) {
        String name = normalize(iconId);
        if (name.isEmpty()) return "UNKNOWN";
        if (name.contains("uturn")) {
            return name.contains("right") ? "U_TURN_RIGHT" : "U_TURN";
        }
        if (name.contains("arrive") || name.contains("flag")) return "ARRIVE";
        if (name.contains("ferry")) return "FERRY";
        if (name.contains("exit_roundabout") || name.contains("exit_rotary")
                || name.contains("roundabout_exit") || name.contains("rotary_exit")) {
            return "ROUNDABOUT_EXIT";
        }
        if (name.contains("roundabout") || name.contains("rotary")) return "ROUNDABOUT_ENTER";
        if (name.contains("sharp_left")) return "SHARP_LEFT";
        if (name.contains("sharp_right")) return "SHARP_RIGHT";
        if (name.contains("slight_left")) return "SLIGHT_LEFT";
        if (name.contains("slight_right")) return "SLIGHT_RIGHT";
        if (isRamp(name)) {
            if (name.contains("left")) return "KEEP_LEFT";
            if (name.contains("right")) return "KEEP_RIGHT";
            if (name.contains("merge")) return "MERGE";
        }
        if (name.equals("merge")) return "MERGE";
        if (name.contains("left")) return "LEFT";
        if (name.contains("right")) return "RIGHT";
        if (name.contains("straight") || name.contains("continue") || name.contains("depart") || name.contains("new_name")) return "STRAIGHT";
        return "UNKNOWN";
    }

    private static boolean isRamp(String name) {
        return name.contains("fork_") || name.contains("off_ramp_") || name.contains("on_ramp_") || name.contains("merge_");
    }

    /** Lower case, without any folder up to {@code direction_} and without the file extension. */
    private static String normalize(String iconId) {
        if (iconId == null) return "";
        String name = iconId.trim().toLowerCase(Locale.ROOT);
        int prefix = name.indexOf(PREFIX);
        if (prefix >= 0) name = name.substring(prefix + PREFIX.length());
        int dot = name.lastIndexOf('.');
        if (dot > 0) name = name.substring(0, dot);
        return name;
    }
}
