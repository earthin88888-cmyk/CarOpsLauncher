package io.github.homelouis.carops;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

import java.util.Locale;

/** Speedometer, 0 to 180 km/h over 270 degrees. "Bare" shows only the figures, for lying straight on a picture. */
final class GaugeView extends View {
    static final int MAX = 180;
    private final Look look;
    private final boolean bare;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF(-160, -160, 160, 160);
    private float shown;
    private int speed = -1;
    private boolean over;
    private String fuel, trip, tripName;
    private ValueAnimator anim;

    GaugeView(Context c, Look look, boolean bare) {
        super(c);
        this.look = look;
        this.bare = bare;
        setSpeed(-1, false);
    }

    /** speed below zero means there is no GPS fix. */
    void setSpeed(int speed, boolean over) {
        setContentDescription(speed < 0 ? Lang.t("ยังไม่มีสัญญาณ GPS", "No GPS signal yet") : Lang.t("ความเร็ว ", "Speed ") + speed + Lang.t(" กิโลเมตรต่อชั่วโมง", " kilometres per hour"));
        if (speed == this.speed && over == this.over) return;
        this.speed = speed;
        this.over = over;
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(shown, Math.min(MAX, Math.max(0, speed)));
        anim.setDuration(700);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> { shown = (float) a.getAnimatedValue(); invalidate(); });
        anim.start();
        invalidate();
    }

    /** Average use in km/l, and a distance with its name. Below zero or null hides one. */
    void setCar(float average, String distance, String name) {
        fuel = average < 0 ? null : String.format(Locale.US, "%.1f", average);
        trip = distance;
        tripName = name;
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        if (bare) { drawBare(c); return; }
        float s = Math.min(getWidth() / 360f, getHeight() / 292f);
        c.translate(getWidth() / 2f, (getHeight() - 292 * s) / 2 + 170 * s);
        c.scale(s, s);
        p.setTypeface(Look.face(getContext(), false));
        p.setTextAlign(Paint.Align.CENTER);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(14);
        p.setColor(look.soft);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawArc(arc, 135, 270, false, p);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setColor(over ? look.warn : look.accent);
        c.drawArc(arc, 135, shown * 1.5f, false, p);

        for (int v = 0; v <= MAX; v += 5) {
            boolean major = v % 20 == 0;
            c.save();
            c.rotate(v * 1.5f - 135);
            p.setColor(major ? look.ink : look.dim);
            p.setStrokeWidth(major ? 3 : 1.4f);
            c.drawLine(0, major ? -137 : -139.5f, 0, major ? -149 : -146.5f, p);
            c.restore();
        }
        c.save();
        c.rotate(shown * 1.5f - 135);
        p.setColor(look.ink);
        p.setStrokeWidth(6);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(0, -128, 0, -168, p);
        c.restore();

        p.setStyle(Paint.Style.FILL);
        p.setTextSize(18);
        p.setColor(look.dim);
        for (int v = 0; v <= MAX; v += 20) {
            double a = Math.toRadians(v * 1.5 - 225);
            c.drawText(String.valueOf(v), (float) Math.cos(a) * 117, (float) Math.sin(a) * 117 + 6, p);
        }
        p.setTextSize(20);
        c.drawText(speed < 0 ? Lang.t("รอ GPS", "No GPS") : Lang.t("กม./ชม.", "km/h"), 0, 68, p);
        p.setTextSize(104);
        p.setColor(over ? look.warn : look.ink);
        c.drawText(speed < 0 ? "--" : String.valueOf(speed), 0, 34, p);
        boolean both = fuel != null && trip != null;
        if (fuel != null) figure(c, both ? -42 : 0, fuel, Lang.t("กม./ล.", "km/L"));
        if (trip != null) figure(c, both ? 27 : 0, trip, tripName);
    }

    private void drawBare(Canvas c) {
        float w = getWidth(), h = getHeight(), n = Math.min(h * .72f, w * .42f), small = Math.max(20 * look.u, n * .17f), mid = w / 2;
        boolean info = fuel != null || trip != null;
        float base = info ? h * .5f + n * .24f : h / 2 + n * .36f;
        String s = speed < 0 ? "--" : String.valueOf(speed), unit = speed < 0 ? Lang.t("รอ GPS", "No GPS") : Lang.t("กม./ชม.", "km/h");
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(Look.face(getContext(), true));
        p.setTextAlign(Paint.Align.LEFT);
        p.setShadowLayer(16 * look.u, 0, 2 * look.u, look.shade);
        p.setTextSize(small);
        float uw = p.measureText(unit);
        p.setTextSize(n);
        float sw = p.measureText(s), x = mid - (sw + uw + n * .1f) / 2;
        p.setColor(over ? look.warn : look.ink);
        c.drawText(s, x, base, p);
        p.setTextSize(small);
        p.setColor(look.ink);
        c.drawText(unit, x + sw + n * .1f, base, p);
        p.clearShadowLayer();
        if (!info) return;
        String line = (fuel == null ? "" : fuel + " " + Lang.t("กม./ล.", "km/L")) + (fuel != null && trip != null ? "     " : "") + (trip == null ? "" : tripName.replace(Lang.t(" กม.", " km"), "") + " " + trip + Lang.t(" กม.", " km"));
        p.setTypeface(Look.face(getContext(), false));
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(21 * look.u);
        float lw = p.measureText(line) / 2 + 20 * look.u, y = Math.min(h - 40 * look.u, base + n * .12f);
        p.setColor(look.veil);
        c.drawRoundRect(mid - lw, y, mid + lw, y + 38 * look.u, 14 * look.u, 14 * look.u, p);
        p.setColor(look.ink);
        c.drawText(line, mid, y + 26.5f * look.u, p);
    }

    private void figure(Canvas c, float x, String value, String name) {
        p.setTextSize(value.length() > 5 ? 18 : 21);
        p.setColor(look.ink);
        c.drawText(value, x, 101, p);
        p.setTextSize(12);
        p.setColor(look.dim);
        c.drawText(name, x, 117, p);
    }
}
