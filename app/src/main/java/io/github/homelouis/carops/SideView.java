package io.github.homelouis.carops;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** A dashboard seen from the seats: the screen in the middle and the steering wheel on one side. */
final class SideView extends View {
    private final Look look;
    private final boolean left;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path top = new Path();

    SideView(Context c, Look look, boolean left) {
        super(c);
        this.look = look;
        this.left = left;
        top.moveTo(-200, 14);
        top.cubicTo(-190, -34, -150, -52, -90, -54);
        top.lineTo(90, -54);
        top.cubicTo(150, -52, 190, -34, 200, 14);
    }

    @Override protected void onDraw(Canvas c) {
        float s = Math.min(getWidth() / 420f, getHeight() / 220f);
        c.translate(getWidth() / 2f, getHeight() / 2f);
        c.scale(s, s);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(look.line);
        p.setStrokeWidth(5);
        c.drawPath(top, p);

        p.setStyle(Paint.Style.FILL);
        p.setColor(look.ink);
        c.drawRoundRect(-56, -34, 56, 34, 9, 9, p);
        p.setColor(look.dark ? 0xFF1B2127 : 0xFFF2F5F7);
        c.drawRoundRect(-51, -29, 51, 29, 5, 5, p);
        float to = left ? -1 : 1; // The lit buttons lie on the driver's side.
        p.setColor(look.soft);
        c.drawRoundRect(Math.min(-to * 44, to * 2), -22, Math.max(-to * 44, to * 2), 22, 4, 4, p);
        p.setColor(look.accent);
        for (int i = 0; i < 3; i++) c.drawRoundRect(Math.min(to * 12, to * 44), -22 + i * 16, Math.max(to * 12, to * 44), -10 + i * 16, 4, 4, p);

        c.translate(to * 128, 34);
        p.setStyle(Paint.Style.STROKE);
        p.setColor(look.ink);
        p.setStrokeWidth(13);
        c.drawCircle(0, 0, 56, p);
        p.setStrokeWidth(11);
        c.drawLine(-50, 2, 50, 2, p);
        c.drawLine(0, 6, 0, 50, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(0, 4, 19, p);
        p.setColor(look.accent);
        c.drawCircle(0, 4, 7, p);
    }
}
