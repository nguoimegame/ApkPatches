package com.example.jaecooapp.vietmaptap;

/**
 * Checks the table in {@link VietmapManeuvers} with plain Java; run by
 * {@link VietmapManeuversJUnitTest} under {@code ./gradlew :extensions:vietmap:test}.
 */
public final class VietmapManeuversTest {

    private VietmapManeuversTest() {
    }

    public static void main(String[] args) {
        String[][] cases = {
            {"turn_left", "LEFT"},
            {"direction_turn_right.png", "RIGHT"},
            {"turn_slight_left", "SLIGHT_LEFT"},
            {"turn_sharp_right", "SHARP_RIGHT"},
            {"off_ramp_slight_right", "SLIGHT_RIGHT"},
            {"fork_left", "KEEP_LEFT"},
            {"merge_right", "KEEP_RIGHT"},
            {"merge", "MERGE"},
            {"merge_straight", "MERGE"},
            {"on_ramp_left", "KEEP_LEFT"},
            {"uturn", "U_TURN"},
            {"uturn_right", "U_TURN_RIGHT"},
            {"continue_uturn", "U_TURN"},
            {"roundabout_sharp_left", "ROUNDABOUT_ENTER"},
            {"rotary_straight", "ROUNDABOUT_ENTER"},
            {"exit_roundabout", "ROUNDABOUT_EXIT"},
            {"roundabout_exit", "ROUNDABOUT_EXIT"},
            {"ferry", "FERRY"},
            {"arrive_left", "ARRIVE"},
            {"flag", "ARRIVE"},
            {"continue", "STRAIGHT"},
            {"new_name_straight", "STRAIGHT"},
            {"depart", "STRAIGHT"},
            {"notification_straight", "STRAIGHT"},
            {"end_of_road_left", "LEFT"},
        };
        for (String[] c : cases) check(c[0], c[1]);
        // null and garbage map to UNKNOWN
        for (String garbage : new String[] {null, "", "close", "updown"}) check(garbage, "UNKNOWN");
        System.out.println("ok");
    }

    private static void check(String iconId, String expected) {
        String actual = VietmapManeuvers.of(iconId);
        if (!expected.equals(actual)) {
            throw new AssertionError("'" + iconId + "' -> " + actual + ", expected " + expected);
        }
    }
}
