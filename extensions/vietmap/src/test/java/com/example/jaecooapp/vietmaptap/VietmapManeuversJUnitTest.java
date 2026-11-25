package com.example.jaecooapp.vietmaptap;

import org.junit.Test;

/** Runs the plain-Java table check of VietmapManeuversTest under JUnit; it throws AssertionError when wrong. */
public class VietmapManeuversJUnitTest {
    @Test
    public void maneuverTableMatches() {
        VietmapManeuversTest.main(new String[0]);
    }
}
