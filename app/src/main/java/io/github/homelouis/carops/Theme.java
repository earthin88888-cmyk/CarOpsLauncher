package io.github.homelouis.carops;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the parts of the home screen lie, and the background that goes with it. Units: 1250 x 696.
 * They are written for a driver on the right, before mirroring the map toward the driver. For a driver on the left all is mirrored.
 */
final class Theme {
    static final class Box {
        final String part;
        final float x, y, w, h;
        final boolean bare; // Without a glass card.
        float x(boolean left) { return left ? 1250 - x - w : x; }

        Box(String s) {
            String[] a = s.trim().split(" ");
            bare = a[0].startsWith("~");
            part = bare ? a[0].substring(1) : a[0];
            x = Float.parseFloat(a[1]);
            y = Float.parseFloat(a[2]);
            w = Float.parseFloat(a[3]);
            h = Float.parseFloat(a[4]);
        }
    }

    static final Theme[] ALL = {
            new Theme("dmax", "plain", "D-MAX Hi-Lander", "map 12 70 510 505,gauge 538 70 700 315,music 538 397 700 178,dock 12 587 1226 96"),
            new Theme("road", "road", Lang.t("ถนนของฉัน", "My road"), "map 28 8 360 544,clock 892 8 330 150,music 892 178 330 374,dock 28 572 1194 100,~gauge 408 0 464 196"),
            new Theme("map", "terrain", Lang.t("แผนที่นำ", "Map first"), "map 28 8 780 664,gauge 828 8 394 236,music 828 264 394 218,dock 828 502 394 170"),
            new Theme("sky", "sky", Lang.t("ฟ้าตามจริง", "Real sky"), "map 28 8 410 664,gauge 846 322 376 230,music 458 322 368 230,dock 458 572 764 100,~clock 482 14 700 300"),
            new Theme("dial", "rings", Lang.t("หน้าปัดกลาง", "Centre dial"), "map 28 8 330 664,gauge 378 8 494 544,clock 892 8 330 150,weather 892 178 330 120,music 892 318 330 234,dock 378 572 844 100"),
            new Theme("music", "bars", Lang.t("เพลงนำ", "Music first"), "map 28 8 330 544,~music 392 348 542 204,gauge 968 8 254 262,clock 968 290 254 262,dock 28 572 1194 100"),
            new Theme("minimal", "glow", Lang.t("โล่ง", "Minimal"), "map 28 8 500 664,~gauge 570 42 620 360,~music 570 432 620 110,~dock 548 572 674 100"),
            new Theme("now", "gauge", Lang.t("ดั้งเดิม", "Classic"), "map 28 8 330 664,clock 378 8 412 128,weather 810 8 412 128,gauge 378 156 420 396,music 818 156 404 396,dock 378 572 844 100")};

    final String id, background, name;
    final List<Box> boxes = new ArrayList<>();

    private Theme(String id, String background, String name, String layout) {
        this.id = id;
        this.background = background;
        this.name = name;
        for (String s : layout.split(",")) boxes.add(new Box(s));
    }

    static Theme of(String id) {
        for (Theme t : ALL) if (t.id.equals(id)) return t;
        return ALL[ALL.length - 1];
    }

    /** The speedometer that suits this theme. */
    String dial() { return id.equals("dial") ? "metal" : id.equals("map") || id.equals("music") ? "glow" : id.equals("sky") ? "line" : "ticks"; }

    boolean has(String part) {
        for (Box b : boxes) if (b.part.equals(part)) return true;
        return false;
    }

    /** A small drawing of the layout over a picture of its background. */
    static final class Thumb extends View {
        private final Theme theme;
        private final Bitmap picture;
        private final Look look;
        private final boolean left;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF r = new RectF();

        Thumb(Context c, Theme theme, Bitmap picture, Look look, boolean left) {
            super(c);
            this.theme = theme;
            this.picture = picture;
            this.look = look;
            this.left = left;
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), s = Math.min(w / 1250, h / 696);
            r.set(0, 0, w, h);
            boolean dark = look.dark || theme.id.equals("road");
            if (picture != null) {
                float k = Math.max(w / picture.getWidth(), h / picture.getHeight()), pw = picture.getWidth() * k, ph = picture.getHeight() * k;
                r.set((w - pw) / 2, (h - ph) / 2, (w + pw) / 2, (h + ph) / 2);
                boolean turn = left && LiveView.turns(theme.background);
                if (turn) { c.save(); c.scale(-1, 1, w / 2, 0); }
                c.drawBitmap(picture, null, r, p);
                if (turn) c.restore();
            } else c.drawColor(dark ? 0xFF17191C : 0xFFE3E9EE);
            for (Box b : theme.boxes) {
                float x = b.x(left);
                r.set(x * w / 1250, b.y * h / 696, (x + b.w) * w / 1250, (b.y + b.h) * h / 696);
                if (!b.bare) {
                    p.setColor(b.part.equals("map") ? dark ? 0xE6395A70 : 0xF0B9D4E4 : dark ? 0xC72A3036 : 0xD9FFFFFF);
                    c.drawRoundRect(r, 40 * s, 40 * s, p);
                }
                p.setColor(dark ? 0xFFF4F7F9 : 0xFF0E1317);
                p.setTypeface(Look.face(getContext(), true));
                p.setTextAlign(Paint.Align.CENTER);
                float size = b.part.equals("gauge") ? Math.min(b.h * .5f, b.w * .36f) : b.part.equals("clock") ? Math.min(b.h * .6f, b.w * .25f) : 0;
                if (size > 0) {
                    p.setTextSize(size * s);
                    c.drawText(b.part.equals("gauge") ? "60" : "10:24", r.centerX(), r.centerY() + size * s * .35f, p);
                } else if (b.part.equals("dock")) {
                    boolean two = b.h > 130;
                    int n = two ? 4 : 8;
                    for (int i = 0; i < 8; i++) c.drawCircle(r.left + r.width() * (i % n + .5f) / n, two ? r.top + r.height() * (i / 4 + .5f) / 2 : r.centerY(), 17 * s, p);
                } else if (b.part.equals("music")) {
                    p.setColor(look.accent);
                    c.drawCircle(b.bare ? r.right - 60 * s : r.centerX(), b.bare ? r.centerY() : r.bottom - Math.min(100, b.h * .3f) * s, 42 * s, p);
                }
            }
        }
    }
}
