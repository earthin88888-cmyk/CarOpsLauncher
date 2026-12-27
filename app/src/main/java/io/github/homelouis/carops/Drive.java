package io.github.homelouis.carops;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;

/** Speed, heading and distance from GPS while the home screen is visible. */
final class Drive implements LocationListener {
    private static final long STALE_MS = 4000;

    private final Context context;
    private final SharedPreferences prefs;
    private final Runnable changed;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable expire;
    private Location last;
    private double pending; // Metres driven since the odometer was last saved.
    int speed = -1;
    float bearing = Float.NaN;

    Drive(Context context, SharedPreferences prefs, Runnable changed) {
        this.context = context;
        this.prefs = prefs;
        this.changed = changed;
        expire = () -> { speed = -1; bearing = Float.NaN; changed.run(); };
    }

    boolean allowed() {
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    void start() {
        if (!allowed()) return;
        LocationManager m = context.getSystemService(LocationManager.class);
        if (!m.getAllProviders().contains(LocationManager.GPS_PROVIDER)) return;
        if (last == null) last = m.getLastKnownLocation(LocationManager.GPS_PROVIDER);
        m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500, 0, this);
    }

    void stop() {
        context.getSystemService(LocationManager.class).removeUpdates(this);
        handler.removeCallbacks(expire);
        saveDistance();
        speed = -1;
    }

    Location where() { return last; }

    @Override public void onLocationChanged(Location now) {
        float ms = now.hasSpeed() ? now.getSpeed() : 0;
        speed = Math.round(ms * 3.6f);
        bearing = now.hasBearing() && ms > 1.5f ? now.getBearing() : Float.NaN;
        if (last != null && ms > 1 && now.getAccuracy() < 30) {
            double sec = (now.getElapsedRealtimeNanos() - last.getElapsedRealtimeNanos()) / 1e9;
            float d = last.distanceTo(now);
            // Skip jumps: more than twice what this speed could cover.
            if (sec > 0 && sec < 30 && d < ms * sec * 2 + 15) pending += d;
            if (pending >= 1000) saveDistance();
        }
        last = now;
        handler.removeCallbacks(expire);
        handler.postDelayed(expire, STALE_MS);
        changed.run();
    }

    /** Whole kilometres go to the odometer once the owner has set it; metres carry over. */
    private void saveDistance() {
        double total = prefs.getFloat("metres", 0) + pending;
        pending = 0;
        SharedPreferences.Editor e = prefs.edit();
        if (prefs.getInt("odo", 0) > 0) e.putInt("odo", prefs.getInt("odo", 0) + (int) (total / 1000));
        e.putFloat("metres", (float) (total % 1000)).apply();
    }

    @Override public void onProviderDisabled(String p) { expire.run(); }
    @Override public void onProviderEnabled(String p) {}
}
