package app.carhome.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import java.util.Arrays;

/** A car from above whose four wheels take the colour of their tyre. Drawn on 100 by 190 and then enlarged. */
final class TyreArt extends View {
    static final int WIDE = 100, HIGH = 190;
    private final Palette p;
    private final float k;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path body = new Path(), front = new Path(), rear = new Path();
    private int[] wheels = new int[4];

    /** k is real pixels for each of the units above. */
    TyreArt(Context c, Palette p, float k) {
        super(c);
        this.p = p;
        this.k = k;
        Arrays.fill(wheels, p.dot);
        body.moveTo(50, 4);
        body.cubicTo(72, 4, 82, 10, 84, 26);
        body.cubicTo(86, 50, 86, 140, 84, 166);
        body.cubicTo(82, 180, 74, 186, 50, 186);
        body.cubicTo(26, 186, 18, 180, 16, 166);
        body.cubicTo(14, 140, 14, 50, 16, 26);
        body.cubicTo(18, 10, 28, 4, 50, 4);
        body.close();
        front.moveTo(24, 68);
        front.cubicTo(36, 58, 64, 58, 76, 68);
        front.lineTo(70, 84);
        front.cubicTo(60, 79, 40, 79, 30, 84);
        front.close();
        rear.moveTo(30, 148);
        rear.cubicTo(40, 152, 60, 152, 70, 148);
        rear.lineTo(75, 162);
        rear.cubicTo(62, 168, 38, 168, 25, 162);
        rear.close();
    }

    void show(int[] colours) {
        if (Arrays.equals(colours, wheels)) return;
        wheels = colours;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        c.save();
        c.scale(k, k);
        for (int i = 0; i < 4; i++) {
            float x = i % 2 == 0 ? 5 : 77, y = i < 2 ? 28 : 128;
            fill.setColor(wheels[i]);
            c.drawRoundRect(new RectF(x, y, x + 18, y + 38), 6, 6, fill);
        }
        fill.setColor(p.line);
        c.drawPath(body, fill);
        fill.setColor(p.panel);
        c.drawPath(front, fill);
        c.drawPath(rear, fill);
        c.restore();
    }
}
