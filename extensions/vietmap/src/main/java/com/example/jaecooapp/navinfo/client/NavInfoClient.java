// Copy of JaecooApp/tools/navinfo/NavInfoClient.java (the original lives there; keep both identical, see docs/navinfo-contract.md).
package com.example.jaecooapp.navinfo.client;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Sends what a patched map app shows to JaecooApp, as version 1 of the navinfo contract
 * (docs/navinfo-contract.md). Shared by every patch: an app's adapter (VietmapTap, later a
 * Waze one) only calls the setters; this class keeps the snapshot, builds the Bundle and calls
 * JaecooApp's provider at once when a value changes and every {@link #HEARTBEAT_MS} while the
 * app runs, so JaecooApp can tell a quiet road from a closed app.
 *
 * Nothing here may break the app it lives in: every error is swallowed, and logged once under
 * the tag {@code JaecooTap} along with the first send and each time JaecooApp becomes
 * reachable or not. Calls run on one daemon thread. Key names must match JaecooApp's
 * NavContract.
 */
public final class NavInfoClient {

    private static final Uri AUTHORITY = Uri.parse("content://com.example.jaecooapp.navinfo");
    private static final String METHOD = "snapshot";
    private static final String VERSION = "1";
    private static final String TAG = "JaecooTap";
    private static final long HEARTBEAT_MS = 1000L;
    /** After JaecooApp could not be reached (not installed, older version), wait this long. */
    private static final long RETRY_MS = 10_000L;
    /** JaecooApp drops bigger icons; leaving them out keeps each call small. */
    public static final int MAX_ICON_BYTES = 65_536;

    /** One alert on the road ahead; {@code limitKmh} and {@code iconPng} may be null. */
    public static final class Alert {
        final int distanceM;
        final Integer limitKmh;
        final byte[] iconPng;

