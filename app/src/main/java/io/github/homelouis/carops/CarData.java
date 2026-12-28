package io.github.homelouis.carops;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.provider.Settings;

/**
 * Trip, fuel and steering wheel figures from the unit's own CAN bus service. It only ever reads. On units without that service nothing happens.
 * The service has no public library, so its calls are written out by hand: the numbers are its transaction codes.
 */
final class CarData implements ServiceConnection {
    private static final String SERVICE = "com.spd.carinfo.ICarInfoAidlInterface", CALLBACK = "com.spd.carinfo.ICarInfoAidlCallback";
    private static final String[] GROUPS = {"Instruments", "ReverseAndAVM"};
    private static final int REGISTER = 1, UNREGISTER = 2, GET_BUNDLE = 12, ON_FLOAT = 2, ON_BUNDLE = 4;
    private static final int AVERAGE = 100003, TRIP_A = 100150, WHEEL = 140057;
    /** Other CAN boxes number their units differently, so only the family checked on a real car is used. */
    private static final int RAISE_HONDA = 0x0103;
    private static final long FORGET_MS = 14 * 86_400_000L;

    private final Context context;
    private final SharedPreferences prefs;
    private final Runnable changed, turned;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private IBinder service;
    private boolean bound;
    /** Trip A in km and its average in km/l. Below zero means unknown. */
    float trip = -1, average = -1;
    /** The service sends the wheel as a share of this many degrees, from -1 to 1. */
    private static final float WHEEL_DEGREES = 540;
    /** Steering wheel angle in degrees, about twice a second while it turns. NaN until it has been turned. */
    volatile float wheel = Float.NaN;

    private final Binder callback = new Binder() {
        @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags) throws RemoteException {
            if (code < 1 || code > ON_BUNDLE) return super.onTransact(code, in, out, flags);
            in.enforceInterface(CALLBACK);
            int id = in.readInt();
            if (code == ON_BUNDLE && (id == AVERAGE || id == TRIP_A) && in.readInt() != 0) {
                Bundle b = Bundle.CREATOR.createFromParcel(in);
                handler.post(() -> { if (service != null && take(id, b)) changed.run(); });
            }
            if (code == ON_FLOAT && id == WHEEL) {
                float a = in.readFloat();
                if (Math.abs(a) <= 1) {
                    wheel = a * WHEEL_DEGREES;
                    handler.post(turned);
                }
            }
            if (out != null) out.writeNoException();
            return true;
        }
    };

    CarData(Context context, SharedPreferences prefs, Runnable changed, Runnable turned) {
        this.context = context;
        this.prefs = prefs;
        this.changed = changed;
        this.turned = turned;
    }

    void start() {
        if (bound || Settings.System.getInt(context.getContentResolver(), "SETTING_FACTORY_CAR", 0) >>> 16 != RAISE_HONDA) return;
        try {
            bound = context.bindService(new Intent("com.spd.carinfo.service").setPackage("com.spd.carinfo"), this, Context.BIND_AUTO_CREATE);
            if (!bound) context.unbindService(this);
        } catch (RuntimeException e) { bound = false; }
    }

    void stop() {
        if (!bound) return;
        if (service != null) call(UNREGISTER, 0);
        service = null;
        wheel = Float.NaN;
        bound = false;
        context.unbindService(this);
    }

    /** True while the car itself supplies the distance, so GPS must not add the same kilometres again. */
    boolean counts() {
        return prefs.contains("trip") && Math.abs(System.currentTimeMillis() - prefs.getLong("tripAt", 0)) < FORGET_MS;
    }

    @Override public void onServiceConnected(ComponentName n, IBinder b) {
        if (!bound) return;
        service = b;
        call(REGISTER, 0);
        boolean a = take(AVERAGE, call(GET_BUNDLE, AVERAGE)), t = take(TRIP_A, call(GET_BUNDLE, TRIP_A));
        if (a || t) changed.run();
    }

    @Override public void onServiceDisconnected(ComponentName n) {
        service = null;
        trip = average = -1;
        wheel = Float.NaN;
        changed.run();
    }

    private Bundle call(int code, int id) {
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            in.writeInterfaceToken(SERVICE);
            if (code == GET_BUNDLE) {
                in.writeInt(id);
                in.writeInt(0);
            } else {
                in.writeString(context.getPackageName());
                in.writeStringArray(GROUPS);
                if (code == REGISTER) in.writeStrongBinder(callback);
            }
            if (!service.transact(code, in, out, 0)) return null;
            out.readException();
            return code == GET_BUNDLE && out.readInt() != 0 ? Bundle.CREATOR.createFromParcel(out) : null;
        } catch (RemoteException | RuntimeException e) {
            return null; // The unit's service is restarting or differs from the one we know.
        } finally {
            in.recycle();
            out.recycle();
        }
    }

    /** Zero is what the service answers before the car has said anything, so it is never used. */
    private boolean take(int id, Bundle b) {
        if (b == null) return false;
        float v = b.getFloat("value");
        int unit = b.getInt("unit");
        if (!(v > 0) || v > 10_000) v = -1;
        if (id == AVERAGE) {
            v = v < 0 ? -1 : unit == 1 ? v : unit == 2 ? 100 / v : v * 0.42514f; // 0 is US mpg, 1 km/l, 2 l/100 km.
            if (v == average) return false;
            average = v;
            return true;
        }
        if (v > 0 && unit == 1) v *= 1.609344f;
        if (v == trip) return false;
        trip = v;
        if (v > 0) count(Math.round(v * 10));
        return true;
    }

    /**
     * Trip A keeps counting in the car while CarOps is not even running, so what it gained since last time was really driven.
     * A smaller number means the driver reset it: then all of it is new.
     */
    private void count(int now) {
        SharedPreferences.Editor e = prefs.edit();
        if (counts()) {
            int before = prefs.getInt("trip", now);
            int gained = now >= before ? now - before : now;
            if (gained < 20_000) Drive.add(prefs, e, gained * 100.0); // Over 2,000 km at once is a bad reading.
        }
        e.putInt("trip", now).putLong("tripAt", System.currentTimeMillis()).apply();
    }
}
