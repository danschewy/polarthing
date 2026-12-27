package org.fieldline.logger;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.*;

/** One live signal, or the same signal from several sensors, newest sample on the right. The vertical range grows at once and shrinks slowly. */
final class UiPlot extends View {
    private final UiTheme ui;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), grid = new Paint(), label = new Paint(Paint.ANTI_ALIAS_FLAG),
            dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float[][] series = {};
    private int[] colors = {};
    private float low, high;
    private boolean ranged, held;
    private String stream = "", unit = "";

    UiPlot(Context c, UiTheme ui) {
        super(c);
        this.ui = ui;
        line.setStyle(Paint.Style.STROKE);
        line.setColor(ui.sum);
        line.setStrokeWidth(ui.dp(2));
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setStrokeCap(Paint.Cap.ROUND);
        grid.setStrokeWidth(Math.max(1, ui.dp(1)));
        grid.setColor(ui.line);
        dot.setColor(ui.sum);
        label.setColor(ui.muted);
        label.setTypeface(UiTheme.REGULAR);
        label.setFontFeatureSettings("tnum");
        label.setTextSize(12 * c.getResources().getDisplayMetrics().density * Math.min(1.5f, ui.fontScale()));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    void hold(boolean h) { held = h; }

    /** Each array is one sensor. The colours belong to the sensors, not to their order here. */
    void show(String name, String units, List<float[]> values, List<Integer> tints) {
        if (!name.equals(stream)) { stream = name; ranged = false; }
        unit = units;
        series = new float[values.size()][];
        colors = new int[series.length];
        for (int i = 0; i < series.length; i++) {
            series[i] = values.get(i) == null ? new float[0] : values.get(i).clone();
            colors[i] = tints.get(i);
        }
        range();
        invalidate();
    }
    private int longest() { int n = 0; for (float[] d : series) n = Math.max(n, d.length); return n; }

    private static float least(String s) { // Smallest range shown, so sensor noise is not blown up to full height.
        switch (s) {
            case "HR": return 10;
            case "RR": case "PPI": return 60;
            case "ECG": return 400;
            case "ACC": return 100;
            case "GYRO": return 10;
            case "MAG": return .1f;
            default: return 0;
        }
    }

    private void range() {
        float lo = Float.POSITIVE_INFINITY, hi = Float.NEGATIVE_INFINITY;
        for (float[] d : series) for (float v : d) if (finite(v)) { lo = Math.min(lo, v); hi = Math.max(hi, v); }
        if (lo > hi || held && ranged) return;
        float mid = lo / 2 + hi / 2, need = Math.max((hi - lo) * 1.16f, least(stream));
        if (need <= 0) need = Math.max(1, Math.abs(mid) * .01f);
        lo = mid - need / 2; hi = mid + need / 2;
        if (!ranged) { low = lo; high = hi; ranged = true; return; }
        low = lo < low ? lo : low + (lo - low) * .08f;
        high = hi > high ? hi : high + (hi - high) * .08f;
    }
    private static boolean finite(float v) { return !Float.isNaN(v) && !Float.isInfinite(v); }

    private static double step(double span, int want) {
        double raw = span / want, p = Math.pow(10, Math.floor(Math.log10(raw)));
        for (double m : new double[]{1, 2, 5}) if (m * p >= raw) return m * p;
        return 10 * p;
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float h = getHeight(), w = getWidth(), text = label.getTextSize(), top = text + ui.dp(10), base = h - text - ui.dp(12);
        if (!ranged || longest() == 0) {
            label.setTextAlign(Paint.Align.CENTER);
            float old = label.getTextSize();
            label.setTextSize(old * 1.25f);
            c.drawText("Waiting for data", w / 2, h / 2, label);
            label.setTextSize(old);
            c.drawLine(0, base, w, base, grid);
            return;
        }
        double st = step(high - low, base - top > ui.dp(150) ? 5 : 3);
        int digits = Math.max(0, (int) -Math.floor(Math.log10(st) + 1e-9));
        String format = "%,." + Math.min(6, digits) + "f";
        float gutter = 0;
        for (double v = Math.ceil(low / st) * st; v <= high; v += st) gutter = Math.max(gutter, label.measureText(number(format, v)));
        float left = gutter + ui.dp(10), right = w - ui.dp(6);
        label.setTextAlign(Paint.Align.LEFT);
        if (!unit.isEmpty()) c.drawText(unit, 0, text, label);
        label.setTextAlign(Paint.Align.RIGHT);
        for (double v = Math.ceil(low / st) * st; v <= high; v += st) {
            float y = y(v, top, base);
            c.drawLine(left, y, right, y, grid);
            c.drawText(number(format, v), gutter, y + text * .35f, label);
        }
        c.drawText("Newest", w, h - ui.dp(2), label);
        label.setTextAlign(Paint.Align.LEFT);
        c.drawText("Earlier", left, h - ui.dp(2), label);

        float dx = (right - left) / (Math.max(longest(), 24) - 1);
        int save = c.save();
        c.clipRect(left - ui.dp(4), top - ui.dp(3), w, base + ui.dp(3)); // A held scale may be exceeded.
        for (int i = 0; i < series.length; i++) trace(c, series[i], colors[i], right, dx, top, base);
        c.restoreToCount(save);
    }
    private void trace(Canvas c, float[] data, int color, float right, float dx, float top, float base) {
        int n = data.length;
        if (n == 0) return;
        path.rewind();
        line.setColor(color);
        dot.setColor(color);
        boolean pen = false;
        float left = right - (n - 1) * dx;
        int columns = Math.max(1, (int) (right - left));
        if (n > columns * 2) { // Keep the peaks: draw the lowest and highest sample of each pixel column.
            for (int x = 0; x < columns; x++) {
                float lo = Float.POSITIVE_INFINITY, hi = Float.NEGATIVE_INFINITY;
                int to = (int) ((long) (x + 1) * n / columns), a = 0, b = 0;
                for (int i = (int) ((long) x * n / columns); i < to; i++) {
                    if (!finite(data[i])) continue;
                    if (data[i] < lo) { lo = data[i]; a = i; }
                    if (data[i] > hi) { hi = data[i]; b = i; }
                }
                if (lo > hi) { pen = false; continue; }
                float first = a <= b ? lo : hi, second = a <= b ? hi : lo;
                if (pen) path.lineTo(left + x, y(first, top, base)); else path.moveTo(left + x, y(first, top, base));
                path.lineTo(left + x, y(second, top, base));
                pen = true;
            }
        } else for (int i = 0; i < n; i++) {
            if (!finite(data[i])) { pen = false; continue; }
            float x = right - (n - 1 - i) * dx, y = y(data[i], top, base);
            if (pen) path.lineTo(x, y); else path.moveTo(x, y);
            pen = true;
            if (n <= 60) c.drawCircle(x, y, ui.dp(3), dot);
        }
        c.drawPath(path, line);
    }
    private float y(double v, float top, float base) { return (float) (base - (v - low) / (high - low) * (base - top)); }
    private static String number(String format, double v) {
        return String.format(Locale.getDefault(), format, Math.abs(v) < 1e-9 ? 0 : v).replace('-', '−');
    }

    @Override public CharSequence getContentDescription() {
        if (!ranged || longest() == 0) return "Graph, waiting for data";
        return "Graph of recent data, scale from " + number("%,.1f", low) + " to " + number("%,.1f", high) + " " + unit;
    }
}
