package io.github.homelouis.carops;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** The wallpaper, plus a small blurred copy of it that every glass surface samples. */
final class Backdrop extends View {
    private static final int SHRINK = 4;

    private final Look look;
    private final String scene;
    private final Bitmap photo;
    private final boolean live, through; // The moving background shows through where no card lies.
    private Bitmap shot;
    private final Drawable full, small;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final List<View> glass = new ArrayList<>();
    private final RectF oval = new RectF();
    private Bitmap blurred;
    private BitmapShader shader;
    private float cx, cy, sweep;

    Backdrop(Context c, Look look, String scene, Bitmap photo, boolean through, Bitmap shot) {
        super(c);
        this.look = look;
        this.scene = scene.equals("photo") && photo == null ? "plain" : scene;
        this.photo = photo;
        this.through = through;
        this.shot = shot;
        live = LiveView.SCENES.contains(scene);
        full = sceneDrawable();
        small = sceneDrawable();
        cx = look.px(588);
        cy = look.px(346);
    }

    private Drawable sceneDrawable() {
        if (live || scene.equals("gauge") || scene.equals("photo")) return null;
        int id = getResources().getIdentifier("scene_" + scene + (look.dark ? "_dark" : "_light"), "drawable", getContext().getPackageName());
        return id == 0 ? null : getContext().getDrawable(id).mutate();
    }

    /** Speed as a share of the dial, 0 to 1. */
    void setSpeed(float share) {
        if (!scene.equals("gauge") || Math.abs(share * 270 - sweep) < .5f) return;
        sweep = share * 270;
        refresh();
    }

