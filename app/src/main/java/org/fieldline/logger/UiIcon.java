package org.fieldline.logger;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;

/** Small line icons drawn on a 24 unit grid, so the app needs no icon library. */
final class UiIcon extends Drawable {
    static final int MEASURE = 0, SESSIONS = 1, SETTINGS = 2, OK = 3, WARN = 4, CLOCK = 5, RECORD = 6, STOP = 7,
            FLAG = 8, NOTE = 9, DOWN = 10, UP = 11, SEARCH = 12;
    private final int kind, size;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    UiIcon(int kind, int color, int size) {
        this.kind = kind;
        this.size = size;
        paint.setColor(color);
        paint.setStrokeWidth(2);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStyle(kind == RECORD || kind == STOP ? Paint.Style.FILL : Paint.Style.STROKE);
        switch (kind) {
            case MEASURE: line(2.5f, 13, 7, 13, 10, 5, 14, 19, 17, 13, 21.5f, 13); break;
            case SESSIONS: line(8.5f, 6, 20, 6); line(8.5f, 12, 20, 12); line(8.5f, 18, 20, 18);
                line(4, 6, 4.2f, 6); line(4, 12, 4.2f, 12); line(4, 18, 4.2f, 18); break;
            case SETTINGS: line(3, 7, 12, 7); line(18, 7, 21, 7); path.addCircle(15, 7, 2.8f, Path.Direction.CW);
                line(3, 17, 6, 17); line(12, 17, 21, 17); path.addCircle(9, 17, 2.8f, Path.Direction.CW); break;
            case OK: path.addCircle(12, 12, 9, Path.Direction.CW); line(8, 12.4f, 10.8f, 15.2f, 16, 9.5f); break;
            case WARN: line(12, 3.5f, 21.5f, 20, 2.5f, 20, 12, 3.5f, 21.5f, 20); line(12, 9.5f, 12, 13.5f); line(12, 16.8f, 12, 17); break;
            case CLOCK: path.addCircle(12, 12, 9, Path.Direction.CW); line(12, 7, 12, 12, 15, 14); break;
            case RECORD: path.addCircle(12, 12, 6.5f, Path.Direction.CW); break;
            case STOP: path.addRoundRect(6, 6, 18, 18, 2, 2, Path.Direction.CW); break;
            case FLAG: line(5.5f, 21, 5.5f, 4, 18.5f, 4, 15.5f, 8.5f, 18.5f, 13, 5.5f, 13); break;
            case NOTE: line(4, 20, 4.8f, 16, 16, 4.8f, 19.2f, 8, 8, 19.2f, 4, 20); break;
            case DOWN: line(6, 9.5f, 12, 15.5f, 18, 9.5f); break;
            case UP: line(6, 14.5f, 12, 8.5f, 18, 14.5f); break;
            default: path.addCircle(10.5f, 10.5f, 6.5f, Path.Direction.CW); line(15.5f, 15.5f, 20.5f, 20.5f);
        }
        setBounds(0, 0, size, size);
    }

    /** White on transparent, as status bar icons need. The launcher icon has a filled background and would show as a square. */
    static Icon notification(Context c) {
        int size = Math.round(24 * c.getResources().getDisplayMetrics().density);
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        new UiIcon(MEASURE, Color.WHITE, size).draw(new Canvas(b));
        return Icon.createWithBitmap(b);
    }

    private void line(float... p) {
        path.moveTo(p[0], p[1]);
        for (int i = 2; i < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
    }

    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        int save = c.save();
        c.translate(b.left, b.top);
        c.scale(b.width() / 24f, b.height() / 24f);
        c.drawPath(path, paint);
        c.restoreToCount(save);
    }
    @Override public int getIntrinsicWidth() { return size; }
    @Override public int getIntrinsicHeight() { return size; }
    @Override public void setAlpha(int a) { paint.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
