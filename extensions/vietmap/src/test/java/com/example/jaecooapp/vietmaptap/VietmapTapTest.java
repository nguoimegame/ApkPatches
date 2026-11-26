package com.example.jaecooapp.vietmaptap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.example.jaecooapp.navinfo.client.NavInfoClient;

import org.json.JSONObject;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class VietmapTapTest {

    private static final VietmapTap.IconDecoder UTF8_DECODER = new VietmapTap.IconDecoder() {
        @Override
        public byte[] decode(String base64) {
            if (base64 == null || base64.isEmpty()) return null;
            byte[] decoded = java.util.Base64.getDecoder().decode(base64);
            return decoded.length <= NavInfoClient.MAX_ICON_BYTES ? decoded : null;
        }
    };

    @SuppressWarnings("unused")
    private static final class NamedMethodCall {
        final String method;
        final String extraMetadata;
        final Object arguments;

        NamedMethodCall(String method, Object arguments) {
            this.method = method;
            this.extraMetadata = "ignored-when-named";
            this.arguments = arguments;
        }
    }

    @SuppressWarnings("unused")
    private static final class ObfuscatedMethodCall {
        static final String TAG = "static-ignored";
        private final String a;
        private final Object b;

        ObfuscatedMethodCall(String a, Object b) {
            this.a = a;
            this.b = b;
        }
    }

    @SuppressWarnings("unused")
    private static final class AmbiguousObfuscatedCall {
        private final String a = "x";
        private final String b = "y";
        private final Object c = null;
    }

    @Test
    public void resolvesBothNamedAndObfuscatedMethodCallFields() throws Exception {
        NamedMethodCall named = new NamedMethodCall("updateSpeedLimit", 60);
        VietmapTap.CallFields namedFields = VietmapTap.resolveFields(NamedMethodCall.class);
        assertEquals("updateSpeedLimit", namedFields.method.get(named));
        assertEquals(60, namedFields.args.get(named));

        ObfuscatedMethodCall obf = new ObfuscatedMethodCall("updateCurrentSpeed", 48);
        VietmapTap.CallFields obfFields = VietmapTap.resolveFields(ObfuscatedMethodCall.class);
        assertEquals("updateCurrentSpeed", obfFields.method.get(obf));
        assertEquals(48, obfFields.args.get(obf));
    }

    @Test(expected = NoSuchFieldException.class)
    public void rejectsAmbiguousObfuscatedMethodCall() throws Exception {
        VietmapTap.resolveFields(AmbiguousObfuscatedCall.class);
    }

    @Test
    public void optNullableStringTreatsJsonNullAsNull() throws Exception {
        JSONObject json = new JSONObject("{\"iconId\":null,\"image\":\"\",\"valid\":\"turn_left\"}");
        assertNull(VietmapTap.optNullableString(json, "iconId"));
        assertNull(VietmapTap.optNullableString(json, "image"));
        assertNull(VietmapTap.optNullableString(json, "missing"));
        assertEquals("turn_left", VietmapTap.optNullableString(json, "valid"));
    }

    @Test
    public void parseTurnHandlesNullIconWithoutPhantomUnknownRaw() throws Exception {
        assertTrue(VietmapTap.parseTurn(null).clear);
        assertTrue(VietmapTap.parseTurn("null").clear);
        assertTrue(VietmapTap.parseTurn("{\"iconId\":null,\"distance\":null}").clear);

        // Straight segment with distance but null iconId must not report UNKNOWN/"null".
        VietmapTap.ParsedTurn distanceOnly = VietmapTap.parseTurn("{\"iconId\":null,\"distance\":150}");
        assertFalse(distanceOnly.clear);
        assertNull(distanceOnly.maneuver);
        assertNull(distanceOnly.maneuverRaw);
        assertEquals(Integer.valueOf(150), distanceOnly.distanceM);

        // Real unrecognised iconId still reports UNKNOWN + maneuverRaw for remote diagnostics.
        VietmapTap.ParsedTurn unknown = VietmapTap.parseTurn("{\"iconId\":\"brand_new_icon\",\"distance\":80}");
        assertFalse(unknown.clear);
        assertEquals("UNKNOWN", unknown.maneuver);
        assertEquals("brand_new_icon", unknown.maneuverRaw);
        assertEquals(Integer.valueOf(80), unknown.distanceM);
    }

    @Test
    public void parseAlertsSkipsCorruptItemsSortsNearestFirstAndCapsAtFour() {
        final AtomicInteger decodeCalls = new AtomicInteger();
        VietmapTap.IconDecoder countingDecoder = new VietmapTap.IconDecoder() {
            @Override
            public byte[] decode(String base64) {
                decodeCalls.incrementAndGet();
                return UTF8_DECODER.decode(base64);
            }
        };

        String iconA = java.util.Base64.getEncoder().encodeToString("pngA".getBytes(StandardCharsets.UTF_8));
        List<Object> input = Arrays.<Object>asList(
                "{malformed json",
                "{\"distance\":null,\"speedLimit\":50}",
                "{\"distance\":-10,\"speedLimit\":50}",
                "{\"distance\":500,\"speedLimit\":80,\"image\":null}",
                "{\"distance\":120,\"speedLimit\":60,\"image\":\"" + iconA + "\"}",
                "{\"distance\":300,\"speedLimit\":0}",
                "{\"distance\":50,\"speedLimit\":50}",
                "{\"distance\":800,\"speedLimit\":90}",
                "{\"distance\":200,\"speedLimit\":70}"
        );

        List<NavInfoClient.Alert> out = VietmapTap.parseAlerts(input, countingDecoder);
        assertEquals(4, out.size());
        // Only the 4 nearest alerts are decoded.
        assertEquals(4, decodeCalls.get());
        assertEquals(Arrays.asList(
                new NavInfoClient.Alert(50, 50, null),
                new NavInfoClient.Alert(120, 60, "pngA".getBytes(StandardCharsets.UTF_8)),
                new NavInfoClient.Alert(200, 70, null),
                new NavInfoClient.Alert(300, null, null)
        ), out);
    }

    @Test
    public void speedBoundsMatchNavContract() {
        assertNull(VietmapTap.validSpeedLimit(0));
        assertNull(VietmapTap.validSpeedLimit(-5));
        assertNull(VietmapTap.validSpeedLimit(301));
        assertEquals(Integer.valueOf(60), VietmapTap.validSpeedLimit(60));

        assertEquals(Integer.valueOf(0), VietmapTap.validCurrentSpeed(0));
        assertNull(VietmapTap.validCurrentSpeed(-1));
        assertNull(VietmapTap.validCurrentSpeed(301));
        assertEquals(Integer.valueOf(120), VietmapTap.validCurrentSpeed(120));

        assertEquals(Collections.emptyList(), VietmapTap.parseAlerts("not-a-list", UTF8_DECODER));
    }
}