        public Alert(int distanceM, Integer limitKmh, byte[] iconPng) {
            this.distanceM = distanceM;
            this.limitKmh = limitKmh;
            this.iconPng = iconPng != null && iconPng.length <= MAX_ICON_BYTES ? iconPng : null;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Alert)) return false;
            Alert other = (Alert) o;
            return distanceM == other.distanceM && Objects.equals(limitKmh, other.limitKmh) && Arrays.equals(iconPng, other.iconPng);
        }

        @Override
        public int hashCode() {
            return Objects.hash(distanceM, limitKmh) * 31 + Arrays.hashCode(iconPng);
        }
    }

    private static NavInfoClient instance;

    private final Context context;
    private final ScheduledExecutorService executor;
    private final Object lock = new Object();

    private Integer speedLimitKmh;
    private Integer currentSpeedKmh;
    private List<Alert> alerts = new ArrayList<>();
    private Boolean navigating;
    private String maneuver;
    private Integer maneuverDistanceM;
    private String street;
    private String nextStreet;
    private Integer remainingM;
    private Long etaEpochMs;
    private String maneuverRaw;

    private long retryAtMs;
    /** Null until the first send; logged when it changes. */
    private Boolean reachable;
    private boolean refusedLogged;
    private boolean errorLogged;

    private NavInfoClient(Context context) {
        this.context = context.getApplicationContext();
        executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "jaecoo-navinfo");
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleWithFixedDelay(this::send, HEARTBEAT_MS, HEARTBEAT_MS, TimeUnit.MILLISECONDS);
        Log.i(TAG, "started, sending to JaecooApp");
    }

    /** The client of this app, started on first use. */
    public static synchronized NavInfoClient get(Context context) {
        if (instance == null) instance = new NavInfoClient(context);
        return instance;
    }

    /** km/h; null when the app shows no sign. */
    public void setSpeedLimit(Integer kmh) {
        synchronized (lock) {
            if (Objects.equals(speedLimitKmh, kmh)) return;
            speedLimitKmh = kmh;
        }
        sendSoon();
    }

    public void setCurrentSpeed(Integer kmh) {
        synchronized (lock) {
            if (Objects.equals(currentSpeedKmh, kmh)) return;
            currentSpeedKmh = kmh;
        }
        sendSoon();
    }

    /** Upcoming alerts, nearest first. */
    public void setAlerts(List<Alert> next) {
        synchronized (lock) {
            if (alerts.equals(next)) return;
            alerts = new ArrayList<>(next);
        }
        sendSoon();
    }

    public void setNavigating(Boolean value) {
        synchronized (lock) {
            if (Objects.equals(navigating, value)) return;
            navigating = value;
        }
        sendSoon();
    }

    /**
     * {@code maneuver} is a name of JaecooApp's Maneuver enum (LEFT, U_TURN, ...); {@code maneuverRaw}
     * is the app's own code for it, sent for diagnosis only; any value may be null.
     */
    public void setGuidance(String maneuver, Integer maneuverDistanceM, String street, String nextStreet, Integer remainingM, Long etaEpochMs, String maneuverRaw) {
        synchronized (lock) {
            boolean same = Objects.equals(this.maneuver, maneuver) && Objects.equals(this.maneuverDistanceM, maneuverDistanceM)
                    && Objects.equals(this.street, street) && Objects.equals(this.nextStreet, nextStreet)
                    && Objects.equals(this.remainingM, remainingM) && Objects.equals(this.etaEpochMs, etaEpochMs)
                    && Objects.equals(this.maneuverRaw, maneuverRaw);
            if (same) return;
            this.maneuver = maneuver;
            this.maneuverDistanceM = maneuverDistanceM;
            this.street = street;
            this.nextStreet = nextStreet;
            this.remainingM = remainingM;
            this.etaEpochMs = etaEpochMs;
            this.maneuverRaw = maneuverRaw;
        }
        sendSoon();
    }

    private void sendSoon() {
        try {
            executor.execute(this::send);
        } catch (Throwable t) {
            // Never let the client break the app.
            logErrorOnce(t);
        }
    }

    private void send() {
        try {
            long now = SystemClock.elapsedRealtime();
            if (now < retryAtMs) return;
            Bundle extras = snapshot();
            try {
                Bundle reply = context.getContentResolver().call(AUTHORITY, METHOD, VERSION, extras);
                if (!Boolean.TRUE.equals(reachable)) Log.i(TAG, "JaecooApp reached");
                reachable = true;
                if (reply != null && !reply.getBoolean("accepted", false) && !refusedLogged) {
                    refusedLogged = true;
                    Log.w(TAG, "JaecooApp refused the snapshot (contract version " + reply.getInt("version", -1) + ")");
                }
            } catch (RuntimeException unreachable) {
                if (!Boolean.FALSE.equals(reachable)) Log.w(TAG, "cannot reach JaecooApp, retrying every 10 s: " + unreachable);
                reachable = false;
                retryAtMs = now + RETRY_MS;
            }
        } catch (Throwable t) {
            // Never let the client break the app.
            logErrorOnce(t);
        }
    }

    /** The current values as contract keys; a null value is left out. */
    private Bundle snapshot() {
        Bundle extras = new Bundle();
        synchronized (lock) {
            putInt(extras, "speed_limit_kmh", speedLimitKmh);
            putInt(extras, "current_speed_kmh", currentSpeedKmh);
            ArrayList<Bundle> list = new ArrayList<>();
            for (Alert alert : alerts) {
                Bundle item = new Bundle();
                item.putInt("distance_m", alert.distanceM);
                putInt(item, "limit_kmh", alert.limitKmh);
                if (alert.iconPng != null) item.putByteArray("icon_png", alert.iconPng);
                list.add(item);
            }
            extras.putParcelableArrayList("alerts", list);
            if (navigating != null) extras.putBoolean("navigating", navigating);
            if (maneuver != null) extras.putString("maneuver", maneuver);
            putInt(extras, "maneuver_distance_m", maneuverDistanceM);
            if (street != null) extras.putString("street", street);
            if (nextStreet != null) extras.putString("next_street", nextStreet);
            putInt(extras, "remaining_m", remainingM);
            if (etaEpochMs != null) extras.putLong("eta_epoch_ms", etaEpochMs);
            if (maneuverRaw != null) extras.putString("maneuver_raw", maneuverRaw);
        }
        return extras;
    }

    private static void putInt(Bundle bundle, String key, Integer value) {
        if (value != null) bundle.putInt(key, value);
    }

    private void logErrorOnce(Throwable t) {
        if (errorLogged) return;
        errorLogged = true;
        Log.w(TAG, "tap failed", t);
    }
}