    /** Keeps the big dial centred on the speedometer card. */
    void setCentre(float x, float y) {
        if (Math.abs(x - cx) < 1 && Math.abs(y - cy) < 1) return;
        cx = x;
        cy = y;
        refresh();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { refresh(); }

    @Override protected void onDraw(Canvas c) { if (!through) paintScene(c, full); }

    /** A new still copy of the moving background, for the glass. */
    void setShot(Bitmap b) {
        shot = b;
        if (live) refresh();
    }

    void refresh() {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        int sw = (w + SHRINK - 1) / SHRINK, sh = (h + SHRINK - 1) / SHRINK;
        if (blurred == null || blurred.getWidth() != sw || blurred.getHeight() != sh) {
            blurred = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888);
        }
        Canvas c = new Canvas(blurred);
        c.scale(1f / SHRINK, 1f / SHRINK);
        paintScene(c, small);
        blur(blurred, Math.max(1, Math.round(look.px(look.blur()) / (float) SHRINK)));
        shader = new BitmapShader(blurred, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        invalidate();
        for (View v : glass) v.invalidate();
    }

    private void paintScene(Canvas c, Drawable d) {
        int w = getWidth(), h = getHeight();
        if (live) {
            oval.set(0, 0, w, h);
            if (shot != null) c.drawBitmap(shot, null, oval, paint); else c.drawColor(look.dark ? 0xFF10151C : 0xFFDDE5EB);
        } else if (scene.equals("photo")) {
            float s = Math.max(w / (float) photo.getWidth(), h / (float) photo.getHeight());
            float pw = photo.getWidth() * s, ph = photo.getHeight() * s;
            oval.set((w - pw) / 2, (h - ph) / 2, (w + pw) / 2, (h + ph) / 2);
            c.drawBitmap(photo, null, oval, paint);
            c.drawColor(look.dark ? 0x66080A0C : 0x4DF6F9FB);
        } else if (d != null) {
            float s = Math.max(w / 1250f, h / 750f);
            int dw = Math.round(1250 * s), dh = Math.round(750 * s);
            d.setBounds((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2);
            d.draw(c);
        } else {
            paintDial(c, w, h);
        }
    }

    private void paintDial(Canvas c, int w, int h) {
        Paint p = paint;
        p.setColor(0xFF000000); // A shader is drawn with the paint's alpha.
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, 0, w, h, look.dark ? 0xFF17191C : 0xFFFBFCFD, look.dark ? 0xFF08090A : 0xFFDFE5EA, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        circle(c, 410, 110, look.ring, 360, 0);
        circle(c, 410, 110, look.glow, sweep, 0);
        circle(c, 325, 16, look.line, 360, 12.18f);
        circle(c, 520, 20, look.line, 360, 14.336f);
        circle(c, 600, 1.5f, look.line, 360, 0);
        p.setStyle(Paint.Style.FILL);
    }

    private void circle(Canvas c, float r, float width, int color, float degrees, float gap) {
        if (degrees <= 0) return;
        r *= look.u;
        paint.setColor(color);
        paint.setStrokeWidth(width * look.u);
        paint.setPathEffect(gap == 0 ? null : new DashPathEffect(new float[]{2 * look.u, gap * look.u}, 0));
        oval.set(cx - r, cy - r, cx + r, cy + r);
        c.drawArc(oval, 135, degrees, false, paint);
        paint.setPathEffect(null);
    }

    /** Three box passes, close to a Gaussian. The bitmap is opaque, so alpha is ignored. */
    private static void blur(Bitmap b, int r) {
        int w = b.getWidth(), h = b.getHeight();
        int[] a = new int[w * h], t = new int[w * h];
        b.getPixels(a, 0, w, 0, 0, w, h);
        for (int i = 0; i < 3; i++) {
            pass(a, t, w, h, r); // Each pass also transposes, so two passes bring it back upright.
            pass(t, a, h, w, r);
        }
        b.setPixels(a, 0, w, 0, 0, w, h);
    }

    private static void pass(int[] in, int[] out, int w, int h, int r) {
        int n = 2 * r + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w, sr = 0, sg = 0, sb = 0;
            for (int i = -r; i <= r; i++) {
                int p = in[row + Math.min(w - 1, Math.max(0, i))];
                sr += p >> 16 & 255; sg += p >> 8 & 255; sb += p & 255;
            }
            for (int x = 0; x < w; x++) {
                out[x * h + y] = 0xFF000000 | sr / n << 16 | sg / n << 8 | sb / n;
                int q = in[row + Math.max(0, x - r)], p = in[row + Math.min(w - 1, x + r + 1)];
                sr += (p >> 16 & 255) - (q >> 16 & 255);
                sg += (p >> 8 & 255) - (q >> 8 & 255);
                sb += (p & 255) - (q & 255);
            }
        }
    }

    /** Gives a view a glass background. tint 0 follows the user's glass setting. */
    void applyGlass(View v, float radius, int tint) {
        glass.add(v);
        v.setBackground(new Glass(v, radius * look.u, tint));
    }

    private final class Glass extends Drawable {
        private final View host;
        private final float radius;
        private final int tint;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix matrix = new Matrix();
        private final RectF box = new RectF();
        private final int[] at = new int[2], origin = new int[2];

        Glass(View host, float radius, int tint) {
            this.host = host;
            this.radius = radius;
            this.tint = tint;
            ColorMatrix m = new ColorMatrix();
            m.setSaturation(1.5f);
            fill.setColorFilter(new ColorMatrixColorFilter(m));
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(Math.max(1.5f, 1.6f * look.u));
        }

        @Override protected void onBoundsChange(Rect b) {
            edge.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                    new int[]{look.edge, look.edge2, look.edge2}, new float[]{0, .45f, 1}, Shader.TileMode.CLAMP));
        }

        @Override public void draw(Canvas c) {
            box.set(getBounds());
            if (shader != null) {
                host.getLocationInWindow(at);
                Backdrop.this.getLocationInWindow(origin);
                matrix.setScale(SHRINK, SHRINK);
                matrix.postTranslate(origin[0] - at[0], origin[1] - at[1]);
                shader.setLocalMatrix(matrix);
                fill.setShader(shader);
                c.drawRoundRect(box, radius, radius, fill);
                fill.setShader(null);
            }
            ColorFilter keep = fill.getColorFilter();
            fill.setColorFilter(null);
            fill.setColor(tint != 0 ? tint : look.glass());
            c.drawRoundRect(box, radius, radius, fill);
            fill.setColorFilter(keep);
            fill.setColor(0xFFFFFFFF);
            if (radius > 0) {
                float in = edge.getStrokeWidth() / 2;
                box.inset(in, in);
                c.drawRoundRect(box, radius - in, radius - in, edge);
            }
        }

        @Override public void getOutline(Outline o) { o.setRoundRect(getBounds(), radius); }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
