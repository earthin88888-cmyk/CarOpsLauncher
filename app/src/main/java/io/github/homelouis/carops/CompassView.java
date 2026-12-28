package io.github.homelouis.carops;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** The way the car points: a tape that slides under a fixed mark, or a small needle with letters where room is short. */
final class CompassView extends View {
    private static final String[] LETTERS = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
    private static final int SPAN = 75; // Degrees the tape shows to each side.

    private final Look look;
    private final boolean small, bare;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mark = new Path();
    private float shown = Float.NaN, to = Float.NaN;
    private boolean live;
    private ValueAnimator anim;

    CompassView(Context c, Look look, boolean small, boolean bare) {
        super(c);
        this.look = look;
        this.small = small;
        this.bare = bare;
        setContentDescription(Lang.t("เข็มทิศ รอรถเคลื่อนที่", "Compass, waiting for the car to move"));
    }

    /** Degrees from north, or NaN when not known yet. Live is false when it is the last heading of a car that stands still. */
    void set(float heading, boolean live) {
        if (Float.compare(heading, to) == 0 && live == this.live) return;
        this.live = live;
        boolean turn = Float.compare(heading, to) != 0;
        to = heading;
        invalidate();
        if (!turn) return;
        if (anim != null) anim.cancel();
        if (Float.isNaN(heading)) { shown = heading; return; }
        setContentDescription(Lang.t("มุ่งหน้าทิศ", "Heading ") + name(heading));
        if (Float.isNaN(shown)) { shown = heading; return; }
        float from = shown, by = ((heading - from) % 360 + 540) % 360 - 180; // The short way round.
        anim = ValueAnimator.ofFloat(0, 1);
        anim.setDuration(700);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> { shown = (from + by * (float) a.getAnimatedValue() + 360) % 360; invalidate(); });
        anim.start();
    }

    static String name(float heading) {
        String[] names = {Lang.t("เหนือ", "north"), Lang.t("ตะวันออกเฉียงเหนือ", "north-east"), Lang.t("ตะวันออก", "east"), Lang.t("ตะวันออกเฉียงใต้", "south-east"), Lang.t("ใต้", "south"), Lang.t("ตะวันตกเฉียงใต้", "south-west"), Lang.t("ตะวันตก", "west"), Lang.t("ตะวันตกเฉียงเหนือ", "north-west")};
        return names[Math.round(heading / 45) % 8];
    }

    @Override protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas c) {
        p.setTextAlign(Paint.Align.CENTER);
        p.setAlpha(255);
        if (bare) p.setShadowLayer(10 * look.u, 0, look.u, look.shade);
        if (small) drawNeedle(c); else drawTape(c);
        p.clearShadowLayer();
    }

    private void drawTape(Canvas c) {
        float u = look.u, mid = getWidth() / 2f, half = Math.min(mid, 190 * u), text = 22 * u;
        if (Float.isNaN(shown)) {
            p.setTypeface(Look.face(getContext(), false));
            p.setTextSize(18 * u);
            p.setColor(bare ? look.ink : look.dim);
            c.drawText(Lang.t("เข็มทิศจะขึ้นเมื่อรถวิ่ง", "Compass starts when you drive"), mid, 28 * u, p);
            return;
        }
        for (int d = (int) Math.ceil((shown - SPAN) / 15) * 15; d <= shown + SPAN; d += 15) {
            float off = (d - shown) / SPAN, x = mid + off * half;
            int at = (d + 360) % 360, fade = (int) (255 * Math.min(1, (1 - Math.abs(off)) * 3) * (live ? 1 : .6f));
            if (at % 45 == 0) {
                boolean main = at % 90 == 0;
                p.setTypeface(Look.face(getContext(), main));
                p.setTextSize(main ? text : text * .8f);
                p.setColor(bare ? look.ink : at == 0 ? look.accent : main ? look.ink : look.dim);
                p.setAlpha(fade);
                c.drawText(LETTERS[at / 45], x, 33 * u, p);
            } else {
                p.setStrokeWidth(2 * u);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setColor(bare ? look.ink : look.dim);
                p.setAlpha(fade * 7 / 10);
                c.drawLine(x, 21 * u, x, 30 * u, p);
            }
        }
        p.setColor(bare ? look.ink : live ? look.accent : look.dim);
        mark.rewind();
        mark.moveTo(mid - 7 * u, 2 * u);
        mark.lineTo(mid + 7 * u, 2 * u);
        mark.lineTo(mid, 11 * u);
        mark.close();
        c.drawPath(mark, p);
    }

    /** The needle points to north, as on a real compass; the letters tell where the car goes. */
    private void drawNeedle(Canvas c) {
        if (Float.isNaN(shown)) return;
        float u = look.u, x = getWidth() / 2f, y = 17 * u;
        c.save();
        c.rotate(-shown, x, y);
        for (int side = 1; side >= -1; side -= 2) {
            mark.rewind();
            mark.moveTo(x - 6 * u, y);
            mark.lineTo(x + 6 * u, y);
            mark.lineTo(x, y - side * 15 * u);
            mark.close();
            p.setColor(side > 0 ? look.accent : look.dim);
            if (!live) p.setAlpha(150);
            c.drawPath(mark, p);
        }
        c.restore();
        p.setTypeface(Look.face(getContext(), true));
        p.setTextSize(19 * u);
        p.setColor(live ? look.ink : look.dim);
        c.drawText(LETTERS[Math.round(shown / 45) % 8], x, 52 * u, p);
    }
}
